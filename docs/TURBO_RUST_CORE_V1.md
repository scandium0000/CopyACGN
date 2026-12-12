# CopyACGN Turbo Rust Core V1 — Architecture and Integration Contract

## 1. Purpose

This package is an independent Rust component prepared while the CopyACGN Kotlin application continues to evolve. It does not modify the current reader, provider, playback, or Gradle modules.

The first release focuses on local application-layer resource acceleration:

1. Persistent resource caching.
2. TTL and capacity management.
3. LRU eviction.
4. Bounded and priority-aware loading.
5. In-flight duplicate request coalescing.
6. Operational statistics.
7. Streaming cache reads and writes, including file-path operations for large resources.
8. TTL tightening, queued prefetch promotion, and clear/read/write generation isolation.
9. Platform-driven weak-network and metered-network prefetch tuning.

## 2. Boundaries

| Responsibility | Owner in V1 | Notes |
|---|---|---|
| Provider APIs, HTML parsing, mirrors | Existing Kotlin/Ktor code | No duplicate implementation in Rust |
| HTTP headers, cookies, TLS and redirects | Existing Kotlin/Ktor or Media3 transport | Rust does not inspect or rewrite HTTPS |
| Manga image decoding and display | Existing Compose/Coil path | Cache stores bytes only |
| Anime playback and HLS selection | Existing Media3 path | Cache namespace stores individual permitted segments only |
| Cache files, TTL, capacity, LRU | Rust core | App must opt in per resource |
| Loader scheduling and request coalescing | Rust core API | Loader closure is executed in Rust in this standalone version |
| Network-condition tuning | Rust policy helper | Kotlin supplies coarse connectivity/quality hints; Rust does not probe or intercept traffic |
| VPN/TUN and remote routing | Out of scope | Not part of this application-layer module |

## 3. Cache policy contract

The default is `CachePolicy::no_store()`. The host must explicitly select `CachePolicy::public_resource(ttl)` only when:

- the provider/source permits temporary local caching;
- the data is public and not account-specific or sensitive;
- the cache key is a stable content identity rather than a signed URL;
- the resource is within the configured cache size limits;
- the cache directory is inside the application's private internal storage. Cache payloads are not encrypted at rest.

Use `CachePolicy::transient_deduplicated()` when duplicate concurrent requests can safely share a response but the response must not be persisted. Use `no_store()` for everything else.

The core does not make legal or provider-policy decisions automatically. The application supplies the decision.

## 4. Cache identities

Use a namespaced stable key, for example:

- `provider-id:comic-id:chapter-id:page-0001`
- `provider-id:novel-id:volume-id:text-v1`
- `provider-id:episode-id:line-id:segment-sequence-0017`

Do not include full request URLs when they may contain short-lived signatures, tokens, cookies, referer values, or other credentials. Headers are not part of this crate's cache key format.

## 5. Threading and performance

- The public `TurboEngine` API is synchronous. The Kotlin adapter must call it from an IO/background dispatcher, never from the UI thread.
- The loader closure is executed while holding one scheduler permit. The closure should perform one bounded resource operation and return its bytes.
- Identical keys can join an existing in-flight request. Do not use the same key for requests that differ in headers, locale, authorization context, or representation.
- Current content has priority over prefetch; prefetch has priority over background work.
- The disk cache commits via a temporary file before updating the index. The index is reconstructed at startup, and payload checksums detect accidental cache corruption on read.
- The byte-vector `get` API remains available for small resources. `TurboCache::get_to_writer` streams large cache hits into a caller-owned temporary sink and verifies the checksum before reporting success. Discard that sink if an error is returned. A caller-output failure is reported separately and does not evict an otherwise valid cache entry; actual cache-read failures do invalidate the bad entry.
- The cache root should have one active owner at a time. Independently opened engines do not coordinate their in-memory indexes or capacity accounting, even though their temporary filenames are collision-resistant.
- Clearing the cache increments a generation captured at request start. A request that started before the clear cannot repopulate the cache even when its network loader completes afterward.
- A current-priority caller joining a queued prefetch promotes the shared pending request; once the leader has already acquired a permit, the request is naturally considered active and is not rescheduled.

## 6. Adaptive network tuning

`recommend_network_tuning` is a pure policy function. The platform supplies `Offline`, `Weak`, `Moderate`, `Good`, or `Unknown`; Rust does not measure throughput, inspect packets, or infer network type. Weak and unknown conditions suppress speculative work. Metered connections are capped at two concurrent loaders, and metered prefetch is disabled by default unless the user opts in. A good unmetered connection receives the initial budgets of two manga pages, one novel chunk, and two anime segments. The returned `network_available` flag must be honored by the host: when false, defer new network loads instead of relying on the non-zero scheduler limit.

## 7. Future Kotlin adaptation

Do not wire this crate into the live app until the current CopyACGN branch has stabilized and the crate CI passes. The later adapter should:

1. Expose a narrow Kotlin-facing API for opening the cache, lookup, store, invalidate, clear, usage, and stats. `TurboCache` is the intended first bridge surface.
2. Keep Ktor/Media3 as the transport owner. Do not introduce a second HTTP stack solely for this cache module. The current `TurboEngine::get_or_fetch` accepts a Rust closure and is not a direct wrapper for Ktor suspend callbacks; keep coroutine scheduling in Kotlin during the first adapter unless a deliberate callback/runtime design is added.
3. Call synchronous Rust functions from a background dispatcher.
4. Avoid one JNI/FFI crossing per small buffer chunk; add a streaming/file-handle design before transferring large media objects.
5. Translate Rust errors into typed Kotlin failures without treating cache failures as network failures.
6. Keep request-specific authorization and cookies outside cache metadata and keys.
7. Gate anime segment caching on provider permission and Media3 cache-source compatibility.
8. Add regression tests for cache invalidation when provider, episode, line, quality, language, or representation changes.

## 8. Explicit non-goals

No VPN service, TUN fd, packet forwarding, transparent proxy, remote acceleration node, TLS man-in-the-middle, certificate installation, traffic interception, DRM handling, provider access-control bypass, or source rate-limit bypass is included.

## 9. Acceptance criteria

- Host `cargo fmt --check`, `cargo test`, and `cargo clippy -D warnings` pass.
- Cache persists across engine restarts and discards expired/corrupt/over-limit entries.
- Cache size remains within configured payload budget after eviction.
- A denied cache policy never writes persistent data.
- Identical permitted in-flight requests invoke only one loader.
- Active loader count never exceeds the configured concurrency limit.
- A loader failure or panic wakes all coalesced waiters with an error.
- A current-priority request joining a queued prefetch promotes that queued operation.
- A shorter current TTL caps the remaining lifetime of a previously stored entry.
- Clearing the cache invalidates writers that began before the clear operation, and requests begun afterward cannot join a pre-clear in-flight request.
- Weak/unknown network hints suppress speculative prefetch; metered-network prefetch is off unless explicitly enabled by the user.
- No changes are made to CopyACGN Kotlin, Gradle, Android manifest, or playback code in this standalone stage.

## 10. V1.1 code-review corrections

The follow-up review tightens the first implementation without changing CopyACGN application files:

- Enforce the caller's current TTL as an upper bound on the stored entry's original expiry.
- Promote a queued coalesced request when a visible/current request joins a prefetch flight.
- Use process-wide sequence and timestamp components when creating temporary cache files.
- Include cache policy and clear-generation in the in-flight identity so a no-disk/transient caller cannot accidentally inherit another caller's persistent-storage permission, and a post-clear request cannot join a pre-clear flight.
- Keep failed cache deletions reflected in the in-memory index and account clear operations incrementally.
- Prevent a request started before `clear()` from committing after that clear, even when the network response arrives afterward.
- Add `TurboCache::get_to_writer`, `put_file`, and `get_to_file` for bounded-memory reads/writes of large image/segment resources, with output-sink errors separated from cache corruption and staging files removed on misses/errors.
- Release the network concurrency permit before performing the local disk-cache write.
- Keep the crate as an `rlib` until a real FFI ABI is implemented; do not produce a nominal `cdylib` with no exported bridge API.
- Add file-path cache APIs so future Android bindings can stage large resources without allocating full-size Rust/Kotlin byte vectors.
- Add an adaptive tuning helper driven by platform-supplied network condition, with weak/unknown and metered defaults that suppress speculative prefetch.

The startup scan deliberately validates metadata and lengths but does not checksum every payload. Full payload verification is performed when an entry is read, avoiding a potentially expensive 1 GiB disk scan on every application start. The reviewed package contains 29 unit tests, including regressions for TTL tightening, request-policy isolation, priority promotion, clear-generation isolation, streaming output failures, file-backed cache I/O, and cache-write invalidation; these are source tests until the GitHub Rust workflow executes them.

## 11. V1.2 network acceleration additions

The V1.2 package adds a separate network-policy module without changing the existing cache format or introducing a Rust HTTP client:

- Adaptive concurrency uses EWMA latency and estimated payload throughput. Eight fast successes add one concurrency slot; slow responses and classified transient/congestion failures reduce concurrency. The initial `Unknown` condition uses a conservative two-request ceiling until Kotlin reports a better network state.
- `TurboEngine::apply_network_condition()` updates the actual request limiter. `Offline` leaves cache hits usable and makes cache misses return `TurboError::NetworkUnavailable`, including a second connectivity check after queue admission.
- `TurboEngine` samples successful loader latency and payload size. The host can report typed DNS/connect/timeout/HTTP failures through `record_network_failure()`.
- `recommend_network_timeouts()` provides Ktor/Media3 timeout hints; the Kotlin adapter must translate these values to the active transport's semantics.
- `RetryPolicy` offers bounded exponential backoff with deterministic jitter for idempotent reads. HTTP 429 becomes a cooldown recommendation, not an automatic retry.
- `EndpointHealthTracker` ranks only caller-supplied approved endpoint IDs, tracks EWMA latency and exponential cooldowns, and `rank_fallback_endpoints()` blocks mirror fallback after HTTP 429 during its server cooldown, authentication/authorization errors and cancellations. HTTP 404 remains subject to provider-specific fallback rules.
- `ByteRange` validates one bounded HTTP byte range, 206/200/416 response metadata and the actual streamed partial-body length before append; it does not perform downloads or assemble chunks.

The host transport remains responsible for connection pooling, TLS, redirects, cookies, HTTP Range behavior, request cancellation and execution of retry delays. No fallback mirror may be used solely to evade a provider's rate limit. See `TURBO_RUST_NETWORK_ACCELERATION_V1_2.md` for the detailed contract.

The V1.2 source includes 68 unit-test functions across the crate. They are test definitions, not a claim of a successful run; the package's GitHub Actions workflow must execute `cargo fmt`, `cargo check`, `cargo test` and Clippy before the module is treated as build-verified.
