//! Shared Rust mobile core exposed to Kotlin/Android via UniFFI (`0.29.5`).
//!
//! Wraps `vag-uds-transport::link` framing/reassembly, `vag-uds-client` read-only
//! guard rules and pure PDU helpers, and `vag-data-profile` `.vagprofile` bundle
//! verification, measurement scaling, and ODX-scoped DTC decoding.

use std::sync::{Arc, Mutex};

use vag_uds_client::{UdsError, guard};
use vag_uds_transport::link;

uniffi::setup_scaffolding!();

mod profile;
pub use profile::*;

/// ISO 14229-1 DiagnosticSessionControl service identifier.
const SID_DIAGNOSTIC_SESSION_CONTROL: u8 = 0x10;
/// ISO 14229-1 programmingSession subfunction (always forbidden on read-only links).
const SUBFUNCTION_PROGRAMMING_SESSION: u8 = 0x02;
/// ISO 14229-1 suppressPosRspMsgIndicationBit (bit 7).
const SUPPRESS_POSITIVE_RESPONSE: u8 = 0x80;
/// ISO 14229-1 ReadDTCInformation service identifier (`0x19`) + subfunction `reportDTCByStatusMask` (`0x02`).
const SID_READ_DTC_INFORMATION: u8 = 0x19;
const SUBFUNCTION_REPORT_DTC_BY_STATUS_MASK: u8 = 0x02;

/// Errors surfaced across the UniFFI boundary to mobile callers.
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum MobileCoreError {
	#[error("service 0x{sid:02X} is forbidden on this read-only link")]
	ForbiddenService { sid: u8 },
	#[error("programming session (0x10 0x02) is forbidden on this link")]
	ProgrammingSessionForbidden,
	#[error("request length {len} exceeds maximum {max} bytes")]
	RequestTooLong { len: u32, max: u32 },
	#[error("subscription period {period_ms} ms is below minimum {min_period_ms} ms")]
	PeriodTooShort { period_ms: u16, min_period_ms: u16 },
	#[error("link protocol error: {detail}")]
	LinkProtocol { detail: String },
	#[error("profile error: {detail}")]
	Profile { detail: String },
	#[error("UDS error: {detail}")]
	Uds { detail: String },
}

/// Planner scheduling priority for a board-side subscription.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum SubscriptionPriority {
	Normal,
	Timing,
}

impl From<SubscriptionPriority> for link::Priority {
	fn from(value: SubscriptionPriority) -> Self {
		match value {
			SubscriptionPriority::Normal => link::Priority::Normal,
			SubscriptionPriority::Timing => link::Priority::Timing,
		}
	}
}

/// Board-side radio guard limits shared with the mobile client.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct GuardLimits {
	pub max_request_bytes: u32,
	pub max_subscriptions: u32,
	pub min_period_ms: u16,
	pub max_timing_subscriptions: u32,
}

/// Return the canonical `vag-uds-client::guard` radio limits.
#[uniffi::export]
pub fn guard_limits() -> GuardLimits {
	GuardLimits {
		max_request_bytes: guard::MAX_REQUEST_BYTES as u32,
		max_subscriptions: guard::MAX_SUBSCRIPTIONS as u32,
		min_period_ms: guard::MIN_PERIOD_MS,
		max_timing_subscriptions: guard::MAX_TIMING_SUBSCRIPTIONS as u32,
	}
}

/// Encode a `link::Message::Hello` frame.
#[uniffi::export]
pub fn encode_hello() -> Vec<u8> {
	link::encode(&link::Message::Hello).expect("Hello frame always encodes")
}

/// Encode a `link::Message::Unsubscribe` frame for subscription slot `sub`.
#[uniffi::export]
pub fn encode_unsubscribe(sub: u16) -> Vec<u8> {
	link::encode(&link::Message::Unsubscribe { sub }).expect("Unsubscribe frame always encodes")
}

/// Build an ISO 14229-1 ReadDTCInformation (`0x19 0x02 <status_mask>`) request PDU.
#[uniffi::export]
pub fn encode_read_dtc_pdu(status_mask: u8) -> Vec<u8> {
	vec![SID_READ_DTC_INFORMATION, SUBFUNCTION_REPORT_DTC_BY_STATUS_MASK, status_mask]
}

/// Encode a `link::Message::Subscribe` frame after verifying `period_ms >= MIN_PERIOD_MS`
/// and 11-bit CAN ID bounds.
#[uniffi::export]
pub fn encode_subscribe(
	sub: u16,
	request_id: u16,
	response_id: u16,
	did: u16,
	period_ms: u16,
	priority: SubscriptionPriority,
) -> Result<Vec<u8>, MobileCoreError> {
	if period_ms < guard::MIN_PERIOD_MS {
		return Err(MobileCoreError::PeriodTooShort {
			period_ms,
			min_period_ms: guard::MIN_PERIOD_MS,
		});
	}
	link::encode(&link::Message::Subscribe(link::Subscribe {
		sub,
		request_id,
		response_id,
		did,
		period_ms,
		priority: priority.into(),
	}))
	.map_err(|e| MobileCoreError::LinkProtocol { detail: e.to_string() })
}

/// Encode a guarded read-only `link::Message::Request` frame.
///
/// Enforces `pdu.len() <= MAX_REQUEST_BYTES`, `vag_uds_client::check_read_only(&pdu)`
/// (`0x10`, `0x19`, `0x22`, `0x3E`), refuses programming session (`0x10 0x02` / `0x10 0x82`),
/// and validates 11-bit CAN IDs via `vag_uds_transport::link::encode`.
#[uniffi::export]
pub fn encode_request(seq: u8, request_id: u16, response_id: u16, pdu: Vec<u8>) -> Result<Vec<u8>, MobileCoreError> {
	if pdu.len() > guard::MAX_REQUEST_BYTES {
		return Err(MobileCoreError::RequestTooLong {
			len: pdu.len() as u32,
			max: guard::MAX_REQUEST_BYTES as u32,
		});
	}
	match vag_uds_client::check_read_only(&pdu) {
		Ok(()) => {}
		Err(UdsError::Forbidden(sid)) => return Err(MobileCoreError::ForbiddenService { sid }),
		Err(err) => return Err(MobileCoreError::LinkProtocol { detail: err.to_string() }),
	}
	if pdu.first() == Some(&SID_DIAGNOSTIC_SESSION_CONTROL)
		&& pdu
			.get(1)
			.is_some_and(|&sub| (sub & !SUPPRESS_POSITIVE_RESPONSE) == SUBFUNCTION_PROGRAMMING_SESSION)
	{
		return Err(MobileCoreError::ProgrammingSessionForbidden);
	}
	link::encode(&link::Message::Request(link::Request {
		seq,
		request_id,
		response_id,
		pdu,
	}))
	.map_err(|e| MobileCoreError::LinkProtocol { detail: e.to_string() })
}

/// Outcome carried inside a board `Answer` or `Reading` frame.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum LinkOutcome {
	Pdu { bytes: Vec<u8> },
	NoAnswer,
	Refused { reason: String },
	BusError { reason: String },
}

impl From<link::Outcome> for LinkOutcome {
	fn from(value: link::Outcome) -> Self {
		match value {
			link::Outcome::Pdu(bytes) => LinkOutcome::Pdu { bytes },
			link::Outcome::NoAnswer => LinkOutcome::NoAnswer,
			link::Outcome::Refused(reason) => LinkOutcome::Refused { reason },
			link::Outcome::BusError(reason) => LinkOutcome::BusError { reason },
		}
	}
}

/// One decoded piece yielded by [`BleLinkReassembler::push`].
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum LinkPiece {
	HelloReply {
		image: String,
		version: String,
		plan_id: Option<String>,
	},
	Answer {
		seq: u8,
		outcome: LinkOutcome,
	},
	Reading {
		sub: u16,
		at_ms: u32,
		outcome: LinkOutcome,
	},
	Text {
		bytes: Vec<u8>,
	},
	FrameError {
		detail: String,
	},
}

fn convert_piece(piece: link::Piece) -> LinkPiece {
	match piece {
		link::Piece::Message(link::Message::HelloReply(reply)) => LinkPiece::HelloReply {
			image: reply.image,
			version: reply.version,
			plan_id: reply.plan.map(|plan| format!("{plan:016x}")),
		},
		link::Piece::Message(link::Message::Answer(answer)) => LinkPiece::Answer {
			seq: answer.seq,
			outcome: answer.outcome.into(),
		},
		link::Piece::Message(link::Message::Reading(reading)) => LinkPiece::Reading {
			sub: reading.sub,
			at_ms: reading.at_ms,
			outcome: reading.outcome.into(),
		},
		link::Piece::Message(_) => LinkPiece::FrameError {
			detail: "unexpected host-to-board frame from peripheral".to_string(),
		},
		link::Piece::Text(bytes) => LinkPiece::Text { bytes },
		link::Piece::Error(err) => LinkPiece::FrameError { detail: err.to_string() },
	}
}

/// Stateful stream reassembler for BLE NUS TX notifications carrying framed `link` messages
/// (including multi-frame coalesced ride-along batches and interleaved text).
#[derive(uniffi::Object)]
pub struct BleLinkReassembler {
	inner: Mutex<link::Reassembler>,
}

#[uniffi::export]
impl BleLinkReassembler {
	#[uniffi::constructor]
	pub fn new() -> Arc<Self> {
		Arc::new(Self {
			inner: Mutex::new(link::Reassembler::new()),
		})
	}

	/// Feed one BLE notification chunk and return every piece completed in arrival order.
	pub fn push(&self, chunk: Vec<u8>) -> Vec<LinkPiece> {
		let mut reassembler = self.inner.lock().unwrap_or_else(|e| e.into_inner());
		reassembler.push(&chunk).into_iter().map(convert_piece).collect()
	}

	/// Discard any partial frame state (call on BLE disconnect / reconnect).
	pub fn reset(&self) {
		let mut reassembler = self.inner.lock().unwrap_or_else(|e| e.into_inner());
		reassembler.reset();
	}
}

#[cfg(test)]
mod tests {
	use super::*;

	#[test]
	fn guard_limits_match_uds_client_constants() {
		let limits = guard_limits();
		assert_eq!(limits.max_request_bytes, guard::MAX_REQUEST_BYTES as u32);
		assert_eq!(limits.max_subscriptions, guard::MAX_SUBSCRIPTIONS as u32);
		assert_eq!(limits.min_period_ms, guard::MIN_PERIOD_MS);
		assert_eq!(limits.max_timing_subscriptions, guard::MAX_TIMING_SUBSCRIPTIONS as u32);
	}

	#[test]
	fn link_encoders_produce_byte_exact_frames_and_enforce_read_only_guard() {
		assert_eq!(encode_hello(), link::encode(&link::Message::Hello).unwrap());
		assert_eq!(encode_unsubscribe(7), link::encode(&link::Message::Unsubscribe { sub: 7 }).unwrap());
		assert_eq!(encode_read_dtc_pdu(0x08), vec![0x19, 0x02, 0x08]);
		assert_eq!(encode_read_dtc_pdu(0xFF), vec![0x19, 0x02, 0xFF]);

		let req_bytes = encode_request(3, 0x7E0, 0x7E8, vec![0x22, 0xF1, 0x90]).unwrap();
		assert_eq!(
			req_bytes,
			link::encode(&link::Message::Request(link::Request {
				seq: 3,
				request_id: 0x7E0,
				response_id: 0x7E8,
				pdu: vec![0x22, 0xF1, 0x90],
			}))
			.unwrap()
		);

		// Allowed read-only services pass: 0x10 0x01, 0x10 0x03, 0x19 0x02 FF, 0x22, 0x3E 0x80
		assert!(encode_request(1, 0x7E0, 0x7E8, vec![0x10, 0x01]).is_ok());
		assert!(encode_request(2, 0x7E0, 0x7E8, vec![0x10, 0x03]).is_ok());
		assert!(encode_request(3, 0x7E0, 0x7E8, encode_read_dtc_pdu(0xFF)).is_ok());
		assert!(encode_request(4, 0x7E0, 0x7E8, vec![0x3E, 0x80]).is_ok());

		// Forbidden write/clear/security/routine/download services are rejected
		for sid in [0x14u8, 0x2E, 0x27, 0x31, 0x34] {
			let err = encode_request(1, 0x7E0, 0x7E8, vec![sid, 0x00, 0x01]).unwrap_err();
			assert!(matches!(err, MobileCoreError::ForbiddenService { sid: s } if s == sid), "got {err:?}");
		}

		// Programming session (with and without suppress-positive-response bit) is rejected
		assert!(matches!(
			encode_request(1, 0x7E0, 0x7E8, vec![0x10, 0x02]),
			Err(MobileCoreError::ProgrammingSessionForbidden)
		));
		assert!(matches!(
			encode_request(1, 0x7E0, 0x7E8, vec![0x10, 0x82]),
			Err(MobileCoreError::ProgrammingSessionForbidden)
		));

		// Empty PDU, oversize PDU (> 64 B), and CAN ID > 0x7FF are rejected
		assert!(matches!(
			encode_request(1, 0x7E0, 0x7E8, vec![]),
			Err(MobileCoreError::LinkProtocol { .. })
		));
		let too_long = vec![0x22; guard::MAX_REQUEST_BYTES + 1];
		assert!(matches!(
			encode_request(1, 0x7E0, 0x7E8, too_long),
			Err(MobileCoreError::RequestTooLong { len: 65, max: 64 })
		));
		assert!(matches!(
			encode_request(1, 0x800, 0x7E8, vec![0x22, 0x10, 0x01]),
			Err(MobileCoreError::LinkProtocol { .. })
		));
		assert!(matches!(
			encode_request(1, 0x7E0, 0x800, vec![0x22, 0x10, 0x01]),
			Err(MobileCoreError::LinkProtocol { .. })
		));

		// Subscribe encodes byte-exact and enforces MIN_PERIOD_MS and 11-bit CAN IDs
		let sub_bytes = encode_subscribe(5, 0x7E0, 0x7E8, 0x1001, 50, SubscriptionPriority::Timing).unwrap();
		assert_eq!(
			sub_bytes,
			link::encode(&link::Message::Subscribe(link::Subscribe {
				sub: 5,
				request_id: 0x7E0,
				response_id: 0x7E8,
				did: 0x1001,
				period_ms: 50,
				priority: link::Priority::Timing,
			}))
			.unwrap()
		);
		assert!(matches!(
			encode_subscribe(5, 0x7E0, 0x7E8, 0x1001, 19, SubscriptionPriority::Normal),
			Err(MobileCoreError::PeriodTooShort {
				period_ms: 19,
				min_period_ms: 20,
			})
		));
		assert!(matches!(
			encode_subscribe(5, 0x801, 0x7E8, 0x1001, 50, SubscriptionPriority::Normal),
			Err(MobileCoreError::LinkProtocol { .. })
		));
	}

	#[test]
	fn ble_reassembler_handles_coalesced_readings_splits_text_and_broken_frames() {
		let reassembler = BleLinkReassembler::new();

		let r1 = link::encode(&link::Message::Reading(link::Reading {
			sub: 1,
			at_ms: 100,
			outcome: link::Outcome::Pdu(vec![0x62, 0x10, 0x01, 0x0B, 0xB8]),
		}))
		.unwrap();
		let r2 = link::encode(&link::Message::Reading(link::Reading {
			sub: 2,
			at_ms: 120,
			outcome: link::Outcome::NoAnswer,
		}))
		.unwrap();
		let r3 = link::encode(&link::Message::Reading(link::Reading {
			sub: 3,
			at_ms: 140,
			outcome: link::Outcome::Refused("rate limit".to_string()),
		}))
		.unwrap();
		let r4 = link::encode(&link::Message::Reading(link::Reading {
			sub: 4,
			at_ms: 160,
			outcome: link::Outcome::BusError("bus off".to_string()),
		}))
		.unwrap();

		// 3 full coalesced frames + first half of 4th frame in one BLE notification
		let split_at = r4.len() / 2;
		let mut chunk1 = Vec::new();
		chunk1.extend_from_slice(&r1);
		chunk1.extend_from_slice(&r2);
		chunk1.extend_from_slice(&r3);
		chunk1.extend_from_slice(&r4[..split_at]);

		let pieces1 = reassembler.push(chunk1);
		assert_eq!(
			pieces1,
			vec![
				LinkPiece::Reading {
					sub: 1,
					at_ms: 100,
					outcome: LinkOutcome::Pdu {
						bytes: vec![0x62, 0x10, 0x01, 0x0B, 0xB8],
					},
				},
				LinkPiece::Reading {
					sub: 2,
					at_ms: 120,
					outcome: LinkOutcome::NoAnswer,
				},
				LinkPiece::Reading {
					sub: 3,
					at_ms: 140,
					outcome: LinkOutcome::Refused {
						reason: "rate limit".to_string(),
					},
				},
			]
		);

		let pieces2 = reassembler.push(r4[split_at..].to_vec());
		assert_eq!(
			pieces2,
			vec![LinkPiece::Reading {
				sub: 4,
				at_ms: 160,
				outcome: LinkOutcome::BusError {
					reason: "bus off".to_string(),
				},
			}]
		);

		// HelloReply with and without 16-hex plan_id, plus Answer and interleaved Text
		let hello_with_plan = link::encode(&link::Message::HelloReply(link::HelloReply {
			image: "dash".to_string(),
			version: "0.5.0".to_string(),
			plan: Some(0x0123_4567_89ab_cdef),
		}))
		.unwrap();
		let hello_no_plan = link::encode(&link::Message::HelloReply(link::HelloReply {
			image: "dash".to_string(),
			version: "0.5.0".to_string(),
			plan: None,
		}))
		.unwrap();
		let answer = link::encode(&link::Message::Answer(link::Answer {
			seq: 9,
			outcome: link::Outcome::Pdu(vec![0x59, 0x02, 0xFF]),
		}))
		.unwrap();

		let mut mixed = Vec::new();
		mixed.extend_from_slice(b"ok\n");
		mixed.extend_from_slice(&hello_with_plan);
		mixed.extend_from_slice(&hello_no_plan);
		mixed.extend_from_slice(&answer);
		assert_eq!(
			reassembler.push(mixed),
			vec![
				LinkPiece::Text { bytes: b"ok\n".to_vec() },
				LinkPiece::HelloReply {
					image: "dash".to_string(),
					version: "0.5.0".to_string(),
					plan_id: Some("0123456789abcdef".to_string()),
				},
				LinkPiece::HelloReply {
					image: "dash".to_string(),
					version: "0.5.0".to_string(),
					plan_id: None,
				},
				LinkPiece::Answer {
					seq: 9,
					outcome: LinkOutcome::Pdu {
						bytes: vec![0x59, 0x02, 0xFF],
					},
				},
			]
		);

		// BROKEN_FRAME emits FrameError and resynchronizes cleanly on the next chunk
		let broken = reassembler.push(link::BROKEN_FRAME.to_vec());
		assert_eq!(broken.len(), 1);
		assert!(matches!(broken[0], LinkPiece::FrameError { .. }));
		assert_eq!(
			reassembler.push(answer.clone()),
			vec![LinkPiece::Answer {
				seq: 9,
				outcome: LinkOutcome::Pdu {
					bytes: vec![0x59, 0x02, 0xFF],
				},
			}]
		);

		// reset() discards partial frame state cleanly
		assert!(reassembler.push(r1[..3].to_vec()).is_empty());
		reassembler.reset();
		assert_eq!(
			reassembler.push(answer),
			vec![LinkPiece::Answer {
				seq: 9,
				outcome: LinkOutcome::Pdu {
					bytes: vec![0x59, 0x02, 0xFF],
				},
			}]
		);
	}
}
