use crate::TurboError;

/// Network quality supplied by the platform adapter or a validated network probe.
///
/// This module does not measure throughput or inspect network traffic itself. The host
/// application classifies the active connection and asks for a conservative tuning profile.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum NetworkCondition {
    /// No usable network is currently available.
    Offline,
    /// Requests are reachable but latency/loss makes speculative traffic undesirable.
    Weak,
    /// A usable connection with moderate headroom.
    Moderate,
    /// A stable connection suitable for normal prefetching.
    Good,
    /// The host has not measured or classified the current connection.
    Unknown,
}

/// Suggested HTTP timeout limits for the host Ktor/Media3 transport.
///
/// These are policy hints only. The platform adapter must convert them to the
/// timeout units and semantics supported by its active HTTP client.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct NetworkTimeoutProfile {
    /// Maximum time allowed to establish a connection.
    pub connect_timeout_ms: u64,
    /// Maximum total time allowed for one resource request.
    pub request_timeout_ms: u64,
    /// Maximum idle interval while receiving a response body.
    pub socket_idle_timeout_ms: u64,
}

/// Returns conservative timeout values for a platform-provided network classification.
///
/// Offline mode uses short values as a fail-fast fallback, but callers should first
/// honor `NetworkTuning::network_available` and avoid starting a request at all.
pub fn recommend_network_timeouts(condition: NetworkCondition) -> NetworkTimeoutProfile {
    match condition {
        NetworkCondition::Offline => NetworkTimeoutProfile {
            connect_timeout_ms: 1_000,
            request_timeout_ms: 1_000,
            socket_idle_timeout_ms: 1_000,
        },
        NetworkCondition::Weak => NetworkTimeoutProfile {
            connect_timeout_ms: 12_000,
            request_timeout_ms: 60_000,
            socket_idle_timeout_ms: 30_000,
        },
        NetworkCondition::Moderate => NetworkTimeoutProfile {
            connect_timeout_ms: 8_000,
            request_timeout_ms: 45_000,
            socket_idle_timeout_ms: 20_000,
        },
        NetworkCondition::Good => NetworkTimeoutProfile {
            connect_timeout_ms: 5_000,
            request_timeout_ms: 30_000,
            socket_idle_timeout_ms: 15_000,
        },
        NetworkCondition::Unknown => NetworkTimeoutProfile {
            connect_timeout_ms: 10_000,
            request_timeout_ms: 45_000,
            socket_idle_timeout_ms: 20_000,
        },
    }
}

/// Maximum number of nearby resources to prefetch for each CopyACGN content type.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct PrefetchBudget {
    /// Manga image pages beyond the current page.
    pub manga_pages: u8,
    /// Novel text blocks beyond the current block.
    pub novel_chunks: u8,
    /// Individual anime media segments beyond the current playback buffer.
    pub anime_segments: u8,
}

/// Conservative request and prefetch limits for one current network condition.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct NetworkTuning {
    /// False when the platform reports that no usable network is available.
    pub network_available: bool,
    /// Effective maximum number of concurrent visible/loader operations.
    pub max_concurrent_requests: usize,
    /// Per-content prefetch budget. Zero means no speculative requests for that type.
    pub prefetch: PrefetchBudget,
}

/// Produces a bounded tuning profile from platform-provided network hints.
///
/// `configured_max_concurrency` is the user's configured ceiling. Moderate and unknown
/// connections are capped at two concurrent loaders; weak and offline conditions use one.
/// Metered connections are capped at two. Mobile/metered prefetch is disabled unless the
/// user explicitly opts in through `allow_metered_prefetch`.
pub fn recommend_network_tuning(
    condition: NetworkCondition,
    is_metered: bool,
    allow_metered_prefetch: bool,
    configured_max_concurrency: usize,
) -> Result<NetworkTuning, TurboError> {
    if configured_max_concurrency == 0 {
        return Err(TurboError::InvalidInput(
            "configured_max_concurrency must be greater than zero".into(),
        ));
    }

    let network_available = !matches!(condition, NetworkCondition::Offline);
    let quality_limit = match condition {
        NetworkCondition::Offline | NetworkCondition::Weak => 1,
        NetworkCondition::Moderate | NetworkCondition::Unknown => 2,
        NetworkCondition::Good => configured_max_concurrency,
    };
    let mut max_concurrent_requests = quality_limit.min(configured_max_concurrency);
    if is_metered {
        max_concurrent_requests = max_concurrent_requests.min(2);
    }

    let prefetch_allowed = network_available
        && !matches!(
            condition,
            NetworkCondition::Weak | NetworkCondition::Unknown
        )
        && (!is_metered || allow_metered_prefetch);
    let prefetch = if !prefetch_allowed {
        PrefetchBudget::default()
    } else {
        match condition {
            NetworkCondition::Moderate => PrefetchBudget {
                manga_pages: 1,
                novel_chunks: 1,
                anime_segments: 1,
            },
            NetworkCondition::Good => PrefetchBudget {
                manga_pages: 2,
                novel_chunks: 1,
                anime_segments: 2,
            },
            NetworkCondition::Offline | NetworkCondition::Weak | NetworkCondition::Unknown => {
                PrefetchBudget::default()
            }
        }
    };

    Ok(NetworkTuning {
        network_available,
        max_concurrent_requests,
        prefetch,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn good_unmetered_network_uses_the_full_configured_budget() {
        let tuning = recommend_network_tuning(NetworkCondition::Good, false, false, 4)
            .expect("valid tuning");
        assert!(tuning.network_available);
        assert_eq!(tuning.max_concurrent_requests, 4);
        assert_eq!(
            tuning.prefetch,
            PrefetchBudget {
                manga_pages: 2,
                novel_chunks: 1,
                anime_segments: 2,
            }
        );
    }

    #[test]
    fn weak_network_disables_prefetch_and_uses_one_loader() {
        let tuning =
            recommend_network_tuning(NetworkCondition::Weak, false, true, 4).expect("valid tuning");
        assert!(tuning.network_available);
        assert_eq!(tuning.max_concurrent_requests, 1);
        assert_eq!(tuning.prefetch, PrefetchBudget::default());
    }

    #[test]
    fn metered_network_disables_prefetch_by_default() {
        let tuning =
            recommend_network_tuning(NetworkCondition::Good, true, false, 4).expect("valid tuning");
        assert_eq!(tuning.max_concurrent_requests, 2);
        assert_eq!(tuning.prefetch, PrefetchBudget::default());
    }

    #[test]
    fn metered_prefetch_requires_explicit_opt_in() {
        let tuning = recommend_network_tuning(NetworkCondition::Moderate, true, true, 4)
            .expect("valid tuning");
        assert_eq!(tuning.max_concurrent_requests, 2);
        assert_eq!(
            tuning.prefetch,
            PrefetchBudget {
                manga_pages: 1,
                novel_chunks: 1,
                anime_segments: 1,
            }
        );
    }

    #[test]
    fn unknown_network_uses_conservative_limits() {
        let tuning = recommend_network_tuning(NetworkCondition::Unknown, false, true, 8)
            .expect("valid tuning");
        assert!(tuning.network_available);
        assert_eq!(tuning.max_concurrent_requests, 2);
        assert_eq!(tuning.prefetch, PrefetchBudget::default());
    }

    #[test]
    fn offline_condition_disables_network_and_prefetch() {
        let tuning = recommend_network_tuning(NetworkCondition::Offline, false, true, 4)
            .expect("valid tuning");
        assert!(!tuning.network_available);
        assert_eq!(tuning.max_concurrent_requests, 1);
        assert_eq!(tuning.prefetch, PrefetchBudget::default());
    }

    #[test]
    fn zero_concurrency_configuration_is_rejected() {
        assert!(matches!(
            recommend_network_tuning(NetworkCondition::Good, false, false, 0),
            Err(TurboError::InvalidInput(_))
        ));
    }

    #[test]
    fn weak_network_gets_longer_timeouts_but_offline_fails_fast() {
        let weak = recommend_network_timeouts(NetworkCondition::Weak);
        let good = recommend_network_timeouts(NetworkCondition::Good);
        let offline = recommend_network_timeouts(NetworkCondition::Offline);
        assert!(weak.request_timeout_ms > good.request_timeout_ms);
        assert!(weak.socket_idle_timeout_ms > good.socket_idle_timeout_ms);
        assert_eq!(offline.request_timeout_ms, 1_000);
    }
}
