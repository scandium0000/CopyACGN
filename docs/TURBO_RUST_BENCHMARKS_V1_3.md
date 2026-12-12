# CopyACGN Turbo Rust Core V1.3 — Benchmarks and acceptance

## Purpose

V1.3 adds a standard-library benchmark harness and a safe file-oriented bridge facade. Benchmarks measure the Rust component in isolation; they do not prove that the integrated Android app downloads faster. End-to-end improvement must later be measured with the same Provider, URL, device, network and payload before/after integration.

## Run

```bash
cargo bench --bench turbo_bench
```

The harness prints OS/architecture, operations per second and effective MiB/s for:

- persistent-cache writes at 64 KiB, 1 MiB and 8 MiB;
- checksum-verified streaming cache reads at the same sizes;
- warm `TurboEngine` cache hits for a 32 KiB object;
- adaptive-concurrency policy sample updates.

The write measurement includes cache file creation, checksum calculation, durable file sync and index update. The read measurement includes file read, checksum verification and copying into a sink. The warm engine-hit measurement includes request-key construction, cache lookup and result creation. The controller measurement excludes HTTP/Ktor work.

## No false precision

The harness is intentionally dependency-free. It reports aggregate throughput and operations/second; it is not a replacement for Criterion or Android Macrobenchmark. Results vary with CPU, filesystem, CI virtualization, thermal state and storage. Do not compare results from unrelated machines as if they were equivalent. CI does not enforce a numeric threshold.

The harness creates a unique temporary directory and removes it on exit. Benchmark payloads are synthetic and contain no user data or real provider content.

The V1.3 source package contains 81 Rust unit-test functions. This is a source count only; the Actions run must execute them before they can be described as passing.

## Acceptance gates

Before Kotlin integration:

1. `cargo fmt --all -- --check` passes.
2. `cargo check --locked` passes.
3. `cargo test --locked --all-targets` passes.
4. `cargo clippy --locked --all-targets -- -D warnings` passes.
5. `cargo bench --bench turbo_bench --no-run --locked` compiles the benchmark harness.
6. Run `cargo bench --bench turbo_bench` at least once on a GitHub runner and retain the output as a diagnostic artifact.

For the later Android integration, add device-level measurements for cold network fetch, warm disk-cache hit, large-file streaming and HLS playback rebuffering. Compare the same content and network conditions. Turbo must never regress current-page/current-segment latency materially to improve background prefetch throughput.

## Performance design boundaries

- Current cache payload I/O is bounded by a fixed 64 KiB copy buffer; this is bounded-memory streaming, not zero-copy.
- File-oriented bridge calls reduce cross-runtime payload copies but still perform disk I/O and checksum work.
- No HTTP connection pool is implemented in Rust. Ktor/OkHttp owns connection pooling and TLS session reuse.
- No remote relay, VPN/TUN or network-path change is included. The Rust core cannot manufacture additional bandwidth.
