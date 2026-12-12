#![forbid(unsafe_code)]
#![deny(missing_docs)]

//! CopyACGN Turbo's platform-independent application-layer acceleration core.
//!
//! This crate deliberately does not implement HTTP, TLS interception, VPN/TUN,
//! provider parsing, or media decoding. The host application remains responsible
//! for ordinary network requests and passes permitted resource data to this core.

mod adaptive;
mod admission;
mod bridge;
mod cache;
mod engine;
mod error;
mod key;
mod limiter;
mod network;
mod range;
mod stats;

pub use adaptive::{
    recommend_network_timeouts, recommend_network_tuning, NetworkCondition, NetworkTimeoutProfile,
    NetworkTuning, PrefetchBudget,
};
pub use admission::{
    evaluate_cache_admission, validate_cache_ttl, CacheAdmissionDecision, CacheRequestMethod,
    CacheResponseMetadata, CacheSkipReason,
};
pub use bridge::{
    BridgeCacheConfig, BridgeCachePolicy, BridgeCacheWriteResult, BridgeCacheWriteStatus,
    BridgeError, BridgeErrorCode, TurboBridge,
};
pub use cache::{
    CacheConfig, CacheNamespace, CachePolicy, CacheUsage, CacheWriteOutcome, TurboCache,
};
pub use engine::{RequestPriority, TurboConfig, TurboEngine};
pub use error::TurboError;
pub use key::CacheKey;
pub use network::{
    AdaptiveConcurrencyConfig, AdaptiveConcurrencyController, EndpointCandidate,
    EndpointFailureAdvice, EndpointHealthConfig, EndpointHealthSnapshot, EndpointHealthTracker,
    NetworkConcurrencySnapshot, NetworkFailureKind, RetryDecision, RetryPolicy,
};
pub use range::{ByteRange, ByteRangeResponse};
pub use stats::TurboStats;
