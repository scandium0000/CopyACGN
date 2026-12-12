use crate::TurboError;

/// HTTP method class supplied by the host networking adapter.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum CacheRequestMethod {
    /// A complete resource retrieval request.
    Get,
    /// A metadata-only request.
    Head,
    /// Any method other than GET or HEAD.
    Other,
}

/// Minimal response metadata used to make a conservative private-cache decision.
///
/// Header values such as Cookie, Authorization, and Set-Cookie are represented only
/// as booleans. Callers must never pass credential values into this structure.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct CacheResponseMetadata {
    /// Request method class.
    pub method: CacheRequestMethod,
    /// Final HTTP response status code.
    pub status_code: u16,
    /// Whether the request carried an Authorization header.
    pub request_has_authorization: bool,
    /// Whether the request carried a Cookie header.
    pub request_has_cookie: bool,
    /// Whether the response carried a Set-Cookie header.
    pub response_has_set_cookie: bool,
    /// Cache-Control response header, if present.
    pub cache_control: Option<String>,
    /// Vary response header, if present.
    pub vary: Option<String>,
    /// Declared response body length, if known.
    pub content_length: Option<u64>,
    /// Remaining freshness lifetime calculated by the host from Date/Expires/Age, if known.
    /// The core takes the shorter of this value and the configured/max-age TTL.
    pub server_freshness_remaining_ms: Option<u64>,
}

/// Reason a response was rejected by the conservative cache-admission policy.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum CacheSkipReason {
    /// The caller did not affirm that the source permits temporary local caching.
    SourcePolicyDenied,
    /// The resource is not known to be public and non-sensitive.
    ResourceNotPublic,
    /// The request was not a GET request.
    MethodNotGet,
    /// Only complete HTTP 200 responses are admitted by this policy.
    StatusNotCacheable,
    /// The request included Authorization or Cookie credentials.
    RequestContainsCredentials,
    /// The response included Set-Cookie.
    ResponseSetsCookie,
    /// Cache-Control contains no-store.
    NoStore,
    /// Cache-Control contains private.
    Private,
    /// Cache-Control contains no-cache; this core does not implement revalidation.
    RequiresRevalidation,
    /// A non-empty Vary header is not represented in the current cache key.
    VaryNotSupported,
    /// The server supplied max-age=0.
    ZeroServerMaxAge,
    /// Cache-Control contains an invalid max-age value.
    InvalidServerMaxAge,
    /// The host determined that the response is already stale or expired.
    ServerResponseStale,
    /// The configured TTL is zero.
    ZeroConfiguredTtl,
    /// The declared response length exceeds the caller's entry-size limit.
    EntryTooLarge,
}

/// Result of evaluating whether a response may enter the temporary disk cache.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct CacheAdmissionDecision {
    /// Whether the response may be stored.
    pub allowed: bool,
    /// Effective TTL in milliseconds; zero when storage is denied.
    pub ttl_ms: u64,
    /// A denial reason, or `None` when storage is allowed.
    pub reason: Option<CacheSkipReason>,
}

impl CacheAdmissionDecision {
    fn allow(ttl_ms: u64) -> Self {
        Self {
            allowed: true,
            ttl_ms,
            reason: None,
        }
    }

    fn deny(reason: CacheSkipReason) -> Self {
        Self {
            allowed: false,
            ttl_ms: 0,
            reason: Some(reason),
        }
    }
}

/// Evaluates whether a complete HTTP response is suitable for temporary local caching.
///
/// This is deliberately stricter than a general-purpose RFC-compliant shared cache.
/// The application must separately confirm source permission and public/non-sensitive
/// resource identity. The current implementation does not support revalidation, Vary
/// key dimensions, partial-content assembly, or credential-scoped cache partitions.
pub fn evaluate_cache_admission(
    source_permits_cache: bool,
    resource_is_public: bool,
    configured_ttl_ms: u64,
    max_entry_bytes: u64,
    metadata: &CacheResponseMetadata,
) -> CacheAdmissionDecision {
    if !source_permits_cache {
        return CacheAdmissionDecision::deny(CacheSkipReason::SourcePolicyDenied);
    }
    if !resource_is_public {
        return CacheAdmissionDecision::deny(CacheSkipReason::ResourceNotPublic);
    }
    if configured_ttl_ms == 0 {
        return CacheAdmissionDecision::deny(CacheSkipReason::ZeroConfiguredTtl);
    }
    if metadata.method != CacheRequestMethod::Get {
        return CacheAdmissionDecision::deny(CacheSkipReason::MethodNotGet);
    }
    if metadata.status_code != 200 {
        return CacheAdmissionDecision::deny(CacheSkipReason::StatusNotCacheable);
    }
    if metadata.request_has_authorization || metadata.request_has_cookie {
        return CacheAdmissionDecision::deny(CacheSkipReason::RequestContainsCredentials);
    }
    if metadata.response_has_set_cookie {
        return CacheAdmissionDecision::deny(CacheSkipReason::ResponseSetsCookie);
    }
    if metadata
        .content_length
        .is_some_and(|length| length > max_entry_bytes)
    {
        return CacheAdmissionDecision::deny(CacheSkipReason::EntryTooLarge);
    }
    if metadata
        .vary
        .as_deref()
        .is_some_and(|value| !value.trim().is_empty())
    {
        return CacheAdmissionDecision::deny(CacheSkipReason::VaryNotSupported);
    }

    let mut ttl_ms = configured_ttl_ms;
    if let Some(remaining_ms) = metadata.server_freshness_remaining_ms {
        if remaining_ms == 0 {
            return CacheAdmissionDecision::deny(CacheSkipReason::ServerResponseStale);
        }
        ttl_ms = ttl_ms.min(remaining_ms);
    }
    if let Some(cache_control) = metadata.cache_control.as_deref() {
        for raw_directive in cache_control.split(',') {
            let directive = raw_directive.trim();
            if directive.is_empty() {
                continue;
            }
            let mut parts = directive.splitn(2, '=');
            let name = parts.next().unwrap_or_default().trim();
            let value = parts.next().map(str::trim);
            if name.eq_ignore_ascii_case("no-store") {
                return CacheAdmissionDecision::deny(CacheSkipReason::NoStore);
            }
            if name.eq_ignore_ascii_case("private") {
                return CacheAdmissionDecision::deny(CacheSkipReason::Private);
            }
            if name.eq_ignore_ascii_case("no-cache") {
                return CacheAdmissionDecision::deny(CacheSkipReason::RequiresRevalidation);
            }
            if name.eq_ignore_ascii_case("max-age") {
                let Some(value) = value else {
                    return CacheAdmissionDecision::deny(CacheSkipReason::InvalidServerMaxAge);
                };
                let normalized = value.trim_matches('"');
                if normalized.is_empty() || !normalized.bytes().all(|byte| byte.is_ascii_digit()) {
                    return CacheAdmissionDecision::deny(CacheSkipReason::InvalidServerMaxAge);
                }
                let Ok(seconds) = normalized.parse::<u64>() else {
                    return CacheAdmissionDecision::deny(CacheSkipReason::InvalidServerMaxAge);
                };
                if seconds == 0 {
                    return CacheAdmissionDecision::deny(CacheSkipReason::ZeroServerMaxAge);
                }
                let server_ttl_ms = seconds.saturating_mul(1_000);
                ttl_ms = ttl_ms.min(server_ttl_ms);
            }
        }
    }

    if ttl_ms == 0 {
        return CacheAdmissionDecision::deny(CacheSkipReason::ZeroConfiguredTtl);
    }
    CacheAdmissionDecision::allow(ttl_ms)
}

/// Parses the configured cache TTL into a policy-friendly millisecond value.
pub fn validate_cache_ttl(ttl_ms: u64) -> Result<u64, TurboError> {
    if ttl_ms == 0 {
        Err(TurboError::InvalidInput(
            "cache TTL must be greater than zero milliseconds".into(),
        ))
    } else {
        Ok(ttl_ms)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn metadata() -> CacheResponseMetadata {
        CacheResponseMetadata {
            method: CacheRequestMethod::Get,
            status_code: 200,
            request_has_authorization: false,
            request_has_cookie: false,
            response_has_set_cookie: false,
            cache_control: None,
            vary: None,
            content_length: Some(1_024),
            server_freshness_remaining_ms: None,
        }
    }

    fn evaluate(metadata: &CacheResponseMetadata) -> CacheAdmissionDecision {
        evaluate_cache_admission(true, true, 60_000, 2_000, metadata)
    }

    #[test]
    fn admits_public_complete_response_with_configured_ttl() {
        let decision = evaluate(&metadata());
        assert_eq!(decision, CacheAdmissionDecision::allow(60_000));
    }

    #[test]
    fn server_max_age_caps_configured_ttl() {
        let mut response = metadata();
        response.cache_control = Some("public, max-age=12".into());
        assert_eq!(evaluate(&response), CacheAdmissionDecision::allow(12_000));
    }

    #[test]
    fn configured_ttl_caps_server_max_age() {
        let mut response = metadata();
        response.cache_control = Some("max-age=120".into());
        assert_eq!(
            evaluate_cache_admission(true, true, 5_000, 2_000, &response),
            CacheAdmissionDecision::allow(5_000)
        );
    }

    #[test]
    fn rejects_no_store_private_and_no_cache() {
        for (header, expected) in [
            ("no-store", CacheSkipReason::NoStore),
            ("private", CacheSkipReason::Private),
            ("no-cache", CacheSkipReason::RequiresRevalidation),
        ] {
            let mut response = metadata();
            response.cache_control = Some(header.into());
            assert_eq!(evaluate(&response).reason, Some(expected));
        }
    }

    #[test]
    fn rejects_zero_or_invalid_max_age() {
        for (header, expected) in [
            ("max-age=0", CacheSkipReason::ZeroServerMaxAge),
            ("max-age=oops", CacheSkipReason::InvalidServerMaxAge),
            ("max-age", CacheSkipReason::InvalidServerMaxAge),
        ] {
            let mut response = metadata();
            response.cache_control = Some(header.into());
            assert_eq!(evaluate(&response).reason, Some(expected));
        }
    }

    #[test]
    fn rejects_non_get_and_non_200_responses() {
        let mut response = metadata();
        response.method = CacheRequestMethod::Head;
        assert_eq!(
            evaluate(&response).reason,
            Some(CacheSkipReason::MethodNotGet)
        );
        response.method = CacheRequestMethod::Get;
        response.status_code = 206;
        assert_eq!(
            evaluate(&response).reason,
            Some(CacheSkipReason::StatusNotCacheable)
        );
    }

    #[test]
    fn rejects_credentialed_or_cookie_setting_responses() {
        let mut response = metadata();
        response.request_has_authorization = true;
        assert_eq!(
            evaluate(&response).reason,
            Some(CacheSkipReason::RequestContainsCredentials)
        );
        response.request_has_authorization = false;
        response.request_has_cookie = true;
        assert_eq!(
            evaluate(&response).reason,
            Some(CacheSkipReason::RequestContainsCredentials)
        );
        response.request_has_cookie = false;
        response.response_has_set_cookie = true;
        assert_eq!(
            evaluate(&response).reason,
            Some(CacheSkipReason::ResponseSetsCookie)
        );
    }

    #[test]
    fn rejects_vary_and_oversized_content() {
        let mut response = metadata();
        response.vary = Some("Accept-Language".into());
        assert_eq!(
            evaluate(&response).reason,
            Some(CacheSkipReason::VaryNotSupported)
        );
        response.vary = None;
        response.content_length = Some(2_001);
        assert_eq!(
            evaluate(&response).reason,
            Some(CacheSkipReason::EntryTooLarge)
        );
    }

    #[test]
    fn explicit_source_and_public_flags_are_required() {
        assert_eq!(
            evaluate_cache_admission(false, true, 60_000, 2_000, &metadata()).reason,
            Some(CacheSkipReason::SourcePolicyDenied)
        );
        assert_eq!(
            evaluate_cache_admission(true, false, 60_000, 2_000, &metadata()).reason,
            Some(CacheSkipReason::ResourceNotPublic)
        );
    }

    #[test]
    fn host_computed_expires_freshness_caps_ttl_and_rejects_stale_response() {
        let mut response = metadata();
        response.server_freshness_remaining_ms = Some(2_500);
        assert_eq!(evaluate(&response), CacheAdmissionDecision::allow(2_500));
        response.server_freshness_remaining_ms = Some(0);
        assert_eq!(
            evaluate(&response).reason,
            Some(CacheSkipReason::ServerResponseStale)
        );
    }

    #[test]
    fn zero_configured_ttl_is_rejected() {
        assert!(validate_cache_ttl(0).is_err());
        assert_eq!(
            evaluate_cache_admission(true, true, 0, 2_000, &metadata()).reason,
            Some(CacheSkipReason::ZeroConfiguredTtl)
        );
    }
}
