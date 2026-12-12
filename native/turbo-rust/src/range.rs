use crate::TurboError;

/// One inclusive HTTP byte range for a source that explicitly supports Range requests.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct ByteRange {
    start: u64,
    end_inclusive: u64,
}

impl ByteRange {
    /// Creates a single bounded range and rejects overflow or an oversized request.
    pub fn new(start: u64, end_inclusive: u64, max_bytes: u64) -> Result<Self, TurboError> {
        if start > end_inclusive {
            return Err(TurboError::InvalidInput(
                "byte range start must not exceed its inclusive end".into(),
            ));
        }
        let length = (end_inclusive - start).checked_add(1).ok_or_else(|| {
            TurboError::InvalidInput("byte range length exceeds the supported integer range".into())
        })?;
        if max_bytes == 0 || length > max_bytes {
            return Err(TurboError::InvalidInput(
                "byte range exceeds the configured per-request limit".into(),
            ));
        }
        Ok(Self {
            start,
            end_inclusive,
        })
    }

    /// Returns the first byte offset, inclusive.
    pub fn start(self) -> u64 {
        self.start
    }

    /// Returns the last byte offset, inclusive.
    pub fn end_inclusive(self) -> u64 {
        self.end_inclusive
    }

    /// Returns the expected response-body length in bytes.
    pub fn expected_length(self) -> u64 {
        self.end_inclusive - self.start + 1
    }

    /// Returns the value for one HTTP `Range` header.
    pub fn header_value(self) -> String {
        format!("bytes={}-{}", self.start, self.end_inclusive)
    }

    /// Validates response metadata before the host appends a partial response to a file.
    ///
    /// HTTP 200 means the server ignored the Range request; the caller must treat the body
    /// as a complete representation or discard it. HTTP 416 is reported separately.
    /// HTTP 206 is accepted only when Content-Range exactly matches the requested offsets.
    pub fn validate_response(
        self,
        status_code: u16,
        content_range: Option<&str>,
        content_length: Option<u64>,
    ) -> Result<ByteRangeResponse, TurboError> {
        match status_code {
            200 => Ok(ByteRangeResponse::RangeIgnored),
            206 => {
                let header = content_range.ok_or_else(|| {
                    TurboError::InvalidInput(
                        "206 Partial Content response is missing Content-Range".into(),
                    )
                })?;
                let (start, end, total) = parse_content_range(header)?;
                if start != self.start || end != self.end_inclusive {
                    return Err(TurboError::InvalidInput(
                        "Content-Range does not match the requested byte range".into(),
                    ));
                }
                if total.is_some_and(|total_bytes| end >= total_bytes) {
                    return Err(TurboError::InvalidInput(
                        "Content-Range end is outside the declared representation length".into(),
                    ));
                }
                if let Some(actual_length) = content_length {
                    if actual_length != self.expected_length() {
                        return Err(TurboError::InvalidInput(
                            "Content-Length does not match the requested byte range".into(),
                        ));
                    }
                }
                Ok(ByteRangeResponse::PartialContent {
                    total_length: total,
                    body_length: self.expected_length(),
                })
            }
            416 => Ok(ByteRangeResponse::NotSatisfiable),
            other => Err(TurboError::InvalidInput(format!(
                "HTTP status {other} is not a valid response to this byte-range request"
            ))),
        }
    }
}

/// Validated result of one HTTP byte-range response.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ByteRangeResponse {
    /// The server returned the exact requested bytes in a 206 response.
    PartialContent {
        /// Total representation length, if the server provided it instead of `*`.
        total_length: Option<u64>,
        /// Exact body length expected for this range.
        body_length: u64,
    },
    /// The server ignored Range and returned 200; this body is not a partial segment.
    RangeIgnored,
    /// The requested interval is outside the representation or the resource changed.
    NotSatisfiable,
}

impl ByteRangeResponse {
    /// Verifies the number of bytes actually read before a partial body is appended.
    ///
    /// Metadata such as `Content-Length` is not sufficient when the response is streamed:
    /// the transport may terminate early. `RangeIgnored` and `NotSatisfiable` are not
    /// appendable partial responses and therefore return an error.
    pub fn verify_body_length(self, actual_bytes: u64) -> Result<(), TurboError> {
        match self {
            Self::PartialContent { body_length, .. } if actual_bytes == body_length => Ok(()),
            Self::PartialContent { body_length, .. } => Err(TurboError::InvalidInput(format!(
                "partial response body length mismatch: expected {body_length}, received {actual_bytes}"
            ))),
            Self::RangeIgnored => Err(TurboError::InvalidInput(
                "server ignored Range; a complete response must not be appended as a partial body".into(),
            )),
            Self::NotSatisfiable => Err(TurboError::InvalidInput(
                "unsatisfiable byte range has no partial body to append".into(),
            )),
        }
    }
}

fn parse_content_range(value: &str) -> Result<(u64, u64, Option<u64>), TurboError> {
    let (unit, range_and_total) = value
        .trim()
        .split_once(' ')
        .ok_or_else(|| TurboError::InvalidInput("Content-Range header is malformed".into()))?;
    if !unit.eq_ignore_ascii_case("bytes") {
        return Err(TurboError::InvalidInput(
            "Content-Range unit must be bytes".into(),
        ));
    }
    if range_and_total.contains(',') {
        return Err(TurboError::InvalidInput(
            "Multipart Content-Range responses are not supported".into(),
        ));
    }
    let (range, total) = range_and_total.split_once('/').ok_or_else(|| {
        TurboError::InvalidInput("Content-Range header is missing its total length".into())
    })?;
    let (start, end) = range.split_once('-').ok_or_else(|| {
        TurboError::InvalidInput("Content-Range header is missing its byte interval".into())
    })?;
    let start = parse_decimal(start, "Content-Range start")?;
    let end = parse_decimal(end, "Content-Range end")?;
    if start > end {
        return Err(TurboError::InvalidInput(
            "Content-Range start must not exceed its end".into(),
        ));
    }
    let total = if total == "*" {
        None
    } else {
        let parsed = parse_decimal(total, "Content-Range total")?;
        if parsed == 0 || end >= parsed {
            return Err(TurboError::InvalidInput(
                "Content-Range total is inconsistent with its byte interval".into(),
            ));
        }
        Some(parsed)
    };
    Ok((start, end, total))
}

fn parse_decimal(value: &str, label: &str) -> Result<u64, TurboError> {
    if value.is_empty() || !value.bytes().all(|byte| byte.is_ascii_digit()) {
        return Err(TurboError::InvalidInput(format!(
            "{label} is not an unsigned decimal"
        )));
    }
    value
        .parse::<u64>()
        .map_err(|_| TurboError::InvalidInput(format!("{label} exceeds the supported range")))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn creates_a_bounded_range_and_formats_the_header() {
        let range = ByteRange::new(1_000, 1_999, 1_000).expect("valid range");
        assert_eq!(range.expected_length(), 1_000);
        assert_eq!(range.header_value(), "bytes=1000-1999");
    }

    #[test]
    fn rejects_reversed_overflowed_and_oversized_ranges() {
        assert!(ByteRange::new(10, 9, 100).is_err());
        assert!(ByteRange::new(0, u64::MAX, u64::MAX).is_err());
        assert!(ByteRange::new(0, 100, 100).is_err());
        assert!(ByteRange::new(0, 0, 0).is_err());
    }

    #[test]
    fn accepts_an_exact_partial_content_response() {
        let range = ByteRange::new(100, 199, 100).expect("valid range");
        assert_eq!(
            range.validate_response(206, Some("bytes 100-199/1000"), Some(100)),
            Ok(ByteRangeResponse::PartialContent {
                total_length: Some(1_000),
                body_length: 100,
            })
        );
    }

    #[test]
    fn accepts_unknown_total_length_when_offsets_match() {
        let range = ByteRange::new(0, 15, 16).expect("valid range");
        assert_eq!(
            range.validate_response(206, Some("bytes 0-15/*"), None),
            Ok(ByteRangeResponse::PartialContent {
                total_length: None,
                body_length: 16,
            })
        );
    }

    #[test]
    fn treats_200_as_a_full_response_not_a_partial_segment() {
        let range = ByteRange::new(0, 15, 16).expect("valid range");
        assert_eq!(
            range.validate_response(200, None, Some(4_000)),
            Ok(ByteRangeResponse::RangeIgnored)
        );
    }

    #[test]
    fn identifies_unsatisfiable_range_responses() {
        let range = ByteRange::new(0, 15, 16).expect("valid range");
        assert_eq!(
            range.validate_response(416, None, None),
            Ok(ByteRangeResponse::NotSatisfiable)
        );
    }

    #[test]
    fn verifies_actual_streamed_partial_body_length() {
        let range = ByteRange::new(0, 15, 16).expect("valid range");
        let response = range
            .validate_response(206, Some("bytes 0-15/100"), None)
            .expect("valid partial metadata");
        assert_eq!(response.verify_body_length(16), Ok(()));
        assert!(response.verify_body_length(15).is_err());
        assert!(response.verify_body_length(17).is_err());
    }

    #[test]
    fn never_allows_full_or_unsatisfiable_responses_to_be_appended_as_partial() {
        let range = ByteRange::new(0, 15, 16).expect("valid range");
        let ignored = range
            .validate_response(200, None, Some(100))
            .expect("range ignored");
        let unsatisfiable = range
            .validate_response(416, None, None)
            .expect("not satisfiable");
        assert!(ignored.verify_body_length(100).is_err());
        assert!(unsatisfiable.verify_body_length(0).is_err());
    }

    #[test]
    fn rejects_partial_responses_with_missing_or_mismatched_metadata() {
        let range = ByteRange::new(0, 15, 16).expect("valid range");
        assert!(range.validate_response(206, None, Some(16)).is_err());
        assert!(range
            .validate_response(206, Some("bytes 1-16/100"), Some(16))
            .is_err());
        assert!(range
            .validate_response(206, Some("bytes 0-15/100"), Some(15))
            .is_err());
        assert!(range
            .validate_response(206, Some("items 0-15/100"), Some(16))
            .is_err());
        assert!(range
            .validate_response(206, Some("bytes 0-15/10"), Some(16))
            .is_err());
    }

    #[test]
    fn rejects_multipart_and_malformed_content_range_values() {
        let range = ByteRange::new(0, 15, 16).expect("valid range");
        assert!(range
            .validate_response(206, Some("bytes 0-7/100, 20-27/100"), None)
            .is_err());
        assert!(range
            .validate_response(206, Some("bytes 0-15"), None)
            .is_err());
        assert!(range
            .validate_response(206, Some("bytes -15/100"), None)
            .is_err());
        assert!(range
            .validate_response(206, Some("bytes 0-x/100"), None)
            .is_err());
    }
}
