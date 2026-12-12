# CopyACGN Turbo Rust ↔ Kotlin Bridge Contract V1

Status: **contract proposal implemented as a safe Rust facade; generated UniFFI bindings are not included yet.**

This contract defines the narrow boundary for future Android/Kotlin integration. It does not change the app's active network stack and does not add VPN/TUN, socket interception, a remote relay, or TLS interception.

## 1. Ownership boundary

| Responsibility | Owner |
|---|---|
| HTTP requests, headers, TLS, redirects and response bodies | Kotlin Ktor / Media3 |
| Provider-specific parsing and source permission decisions | Kotlin Provider adapters |
| Cache key construction and representation identity | Kotlin Provider adapters |
| Persistent cache files, checksum verification, TTL and LRU | Rust Turbo core |
| Network condition observation | Android/Kotlin platform adapter |
| Retry execution and cancellation policy | Kotlin transport adapter, using Rust advice |
| Video demuxing, decoding, rendering and playback state | Media3 |

Rust is a policy and storage engine. It does not own HTTP sockets and must not silently retry, change mirrors, or open a second network client.

## 2. Safe facade

The Rust crate exposes `TurboBridge` in `src/bridge.rs`. It uses ordinary Rust values (`String`, integers, booleans, records, enums and `Result`) and does not expose raw pointers, file descriptors, JNI references or unsafe memory.

### Lifecycle

1. Kotlin chooses a dedicated directory under the app's private cache directory.
2. Kotlin calls `TurboBridge.open(cacheDirectory, BridgeCacheConfig)` once for the cache manager, not once per request.
3. Kotlin retains the bridge object while the cache manager is active.
4. Calls touching disk run on `Dispatchers.IO`; do not call them on the main thread.
5. Dropping the bridge releases its Rust-owned cache state. The cache files remain on disk for reuse on the next open.

The `TurboBridge` facade is synchronous. Coroutine cancellation cannot interrupt a call already executing in Rust. Keep operations bounded by file-size limits and do not dispatch unbounded blocking calls.

### File-oriented transfer

For a cache hit:

```text
get_to_file(namespace, stable_key, policy, output_path) -> Result<bool, BridgeError>
```

- `output_path` must not exist before the call.
- `true` means a verified cache object was copied to the output file.
- `false` means a cache miss or policy denial.
- Any failed/partial output is removed by the Rust facade.
- Kotlin reads the temporary output file and deletes it after the consumer is finished.

For a newly fetched resource:

```text
put_file(namespace, stable_key, policy, input_path) -> Result<BridgeCacheWriteResult, BridgeError>
```

- Kotlin owns and creates the input file.
- Rust opens it read-only and streams it into the cache using a bounded buffer.
- Rust does not delete or mutate the input file.
- The cache write is an optimization; a skipped/failed cache write must not invalidate a successful network response.

This avoids copying a large manga page or HLS segment through a Kotlin `ByteArray` and a Rust `Vec<u8>`. It does not guarantee zero-copy: the current cache copies through a fixed-size buffer and checksum pass.

## 3. Cache policy contract

The default is **do not persist**. Before constructing `BridgeCachePolicy` with both permission flags set to `true`, Kotlin must:

1. Confirm the specific source permits temporary local caching.
2. Confirm the resource is public and non-sensitive.
3. Build a stable cache key that identifies the exact representation.
4. Call `evaluate_cache_admission(...)` with response metadata.
5. When `Date`, `Expires`, or `Age` is present, let the Ktor adapter compute the remaining freshness lifetime and pass it as `server_freshness_remaining_ms`.
6. Use the returned TTL, capped by local policy, server `max-age`, and the host-computed remaining freshness lifetime.

The conservative response-admission helper denies:

- non-GET requests and any status other than 200;
- Authorization or Cookie request headers;
- Set-Cookie responses;
- Cache-Control `no-store`, `private`, or `no-cache`;
- non-empty `Vary` (not represented in the current key);
- zero/invalid `max-age`, already-stale server freshness, and oversized declared content.

A 206 Partial Content response is not a complete cache object and is rejected. Range validation helpers do not themselves make a response cacheable.

The caller must never use raw signed URLs, query-string tokens, cookies, authorization headers, or other credentials as cache keys. Include provider, content ID, chapter/episode, page/segment identity, language, quality and content version wherever they change the bytes returned.

## 4. Error mapping

`BridgeErrorCode` is the stable category. `message` is diagnostic text only and may change; Kotlin must branch on `code`, not parse message strings.

| Code | Kotlin handling |
|---|---|
| `Io` | Treat cache as unavailable for this operation; preserve original content path |
| `InvalidInput` | Fix caller data; do not retry unchanged |
| `Fetch` | Transport/loader failure; use existing Ktor/Media3 error handling |
| `NetworkUnavailable` | Keep cache hits available; do not start a network miss |
| `Output` | Discard output file and continue through the original response path |

## 5. Threading, cancellation and reentrancy

- Disk APIs are blocking. Use a bounded IO dispatcher.
- Do not call Rust from a UI frame, Compose recomposition, Media3 playback callback, or main-thread event handler.
- Do not hold Kotlin locks while calling into Rust.
- The Rust cache uses internal synchronization; do not serialize all calls in Kotlin unless a measured platform limitation requires it.
- The host owns transfer files and must delete them after success, miss, cancellation, or error.
- The current `TurboBridge` API has no long-running network operation and no callback into Kotlin, avoiding cross-runtime callback deadlocks.

## 6. UniFFI generation boundary

When the project is ready to pin a UniFFI version, create a thin adapter crate/module that exports the safe facade types and maps `BridgeError` to a UniFFI error. Keep `src/cache.rs`, `src/engine.rs`, and `src/network.rs` independent of UniFFI macros. Do not expose generic closures such as `TurboEngine::get_or_fetch` through the bridge; Ktor already owns the fetch operation.

No JNI `VpnService.protect`, TUN descriptor, raw socket or file descriptor API belongs in this contract. The current Turbo architecture is app-layer only.

## 7. Compatibility policy

Treat this document as Bridge Contract V1. Once Kotlin integration begins, public enum variants, method semantics, file ownership and error codes require an explicit compatibility review before they change.
