# CopyACGN Turbo Rust Core

Standalone, platform-independent application-layer cache and network-policy core for CopyACGN Turbo.

## Scope

- Persistent, bounded cache for explicitly permitted public resources.
- Cache admission checks for conservative HTTP response reuse, including server freshness limits.
- Safe file-oriented bridge facade for future Kotlin/UniFFI integration.
- Request coalescing, priority scheduling, and adaptive concurrency hints.
- Bounded retry advice, mirror-health scoring, and HTTP Range validation helpers.
- File-oriented bridge facade intended for a future Kotlin/UniFFI adapter.

The crate does **not** make HTTP requests, parse provider websites, decode media, inspect TLS traffic, implement VPN/TUN, or provide a remote acceleration proxy. Ktor remains responsible for ordinary app requests and Media3 remains responsible for playback.

## Build and test

```bash
cargo fmt --all -- --check
cargo check --locked
cargo test --locked --all-targets
cargo clippy --locked --all-targets -- -D warnings
cargo bench --bench turbo_bench
cargo bench --bench turbo_bench
```

The benchmark harness uses only the Rust standard library. Results are diagnostic and are not compared to a hard pass/fail threshold because CI runners and storage vary.

## Cache safety

Disk caching is opt-in. The host must confirm that the source permits temporary local caching and that the resource is public and non-sensitive. Do not use full signed URLs, cookies, authorization tokens, or account-specific data as cache keys. The response-admission helper rejects credentialed requests, `Set-Cookie`, non-200 responses, non-empty `Vary`, and restrictive Cache-Control directives. Provider-specific terms still take precedence over this technical decision.

## Future platform integration

`TurboBridge` is a synchronous, safe Rust facade with file-to-file cache methods. A future UniFFI adapter can expose these methods to Kotlin while keeping large payloads on disk instead of crossing the bridge as large byte arrays. Disk operations must be called from Kotlin `Dispatchers.IO`. The application owns the temporary transfer files and must delete them after use.

See `../../docs/TURBO_RUST_FFI_CONTRACT_V1.md` and `../../docs/TURBO_RUST_BENCHMARKS_V1_3.md`.
