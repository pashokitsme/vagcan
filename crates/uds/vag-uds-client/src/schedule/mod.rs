//! The bus scheduler's pure core: who is asked what, when, and who hears the answer.
//!
//! Design: `ARCHITECTURE.md` ("The dash" — "subscriptions, not a priority
//! queue" (owner, 2026-09-14). One [`Planner`] is the only thing that decides what goes
//! on the bus — on the board under embassy, and on the laptop under tokio for `watch`,
//! `measure` and the one-shot commands. It has **no clock, no bus and no runtime**:
//!
//! - consumers [`subscribe`](Planner::subscribe) to an identifier at a period, ask for
//!   one [`read_once`](Planner::read_once), or queue a raw [`exchange`](Planner::exchange);
//! - the shell asks [`due`](Planner::due) with the time, puts the [`Outgoing`] PDU on the
//!   bus, and hands the result back to [`answered`](Planner::answered) with the time the
//!   answer arrived, which returns the [`Delivery`]s to route to consumers.
//!
//! The shell owns the async side: a `Subscription` handle whose `Drop` calls
//! [`unsubscribe`](Planner::unsubscribe), the one-exchange-at-a-time transport, the clock.
//!
//! # Compression
//!
//! - One read per `(unit, identifier)` however many subscribe; the effective period is
//!   the shortest live one, and every subscriber gets every reading.
//! - A request carries the identifier that triggered it plus every other identifier of
//!   that unit that is due, or due within [`Budget::pull_forward_permille`] of its
//!   period, up to [`Budget::max_dids_per_request`], as one `22 d1 … dn`. A one-shot
//!   is due at once, so it rides with anything of its unit that is near, and a read
//!   pulled forward keeps its phase.
//! - The answer is cut by record length when the plan knows every length
//!   ([`split_by_lengths`]), by the unique-parse search otherwise ([`split_records`]).
//!   An answer that does not read exactly one way is not guessed: its identifiers go
//!   out singly next time.
//! - A unit is single-only for the planner's lifetime once it answers a
//!   multi-identifier request definitely against it: NRC `13` (incorrect length or format)
//!   or `14` (response too long), an empty positive answer, or three unsplittable answers
//!   in a row while not every record length is known. Any other NRC (`31`, a transient
//!   `21`/`22`) sends that batch's identifiers singly for one round. Silence never teaches
//!   anything: no answer is an absent unit, backed off like any other.
//! - A request for a [`Class::Timing`] identifier carries only Timing identifiers
//!   (normally one), and no other request carries one, so the speed answer stays short.
//!
//! # Budget
//!
//! Every send is spaced at least `1000 / ceiling_per_s` ms from the previous one, so no
//! 1000 ms window holds more than the ceiling. When a slot opens, the candidate sent is
//! the best by, in order:
//!
//! 1. Anything that is not [`Class::Timing`] and has been due for longer than
//!    [`Budget::starve_after_ms`] — nothing waits forever, on the board as on the laptop.
//! 2. [`Class::Timing`] — not thinned: no reading is lost, and one is late only when a
//!    starved item goes first, which costs it at most about one slot per starving read per
//!    `starve_after_ms`. A cap on timing consumers bounds how many there are, not bus time:
//!    a timing read on a unit that answers slower than its period is due again the moment it
//!    answers, and without rank 1 it would take every slot below it for good (PR #2 review,
//!    2026-09-14: one-shots and raw requests were never delivered at 21 ms). Under
//!    [`Budget::timing_yields_to_floor`] (the board's [`Budget::board`]) 3 goes before it.
//! 3. [`Class::Foreground`] while it has had fewer than `foreground_floor_per_s` sends
//!    in the last 1000 ms — the floor. It goes before Timing on the board, but never before a
//!    starved item (1): the panel is always under its floor, so a host request sharing a unit
//!    with the panel's reads would otherwise never go out (PR #2 review round 1 regression).
//! 4. [`Class::Remote`] — waits when the budget is short, never dropped.
//! 5. [`Class::Foreground`] above its floor.
//! 6. [`Class::Background`] — thinned first.
//!
//! and within one rank, the most overdue first. A read shared by several classes ranks
//! as the best of the classes due in it; each queued raw exchange ranks by its own class,
//! so a unit's Timing raw is not held behind a Remote one queued before it. Nothing is ever
//! dropped: over budget means later. A unit that stops answering is backed off (doubling from
//! [`Budget::backoff_first_ms`] to [`Budget::backoff_cap_ms`]), every subscriber of it is
//! told [`Miss::NoAnswer`] per failed attempt, and the other units keep their slots.
//!
//! # Assumptions the shell must hold
//!
//! - **One [`Outgoing`] in flight.** [`Planner::due`] returns [`Next::Idle`] until the
//!   token it sent is [`answered`](Planner::answered).
//! - **`7F xx 78` (response pending) is the transport's business.** The shell waits it
//!   out and hands over the final answer. A `78` that reaches the planner is taken as a
//!   refusal. The one exception: a unit heard from — a `78`, or late answers to earlier
//!   requests — whose answer did not come within the exchange's deadline is handed over as
//!   [`Answer::Busy`] (the board's fault-count shell, `ARCHITECTURE.md`).
//! - **`now_ms` is monotonic**, and in `answered` it is the moment the answer arrived:
//!   every [`Delivery`] is stamped with it, and `measure` times runs from it.
//! - Rates come from the caller (the plan's `hz`); the planner derives none.

#[cfg(test)]
mod lifecycle_tests;
mod planner;
mod split;
#[cfg(test)]
mod tests;

use alloc::vec::Vec;

pub use planner::{LEARNED_SINGLE_MAX, Planner};
pub use split::{Records, split_by_lengths, split_records};

/// A control unit: the id it is asked on and the id it answers on.
///
/// Both ids, not a unit number: the mapping between them is per id block (ISO 15765-4's
/// `+8` beside VW's own), and it is the shell's to resolve before subscribing.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct Unit {
	pub request: u16,
	pub response: u16,
}

/// Who a request is for, as the budget sees it.
///
/// Named for how the budget treats a consumer, not for which program it is, so one
/// planner serves both shells; the shell maps its consumers onto them:
///
/// | class | board | laptop |
/// |---|---|---|
/// | `Timing` | the stopwatch's speed channel during a run; a host's one timing subscription | `measure` |
/// | `Foreground` | the visible page, the stalk poll | `watch`, `info`, `faults` |
/// | `Remote` | the laptop's PDUs and normal subscriptions over USB or BLE | — |
/// | `Background` | pages not shown | anything polled for later |
///
/// The order of the variants is the order of precedence, floor aside (see the module
/// docs): `Timing` first, `Background` last.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub enum Class {
	/// Not thinned: ahead of everything but a starved item and, on the board, the
	/// foreground under its floor ([`Budget::timing_yields_to_floor`]) — which still yields
	/// to a starved item itself.
	Timing,
	/// Keeps [`Budget::foreground_floor_per_s`] whenever it wants it; above the floor it
	/// yields to `Remote`.
	Foreground,
	/// A client across a link: waits when the budget is short, never dropped.
	Remote,
	/// Thinned first.
	Background,
}

/// The limits one shell runs the planner under.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Budget {
	/// Exchanges per second, all classes together. Owner, 2026-09-13: 100, half of what
	/// the one conversation could do, so the car's units see a sparse, even trickle.
	pub ceiling_per_s: u16,
	/// What [`Class::Foreground`] keeps whenever it wants it. Owner, 2026-09-14: 25, a
	/// four-cell page.
	pub foreground_floor_per_s: u16,
	/// Identifiers in one `22` request. Default 8, the value the laptop's old `plan::BATCH`
	/// was measured at on the reference car (eight answered, twelve refused); a unit that
	/// accepts fewer is learned as single-only rather than guessed at.
	pub max_dids_per_request: u8,
	/// How near its due time, in thousandths of its period, a read is pulled into a
	/// request its unit is making anyway. 250 = a quarter period.
	pub pull_forward_permille: u16,
	/// The first wait after a unit fails to answer; it doubles per failure.
	pub backoff_first_ms: u32,
	/// The longest wait between attempts on a silent unit. Default 2 s, the firmware's
	/// `DEAD_BUS_GAP` before the planner.
	pub backoff_cap_ms: u32,
	/// Anything but `Timing` due for longer than this ranks ahead of `Timing` (behind the
	/// board's floor) until it is sent, so nothing waits forever. Owner, 2026-09-14: 5 s.
	pub starve_after_ms: u32,
	/// Whether [`Class::Foreground`] under its floor goes ahead of [`Class::Timing`].
	///
	/// `true` on the board ([`Budget::board`]): a host's timing channel on a unit that
	/// answers slower than its period is due again the moment it answers and would take
	/// every slot, so the panel's floor comes ahead of Timing and timing gets what is left.
	/// It comes ahead of Timing only, never ahead of a starved item — the panel is always
	/// under its floor, so a host request sharing a unit with the panel would otherwise never
	/// go out (PR #2 review round 1 regression). `false` on the laptop ([`Budget::default`]):
	/// a cable `measure`'s own foreground channels must not push its speed channel back.
	/// Decided 2026-09-14, in review of the timing link.
	pub timing_yields_to_floor: bool,
}

impl Budget {
	/// The dash board's budget: [`Budget::default`], with the panel's floor ahead of a
	/// host's timing channel ([`Budget::timing_yields_to_floor`]).
	pub fn board() -> Self {
		Budget {
			timing_yields_to_floor: true,
			..Self::default()
		}
	}
}

impl Default for Budget {
	fn default() -> Self {
		Budget {
			ceiling_per_s: 100,
			foreground_floor_per_s: 25,
			// The reference car's measurement shipped as the default, not a protocol limit: ISO
			// 14229-1 leaves the count to the server, and on that car eight answered and twelve
			// were refused. Known for one car only; another car's unit that takes fewer is
			// learned as single-only, never guessed at.
			max_dids_per_request: 8,
			pull_forward_permille: 250,
			backoff_first_ms: 250,
			backoff_cap_ms: 2000,
			starve_after_ms: 5000,
			timing_yields_to_floor: false,
		}
	}
}

/// A live subscription. Unsubscribing it is what dropping the shell's handle does.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct SubId(pub(crate) u32);

/// A one-shot read or a raw exchange, delivered exactly once.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct ReqId(pub(crate) u32);

/// Names the one request in flight; [`Planner::answered`] takes it back.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct Token(pub(crate) u32);

/// What [`Planner::due`] says to do.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Next {
	/// Put this on the bus now.
	Send(Outgoing),
	/// Nothing to send now. Ask again at `until_ms`; `None` means nothing will come due
	/// by time alone — wait for the answer in flight or for a new request.
	Idle { until_ms: Option<u64> },
}

/// One request for the bus.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Outgoing {
	pub token: Token,
	pub unit: Unit,
	/// The whole UDS request PDU, service id first.
	pub pdu: Vec<u8>,
}

/// What came back for an [`Outgoing`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Answer {
	/// A response PDU, service id first. A negative response (`7F sid nrc`) may come
	/// this way or as [`Answer::Refused`]; the planner treats both alike.
	Pdu(Vec<u8>),
	/// A negative response, by its NRC.
	Refused(u8),
	/// Nothing within the transport's deadline.
	NoAnswer,
	/// The request could not be put on the bus, or the bus failed under it.
	BusError,
	/// Nothing came back, and nothing was asked for: the request suppressed its positive
	/// response ([`expects_no_answer`]) and the shell waited a short while for a negative
	/// one that did not come. Neither evidence that the unit is there nor that it is not:
	/// the unit is not backed off, its backoff is not reset, and nobody else reading it
	/// is told of a miss. Only a raw exchange gets it; a read always expects an answer.
	NotExpected,
	/// The unit was heard on its answer id during the exchange but did not answer this request
	/// in time: it asked for more time (`7F xx 78`, `asked_for_time`) and the wait's end came
	/// first — the transport's pending deadline, or an exchange's own, as the board's fault count
	/// ends its exchanges 2 s from their start (`ARCHITECTURE.md`, "The dash") — or it only sent late answers to
	/// earlier requests (`asked_for_time` false). The board's shell hands it over for every
	/// exchange, raw or read, when anything was heard and no answer came (`Ended::Busy` in
	/// `vag-dash-fw`'s `exchange`); the laptop's never does.
	///
	/// The unit is there, not absent: its readers are told [`Miss::Busy`], a missed sample,
	/// never [`Miss::NoAnswer`]. It is backed off as a non-answer backs it off, every reader told
	/// `Busy`, so a unit busy for ever or every other time costs its neighbours what a silent one
	/// does (review rounds 3 and 5). The one exception is a unit a run is timing — one with a
	/// [`Class::Timing`] reader: its first `Busy` since it last answered costs no wait and tells
	/// only that exchange's readers, since one late answer on the speed's id must not push the run
	/// past the stopwatch's silence (review round 4); the second in a row backs it off.
	Busy { asked_for_time: bool },
}

/// ISO 14229-1: bit 7 of a sub-function asks the server to suppress its positive response.
const SUPPRESS_POSITIVE_RESPONSE: u8 = 0x80;

/// ISO 14229-1: a negative response's service id, and what a positive one adds to the
/// request's.
const NEGATIVE_RESPONSE: u8 = 0x7F;
const POSITIVE_OFFSET: u8 = 0x40;
/// The services of the read-only allowlist whose answers echo something of the request.
const READ_DATA_BY_IDENTIFIER: u8 = 0x22;
const SESSION_CONTROL: u8 = 0x10;
const READ_DTC_INFORMATION: u8 = 0x19;
const TESTER_PRESENT: u8 = 0x3E;

/// Whether `response` answers `request` — the one rule for every shell, the board's and the
/// laptop's (on-board fault-count review, 2026-09-27: they had one each).
///
/// A link can hand over an answer that arrived after its own request stopped waiting for it;
/// taken for the next request it would put one identifier's bytes under another's name, or a
/// fault count's codes under a host's question. So, by ISO 14229-1:
///
/// - a negative response is `7F <the request's service> <NRC>` — the NRC is not optional;
/// - a positive one's service id is the request's plus `0x40`, and
///   - a `22` answer starts with an identifier the request asked — any of them: ISO 14229-1
///     lets a unit leave out one it does not support, the first included, and the planner
///     takes that as the identifier `Absent` (review round 3) — or carries no record at all,
///     which answers no other identifier and is the planner's to judge (an empty positive
///     answer teaches it a unit is single-only);
///   - `10`, `19` and `3E` echo their sub-function, without the suppress-positive-response bit.
///
/// Anything else is a late answer to an earlier request: the shell drops it and waits on. What it
/// cannot drop is a late answer to a request its own request could have had: any `22` that asks
/// the identifier takes one — a batch `22 F4 0D F4 0C` takes the late `62 F4 0C …` of an earlier
/// single read of `F40C`, which then gets the stale record while `F40D` is `Absent` that round —
/// and any identical request does. Nothing in the answer tells them apart.
///
/// A refusal is the widest of these: `7F 22 <NRC>` names the service and no identifier, so a late
/// refusal of any `22` answers every `22` asked of the unit after it. Loosening this rule cannot
/// help — the protocol carries nothing to tell them apart by — so what a refusal is taken to mean
/// is the consumer's to bound. The board's: a late refusal of an identifier read taken for that of
/// `22 F1 87` struck a matched unit off for the boot (found 2026-10-20); a unit is now asked its
/// part number again on a refusal, never struck off by one
/// (`vag_dash_render::plan::PartCheck::Refused`).
pub fn answers(request: &[u8], response: &[u8]) -> bool {
	let Some(&sid) = request.first() else {
		return false;
	};
	match response {
		[NEGATIVE_RESPONSE, echoed, _, ..] => *echoed == sid,
		[NEGATIVE_RESPONSE, ..] => false,
		[positive, rest @ ..] if *positive == sid.wrapping_add(POSITIVE_OFFSET) => match sid {
			READ_DATA_BY_IDENTIFIER => rest.is_empty() || rest.get(..2).is_some_and(|echo| request[1..].chunks_exact(2).any(|did| did == echo)),
			SESSION_CONTROL | READ_DTC_INFORMATION | TESTER_PRESENT => request
				.get(1)
				.is_none_or(|sub| rest.first() == Some(&(sub & !SUPPRESS_POSITIVE_RESPONSE))),
			_ => true,
		},
		_ => false,
	}
}

/// Whether `pdu` is a request its unit answers only when it refuses it: a service with
/// a sub-function whose suppress-positive-response bit is set (ISO 14229-1). Of the
/// read-only allowlist that is DiagnosticSessionControl (`10`) and TesterPresent (`3E`);
/// ReadDataByIdentifier has no sub-function, and ReadDTCInformation's does not support
/// the bit, so `19 82` is a (malformed) request that still gets an answer.
pub fn expects_no_answer(pdu: &[u8]) -> bool {
	matches!(pdu, [0x10 | 0x3E, sub, ..] if sub & SUPPRESS_POSITIVE_RESPONSE != 0)
}

/// Why a subscriber got no reading, or a one-shot no data.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Miss {
	/// The unit did not answer.
	NoAnswer,
	/// The bus failed under the request.
	BusError,
	/// The unit refused the identifier, with this NRC (`31`: not supported).
	Refused(u8),
	/// A multi-identifier answer that left this identifier out — what a unit does with
	/// one it does not support.
	Absent,
	/// An answer that is not a response to what was asked.
	Malformed,
	/// The unit was heard from — it asked for more time, or sent late answers to earlier
	/// requests — and this request's answer did not come in time ([`Answer::Busy`]): a sample
	/// missed from a unit that is there, never an absent one.
	Busy,
}

/// What [`Planner::answered`] hands to consumers. `at_ms` is the `now_ms` given to
/// `answered`: the moment the answer arrived.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Delivery {
	/// A subscriber's reading: the record's bytes, identifier echo stripped.
	Reading {
		sub: SubId,
		unit: Unit,
		did: u16,
		data: Vec<u8>,
		at_ms: u64,
	},
	/// A subscriber's reading that did not come.
	Missed {
		sub: SubId,
		unit: Unit,
		did: u16,
		why: Miss,
		at_ms: u64,
	},
	/// A one-shot read's result.
	Once {
		req: ReqId,
		unit: Unit,
		did: u16,
		result: Result<Vec<u8>, Miss>,
		at_ms: u64,
	},
	/// A raw exchange's answer, as it came. `sent_ms` is the `now_ms` given to the
	/// [`Planner::due`] that sent it: from `sent_ms` to `at_ms` the exchange held the bus,
	/// and the time it waited in the queue before is not in it.
	Raw {
		req: ReqId,
		unit: Unit,
		answer: Answer,
		sent_ms: u64,
		at_ms: u64,
	},
}
