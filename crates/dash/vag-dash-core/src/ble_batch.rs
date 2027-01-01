//! Rate-aware ride-along batching for outgoing BLE link frames.
//!
//! Slower `Reading` frames (`period_ms > min_period_ms`) buffer in a fixed-size,
//! allocation-free buffer and ride along inside the next immediate notification
//! (fast-tier `Reading`, `Priority::Timing` `Reading`, one-shot `Answer`, or `dashcfg`
//! text line) up to the negotiated ATT MTU, with a bounded fallback deadline
//! `min(2 * min_period_ms, MAX_FALLBACK_MS)` so slow channels still flush promptly if
//! the fastest ECU goes temporarily silent.
//!
//! Wire format is untouched: concatenated encoded frames are split cleanly on the host
//! by `vag_uds_transport::link::Reassembler`.

/// Upper bound on how long a slow `Reading` waits for a fast-tier ride-along
/// before flushing on its own.
pub const MAX_FALLBACK_MS: u64 = 250;

/// Bounded fallback wait for slower subscriptions when `min_period_ms` is the fastest active cadence.
pub const fn fallback_ms(min_period_ms: u16) -> u64 {
	let twice = (min_period_ms as u64).saturating_mul(2);
	if twice < MAX_FALLBACK_MS { twice } else { MAX_FALLBACK_MS }
}

/// Delivery urgency of one encoded BLE payload.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Urgency {
	/// Flush immediately (0 ms added delay), carrying any buffered ride-along frames.
	Immediate,
	/// Buffer to ride along with the next immediate flush, MTU fill, or `fallback_ms` deadline.
	RideAlong { fallback_ms: u64 },
}

/// Classify a `Message::Reading` against the active session's cadence metadata.
///
/// Immediate on:
/// - error/refusal outcomes (`Outcome::Refused`, `Outcome::BusError`) or ended/unknown sub (`period_ms == None`),
/// - `Priority::Timing` (`is_timing == true`),
/// - fast-tier cadence (`period_ms <= min_period_ms`), or no active `min_period_ms`.
///
/// Ride-along otherwise, with `fallback_ms(min_period_ms)`.
pub const fn reading_urgency(period_ms: Option<u16>, is_timing: bool, min_period_ms: Option<u16>, is_error_or_refusal: bool) -> Urgency {
	if is_error_or_refusal || is_timing {
		return Urgency::Immediate;
	}
	let (Some(period), Some(fastest)) = (period_ms, min_period_ms) else {
		return Urgency::Immediate;
	};
	if period <= fastest {
		Urgency::Immediate
	} else {
		Urgency::RideAlong {
			fallback_ms: fallback_ms(fastest),
		}
	}
}

/// Result of attempting to append one encoded payload to [`Batcher`].
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PushOutcome {
	/// Appended into the batch buffer; check [`Batcher::should_flush`] (or wait for [`Batcher::deadline_ms`]).
	Accepted,
	/// Did not fit alongside existing buffered bytes (flush existing buffer first, then retry item).
	NeedFlushFirst,
	/// Buffer is empty and item alone exceeds `mtu.min(CAP)` (send item directly in MTU chunks).
	SendDirect,
}

/// Fixed-capacity allocation-free ride-along batcher for outgoing BLE notifications.
#[derive(Debug)]
pub struct Batcher<const CAP: usize> {
	buf: [u8; CAP],
	len: usize,
	deadline_ms: Option<u64>,
	flush_now: bool,
	readings: u16,
}

impl<const CAP: usize> Batcher<CAP> {
	/// An empty batcher.
	pub const fn new() -> Self {
		Self {
			buf: [0; CAP],
			len: 0,
			deadline_ms: None,
			flush_now: false,
			readings: 0,
		}
	}

	/// Whether no bytes are currently buffered.
	pub const fn is_empty(&self) -> bool {
		self.len == 0
	}

	/// Number of bytes currently buffered.
	pub const fn len(&self) -> usize {
		self.len
	}

	/// Number of `Reading` frames currently buffered.
	pub const fn readings(&self) -> u16 {
		self.readings
	}

	/// Buffered bytes ready to send.
	pub fn as_bytes(&self) -> &[u8] {
		&self.buf[..self.len]
	}

	/// Next fallback flush deadline in milliseconds, or `None` when empty or already flushing immediately.
	pub const fn deadline_ms(&self) -> Option<u64> {
		if self.is_empty() || self.flush_now { None } else { self.deadline_ms }
	}

	/// Whether the buffered payload should be flushed now at `now_ms` for notification size `mtu`.
	pub fn should_flush(&self, now_ms: u64, mtu: usize) -> bool {
		!self.is_empty() && (self.flush_now || self.len >= mtu.min(CAP) || self.deadline_ms.is_some_and(|d| now_ms >= d))
	}

	/// Try to append one encoded payload (`bytes`) with `urgency` at `now_ms` for notification size `mtu`.
	pub fn push(&mut self, bytes: &[u8], urgency: Urgency, is_reading: bool, now_ms: u64, mtu: usize) -> PushOutcome {
		if bytes.is_empty() {
			return PushOutcome::Accepted;
		}
		let limit = mtu.min(CAP);
		if self.len == 0 && bytes.len() > limit {
			return PushOutcome::SendDirect;
		}
		if self.len > 0 && self.len.saturating_add(bytes.len()) > limit {
			return PushOutcome::NeedFlushFirst;
		}
		let end = self.len + bytes.len();
		self.buf[self.len..end].copy_from_slice(bytes);
		self.len = end;
		self.readings = self.readings.saturating_add(u16::from(is_reading));

		match urgency {
			Urgency::Immediate => {
				self.flush_now = true;
				self.deadline_ms = None;
			}
			Urgency::RideAlong { fallback_ms } => {
				if !self.flush_now {
					let target = now_ms.saturating_add(fallback_ms);
					self.deadline_ms = Some(match self.deadline_ms {
						Some(cur) => cur.min(target),
						None => target,
					});
				}
			}
		}

		if self.len >= limit {
			self.flush_now = true;
			self.deadline_ms = None;
		}
		PushOutcome::Accepted
	}

	/// Clear all buffered bytes and reset flush/deadline state.
	pub fn clear(&mut self) {
		self.len = 0;
		self.deadline_ms = None;
		self.flush_now = false;
		self.readings = 0;
	}
}

impl<const CAP: usize> Default for Batcher<CAP> {
	fn default() -> Self {
		Self::new()
	}
}

#[cfg(test)]
mod tests {
	use super::*;

	#[test]
	fn fallback_ms_doubles_min_period_and_caps_at_max() {
		assert_eq!(fallback_ms(0), 0);
		assert_eq!(fallback_ms(20), 40);
		assert_eq!(fallback_ms(50), 100);
		assert_eq!(fallback_ms(100), 200);
		assert_eq!(fallback_ms(125), 250);
		assert_eq!(fallback_ms(200), 250);
		assert_eq!(fallback_ms(u16::MAX), MAX_FALLBACK_MS);
	}

	#[test]
	fn reading_urgency_classifies_immediate_and_ride_along() {
		// Error/refusal is always immediate regardless of period.
		assert_eq!(reading_urgency(Some(1000), false, Some(50), true), Urgency::Immediate);
		// Timing priority is always immediate regardless of period.
		assert_eq!(reading_urgency(Some(1000), true, Some(50), false), Urgency::Immediate);
		// Unknown sub or no min_period_ms is always immediate.
		assert_eq!(reading_urgency(None, false, Some(50), false), Urgency::Immediate);
		assert_eq!(reading_urgency(Some(200), false, None, false), Urgency::Immediate);
		// Fast-tier (period <= min_period_ms) is immediate.
		assert_eq!(reading_urgency(Some(50), false, Some(50), false), Urgency::Immediate);
		assert_eq!(reading_urgency(Some(20), false, Some(50), false), Urgency::Immediate);
		// Slower than min_period_ms rides along with bounded fallback.
		assert_eq!(
			reading_urgency(Some(200), false, Some(50), false),
			Urgency::RideAlong { fallback_ms: 100 }
		);
		assert_eq!(
			reading_urgency(Some(1000), false, Some(200), false),
			Urgency::RideAlong { fallback_ms: 250 }
		);
	}

	#[test]
	fn immediate_flushes_at_zero_delay_and_carries_buffered_ride_along() {
		let mut b: Batcher<244> = Batcher::default();
		assert!(b.is_empty());
		assert_eq!(b.deadline_ms(), None);
		assert!(!b.should_flush(0, 244));

		// Empty slice is a no-op.
		assert_eq!(b.push(&[], Urgency::Immediate, true, 10, 244), PushOutcome::Accepted);
		assert!(b.is_empty());
		assert_eq!(b.readings(), 0);
		assert!(!b.should_flush(10, 244));

		// Slow reading buffers without flushing.
		assert_eq!(
			b.push(&[1, 2, 3], Urgency::RideAlong { fallback_ms: 100 }, true, 10, 244),
			PushOutcome::Accepted
		);
		assert_eq!(b.len(), 3);
		assert_eq!(b.readings(), 1);
		assert_eq!(b.deadline_ms(), Some(110));
		assert!(!b.should_flush(10, 244));

		// Fast immediate reading piggybacks the buffered slow reading and triggers immediate flush.
		assert_eq!(b.push(&[4, 5], Urgency::Immediate, true, 25, 244), PushOutcome::Accepted);
		assert_eq!(b.as_bytes(), &[1, 2, 3, 4, 5]);
		assert_eq!(b.readings(), 2);
		assert_eq!(b.deadline_ms(), None);
		assert!(b.should_flush(25, 244));

		b.clear();
		assert!(b.is_empty());
		assert_eq!(b.len(), 0);
		assert_eq!(b.readings(), 0);
		assert_eq!(b.deadline_ms(), None);
		assert!(!b.should_flush(25, 244));
	}

	#[test]
	fn mtu_overflow_returns_need_flush_first_and_preserves_buffer() {
		let mut b: Batcher<16> = Batcher::new();
		assert_eq!(
			b.push(&[0xAA; 10], Urgency::RideAlong { fallback_ms: 100 }, true, 10, 16),
			PushOutcome::Accepted
		);
		assert_eq!(
			b.push(&[0xBB; 7], Urgency::RideAlong { fallback_ms: 100 }, true, 20, 16),
			PushOutcome::NeedFlushFirst
		);
		assert_eq!(b.as_bytes(), &[0xAA; 10]);
		assert_eq!(b.readings(), 1);
		assert_eq!(b.deadline_ms(), Some(110));

		// Exact MTU fill flushes immediately and clears deadline.
		assert_eq!(
			b.push(&[0xCC; 6], Urgency::RideAlong { fallback_ms: 100 }, true, 20, 16),
			PushOutcome::Accepted
		);
		assert_eq!(b.len(), 16);
		assert_eq!(b.readings(), 2);
		assert_eq!(b.deadline_ms(), None);
		assert!(b.should_flush(20, 16));
	}

	#[test]
	fn oversize_on_empty_returns_send_direct_leaving_batcher_empty() {
		let mut b: Batcher<244> = Batcher::new();
		// Pre-MTU negotiation (mtu = 20).
		assert_eq!(b.push(&[0x11; 25], Urgency::Immediate, true, 0, 20), PushOutcome::SendDirect);
		assert!(b.is_empty());
		assert_eq!(b.readings(), 0);
		assert_eq!(b.deadline_ms(), None);

		// Larger than CAP (244) even when mtu > CAP.
		assert_eq!(
			b.push(&[0x22; 250], Urgency::RideAlong { fallback_ms: 100 }, false, 0, 512),
			PushOutcome::SendDirect
		);
		assert!(b.is_empty());
	}

	#[test]
	fn deadline_shortens_never_extends_and_expires_on_silent_fast_ecu() {
		let mut b: Batcher<244> = Batcher::new();
		assert_eq!(
			b.push(&[1, 2], Urgency::RideAlong { fallback_ms: 200 }, true, 100, 244),
			PushOutcome::Accepted
		);
		assert_eq!(b.deadline_ms(), Some(300));

		// Later frame with a later target (150 + 200 = 350) must NOT extend 300.
		assert_eq!(
			b.push(&[3, 4], Urgency::RideAlong { fallback_ms: 200 }, true, 150, 244),
			PushOutcome::Accepted
		);
		assert_eq!(b.deadline_ms(), Some(300));

		// Later frame with an earlier target (160 + 40 = 200) DOES shorten the deadline to 200.
		assert_eq!(
			b.push(&[5, 6], Urgency::RideAlong { fallback_ms: 40 }, true, 160, 244),
			PushOutcome::Accepted
		);
		assert_eq!(b.deadline_ms(), Some(200));

		assert!(!b.should_flush(199, 244));
		assert!(b.should_flush(200, 244));
		assert!(b.should_flush(250, 244));
	}
}
