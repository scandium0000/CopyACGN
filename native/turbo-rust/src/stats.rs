use std::sync::atomic::{AtomicU64, Ordering};

#[derive(Default)]
pub(crate) struct StatsInner {
    pub(crate) cache_hits: AtomicU64,
    pub(crate) cache_misses: AtomicU64,
    pub(crate) cache_read_errors: AtomicU64,
    pub(crate) cache_bytes_read: AtomicU64,
    pub(crate) cache_bytes_written: AtomicU64,
    pub(crate) cache_write_errors: AtomicU64,
    pub(crate) evictions: AtomicU64,
    pub(crate) network_fetches: AtomicU64,
    pub(crate) failed_fetches: AtomicU64,
    pub(crate) deduplicated_waiters: AtomicU64,
}

/// Point-in-time counters for observing Turbo's behavior.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct TurboStats {
    /// Number of resources served from the disk cache.
    pub cache_hits: u64,
    /// Number of lookups that did not find a usable cache entry.
    pub cache_misses: u64,
    /// Number of cache read/corruption failures that caused a network fallback.
    pub cache_read_errors: u64,
    /// Number of payload bytes read from the cache.
    pub cache_bytes_read: u64,
    /// Number of payload bytes successfully written to the cache.
    pub cache_bytes_written: u64,
    /// Number of cache writes that failed without failing the original request.
    pub cache_write_errors: u64,
    /// Number of entries removed to make room for newer data.
    pub evictions: u64,
    /// Number of loader closures actually executed.
    pub network_fetches: u64,
    /// Number of loader closures that returned an error or panicked.
    pub failed_fetches: u64,
    /// Number of callers that joined an already-running identical request.
    pub deduplicated_waiters: u64,
    /// Number of requests currently inside the bounded loader section.
    pub active_requests: u64,
    /// Number of requests currently waiting for a concurrency slot.
    pub queued_requests: u64,
}

impl TurboStats {
    pub(crate) fn from_inner(
        inner: &StatsInner,
        active_requests: usize,
        queued_requests: usize,
    ) -> Self {
        Self {
            cache_hits: inner.cache_hits.load(Ordering::Relaxed),
            cache_misses: inner.cache_misses.load(Ordering::Relaxed),
            cache_read_errors: inner.cache_read_errors.load(Ordering::Relaxed),
            cache_bytes_read: inner.cache_bytes_read.load(Ordering::Relaxed),
            cache_bytes_written: inner.cache_bytes_written.load(Ordering::Relaxed),
            cache_write_errors: inner.cache_write_errors.load(Ordering::Relaxed),
            evictions: inner.evictions.load(Ordering::Relaxed),
            network_fetches: inner.network_fetches.load(Ordering::Relaxed),
            failed_fetches: inner.failed_fetches.load(Ordering::Relaxed),
            deduplicated_waiters: inner.deduplicated_waiters.load(Ordering::Relaxed),
            active_requests: active_requests as u64,
            queued_requests: queued_requests as u64,
        }
    }
}
