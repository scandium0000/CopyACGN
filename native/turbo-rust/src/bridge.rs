use crate::{
    CacheConfig, CacheKey, CacheNamespace, CachePolicy, CacheUsage, CacheWriteOutcome, TurboCache,
    TurboError, TurboStats,
};
use std::fmt::{Display, Formatter};
use std::path::PathBuf;
use std::time::Duration;

/// Stable error category for platform bridge consumers.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum BridgeErrorCode {
    /// A filesystem operation failed.
    Io,
    /// A caller-provided value or configuration was invalid.
    InvalidInput,
    /// A resource loader failed.
    Fetch,
    /// A cache miss occurred while no usable network was available.
    NetworkUnavailable,
    /// Writing a verified cache hit to a host output file failed.
    Output,
}

/// Bridge-safe error containing a stable category and diagnostic message.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct BridgeError {
    /// Stable error category.
    pub code: BridgeErrorCode,
    /// Human-readable diagnostic message; do not treat as a machine-readable identifier.
    pub message: String,
}

impl From<TurboError> for BridgeError {
    fn from(error: TurboError) -> Self {
        let code = match &error {
            TurboError::Io(_) => BridgeErrorCode::Io,
            TurboError::InvalidInput(_) => BridgeErrorCode::InvalidInput,
            TurboError::Fetch(_) => BridgeErrorCode::Fetch,
            TurboError::NetworkUnavailable => BridgeErrorCode::NetworkUnavailable,
            TurboError::Output(_) => BridgeErrorCode::Output,
        };
        Self {
            code,
            message: error.to_string(),
        }
    }
}

impl Display for BridgeError {
    fn fmt(&self, formatter: &mut Formatter<'_>) -> std::fmt::Result {
        write!(formatter, "{:?}: {}", self.code, self.message)
    }
}

impl std::error::Error for BridgeError {}

/// Simple configuration accepted by a future Kotlin/UniFFI adapter.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct BridgeCacheConfig {
    /// Total payload budget in bytes.
    pub max_bytes: u64,
    /// Maximum payload size in bytes for one entry.
    pub max_entry_bytes: u64,
}

/// Explicit storage permission passed across the platform bridge.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct BridgeCachePolicy {
    /// True only when the content source permits temporary local caching.
    pub source_permits_cache: bool,
    /// True only for public, non-sensitive resources.
    pub resource_is_public: bool,
    /// Caller-selected maximum TTL in milliseconds.
    pub ttl_ms: u64,
}

impl BridgeCachePolicy {
    fn to_cache_policy(self) -> Option<CachePolicy> {
        if !self.source_permits_cache || !self.resource_is_public || self.ttl_ms == 0 {
            None
        } else {
            Some(CachePolicy::public_resource(Duration::from_millis(
                self.ttl_ms,
            )))
        }
    }
}

/// Stable status of a bridge cache write.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum BridgeCacheWriteStatus {
    /// Resource was committed to the temporary cache.
    Stored,
    /// Caller permission or policy did not allow persistent storage.
    SkippedPolicy,
    /// Resource exceeded the configured entry or cache size limit.
    SkippedTooLarge,
    /// A concurrent clear operation invalidated the pending write.
    SkippedCacheCleared,
}

/// Result of importing one file into the cache.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct BridgeCacheWriteResult {
    /// Outcome category.
    pub status: BridgeCacheWriteStatus,
    /// Payload bytes stored or observed before the size limit was reached.
    pub bytes: u64,
}

/// Safe, synchronous facade intended for a future UniFFI-generated Kotlin binding.
///
/// All methods that touch disk are blocking and must be called from a background
/// dispatcher such as Kotlin `Dispatchers.IO`. The facade exposes path-based transfer
/// methods for large resources so image and HLS segment bodies do not need to cross the
/// language boundary as large byte arrays. It never accepts raw pointers or file handles.
pub struct TurboBridge {
    cache: TurboCache,
}

impl TurboBridge {
    /// Opens a cache rooted at the host-provided application-private directory.
    pub fn open(cache_directory: String, config: BridgeCacheConfig) -> Result<Self, BridgeError> {
        let cache = TurboCache::open(
            PathBuf::from(cache_directory),
            CacheConfig {
                max_bytes: config.max_bytes,
                max_entry_bytes: config.max_entry_bytes,
            },
        )
        .map_err(BridgeError::from)?;
        Ok(Self { cache })
    }

    /// Copies a verified cache hit to a new host-owned file path.
    ///
    /// Returns `true` for a hit and `false` for a miss or denied cache policy. The output
    /// path must not already exist. On failure, a partially written output is removed.
    pub fn get_to_file(
        &self,
        namespace: CacheNamespace,
        key: String,
        policy: BridgeCachePolicy,
        output_path: String,
    ) -> Result<bool, BridgeError> {
        let Some(cache_policy) = policy.to_cache_policy() else {
            return Ok(false);
        };
        let key = CacheKey::new(namespace, key).map_err(BridgeError::from)?;
        self.cache
            .get_to_file(&key, &cache_policy, PathBuf::from(output_path))
            .map(|hit| hit.is_some())
            .map_err(BridgeError::from)
    }

    /// Imports a host-owned file into the cache using bounded-memory streaming.
    pub fn put_file(
        &self,
        namespace: CacheNamespace,
        key: String,
        policy: BridgeCachePolicy,
        input_path: String,
    ) -> Result<BridgeCacheWriteResult, BridgeError> {
        let Some(cache_policy) = policy.to_cache_policy() else {
            return Ok(BridgeCacheWriteResult {
                status: BridgeCacheWriteStatus::SkippedPolicy,
                bytes: 0,
            });
        };
        let key = CacheKey::new(namespace, key).map_err(BridgeError::from)?;
        let result = self
            .cache
            .put_file(&key, PathBuf::from(input_path), &cache_policy)
            .map_err(BridgeError::from)?;
        Ok(match result {
            CacheWriteOutcome::Stored { bytes } => BridgeCacheWriteResult {
                status: BridgeCacheWriteStatus::Stored,
                bytes,
            },
            CacheWriteOutcome::SkippedPolicy => BridgeCacheWriteResult {
                status: BridgeCacheWriteStatus::SkippedPolicy,
                bytes: 0,
            },
            CacheWriteOutcome::SkippedTooLarge { bytes_seen } => BridgeCacheWriteResult {
                status: BridgeCacheWriteStatus::SkippedTooLarge,
                bytes: bytes_seen,
            },
            CacheWriteOutcome::SkippedCacheCleared => BridgeCacheWriteResult {
                status: BridgeCacheWriteStatus::SkippedCacheCleared,
                bytes: 0,
            },
        })
    }

    /// Removes one resource by namespace and stable caller-provided identity.
    pub fn invalidate(&self, namespace: CacheNamespace, key: String) -> Result<bool, BridgeError> {
        let key = CacheKey::new(namespace, key).map_err(BridgeError::from)?;
        self.cache.invalidate(&key).map_err(BridgeError::from)
    }

    /// Clears all temporary Turbo cache entries and advances the cache generation.
    pub fn clear(&self) -> Result<(), BridgeError> {
        self.cache.clear().map_err(BridgeError::from)
    }

    /// Returns current disk-cache usage.
    pub fn usage(&self) -> CacheUsage {
        self.cache.usage()
    }

    /// Returns point-in-time cache counters.
    pub fn stats(&self) -> TurboStats {
        self.cache.stats()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn temp_dir() -> PathBuf {
        let id = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .expect("clock after epoch")
            .as_nanos();
        let path = std::env::temp_dir().join(format!("copyacgn-bridge-{id}"));
        fs::create_dir_all(&path).expect("create temp dir");
        path
    }

    fn policy() -> BridgeCachePolicy {
        BridgeCachePolicy {
            source_permits_cache: true,
            resource_is_public: true,
            ttl_ms: 60_000,
        }
    }

    #[test]
    fn bridge_file_round_trip_avoids_byte_array_api() {
        let root = temp_dir();
        let input = root.join("input.bin");
        let output = root.join("output.bin");
        fs::write(&input, b"turbo-bridge-payload").expect("write input");
        let bridge = TurboBridge::open(
            root.join("cache").to_string_lossy().into_owned(),
            BridgeCacheConfig {
                max_bytes: 1_048_576,
                max_entry_bytes: 524_288,
            },
        )
        .expect("open bridge");
        let key = "provider:chapter:page-1".to_owned();
        assert_eq!(
            bridge
                .put_file(
                    CacheNamespace::MangaImage,
                    key.clone(),
                    policy(),
                    input.to_string_lossy().into_owned()
                )
                .expect("cache file"),
            BridgeCacheWriteResult {
                status: BridgeCacheWriteStatus::Stored,
                bytes: 20,
            }
        );
        assert!(bridge
            .get_to_file(
                CacheNamespace::MangaImage,
                key,
                policy(),
                output.to_string_lossy().into_owned(),
            )
            .expect("read cache"));
        assert_eq!(
            fs::read(output).expect("read output"),
            b"turbo-bridge-payload"
        );
        fs::remove_dir_all(root).expect("cleanup");
    }

    #[test]
    fn bridge_denies_storage_without_both_permission_flags() {
        let root = temp_dir();
        let bridge = TurboBridge::open(
            root.join("cache").to_string_lossy().into_owned(),
            BridgeCacheConfig {
                max_bytes: 1_024,
                max_entry_bytes: 512,
            },
        )
        .expect("open bridge");
        let input = root.join("missing-file-must-not-be-opened.bin");
        let denied = BridgeCachePolicy {
            source_permits_cache: false,
            resource_is_public: true,
            ttl_ms: 60_000,
        };
        assert_eq!(
            bridge
                .put_file(
                    CacheNamespace::Generic,
                    "resource".into(),
                    denied,
                    input.to_string_lossy().into_owned(),
                )
                .expect("policy denial is not an I/O failure"),
            BridgeCacheWriteResult {
                status: BridgeCacheWriteStatus::SkippedPolicy,
                bytes: 0,
            }
        );
        fs::remove_dir_all(root).expect("cleanup");
    }
}
