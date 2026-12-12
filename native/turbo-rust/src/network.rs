use crate::adaptive::NetworkCondition;
use crate::TurboError;
use std::collections::HashMap;
use std::sync::{Mutex, MutexGuard};
use std::time::Duration;

/// Network or HTTP failure classification supplied by the platform transport.
///
/// The Rust core does not make HTTP requests. Ktor or Media3 should translate their
/// result into this type so the advisor can make conservative retry and scheduling
/// recommendations.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum NetworkFailureKind {
    /// A temporary DNS lookup failure.
    Dns,
    /// A connection could not be established.
    Connect,
    /// A connection or response timed out.
    Timeout,
    /// TLS negotiation or certificate validation failed.
    Tls,
    /// An HTTP response status code.
    HttpStatus(u16),
    /// The response was malformed or did not match the requested resource.
    InvalidResponse,
    /// The request was cancelled by the caller.
    Cancelled,
    /// An unclassified transport or loader failure.
    Other,
}

impl NetworkFailureKind {
    fn is_transient(self) -> bool {
        matches!(self, Self::Dns | Self::Connect | Self::Timeout)
            || matches!(self, Self::HttpStatus(408 | 500 | 502 | 503 | 504))
    }

    fn reduces_concurrency(self) -> bool {
        self.is_transient() || matches!(self, Self::HttpStatus(429))
    }
}

/// Bounded retry settings for idempotent resource reads.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct RetryPolicy {
    /// Maximum total attempts, including the first attempt.
    pub max_attempts: u8,
    /// Delay before retrying the first transient failure.
    pub base_delay_ms: u64,
    /// Upper bound for locally calculated exponential backoff.
    pub max_delay_ms: u64,
    /// Deterministic jitter percentage in the inclusive range 0..=50.
    pub jitter_percent: u8,
    /// Minimum cooldown when an HTTP 429 response omits Retry-After.
    pub rate_limit_fallback_ms: u64,
}

impl Default for RetryPolicy {
    fn default() -> Self {
        Self {
            max_attempts: 3,
            base_delay_ms: 300,
            max_delay_ms: 5_000,
            jitter_percent: 20,
            rate_limit_fallback_ms: 30_000,
        }
    }
}

impl RetryPolicy {
    /// Validates retry settings.
    pub fn validate(self) -> Result<Self, TurboError> {
        if self.max_attempts == 0 {
            return Err(TurboError::InvalidInput(
                "retry max_attempts must be at least one".into(),
            ));
        }
        if self.base_delay_ms == 0 || self.max_delay_ms < self.base_delay_ms {
            return Err(TurboError::InvalidInput(
                "retry delays must be positive and max_delay_ms must be >= base_delay_ms".into(),
            ));
        }
        if self.jitter_percent > 50 {
            return Err(TurboError::InvalidInput(
                "retry jitter_percent must be between zero and fifty".into(),
            ));
        }
        if self.rate_limit_fallback_ms == 0 {
            return Err(TurboError::InvalidInput(
                "rate_limit_fallback_ms must be positive".into(),
            ));
        }
        Ok(self)
    }

    /// Returns a retry recommendation for a failed attempt.
    ///
    /// `attempt` is one-based and includes the initial request. HTTP 429 is never
    /// returned as an automatic retry: it produces `CooldownFor` so the host can
    /// stop sending requests to that endpoint and honor the provider's Retry-After.
    /// Other retries are limited to idempotent requests and the configured attempt cap.
    pub fn decide(
        self,
        attempt: u8,
        failure: NetworkFailureKind,
        retry_after_ms: Option<u64>,
        request_is_idempotent: bool,
        jitter_seed: u64,
    ) -> RetryDecision {
        if let NetworkFailureKind::HttpStatus(429) = failure {
            return RetryDecision::CooldownFor(Duration::from_millis(
                retry_after_ms.unwrap_or(self.rate_limit_fallback_ms).max(1),
            ));
        }

        if !request_is_idempotent || attempt == 0 || attempt >= self.max_attempts {
            return RetryDecision::Stop;
        }
        if !failure.is_transient() {
            return RetryDecision::Stop;
        }

        let exponent = u32::from(attempt.saturating_sub(1)).min(31);
        let multiplier = 1u64 << exponent;
        let raw_delay = self.base_delay_ms.saturating_mul(multiplier);
        let bounded_delay = raw_delay.min(self.max_delay_ms);
        let jittered = apply_deterministic_jitter(
            bounded_delay,
            self.jitter_percent,
            jitter_seed ^ u64::from(attempt),
        )
        .min(self.max_delay_ms);
        let server_minimum = retry_after_ms.unwrap_or(0);
        RetryDecision::RetryAfter(Duration::from_millis(jittered.max(server_minimum).max(1)))
    }
}

/// Action suggested after an unsuccessful request.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum RetryDecision {
    /// Do not retry this request automatically.
    Stop,
    /// Retry after this delay, subject to the transport's cancellation and deadline.
    RetryAfter(Duration),
    /// Cool down the endpoint for this duration; do not immediately fail over to another
    /// mirror solely to evade a provider's rate limit.
    CooldownFor(Duration),
}

fn apply_deterministic_jitter(delay_ms: u64, percent: u8, seed: u64) -> u64 {
    if percent == 0 || delay_ms <= 1 {
        return delay_ms.max(1);
    }
    let spread = delay_ms.saturating_mul(u64::from(percent)) / 100;
    if spread == 0 {
        return delay_ms;
    }
    let mut value = seed ^ 0x9e3779b97f4a7c15;
    value ^= value >> 12;
    value ^= value << 25;
    value ^= value >> 27;
    let width = spread.saturating_mul(2).saturating_add(1).max(1);
    let offset = value.wrapping_mul(0x2545f4914f6cdd1d) % width;
    delay_ms
        .saturating_sub(spread)
        .saturating_add(offset)
        .max(1)
}

/// Dynamic request-concurrency limits.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct AdaptiveConcurrencyConfig {
    /// Hard lower bound for concurrent network loaders.
    pub min_concurrency: usize,
    /// Hard upper bound selected by the user or app configuration.
    pub max_concurrency: usize,
    /// Initial concurrency before network samples are available.
    pub initial_concurrency: usize,
    /// Number of fast successful requests before adding one concurrency slot.
    pub success_window: u32,
    /// A response slower than this threshold reduces concurrency.
    pub slow_response_threshold_ms: u64,
}

impl AdaptiveConcurrencyConfig {
    /// Creates a conservative controller for the configured maximum.
    pub fn for_maximum(max_concurrency: usize) -> Result<Self, TurboError> {
        let config = Self {
            min_concurrency: 1,
            max_concurrency,
            initial_concurrency: max_concurrency,
            success_window: 8,
            slow_response_threshold_ms: 1_800,
        };
        config.validate()?;
        Ok(config)
    }

    /// Validates the concurrency controller configuration.
    pub fn validate(self) -> Result<Self, TurboError> {
        if self.min_concurrency == 0
            || self.max_concurrency < self.min_concurrency
            || self.initial_concurrency < self.min_concurrency
            || self.initial_concurrency > self.max_concurrency
            || self.success_window == 0
            || self.slow_response_threshold_ms == 0
        {
            return Err(TurboError::InvalidInput(
                "adaptive concurrency configuration is outside its valid range".into(),
            ));
        }
        Ok(self)
    }
}

#[derive(Clone, Copy, Debug)]
struct ConcurrencyState {
    current: usize,
    ceiling: usize,
    configured_maximum: usize,
    consecutive_fast_successes: u32,
    ewma_latency_ms: Option<u64>,
    ewma_throughput_bytes_per_sec: Option<u64>,
    total_successes: u64,
    total_failures: u64,
    condition: NetworkCondition,
    is_metered: bool,
}

/// Read-only snapshot of adaptive network scheduling state.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct NetworkConcurrencySnapshot {
    /// Current effective request concurrency; apply this to the request limiter.
    pub current_limit: usize,
    /// Current hard ceiling after network-condition and metered-network constraints.
    pub effective_ceiling: usize,
    /// User-configured maximum concurrency.
    pub configured_maximum: usize,
    /// Smoothed response latency, if a successful sample has been recorded.
    pub ewma_latency_ms: Option<u64>,
    /// Smoothed payload throughput, if a successful sample has been recorded.
    pub ewma_throughput_bytes_per_sec: Option<u64>,
    /// Total successful samples supplied to the controller.
    pub total_successes: u64,
    /// Total congestion-relevant failures supplied to the controller.
    pub total_failures: u64,
    /// Last platform-provided network classification.
    pub condition: NetworkCondition,
    /// Whether the platform currently considers the connection metered.
    pub is_metered: bool,
    /// False when the platform says no usable network is available.
    pub network_available: bool,
}

/// Adaptive concurrency controller using conservative additive-increase/multiplicative-decrease.
///
/// The controller only uses samples from ordinary app-level requests. It does not open
/// sockets, inspect packets, infer the user's network type, or alter OS routing.
pub struct AdaptiveConcurrencyController {
    config: AdaptiveConcurrencyConfig,
    state: Mutex<ConcurrencyState>,
}

impl AdaptiveConcurrencyController {
    /// Creates a controller with the supplied hard limits.
    pub fn new(config: AdaptiveConcurrencyConfig) -> Result<Self, TurboError> {
        let config = config.validate()?;
        Ok(Self {
            config,
            state: Mutex::new(ConcurrencyState {
                current: config.initial_concurrency,
                ceiling: config.max_concurrency,
                configured_maximum: config.max_concurrency,
                consecutive_fast_successes: 0,
                ewma_latency_ms: None,
                ewma_throughput_bytes_per_sec: None,
                total_successes: 0,
                total_failures: 0,
                condition: NetworkCondition::Unknown,
                is_metered: false,
            }),
        })
    }

    /// Applies a platform-supplied network condition and metered-network flag.
    ///
    /// Improving conditions raise the ceiling but do not immediately increase current
    /// concurrency. The controller ramps up only after successful requests.
    pub fn apply_condition(
        &self,
        condition: NetworkCondition,
        is_metered: bool,
    ) -> NetworkConcurrencySnapshot {
        let mut state = recover_lock(&self.state);
        state.condition = condition;
        state.is_metered = is_metered;
        state.ceiling = condition_ceiling(
            self.config.min_concurrency,
            state.configured_maximum,
            condition,
            is_metered,
        );
        state.current = state
            .current
            .min(state.ceiling)
            .max(self.config.min_concurrency);
        state.consecutive_fast_successes = 0;
        snapshot(&state)
    }

    /// Records a successful app-level request and slowly increases concurrency when stable.
    pub fn record_success(
        &self,
        latency_ms: u64,
        payload_bytes: u64,
    ) -> NetworkConcurrencySnapshot {
        let mut state = recover_lock(&self.state);
        let latency = latency_ms.max(1);
        state.ewma_latency_ms = Some(ewma(state.ewma_latency_ms, latency));
        let throughput = ((u128::from(payload_bytes) * 1_000) / u128::from(latency))
            .min(u128::from(u64::MAX)) as u64;
        state.ewma_throughput_bytes_per_sec =
            Some(ewma(state.ewma_throughput_bytes_per_sec, throughput));
        state.total_successes = state.total_successes.saturating_add(1);

        if latency >= self.config.slow_response_threshold_ms {
            state.current = reduce_concurrency(state.current, self.config.min_concurrency);
            state.consecutive_fast_successes = 0;
        } else {
            state.consecutive_fast_successes = state.consecutive_fast_successes.saturating_add(1);
            if state.consecutive_fast_successes >= self.config.success_window {
                state.current = state.current.saturating_add(1).min(state.ceiling);
                state.consecutive_fast_successes = 0;
            }
        }
        snapshot(&state)
    }

    /// Records a classified failure and backs off only for congestion/transient failures.
    pub fn record_failure(&self, failure: NetworkFailureKind) -> NetworkConcurrencySnapshot {
        let mut state = recover_lock(&self.state);
        if failure.reduces_concurrency() {
            state.total_failures = state.total_failures.saturating_add(1);
            state.current = reduce_concurrency(state.current, self.config.min_concurrency);
            state.consecutive_fast_successes = 0;
        }
        snapshot(&state)
    }

    /// Changes the user-configured ceiling at runtime.
    pub fn set_maximum(&self, maximum: usize) -> Result<NetworkConcurrencySnapshot, TurboError> {
        if maximum < self.config.min_concurrency {
            return Err(TurboError::InvalidInput(
                "maximum concurrency cannot be below min_concurrency".into(),
            ));
        }
        let mut state = recover_lock(&self.state);
        state.configured_maximum = maximum;
        state.ceiling = condition_ceiling(
            self.config.min_concurrency,
            maximum,
            state.condition,
            state.is_metered,
        );
        state.current = state
            .current
            .min(state.ceiling)
            .max(self.config.min_concurrency);
        Ok(snapshot(&state))
    }

    /// Returns the current controller state without changing it.
    pub fn snapshot(&self) -> NetworkConcurrencySnapshot {
        let state = recover_lock(&self.state);
        snapshot(&state)
    }
}

fn condition_ceiling(
    minimum: usize,
    maximum: usize,
    condition: NetworkCondition,
    is_metered: bool,
) -> usize {
    let condition_limit = match condition {
        NetworkCondition::Offline | NetworkCondition::Weak => minimum,
        NetworkCondition::Moderate | NetworkCondition::Unknown => maximum.min(2),
        NetworkCondition::Good => maximum,
    };
    let metered_limit = if is_metered { maximum.min(2) } else { maximum };
    condition_limit.min(metered_limit).max(minimum)
}

fn reduce_concurrency(current: usize, minimum: usize) -> usize {
    if current <= minimum {
        minimum
    } else {
        ((current.saturating_add(1)) / 2).max(minimum)
    }
}

fn ewma(previous: Option<u64>, sample: u64) -> u64 {
    match previous {
        None => sample,
        Some(value) => {
            ((u128::from(value) * 3 + u128::from(sample)) / 4).min(u128::from(u64::MAX)) as u64
        }
    }
}

fn snapshot(state: &ConcurrencyState) -> NetworkConcurrencySnapshot {
    NetworkConcurrencySnapshot {
        current_limit: state.current,
        effective_ceiling: state.ceiling,
        configured_maximum: state.configured_maximum,
        ewma_latency_ms: state.ewma_latency_ms,
        ewma_throughput_bytes_per_sec: state.ewma_throughput_bytes_per_sec,
        total_successes: state.total_successes,
        total_failures: state.total_failures,
        condition: state.condition,
        is_metered: state.is_metered,
        network_available: !matches!(state.condition, NetworkCondition::Offline),
    }
}

/// Endpoint health and circuit-breaker parameters.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct EndpointHealthConfig {
    /// Consecutive transient failures required before cooling an endpoint.
    pub failure_threshold: u32,
    /// Initial cooldown after the threshold is reached.
    pub base_cooldown_ms: u64,
    /// Maximum exponential cooldown.
    pub max_cooldown_ms: u64,
    /// Cooldown used for HTTP 429 when the server omits Retry-After.
    pub rate_limit_cooldown_ms: u64,
}

impl Default for EndpointHealthConfig {
    fn default() -> Self {
        Self {
            failure_threshold: 2,
            base_cooldown_ms: 5_000,
            max_cooldown_ms: 120_000,
            rate_limit_cooldown_ms: 30_000,
        }
    }
}

impl EndpointHealthConfig {
    /// Validates endpoint health settings.
    pub fn validate(self) -> Result<Self, TurboError> {
        if self.failure_threshold == 0
            || self.base_cooldown_ms == 0
            || self.max_cooldown_ms < self.base_cooldown_ms
            || self.rate_limit_cooldown_ms == 0
        {
            return Err(TurboError::InvalidInput(
                "endpoint health configuration is outside its valid range".into(),
            ));
        }
        Ok(self)
    }
}

/// Snapshot of one endpoint's recent health.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct EndpointHealthSnapshot {
    /// Stable caller-defined endpoint ID, not a URL or credential-bearing string.
    pub endpoint_id: String,
    /// Total successful responses observed.
    pub successes: u64,
    /// Total failures that affected endpoint health.
    pub failures: u64,
    /// Consecutive transient failures since the last successful response.
    pub consecutive_failures: u32,
    /// Smoothed response latency in milliseconds.
    pub ewma_latency_ms: Option<u64>,
    /// The time at which this endpoint can be considered out of cooldown.
    pub cooldown_until_epoch_ms: u64,
    /// Longest active server-imposed rate-limit deadline; ordinary success does not shorten it.
    pub rate_limit_until_epoch_ms: u64,
    /// Most recently recorded failure, if any.
    pub last_failure: Option<NetworkFailureKind>,
    /// Whether the last failure permits ordinary failover to another configured endpoint.
    /// This is false for HTTP 429, authentication/authorization failures and cancellations.
    /// A 404 is not a health failure; provider-specific fallback rules decide whether to try another approved mirror.
    pub failover_allowed: bool,
}

/// Result of recording an endpoint failure.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct EndpointFailureAdvice {
    /// Cooldown duration applied to this endpoint, in milliseconds.
    pub cooldown_ms: u64,
    /// Whether the host may consider another already-approved endpoint.
    pub failover_allowed: bool,
}

/// One endpoint candidate ordered by observed availability and latency.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct EndpointCandidate {
    /// Stable caller-defined endpoint ID.
    pub endpoint_id: String,
    /// True when the endpoint is currently outside its cooldown.
    pub available: bool,
    /// Milliseconds remaining in cooldown; zero when available.
    pub cooldown_remaining_ms: u64,
    /// Smoothed latency, when known.
    pub ewma_latency_ms: Option<u64>,
    /// Number of consecutive transient failures.
    pub consecutive_failures: u32,
    /// Whether failover after the endpoint's last failure is allowed by this policy.
    pub failover_allowed: bool,
}

/// Thread-safe endpoint-health table for an explicit, pre-approved endpoint set.
pub struct EndpointHealthTracker {
    config: EndpointHealthConfig,
    entries: Mutex<HashMap<String, EndpointHealthSnapshot>>,
}

impl EndpointHealthTracker {
    /// Creates an empty tracker.
    pub fn new(config: EndpointHealthConfig) -> Result<Self, TurboError> {
        Ok(Self {
            config: config.validate()?,
            entries: Mutex::new(HashMap::new()),
        })
    }

    /// Records a successful response and resets the endpoint's failure streak/cooldown.
    pub fn record_success(
        &self,
        endpoint_id: &str,
        latency_ms: u64,
        now_epoch_ms: u64,
    ) -> Result<EndpointHealthSnapshot, TurboError> {
        validate_endpoint_id(endpoint_id)?;
        let mut entries = recover_lock(&self.entries);
        let entry = entries
            .entry(endpoint_id.to_owned())
            .or_insert_with(|| empty_endpoint(endpoint_id));
        entry.successes = entry.successes.saturating_add(1);
        entry.ewma_latency_ms = Some(ewma(entry.ewma_latency_ms, latency_ms.max(1)));
        let rate_limit_still_active = entry.rate_limit_until_epoch_ms > now_epoch_ms;
        if rate_limit_still_active {
            entry.cooldown_until_epoch_ms = entry
                .cooldown_until_epoch_ms
                .max(entry.rate_limit_until_epoch_ms);
            entry.failover_allowed = false;
        } else {
            entry.consecutive_failures = 0;
            entry.cooldown_until_epoch_ms = 0;
            entry.rate_limit_until_epoch_ms = 0;
            entry.last_failure = None;
            entry.failover_allowed = true;
        }
        Ok(entry.clone())
    }

    /// Records an endpoint failure and returns a conservative failover recommendation.
    ///
    /// HTTP 429 is handled specially: the endpoint is cooled down for Retry-After (or the
    /// configured fallback), and this method explicitly disallows immediate mirror failover.
    /// HTTP 401/403/404 and cancellation do not count as transport-health failures.
    /// A 404 may permit a provider-approved fallback, while 401/403 do not permit mirror failover.
    pub fn record_failure(
        &self,
        endpoint_id: &str,
        failure: NetworkFailureKind,
        retry_after_ms: Option<u64>,
        now_epoch_ms: u64,
    ) -> Result<EndpointFailureAdvice, TurboError> {
        validate_endpoint_id(endpoint_id)?;
        let mut entries = recover_lock(&self.entries);
        let entry = entries
            .entry(endpoint_id.to_owned())
            .or_insert_with(|| empty_endpoint(endpoint_id));

        if failure == NetworkFailureKind::Cancelled {
            entry.last_failure = Some(failure);
            entry.failover_allowed = false;
            return Ok(EndpointFailureAdvice {
                cooldown_ms: entry.cooldown_until_epoch_ms.saturating_sub(now_epoch_ms),
                failover_allowed: false,
            });
        }
        entry.last_failure = Some(failure);

        if let NetworkFailureKind::HttpStatus(429) = failure {
            let cooldown = retry_after_ms
                .unwrap_or(self.config.rate_limit_cooldown_ms)
                .max(1);
            entry.failures = entry.failures.saturating_add(1);
            entry.consecutive_failures = entry.consecutive_failures.saturating_add(1);
            let requested_until = now_epoch_ms.saturating_add(cooldown);
            entry.rate_limit_until_epoch_ms = entry.rate_limit_until_epoch_ms.max(requested_until);
            entry.cooldown_until_epoch_ms = entry
                .cooldown_until_epoch_ms
                .max(entry.rate_limit_until_epoch_ms);
            entry.failover_allowed = false;
            return Ok(EndpointFailureAdvice {
                cooldown_ms: entry.cooldown_until_epoch_ms.saturating_sub(now_epoch_ms),
                failover_allowed: false,
            });
        }

        if matches!(failure, NetworkFailureKind::HttpStatus(401 | 403)) {
            entry.failover_allowed = false;
            return Ok(EndpointFailureAdvice {
                cooldown_ms: entry.cooldown_until_epoch_ms.saturating_sub(now_epoch_ms),
                failover_allowed: false,
            });
        }

        if failure == NetworkFailureKind::HttpStatus(404) {
            let rate_limit_still_active = entry.rate_limit_until_epoch_ms > now_epoch_ms;
            entry.failover_allowed = !rate_limit_still_active;
            return Ok(EndpointFailureAdvice {
                cooldown_ms: entry.cooldown_until_epoch_ms.saturating_sub(now_epoch_ms),
                failover_allowed: entry.failover_allowed,
            });
        }

        if !failure.is_transient() && failure != NetworkFailureKind::InvalidResponse {
            entry.failover_allowed = false;
            return Ok(EndpointFailureAdvice {
                cooldown_ms: entry.cooldown_until_epoch_ms.saturating_sub(now_epoch_ms),
                failover_allowed: false,
            });
        }

        entry.failures = entry.failures.saturating_add(1);
        entry.consecutive_failures = entry.consecutive_failures.saturating_add(1);
        entry.failover_allowed = true;
        let cooldown = if entry.consecutive_failures >= self.config.failure_threshold {
            let exponent = entry
                .consecutive_failures
                .saturating_sub(self.config.failure_threshold)
                .min(31);
            let multiplier = 1u64 << exponent;
            self.config
                .base_cooldown_ms
                .saturating_mul(multiplier)
                .min(self.config.max_cooldown_ms)
        } else {
            0
        };
        if cooldown > 0 {
            let requested_until = now_epoch_ms.saturating_add(cooldown);
            entry.cooldown_until_epoch_ms = entry.cooldown_until_epoch_ms.max(requested_until);
        }
        let rate_limit_still_active = entry.rate_limit_until_epoch_ms > now_epoch_ms;
        if rate_limit_still_active {
            entry.cooldown_until_epoch_ms = entry
                .cooldown_until_epoch_ms
                .max(entry.rate_limit_until_epoch_ms);
            entry.failover_allowed = false;
        }
        Ok(EndpointFailureAdvice {
            cooldown_ms: entry.cooldown_until_epoch_ms.saturating_sub(now_epoch_ms),
            failover_allowed: entry.failover_allowed,
        })
    }

    /// Returns a snapshot for an endpoint, if it has been observed.
    pub fn snapshot(
        &self,
        endpoint_id: &str,
    ) -> Result<Option<EndpointHealthSnapshot>, TurboError> {
        validate_endpoint_id(endpoint_id)?;
        Ok(recover_lock(&self.entries).get(endpoint_id).cloned())
    }

    /// Ranks caller-supplied endpoints for an initial selection; it never discovers mirrors.
    ///
    /// Available endpoints come first, then endpoints with the shortest cooldown. Within
    /// each group, lower observed latency and fewer recent failures are preferred. This
    /// method does not decide whether a failed request may switch mirrors. After a failure,
    /// use [`Self::rank_fallback_endpoints`] so 429 and authorization restrictions are enforced.
    pub fn rank_endpoints(
        &self,
        endpoint_ids: &[String],
        now_epoch_ms: u64,
    ) -> Result<Vec<EndpointCandidate>, TurboError> {
        let mut seen = std::collections::HashSet::new();
        for id in endpoint_ids {
            validate_endpoint_id(id)?;
            if !seen.insert(id.as_str()) {
                return Err(TurboError::InvalidInput(
                    "endpoint IDs supplied for ranking must be unique".into(),
                ));
            }
        }

        let entries = recover_lock(&self.entries);
        let mut ranked = endpoint_ids
            .iter()
            .enumerate()
            .map(|(index, id)| {
                let health = entries
                    .get(id)
                    .cloned()
                    .unwrap_or_else(|| empty_endpoint(id));
                let remaining = health.cooldown_until_epoch_ms.saturating_sub(now_epoch_ms);
                (
                    index,
                    EndpointCandidate {
                        endpoint_id: id.clone(),
                        available: remaining == 0,
                        cooldown_remaining_ms: remaining,
                        ewma_latency_ms: health.ewma_latency_ms,
                        consecutive_failures: health.consecutive_failures,
                        failover_allowed: health.failover_allowed,
                    },
                )
            })
            .collect::<Vec<_>>();
        ranked.sort_by(|(left_index, left), (right_index, right)| {
            let left_latency = left.ewma_latency_ms.unwrap_or(u64::MAX);
            let right_latency = right.ewma_latency_ms.unwrap_or(u64::MAX);
            (!left.available)
                .cmp(&(!right.available))
                .then_with(|| left.cooldown_remaining_ms.cmp(&right.cooldown_remaining_ms))
                .then_with(|| left.consecutive_failures.cmp(&right.consecutive_failures))
                .then_with(|| left_latency.cmp(&right_latency))
                .then_with(|| left_index.cmp(right_index))
        });
        Ok(ranked.into_iter().map(|(_, candidate)| candidate).collect())
    }

    /// Returns approved fallback endpoints only when the failed endpoint permits failover.
    ///
    /// `Ok(None)` means the host must not switch mirrors for this failure. This applies to
    /// HTTP 429 until its server-imposed cooldown expires, authentication/authorization
    /// failures, cancellations and other failures marked non-fallback. A 404 may return
    /// candidates, but the provider adapter must still apply its content-specific fallback
    /// rules. The failed endpoint itself is excluded from the returned candidate list.
    pub fn rank_fallback_endpoints(
        &self,
        failed_endpoint_id: &str,
        candidate_endpoint_ids: &[String],
        now_epoch_ms: u64,
    ) -> Result<Option<Vec<EndpointCandidate>>, TurboError> {
        validate_endpoint_id(failed_endpoint_id)?;
        let failed = self.snapshot(failed_endpoint_id)?.ok_or_else(|| {
            TurboError::InvalidInput(
                "record the failed endpoint result before requesting fallback candidates".into(),
            )
        })?;

        let active_rate_limit = failed.rate_limit_until_epoch_ms > now_epoch_ms;
        let rate_limit_has_expired = failed.rate_limit_until_epoch_ms > 0
            && failed.rate_limit_until_epoch_ms <= now_epoch_ms;
        let failure_allows_fallback_after_cooldown = matches!(
            failed.last_failure,
            Some(
                NetworkFailureKind::Dns
                    | NetworkFailureKind::Connect
                    | NetworkFailureKind::Timeout
                    | NetworkFailureKind::InvalidResponse
                    | NetworkFailureKind::HttpStatus(404 | 408 | 429 | 500 | 502 | 503 | 504)
            )
        );
        let failover_allowed = failed.failover_allowed
            || (rate_limit_has_expired && failure_allows_fallback_after_cooldown);
        if active_rate_limit || !failover_allowed {
            return Ok(None);
        }

        let fallback_ids = candidate_endpoint_ids
            .iter()
            .filter(|candidate| candidate.as_str() != failed_endpoint_id)
            .cloned()
            .collect::<Vec<_>>();
        Ok(Some(self.rank_endpoints(&fallback_ids, now_epoch_ms)?))
    }
}

fn empty_endpoint(endpoint_id: &str) -> EndpointHealthSnapshot {
    EndpointHealthSnapshot {
        endpoint_id: endpoint_id.to_owned(),
        successes: 0,
        failures: 0,
        consecutive_failures: 0,
        ewma_latency_ms: None,
        cooldown_until_epoch_ms: 0,
        rate_limit_until_epoch_ms: 0,
        last_failure: None,
        failover_allowed: true,
    }
}

fn validate_endpoint_id(endpoint_id: &str) -> Result<(), TurboError> {
    if endpoint_id.trim().is_empty()
        || endpoint_id.len() > 128
        || endpoint_id.chars().any(char::is_control)
    {
        return Err(TurboError::InvalidInput(
            "endpoint ID must be 1..=128 UTF-8 bytes without control characters".into(),
        ));
    }
    Ok(())
}

fn recover_lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn endpoint_ids() -> Vec<String> {
        vec!["mirror-a".into(), "mirror-b".into(), "mirror-c".into()]
    }

    #[test]
    fn retry_is_bounded_and_only_for_idempotent_transient_failures() {
        let policy = RetryPolicy::default();
        assert!(matches!(
            policy.decide(1, NetworkFailureKind::Timeout, None, true, 7),
            RetryDecision::RetryAfter(_)
        ));
        assert_eq!(
            policy.decide(1, NetworkFailureKind::Timeout, None, false, 7),
            RetryDecision::Stop
        );
        assert_eq!(
            policy.decide(3, NetworkFailureKind::Timeout, None, true, 7),
            RetryDecision::Stop
        );
        assert_eq!(
            policy.decide(1, NetworkFailureKind::HttpStatus(404), None, true, 7),
            RetryDecision::Stop
        );
    }

    #[test]
    fn rate_limit_uses_retry_after_and_never_becomes_an_immediate_retry() {
        let policy = RetryPolicy::default();
        assert_eq!(
            policy.decide(
                1,
                NetworkFailureKind::HttpStatus(429),
                Some(91_000),
                true,
                1
            ),
            RetryDecision::CooldownFor(Duration::from_millis(91_000))
        );
        assert_eq!(
            policy.decide(1, NetworkFailureKind::HttpStatus(429), None, true, 1),
            RetryDecision::CooldownFor(Duration::from_millis(30_000))
        );
    }

    #[test]
    fn retry_after_from_server_is_never_shortened_by_local_backoff() {
        let policy = RetryPolicy::default();
        assert_eq!(
            policy.decide(
                1,
                NetworkFailureKind::HttpStatus(503),
                Some(15_000),
                true,
                4
            ),
            RetryDecision::RetryAfter(Duration::from_millis(15_000))
        );
    }

    #[test]
    fn deterministic_jitter_is_stable_and_inside_the_configured_band() {
        let first = apply_deterministic_jitter(1_000, 20, 42);
        let second = apply_deterministic_jitter(1_000, 20, 42);
        assert_eq!(first, second);
        assert!((800..=1_200).contains(&first));
    }

    #[test]
    fn jitter_never_exceeds_the_configured_maximum_delay() {
        let policy = RetryPolicy {
            max_attempts: 8,
            base_delay_ms: 1_000,
            max_delay_ms: 1_000,
            jitter_percent: 50,
            rate_limit_fallback_ms: 30_000,
        };
        for seed in 0..100 {
            let RetryDecision::RetryAfter(delay) =
                policy.decide(2, NetworkFailureKind::Timeout, None, true, seed)
            else {
                panic!("expected a retry recommendation");
            };
            assert!(delay.as_millis() <= 1_000);
        }
    }

    #[test]
    fn invalid_retry_configuration_is_rejected() {
        assert!(RetryPolicy {
            max_attempts: 0,
            ..RetryPolicy::default()
        }
        .validate()
        .is_err());
        assert!(RetryPolicy {
            jitter_percent: 51,
            ..RetryPolicy::default()
        }
        .validate()
        .is_err());
        assert!(RetryPolicy {
            max_delay_ms: 100,
            ..RetryPolicy::default()
        }
        .validate()
        .is_err());
    }

    #[test]
    fn adaptive_controller_ramps_up_slowly_after_successes() {
        let config = AdaptiveConcurrencyConfig {
            initial_concurrency: 1,
            ..AdaptiveConcurrencyConfig::for_maximum(4).expect("valid config")
        };
        let controller = AdaptiveConcurrencyController::new(config).expect("controller");
        controller.apply_condition(NetworkCondition::Good, false);
        for _ in 0..7 {
            assert_eq!(controller.record_success(200, 64_000).current_limit, 1);
        }
        assert_eq!(controller.record_success(200, 64_000).current_limit, 2);
        assert_eq!(
            controller.snapshot().ewma_throughput_bytes_per_sec,
            Some(320_000)
        );
    }

    #[test]
    fn weak_network_and_metered_network_cap_concurrency() {
        let controller = AdaptiveConcurrencyController::new(
            AdaptiveConcurrencyConfig::for_maximum(4).expect("valid config"),
        )
        .expect("controller");
        assert_eq!(
            controller
                .apply_condition(NetworkCondition::Weak, false)
                .current_limit,
            1
        );
        assert_eq!(
            controller
                .apply_condition(NetworkCondition::Good, true)
                .current_limit,
            1
        );
        assert_eq!(
            controller
                .apply_condition(NetworkCondition::Good, false)
                .current_limit,
            1
        );
    }

    #[test]
    fn fast_successes_gradually_restore_concurrency_after_a_failure() {
        let controller = AdaptiveConcurrencyController::new(
            AdaptiveConcurrencyConfig::for_maximum(4).expect("valid config"),
        )
        .expect("controller");
        controller.record_failure(NetworkFailureKind::Timeout);
        assert_eq!(controller.snapshot().current_limit, 2);
        for _ in 0..8 {
            controller.record_success(100, 8_000);
        }
        assert_eq!(controller.snapshot().current_limit, 3);
    }

    #[test]
    fn very_slow_success_reduces_concurrency() {
        let controller = AdaptiveConcurrencyController::new(
            AdaptiveConcurrencyConfig::for_maximum(4).expect("valid config"),
        )
        .expect("controller");
        assert_eq!(controller.record_success(3_000, 1_000).current_limit, 2);
    }

    #[test]
    fn non_congestion_client_errors_do_not_reduce_concurrency() {
        let controller = AdaptiveConcurrencyController::new(
            AdaptiveConcurrencyConfig::for_maximum(4).expect("valid config"),
        )
        .expect("controller");
        assert_eq!(
            controller
                .record_failure(NetworkFailureKind::HttpStatus(403))
                .current_limit,
            4
        );
        assert_eq!(
            controller
                .record_failure(NetworkFailureKind::Cancelled)
                .current_limit,
            4
        );
    }

    #[test]
    fn endpoint_circuit_breaker_applies_exponential_cooldown() {
        let tracker = EndpointHealthTracker::new(EndpointHealthConfig::default()).expect("tracker");
        let first = tracker
            .record_failure("mirror-a", NetworkFailureKind::Timeout, None, 1_000)
            .expect("record first failure");
        assert_eq!(first.cooldown_ms, 0);
        let second = tracker
            .record_failure("mirror-a", NetworkFailureKind::Timeout, None, 2_000)
            .expect("record second failure");
        assert_eq!(second.cooldown_ms, 5_000);
        let third = tracker
            .record_failure("mirror-a", NetworkFailureKind::Connect, None, 3_000)
            .expect("record third failure");
        assert_eq!(third.cooldown_ms, 10_000);
    }

    #[test]
    fn successful_endpoint_resets_cooldown_and_updates_latency() {
        let tracker = EndpointHealthTracker::new(EndpointHealthConfig::default()).expect("tracker");
        tracker
            .record_failure("mirror-a", NetworkFailureKind::Timeout, None, 1_000)
            .unwrap();
        tracker
            .record_failure("mirror-a", NetworkFailureKind::Timeout, None, 2_000)
            .unwrap();
        let recovered = tracker
            .record_success("mirror-a", 120, 3_000)
            .expect("success");
        assert_eq!(recovered.consecutive_failures, 0);
        assert_eq!(recovered.cooldown_until_epoch_ms, 0);
        assert_eq!(recovered.ewma_latency_ms, Some(120));
    }

    #[test]
    fn endpoint_ranking_prefers_available_low_latency_mirrors() {
        let tracker = EndpointHealthTracker::new(EndpointHealthConfig::default()).expect("tracker");
        tracker.record_success("mirror-a", 800, 1_000).unwrap();
        tracker.record_success("mirror-b", 120, 1_000).unwrap();
        tracker
            .record_failure("mirror-c", NetworkFailureKind::Timeout, None, 1_000)
            .unwrap();
        tracker
            .record_failure("mirror-c", NetworkFailureKind::Timeout, None, 1_001)
            .unwrap();
        let ranked = tracker
            .rank_endpoints(&endpoint_ids(), 1_002)
            .expect("rank endpoints");
        assert_eq!(ranked[0].endpoint_id, "mirror-b");
        assert_eq!(ranked[1].endpoint_id, "mirror-a");
        assert_eq!(ranked[2].endpoint_id, "mirror-c");
        assert!(!ranked[2].available);
    }

    #[test]
    fn initial_health_ranking_keeps_rate_limited_endpoint_marked_unavailable() {
        let tracker = EndpointHealthTracker::new(EndpointHealthConfig::default()).expect("tracker");
        let advice = tracker
            .record_failure(
                "mirror-a",
                NetworkFailureKind::HttpStatus(429),
                Some(45_000),
                1_000,
            )
            .expect("rate limit");
        assert_eq!(advice.cooldown_ms, 45_000);
        assert!(!advice.failover_allowed);
        let ranked = tracker
            .rank_endpoints(&endpoint_ids(), 2_000)
            .expect("rank");
        assert_eq!(ranked[0].endpoint_id, "mirror-b");
        assert!(
            !ranked
                .iter()
                .find(|item| item.endpoint_id == "mirror-a")
                .unwrap()
                .failover_allowed
        );
    }

    #[test]
    fn successful_probe_does_not_clear_an_unexpired_rate_limit_cooldown() {
        let tracker = EndpointHealthTracker::new(EndpointHealthConfig::default()).expect("tracker");
        tracker
            .record_failure(
                "mirror-a",
                NetworkFailureKind::HttpStatus(429),
                Some(30_000),
                1_000,
            )
            .expect("rate limit");
        let after_success = tracker
            .record_success("mirror-a", 120, 10_000)
            .expect("probe success");
        assert_eq!(after_success.cooldown_until_epoch_ms, 31_000);
        assert!(!after_success.failover_allowed);
        let after_expiry = tracker
            .record_success("mirror-a", 110, 32_000)
            .expect("later success");
        assert_eq!(after_expiry.cooldown_until_epoch_ms, 0);
        assert!(after_expiry.failover_allowed);
    }

    #[test]
    fn later_transport_failure_cannot_lift_an_active_server_rate_limit() {
        let tracker = EndpointHealthTracker::new(EndpointHealthConfig::default()).expect("tracker");
        tracker
            .record_failure(
                "mirror-a",
                NetworkFailureKind::HttpStatus(429),
                Some(30_000),
                1_000,
            )
            .expect("rate limit");
        let advice = tracker
            .record_failure("mirror-a", NetworkFailureKind::Timeout, None, 10_000)
            .expect("timeout during cooldown");
        assert_eq!(advice.cooldown_ms, 21_000);
        assert!(!advice.failover_allowed);
        let snapshot = tracker.snapshot("mirror-a").unwrap().unwrap();
        assert_eq!(snapshot.rate_limit_until_epoch_ms, 31_000);
    }

    #[test]
    fn authentication_and_not_found_statuses_do_not_mark_a_mirror_unhealthy() {
        let tracker = EndpointHealthTracker::new(EndpointHealthConfig::default()).expect("tracker");
        for status in [401, 403, 404] {
            let advice = tracker
                .record_failure(
                    "mirror-a",
                    NetworkFailureKind::HttpStatus(status),
                    None,
                    1_000,
                )
                .expect("record HTTP status");
            assert_eq!(advice.cooldown_ms, 0);
            assert_eq!(advice.failover_allowed, status == 404);
        }
    }

    #[test]
    fn client_error_and_cancellation_do_not_short_circuit_active_rate_limit() {
        let tracker = EndpointHealthTracker::new(EndpointHealthConfig::default()).expect("tracker");
        tracker
            .record_failure(
                "mirror-a",
                NetworkFailureKind::HttpStatus(429),
                Some(25_000),
                1_000,
            )
            .expect("rate limit");
        let client_error = tracker
            .record_failure("mirror-a", NetworkFailureKind::HttpStatus(403), None, 5_000)
            .expect("authorization failure");
        assert_eq!(client_error.cooldown_ms, 21_000);
        assert!(!client_error.failover_allowed);
        let cancelled = tracker
            .record_failure("mirror-a", NetworkFailureKind::Cancelled, None, 8_000)
            .expect("cancelled request");
        assert_eq!(cancelled.cooldown_ms, 18_000);
        assert!(!cancelled.failover_allowed);
    }

    #[test]
    fn rate_limit_blocks_fallback_until_server_cooldown_expires() {
        let tracker = EndpointHealthTracker::new(EndpointHealthConfig::default()).expect("tracker");
        let ids = endpoint_ids();
        tracker
            .record_failure(
                "mirror-a",
                NetworkFailureKind::HttpStatus(429),
                Some(10_000),
                1_000,
            )
            .expect("rate limit");

        assert!(tracker
            .rank_fallback_endpoints("mirror-a", &ids, 5_000)
            .expect("fallback check")
            .is_none());

        let fallback = tracker
            .rank_fallback_endpoints("mirror-a", &ids, 11_001)
            .expect("expired fallback check")
            .expect("cooldown has expired");
        assert!(fallback
            .iter()
            .all(|candidate| candidate.endpoint_id != "mirror-a"));
    }

    #[test]
    fn authorization_blocks_fallback_but_not_found_can_use_provider_rules() {
        let tracker = EndpointHealthTracker::new(EndpointHealthConfig::default()).expect("tracker");
        let ids = endpoint_ids();
        tracker
            .record_failure("mirror-a", NetworkFailureKind::HttpStatus(403), None, 1_000)
            .expect("authorization failure");
        assert!(tracker
            .rank_fallback_endpoints("mirror-a", &ids, 2_000)
            .expect("authorization fallback check")
            .is_none());

        tracker
            .record_failure("mirror-b", NetworkFailureKind::HttpStatus(404), None, 1_000)
            .expect("not found");
        let fallback = tracker
            .rank_fallback_endpoints("mirror-b", &ids, 2_000)
            .expect("not-found fallback check")
            .expect("provider may decide to fallback");
        assert!(fallback
            .iter()
            .all(|candidate| candidate.endpoint_id != "mirror-b"));
    }

    #[test]
    fn cancellation_is_recorded_as_non_fallback_state() {
        let tracker = EndpointHealthTracker::new(EndpointHealthConfig::default()).expect("tracker");
        tracker
            .record_failure("mirror-a", NetworkFailureKind::Cancelled, None, 1_000)
            .expect("cancelled request");
        let snapshot = tracker
            .snapshot("mirror-a")
            .expect("snapshot")
            .expect("entry");
        assert_eq!(snapshot.last_failure, Some(NetworkFailureKind::Cancelled));
        assert!(!snapshot.failover_allowed);
        assert!(tracker
            .rank_fallback_endpoints("mirror-a", &endpoint_ids(), 2_000)
            .expect("fallback check")
            .is_none());
    }

    #[test]
    fn endpoint_ids_must_be_valid_and_unique_for_ranking() {
        let tracker = EndpointHealthTracker::new(EndpointHealthConfig::default()).expect("tracker");
        assert!(tracker.snapshot("bad\nname").is_err());
        let duplicate = vec!["mirror-a".to_owned(), "mirror-a".to_owned()];
        assert!(tracker.rank_endpoints(&duplicate, 0).is_err());
    }
}
