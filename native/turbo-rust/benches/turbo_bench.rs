use copyacgn_turbo_core::{
    AdaptiveConcurrencyConfig, AdaptiveConcurrencyController, CacheKey, CacheNamespace,
    CachePolicy, NetworkFailureKind, RequestPriority, TurboCache, TurboConfig, TurboEngine,
    TurboError,
};
use std::fs;
use std::hint::black_box;
use std::io;
use std::path::PathBuf;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

static NEXT_DIR: AtomicU64 = AtomicU64::new(1);

fn turbo_error_to_io(error: TurboError) -> io::Error {
    io::Error::other(error)
}

struct TempDir(PathBuf);

impl TempDir {
    fn new(label: &str) -> io::Result<Self> {
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_nanos();
        let path = std::env::temp_dir().join(format!(
            "copyacgn-turbo-bench-{label}-{}-{now}-{}",
            std::process::id(),
            NEXT_DIR.fetch_add(1, Ordering::Relaxed)
        ));
        fs::create_dir_all(&path)?;
        Ok(Self(path))
    }

    fn path(&self) -> &std::path::Path {
        &self.0
    }
}

impl Drop for TempDir {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.0);
    }
}

fn report(label: &str, iterations: usize, elapsed: Duration, bytes_per_iteration: u64) {
    let seconds = elapsed.as_secs_f64().max(f64::MIN_POSITIVE);
    let ops_per_sec = iterations as f64 / seconds;
    let mib_per_sec = (ops_per_sec * bytes_per_iteration as f64) / (1024.0 * 1024.0);
    println!(
        "{label:34} {:>9.2} ops/s  {:>9.2} MiB/s  ({iterations} iterations, {:.3}s)",
        ops_per_sec, mib_per_sec, seconds
    );
}

fn bench_cache_size(size: usize, iterations: usize) -> io::Result<()> {
    let temp = TempDir::new(&format!("cache-{size}"))?;
    let cache = TurboCache::open(
        temp.path().join("cache"),
        copyacgn_turbo_core::CacheConfig {
            max_bytes: 64 * 1024 * 1024,
            max_entry_bytes: 16 * 1024 * 1024,
        },
    )
    .map_err(turbo_error_to_io)?;
    let policy = CachePolicy::public_resource(Duration::from_secs(3_600));
    let key = CacheKey::new(CacheNamespace::Generic, format!("bench-resource-{size}"))
        .map_err(turbo_error_to_io)?;
    let payload = vec![0x5a_u8; size];

    let started = Instant::now();
    for _ in 0..iterations {
        let outcome = cache
            .put(&key, black_box(&payload), &policy)
            .map_err(turbo_error_to_io)?;
        black_box(outcome);
    }
    report(
        &format!("cache write {size} bytes"),
        iterations,
        started.elapsed(),
        size as u64,
    );

    let started = Instant::now();
    for _ in 0..iterations {
        let mut sink = io::sink();
        let count = cache
            .get_to_writer(&key, &policy, &mut sink)
            .map_err(turbo_error_to_io)?;
        black_box(count);
    }
    report(
        &format!("cache read {size} bytes"),
        iterations,
        started.elapsed(),
        size as u64,
    );
    Ok(())
}

fn bench_engine_cache_hit(iterations: usize) -> io::Result<()> {
    let temp = TempDir::new("engine-hit")?;
    let engine =
        TurboEngine::open(temp.path(), TurboConfig::default()).map_err(turbo_error_to_io)?;
    engine.apply_network_condition(copyacgn_turbo_core::NetworkCondition::Good, false);
    let policy = CachePolicy::public_resource(Duration::from_secs(3_600));
    let key = CacheKey::new(CacheNamespace::Generic, "bench-engine-hot-key")
        .map_err(turbo_error_to_io)?;
    let payload = vec![0x33_u8; 32 * 1024];
    engine
        .get_or_fetch(
            key.clone(),
            policy.clone(),
            RequestPriority::Current,
            || Ok(payload.clone()),
        )
        .map_err(turbo_error_to_io)?;

    let started = Instant::now();
    for _ in 0..iterations {
        let result = engine
            .get_or_fetch(
                key.clone(),
                policy.clone(),
                RequestPriority::Current,
                || {
                    Err(copyacgn_turbo_core::TurboError::Fetch(
                        "cache benchmark unexpectedly missed".into(),
                    ))
                },
            )
            .map_err(turbo_error_to_io)?;
        black_box(result);
    }
    report(
        "engine cache hit 32 KiB",
        iterations,
        started.elapsed(),
        32 * 1024,
    );
    Ok(())
}

fn bench_policy_controller(iterations: usize) -> io::Result<()> {
    let controller = AdaptiveConcurrencyController::new(
        AdaptiveConcurrencyConfig::for_maximum(4).map_err(turbo_error_to_io)?,
    )
    .map_err(turbo_error_to_io)?;
    let started = Instant::now();
    for index in 0..iterations {
        if index % 97 == 0 {
            black_box(controller.record_failure(NetworkFailureKind::Timeout));
        } else {
            black_box(controller.record_success(120, 256 * 1024));
        }
    }
    report(
        "adaptive controller sample",
        iterations,
        started.elapsed(),
        0,
    );
    Ok(())
}

fn main() -> io::Result<()> {
    println!("CopyACGN Turbo Rust Core benchmark (diagnostic only; no pass/fail threshold)");
    println!(
        "os={} arch={}",
        std::env::consts::OS,
        std::env::consts::ARCH
    );
    bench_cache_size(64 * 1024, 80)?;
    bench_cache_size(1024 * 1024, 20)?;
    bench_cache_size(8 * 1024 * 1024, 4)?;
    bench_engine_cache_hit(2_000)?;
    bench_policy_controller(50_000)?;
    Ok(())
}
