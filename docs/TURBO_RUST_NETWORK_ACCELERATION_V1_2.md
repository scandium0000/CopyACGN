# CopyACGN Turbo Rust Network Acceleration V1.2

## Scope

V1.2 strengthens the standalone application-layer network policy core. It does not change the live CopyACGN application, does not create sockets, and does not add VPN/TUN or remote acceleration nodes.

The responsibility boundary remains:

| Layer | Responsibility |
|---|---|
| Kotlin + Ktor | Ordinary API, metadata, image and text HTTP requests; headers, cookies, TLS, redirects and connection pooling |
| Kotlin + Media3 | Anime playback, HLS playlist interpretation, segment requests and decoder buffering |
| Rust Turbo | Cache, request scheduling, adaptive concurrency policy, retry decisions, endpoint health and statistics |
| Provider adapter | Approved endpoint list, request identity, provider-specific permission and HTTP error classification |

The Turbo core intentionally does not introduce `reqwest`, `hyper`, `ureq`, or a second HTTP stack. Duplicate HTTP clients would fragment connection pools and complicate TLS, cookie and provider behavior.

## V1.2 additions

### 1. Adaptive concurrency

`AdaptiveConcurrencyController` uses successful request samples to track:

- EWMA response latency;
- EWMA payload throughput;
- current concurrency;
- configured maximum and current network-condition ceiling;
- success/failure counters.

A successful request below the slow-response threshold contributes toward a gradual additive increase. A slow response or classified congestion failure halves the current concurrency, bounded by the configured minimum. This prevents a weak connection from being flooded and allows gradual recovery when conditions improve.

The platform must supply `NetworkCondition` and `is_metered`; Rust does not inspect network interfaces or infer mobile/Wi-Fi state.

`TurboEngine` automatically records latency and payload size for successful loader closures. The Kotlin adapter should call `record_network_failure()` when Ktor/Media3 can distinguish DNS, connect, timeout, 429 or retryable server failures. Authentication, missing content, cancellation and parser failures must not be reported as congestion failures.

### 2. Timeout recommendations

`recommend_network_timeouts()` returns connect, total-request and socket-idle timeout hints:

| Condition | Connect | Request | Socket idle |
|---|---:|---:|---:|
| Offline | 1 s | 1 s | 1 s |
| Weak | 12 s | 60 s | 30 s |
| Moderate | 8 s | 45 s | 20 s |
| Good | 5 s | 30 s | 15 s |
| Unknown | 10 s | 45 s | 20 s |

These are policy values, not transport settings by themselves. Ktor/Media3 integration must map them to the selected engine's actual timeout semantics. In Offline mode, `TurboEngine` serves valid cache hits but rejects cache misses before executing the loader.

### 3. Bounded retry policy

`RetryPolicy` supports bounded exponential backoff and deterministic jitter for idempotent resource reads. The attempt counter is one-based and includes the initial attempt. The default is three total attempts, a 300 ms base delay and a 5 s local backoff ceiling.

Retry recommendations are deliberately narrow:

- DNS, connection, timeout, HTTP 408, 500, 502, 503 and 504 may receive a bounded retry delay.
- HTTP 429 returns `CooldownFor`, honoring the server-provided `Retry-After` or a conservative 30 s fallback. It is not an immediate retry and does not authorize switching mirrors to evade rate limits.
- HTTP 401, 403, 404, TLS failures, malformed responses, cancellation and unclassified failures do not receive automatic retry advice.
- Non-idempotent operations are never automatically retried.

The host is responsible for cancellation, total deadlines and parsing `Retry-After` into milliseconds. It must not retry indefinitely.

### 4. Endpoint health and circuit breaker

`EndpointHealthTracker` accepts stable logical IDs for a caller-supplied, already-approved set of endpoints. It never discovers endpoints or accepts response-provided mirror URLs. It records EWMA latency, success/failure counts and cooldown deadlines, then ranks only the provided candidates. `rank_endpoints()` is for initial selection; after a request failure, `rank_fallback_endpoints()` checks that failure's eligibility and returns `None` when mirror failover is prohibited.

After two consecutive transient failures, the default cooldown starts at 5 s and grows exponentially to 120 s. A successful response resets ordinary transient cooldown state. A server-imposed HTTP 429 deadline is tracked separately and is never shortened by a later successful probe before the deadline.

The tracker explicitly blocks fallback selection after HTTP 429 while its server-imposed cooldown is active, authentication/authorization failures and cancellations. A 404 is not counted as an endpoint-health failure and may return candidate mirrors only when the provider adapter's existing content-specific rules allow it. In particular, switching to another mirror only to bypass a source's 429/rate limit is not an allowed optimization.

### 5. Single byte-range validation

`ByteRange` builds one bounded `Range: bytes=start-end` request value and validates the corresponding response metadata:

- HTTP 206 is accepted only when `Content-Range` exactly matches the requested offsets and any supplied `Content-Length` matches the expected length.
- Before appending a streamed body, the host must call `ByteRangeResponse::verify_body_length()` with the actual byte count; this detects truncated or unexpectedly extended streams even when `Content-Length` is absent.
- HTTP 200 is reported as `RangeIgnored`; the body is a complete representation, not a partial segment. The host must either handle it under the normal full-response size limits or discard it.
- HTTP 416 is reported as `NotSatisfiable`.
- Missing/malformed/multipart Content-Range values, mismatched offsets, inconsistent totals, declared length mismatches and actual streamed body-length mismatches are rejected.

This is a validation helper only. It does not issue Range requests, concatenate chunks or assume that a provider supports byte ranges. The provider adapter must opt in based on observed/documented source support. It is not intended to split ordinary HLS TS segments; those are already separate media resources and remain Media3's responsibility.

### 6. Scheduler integration

The existing global limiter remains responsible for actual admission control. `TurboEngine::apply_network_condition()` and `record_network_failure()` update its limit through the adaptive controller. The current content priority remains above prefetch and background work.

The current network state is advisory except for Offline: a valid cache hit remains available, while a miss returns `TurboError::NetworkUnavailable` before calling the loader. The host should also stop scheduling speculative prefetch when the network is unavailable or the returned prefetch budget is zero.

## Performance expectations and limits

This layer can reduce unnecessary concurrent requests, repeated work, long waits on unhealthy mirrors and redundant transfers. It cannot increase the ISP's available bandwidth, improve the source's encoded video quality, bypass provider throttling, or repair packet loss in the operating system network stack. The effect must be measured on representative manga pages, novel text blocks and HLS segments after Kotlin/Media3 integration.

Connection reuse remains Ktor/Media3's responsibility. The Kotlin adapter should reuse long-lived client instances rather than creating a new HTTP client for each image or HLS segment.

## V1.2 acceptance checks

- `cargo fmt --all -- --check`
- `cargo check --locked`
- `cargo test --locked --all-targets`
- `cargo clippy --locked --all-targets -- -D warnings`
- Offline cache hits succeed and offline misses do not invoke network loaders.
- Eight successful low-latency loads restore one concurrency slot after a reduction.
- Slow responses and timeout/server failures reduce concurrency.
- Retry decisions are bounded, idempotency-aware and preserve server `Retry-After` values.
- HTTP 429 creates a cooldown and disallows immediate mirror failover.
- Endpoint ranking never invents or discovers endpoints; explicit fallback selection blocks 429/authentication/cancellation and keeps 404 fallback provider-specific.
- Byte-range validation rejects mismatched partial responses, verifies actual streamed body length before append, treats HTTP 200 as a full response, and identifies HTTP 416.
- Existing cache behavior and public cache APIs remain covered by regression tests.

**Build status:** source tests and workflow checks are included in this package, but this authoring environment does not contain `cargo`, `rustc` or `rustfmt`. Actual compilation and test success must be established by the GitHub Actions run.
