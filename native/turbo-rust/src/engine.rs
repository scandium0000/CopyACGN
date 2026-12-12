use crate::adaptive::NetworkCondition;
use crate::cache::{CacheConfig, CachePolicy, CacheStore, CacheUsage, CacheWriteOutcome};
use crate::key::CacheKey;
use crate::limiter::{priority_token, ConcurrencyLimiter};
use crate::network::{
    AdaptiveConcurrencyConfig, AdaptiveConcurrencyController, NetworkConcurrencySnapshot,
    NetworkFailureKind,
};
use crate::stats::{StatsInner, TurboStats};
use crate::TurboError;
use std::collections::HashMap;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::Path;
use std::sync::atomic::{AtomicU8, Ordering};
use std::sync::{Arc, Condvar, Mutex, MutexGuard};
use std::time::Instant;

/// Relative priority for work that passes through the bounded request scheduler.
///
/// Current-page/current-segment work is preferred over prefetching. Background
/// work should be used for maintenance rather than visible reading or playback.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord)]
#[repr(u8)]
pub enum RequestPriority {
    /// Visible content needed by the current reader or player position.
    Current = 0,
    /// Near-future content requested by the preloader.
    Prefetch = 1,
    /// Low-priority background work.
    Background = 2,
}

/// Combined cache and request-scheduler settings.
#[derive(Clone, Debug)]
pub struct TurboConfig {
    /// Disk-cache capacity and per-entry limits.
    pub cache: CacheConfig,
    /// Maximum number of loader closures that may run concurrently.
    pub max_concurrent_requests: usize,
}

impl Default for TurboConfig {
    fn default() -> Self {
        Self {
            cache: CacheConfig::default(),
            max_concurrent_requests: 4,
        }
    }
}

impl TurboConfig {
    fn validate(&self) -> Result<(), TurboError> {
        self.cache.validate()?;
        if self.max_concurrent_requests == 0 {
            return Err(TurboError::InvalidInput(
                "max_concurrent_requests must be greater than zero".into(),
            ));
        }
        Ok(())
    }
}

struct FlightState {
    result: Option<Result<Arc<[u8]>, TurboError>>,
}

struct InFlight {
    state: Mutex<FlightState>,
    completed: Condvar,
    priority: Arc<AtomicU8>,
}

impl InFlight {
    fn new(priority: RequestPriority) -> Self {
        Self {
            state: Mutex::new(FlightState { result: None }),
            completed: Condvar::new(),
            priority: priority_token(priority),
        }
    }

    fn promote(&self, priority: RequestPriority) -> bool {
        let requested = priority as u8;
        let mut current = self.priority.load(Ordering::Acquire);
        while requested < current {
            match self.priority.compare_exchange_weak(
                current,
                requested,
                Ordering::AcqRel,
                Ordering::Acquire,
            ) {
                Ok(_) => return true,
                Err(actual) => current = actual,
            }
        }
        false
    }

    fn wait(&self) -> Result<Arc<[u8]>, TurboError> {
        let mut state = recover_lock(&self.state);
        while state.result.is_none() {
            state = self
                .completed
                .wait(state)
                .unwrap_or_else(|poisoned| poisoned.into_inner());
        }
        state
            .result
            .as_ref()
            .expect("result is set before notification")
            .clone()
    }

    fn complete(&self, result: Result<Arc<[u8]>, TurboError>) {
        let mut state = recover_lock(&self.state);
        state.result = Some(result);
        self.completed.notify_all();
    }
}

#[derive(Clone, Debug, PartialEq, Eq, Hash)]
struct FlightKey {
    resource: CacheKey,
    policy: CachePolicy,
    cache_generation: u64,
}

struct EngineInner {
    cache: CacheStore,
    limiter: Arc<ConcurrencyLimiter>,
    network_controller: AdaptiveConcurrencyController,
    stats: Arc<StatsInner>,
    in_flight: Mutex<HashMap<FlightKey, Arc<InFlight>>>,
}

/// Reusable resource cache and request scheduler.
///
/// The engine does not perform HTTP requests itself. Callers provide a loader
/// closure so Ktor, Media3, or another approved host network client can remain
/// responsible for transport, headers, TLS, redirects, and provider policy.
#[derive(Clone)]
pub struct TurboEngine {
    inner: Arc<EngineInner>,
}

impl TurboEngine {
    /// Opens or creates a cache directory and rebuilds its index from disk.
    pub fn open(
        cache_directory: impl AsRef<Path>,
        config: TurboConfig,
    ) -> Result<Self, TurboError> {
        config.validate()?;
        let stats = Arc::new(StatsInner::default());
        let max_concurrent_requests = config.max_concurrent_requests;
        let cache = CacheStore::open(cache_directory, config.cache, Arc::clone(&stats))?;
        let network_controller = AdaptiveConcurrencyController::new(
            AdaptiveConcurrencyConfig::for_maximum(max_concurrent_requests)?,
        )?;
        // Until the platform has reported a usable network classification, use the
        // conservative Unknown profile rather than assuming a fast unmetered connection.
        let initial_network = network_controller.apply_condition(NetworkCondition::Unknown, false);
        Ok(Self {
            inner: Arc::new(EngineInner {
                cache,
                limiter: ConcurrencyLimiter::new(initial_network.current_limit),
                network_controller,
                stats,
                in_flight: Mutex::new(HashMap::new()),
            }),
        })
    }

    /// Returns cached bytes or executes `loader` under concurrency control.
    ///
    /// Cache policy must be selected by the host application after checking the
    /// content source's terms and whether the resource is public/non-sensitive.
    /// Identical calls with the same cache key, cache policy and clear-generation can
    /// share one in-flight result. A request begun after `clear_cache` will not join an
    /// older pre-clear flight. The loader returns a `Vec<u8>`, so use this method for
    /// bounded/small resources; use `TurboCache` file/stream APIs for large media objects.
    /// Callers must include every representation-varying dimension in `key`, such
    /// as provider, account scope, language, image/video quality, and content version.
    /// Never deduplicate private or account-specific data across users or sessions.
    pub fn get_or_fetch<F>(
        &self,
        key: CacheKey,
        policy: CachePolicy,
        priority: RequestPriority,
        loader: F,
    ) -> Result<Arc<[u8]>, TurboError>
    where
        F: FnOnce() -> Result<Vec<u8>, TurboError>,
    {
        let cache_generation = self.inner.cache.generation();
        if policy.permits_disk_cache() {
            match self.inner.cache.get(&key, policy.ttl()) {
                Ok(Some(payload)) => return Ok(Arc::from(payload)),
                Ok(None) => {}
                Err(_) => {
                    // A broken cache entry must never make the original content unavailable.
                    self.inner
                        .stats
                        .cache_read_errors
                        .fetch_add(1, std::sync::atomic::Ordering::Relaxed);
                    self.inner
                        .stats
                        .cache_misses
                        .fetch_add(1, std::sync::atomic::Ordering::Relaxed);
                    let _ = self.inner.cache.remove(&key);
                }
            }
        }

        if !policy.permits_request_deduplication() {
            return self.execute_loader(
                &key,
                &policy,
                priority_token(priority),
                cache_generation,
                loader,
            );
        }

        let flight_key = FlightKey {
            resource: key.clone(),
            policy: policy.clone(),
            // A request issued after clear() must not join an older flight whose
            // result is deliberately barred from repopulating the cleared cache.
            cache_generation,
        };
        let (flight, is_leader) = {
            let mut in_flight = recover_lock(&self.inner.in_flight);
            if let Some(existing) = in_flight.get(&flight_key) {
                self.inner
                    .stats
                    .deduplicated_waiters
                    .fetch_add(1, Ordering::Relaxed);
                let promoted = existing.promote(priority);
                if promoted {
                    self.inner.limiter.notify_priority_change();
                }
                (Arc::clone(existing), false)
            } else {
                let created = Arc::new(InFlight::new(priority));
                in_flight.insert(flight_key.clone(), Arc::clone(&created));
                (created, true)
            }
        };

        if !is_leader {
            return flight.wait();
        }

        let result = match catch_unwind(AssertUnwindSafe(|| {
            self.execute_loader(
                &key,
                &policy,
                Arc::clone(&flight.priority),
                cache_generation,
                loader,
            )
        })) {
            Ok(result) => result,
            Err(_) => {
                self.inner
                    .stats
                    .failed_fetches
                    .fetch_add(1, Ordering::Relaxed);
                Err(TurboError::Fetch("Turbo request execution panicked".into()))
            }
        };
        flight.complete(result.clone());

        let mut in_flight = recover_lock(&self.inner.in_flight);
        if in_flight
            .get(&flight_key)
            .is_some_and(|current| Arc::ptr_eq(current, &flight))
        {
            in_flight.remove(&flight_key);
        }
        result
    }

    /// Changes the maximum number of concurrent loader closures at runtime.
    pub fn set_max_concurrent_requests(&self, limit: usize) -> Result<(), TurboError> {
        let snapshot = self.inner.network_controller.set_maximum(limit)?;
        self.inner.limiter.set_limit(snapshot.current_limit);
        Ok(())
    }

    /// Applies a platform-provided network classification to the adaptive scheduler.
    ///
    /// When Offline is supplied, cache hits remain available but cache misses fail fast
    /// instead of invoking a network loader. A better condition raises the concurrency
    /// ceiling gradually; it does not immediately flood the connection with requests.
    pub fn apply_network_condition(
        &self,
        condition: NetworkCondition,
        is_metered: bool,
    ) -> NetworkConcurrencySnapshot {
        let snapshot = self
            .inner
            .network_controller
            .apply_condition(condition, is_metered);
        self.inner.limiter.set_limit(snapshot.current_limit);
        snapshot
    }

    /// Records a classified transport failure supplied by Ktor or Media3.
    ///
    /// Congestion-related failures reduce concurrency. Authentication, content-not-found,
    /// cancellation and other non-congestion errors do not penalize the network scheduler.
    pub fn record_network_failure(
        &self,
        failure: NetworkFailureKind,
    ) -> NetworkConcurrencySnapshot {
        let snapshot = self.inner.network_controller.record_failure(failure);
        self.inner.limiter.set_limit(snapshot.current_limit);
        snapshot
    }

    /// Returns the current adaptive network-scheduler state.
    pub fn network_snapshot(&self) -> NetworkConcurrencySnapshot {
        self.inner.network_controller.snapshot()
    }

    /// Returns a point-in-time usage snapshot for the disk cache.
    pub fn cache_usage(&self) -> CacheUsage {
        self.inner.cache.usage()
    }

    /// Removes one resource from the cache, if present.
    pub fn invalidate(&self, key: &CacheKey) -> Result<bool, TurboError> {
        self.inner.cache.remove(key)
    }

    /// Clears all temporary Turbo cache entries.
    pub fn clear_cache(&self) -> Result<(), TurboError> {
        self.inner.cache.clear()
    }

    /// Returns cumulative counters and the current scheduler queue depth.
    pub fn stats(&self) -> TurboStats {
        let (active, queued) = self.inner.limiter.snapshot();
        TurboStats::from_inner(&self.inner.stats, active, queued)
    }

    fn execute_loader<F>(
        &self,
        key: &CacheKey,
        policy: &CachePolicy,
        priority: Arc<AtomicU8>,
        cache_generation: u64,
        loader: F,
    ) -> Result<Arc<[u8]>, TurboError>
    where
        F: FnOnce() -> Result<Vec<u8>, TurboError>,
    {
        if !self.inner.network_controller.snapshot().network_available {
            return Err(TurboError::NetworkUnavailable);
        }

        let (loaded, elapsed_ms) = {
            let _permit = self.inner.limiter.acquire(priority);
            // Re-check after queue admission: connectivity may have changed while this
            // caller waited behind higher-priority requests.
            if !self.inner.network_controller.snapshot().network_available {
                return Err(TurboError::NetworkUnavailable);
            }
            self.inner
                .stats
                .network_fetches
                .fetch_add(1, Ordering::Relaxed);
            let started = Instant::now();
            let outcome = catch_unwind(AssertUnwindSafe(loader));
            let elapsed = started.elapsed().as_millis().min(u128::from(u64::MAX)) as u64;
            (outcome, elapsed)
        };
        let payload = match loaded {
            Ok(Ok(payload)) => {
                let snapshot = self
                    .inner
                    .network_controller
                    .record_success(elapsed_ms, payload.len() as u64);
                self.inner.limiter.set_limit(snapshot.current_limit);
                payload
            }
            Ok(Err(error)) => {
                self.inner
                    .stats
                    .failed_fetches
                    .fetch_add(1, Ordering::Relaxed);
                return Err(error);
            }
            Err(_) => {
                self.inner
                    .stats
                    .failed_fetches
                    .fetch_add(1, Ordering::Relaxed);
                return Err(TurboError::Fetch("resource loader panicked".into()));
            }
        };

        let payload: Arc<[u8]> = Arc::from(payload);
        if policy.permits_disk_cache() {
            // Cache storage is an optimization: even an unexpected internal panic must
            // not turn a successfully fetched resource into a failed content request.
            let cache_write = catch_unwind(AssertUnwindSafe(|| {
                self.inner
                    .cache
                    .put_for_generation(key, &payload, policy, cache_generation)
            }));
            match cache_write {
                Ok(Ok(CacheWriteOutcome::Stored { .. }))
                | Ok(Ok(CacheWriteOutcome::SkippedPolicy))
                | Ok(Ok(CacheWriteOutcome::SkippedTooLarge { .. }))
                | Ok(Ok(CacheWriteOutcome::SkippedCacheCleared)) => {}
                Ok(Err(_)) | Err(_) => {
                    self.inner
                        .stats
                        .cache_write_errors
                        .fetch_add(1, Ordering::Relaxed);
                }
            }
        }
        Ok(payload)
    }
}

fn recover_lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::CacheNamespace;
    use std::fs;
    use std::sync::atomic::{AtomicU64, AtomicUsize, Ordering};
    use std::sync::{mpsc, Barrier};
    use std::thread;
    use std::time::Duration;

    static NEXT_TEMP: AtomicU64 = AtomicU64::new(1);

    struct TempDirectory(std::path::PathBuf);

    impl TempDirectory {
        fn new() -> Self {
            let id = NEXT_TEMP.fetch_add(1, Ordering::Relaxed);
            let path = std::env::temp_dir()
                .join(format!("copyacgn-turbo-test-{}-{id}", std::process::id()));
            let _ = fs::remove_dir_all(&path);
            fs::create_dir_all(&path).expect("create test directory");
            Self(path)
        }

        fn path(&self) -> &Path {
            &self.0
        }
    }

    impl Drop for TempDirectory {
        fn drop(&mut self) {
            let _ = fs::remove_dir_all(&self.0);
        }
    }

    fn engine(path: &Path) -> TurboEngine {
        TurboEngine::open(path, TurboConfig::default()).expect("open engine")
    }

    fn key(value: &str) -> CacheKey {
        CacheKey::new(CacheNamespace::MangaImage, value).expect("valid key")
    }

    fn wait_for_queue(engine: &TurboEngine, expected: u64) {
        for _ in 0..2_500 {
            if engine.stats().queued_requests == expected {
                return;
            }
            thread::sleep(Duration::from_millis(2));
        }
        assert_eq!(engine.stats().queued_requests, expected);
    }

    #[test]
    fn stores_and_reloads_cache_entries_after_reopen() {
        let directory = TempDirectory::new();
        let first = engine(directory.path());
        let policy = CachePolicy::public_resource(Duration::from_secs(60));
        let result = first
            .get_or_fetch(
                key("provider-a:work-1:page-1"),
                policy.clone(),
                RequestPriority::Current,
                || Ok(b"image-bytes".to_vec()),
            )
            .expect("load resource");
        assert_eq!(&*result, b"image-bytes");
        assert_eq!(first.cache_usage().entries, 1);

        let reopened = engine(directory.path());
        let cached = reopened
            .get_or_fetch(
                key("provider-a:work-1:page-1"),
                policy,
                RequestPriority::Current,
                || panic!("a valid cache entry should avoid the loader"),
            )
            .expect("read persisted cache");
        assert_eq!(&*cached, b"image-bytes");
        assert_eq!(reopened.stats().cache_hits, 1);
    }

    #[test]
    fn oversized_entries_are_returned_but_not_cached() {
        let directory = TempDirectory::new();
        let config = TurboConfig {
            cache: CacheConfig {
                max_bytes: 8,
                max_entry_bytes: 8,
            },
            max_concurrent_requests: 2,
        };
        let engine = TurboEngine::open(directory.path(), config).expect("open engine");
        let result = engine
            .get_or_fetch(
                key("large-resource"),
                CachePolicy::public_resource(Duration::from_secs(60)),
                RequestPriority::Current,
                || Ok(b"0123456789".to_vec()),
            )
            .expect("oversized response is still usable");
        assert_eq!(&*result, b"0123456789");
        assert_eq!(engine.cache_usage().entries, 0);
    }

    #[test]
    fn no_store_policy_never_writes_to_disk() {
        let directory = TempDirectory::new();
        let engine = engine(directory.path());
        let result = engine
            .get_or_fetch(
                key("sensitive-or-unapproved"),
                CachePolicy::no_store(),
                RequestPriority::Current,
                || Ok(b"private".to_vec()),
            )
            .expect("load without storing");
        assert_eq!(&*result, b"private");
        assert_eq!(engine.cache_usage().entries, 0);
    }

    #[test]
    fn identical_concurrent_requests_share_one_loader() {
        let directory = TempDirectory::new();
        let engine = engine(directory.path());
        let engine = Arc::new(engine);
        let calls = Arc::new(AtomicUsize::new(0));
        let start = Arc::new(Barrier::new(9));
        let mut workers = Vec::new();

        for _ in 0..8 {
            let engine = Arc::clone(&engine);
            let calls = Arc::clone(&calls);
            let start = Arc::clone(&start);
            workers.push(thread::spawn(move || {
                start.wait();
                engine
                    .get_or_fetch(
                        key("same-resource"),
                        CachePolicy::transient_deduplicated(),
                        RequestPriority::Current,
                        || {
                            calls.fetch_add(1, Ordering::SeqCst);
                            thread::sleep(Duration::from_millis(250));
                            Ok(b"shared".to_vec())
                        },
                    )
                    .expect("shared loader result")
            }));
        }

        start.wait();
        for worker in workers {
            assert_eq!(&*worker.join().expect("worker join"), b"shared");
        }
        assert_eq!(calls.load(Ordering::SeqCst), 1);
        assert!(engine.stats().deduplicated_waiters >= 1);
    }

    #[test]
    fn loader_panic_is_shared_with_all_in_flight_waiters() {
        let directory = TempDirectory::new();
        let engine = Arc::new(engine(directory.path()));
        let start = Arc::new(Barrier::new(7));
        let release_loader = Arc::new(Barrier::new(2));
        let mut workers = Vec::new();

        for _ in 0..6 {
            let engine = Arc::clone(&engine);
            let start = Arc::clone(&start);
            let release_loader = Arc::clone(&release_loader);
            workers.push(thread::spawn(move || {
                start.wait();
                engine.get_or_fetch(
                    key("panic-shared-resource"),
                    CachePolicy::transient_deduplicated(),
                    RequestPriority::Current,
                    || {
                        release_loader.wait();
                        panic!("simulated loader panic");
                    },
                )
            }));
        }

        start.wait();
        for _ in 0..2_500 {
            if engine.stats().deduplicated_waiters == 5 {
                break;
            }
            thread::sleep(Duration::from_millis(2));
        }
        assert_eq!(engine.stats().deduplicated_waiters, 5);
        release_loader.wait();

        for worker in workers {
            let result = worker.join().expect("worker join");
            assert!(matches!(result, Err(TurboError::Fetch(_))));
        }
        assert_eq!(engine.stats().network_fetches, 1);
        assert_eq!(engine.stats().failed_fetches, 1);
    }

    #[test]
    fn concurrency_limit_is_never_exceeded() {
        let directory = TempDirectory::new();
        let config = TurboConfig {
            cache: CacheConfig::default(),
            max_concurrent_requests: 2,
        };
        let engine = Arc::new(TurboEngine::open(directory.path(), config).expect("open engine"));
        let active = Arc::new(AtomicUsize::new(0));
        let maximum = Arc::new(AtomicUsize::new(0));
        let mut workers = Vec::new();

        for index in 0..8 {
            let engine = Arc::clone(&engine);
            let active = Arc::clone(&active);
            let maximum = Arc::clone(&maximum);
            workers.push(thread::spawn(move || {
                let request_key = key(&format!("parallel-{index}"));
                engine
                    .get_or_fetch(
                        request_key,
                        CachePolicy::no_store(),
                        RequestPriority::Prefetch,
                        || {
                            let now = active.fetch_add(1, Ordering::SeqCst) + 1;
                            maximum.fetch_max(now, Ordering::SeqCst);
                            thread::sleep(Duration::from_millis(20));
                            active.fetch_sub(1, Ordering::SeqCst);
                            Ok(vec![index as u8])
                        },
                    )
                    .expect("bounded request")
            }));
        }

        for worker in workers {
            worker.join().expect("worker join");
        }
        assert!(maximum.load(Ordering::SeqCst) <= 2);
    }

    #[test]
    fn corrupt_cache_data_falls_back_to_the_loader() {
        let directory = TempDirectory::new();
        let engine = engine(directory.path());
        let cache_key = key("corrupt-me");
        let policy = CachePolicy::public_resource(Duration::from_secs(60));
        engine
            .get_or_fetch(
                cache_key.clone(),
                policy.clone(),
                RequestPriority::Current,
                || Ok(b"original".to_vec()),
            )
            .expect("initial load");

        let cache_file = fs::read_dir(directory.path())
            .expect("list cache")
            .filter_map(Result::ok)
            .map(|entry| entry.path())
            .find(|path| path.extension().and_then(|value| value.to_str()) == Some("ctc"))
            .expect("cache file exists");
        let mut file = fs::OpenOptions::new()
            .read(true)
            .write(true)
            .open(cache_file)
            .expect("open cache file");
        use std::io::{Seek, SeekFrom, Write};
        file.seek(SeekFrom::End(-1)).expect("seek to payload byte");
        file.write_all(b"X").expect("corrupt one byte");
        drop(file);

        let refreshed = engine
            .get_or_fetch(cache_key, policy, RequestPriority::Current, || {
                Ok(b"network-fallback".to_vec())
            })
            .expect("cache corruption must not block network fallback");
        assert_eq!(&*refreshed, b"network-fallback");
        assert_eq!(engine.stats().cache_read_errors, 1);
    }

    #[test]
    fn expired_entries_are_not_returned() {
        let directory = TempDirectory::new();
        let engine = engine(directory.path());
        let cache_key = key("expires-soon");
        engine
            .get_or_fetch(
                cache_key.clone(),
                CachePolicy::public_resource(Duration::from_millis(15)),
                RequestPriority::Current,
                || Ok(b"old".to_vec()),
            )
            .expect("initial short-lived load");
        thread::sleep(Duration::from_millis(30));
        let refreshed = engine
            .get_or_fetch(
                cache_key,
                CachePolicy::public_resource(Duration::from_secs(60)),
                RequestPriority::Current,
                || Ok(b"fresh".to_vec()),
            )
            .expect("expired cache should reload");
        assert_eq!(&*refreshed, b"fresh");
    }

    #[test]
    fn cache_capacity_evicts_the_least_recently_used_entry() {
        let directory = TempDirectory::new();
        let config = TurboConfig {
            cache: CacheConfig {
                max_bytes: 8,
                max_entry_bytes: 8,
            },
            max_concurrent_requests: 2,
        };
        let engine = TurboEngine::open(directory.path(), config).expect("open engine");
        let policy = CachePolicy::public_resource(Duration::from_secs(60));
        let first = key("lru-first");
        let second = key("lru-second");
        let third = key("lru-third");

        engine
            .get_or_fetch(
                first.clone(),
                policy.clone(),
                RequestPriority::Current,
                || Ok(b"1111".to_vec()),
            )
            .expect("store first");
        engine
            .get_or_fetch(
                second.clone(),
                policy.clone(),
                RequestPriority::Current,
                || Ok(b"2222".to_vec()),
            )
            .expect("store second");
        thread::sleep(Duration::from_millis(5));
        engine
            .get_or_fetch(
                first.clone(),
                policy.clone(),
                RequestPriority::Current,
                || panic!("first entry should hit"),
            )
            .expect("touch first entry");
        thread::sleep(Duration::from_millis(3));
        engine
            .get_or_fetch(
                third.clone(),
                policy.clone(),
                RequestPriority::Current,
                || Ok(b"3333".to_vec()),
            )
            .expect("store third and evict least recently used");

        assert_eq!(engine.cache_usage().used_bytes, 8);
        assert_eq!(engine.cache_usage().entries, 2);
        assert!(engine
            .invalidate(&first)
            .expect("first entry should remain"));
        assert!(!engine
            .invalidate(&second)
            .expect("second entry should be evicted"));
        assert!(engine
            .invalidate(&third)
            .expect("third entry should remain"));
    }

    #[test]
    fn invalid_cache_keys_are_rejected() {
        assert!(CacheKey::new(CacheNamespace::Generic, "   ").is_err());
        assert!(CacheKey::new(CacheNamespace::Generic, "bad\nkey").is_err());
    }

    #[test]
    fn cache_can_be_cleared() {
        let directory = TempDirectory::new();
        let engine = engine(directory.path());
        engine
            .get_or_fetch(
                key("clear-me"),
                CachePolicy::public_resource(Duration::from_secs(60)),
                RequestPriority::Current,
                || Ok(b"payload".to_vec()),
            )
            .expect("load resource");
        engine.clear_cache().expect("clear cache");
        assert_eq!(engine.cache_usage().entries, 0);
        assert_eq!(engine.cache_usage().used_bytes, 0);
    }

    #[test]
    fn a_shorter_current_policy_caps_an_older_cache_entry_ttl() {
        let directory = TempDirectory::new();
        let engine = engine(directory.path());
        let cache_key = key("ttl-policy-tightened");
        engine
            .get_or_fetch(
                cache_key.clone(),
                CachePolicy::public_resource(Duration::from_secs(60)),
                RequestPriority::Current,
                || Ok(b"older-policy".to_vec()),
            )
            .expect("initial resource load");

        thread::sleep(Duration::from_millis(10));
        let refreshed = engine
            .get_or_fetch(
                cache_key,
                CachePolicy::public_resource(Duration::from_millis(1)),
                RequestPriority::Current,
                || Ok(b"short-policy-refresh".to_vec()),
            )
            .expect("shorter current TTL must invalidate old cached data");
        assert_eq!(&*refreshed, b"short-policy-refresh");
    }

    #[test]
    fn current_request_promotes_a_queued_prefetch_flight() {
        let directory = TempDirectory::new();
        let config = TurboConfig {
            cache: CacheConfig::default(),
            max_concurrent_requests: 1,
        };
        let engine = Arc::new(TurboEngine::open(directory.path(), config).expect("open engine"));
        let blocker_entered = Arc::new(Barrier::new(2));
        let release_blocker = Arc::new(Barrier::new(2));
        let blocker_engine = Arc::clone(&engine);
        let blocker_entered_thread = Arc::clone(&blocker_entered);
        let release_blocker_thread = Arc::clone(&release_blocker);
        let blocker = thread::spawn(move || {
            blocker_engine
                .get_or_fetch(
                    key("priority-blocker"),
                    CachePolicy::no_store(),
                    RequestPriority::Current,
                    || {
                        blocker_entered_thread.wait();
                        release_blocker_thread.wait();
                        Ok(b"blocker".to_vec())
                    },
                )
                .expect("blocker request")
        });
        blocker_entered.wait();

        let (started_tx, started_rx) = mpsc::channel();
        let prefetch_engine = Arc::clone(&engine);
        let prefetch_tx = started_tx.clone();
        let prefetch = thread::spawn(move || {
            prefetch_engine
                .get_or_fetch(
                    key("shared-prefetch-resource"),
                    CachePolicy::transient_deduplicated(),
                    RequestPriority::Prefetch,
                    || {
                        prefetch_tx.send("prefetch").expect("send prefetch marker");
                        Ok(b"shared".to_vec())
                    },
                )
                .expect("prefetch leader")
        });
        wait_for_queue(&engine, 1);

        let background_engine = Arc::clone(&engine);
        let background = thread::spawn(move || {
            background_engine
                .get_or_fetch(
                    key("background-resource"),
                    CachePolicy::no_store(),
                    RequestPriority::Background,
                    || {
                        started_tx
                            .send("background")
                            .expect("send background marker");
                        Ok(b"background".to_vec())
                    },
                )
                .expect("background request")
        });
        wait_for_queue(&engine, 2);

        let current_engine = Arc::clone(&engine);
        let current = thread::spawn(move || {
            current_engine
                .get_or_fetch(
                    key("shared-prefetch-resource"),
                    CachePolicy::transient_deduplicated(),
                    RequestPriority::Current,
                    || panic!("the coalesced current request must not execute a second loader"),
                )
                .expect("current request joins prefetch")
        });

        for _ in 0..2_500 {
            if engine.stats().deduplicated_waiters >= 1 {
                break;
            }
            thread::sleep(Duration::from_millis(2));
        }
        assert_eq!(engine.stats().deduplicated_waiters, 1);
        release_blocker.wait();

        assert_eq!(&*blocker.join().expect("join blocker"), b"blocker");
        assert_eq!(&*prefetch.join().expect("join prefetch"), b"shared");
        assert_eq!(&*current.join().expect("join current"), b"shared");
        assert_eq!(&*background.join().expect("join background"), b"background");
        assert_eq!(
            started_rx.recv().expect("first scheduled loader"),
            "prefetch"
        );
        assert_eq!(
            started_rx.recv().expect("second scheduled loader"),
            "background"
        );
    }

    #[test]
    fn clear_during_network_fetch_prevents_the_older_request_from_repopulating_cache() {
        let directory = TempDirectory::new();
        let engine = Arc::new(engine(directory.path()));
        let loader_entered = Arc::new(Barrier::new(2));
        let release_loader = Arc::new(Barrier::new(2));
        let worker_engine = Arc::clone(&engine);
        let entered_worker = Arc::clone(&loader_entered);
        let release_worker = Arc::clone(&release_loader);
        let worker = thread::spawn(move || {
            worker_engine.get_or_fetch(
                key("clear-during-fetch"),
                CachePolicy::public_resource(Duration::from_secs(60)),
                RequestPriority::Current,
                || {
                    entered_worker.wait();
                    release_worker.wait();
                    Ok(b"fetched-before-clear".to_vec())
                },
            )
        });

        loader_entered.wait();
        engine
            .clear_cache()
            .expect("clear while the loader is active");
        release_loader.wait();
        let response = worker
            .join()
            .expect("join active fetch")
            .expect("fetch response");
        assert_eq!(&*response, b"fetched-before-clear");
        assert_eq!(engine.cache_usage().entries, 0);
        assert_eq!(engine.cache_usage().used_bytes, 0);
        let reopened = TurboEngine::open(directory.path(), TurboConfig::default())
            .expect("reopen cache after clear race");
        assert_eq!(reopened.cache_usage().entries, 0);
    }

    #[test]
    fn request_started_after_clear_does_not_join_a_pre_clear_flight() {
        let directory = TempDirectory::new();
        let engine = Arc::new(engine(directory.path()));
        let loader_entered = Arc::new(Barrier::new(2));
        let release_loader = Arc::new(Barrier::new(2));
        let old_engine = Arc::clone(&engine);
        let old_entered = Arc::clone(&loader_entered);
        let old_release = Arc::clone(&release_loader);
        let old_request = thread::spawn(move || {
            old_engine.get_or_fetch(
                key("clear-flight-generation"),
                CachePolicy::public_resource(Duration::from_secs(60)),
                RequestPriority::Current,
                || {
                    old_entered.wait();
                    old_release.wait();
                    Ok(b"pre-clear-result".to_vec())
                },
            )
        });

        loader_entered.wait();
        engine
            .clear_cache()
            .expect("clear while old request is active");

        let new_engine = Arc::clone(&engine);
        let new_request = thread::spawn(move || {
            new_engine.get_or_fetch(
                key("clear-flight-generation"),
                CachePolicy::public_resource(Duration::from_secs(60)),
                RequestPriority::Current,
                || Ok(b"post-clear-result".to_vec()),
            )
        });
        let new_result = new_request
            .join()
            .expect("join post-clear request")
            .expect("post-clear request result");
        assert_eq!(&*new_result, b"post-clear-result");

        release_loader.wait();
        let old_result = old_request
            .join()
            .expect("join pre-clear request")
            .expect("pre-clear request result");
        assert_eq!(&*old_result, b"pre-clear-result");

        let cached = engine
            .get_or_fetch(
                key("clear-flight-generation"),
                CachePolicy::public_resource(Duration::from_secs(60)),
                RequestPriority::Current,
                || panic!("the post-clear result should remain cached"),
            )
            .expect("read post-clear cache entry");
        assert_eq!(&*cached, b"post-clear-result");
    }

    #[test]
    fn requests_with_different_cache_policies_do_not_share_a_flight() {
        let directory = TempDirectory::new();
        let engine = Arc::new(engine(directory.path()));
        let loader_entered = Arc::new(Barrier::new(2));
        let release_loader = Arc::new(Barrier::new(2));
        let first_engine = Arc::clone(&engine);
        let entered_first = Arc::clone(&loader_entered);
        let release_first = Arc::clone(&release_loader);
        let first = thread::spawn(move || {
            first_engine.get_or_fetch(
                key("same-resource-different-policies"),
                CachePolicy::transient_deduplicated(),
                RequestPriority::Current,
                || {
                    entered_first.wait();
                    release_first.wait();
                    Ok(b"transient-result".to_vec())
                },
            )
        });
        loader_entered.wait();

        let (second_loader_tx, second_loader_rx) = mpsc::channel();
        let second_engine = Arc::clone(&engine);
        let second = thread::spawn(move || {
            second_engine.get_or_fetch(
                key("same-resource-different-policies"),
                CachePolicy::public_resource(Duration::from_secs(60)),
                RequestPriority::Current,
                || {
                    second_loader_tx.send(()).expect("notify second loader");
                    Ok(b"public-cacheable-result".to_vec())
                },
            )
        });

        second_loader_rx
            .recv_timeout(Duration::from_secs(2))
            .expect("a different cache policy must execute its own loader");
        release_loader.wait();

        let first_result = first
            .join()
            .expect("join first request")
            .expect("first result");
        let second_result = second
            .join()
            .expect("join second request")
            .expect("second result");
        assert_eq!(&*first_result, b"transient-result");
        assert_eq!(&*second_result, b"public-cacheable-result");
        assert_eq!(engine.cache_usage().entries, 1);
    }

    #[test]
    fn offline_condition_keeps_cache_hits_but_rejects_network_misses() {
        let directory = TempDirectory::new();
        let engine = engine(directory.path());
        let cache_policy = CachePolicy::public_resource(Duration::from_secs(60));
        let cached_key = key("cached-before-offline");
        engine
            .get_or_fetch(
                cached_key.clone(),
                cache_policy.clone(),
                RequestPriority::Current,
                || Ok(b"cached".to_vec()),
            )
            .expect("initial fetch");

        let offline = engine.apply_network_condition(NetworkCondition::Offline, false);
        assert!(!offline.network_available);
        assert_eq!(offline.current_limit, 1);
        let cached = engine
            .get_or_fetch(cached_key, cache_policy, RequestPriority::Current, || {
                panic!("cache hit must not invoke a loader while offline")
            })
            .expect("cache hit remains usable");
        assert_eq!(&*cached, b"cached");

        let error = engine
            .get_or_fetch(
                key("offline-miss"),
                CachePolicy::no_store(),
                RequestPriority::Current,
                || panic!("offline cache miss must fail before invoking the loader"),
            )
            .expect_err("offline miss must be rejected");
        assert_eq!(error, TurboError::NetworkUnavailable);
    }

    #[test]
    fn network_condition_caps_scheduler_and_congestion_failures_keep_it_bounded() {
        let directory = TempDirectory::new();
        let engine = engine(directory.path());
        assert_eq!(
            engine
                .apply_network_condition(NetworkCondition::Weak, false)
                .current_limit,
            1
        );
        assert_eq!(
            engine
                .apply_network_condition(NetworkCondition::Good, false)
                .current_limit,
            1
        );
        for _ in 0..8 {
            engine.record_network_failure(NetworkFailureKind::Timeout);
        }
        assert_eq!(engine.network_snapshot().current_limit, 1);
    }

    #[test]
    fn successful_loads_gradually_restore_concurrency_after_network_recovers() {
        let directory = TempDirectory::new();
        let engine = engine(directory.path());
        engine.apply_network_condition(NetworkCondition::Weak, false);
        engine.apply_network_condition(NetworkCondition::Good, false);
        assert_eq!(engine.network_snapshot().current_limit, 1);

        for index in 0..8 {
            engine
                .get_or_fetch(
                    key(&format!("recovery-resource-{index}")),
                    CachePolicy::no_store(),
                    RequestPriority::Current,
                    || Ok(vec![b'x'; 1_024]),
                )
                .expect("resource load");
        }
        assert_eq!(engine.network_snapshot().current_limit, 2);
    }

    #[test]
    fn unknown_network_starts_with_a_conservative_two_request_limit() {
        let directory = TempDirectory::new();
        let engine = engine(directory.path());
        let snapshot = engine.network_snapshot();
        assert_eq!(snapshot.condition, NetworkCondition::Unknown);
        assert_eq!(snapshot.current_limit, 2);
        assert_eq!(snapshot.effective_ceiling, 2);
        assert_eq!(snapshot.configured_maximum, 4);
    }

    #[test]
    fn runtime_maximum_updates_adaptive_scheduler_ceiling() {
        let directory = TempDirectory::new();
        let engine = engine(directory.path());
        engine
            .set_max_concurrent_requests(2)
            .expect("lower maximum");
        assert_eq!(engine.network_snapshot().configured_maximum, 2);
        assert_eq!(engine.network_snapshot().effective_ceiling, 2);
        assert!(engine.set_max_concurrent_requests(0).is_err());
    }
}
