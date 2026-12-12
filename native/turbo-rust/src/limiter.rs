use crate::RequestPriority;
use std::sync::atomic::{AtomicU8, Ordering};
use std::sync::{Arc, Condvar, Mutex, MutexGuard};

#[derive(Debug)]
struct Waiter {
    ticket: u64,
    priority: Arc<AtomicU8>,
}

#[derive(Debug)]
struct GateState {
    limit: usize,
    active: usize,
    next_ticket: u64,
    waiters: Vec<Waiter>,
}

#[derive(Debug)]
pub(crate) struct ConcurrencyLimiter {
    state: Mutex<GateState>,
    changed: Condvar,
}

impl ConcurrencyLimiter {
    pub(crate) fn new(limit: usize) -> Arc<Self> {
        Arc::new(Self {
            state: Mutex::new(GateState {
                limit,
                active: 0,
                next_ticket: 1,
                waiters: Vec::new(),
            }),
            changed: Condvar::new(),
        })
    }

    pub(crate) fn acquire(self: &Arc<Self>, priority: Arc<AtomicU8>) -> RequestPermit {
        let mut state = recover_lock(&self.state);
        let ticket = state.next_ticket;
        state.next_ticket = state.next_ticket.wrapping_add(1).max(1);
        state.waiters.push(Waiter { ticket, priority });
        self.changed.notify_all();

        loop {
            let first_ticket = state
                .waiters
                .iter()
                .min_by_key(|waiter| (waiter.priority.load(Ordering::Acquire), waiter.ticket))
                .map(|waiter| waiter.ticket);

            if state.active < state.limit && first_ticket == Some(ticket) {
                state.waiters.retain(|waiter| waiter.ticket != ticket);
                state.active += 1;
                return RequestPermit {
                    limiter: Arc::clone(self),
                };
            }

            state = self
                .changed
                .wait(state)
                .unwrap_or_else(|poisoned| poisoned.into_inner());
        }
    }

    /// Wakes queued callers after an in-flight request has been promoted.
    pub(crate) fn notify_priority_change(&self) {
        let _state = recover_lock(&self.state);
        self.changed.notify_all();
    }

    pub(crate) fn set_limit(&self, limit: usize) {
        let mut state = recover_lock(&self.state);
        state.limit = limit.max(1);
        self.changed.notify_all();
    }

    pub(crate) fn snapshot(&self) -> (usize, usize) {
        let state = recover_lock(&self.state);
        (state.active, state.waiters.len())
    }
}

pub(crate) struct RequestPermit {
    limiter: Arc<ConcurrencyLimiter>,
}

impl Drop for RequestPermit {
    fn drop(&mut self) {
        let mut state = recover_lock(&self.limiter.state);
        state.active = state.active.saturating_sub(1);
        self.limiter.changed.notify_all();
    }
}

/// Creates a priority value shared by a queued request and its coalesced callers.
pub(crate) fn priority_token(priority: RequestPriority) -> Arc<AtomicU8> {
    Arc::new(AtomicU8::new(priority as u8))
}

fn recover_lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}
