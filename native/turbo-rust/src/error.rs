use std::fmt::{Display, Formatter};
use std::io;

/// Errors returned by the Turbo core.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum TurboError {
    /// A filesystem operation failed.
    Io(String),
    /// A caller supplied invalid configuration or input.
    InvalidInput(String),
    /// A resource loader failed.
    Fetch(String),
    /// A cache miss occurred while the host reported no usable network.
    NetworkUnavailable,
    /// Writing a verified cache hit to the caller's output sink failed.
    Output(String),
}

impl Display for TurboError {
    fn fmt(&self, formatter: &mut Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::Io(message) => write!(formatter, "Turbo I/O error: {message}"),
            Self::InvalidInput(message) => write!(formatter, "Invalid Turbo input: {message}"),
            Self::Fetch(message) => write!(formatter, "Turbo resource fetch failed: {message}"),
            Self::NetworkUnavailable => write!(formatter, "Turbo network is unavailable"),
            Self::Output(message) => write!(formatter, "Turbo output sink failed: {message}"),
        }
    }
}

impl std::error::Error for TurboError {}

impl From<io::Error> for TurboError {
    fn from(error: io::Error) -> Self {
        Self::Io(error.to_string())
    }
}
