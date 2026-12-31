//! Integration tests for `vag_dash_core::ble_batch`: multi-cadence ride-along batching,
//! MTU overflow carry, pre-negotiation `SendDirect`, silent-fast-ECU fallback expiry, and
//! lossless `vag_uds_transport::link::Reassembler` round-trip decoding.

use vag_dash_core::ble_batch::{Batcher, PushOutcome, Urgency, fallback_ms, reading_urgency};
use vag_uds_transport::link::{Answer, Message, Outcome, Piece, Reading, Reassembler, chunks, encode};

const UART_MTU: usize = 244;

fn reading(sub: u16, at_ms: u32, payload: &[u8]) -> Message {
	Message::Reading(Reading {
		sub,
		at_ms,
		outcome: Outcome::Pdu(payload.to_vec()),
	})
}

fn feed_and_reassemble(reassembler: &mut Reassembler, bytes: &[u8], mtu: usize) -> Vec<Piece> {
	let mut out = Vec::new();
	for chunk in chunks(bytes, mtu) {
		assert!(chunk.len() <= mtu);
		out.extend(reassembler.push(chunk));
	}
	out
}

/// Simulate the `notifier` loop's carry + flush protocol over a sequence of `(bytes, urgency, is_reading, now_ms)` events.
struct Harness {
	batcher: Batcher<UART_MTU>,
	mtu: usize,
	notifications: Vec<(u64, Vec<u8>, u16)>,
}

impl Harness {
	fn new(mtu: usize) -> Self {
		Self {
			batcher: Batcher::new(),
			mtu,
			notifications: Vec::new(),
		}
	}

	fn push(&mut self, bytes: &[u8], urgency: Urgency, is_reading: bool, now_ms: u64) {
		match self.batcher.push(bytes, urgency, is_reading, now_ms, self.mtu) {
			PushOutcome::Accepted => {
				if self.batcher.should_flush(now_ms, self.mtu) {
					self.flush(now_ms);
				}
			}
			PushOutcome::NeedFlushFirst => {
				self.flush(now_ms);
				match self.batcher.push(bytes, urgency, is_reading, now_ms, self.mtu) {
					PushOutcome::Accepted => {
						if self.batcher.should_flush(now_ms, self.mtu) {
							self.flush(now_ms);
						}
					}
					PushOutcome::SendDirect => self.send_direct(bytes, is_reading, now_ms),
					PushOutcome::NeedFlushFirst => unreachable!("empty batcher never needs flush first"),
				}
			}
			PushOutcome::SendDirect => self.send_direct(bytes, is_reading, now_ms),
		}
	}

	fn tick(&mut self, now_ms: u64) {
		if self.batcher.should_flush(now_ms, self.mtu) {
			self.flush(now_ms);
		}
	}

	fn flush(&mut self, now_ms: u64) {
		let bytes = self.batcher.as_bytes().to_vec();
		let readings = self.batcher.readings();
		for piece in chunks(&bytes, self.mtu) {
			self.notifications.push((now_ms, piece.to_vec(), readings));
		}
		self.batcher.clear();
	}

	fn send_direct(&mut self, bytes: &[u8], is_reading: bool, now_ms: u64) {
		let readings = u16::from(is_reading);
		for piece in chunks(bytes, self.mtu) {
			self.notifications.push((now_ms, piece.to_vec(), readings));
		}
	}
}

#[test]
fn multi_cadence_ride_along_packs_slow_readings_with_fast_at_zero_delay_and_reassembles() {
	let min_period = Some(50u16);
	let mut h = Harness::new(UART_MTU);
	let mut rx = Reassembler::new();

	let slow_1hz = reading(1, 100, &[0x62, 0x10, 0x01, 0x5A]);
	let medium_5hz = reading(2, 110, &[0x62, 0x10, 0x02, 0x00, 0x7B]);
	let fast_20hz = reading(3, 120, &[0x62, 0xF4, 0x0D, 0x3C]);
	let timing_speed = reading(4, 140, &[0x62, 0xF4, 0x0D, 0x3E]);
	let answer = Message::Answer(Answer {
		seq: 7,
		outcome: Outcome::Pdu(vec![0x62, 0xF1, 0x90, b'W', b'V', b'W']),
	});
	let dashcfg_line = b"state mode=ble-host exch=42.0/s\n";

	// 1. Slow (1000 ms) and medium (200 ms) arrive first: buffered, no notification yet.
	h.push(
		&encode(&slow_1hz).unwrap(),
		reading_urgency(Some(1000), false, min_period, false),
		true,
		100,
	);
	h.push(
		&encode(&medium_5hz).unwrap(),
		reading_urgency(Some(200), false, min_period, false),
		true,
		110,
	);
	assert!(h.notifications.is_empty(), "slow readings wait for ride-along");
	assert_eq!(h.batcher.deadline_ms(), Some(100 + fallback_ms(50)));

	// 2. Fast 50 ms reading arrives at t=120: flushes all 3 readings together in ONE notification at t=120 (0 ms delay).
	h.push(
		&encode(&fast_20hz).unwrap(),
		reading_urgency(Some(50), false, min_period, false),
		true,
		120,
	);
	assert_eq!(h.notifications.len(), 1);
	assert_eq!(h.notifications[0].0, 120);
	assert_eq!(h.notifications[0].2, 3);

	// 3. Another slow reading at t=130, followed by a Priority::Timing reading at t=140: flushes immediately at t=140.
	let slow_2 = reading(1, 130, &[0x62, 0x10, 0x01, 0x5B]);
	h.push(
		&encode(&slow_2).unwrap(),
		reading_urgency(Some(1000), false, min_period, false),
		true,
		130,
	);
	assert_eq!(h.notifications.len(), 1);
	h.push(
		&encode(&timing_speed).unwrap(),
		reading_urgency(Some(200), true, min_period, false),
		true,
		140,
	);
	assert_eq!(h.notifications.len(), 2);
	assert_eq!(h.notifications[1].0, 140);
	assert_eq!(h.notifications[1].2, 2);

	// 4. Slow reading at t=150, followed by one-shot Answer at t=155: flushes immediately with Answer.
	let slow_3 = reading(2, 150, &[0x62, 0x10, 0x02, 0x00, 0x7C]);
	h.push(&encode(&slow_3).unwrap(), reading_urgency(Some(200), false, min_period, false), true, 150);
	h.push(&encode(&answer).unwrap(), Urgency::Immediate, false, 155);
	assert_eq!(h.notifications.len(), 3);
	assert_eq!(h.notifications[2].0, 155);
	assert_eq!(h.notifications[2].2, 1);

	// 5. Slow reading at t=160, followed by a dashcfg text line at t=165: flushes immediately with Text.
	let slow_4 = reading(1, 160, &[0x62, 0x10, 0x01, 0x5C]);
	h.push(
		&encode(&slow_4).unwrap(),
		reading_urgency(Some(1000), false, min_period, false),
		true,
		160,
	);
	h.push(dashcfg_line, Urgency::Immediate, false, 165);
	assert_eq!(h.notifications.len(), 4);
	assert_eq!(h.notifications[3].0, 165);

	// Feed every emitted BLE notification chunk into `link::Reassembler` and verify lossless round-trip.
	let mut pieces = Vec::new();
	for (_, chunk, _) in &h.notifications {
		pieces.extend(feed_and_reassemble(&mut rx, chunk, UART_MTU));
	}
	assert!(!rx.in_frame(), "no trailing partial frame");
	assert_eq!(
		pieces,
		vec![
			Piece::Message(slow_1hz),
			Piece::Message(medium_5hz),
			Piece::Message(fast_20hz),
			Piece::Message(slow_2),
			Piece::Message(timing_speed),
			Piece::Message(slow_3),
			Piece::Message(answer),
			Piece::Message(slow_4),
			Piece::Text(dashcfg_line.to_vec()),
		]
	);
}

#[test]
fn mtu_overflow_carries_and_reassembles_every_frame_losslessly() {
	let mut h = Harness::new(UART_MTU);
	let mut rx = Reassembler::new();
	let mut expected = Vec::new();

	// Each reading with a 40-byte payload encodes to 40 + 11 = 51 bytes.
	// 4 frames = 204 bytes <= 244; the 5th triggers NeedFlushFirst, flushes the 4, and carries the 5th.
	for i in 0..10u16 {
		let msg = reading(i, u32::from(i) * 10, &vec![0x62; 40]);
		let wire = encode(&msg).unwrap();
		assert_eq!(wire.len(), 51);
		h.push(&wire, Urgency::RideAlong { fallback_ms: 100 }, true, u64::from(i) * 10);
		expected.push(Piece::Message(msg));
	}
	// Flush whatever remains via fallback deadline.
	h.tick(500);

	// 10 frames of 51 B at MTU 244 => 4 + 4 + 2 => 3 notifications total.
	assert_eq!(h.notifications.len(), 3);
	assert_eq!(h.notifications[0].2, 4);
	assert_eq!(h.notifications[1].2, 4);
	assert_eq!(h.notifications[2].2, 2);

	let mut decoded = Vec::new();
	for (_, chunk, _) in &h.notifications {
		decoded.extend(rx.push(chunk));
	}
	assert!(!rx.in_frame());
	assert_eq!(decoded, expected);
}

#[test]
fn pre_mtu_negotiation_oversize_uses_send_direct_and_reassembles() {
	const ATT_DEFAULT: usize = 20;
	let mut h = Harness::new(ATT_DEFAULT);
	let mut rx = Reassembler::new();

	let big_reading = reading(
		5,
		42,
		&[
			0x62, 0xF1, 0x90, b'1', b'2', b'3', b'4', b'5', b'6', b'7', b'8', b'9', b'0', b'A', b'B', b'C', b'D',
		],
	);
	let wire = encode(&big_reading).unwrap();
	assert!(wire.len() > ATT_DEFAULT);

	// Batcher on empty buffer returns SendDirect and streams in 20-byte chunks.
	assert_eq!(
		h.batcher.push(&wire, Urgency::RideAlong { fallback_ms: 100 }, true, 10, ATT_DEFAULT),
		PushOutcome::SendDirect
	);
	assert!(h.batcher.is_empty());

	h.push(&wire, Urgency::RideAlong { fallback_ms: 100 }, true, 10);
	assert_eq!(h.notifications.len(), wire.len().div_ceil(ATT_DEFAULT));

	let mut decoded = Vec::new();
	for (_, chunk, _) in &h.notifications {
		assert!(chunk.len() <= ATT_DEFAULT);
		decoded.extend(rx.push(chunk));
	}
	assert!(!rx.in_frame());
	assert_eq!(decoded, vec![Piece::Message(big_reading)]);
}

#[test]
fn silent_fast_ecu_triggers_bounded_fallback_flush_without_extending_deadline() {
	let min_period = Some(100u16); // fallback_ms = min(200, 250) = 200 ms
	let mut h = Harness::new(UART_MTU);
	let mut rx = Reassembler::new();

	let slow_a = reading(1, 1000, &[0x62, 0x10, 0x01, 0x11]);
	let slow_b = reading(2, 1080, &[0x62, 0x10, 0x02, 0x22]);

	h.push(
		&encode(&slow_a).unwrap(),
		reading_urgency(Some(1000), false, min_period, false),
		true,
		1000,
	);
	assert_eq!(h.batcher.deadline_ms(), Some(1200));

	// Second slow frame at t=1080 must NOT extend the 1200 ms deadline.
	h.push(
		&encode(&slow_b).unwrap(),
		reading_urgency(Some(1000), false, min_period, false),
		true,
		1080,
	);
	assert_eq!(h.batcher.deadline_ms(), Some(1200));

	// Before deadline: still held.
	h.tick(1199);
	assert!(h.notifications.is_empty());

	// At deadline: flushes both buffered slow readings together.
	h.tick(1200);
	assert_eq!(h.notifications.len(), 1);
	assert_eq!(h.notifications[0].0, 1200);
	assert_eq!(h.notifications[0].2, 2);

	let decoded = rx.push(&h.notifications[0].1);
	assert_eq!(decoded, vec![Piece::Message(slow_a), Piece::Message(slow_b)]);
}
