//! Which column of a recording is which channel of the plan — by identity, never by place.
//!
//! `watch --out` heads a column with the channel's name as `watch` shows it, not with its
//! address. So a heading is turned back into identities the way the writer turned
//! identities into headings: every channel `watch` offers for this car is named, and the
//! ones named like the heading are what the column can be. A plan channel takes a column
//! only when that is exactly one identity and it is the plan channel's — unit, identifier
//! and, for a converted value, where in the answer the field starts. A heading two channels
//! of this car share is refused rather than guessed.
//!
//! A column is one of two kinds, and the writer marks which:
//!
//! - **converted** — the number `watch` computed through the catalog row the plan was built
//!   from. It is turned back into the raw integer and scaled the way the board scales it, in
//!   `f32`; a number that is not a whole raw value on the plan's scaling means the recording
//!   was made with another scaling, and the column is not used.
//! - **`_raw`** — the unit's answer as hex, the identifier echo stripped: exactly what the
//!   board's own decoder reads, so it is decoded with the plan's layout.

use std::collections::BTreeSet;

use vag_cli_core::dash::{AlarmRule, Channel as PlanChannel, Page, Plan};
use vag_dash_render::plan::{Channel as DeviceChannel, Plan as DevicePlan};

use super::engine::{Series, address_name, channel_name};
use crate::plan::{Channel as Offered, hex_bytes};
use crate::render::plural;
use crate::watch::replay::{Column, Recording, unconverted};

/// Where a plan channel's values are in the recording.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Source {
	/// A column of converted values, by its place in [`Recording::columns`].
	Converted(usize),
	/// A column of raw answers.
	Raw(usize),
}

/// One plan channel's column, if the recording has one it can be sure of — and what the
/// person should be told about the ones it has not.
#[derive(Debug, Clone, PartialEq)]
pub struct Matched {
	/// One per plan channel, in plan order.
	pub sources: Vec<Option<Source>>,
	/// The channels the replay runs and the recording has no column for, in plan order.
	pub gaps: Vec<Gap>,
	/// What a match it made rests on, at `-v`.
	pub notes: Vec<String>,
}

/// Why a plan channel has no values in the replay.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum GapKind {
	/// No column of the recording is it.
	Missing,
	/// A column is named like it and like another channel of the car.
	Ambiguous,
	/// Its column holds a cell the plan's scaling cannot have produced.
	OffScale,
}

/// A plan channel the replay has no values for: one row of what `dev recording dash` says.
#[derive(Debug, Clone, PartialEq)]
pub struct Gap {
	pub kind: GapKind,
	/// `BOOST (01:202A)`.
	pub channel: String,
	/// Its unit's request id and its identifier: what `watch --did` takes.
	pub read: (u16, u16),
	/// `"Speed" names 2 channels: 01:1001, 02:2001`; empty for a missing one.
	pub detail: String,
}

impl Gap {
	/// `missing`, `ambiguous`, `off-scale`, the channel, and the detail.
	pub fn cells(&self) -> Vec<String> {
		let kind = match self.kind {
			GapKind::Missing => "missing",
			GapKind::Ambiguous => "ambiguous",
			GapKind::OffScale => "off-scale",
		};
		vec![kind.to_string(), self.channel.clone(), self.detail.clone()]
	}
}

/// The gaps as aligned rows, no header: `missing  BOOST (01:202A)`.
pub fn gap_rows(gaps: &[Gap]) -> Vec<String> {
	let mut table = vag_cli_core::table::Table::new(&["", "", ""]);
	for gap in gaps {
		table.row(gap.cells());
	}
	table.render(None).lines().skip(1).map(str::to_string).collect()
}

/// What each kind of gap rests on, once a kind, at `-v`.
pub fn caveats(gaps: &[Gap]) -> Vec<String> {
	let has = |kind: GapKind| gaps.iter().any(|g| g.kind == kind);
	let mut out = Vec::new();
	if has(GapKind::Missing) {
		out.push("missing: not in the recording, so no value and never an alarm".to_string());
	}
	if has(GapKind::Ambiguous) {
		// `watch` heads a column with a name and no unit, so a name two channels share is every
		// one of them. The owner's own name for one of them, written before the drive, is what
		// tells them apart.
		out.push("ambiguous: `watch` heads a column with a name and no unit, so which of the channels it holds is not known — not used".to_string());
	}
	if has(GapKind::OffScale) {
		out.push(
			"off-scale: the column was recorded with another scaling, or by a `watch` before 2026-09-26, which wrote an answer \
			 it could not convert as bare hex — not used"
				.to_string(),
		);
	}
	out
}

/// What to type so that a drive has these channels: record them again, after naming the
/// ambiguous ones apart. `plan` stands in when there is no gap to name.
pub fn fix(gaps: &[Gap], plan: &Plan) -> String {
	let reads: Vec<(u16, u16)> = match gaps.is_empty() {
		true => plan.channels.iter().map(|c| (c.unit, c.did)).collect(),
		false => gaps.iter().map(|g| g.read).collect(),
	};
	let record = format!("vagcan watch --did \"{}\" --out FILE", watch_spec(&reads));
	match gaps.iter().any(|g| g.kind == GapKind::Ambiguous) {
		true => format!("give each ambiguous one a name of its own in ~/.vagcan/names.csv (`vagcan dev glossary`), then `{record}`"),
		false => format!("record them: `{record}`"),
	}
}

/// `watch --did`'s spelling of the reads, one group a unit in the order first met:
/// `01:202A,F405 713:1001`.
fn watch_spec(reads: &[(u16, u16)]) -> String {
	let mut groups: Vec<(u16, Vec<u16>)> = Vec::new();
	for &(unit, did) in reads {
		match groups.iter_mut().find(|(u, _)| *u == unit) {
			Some((_, dids)) if dids.contains(&did) => {}
			Some((_, dids)) => dids.push(did),
			None => groups.push((unit, vec![did])),
		}
	}
	groups
		.iter()
		.map(|(unit, dids)| {
			let unit = vag_uds_client::address::UnitAddress::from_request(*unit).map_or_else(|| format!("{unit:03X}"), |a| a.label());
			let dids: Vec<String> = dids.iter().map(|d| format!("{d:04X}")).collect();
			format!("{unit}:{}", dids.join(","))
		})
		.collect::<Vec<_>>()
		.join(" ")
}

/// What a column can be: unit, identifier and — for a converted value — the field's bit
/// offset; a raw column is the whole answer, so `None`.
type Identity = (u16, u16, Option<u32>);

/// Match the recording's columns to the plan's channels. `offered` is every channel `watch`
/// offers for this car, which is what its headings were written from.
pub fn match_columns(columns: &[Column], offered: &[Offered], plan: &Plan) -> Matched {
	let meanings: Vec<BTreeSet<Identity>> = columns
		.iter()
		.map(|column| {
			// The writer heads a channel with a definition by its name and writes the value,
			// and one without by its name suffixed `_raw` and writes the bytes.
			let mut can_be: BTreeSet<Identity> = offered
				.iter()
				.filter(|c| c.def.is_some() != column.raw && c.label() == column.name)
				.map(|c| match column.raw {
					true => (c.request, c.did, None),
					false => {
						let (request, did, bit_offset) = c.key();
						(request, did, Some(bit_offset))
					}
				})
				.collect();
			// A channel nothing names is headed by its address, which says which it is.
			if column.raw
				&& let Some((request, did)) = address(&column.name)
			{
				can_be.insert((request, did, None));
			}
			can_be
		})
		.collect();

	let mut sources = Vec::with_capacity(plan.channels.len());
	let mut notes = Vec::new();
	let mut gaps = Vec::new();
	let mut by_name = Vec::new();
	let unused = unused(plan);
	for (index, channel) in plan.channels.iter().enumerate() {
		let exact = (channel.unit, channel.did, Some(channel.bit_offset));
		let whole = (channel.unit, channel.did, None);
		let hits: Vec<usize> = (0..columns.len())
			.filter(|&i| meanings[i].contains(&exact) || meanings[i].contains(&whole))
			.collect();
		let sure = hits.iter().copied().find(|&i| meanings[i].len() == 1);
		let name = name_of(channel);
		sources.push(sure.map(|i| match columns[i].raw {
			true => Source::Raw(i),
			false => Source::Converted(i),
		}));
		// Nothing the replay runs reads it, so whether the recording has it says nothing.
		if unused.contains(&index) {
			continue;
		}
		match (sure, hits.first()) {
			// An address heading says its unit; a name says nothing of one.
			(Some(i), _) if columns[i].raw && address(&columns[i].name).is_some() => {}
			(Some(_), _) => by_name.push(name),
			(None, Some(&i)) => {
				// `watch` heads a column with a name and no unit, so a name two channels share is
				// every one of them ([`caveats`]).
				let candidates: Vec<String> = meanings[i]
					.iter()
					.map(|&(unit, did, bits)| address_name(unit, did, bits.unwrap_or(0)))
					.collect();
				gaps.push(Gap {
					kind: GapKind::Ambiguous,
					channel: name,
					read: (channel.unit, channel.did),
					detail: format!(
						"{:?} names {} {}: {}",
						columns[i].name,
						meanings[i].len(),
						plural(meanings[i].len(), "channel"),
						candidates.join(", ")
					),
				});
			}
			(None, None) => gaps.push(Gap {
				kind: GapKind::Missing,
				channel: name,
				read: (channel.unit, channel.did),
				detail: String::new(),
			}),
		}
	}
	// `watch` names a column from the units it knew on the day: the car's record as it
	// stood, and the units it identified live. The plan's units are the record as it
	// stands now. Where the two differ, a unit only `watch` knew could have a channel of
	// the same name, and nothing in the recording says which unit a column is from.
	if !by_name.is_empty() {
		notes.push(format!(
			"matched by name: {}. Checked against the units of the car's record; a unit `watch` knew on the day \
			 and the record does not hold could share a name, and the recording does not say which unit a column is from",
			by_name.join(", ")
		));
	}
	Matched { sources, gaps, notes }
}

/// The plan channels the replay has no use for, by index: the lever's three, which only the
/// lever reads, and the stopwatch's speed when nothing the replay runs shows it — no page, no
/// alarm, and no page channel it is the specified value or the standstill of. Neither the lever
/// nor the stopwatch is replayed (`super::unreplayed`, said first), so a recording without these channels misses
/// nothing, and they are named in no note about columns (`ARCHITECTURE.md`, "The dash").
fn unused(plan: &Plan) -> BTreeSet<usize> {
	let mut out = BTreeSet::new();
	if let Some(stalk) = &plan.stalk {
		out.extend([stalk.rocker, stalk.switch, stalk.cruise].map(usize::from));
	}
	if let Some(stopwatch) = &plan.stopwatch
		&& !replayed(plan, stopwatch.speed)
	{
		out.insert(usize::from(stopwatch.speed));
	}
	out
}

/// Whether the replay shows or watches the channel at `index`: a page's cell or chart, an
/// alarm's channel or specified value, or the specified value or the standstill of a channel a
/// page shows.
fn replayed(plan: &Plan, index: u16) -> bool {
	let on_a_page = |index: u16| {
		plan.pages.iter().any(|page| match page {
			Page::Values { cells, .. } => cells.contains(&index),
			Page::Chart { channel, .. } => *channel == index,
		})
	};
	let watched = plan.alarms.iter().any(|alarm| {
		alarm.channel == index
			|| match &alarm.rule {
				AlarmRule::Bounds { .. } => false,
				AlarmRule::Drift { specified, .. } => *specified == index,
			}
	});
	// Read with a channel a page shows: its specified value, or the standstill a `zero_at_rest`
	// one is shown by.
	let stands_by = plan.standstill.is_some_and(|s| s.channel() == index);
	let explains = plan
		.channels
		.iter()
		.enumerate()
		.any(|(i, c)| (c.setpoint == Some(index) || (stands_by && c.zero_at_rest)) && on_a_page(i as u16));
	on_a_page(index) || watched || explains
}

/// `01/200A` — how `watch` heads a channel nothing names — as a unit and an identifier.
fn address(heading: &str) -> Option<(u16, u16)> {
	let (unit, did) = heading.split_once('/')?;
	let unit = vag_uds_client::address::parse(unit).ok()?;
	let did = u16::from_str_radix(did, 16).ok()?;
	Some((unit.request, did))
}

fn name_of(channel: &PlanChannel) -> String {
	channel_name(&channel.label, channel.unit, channel.did, channel.bit_offset)
}

/// Every plan channel's readings out of the recording, in its own time where the file
/// gives one: `None` for a channel with no column, and for one whose column holds a cell
/// the plan's scaling cannot have produced, which is a [`GapKind::OffScale`] in `gaps`.
///
/// A reading is what the board's store would hold after it: a value, or `None` where the
/// unit answered with nothing the board decodes. A read that missed is `None` too, as on
/// the board — and a recording says one only by an empty cell whose own `_t_s` holds a
/// time (`watch --out` since 2026-09-26). An empty cell with no time of its own says
/// nothing: not heard yet, or a row between sweeps in a recording older than per-column
/// times, which leaves whole rows empty.
///
/// A converted column holds numbers on the plan's scaling, `0x…` cells and empty ones;
/// anything else drops the whole column (the owner's call, 2026-09-26). `watch` writes a
/// number exactly, so one the scaling cannot have produced was produced by another — or
/// is an older recording's unconverted answer written as bare hex, which nothing tells
/// apart from a number. Neither is salvaged: keeping the cells that happen to fit would
/// put numbers on the glass the board never shows.
pub fn series(recording: &Recording, sources: &[Option<Source>], plan: &Plan, device: &DevicePlan, gaps: &mut Vec<Gap>) -> Vec<Option<Series>> {
	sources
		.iter()
		.enumerate()
		.map(|(k, source)| {
			let source = (*source)?;
			let (owned, board) = (plan.channels.get(k)?, device.channels.get(k)?);
			let column = match source {
				Source::Converted(i) | Source::Raw(i) => i,
			};
			let mut out: Series = Vec::new();
			for (row, (t, cells)) in recording.samples.iter().enumerate() {
				let own_time = recording.read_at.get(row).and_then(|r| r.get(column).copied().flatten());
				let Some(cell) = cells.get(column).and_then(|c| c.as_deref()) else {
					// A time and no value: the read at that time missed.
					if let Some(missed) = own_time {
						out.push((to_ms(missed), None));
					}
					continue;
				};
				let at = own_time.unwrap_or(*t);
				let value = match source {
					Source::Raw(_) => hex_bytes(cell).and_then(|bytes| board.decode(&bytes)),
					// An answer `watch` could not convert, marked: its bytes, through the board's
					// own decoder, which makes of them what the board would — nothing, for none.
					Source::Converted(_) => match unconverted(cell) {
						Some(bytes) => board.decode(&bytes),
						None => match written_number(cell).and_then(|v| on_the_boards_scale(v, owned, board)) {
							Some(value) => Some(value),
							None => {
								// Why it can be: [`caveats`].
								gaps.push(Gap {
									kind: GapKind::OffScale,
									channel: name_of(owned),
									read: (owned.unit, owned.did),
									detail: format!("{cell:?} is not a number on the plan's scaling (×{} {:+})", owned.factor, owned.offset),
								});
								return None;
							}
						},
					},
				};
				out.push((to_ms(at), value));
			}
			// A value repeats on every row until it is read again; one reading is one entry.
			out.sort_by_key(|(t, _)| *t);
			out.dedup_by_key(|(t, _)| *t);
			Some(out)
		})
		.collect()
}

/// A cell as the number `watch --out` wrote, or `None` for one it cannot have written.
///
/// It writes `format!("{v}")` of an `f64`: `Display` prints the shortest decimal that reads
/// back to the value and never an exponent, so below one it starts `0.` and never `0` then
/// another digit (`a_number_as_watch_writes_it_…` pins this). `0100` parses, and is not one;
/// nor is `1E05`, old bare hex that `f64`'s parser reads as 100000, nor `inf` or `NaN`.
fn written_number(cell: &str) -> Option<f64> {
	let leading_zero = cell.len() > 1 && cell.starts_with('0') && cell.as_bytes()[1].is_ascii_digit();
	if leading_zero || cell.bytes().any(|b| b.is_ascii_alphabetic()) {
		return None;
	}
	cell.parse().ok()
}

/// How far from a whole raw count a recorded value may invert and still be on the plan's
/// scaling. Floating-point error, not a judgement: see [`on_the_boards_scale`].
const RAW_SLACK: f64 = 1e-3;

/// A converted value as the board would have computed it: back to the raw integer through
/// the plan's own scaling, then `raw × factor + offset` in `f32`. `None` when the value is
/// not a whole raw value on that scaling, or the raw value does not fit the field: the
/// board never reads more bits than `bit_length`, so it cannot have shown one outside them.
///
/// Whole within [`RAW_SLACK`], a fixed amount in raw counts: `watch` writes the value with
/// `{v}`, which reads back exactly, so a value on this scaling inverts to within a few ulps
/// of an integer — at a raw value near 2³² that is around 1e-6. A bound that grew with the
/// value passed every number past half a million on any scaling.
fn on_the_boards_scale(value: f64, owned: &PlanChannel, board: &DeviceChannel) -> Option<f32> {
	if owned.factor == 0.0 || !value.is_finite() {
		return None;
	}
	let raw = (value - owned.offset) / owned.factor;
	let whole = raw.round();
	if (raw - whole).abs() > RAW_SLACK || !fits(whole, owned.bit_length, owned.signed) {
		return None;
	}
	Some(whole as f32 * board.factor + board.offset)
}

/// Whether a whole raw value is one a field `bits` wide can hold.
fn fits(raw: f64, bits: u32, signed: bool) -> bool {
	let bits = bits.min(64) as i32;
	let (least, most) = match signed {
		// A 1-bit field is never sign-extended, on the board or here: 0 or 1.
		true if bits > 1 => (-(2f64.powi(bits - 1)), 2f64.powi(bits - 1) - 1.0),
		_ => (0.0, 2f64.powi(bits) - 1.0),
	};
	(least..=most).contains(&raw)
}

/// Seconds of the recording's clock as milliseconds.
pub fn to_ms(seconds: f64) -> u64 {
	(seconds * 1000.0).round().max(0.0) as u64
}

#[cfg(test)]
mod tests {
	use super::*;
	use std::borrow::Cow;
	use vag_data_labels::catalog::{MeasurementDef, ReadId, Scaling};
	use vag_data_labels::measure::{LinearScale, RawForm};

	const ENGINE: u16 = 0x7E0;
	const GEARBOX: u16 = 0x7E1;

	/// A channel `watch` offers, named and scaled ×0.01 — every number neutral.
	fn offered(request: u16, did: u16, name: &'static str, raw_form: RawForm) -> Offered {
		Offered {
			request,
			did,
			def: Some(MeasurementDef {
				name: Cow::Borrowed(name),
				unit: Cow::Borrowed(""),
				address: ReadId::Uds(did),
				raw_form,
				scaling: Scaling::Linear(LinearScale { factor: 0.01, offset: 0.0 }),
			}),
			named: None,
			proven: false,
			text_id: None,
			selected: false,
		}
	}

	fn plan_channel(unit: u16, did: u16, bit_offset: u32, label: &str) -> PlanChannel {
		PlanChannel {
			unit,
			did,
			bit_offset,
			bit_length: 16,
			signed: true,
			big_endian: true,
			factor: 0.01,
			offset: 0.0,
			decimals: 2,
			unit_text: String::new(),
			label: label.to_string(),
			proven: false,
			hz: 10.0,
			source: String::new(),
			setpoint: None,
			zero_at_rest: false,
		}
	}

	/// The channels, and a unit for each request id they name: a plan lists every channel's unit.
	fn plan(channels: Vec<PlanChannel>) -> Plan {
		let mut requests: Vec<u16> = channels.iter().map(|c| c.unit).collect();
		requests.dedup();
		let units = requests
			.into_iter()
			.map(|request| vag_cli_core::dash::Unit {
				request,
				response: request + 8,
				part_number: "PART".into(),
				odx_name: None,
			})
			.collect();
		Plan {
			vin: "TESTVIN0000000001".into(),
			language: "en".into(),
			units,
			channels,
			pages: vec![],
			alarms: vec![],
			stalk: None,
			stopwatch: None,
			buttons: vec![],
			strip: None,
			standstill: None,
		}
	}

	fn columns(csv: &str) -> Recording {
		Recording::parse(csv).unwrap()
	}

	#[test]
	fn columns_are_matched_by_identity_whatever_order_the_recording_has_them_in() {
		let offered = [
			offered(ENGINE, 0x1001, "One", RawForm::I16Be),
			offered(ENGINE, 0x1002, "Two", RawForm::I16Be),
			offered(ENGINE, 0x1003, "Three", RawForm::I16Be),
		];
		let plan = plan(vec![
			plan_channel(ENGINE, 0x1001, 0, "one"),
			plan_channel(ENGINE, 0x1002, 0, "two"),
			plan_channel(ENGINE, 0x1003, 0, "three"),
		]);
		// Another order, and a column the plan does not have in between.
		let recording = columns("t_s,Three,Other,One,Two\n0.0,1,2,3,4\n");
		let matched = match_columns(&recording.columns, &offered, &plan);
		assert_eq!(
			matched.sources,
			[Some(Source::Converted(2)), Some(Source::Converted(3)), Some(Source::Converted(0))]
		);
		assert_eq!(matched.notes.len(), 1, "only the caveat on names: {:?}", matched.notes);
		assert!(matched.gaps.is_empty(), "{:?}", matched.gaps);
	}

	#[test]
	fn a_match_by_name_says_what_it_was_checked_against() {
		// `watch` heads a column from the units it knew on the day — the car's record as
		// it stood, and the units it identified live — which need not be the record the
		// plan was built from. A unit only it knew could share the name, and nothing here
		// can see that; an address heading names its unit and needs no caveat.
		let offered = [offered(ENGINE, 0x1001, "One", RawForm::I16Be)];
		let plan = plan(vec![plan_channel(ENGINE, 0x1001, 0, "one"), plan_channel(ENGINE, 0x1004, 0, "raw")]);
		let by_name = match_columns(&columns("t_s,One\n0.0,1\n").columns, &offered, &plan);
		assert!(
			by_name
				.notes
				.iter()
				.any(|n| n.starts_with("matched by name: one (01:1001).") && n.contains("the car's record")),
			"{:?}",
			by_name.notes
		);
		let by_address = match_columns(&columns("t_s,01/1004_raw\n0.0,0001\n").columns, &offered, &plan);
		assert_eq!(by_address.sources, [None, Some(Source::Raw(0))]);
		assert!(!by_address.notes.iter().any(|n| n.contains("matched by name")), "{:?}", by_address.notes);
	}

	#[test]
	fn a_field_is_its_own_identity_and_a_raw_answer_serves_every_field_of_it() {
		// Two fields of one identifier: the converted column is the one at its bit offset.
		let offered = [
			offered(ENGINE, 0x1001, "Low", RawForm::I16Be),
			offered(
				ENGINE,
				0x1001,
				"High",
				RawForm::Int {
					byte_offset: 2,
					byte_length: 2,
					signed: true,
					big_endian: true,
				},
			),
		];
		let plan = plan(vec![
			plan_channel(ENGINE, 0x1001, 16, "high"),
			plan_channel(ENGINE, 0x1001, 0, "low"),
			plan_channel(ENGINE, 0x1004, 0, "raw a"),
			plan_channel(ENGINE, 0x1004, 16, "raw b"),
		]);
		let recording = columns("t_s,Low,High,01/1004_raw\n0.0,1,2,00010002\n");
		let matched = match_columns(&recording.columns, &offered, &plan);
		assert_eq!(
			matched.sources,
			[
				Some(Source::Converted(1)),
				Some(Source::Converted(0)),
				Some(Source::Raw(2)),
				Some(Source::Raw(2))
			]
		);
	}

	#[test]
	fn a_heading_two_channels_share_is_not_guessed_and_a_missing_channel_is_said() {
		// One name on two units: `watch` writes no unit into the heading.
		let offered = [
			offered(ENGINE, 0x1001, "Speed", RawForm::I16Be),
			offered(GEARBOX, 0x2001, "Speed", RawForm::I16Be),
		];
		let plan = plan(vec![plan_channel(ENGINE, 0x1001, 0, "speed"), plan_channel(ENGINE, 0x1009, 0, "absent")]);
		let recording = columns("t_s,Speed\n0.0,1\n");
		let matched = match_columns(&recording.columns, &offered, &plan);
		assert_eq!(matched.sources, [None, None]);
		assert!(matched.notes.is_empty(), "{:?}", matched.notes);
		// One row a channel, in plan order, aligned; why each kind is not used at `-v`.
		assert_eq!(
			gap_rows(&matched.gaps),
			[
				"ambiguous  speed (01:1001)   \"Speed\" names 2 channels: 01:1001, 02:2001",
				"missing    absent (01:1009)",
			]
		);
		let caveats = caveats(&matched.gaps);
		assert_eq!(caveats.len(), 2, "{caveats:?}");
		assert!(caveats[0].starts_with("missing: not in the recording, so no value and never an alarm"));
		assert!(caveats[1].starts_with("ambiguous: `watch` heads a column with a name and no unit"));
		// What to type: the ambiguous one named apart, then both recorded, one group a unit.
		assert_eq!(
			fix(&matched.gaps, &plan),
			"give each ambiguous one a name of its own in ~/.vagcan/names.csv (`vagcan dev glossary`), \
			 then `vagcan watch --did \"01:1001,1009\" --out FILE`"
		);
		assert_eq!(fix(&matched.gaps[1..], &plan), "record them: `vagcan watch --did \"01:1009\" --out FILE`");
		assert_eq!(
			watch_spec(&[(ENGINE, 0x1001), (GEARBOX, 0x2001), (ENGINE, 0x1001), (ENGINE, 0x1002)]),
			"01:1001,1002 02:2001"
		);
	}

	/// The replay runs neither the lever nor the stopwatch (`super::unreplayed` says so first),
	/// so a recording without their channels misses nothing it could have shown: they are not
	/// listed as missing. A stopwatch speed a page shows is a channel like any other.
	#[test]
	fn the_lever_and_a_stopwatch_speed_on_no_page_are_not_said_to_be_missing() {
		use vag_cli_core::dash::{Page, Stalk, Stopwatch};
		const COLUMN: u16 = 0x75A;
		let one = [offered(ENGINE, 0x1001, "One", RawForm::I16Be)];
		let mut owned = plan(vec![
			plan_channel(ENGINE, 0x1001, 0, "one"),
			plan_channel(ENGINE, 0x1002, 0, "speed"),
			plan_channel(COLUMN, 0x4C21, 16, "rocker"),
			plan_channel(COLUMN, 0x4C21, 24, "switch"),
			plan_channel(ENGINE, 0x2001, 0, "cruise"),
			plan_channel(ENGINE, 0x1009, 0, "absent"),
		]);
		owned.pages = vec![Page::Values {
			title: "T".into(),
			cells: vec![0, 5],
			volts: true,
		}];
		owned.stalk = Some(Stalk {
			rocker: 2,
			switch: 3,
			cruise: 4,
			rocker_states: vec![],
			switch_states: vec![],
			cruise_states: vec![],
			next: 0,
			previous: 1,
			measure: 2,
			switch_off: 0,
			cruise_off: 0,
		});
		owned.stopwatch = Some(Stopwatch {
			speed: 1,
			km_h_per_unit: 0.0,
			marks: vec![60],
		});
		let recording = columns("t_s,One\n0.0,1\n");
		let missing = |owned: &Plan| {
			let matched = match_columns(&recording.columns, &one, owned);
			matched
				.gaps
				.iter()
				.filter(|g| g.kind == GapKind::Missing)
				.map(|g| g.channel.clone())
				.collect::<Vec<_>>()
				.join(", ")
		};
		assert_eq!(missing(&owned), "absent (01:1009)");
		owned.pages = vec![Page::Values {
			title: "T".into(),
			cells: vec![0, 1, 5],
			volts: true,
		}];
		assert_eq!(missing(&owned), "speed (01:1002), absent (01:1009)");
		// Nor on no page when a `zero_at_rest` channel a page shows asks it whether the car
		// stands (`ARCHITECTURE.md`, "Permanent dash invariants"): the replay reads it with that channel.
		let mut resting = owned.clone();
		resting.pages = vec![Page::Values {
			title: "T".into(),
			cells: vec![0, 5],
			volts: true,
		}];
		resting.channels[0].zero_at_rest = true;
		resting.standstill = Some(vag_cli_core::dash::Standstill::Speed { channel: 1 });
		assert_eq!(missing(&resting), "speed (01:1002), absent (01:1009)");
		// Nor is any other note about columns written for them: a heading the cruise status
		// shares with a gearbox channel is not worth a word when nothing reads either.
		let shared = [
			offered(ENGINE, 0x1001, "One", RawForm::I16Be),
			offered(ENGINE, 0x2001, "Cruise", RawForm::I16Be),
			offered(GEARBOX, 0x2001, "Cruise", RawForm::I16Be),
		];
		let matched = match_columns(&columns("t_s,One,Cruise\n0.0,1,0\n").columns, &shared, &owned);
		assert!(!matched.notes.iter().any(|n| n.contains("cruise")), "{:?}", matched.notes);
		assert!(!matched.gaps.iter().any(|g| g.channel.contains("cruise")), "{:?}", matched.gaps);
	}

	#[test]
	fn values_come_out_on_the_boards_scale_at_their_own_read_time() {
		let offered = [offered(ENGINE, 0x1001, "One", RawForm::I16Be)];
		let owned = plan(vec![plan_channel(ENGINE, 0x1001, 0, "one"), plan_channel(ENGINE, 0x1004, 0, "raw")]);
		let device = owned.to_device();
		// Per-column times; a value repeated on the next row; a read that missed (a time and
		// no value); a column not heard yet (neither); an answer `watch` could not convert,
		// marked, decoded by the board's own decoder, and a marked empty answer; and a raw
		// answer by the plan's layout (0xFF38 = -200 → -2.00). The raw column has no time of
		// its own, so its empty cells say nothing.
		let recording = columns(
			"t_s,One_t_s,One,01/1004_raw\n0.100,0.050,-2.3,FF38\n0.200,0.050,-2.3,\n0.300,0.250,0x0064,0064\n0.400,0.350,,0064\n\
			 0.500,0.450,0x05,\n0.600,,,\n0.700,0.650,0x,\n",
		);
		let matched = match_columns(&recording.columns, &offered, &owned);
		let mut notes = Vec::new();
		let series = series(&recording, &matched.sources, &owned, &device, &mut notes);
		assert!(notes.is_empty(), "{notes:?}");
		assert_eq!(
			series[0],
			Some(vec![
				(50, Some(-230.0f32 * 0.01)),
				(250, Some(1.0)),
				(350, None),
				(450, None),
				(650, None)
			]),
			"0x05 is one byte where the field is two, 0x no byte: the board makes nothing of either"
		);
		assert_eq!(series[1], Some(vec![(100, Some(-2.0)), (300, Some(1.0)), (400, Some(1.0))]));
	}

	#[test]
	fn an_empty_cell_with_no_time_of_its_own_is_not_a_miss() {
		// Recordings older than per-column times leave whole rows empty between sweeps —
		// `research/dumps/drive-gear.csv` has hundreds, interleaved. Reading those as misses
		// put a dash on the panel every other row.
		let offered = [offered(ENGINE, 0x1001, "A", RawForm::I16Be)];
		// ×1: at the fixture's ×0.01, 806 is raw 80600, past a 16-bit field.
		let mut channel = plan_channel(ENGINE, 0x1001, 0, "a");
		channel.factor = 1.0;
		let owned = plan(vec![channel]);
		let device = owned.to_device();
		let read = |csv: &str| {
			let recording = columns(csv);
			let matched = match_columns(&recording.columns, &offered, &owned);
			series(&recording, &matched.sources, &owned, &device, &mut Vec::new())
		};
		assert_eq!(read("t_s,A\n0.0,5\n0.1,\n0.2,5\n"), [Some(vec![(0, Some(5.0)), (200, Some(5.0))])]);
		// That file's shape: a named column and a bare identifier, then empty rows.
		assert_eq!(
			read("t_s,A,0102\n0.000,806,00\n0.776,1029,00\n341.004,,\n354.027,,\n367.056,1100,00\n"),
			[Some(vec![(0, Some(806.0)), (776, Some(1029.0)), (367_056, Some(1100.0))])]
		);
	}

	/// One channel planned `factor` over a field `bits` wide, and what `series` makes of a
	/// one-column recording of it.
	fn read_on(factor: f64, bits: u32, csv: &str) -> (Vec<Option<Series>>, Vec<Gap>) {
		let offered = [offered(ENGINE, 0x1001, "One", RawForm::I16Be)];
		let mut channel = plan_channel(ENGINE, 0x1001, 0, "one");
		channel.factor = factor;
		channel.bit_length = bits;
		let owned = plan(vec![channel]);
		let device = owned.to_device();
		let recording = columns(csv);
		let matched = match_columns(&recording.columns, &offered, &owned);
		let mut notes = Vec::new();
		let series = series(&recording, &matched.sources, &owned, &device, &mut notes);
		(series, notes)
	}

	/// [`read_on`] over an unsigned field.
	fn read_on_unsigned(factor: f64, bits: u32, csv: &str) -> (Vec<Option<Series>>, Vec<Gap>) {
		let offered = [offered(ENGINE, 0x1001, "One", RawForm::I16Be)];
		let mut channel = plan_channel(ENGINE, 0x1001, 0, "one");
		(channel.factor, channel.bit_length, channel.signed) = (factor, bits, false);
		let owned = plan(vec![channel]);
		let device = owned.to_device();
		let recording = columns(csv);
		let matched = match_columns(&recording.columns, &offered, &owned);
		let mut notes = Vec::new();
		let series = series(&recording, &matched.sources, &owned, &device, &mut notes);
		(series, notes)
	}

	#[test]
	fn any_cell_off_the_plans_scaling_drops_the_column() {
		// `watch` writes a number with `{v}`, which reads back exactly: a number the plan's
		// scaling cannot have produced was produced by another, or is not a number at all.
		// Planned ×0.75 and recorded ×1, keeping the cells that happen to fit would show 3
		// and 6 where the board shows 2.25 and 4.5, or 1002 where it shows 751.5. Nothing is
		// salvaged: the owner's call, 2026-09-26.
		for (bits, csv) in [
			(16, "t_s,One\n0.0,3\n0.1,4\n0.2,6\n"),
			(16, "t_s,One\n0.0,3\n0.1,10\n0.2,6\n"),
			(16, "t_s,One\n0.0,1000\n0.1,1001\n0.2,1002\n"),
			(32, "t_s,One\n0.0,3\n0.1,1000\n0.2,6\n"),
		] {
			let (series, notes) = read_on(0.75, bits, csv);
			assert_eq!(series, [None], "{bits}-bit: {csv:?}");
			assert_eq!(notes.len(), 1, "{notes:?}");
			assert!(notes[0].detail.contains("not a number on the plan's scaling (×0.75 +0)"), "{notes:?}");
		}
	}

	#[test]
	fn an_old_recordings_bare_hex_drops_the_column_and_says_why() {
		// Before 2026-09-26 `watch --out` wrote an answer it could not convert as bare hex in
		// the converted column. Nothing tells all of that from a number, so a column holding
		// any is not used — and the note says it may be that, not only another scaling.
		for cell in ["0B", "01", "0B34", "0100"] {
			let (series, notes) = read_on(0.01, 16, &format!("t_s,One\n0.0,-2.3\n0.1,{cell}\n"));
			assert_eq!(series, [None], "{cell}");
			assert_eq!(notes[0].kind, GapKind::OffScale, "{notes:?}");
			let said = caveats(&notes);
			assert!(said.iter().any(|c| c.contains("bare hex") && c.contains("before 2026-09-26")), "{said:?}");
		}
		// Numbers that fit are the values the board computes.
		let (series, notes) = read_on(0.01, 16, "t_s,One\n0.0,-2.3\n0.3,100\n0.4,0\n0.5,0.5\n");
		assert!(notes.is_empty(), "{notes:?}");
		assert_eq!(
			series[0],
			Some(vec![
				(0, Some(-230.0f32 * 0.01)),
				(300, Some(10_000.0f32 * 0.01)),
				(400, Some(0.0)),
				(500, Some(50.0f32 * 0.01))
			])
		);
	}

	#[test]
	fn old_bare_hex_that_parses_as_an_exponent_or_overflows_the_field_drops_the_column() {
		// `1E05` is the bytes 1E 05 as old `watch --out` wrote them, and `f64` reads it as
		// 100000; `9999` is only digits, and an 8-bit field holds at most 255.
		for (bits, cell) in [(16, "1E05"), (16, "1e3"), (8, "9999"), (8, "-1")] {
			let csv = format!("t_s,One\n0.0,3\n0.1,{cell}\n0.2,6\n");
			let (series, notes) = read_on_unsigned(1.0, bits, &csv);
			assert_eq!(series, [None], "{bits}-bit: {cell}");
			assert!(notes[0].detail.contains("not a number on the plan's scaling"), "{notes:?}");
		}
		// The ends of the field are values the board can show.
		let (series, notes) = read_on_unsigned(1.0, 8, "t_s,One\n0.0,0\n0.1,255\n");
		assert!(notes.is_empty(), "{notes:?}");
		assert_eq!(series[0], Some(vec![(0, Some(0.0)), (100, Some(255.0))]));
		let (series, notes) = read_on(1.0, 8, "t_s,One\n0.0,-128\n0.1,127\n");
		assert!(notes.is_empty(), "{notes:?}");
		assert_eq!(series[0], Some(vec![(0, Some(-128.0)), (100, Some(127.0))]));
		let (series, _) = read_on(1.0, 8, "t_s,One\n0.0,128\n");
		assert_eq!(series, [None]);
		let (series, notes) = read_on(1.0, 1, "t_s,One\n0.0,0\n0.1,1\n");
		assert!(notes.is_empty(), "a 1-bit field reads 0 or 1, signed or not: {notes:?}");
		assert_eq!(series[0], Some(vec![(0, Some(0.0)), (100, Some(1.0))]));
	}

	#[test]
	fn a_number_as_watch_writes_it_never_has_an_exponent_or_a_leading_zero_before_a_digit() {
		// `watch --out` writes `format!("{v}")` of an `f64`. `Display` for a float prints
		// the shortest decimal that reads back to it and never an exponent (unlike `{:e}`
		// or `Debug` for very large and very small values), so a number starts `0.` below
		// one and never `0` followed by another digit. This pins why `0100` is not a number
		// `watch` writes, though it parses as one.
		assert_eq!(format!("{}", 1e21f64), "1000000000000000000000");
		assert_eq!(format!("{}", 1e-7f64), "0.0000001");
		assert_eq!(format!("{}", 0.5f64), "0.5");
		assert_eq!(format!("{}", -0.0f64), "-0");
		assert_eq!(format!("{}", 0.0f64), "0");
		assert_eq!(format!("{}", 100.0f64), "100");
	}

	#[test]
	fn a_large_raw_value_fits_only_its_own_scaling() {
		// A tolerance that grew with the raw value passed everything past half a million:
		// 32-bit, planned ×0.75, recorded ×1, `1000000` is raw 1333333.33 and was kept as
		// 999999.75 where the board shows 750000.
		let (series, notes) = read_on(0.75, 32, "t_s,One\n0.0,1000000\n");
		assert_eq!(series, [None]);
		assert!(notes[0].detail.contains("not a number on the plan's scaling"), "{notes:?}");
	}

	#[test]
	fn a_correct_column_with_raw_values_near_the_top_of_32_bits_is_kept() {
		// What `watch` writes is `{v}` of `raw × factor + offset` in f64, which reads back
		// exactly; inverting it is off by a few ulps at most, far under the bound — with a
		// factor no power of two divides and an offset.
		for (factor, offset) in [(0.1, -40.0), (0.75, -40.0), (0.001, 273.15)] {
			let mut owned = plan_channel(ENGINE, 0x1001, 0, "one");
			(owned.factor, owned.offset, owned.bit_length, owned.signed) = (factor, offset, 32, false);
			let board = plan(vec![owned.clone()]).to_device().channels[0];
			for raw in [u64::from(u32::MAX), u64::from(u32::MAX) - 1, 4_000_000_001, 2_147_483_647, 1, 0] {
				let written = format!("{}", raw as f64 * factor + offset);
				let read: f64 = written.parse().unwrap();
				let off = ((read - offset) / factor - raw as f64).abs();
				assert!(
					off < RAW_SLACK / 100.0,
					"×{factor} {offset:+}: raw {raw} inverts {off} off — the bound is too tight"
				);
				assert_eq!(
					on_the_boards_scale(read, &owned, &board),
					Some(raw as f32 * board.factor + board.offset),
					"×{factor} {offset:+}: raw {raw} written as {written}"
				);
			}
		}
	}

	#[test]
	fn a_column_recorded_on_another_scaling_is_not_used() {
		let offered = [offered(ENGINE, 0x1001, "One", RawForm::I16Be)];
		let owned = plan(vec![plan_channel(ENGINE, 0x1001, 0, "one")]);
		let device = owned.to_device();
		let recording = columns("t_s,One\n0.0,-2.305\n");
		let matched = match_columns(&recording.columns, &offered, &owned);
		let mut notes = Vec::new();
		assert_eq!(series(&recording, &matched.sources, &owned, &device, &mut notes), [None]);
		assert!(notes[0].detail.contains("not a number on the plan's scaling"), "{notes:?}");
	}
}
