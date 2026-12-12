use crate::{CacheNamespace, TurboError};

/// Stable identity for one cacheable resource.
///
/// Do not use a full URL when its query string may contain signatures, access
/// tokens, or other credentials. Prefer a provider ID plus a stable content ID.
#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub struct CacheKey {
    namespace: CacheNamespace,
    value: String,
}

impl CacheKey {
    /// Creates a key after validating its length and contents.
    pub fn new(namespace: CacheNamespace, value: impl Into<String>) -> Result<Self, TurboError> {
        let value = value.into();
        if value.trim().is_empty() {
            return Err(TurboError::InvalidInput(
                "cache key must not be blank".into(),
            ));
        }
        if value.len() > 4096 {
            return Err(TurboError::InvalidInput(
                "cache key exceeds 4096 UTF-8 bytes".into(),
            ));
        }
        if value.chars().any(char::is_control) {
            return Err(TurboError::InvalidInput(
                "cache key contains control characters".into(),
            ));
        }
        Ok(Self { namespace, value })
    }

    /// Returns the resource namespace.
    pub fn namespace(&self) -> CacheNamespace {
        self.namespace
    }

    /// Returns the stable caller-provided identity.
    pub fn value(&self) -> &str {
        &self.value
    }

    pub(crate) fn storage_id(&self) -> String {
        stable_key_hash(self.namespace, &self.value)
    }
}

// The filename hash is for stable naming, not security or authenticity. The
// original key is stored in each entry and checked when a cache file is read.
fn stable_key_hash(namespace: CacheNamespace, value: &str) -> String {
    const OFFSET_A: u64 = 0xcbf29ce484222325;
    const OFFSET_B: u64 = 0x84222325cbf29ce4;
    const PRIME: u64 = 0x00000100000001b3;

    let mut a = OFFSET_A ^ u64::from(namespace.as_byte());
    let mut b = OFFSET_B ^ (u64::from(namespace.as_byte()) << 32);
    for byte in value.as_bytes() {
        let value_byte = *byte;
        a ^= u64::from(value_byte);
        a = a.wrapping_mul(PRIME);
        b ^= u64::from(value_byte.rotate_left(1));
        b = b.wrapping_mul(PRIME);
    }
    format!("{:016x}{:016x}", a, b)
}
