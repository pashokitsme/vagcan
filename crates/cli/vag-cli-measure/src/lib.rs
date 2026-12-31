//! `vagcan measure` — time an acceleration run from the car's own speed signal.
//!
//! The design is `docs/superpowers/specs/2026-08-03-measure-design.md`; the two
//! rules that shape every module here are worth repeating at the door.
//!
//! **Two kinds of number, and only two.** Everything shown is either *read* — a
//! value that was on the bus and whose meaning is proven by a catalog row or by
//! SAE J1979 — or *derived*, computed here from read values. The `(raw)` class
//! the rest of this crate deals with does not exist in `measure`: an unproven byte
//! cannot be timed, integrated or differentiated, and a channel that will not
//! resolve is a channel this command does without.
//!
//! **The file holds raw samples; derivatives are recomputed.** Nothing shown
//! live is ever saved. That is what lets a method be corrected afterwards
//! without re-driving the car, and every correction in the design's history so
//! far has needed it.
//!
//! This file is the command and the poll loop. Two things about the loop are
//! load-bearing and easy to undo by accident:
//!
//! * **The keyboard never waits for the bus.** Every read is a subscription on
//!   the bus scheduler, and the loop waits on the next arrival and the next frame
//!   together, draining the keyboard after either — so `Esc` is taken within a
//!   frame however long a unit takes to answer.
//! * **No session control is ever sent.** `measure` reads a fixed handful of
//!   known identifiers with `0x22` and nothing else. The danger is what a sweep
//!   can provoke; this is `watch` with a stopwatch.

use std::collections::BTreeMap;
use std::io;
use std::time::{Duration, Instant};

use anyhow::{Context, Result};
use crossterm::event::{self, Event as TermEvent, KeyEventKind};
use ratatui::prelude::*;
use serde_json::{Map, Value, json};

// `ui` is deliberately not re-exported: this crate has its own, the live
// stopwatch screen, and core's shared widgets are reached by their own name.
pub use vag_cli_core::{analyse, config, datadir, device, extracted, glossary, plan, progress, project, registry, units, vcdslog};

pub mod args;
pub mod carfile;
pub mod channels;
pub mod coastdown;
pub mod derive;
pub mod messages;
pub mod power;
pub mod report;
pub mod reread;
pub mod session;
pub mod setup;
pub mod types;
pub mod ui;
pub mod view;

use channels::Resolved;
use types::{Seconds, Track};
use vag_cli_core::marks::{SEP, facts};
use vag_cli_core::report::Advice as _;
use vag_cli_core::ui::{chart, term};

/// The session file's format. Checked before anything else is read.
///
/// A session cannot be regenerated — it is evidence from a drive — so a reader
/// refuses a schema it does not know, naming it, rather than half-reading the
/// file and reporting whichever fields happened to survive.
pub const SCHEMA: u64 = 1;

/// The marks a run measures when nobody said otherwise, in **km/h**.
///
/// The unit is stated wherever this list appears, because `0-60` is the American
/// figure and that one is in mph — an ambiguity that would otherwise sit
/// unnoticed in the default itself.
pub const DEFAULT_MARKS: &str = "0-10,0-25,0-50,0-60,0-80,0-100";

/// How much of the approach a run keeps before the launch.
///
/// The pedal, the engine and the selector *before* the start are half of what
/// explains a bad one, and none of them can be recovered afterwards.
const RING_SECONDS: Seconds = 3.0;

/// How many cycles the leading unit may fail to answer before the car counts as
/// having stopped answering.
///
/// Enough that one timed-out request is not an ignition-off — a unit replying
/// "response pending" can stall legally — and few enough that a pulled connector
/// is noticed before the driver has gone another kilometre.
const SILENT_CYCLES: u32 = 10;

/// How much of a run's tail the live chart keeps, in seconds.
///
/// The chart is drawn from the accumulated buffer rather than the last point, so
/// the shape of the run is visible while it happens; a buffer with no bound
/// would grow for as long as the tool is left running at a kerbside.
const CHART_SECONDS: Seconds = 30.0;

/// How often the screen is redrawn, at most. The speed alone arrives fifty times a
/// second, and a terminal redrawn that often is redrawn faster than anybody reads it.
const FRAME: Duration = Duration::from_millis(50);

/// A parsed `--marks` list.
///
/// A newtype rather than a bare `Vec`, so that clap parses the whole flag with
/// one value parser and a bad list fails before the adapter is opened — the
/// reason `duration_arg` exists in `main.rs` today.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Marks(pub Vec<(u32, u32)>);

/// Parse `0-100,50-100`: `A-B` pairs in **km/h**, `A < B`.
pub fn parse_marks(text: &str) -> Result<Marks, String> {
	let mut out = Vec::new();
	for pair in text.split(',').map(str::trim).filter(|s| !s.is_empty()) {
		let (from, to) = pair
			.split_once('-')
			.ok_or_else(|| format!("{pair:?} is not a mark — write it as `0-100`, in km/h"))?;
		let number = |text: &str| {
			text
				.trim()
				.parse::<u32>()
				.map_err(|_| format!("{text:?} in {pair:?} is not a speed in km/h"))
		};
		let (from, to) = (number(from)?, number(to)?);
		if from >= to {
			return Err(format!("{pair:?} does not rise — a mark runs from a lower speed to a higher one"));
		}
		out.push((from, to));
	}
	if out.is_empty() {
		return Err("no marks given — the default is `0-10,0-25,0-50,0-60,0-80,0-100`, in km/h".to_string());
	}
	Ok(Marks(out))
}

/// Parse `--speed-scale`: a positive, finite multiplier.
///
/// It is applied **before** mark detection, so a value that is not a number
/// would corrupt every time rather than merely a printed figure.
pub fn parse_speed_scale(text: &str) -> Result<f64, String> {
	let value: f64 = text.parse().map_err(|_| format!("{text:?} is not a number"))?;
	match value.is_finite() && value > 0.0 {
		true => Ok(value),
		false => Err(format!("{text:?} is not a positive speed correction")),
	}
}

/// Parse a positive number of seconds — the acceleration window.
pub fn parse_seconds(text: &str) -> Result<f64, String> {
	let value: f64 = text.parse().map_err(|_| format!("{text:?} is not a number"))?;
	match value.is_finite() && value > 0.0 {
		true => Ok(value),
		false => Err(format!("{text:?} is not a positive number of seconds")),
	}
}

/// The two jobs that are not "time a run".
///
/// Subcommands rather than flags: `setup` prompts, runs a driving script, takes
/// flags that mean nothing elsewhere and produces a different artefact, and
/// `view` touches no adapter at all. The repository already groups that way with
/// `recording` and `vcds`.
// Clone for the reason the other command enums are: `vagcan`'s dispatcher keeps
// a copy of the command so it can be run again after the label data has been
// made.
#[derive(Clone, clap::Subcommand)]
pub enum Tool {
	/// Describe this car once, then measure its road load on the road.
	///
	/// Starts parked and ends on the road: it identifies the car, checks every
	/// channel a run needs, asks for the mass and the tyre size, and then runs
	/// two coastdown passes — one in each direction — whose fit is what makes
	/// `--full` available. It keeps whatever was already answered.
	Setup {
		#[command(flatten)]
		device: device::DeviceArg,
		/// The speed a coastdown pass opens at. Narrowing the range separates
		/// drag from rolling resistance less well, and the fit says by how much.
		#[arg(long, default_value_t = setup::COAST_FROM_KMH, value_name = "KMH")]
		coast_from: f64,
		/// The speed a coastdown pass closes at.
		#[arg(long, default_value_t = setup::COAST_TO_KMH, value_name = "KMH")]
		coast_to: f64,
		/// Where the proven measurement rows live.
		/// Default: this project's `~/.vagcan/data/<project>/measurements`.
		#[arg(long, value_name = "DIR")]
		data: Option<String>,
		/// Write the car file here instead of into this tool's own directory.
		#[arg(long, value_name = "FILE")]
		car: Option<String>,
	},

	/// Open a saved session as a chart page. Offline — no adapter.
	View {
		/// A session file written by `--out` or by pressing `s`. Omit it and
		/// this tool's own directory is offered: a car, then one of its
		/// sessions.
		#[arg(value_name = "FILE")]
		file: Option<String>,
	},
}

/// Everything `measure` was asked for.
///
/// Every override here normally lives in the car file. They exist for a one-off
/// — a loaded boot, a different set of wheels — and what was used is recorded in
/// every file that comes out.
pub struct Options<'a> {
	pub car: Option<&'a str>,
	pub catalogs: &'a str,
	pub full: bool,
	pub minimal: bool,
	pub marks: Vec<(u32, u32)>,
	pub accel_window_s: f64,
	pub out: Option<&'a str>,
	pub quiet: bool,
	pub mass_kg: Option<f64>,
	pub tyre: Option<&'a str>,
	pub cda: Option<f64>,
	pub crr: Option<f64>,
	pub inertia_factor: Option<f64>,
	pub grade_percent: f64,
	pub headwind_ms: f64,
	pub air_density: Option<f64>,
	pub speed_scale: f64,
}

/// One answer, or the answer that did not come, off one subscribed read.
#[derive(Debug, Clone, PartialEq)]
pub struct Arrival {
	pub request: u16,
	pub did: u16,
	/// When it arrived, in seconds on the bus's clock.
	pub at: Seconds,
	/// The record's bytes; `None` when the unit did not answer this time.
	pub data: Option<Vec<u8>>,
}

/// What the loop reads from.
///
/// The seam it is tested behind: which reads are subscribed at which rate is
/// decided in [`Plan`], and what the loop does with what arrives can be observed
/// with no CAN at all. The live implementation is [`LiveFeed`], over the bus.
pub trait Feed {
	/// The next arrival off any subscribed read; `None` once the link to the car
	/// has gone. Must be safe to drop unfinished: the loop waits on it beside the
	/// keyboard.
	fn next(&mut self) -> impl std::future::Future<Output = Option<Arrival>>;
	/// A one-shot read out, which does not hold the feed: the loop reads the feed while it waits.
	type Once: std::future::Future<Output = Vec<(u16, u16, Vec<u8>)>> + Unpin;
	/// Read each of `reads` once, asked together; the read hands back what answered.
	fn read_once(&mut self, reads: &[(u16, u16)]) -> Self::Once;
	/// Why the feed ended, when it knows — "the BLE connection to vagcan-dash dropped".
	fn closed(&self) -> Option<String> {
		None
	}
	/// The reads that ended since the last call while the feed goes on, each with why —
	/// the dash board refused it. The speed is never among them: its end ends the feed.
	fn ended(&mut self) -> Vec<(u16, u16, String)> {
		Vec::new()
	}
}

/// One line for a read that is no longer read: "gear (7E1 1234) is no longer read: {why}".
fn no_longer_read(what: &str, request: u16, did: u16, why: &str) -> String {
	format!("{what} ({request:03X} {did:04X}) is no longer read: {why}")
}

/// The live feed: one subscription per polled read, on the bus.
pub struct LiveFeed {
	bus: vag_cli_core::bus::Bus,
	subs: Vec<vag_cli_core::bus::Subscription>,
	/// Where the next look for an arrival starts, so no read is favoured.
	cursor: usize,
	/// The leading speed's address: its subscription ending ends the feed.
	speed: (u16, u16),
	/// Why it ended, once it has.
	ended: Option<String>,
	/// Other reads that ended while the feed goes on, with why, not yet asked for.
	refused: Vec<(u16, u16, String)>,
}

impl LiveFeed {
	/// Subscribe to everything `plan` polls. A request id with no addressing rule is
	/// left out: nothing can be sent to it.
	fn new(bus: vag_cli_core::bus::Bus, plan: &Plan) -> LiveFeed {
		let subs = plan
			.polled
			.iter()
			.filter_map(|poll| Some(bus.subscribe(poll.class, unit_of(poll.request)?, poll.did, poll.period, None)))
			.collect();
		LiveFeed {
			bus,
			subs,
			cursor: 0,
			speed: plan.speed,
			ended: None,
			refused: Vec::new(),
		}
	}
}

/// The unit a request id addresses, by the rule its id block uses.
fn unit_of(request: u16) -> Option<vag_cli_core::bus::Unit> {
	let address = vag_uds_client::address::UnitAddress::from_request(request)?;
	Some(vag_cli_core::bus::Unit {
		request: address.request,
		response: address.response,
	})
}

impl Feed for LiveFeed {
	fn closed(&self) -> Option<String> {
		self.bus.closed().or_else(|| self.ended.clone())
	}

	fn ended(&mut self) -> Vec<(u16, u16, String)> {
		std::mem::take(&mut self.refused)
	}

	/// The speed's subscription ending ends the feed: the speed is what closes a cycle,
	/// so without it nothing would be shown again, and [`closed`](Feed::closed) says why.
	/// Any other read that ends is one last miss, and its reason waits for
	/// [`ended`](Feed::ended) — unless the link broke, whose reason ends the run.
	async fn next(&mut self) -> Option<Arrival> {
		if self.ended.is_some() {
			return None;
		}
		let (_, sample) = vag_cli_core::bus::next_of(&mut self.subs, &mut self.cursor).await?;
		let address = (sample.unit.request, sample.did);
		match &sample.ended {
			Some(why) if address == self.speed => {
				self.ended = Some(no_longer_read("the vehicle speed", address.0, address.1, why));
				return None;
			}
			Some(why) if self.bus.closed().is_none() => self.refused.push((address.0, address.1, why.clone())),
			_ => {}
		}
		Some(Arrival {
			request: sample.unit.request,
			did: sample.did,
			at: sample.at.secs,
			data: sample.value.ok(),
		})
	}

	type Once = OnceReads;

	/// Run on a task of its own, beside the feed; the bus bounds how long it takes.
	fn read_once(&mut self, reads: &[(u16, u16)]) -> OnceReads {
		let addressed: Vec<((u16, u16), (vag_cli_core::bus::Unit, u16))> = reads
			.iter()
			.filter_map(|&(request, did)| Some(((request, did), (unit_of(request)?, did))))
			.collect();
		let bus = self.bus.clone();
		OnceReads(tokio::spawn(async move {
			let asked: Vec<(vag_cli_core::bus::Unit, u16)> = addressed.iter().map(|(_, read)| *read).collect();
			let answers = bus.read_all(vag_cli_core::bus::Class::Foreground, &asked).await;
			addressed
				.into_iter()
				.zip(answers)
				.filter_map(|(((request, did), _), answer)| Some((request, did, answer.ok()?.0)))
				.collect()
		}))
	}
}

/// The live feed's one-shot read, running on its own task: what answered, or nothing if
/// the task failed. Dropped, it is abandoned, and an answer still to come reaches nobody.
pub struct OnceReads(tokio::task::JoinHandle<Vec<(u16, u16, Vec<u8>)>>);

impl std::future::Future for OnceReads {
	type Output = Vec<(u16, u16, Vec<u8>)>;

	fn poll(mut self: std::pin::Pin<&mut Self>, cx: &mut std::task::Context<'_>) -> std::task::Poll<Self::Output> {
		std::pin::Pin::new(&mut self.0).poll(cx).map(Result::unwrap_or_default)
	}
}

impl Drop for OnceReads {
	fn drop(&mut self) {
		self.0.abort();
	}
}

/// How often the leading speed is read: every 20 ms, 50 Hz — the owner's rate for
/// a run (`ARCHITECTURE.md`, "The dash" — bus scheduler), and above the ≈20 Hz the
/// cycle-by-cycle loop achieved with the speed inside the leading batch.
const SPEED_PERIOD: Duration = Duration::from_millis(20);

/// How often everything else on the leading unit is read: the ≈20 Hz the leading
/// batch had when it was read every cycle.
const LEADING_PERIOD: Duration = Duration::from_millis(50);

/// How often everything on the other units is read: half the leading rate, as the
/// background batches were read every second cycle.
const BACKGROUND_PERIOD: Duration = Duration::from_millis(100);

/// One read the loop subscribes to.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
struct Poll {
	class: vag_cli_core::bus::Class,
	request: u16,
	did: u16,
	period: Duration,
}

/// Which channels are polled at which rate.
///
/// The leading speed alone, as [`Class::Timing`](vag_cli_core::bus::Class::Timing):
/// marks are timed from it and nothing else, so it is the only read the scheduler
/// never thins, and nothing else rides in its request to lengthen the answer.
/// Everything else on the unit that owns it is read at [`LEADING_PERIOD`], everything
/// on other units at [`BACKGROUND_PERIOD`].
struct Plan {
	polled: Vec<Poll>,
	/// The barometer and the ambient sensor, read **once per run** and at the
	/// end of it. Once, because neither moves measurably in seven seconds and
	/// polling them at 20 Hz would cost reads for no information; at the end,
	/// because the ambient sensor heat-soaks at a standstill and +10 K reads the
	/// air density 3.4 % low.
	density: Vec<(u16, u16)>,
	/// The leading speed's address: an arrival from it closes a cycle.
	speed: (u16, u16),
	/// Every resolved channel by address, for turning an answer back into a
	/// value.
	by_address: BTreeMap<(u16, u16), Resolved>,
}

impl Plan {
	fn build(set: &channels::Set, minimal: bool) -> Plan {
		use vag_cli_core::bus::Class;

		let wanted = |channel: &Resolved| match minimal {
			// `--minimal` polls only what the stopwatch needs, for the highest
			// achievable rate and at the cost of the telemetry. A deliberate
			// trade, and therefore a flag rather than a hidden heuristic.
			true => matches!(channel.key, "speed" | "gear" | "cross-check speed"),
			false => true,
		};
		let density_role = |key: &str| matches!(key, "barometer" | "ambient");
		let speed = (set.leading.request, set.leading.did);

		let mut by_address = BTreeMap::new();
		let mut polled: Vec<Poll> = Vec::new();
		let mut density: Vec<(u16, u16)> = Vec::new();
		for channel in set.all() {
			if !wanted(channel) {
				continue;
			}
			let address = (channel.request, channel.did);
			by_address.insert(address, channel.clone());
			if density_role(channel.key) {
				if !density.contains(&address) {
					density.push(address);
				}
				continue;
			}
			if polled.iter().any(|p| (p.request, p.did) == address) {
				continue;
			}
			let (class, period) = if address == speed {
				(Class::Timing, SPEED_PERIOD)
			} else if channel.request == set.leading.request {
				(Class::Foreground, LEADING_PERIOD)
			} else {
				(Class::Background, BACKGROUND_PERIOD)
			};
			polled.push(Poll {
				class,
				request: channel.request,
				did: channel.did,
				period,
			});
		}
		Plan {
			polled,
			density,
			speed,
			by_address,
		}
	}
}

/// A speed reading in metres per second, from whatever the catalog said its
/// unit was.
///
/// `None` for a unit this does not know, which makes the channel absent rather
/// than off by a factor of 3.6. The conversions are exact and are properties of
/// the units themselves: ISO 80000-3 for km/h, and the international mile for
/// mph. It is also the one list of units [`channels`] admits a speed row in and
/// ranks its step by: a row this cannot convert is not a speed channel.
pub(crate) fn speed_to_ms(unit: &str, value: f64) -> Option<f64> {
	match unit.trim() {
		"km/h" | "kmh" | "kph" => Some(value / power::KMH_PER_MS),
		"m/s" | "ms" => Some(value),
		"mph" => Some(value * 0.447_04),
		_ => None,
	}
}

/// The unit every cross-check speed is recorded and shown in, whatever unit its
/// row was written in: [`sample_set`] converts each value on the way into their
/// one shared track, so the file, the table and the chart say km/h for it.
const CROSS_CHECK_UNIT: &str = "km/h";

/// The unit the leading speed's series is written in: [`sample_set`] converts it
/// through [`speed_to_ms`] and the stopwatch keeps it so ([`session::Samples`]),
/// whatever unit its row was written in.
///
/// Every session on disk holds m/s there, and the ones written before 2026-10-21
/// say the catalog's unit — km/h on every car read so far — in its descriptor. So
/// `measure view` converts the series to km/h without asking the label
/// ([`view::in_page_units`]).
pub(crate) const SPEED_SERIES_UNIT: &str = "m/s";

/// The unit a channel is recorded under in the file: the unit its series holds.
/// The cross-check speeds' one track is in [`CROSS_CHECK_UNIT`] and the leading
/// speed in [`SPEED_SERIES_UNIT`], each converted on the way in; every other
/// channel carries its catalog's own spelling, because its values are the
/// catalog's.
fn recorded_unit(channel: &Resolved) -> &str {
	match channel.key {
		"speed" => SPEED_SERIES_UNIT,
		"cross-check speed" => CROSS_CHECK_UNIT,
		_ => &channel.def.unit,
	}
}

/// One cycle's answers, keyed by address.
type Records = Vec<(u16, u16, Vec<u8>)>;

/// Turn one batch's answers into the state machine's input.
///
/// Only what was answered goes in. Repeating a background value on the cycles it
/// was not read would invent samples the car never produced, and would make the
/// leading channel's refresh period unmeasurable.
///
/// Every value carries `at` — the batch's own arrival time. Batches are
/// separated in time, and one shared timestamp has already cost this project a
/// wrong proof: the gear evidence moved from η² 0.872 to 0.972 when the columns
/// got their own clocks.
fn sample_set(plan: &Plan, records: &Records, at: Seconds) -> session::SampleSet {
	let mut set = session::SampleSet::default();
	let mut cross_check_taken = false;
	for (request, did, data) in records {
		let Some(channel) = plan.by_address.get(&(*request, *did)) else {
			continue;
		};
		match channel.key {
			"speed" => {
				let Some(value) = channel.value(data) else { continue };
				let Some(ms) = speed_to_ms(&channel.def.unit, value) else { continue };
				// The raw integer travels beside the converted value because
				// standstill is decided on it and on nothing else: the scale is
				// applied before mark detection, and `v == 0.0` on a scaled
				// float is a comparison this project would regret.
				let Some(raw) = channel.def.raw_form.read(data) else { continue };
				set.speed = Some((at, ms, raw.unsigned_abs()));
			}
			"engine speed" => {
				if let Some(value) = channel.value(data) {
					set.engine_speed = Some((at, value));
				}
			}
			"pedal" => {
				if let Some(value) = channel.value(data) {
					set.pedal = Some((at, value));
				}
			}
			"gear" => {
				if let Some(label) = channel.state(data) {
					set.gear = Some((at, label));
				}
			}
			"selector" => {
				if let Some(label) = channel.state(data) {
					set.states.push((channel.key, at, label));
				}
			}
			// Every cross-check speed lands in the one `cross-check speed` series.
			// This arm means to keep one per batch, but the live loop hands over one
			// arrival per call, so `cross_check_taken` never holds across arrivals
			// and every unit's copy is interleaved in that track —
			// `.planning/BACKLOG.md` (`measure/02`, cross-check speed tracks).
			"cross-check speed" if cross_check_taken => {}
			// One track for every cross-check, in km/h ([`CROSS_CHECK_UNIT`]): a
			// row in m/s is converted as the leading speed is, and a row in a unit
			// nothing converts is no value at all — the alternative was 100 and
			// 27.8 in one column.
			"cross-check speed" => {
				let Some(value) = channel.value(data) else { continue };
				let Some(ms) = speed_to_ms(&channel.def.unit, value) else { continue };
				cross_check_taken = true;
				set.others.push((channel.key, at, ms * power::KMH_PER_MS));
			}
			key => {
				if let Some(value) = channel.value(data) {
					set.others.push((key, at, value));
				}
			}
		}
	}
	set
}

/// One finished run, with the derivative layer already recomputed.
///
/// Recomputed here rather than in the writer, because the page and the results
/// table have no arithmetic layer of their own and could not honour the storage
/// rule by themselves.
struct Recorded {
	run: session::Run,
	derived: report::Derived,
	at: String,
}

/// What the whole session was recorded under.
struct Meta {
	vin: Option<String>,
	units: Vec<crate::plan::UnitIdentity>,
	marks: Vec<(u32, u32)>,
	speed_source: String,
	speed_scale: f64,
	accel_window_s: f64,
	setting: report::Setting,
	grade_percent: f64,
	headwind_ms: f64,
	car_file: Option<String>,
	channels: Vec<Value>,
}

/// Everything a `measure` command needs to know before it can draw a screen.
struct Prepared {
	plan: Plan,
	meta: Meta,
	banner: String,
	/// Present exactly when `--full` was accepted.
	full: bool,
	/// What the run says before it starts, each line with its level: the one summary
	/// line every run prints, where the channels and the car file came from at `-v`.
	said: Vec<(u8, String)>,
}

/// A channel's key as the session file spells it: `snake_case`, one spelling in
/// the document, so the reader never has to normalise.
fn file_key(role: &str) -> String {
	role.replace(['-', ' '], "_")
}

/// The channel descriptors for the file: every read channel, then every derived
/// one with what it was derived from and by what method.
fn channel_descriptors(plan: &Plan, full: bool, window: f64) -> Vec<Value> {
	let mut out: Vec<Value> = Vec::new();
	for ((request, did), channel) in &plan.by_address {
		out.push(json!({
				"key": file_key(channel.key),
				"name": channel.def.name,
				"unit": recorded_unit(channel),
				"origin": "read",
				"request": format!("{request:03X}"),
				"did": format!("{did:04X}"),
		}));
	}
	out.push(json!({
			"key": "accel", "name": "Acceleration", "unit": "m/s2", "origin": "derived",
			"from": ["speed"], "method": "central-least-squares", "window_s": window,
	}));
	out.push(json!({
			"key": "distance", "name": "Distance travelled", "unit": "m", "origin": "derived",
			"from": ["speed"], "method": "trapezoid",
	}));
	out.push(json!({
			"key": "kickdown", "name": "Kickdown", "unit": "", "origin": "derived",
			"from": ["pedal"], "method": "pedal at observed maximum less one raw step",
	}));
	if full {
		out.push(json!({
				"key": "power_wheel", "name": "Power at the wheels", "unit": "kW",
				"origin": "derived", "estimate": true,
				"from": ["speed", "barometer", "ambient"], "method": "road-load",
		}));
		out.push(json!({
				"key": "power_shaft", "name": "Power including engine-side inertia", "unit": "kW",
				"origin": "derived", "estimate": true,
				"from": ["power_wheel", "engine_speed"],
				"method": "road-load+engine-inertia", "suppressed_when": "clutch slipping",
		}));
	}
	out
}

/// A numeric channel, columnar: its own values against its own timestamps.
fn track_json(track: &Track) -> Value {
	json!({ "t": track.t, "v": track.v })
}

/// The whole session, as the file holds it.
///
/// Columnar rather than a list of objects: twenty runs of ten seconds at 20 Hz
/// over ten channels is about a megabyte written the verbose way, and
/// `measure view` inlines that into a page a browser has to load.
fn document(meta: &Meta, recorded: &[Recorded], degraded: bool, hz: Option<f64>, cycle_median_s: Option<f64>) -> Value {
	let mut config = Map::new();
	config.insert("marks".into(), json!(meta.marks.iter().map(|(a, b)| [a, b]).collect::<Vec<_>>()));
	config.insert("speed_source".into(), json!(meta.speed_source));
	config.insert("speed_scale".into(), json!(meta.speed_scale));
	config.insert("speed_scale_applied".into(), json!("before-marks"));
	config.insert("accel_window_s".into(), json!(meta.accel_window_s));
	config.insert("accel_method".into(), json!("central-least-squares"));
	config.insert("t0_method".into(), json!("quadratic-and-linear-bracket"));
	config.insert("peak_statistic".into(), json!("mean-over-neighbourhood"));
	config.insert("inertia_model".into(), json!("exact-engine-side"));
	config.insert("grade_percent".into(), json!(meta.grade_percent));
	config.insert("headwind_ms".into(), json!(meta.headwind_ms));
	config.insert("degraded".into(), json!(degraded));
	if let Some(hz) = hz {
		config.insert("hz".into(), json!(round3(hz)));
	}
	if let Some(median) = cycle_median_s {
		config.insert("cycle_median_s".into(), json!(round3(median)));
	}
	if let Some(tyre) = &meta.setting.tyre {
		config.insert("tyre".into(), json!(tyre));
	}
	if let Some(model) = &meta.setting.model {
		config.insert("mass_kg".into(), json!(model.conditions.mass_kg));
		config.insert("rolling_radius_m".into(), json!(model.conditions.radius_m));
		config.insert("i_wheels_kgm2".into(), json!(model.conditions.inertias.wheels_kgm2));
		config.insert("i_engine_kgm2".into(), json!(model.conditions.inertias.engine_kgm2));
		config.insert("cda".into(), json!(model.load.cda));
		config.insert("crr".into(), json!(model.load.crr));
	}
	if let Some(path) = &meta.car_file {
		config.insert("car_file".into(), json!(path));
	}
	// Whatever density the power model actually used, and where it came from.
	// Taken off the setting rather than off what a run happened to read, because
	// a run reads nothing in the one case worth recording most: a car with no
	// barometer, where the figure is the ISO 2533 standard atmosphere and the
	// file used to say nothing at all about the number every power figure in it
	// rests on.
	if let Some(model) = &meta.setting.model {
		config.insert("air_density_kg_m3".into(), json!(round3(model.conditions.rho)));
		config.insert("air_density_source".into(), json!(meta.setting.rho_from.as_str()));
	}
	if let Some(refresh) = recorded.iter().rev().find_map(|r| r.derived.refresh_s) {
		config.insert("refresh_estimate_s".into(), json!(round3(refresh)));
		config.insert("refresh_is_a_bound".into(), json!(true));
	}

	let units: Vec<Value> = meta
		.units
		.iter()
		.map(|unit| json!({ "request": format!("{:03X}", unit.request), "part_number": unit.part_number }))
		.collect();

	json!({
			"schema": SCHEMA,
			"tool": "vagcan measure",
			"recorded_at": now(),
			"car": { "vin": meta.vin, "units": units },
			"config": Value::Object(config),
			"channels": meta.channels,
			"runs": recorded.iter().map(|r| run_json(meta, r)).collect::<Vec<_>>(),
	})
}

/// The `derived` block: the cache of everything computed over a finished run.
///
/// Split out of [`run_json`] so that [`refresh_derived`] can rebuild exactly
/// this and nothing else. Two builders would drift, and the drift would show
/// as a figure that changes when a session is re-opened.
fn derived_json(derived: &report::Derived) -> Map<String, Value> {
	let mut block = Map::new();
	block.insert("stamp".into(), json!(derived.stamp));
	block.insert("distance_m".into(), json!(round3(derived.distance_m)));
	if let Some(peak) = derived.peak_engine_speed {
		block.insert("peak_rpm".into(), json!(round3(peak.value)));
	}
	if let Some(peak) = derived.peak_accel {
		block.insert("peak_accel_ms2".into(), json!(round3(peak.value)));
		block.insert("peak_accel_t".into(), json!(round3(peak.t)));
		block.insert("peak_accel_sigma".into(), json!(round3(peak.sigma)));
	}
	if let Some(gear) = &derived.peak_accel_gear {
		block.insert("peak_accel_gear".into(), json!(gear));
	}
	if let Some(kw) = derived.peak_power_wheel_kw {
		block.insert("peak_power_wheel_kw".into(), json!(round3(kw)));
	}
	if let Some(kw) = derived.peak_power_shaft_kw {
		block.insert("peak_power_shaft_kw".into(), json!(round3(kw)));
	}
	if let Some(reference) = derived.boost_reference {
		block.insert("boost_reference".into(), json!(reference));
	}
	block.insert(
		"shifts".into(),
		json!(
			derived
				.shifts
				.iter()
				.map(|shift| json!({
						"t": round3(shift.t), "from": shift.from, "to": shift.to,
						"speed_deficit_ms": round3(shift.speed_deficit_ms),
						// The floor travels with the figure, so the page can say
						// "not resolved" for the same rows the text report does
						// rather than reprint a sign the session never measured.
						"deficit_sigma_ms": round3(shift.deficit_sigma_ms),
						"cost_on_mark_s": shift.cost_on_mark_s.map(round3),
				}))
				.collect::<Vec<_>>()
		),
	);
	block
}

fn run_json(meta: &Meta, recorded: &Recorded) -> Value {
	let run = &recorded.run;
	let derived = &recorded.derived;
	let mut series = Map::new();
	series.insert("speed".into(), track_json(&run.samples.speed));
	series.insert("engine_speed".into(), track_json(&run.samples.engine_speed));
	series.insert("pedal".into(), track_json(&run.samples.pedal));
	series.insert("gear".into(), json!({ "t": run.samples.gear.t, "v": run.samples.gear.v }));
	for (key, track) in &run.samples.others {
		series.insert(file_key(key), track_json(track));
	}
	for (key, states) in &run.samples.states {
		series.insert(file_key(key), json!({ "t": states.t, "v": states.v }));
	}
	series.insert("accel".into(), track_json(&report::as_track(&derived.accel)));
	series.insert("distance".into(), track_json(&derived.distance));
	if let Some(kickdown) = &derived.kickdown {
		series.insert("kickdown".into(), track_json(kickdown));
	}
	if !derived.power_wheel.is_empty() {
		series.insert("power_wheel".into(), track_json(&scaled(&derived.power_wheel, 0.001)));
		series.insert("power_shaft".into(), track_json(&scaled(&derived.power_shaft, 0.001)));
	}

	// Marks that never closed are still listed, with no time: a run that died at
	// 80 says so by having `0-100` present and empty, not by omitting it.
	let marks: Vec<Value> = meta
		.marks
		.iter()
		.map(|(from, to)| match run.marks.iter().find(|m| m.from_kmh == *from && m.to_kmh == *to) {
			None => json!({ "from": from, "to": to, "from_t0": *from == 0 }),
			Some(mark) => {
				let mut entry = Map::new();
				entry.insert("from".into(), json!(from));
				entry.insert("to".into(), json!(to));
				entry.insert("seconds".into(), json!(round3(mark.seconds)));
				entry.insert("from_t0".into(), json!(mark.starts_at_launch()));
				entry.insert("avg_accel_ms2".into(), json!(round3(mark.avg_accel_ms2())));
				match mark.bracket {
					Some(span) => {
						entry.insert(
							"bracket_s".into(),
							json!({
									"earliest": round3(span.earliest),
									"latest": round3(span.latest),
									"from": "quadratic-and-linear-t0",
							}),
						);
					}
					None => {
						if let Some(sigma) = derived.rolling_sigma() {
							entry.insert("sigma_s".into(), json!(round3(sigma)));
						}
					}
				}
				Value::Object(entry)
			}
		})
		.collect();

	let block = derived_json(derived);
	json!({
			"index": run.index,
			"t0_wall": recorded.at,
			"aborted": run.aborted,
			"degraded": run.degraded,
			"series": Value::Object(series),
			"marks": marks,
			"derived": Value::Object(block),
	})
}

fn scaled(track: &Track, by: f64) -> Track {
	let mut out = Track::default();
	for i in 0..track.len() {
		out.push(track.t[i], track.v[i] * by);
	}
	out
}

/// Three decimals, so that a millisecond and a gram survive and the file does
/// not carry seventeen digits of float noise per sample.
fn round3(value: f64) -> f64 {
	(value * 1000.0).round() / 1000.0
}

fn now() -> String {
	chrono::Local::now().to_rfc3339()
}

/// `measure view` with nothing to open — offer what has been recorded.
///
/// A car, then one of its sessions, newest first: a session is named for the
/// minute it was driven, so a list in name order puts the drive somebody just
/// finished at the bottom, which is the wrong end for the reason they are
/// looking.
pub fn view_picked() -> Result<()> {
	let cars = crate::datadir::vagcan_dir()?.join("cars");
	let levels = [
		vag_cli_core::ui::picker::Level::directories("car").filled_by("vagcan measure   records one"),
		vag_cli_core::ui::picker::Level::files("session")
			.within("measures")
			.ending(".json")
			.newest_first()
			.filled_by("vagcan measure   then press `s` to keep the drive"),
	];
	let mut chooser = vag_cli_core::ui::Console::new("vagcan measure view FILE.json");
	match vag_cli_core::ui::picker::pick_path(&mut chooser, &cars, &levels)? {
		Some(path) => open_view(&path.to_string_lossy()),
		// Backing out of the first list is an answer, not a failure.
		None => Ok(()),
	}
}

/// `measure view FILE.json` — open a saved session as a chart page.
///
/// Touches no adapter. The schema is checked before anything else, by name: a
/// session is evidence from a drive and cannot be regenerated, so half-reading
/// one is worse than refusing it.
pub fn open_view(path: &str) -> Result<()> {
	let page = write_view(path)?;
	view::open_in_browser(&page);
	Ok(())
}

/// [`open_view`] up to the browser: read the session, re-derive it, write the page
/// beside it and say so — the session and the page on stdout, what was re-derived at
/// `-v`, each run at `-vv`. Hands back the page.
pub fn write_view(path: &str) -> Result<std::path::PathBuf> {
	use vag_cli_core::verbosity::{NOTES, WIRE, say};
	let text = std::fs::read_to_string(path).with_context(|| format!("reading the session {path:?}"))?;
	let session: Value = serde_json::from_str(&text).with_context(|| format!("{path} is not a session this tool wrote"))?;
	match session["schema"].as_u64() {
		Some(SCHEMA) => {}
		Some(other) => {
			say(
				NOTES,
				"a session cannot be regenerated, so one in another schema is left alone rather than half-read",
			);
			return Err(
				anyhow::anyhow!("{path} is schema {other}, and this build reads schema {SCHEMA}")
					.help(format!("open it with a build that reads schema {other}")),
			);
		}
		None => anyhow::bail!("{path} carries no `schema` field: not a session this tool wrote"),
	}
	let mut session = session;
	let reread = for_the_page(&mut session);
	let page = view::write_beside(std::path::Path::new(path), &session)?;
	vag_cli_core::verbosity::out(&vag_cli_core::table::pairs(&[
		("session", path.to_string()),
		("page", page.display().to_string()),
	]));
	let fresh = reread.iter().filter(|(_, fresh)| *fresh).count();
	say(
		NOTES,
		&format!(
			"{} run{}{SEP}{fresh} re-derived from the samples by this build{SEP}{} kept as recorded",
			reread.len(),
			if reread.len() == 1 { "" } else { "s" },
			reread.len() - fresh
		),
	);
	if fresh < reread.len() {
		say(
			NOTES,
			"a run this build cannot rebuild from its samples keeps the figures it was saved with",
		);
	}
	for (index, fresh) in &reread {
		let what = if *fresh {
			"re-derived"
		} else {
			"kept as recorded: not rebuildable from its samples"
		};
		say(WIRE, &format!("run {index}  {what}"));
	}
	Ok(page)
}

/// The session as the page takes it: re-derived from its own samples by this build,
/// then in the page's units.
///
/// In that order: the re-derivation reads the file's own m/s ([`reread`]), and the
/// page draws km/h. Hands back what [`refresh_derived`] did, run by run.
fn for_the_page(session: &mut Value) -> Vec<(u64, bool)> {
	let reread = refresh_derived(session);
	view::in_page_units(session);
	reread
}

/// Re-derive every run from its own samples, so an old file is read by today's
/// maths rather than shown yesterday's answers.
///
/// The `derived` block is a cache over `series`, and `stamp` exists so a reader
/// can tell it was computed by something else — `report`'s module doc says so.
/// This is that reader. Without it a session recorded before the shift cost was
/// corrected kept showing costs taken against a baseline that could land on a
/// lift, downshifts charged as though they were shifts, and signs below the
/// session's own noise.
///
/// **A run that cannot be rebuilt faithfully keeps what it has.** Recomputing
/// over samples this build did not fully understand would replace one wrong
/// answer with a different one, so the reader refuses instead ([`reread`]) and
/// the stamp goes on saying which maths produced what is shown.
///
/// The power block is deliberately not recomputed. It needs the car's mass and
/// road load, and those live in a car file that may have been edited, replaced
/// or measured again since — so a power figure is left exactly as it was
/// computed, with the conditions the file records beside it.
///
/// Hands back every run's index and whether it was re-derived.
fn refresh_derived(session: &mut Value) -> Vec<(u64, bool)> {
	let setting = report::Setting {
		accel_window_s: session["config"]["accel_window_s"].as_f64().unwrap_or_default(),
		peak_tau_s: report::PEAK_TAU_S,
		..report::Setting::default()
	};
	let Some(runs) = session.get_mut("runs").and_then(Value::as_array_mut) else {
		return Vec::new();
	};
	let mut reread = Vec::new();
	for (at, value) in runs.iter_mut().enumerate() {
		let index = value["index"].as_u64().unwrap_or(at as u64 + 1);
		let Some(run) = reread::run(value) else {
			reread.push((index, false));
			continue;
		};
		// Only the block that is a cache. Everything else in the run — the
		// samples, the marks, when it was driven — is evidence and is left
		// exactly as the drive left it.
		merge_derived(value, Value::Object(derived_json(&report::recompute(&run, &setting))));
		reread.push((index, true));
	}
	reread
}

/// Replace the cached block, keeping any figure this build could not recompute.
///
/// Power is the case that matters: it is absent from a recomputed block because
/// no car file was loaded, and dropping it would silently delete a figure the
/// drive really did produce.
fn merge_derived(run: &mut Value, fresh: Value) {
	let (Some(old), Some(new)) = (run["derived"].as_object(), fresh.as_object()) else {
		return;
	};
	let mut merged = old.clone();
	for (key, value) in new {
		merged.insert(key.clone(), value.clone());
	}
	run["derived"] = Value::Object(merged);
}

/// Run the command against a car.
///
/// `open` takes the bus to the car, and is called only once every argument has
/// been checked.
pub async fn run(open: impl AsyncFnOnce() -> Result<vag_cli_core::bus::Bus>, opts: Options<'_>) -> Result<()> {
	// Argument checking before the adapter, which is a single-user resource: an
	// unwritable `--out` is the same typo as a bad `--marks`, and holding the
	// port open while failing on either blocks the next attempt.
	let store = vag_data_labels::catalog::CatalogStore::open(opts.catalogs);
	// Only checked here, not emptied: `open` also resolves the device, and a run that cannot
	// name its adapter must not empty the runs already there. Every write replaces the file.
	if let Some(path) = opts.out {
		std::fs::OpenOptions::new()
			.write(true)
			.create(true)
			.truncate(false)
			.open(path)
			.with_context(|| format!("creating {path:?}"))?;
	}

	let bus = open().await?;

	let mut progress = crate::progress::Line::new();
	let (_, identities) = crate::units::identify(bus.clone(), &[crate::plan::ENGINE], &mut progress).await;
	progress.update("reading the vehicle identification number");
	let (_, vin) = crate::units::read_vin(bus.clone()).await;
	progress.finish();
	// Written down for the commands that need this car's units without the car
	// (`setup`'s registry step, the dash build); a write that fails is one line,
	// and so is a car that gave no VIN to file it under.
	crate::units::record_for(vin.as_deref(), &identities);
	// The channels of units nothing has read yet, out of the VCDS installation
	// the project was set up from — before the project's rows are loaded below.
	crate::registry::ensure_async(identities.clone()).await;

	let prepared = prepare(
		&store,
		&crate::extracted::current().for_car(vin.as_deref()),
		&identities,
		vin.clone(),
		&opts,
	)?;
	for (level, line) in &prepared.said {
		vag_cli_core::verbosity::say(*level, line);
	}

	let feed = LiveFeed::new(bus, &prepared.plan);
	let full_screen = std::io::IsTerminal::is_terminal(&std::io::stdout());
	drive(feed, prepared, &opts, full_screen).await
}

/// Resolve the channels, settle what mode the run is in, and say so.
///
/// Every refusal here happens at a standstill, before a screen is drawn, and
/// every one of them goes through [`messages`].
fn prepare(
	store: &vag_data_labels::catalog::CatalogStore,
	extracted: &crate::extracted::Extracted,
	identities: &[crate::plan::UnitIdentity],
	vin: Option<String>,
	opts: &Options<'_>,
) -> Result<Prepared> {
	let set = channels::resolve(store, extracted, identities, opts.full).map_err(|missing| {
		let found = found_report(identities, &missing);
		refused(messages::missing_channels(
			&found,
			&missing
				.into_iter()
				.map(|m| messages::MissingChannel { key: m.key, tried: m.tried })
				.collect::<Vec<_>>(),
		))
	})?;

	let (car, car_path, mut said) = load_car_file(vin.as_deref(), opts);
	let mut setting = report::Setting {
		accel_window_s: opts.accel_window_s,
		tyre: opts
			.tyre
			.map(str::to_string)
			.or_else(|| car.as_ref().and_then(|c| c.tyre.as_ref().map(|t| t.value.clone()))),
		pedal_step: pedal_step(&set),
		units: channel_units(&set),
		..report::Setting::default()
	};

	let banner = if opts.full {
		// A car with no file at all takes the same path as one whose setup was
		// abandoned halfway: the refusal names every parameter that is missing,
		// and there is deliberately no state in between the two modes.
		let described = car.clone().unwrap_or_else(|| carfile::CarFile::new(vin.clone().unwrap_or_default()));
		let (load, conditions) =
			road_load(&described, opts).map_err(|missing| refused(messages::full_without_car_file(&known_of(&described), &missing)))?;
		setting.model = Some(report::Model {
			load,
			conditions: power::Conditions {
				mass_kg: conditions.mass_kg,
				// Replaced with the measured value at the end of the first run;
				// until then this is whatever was stated, or the sea-level
				// standard, and the file records which.
				rho: opts.air_density.unwrap_or(power::air_density(101.325, 15.0)),
				grade_percent: opts.grade_percent,
				headwind_ms: opts.headwind_ms,
				inertias: power::Inertias {
					wheels_kgm2: conditions.i_wheels_kgm2 * opts.inertia_factor.unwrap_or(1.0),
					engine_kgm2: conditions.i_engine_kgm2 * opts.inertia_factor.unwrap_or(1.0),
				},
				radius_m: conditions.radius_m,
			},
		});
		// Whatever it starts as, a barometer read at the end of the first run
		// replaces it and says so. It is only the *opening* claim that has to
		// be honest: a car with no barometer never gets that replacement, and
		// saying "measured" here left it standing for the whole drive.
		setting.rho_from = match opts.air_density {
			Some(_) => carfile::Source::Stated,
			None => carfile::Source::StandardAtmosphere,
		};
		String::new()
	} else {
		match (&car, &vin) {
			(Some(car), _) => messages::car_file_summary(
				&car.vin,
				car.cda.as_ref().and_then(|c| c.at.as_deref()).unwrap_or("—"),
				car.mass_total_kg().unwrap_or(0.0),
				car.cda.as_ref().map_or(0.0, |c| c.value),
				car.cda.as_ref().is_some_and(|c| c.source == carfile::Source::Coastdown),
			),
			(None, Some(vin)) => messages::no_car_file(vin),
			(None, None) => messages::no_car_file("a car that did not give its VIN"),
		}
	};

	let plan = Plan::build(&set, opts.minimal);
	let channels = channel_descriptors(&plan, opts.full, opts.accel_window_s);
	said.push((
		0,
		start_line(plan.by_address.len(), identities.len(), &set.leading.source(), car_path.as_deref()),
	));
	said.push((vag_cli_core::verbosity::NOTES, car_note(car.as_ref(), vin.as_deref(), opts.full)));
	let part = |request: u16| identities.iter().find(|i| i.request == request).and_then(|i| i.part_number.clone());
	said.push((vag_cli_core::verbosity::NOTES, set.provenance(part).trim_end().to_string()));
	Ok(Prepared {
		meta: Meta {
			vin,
			units: identities.to_vec(),
			marks: opts.marks.clone(),
			speed_source: set.leading.source(),
			speed_scale: opts.speed_scale,
			accel_window_s: opts.accel_window_s,
			setting,
			grade_percent: opts.grade_percent,
			headwind_ms: opts.headwind_ms,
			car_file: car_path,
			channels,
		},
		plan,
		banner,
		full: opts.full,
		said,
	})
}

/// A refusal as the error the run ends with — what failed and what to do — with its
/// detail said at `-v` first, so it stands above the error rather than lost after it.
fn refused(refusal: messages::Message) -> anyhow::Error {
	if !refusal.detail.is_empty() {
		vag_cli_core::verbosity::say(vag_cli_core::verbosity::NOTES, refusal.detail.trim_end());
	}
	refusal.into_error()
}

/// The one line every run says before it starts:
/// `9 channels on 3 control units · timing from 7E1:F40D · car file none`.
fn start_line(channels: usize, units: usize, speed_source: &str, car_file: Option<&str>) -> String {
	format!(
		"{channels} channel{} on {units} control unit{}{SEP}timing from {speed_source}{SEP}car file {}",
		if channels == 1 { "" } else { "s" },
		if units == 1 { "" } else { "s" },
		car_file.unwrap_or("none")
	)
}

/// What the car file says about this run, at `-v`: what it describes, and what that
/// makes of the run.
fn car_note(car: Option<&carfile::CarFile>, vin: Option<&str>, full: bool) -> String {
	let mode = match full {
		true => "mode      --full: times, telemetry and power",
		false => "mode      times, speeds and telemetry; --full adds power",
	};
	let Some(car) = car else {
		let whose = match vin {
			Some(vin) => format!("none for {vin}"),
			None => "none: the car gave no VIN to look one up by".to_string(),
		};
		return format!("car file  {whose}; no power without one, vagcan measure setup measures the car\n{mode}");
	};
	let mut described = vec![car.vin.clone()];
	if let Some(mass) = car.mass_total_kg() {
		described.push(format!("mass {mass:.0} kg"));
	}
	if let Some(cda) = &car.cda {
		let how = match cda.source {
			carfile::Source::Coastdown => "measured",
			_ => "stated",
		};
		described.push(format!(
			"CdA {:.2} m² {how}{}",
			cda.value,
			cda.at.as_deref().map(|at| format!(" {at}")).unwrap_or_default()
		));
	}
	format!("car file  {}\n{mode}", facts(described))
}

/// What the units answered, so the reader of a refusal can see the check was
/// real.
pub(crate) fn found_report(identities: &[crate::plan::UnitIdentity], missing: &[channels::Missing]) -> Vec<messages::ChannelFound> {
	identities
		.iter()
		.flat_map(|unit| {
			missing.iter().map(move |m| messages::ChannelFound {
				unit: format!("{:03X}", unit.request),
				part_number: unit.part_number.clone().unwrap_or_else(|| "—".to_string()),
				key: m.key,
				ok: false,
			})
		})
		.collect()
}

/// What each resolved channel calls its own unit, keyed by the role it fills.
///
/// The same words the session file records, so the table and the file cannot
/// disagree about what the car was asked. Nothing here knows which quantity is
/// which: every channel hands over its catalog's spelling and the table prints
/// it — except the cross-check speeds, recorded in [`CROSS_CHECK_UNIT`].
fn channel_units(set: &channels::Set) -> BTreeMap<&'static str, String> {
	set.all().map(|channel| (channel.key, recorded_unit(channel).to_string())).collect()
}

/// One raw step of the pedal channel, which is what a kickdown threshold is
/// measured in.
fn pedal_step(set: &channels::Set) -> Option<f64> {
	set
		.all()
		.find(|channel| channel.key == "pedal")
		.and_then(|channel| match &channel.def.scaling {
			vag_data_labels::catalog::Scaling::Linear(scale) => Some(scale.factor.abs()),
			_ => None,
		})
}

/// Which car file applies, if any — the flag's, or this car's own by VIN.
///
/// A file whose VIN differs from the car's is **ignored with a message**, never
/// applied: mass and road load belong to one specific car, and quietly using
/// another one's is the false comparison this design spends its length avoiding.
///
/// What it has to say about a file it did not use comes back with the file, each line
/// with its level, for the run to say before it starts.
fn load_car_file(vin: Option<&str>, opts: &Options<'_>) -> (Option<carfile::CarFile>, Option<String>, Vec<(u8, String)>) {
	let path = match opts.car {
		Some(path) => std::path::PathBuf::from(path),
		None => match vin.and_then(|vin| carfile::CarFile::path_for(vin).ok()) {
			Some(path) => path,
			None => return (None, None, Vec::new()),
		},
	};
	if !path.exists() {
		return (None, None, Vec::new());
	}
	let car = match carfile::CarFile::load(&path) {
		Ok(car) => car,
		Err(why) => return (None, None, vec![(0, format!("car file not used: {why:#}"))]),
	};
	if let Some(vin) = vin
		&& car.vin != vin
	{
		let said = vec![
			(0, messages::wrong_car(&car.vin, vin)),
			(
				vag_cli_core::verbosity::NOTES,
				format!("{} ignored: mass and road load belong to one car", path.display()),
			),
		];
		return (None, None, said);
	}
	let shown = path.display().to_string();
	(Some(car), Some(shown), Vec::new())
}

/// What is already known about the car, in the words the owner was asked in.
fn known_of(car: &carfile::CarFile) -> Vec<(&'static str, String)> {
	let mut out = Vec::new();
	if let Some(mass) = car.mass_total_kg() {
		out.push(("mass", format!("{mass:.0} kg")));
	}
	if let Some(tyre) = &car.tyre {
		out.push(("tyre", tyre.value.clone()));
	}
	out
}

/// The road load and the car, with the flags layered over the file.
///
/// Precedence is flag → car file, and there is no third tier: a parameter
/// neither source supplies is one the run does without. `--cda` and `--crr`
/// arrive as a pair — clap enforces that — and count as `stated` rather than
/// `coastdown`.
fn road_load(car: &carfile::CarFile, opts: &Options<'_>) -> Result<(power::RoadLoad, carfile::CarConditions), Vec<&'static str>> {
	let mut car = car.clone();
	if let Some(mass) = opts.mass_kg {
		car.mass = Some(carfile::Sourced::new(
			carfile::Mass {
				running_order_kg: mass,
				includes_driver: true,
				aboard_kg: 0.0,
			},
			carfile::Source::Stated,
		));
	}
	if let Some(tyre) = opts.tyre {
		car.rolling_radius_m = carfile::rolling_radius_m(tyre).map(|radius| carfile::Sourced::new(radius, carfile::Source::DerivedFromTyre));
	}
	if let (Some(cda), Some(crr)) = (opts.cda, opts.crr) {
		car.cda = Some(carfile::Sourced::new(cda, carfile::Source::Stated));
		car.crr = Some(carfile::Sourced::new(crr, carfile::Source::Stated));
	}
	let (load, conditions) = car.road_load()?;
	Ok((
		power::RoadLoad {
			cda: load.cda,
			crr: load.crr,
		},
		conditions,
	))
}

/// The poll loop.
///
/// Every read is a subscription (see [`Plan`]); a **cycle** is one arrival off the
/// leading speed, a reading or a miss, and carries everything else that arrived
/// since the last one, each value with its own time. The loop waits on the next
/// arrival and the next frame together, and drains the keyboard after either.
async fn drive<F: Feed>(feed: F, prepared: Prepared, opts: &Options<'_>, full_screen: bool) -> Result<()> {
	drive_to(
		feed,
		prepared,
		opts,
		full_screen,
		&mut |level: u8, line: &str| vag_cli_core::verbosity::say(level, line),
		&mut |text: &str| vag_cli_core::verbosity::outln(text),
	)
	.await
}

/// Lines held while the full screen is up, said once it is given back: declared before
/// the screen, it drops after it, on any return.
struct Held<'a> {
	lines: Vec<String>,
	say: &'a mut (dyn FnMut(u8, &str) + Send),
}

impl Held<'_> {
	/// Say what was held, now that nothing draws over it.
	fn flush(&mut self) {
		for line in self.lines.drain(..) {
			(self.say)(0, &line);
		}
	}
}

impl Drop for Held<'_> {
	fn drop(&mut self) {
		self.flush();
	}
}

/// [`drive`], with where a line on stderr is said, at its level, and where the data goes,
/// handed in.
///
/// A read other than the speed can end while the run goes on: the dash board refused it
/// (its walk rule, its caps). One line per read says why — at once on the plain console,
/// and after the full screen is given back otherwise, where a line would land on top of it.
/// `print` takes the data: the plain line per cycle, the results tables and where the
/// session was written. `say` takes the rest: what every run says at level 0, and how to
/// read the tables and the rate measured at `-v`.
async fn drive_to<F: Feed>(
	mut feed: F,
	prepared: Prepared,
	opts: &Options<'_>,
	full_screen: bool,
	say: &mut (dyn FnMut(u8, &str) + Send),
	print: &mut (dyn FnMut(&str) + Send),
) -> Result<()> {
	let Prepared {
		plan,
		mut meta,
		banner,
		full,
		said: _,
	} = prepared;
	let units = chart_units(&plan);
	let mut session = session::Session::new(opts.marks.clone(), RING_SECONDS, opts.speed_scale);
	let mut controls = ui::Controls::default();
	let mut recorded: Vec<Recorded> = Vec::new();
	// Events a keystroke caused, waiting for the loop's next event pass.
	let mut pending: Vec<session::Event> = Vec::new();
	// Where the session was last written, so a discard can rewrite it. `--out`
	// fixes it up front; `s` and Enter set it to wherever `save` chose.
	let mut written_to: Option<String> = opts.out.map(str::to_string);
	// Whether `written_to` holds a session yet: `--out` names the file before anything
	// is in it.
	let mut wrote = false;
	// Runs thrown away that had not been written.
	//
	// `Session` counts the runs the stopwatch closed and has no notion of one
	// being taken back, so the difference is held here. `recorded` is what the
	// writer writes, so it is `recorded` that decides what is unsaved — and a
	// save clears this to nothing, because after one there is neither an
	// unsaved run nor a discard still owed against the count.
	let mut discarded_unsaved = 0usize;
	let mut charts: BTreeMap<String, Track> = BTreeMap::new();
	let mut values: BTreeMap<&'static str, String> = BTreeMap::new();
	let mut closed: BTreeMap<(u32, u32), Seconds> = BTreeMap::new();
	let mut last_outcome: Option<ui::Outcome> = None;
	let mut warning: Option<String> = None;
	let mut table: Option<String> = None;
	let mut silent = 0u32;
	let mut speed_kmh = 0.0f64;
	let mut clock = 0.0f64;
	let mut density: Option<(f64, bool)> = opts.air_density.map(|rho| (rho, false));
	// The density read out at the end of a run, with the index of the run it is for.
	let mut density_read: Option<(usize, F::Once)> = None;
	// What arrived since the last cycle closed.
	let mut set = session::SampleSet::default();
	let mut records: Records = Vec::new();
	// The screen is redrawn at most every frame, and the plain console gets a line
	// only for a frame in which a cycle closed.
	let mut last_frame: Option<Instant> = None;
	let mut cycled = true;

	let mut held = Held { lines: Vec::new(), say };
	// Held for the length of the drive, and given back by `Drop`: every `?`
	// below this line is a run that ended badly on somebody's dashboard, and it
	// must not also be a shell left with no echo and no cursor.
	let screen = match full_screen {
		true => Some(term::full_screen().enter().map_err(|e| {
			anyhow::anyhow!(
				"`measure` needs an interactive terminal (it draws a full-screen view). \
                 Without one it prints a line per cycle instead: {e}"
			)
		})?),
		false => None,
	};
	let mut terminal = match screen.is_some() {
		true => Some(Terminal::new(CrosstermBackend::new(io::stdout()))?),
		false => None,
	};
	// The bus's notes and wire lines (`-v`, `-vv`) would land on the view: held off the
	// terminal while it is up, and still written to a redirected stderr.
	let hold = screen.is_some().then(vag_cli_core::verbosity::hold);

	// Left with Ctrl-C: the run then ends with 130, once the results are printed.
	let mut interrupted = false;
	let result: Result<()> = loop {
		if last_frame.is_none_or(|at| at.elapsed() >= FRAME) && (terminal.is_some() || cycled) {
			last_frame = Some(Instant::now());
			cycled = false;
			// The results table waits for the car to stop: redrawing a dense table
			// at 100 km/h is exactly what the rest of this design avoids.
			let stationary = matches!(
				session.state(),
				session::State::Arming { .. } | session::State::Armed | session::State::Paused
			);
			let series = series_of(&charts, &units);
			let screen = ui::Screen {
				band: ui::band(
					&ui::phase_of(session.state(), speed_kmh, clock, last_outcome.as_ref()),
					session.degraded().then(|| session.hz().unwrap_or(0.0)),
				),
				banner: (!banner.is_empty()).then(|| banner.clone()),
				rows: value_rows(&values, &charts),
				marks: mark_rows(&opts.marks, &closed),
				series,
				hz: session.hz(),
				file: opts.out.map(str::to_string),
				warning: warning.clone(),
				table: table.clone().filter(|_| stationary),
			};
			match terminal.as_mut() {
				Some(terminal) => {
					terminal.draw(|frame| ui::draw(frame, &screen))?;
				}
				None => {
					print(&ui::plain_line(&screen));
					// Nobody reads the lines any more (`measure | head`): the run ends, and
					// the bus with it, rather than polling the car for nobody.
					if vag_cli_core::verbosity::stdout_gone() {
						break Err(std::io::Error::from(std::io::ErrorKind::BrokenPipe).into());
					}
				}
			}
		}

		// The next arrival or the next frame, whichever is first: a unit sitting
		// out its deadline holds up nothing but its own reading.
		let mut quit = false;
		let mut cycle = false;
		// On the plain console nothing is drawn until a cycle closes, so without one
		// there is no frame to wake for and the feed alone is waited on: a timer that
		// has already run out would turn this loop into a spin while the car is silent.
		let wait = match terminal.is_some() || cycled {
			true => Some(last_frame.map_or(Duration::ZERO, |at| FRAME.saturating_sub(at.elapsed()))),
			false => None,
		};
		tokio::select! {
			biased;
			arrival = feed.next() => match arrival {
				Some(arrival) => {
					clock = clock.max(arrival.at);
					cycle = (arrival.request, arrival.did) == plan.speed;
					if cycle {
						// A car that stops answering is not a car that is standing still.
						silent = match arrival.data.is_some() {
							true => 0,
							false => silent + 1,
						};
					}
					if let Some(data) = arrival.data {
						let one: Records = vec![(arrival.request, arrival.did, data)];
						merge(&mut set, sample_set(&plan, &one, arrival.at));
						records.extend(one);
					}
				}
				// The reason is the error, printed once the terminal has been handed back.
				None => break Err(anyhow::anyhow!(feed.closed().unwrap_or_else(|| "the link to the car closed".to_string()))),
			},
			answers = density_in(&mut density_read) => {
				let for_run = density_read.take().map(|(run, _)| run);
				if let Some(measured) = density_from(&plan, answers) {
					density = Some((measured, true));
					apply_density(&mut meta, density);
					if let Some(last) = recorded.last_mut().filter(|last| Some(last.run.index) == for_run) {
						last.derived = report::recompute(&last.run, &meta.setting);
						match terminal.is_some() {
							// Over the table only while it is still up: a run kept or thrown
							// away since has taken it down.
							true => {
								if table.is_some() {
									table = Some(report::results(&last.run, &last.derived, &meta.setting));
								}
							}
							// Twice on the plain console: the second says why it is there.
							false => {
								print(messages::DENSITY_MEASURED);
								print(&report::results_data(&last.run, &last.derived, &meta.setting));
							}
						}
					}
					if let Some(path) = opts.out {
						write_session(path, &meta, &recorded, &session)?;
						wrote = true;
					}
				}
			}
			() = sleep_for(wait) => {}
		}

		for (request, did, why) in feed.ended() {
			let what = plan
				.by_address
				.get(&(request, did))
				.map_or_else(|| "a reading".to_string(), |channel| channel.def.name.to_string());
			let line = no_longer_read(&what, request, did, &why);
			match terminal.is_some() {
				true => held.lines.push(line),
				false => (held.say)(0, &line),
			}
		}

		if terminal.is_some() {
			let unsaved = session.unsaved().saturating_sub(discarded_unsaved);
			drain(
				&mut controls,
				&mut session,
				unsaved,
				&mut warning,
				&mut pending,
				&mut quit,
				&mut interrupted,
			)?;
		}

		if cycle {
			cycled = true;
			if silent == SILENT_CYCLES {
				warning = Some(messages::car_silent(session.runs().len()));
				pending.extend(session.on_command(session::Command::Cancel));
			}
			for (key, text) in rendered(&plan, &records) {
				values.insert(key, text);
			}
			records.clear();
			if let Some((_, ms, _)) = set.speed {
				speed_kmh = ms * opts.speed_scale * power::KMH_PER_MS;
			}
			accumulate(
				&mut charts,
				&set,
				opts.speed_scale,
				clock,
				opts.accel_window_s,
				meta.setting.model.as_ref(),
			);
			// Everything a key caused this pass is already in `pending`, so it is
			// recorded in the same pass as everything the car caused.
			pending.extend(session.on_sample(clock, std::mem::take(&mut set)));
		}

		// **Every event is handled, whatever produced it.** The events a
		// command returns used to be thrown away here, which is how `Esc`
		// came to "do nothing": the run really was cancelled, but with no tone,
		// no band, no results table and — worse — no entry in `recorded`, so a
		// cancelled run was counted as unsaved and could never be written.
		for event in std::mem::take(&mut pending) {
			match event {
				session::Event::Started(_) => {
					closed.clear();
					charts.clear();
					table = None;
				}
				session::Event::MarkClosed(mark) => {
					closed.insert((mark.from_kmh, mark.to_kmh), mark.seconds);
					ui::play(ui::Tone::Mark, opts.quiet);
				}
				session::Event::Degraded { now_hz, was_hz } => {
					warning = Some(messages::degraded(now_hz, was_hz));
				}
				session::Event::Finished(run) | session::Event::Aborted(run) => {
					ui::play(if run.aborted { ui::Tone::Rejected } else { ui::Tone::Finished }, opts.quiet);
					apply_density(&mut meta, density);
					last_outcome = Some(match run.aborted {
						true => ui::Outcome::Aborted {
							at_kmh: speed_kmh,
							kept: run.marks.iter().map(|m| format!("{}-{}", m.from_kmh, m.to_kmh)).collect(),
						},
						false => ui::Outcome::Done {
							seconds: run.marks.last().map(|mark| mark.seconds),
						},
					});
					let derived = report::recompute(&run, &meta.setting);
					let text = match terminal.is_some() {
						true => report::results(&run, &derived, &meta.setting),
						false => report::results_data(&run, &derived, &meta.setting),
					};
					recorded.push(Recorded {
						run: *run,
						derived,
						at: now(),
					});
					// `--out` writes continuously; `s` writes on demand. Both
					// write the same document. The run is recorded and written
					// before the density is read below: a read that never comes
					// back must not cost the run it was for.
					if let Some(path) = opts.out {
						write_session(path, &meta, &recorded, &session)?;
						wrote = true;
						session.on_command(session::Command::Save);
						discarded_unsaved = 0;
					}
					// The results go up at once — the table on the next pass, the plain
					// console's text now — and again once the density read below has
					// changed them.
					match terminal.is_some() {
						true => {
							table = Some(text);
							last_frame = None;
						}
						false => print(&text),
					}
					// The barometer and the ambient sensor are read here and
					// nowhere else: once per run, and at the end of it, because
					// that sensor heat-soaks at a standstill and +10 K reads the
					// air density 3.4 % low. The read goes out now and its answer is
					// taken in above, while the car and the keyboard go on being
					// read; the bus bounds how long it can take.
					if full && !plan.density.is_empty() {
						density_read = recorded.last().map(|last| (last.run.index, feed.read_once(&plan.density)));
					}
				}
				session::Event::Armed => {}
			}
		}

		if controls.take_save() {
			match save(opts.out, &meta, &recorded, &session) {
				Ok(path) => {
					session.on_command(session::Command::Save);
					discarded_unsaved = 0;
					warning = Some(messages::saved(&path, recorded.len()));
					written_to = Some(path);
					wrote = true;
				}
				Err(why) => warning = Some(format!("{why:#}")),
			}
		}

		// `d` — throw the run whose results are on screen away. It leaves
		// `recorded`, which is what the writer writes, so it leaves the file
		// and the unsaved count with it.
		if controls.take_discard() {
			match table.is_some().then(|| recorded.pop()).flatten() {
				None => warning = Some(ui::nothing_to_discard()),
				Some(dropped) => {
					// Runs are recorded in order and saved in one go, so the
					// last one is unwritten exactly when anything is.
					let written = session.unsaved().saturating_sub(discarded_unsaved) == 0;
					let rewritten = match written {
						true => written_to.clone(),
						false => {
							discarded_unsaved += 1;
							None
						}
					};
					if let Some(path) = &rewritten {
						write_session(path, &meta, &recorded, &session)?;
						wrote = true;
					}
					warning = Some(ui::discarded(dropped.run.index, rewritten.as_deref(), recorded.len()));
					start_screen(&mut table, &mut closed, &mut charts);
				}
			}
		}

		// Enter — keep it and go again. The next launch has to begin on the
		// screen the first one began on, and until now the results table was
		// still up when the car moved off, which reads as a run nobody noticed.
		if controls.take_keep() {
			match table.is_some() {
				false => warning = Some(ui::nothing_to_keep()),
				true => match save(opts.out, &meta, &recorded, &session) {
					Ok(path) => {
						session.on_command(session::Command::Save);
						discarded_unsaved = 0;
						warning = Some(ui::kept(&path, recorded.len()));
						written_to = Some(path);
						wrote = true;
						start_screen(&mut table, &mut closed, &mut charts);
					}
					// The results stay up: a run whose save failed is a run the
					// driver still has to decide about.
					Err(why) => warning = Some(format!("{why:#}")),
				},
			}
		}
		if quit {
			break Ok(());
		}
	};

	if terminal.is_some() {
		// Given back here rather than at the end of the function: the results
		// belong on the screen the command was started from, not on one that is
		// about to be thrown away. ratatui's own `Drop` shows the cursor it hid
		// while drawing, so it goes first and this guard leaves the screen after.
		drop(terminal);
		drop(screen);
		drop(hold);
		held.flush();
		for record in &recorded {
			print(&report::results_data(&record.run, &record.derived, &meta.setting));
		}
	}
	let unsaved = session.unsaved().saturating_sub(discarded_unsaved);
	for (level, line) in exit_lines(&recorded, &session, written_to.as_deref().filter(|_| wrote), unsaved) {
		match level {
			None => print(&line),
			Some(level) => (held.say)(level, &line),
		}
	}
	if interrupted {
		return Err(vag_cli_core::interrupt::raise());
	}
	result
}

/// What a run says once it is over, after the tables: where the session was written —
/// data, `None` — then the runs it did not keep at level 0, and at `-v` how to read
/// the tables and the rate the car was read at.
fn exit_lines(recorded: &[Recorded], session: &session::Session, written_to: Option<&str>, unsaved: usize) -> Vec<(Option<u8>, String)> {
	use vag_cli_core::verbosity::NOTES;
	let mut out: Vec<(Option<u8>, String)> = Vec::new();
	if let Some(path) = written_to {
		out.push((None, vag_cli_core::table::pairs(&[("session", path.to_string())]).trim_end().to_string()));
	}
	if unsaved > 0 {
		out.push((Some(0), messages::unsaved_at_exit(unsaved)));
	}
	let mut caveats: Vec<String> = Vec::new();
	for record in recorded {
		for caveat in report::caveats(&record.run, &record.derived) {
			if !caveats.contains(&caveat) {
				caveats.push(caveat);
			}
		}
	}
	out.extend(caveats.into_iter().map(|caveat| (Some(NOTES), caveat)));
	if let Some(hz) = session.hz() {
		let cycle = session
			.cycle_median_s()
			.map(|s| format!("median cycle {:.0} ms", s * 1000.0))
			.unwrap_or_default();
		let degraded = if session.degraded() { "degraded" } else { "" };
		out.push((
			Some(NOTES),
			format!("rate  {}", facts([format!("{hz:.1} Hz"), cycle, degraded.to_string()])),
		));
	}
	out
}

/// Write the session out, and say where it went.
///
/// `--out` names the file; otherwise it goes into this car's own directory
/// beside its car file, under the time it was written. Not the working
/// directory: a drive belongs to the car, not to wherever the shell happened to
/// be standing.
fn save(out: Option<&str>, meta: &Meta, recorded: &[Recorded], session: &session::Session) -> Result<String> {
	let path = match (out, &meta.vin) {
		(Some(path), _) => path.to_string(),
		(None, Some(vin)) => {
			let dir = crate::datadir::measures_dir(vin)?;
			std::fs::create_dir_all(&dir).with_context(|| format!("creating {}", dir.display()))?;
			dir
				.join(format!("{}.json", chrono::Local::now().format("%Y-%m-%d-%H%M%S")))
				.display()
				.to_string()
		}
		// A car that would not give its VIN has no directory of its own, so the
		// file lands where the command was run and says so.
		(None, None) => format!("{}.json", chrono::Local::now().format("%Y-%m-%d-%H%M%S")),
	};
	write_session(&path, meta, recorded, session)?;
	Ok(path)
}

fn write_session(path: &str, meta: &Meta, recorded: &[Recorded], session: &session::Session) -> Result<()> {
	let document = document(meta, recorded, session.degraded(), session.hz(), session.cycle_median_s());
	let mut text = serde_json::to_string(&document)?;
	text.push('\n');
	std::fs::write(path, text).with_context(|| format!("writing {path}"))
}

/// The density read's answers once they are in; never, while none is out.
async fn density_in<R: std::future::Future + Unpin>(read: &mut Option<(usize, R)>) -> R::Output {
	match read {
		Some((_, read)) => read.await,
		None => std::future::pending().await,
	}
}

/// Put the density in force for the power model, and say where it came from.
fn apply_density(meta: &mut Meta, density: Option<(f64, bool)>) {
	if let Some((rho, measured)) = density
		&& let Some(model) = meta.setting.model.as_mut()
	{
		model.conditions.rho = rho;
		// The heading follows the number. A stated density is
		// already what it says it is; a read one has just
		// stopped being the standard atmosphere.
		meta.setting.rho_from = match measured {
			true => carfile::Source::Measured,
			false => carfile::Source::Stated,
		};
	}
}

/// The density from the barometer's and the ambient sensor's one-shot answers, when both
/// answered.
fn density_from(plan: &Plan, answers: Vec<(u16, u16, Vec<u8>)>) -> Option<f64> {
	let mut pressure_kpa = None;
	let mut ambient_c = None;
	for (request, did, data) in answers {
		let Some(channel) = plan.by_address.get(&(request, did)) else {
			continue;
		};
		match channel.key {
			"barometer" => pressure_kpa = channel.value(&data),
			"ambient" => ambient_c = channel.value(&data),
			_ => {}
		}
	}
	Some(power::air_density(pressure_kpa?, ambient_c?))
}

/// Sleep for `wait`, or forever when there is nothing to wait for.
async fn sleep_for(wait: Option<Duration>) {
	match wait {
		Some(wait) => tokio::time::sleep(wait).await,
		None => std::future::pending().await,
	}
}

/// Fold one arrival's readings into the cycle's set.
fn merge(into: &mut session::SampleSet, from: session::SampleSet) {
	if from.speed.is_some() {
		into.speed = from.speed;
	}
	if from.engine_speed.is_some() {
		into.engine_speed = from.engine_speed;
	}
	if from.pedal.is_some() {
		into.pedal = from.pedal;
	}
	if from.gear.is_some() {
		into.gear = from.gear;
	}
	into.others.extend(from.others);
	into.states.extend(from.states);
}

/// Drain the keyboard. Returns true when the user asked to quit.
fn drain(
	controls: &mut ui::Controls,
	session: &mut session::Session,
	unsaved: usize,
	warning: &mut Option<String>,
	events: &mut Vec<session::Event>,
	quit: &mut bool,
	interrupted: &mut bool,
) -> Result<bool> {
	// Zero, and it is not the reason a cancel ever went missing. A lone `Esc`
	// is the prefix of every ANSI sequence, so the suspicion was that
	// crossterm's parser holds it back waiting for the rest and never emits it
	// under a zero timeout. Measured through a pty against crossterm 0.28.1, it
	// does not: `parse_event` only waits when `input_available`, which
	// `source/unix/mio.rs` sets from `read_count == TTY_BUFFER_SIZE` (1024), so
	// a one-byte read of `0x1B` is delivered at once at 0 ms exactly as it is
	// at 5 ms. A timeout here would buy nothing and cost the loop its cycle.
	while event::poll(Duration::from_millis(0))? {
		if let TermEvent::Key(key) = event::read()?
			&& key.kind == KeyEventKind::Press
		{
			// Ctrl-C is `q`, with `q`'s guard: runs not saved yet are not lost to one
			// keystroke, and a second Ctrl-C quits. On its own it is `c`, cancel.
			let ctrl_c = term::interrupts(&key);
			let code = match ctrl_c {
				true => crossterm::event::KeyCode::Char('q'),
				false => key.code,
			};
			match ui::on_key(controls, code, unsaved) {
				ui::Action::Nothing => {}
				ui::Action::Session(command) => {
					// Handed back rather than swallowed: a cancel closes a run,
					// and the run it closed is in the events.
					let caused = session.on_command(command);
					// Cancel is the one command here that can legitimately do
					// nothing — it only acts on a run that is under way — and a
					// key that does nothing reads as a key that was not
					// received, which is how this was reported from the car.
					*warning = match caused.is_empty() && command == session::Command::Cancel {
						true => Some(ui::nothing_to_cancel()),
						false => None,
					};
					events.extend(caused);
				}
				ui::Action::Save => controls.ask_save(),
				ui::Action::Discard => controls.ask_discard(),
				ui::Action::KeepGoing => controls.ask_keep(),
				ui::Action::Refuse(text) => *warning = Some(text),
				ui::Action::Quit => {
					*quit = true;
					*interrupted = ctrl_c;
					return Ok(true);
				}
			}
		}
	}
	Ok(false)
}

/// Put the screen back the way a run finds it: no results table, no marks from
/// the last run, an empty chart.
///
/// The stopwatch re-arms by itself, so this is only about what is drawn — but
/// what is drawn is the whole of what a driver has to go on, and a post-run
/// table still up as the car moves off reads as a run that was not noticed.
fn start_screen(table: &mut Option<String>, closed: &mut BTreeMap<(u32, u32), Seconds>, charts: &mut BTreeMap<String, Track>) {
	*table = None;
	closed.clear();
	charts.clear();
}

/// What each channel last read, as the catalog's own `describe` renders it.
///
/// Never `plan::Channel::render`: that falls back to `"… (raw)"`, which is
/// exactly the class of number this command excludes.
fn rendered(plan: &Plan, records: &Records) -> Vec<(&'static str, String)> {
	records
		.iter()
		.filter_map(|(request, did, data)| {
			let channel = plan.by_address.get(&(*request, *did))?;
			Some((channel.key, channel.def.describe(data)?))
		})
		.collect()
}

/// Keep the chart buffers, trimmed to the tail worth drawing.
///
/// The live acceleration is **causal** and nothing else can be: the future half
/// of a centred window has not been read yet. The file and the results table use
/// the central scheme, recomputed over the finished run, which is why nothing
/// accumulated here is ever saved.
fn accumulate(
	charts: &mut BTreeMap<String, Track>,
	set: &session::SampleSet,
	speed_scale: f64,
	now: Seconds,
	window: Seconds,
	model: Option<&report::Model>,
) {
	if let Some((t, ms, _)) = set.speed {
		let speed = charts.entry(SPEED_CHART.to_string()).or_default();
		speed.push(t, ms * speed_scale * power::KMH_PER_MS);
		let last = speed.len() - 1;
		let slope = derive::slope(speed, last, window, derive::Scheme::Causal);
		if let Some(slope) = slope {
			// The chart carries km/h, so its slope is km/h per second, and the
			// buffer is in m/s² like everything else derived here.
			let accel = slope.a / power::KMH_PER_MS;
			charts.entry(ACCEL_CHART.to_string()).or_default().push(slope.t, accel);
			// Power needs a car that was measured rather than assumed, so
			// without a finished car file the series is absent — not zero, and
			// not computed against a generic drag figure. Kept beside the other
			// two so that the table and the chart quote one number, not two.
			if let Some(model) = model {
				let watts = power::power(ms * speed_scale, accel, None, &model.load, &model.conditions);
				charts.entry(POWER_CHART.to_string()).or_default().push(slope.t, watts.wheel_w / 1000.0);
			}
		}
	}
	if let Some((t, rpm)) = set.engine_speed {
		charts.entry("engine speed".to_string()).or_default().push(t, rpm);
	}
	if let Some((t, pedal)) = set.pedal {
		charts.entry("pedal".to_string()).or_default().push(t, pedal);
	}
	for (key, t, value) in &set.others {
		charts.entry((*key).to_string()).or_default().push(*t, *value);
	}
	for track in charts.values_mut() {
		let drop = track.t.partition_point(|probe| *probe < now - CHART_SECONDS);
		track.t.drain(..drop);
		track.v.drain(..drop);
	}
}

/// What each chart buffer is measured in, which is what decides the scales the
/// chart puts its lines on.
///
/// The catalog's own word for every channel that resolved — never a table of
/// this car's units — and the unit the arithmetic produces for the three keys
/// this module computes rather than reads.
fn chart_units(plan: &Plan) -> BTreeMap<String, String> {
	let mut out: BTreeMap<String, String> = BTreeMap::new();
	for channel in plan.by_address.values() {
		out
			.entry(channel.key.to_string())
			.or_insert_with(|| recorded_unit(channel).trim().to_string());
	}
	// Speed is converted on the way into the buffer — the cross-checks too, see
	// `recorded_unit` — so the buffer is in km/h whatever unit the catalog wrote
	// the channel down in (ISO 80000-3); the other two are computed here and are
	// in SI by §3.
	out.insert(SPEED_CHART.into(), "km/h".into());
	out.insert(ACCEL_CHART.into(), "m/s²".into());
	out.insert(POWER_CHART.into(), "kW".into());
	out
}

/// The chart buffers this module fills in itself rather than reading.
const SPEED_CHART: &str = "speed";
const ACCEL_CHART: &str = "accel";
const POWER_CHART: &str = "power";

/// The series on offer, in a stable order so the arrow keys mean the same thing
/// from one cycle to the next.
///
/// The order is the one the driver asked for them in — speed, engine speed,
/// power, acceleration — and it is what [`chart::pages`] then cuts into pages: the
/// first two share a page, and the two computed ones share the next.
fn series_of(charts: &BTreeMap<String, Track>, units: &BTreeMap<String, String>) -> Vec<chart::Series> {
	let origin = |name: &str| match name {
		// Live, the slope can only be causal: the future half of a centred
		// window has not been read yet.
		ACCEL_CHART => chart::Origin::Computed("trailing"),
		POWER_CHART => chart::Origin::Computed("estimate"),
		_ => chart::Origin::Bus,
	};
	let series = |name: &str, track: &Track| chart::Series {
		label: name.to_string(),
		unit: units.get(name).cloned().unwrap_or_default(),
		// A `Track` is a numerics buffer and a chart wants a list of points, so
		// this is where one becomes the other. It was already a copy per cycle.
		points: track.t.iter().copied().zip(track.v.iter().copied()).collect(),
		origin: origin(name),
	};
	let mut out: Vec<chart::Series> = Vec::new();
	for name in [SPEED_CHART, "engine speed", POWER_CHART, ACCEL_CHART, "pedal"] {
		if let Some(track) = charts.get(name) {
			out.push(series(name, track));
		}
	}
	for (name, track) in charts {
		if !out.iter().any(|s| &s.label == name) {
			out.push(series(name, track));
		}
	}
	out
}

/// The value table: every channel that answered, and every figure derived from
/// one, each saying which it is.
fn value_rows(values: &BTreeMap<&'static str, String>, charts: &BTreeMap<String, Track>) -> Vec<ui::ValueRow> {
	let mut rows: Vec<ui::ValueRow> = Vec::new();
	// The order a driver reads them in, not the order they were resolved.
	for (name, role) in [
		("speed", "speed"),
		("engine", "engine speed"),
		("gear", "gear"),
		("pedal", "pedal"),
		("selector", "selector"),
	] {
		if let Some(value) = values.get(role) {
			rows.push(ui::ValueRow {
				name: name.to_string(),
				value: value.clone(),
				origin: chart::Origin::Bus,
			});
		}
	}
	// Actual before specified, the order `watch` already uses, and on one line
	// because the gap between them is the whole diagnostic.
	if let Some(actual) = values.get("boost actual") {
		let pair = match values.get("boost specified") {
			Some(specified) => format!("{actual} / {specified} (act/spec)"),
			None => actual.clone(),
		};
		rows.push(ui::ValueRow {
			name: "boost".into(),
			value: pair,
			origin: chart::Origin::Bus,
		});
	}
	if let Some(value) = values.get("air mass") {
		rows.push(ui::ValueRow {
			name: "air mass".into(),
			value: value.clone(),
			origin: chart::Origin::Bus,
		});
	}

	if let Some(accel) = charts.get(ACCEL_CHART).and_then(|track| track.v.last()) {
		rows.push(ui::ValueRow {
			name: "accel".into(),
			value: format!("{:.2} g", accel / power::G),
			origin: chart::Origin::Computed("trailing"),
		});
	}
	// Live power needs an air density, and under `--full` the car's own is only
	// read at the end of a run. Until one exists the row is absent rather than
	// computed against a guess. It is read out of the same buffer the chart
	// draws, so the row and the line can never quote different numbers.
	if let Some(kw) = charts.get(POWER_CHART).and_then(|track| track.v.last()) {
		rows.push(ui::ValueRow {
			name: "power".into(),
			value: report::power_figure(*kw),
			origin: chart::Origin::Computed("estimate"),
		});
	}
	rows
}

/// The marks panel: every mark asked for, with the ones that closed filled in.
///
/// A mark that has not closed shows a placeholder rather than a blank, because a
/// gap reads as a mark that was never asked for.
fn mark_rows(wanted: &[(u32, u32)], closed: &BTreeMap<(u32, u32), Seconds>) -> Vec<ui::MarkRow> {
	wanted
		.iter()
		.map(|(from, to)| ui::MarkRow {
			name: format!("{from}-{to}"),
			seconds: closed.get(&(*from, *to)).copied(),
			from_launch: *from == 0,
		})
		.collect()
}

/// The adapter `setup` opens. `--device`/`--ble` can be written before `setup` as well as
/// after it, and either place names this one; two different ones are refused rather than
/// one of them dropped.
fn setup_adapter(before: &device::DeviceArg, after: &device::DeviceArg) -> anyhow::Result<Option<String>> {
	match (before.requested(), after.requested()) {
		(Some(before), Some(after)) if before != after => {
			Err(anyhow::anyhow!("the adapter is named twice, `{before}` before `setup` and `{after}` after it").help("name it once"))
		}
		(before, after) => Ok(after.or(before).map(str::to_owned)),
	}
}

/// The `--data` `setup` reads, by [`setup_adapter`]'s rule: before `setup` or after it, and
/// two different ones refused rather than one of them dropped.
fn setup_rows<'a>(before: Option<&'a str>, after: Option<&'a str>) -> anyhow::Result<Option<&'a str>> {
	match (before, after) {
		(Some(before), Some(after)) if before != after => {
			Err(anyhow::anyhow!("the rows' directory is named twice, `{before}` before `setup` and `{after}` after it").help("name it once"))
		}
		(before, after) => Ok(after.or(before)),
	}
}

/// Run whatever the command line asked for.
///
/// The one entry point, `vagcan measure`'s. `catalogs` is passed in rather than
/// resolved here: where a project's measurements live is `core`'s question, and
/// answering it here as well is how two callers end up reading different
/// directories.
///
/// **Called only by what reads them**, with the `--data` the command line gave: `view`
/// opens a session file and nothing else, so it runs on a machine with no project, where a
/// default resolved before dispatching made it fail for want of one. And `--data`, on the run
/// and on `setup`, was accepted and never read; it is what this is handed now.
///
/// `open` opens the bus to the car on the adapter `--device` or `--ble` names (`None`: the one
/// connected); it is called only by the commands that need a car, once their own
/// arguments have been checked.
pub async fn dispatch(
	a: args::Args,
	catalogs: impl FnOnce(Option<&str>) -> anyhow::Result<String>,
	open: impl AsyncFnOnce(Option<String>) -> anyhow::Result<vag_cli_core::bus::Bus>,
) -> anyhow::Result<()> {
	match a.tool {
		Some(Tool::View { file }) => match file {
			Some(file) => open_view(&file),
			None => view_picked(),
		},
		Some(Tool::Setup {
			device,
			coast_from,
			coast_to,
			data,
			car,
		}) => {
			let device = setup_adapter(&a.device, &device)?;
			let catalogs = catalogs(setup_rows(a.data.as_deref(), data.as_deref())?)?;
			setup::run(
				async || open(device).await,
				setup::Options {
					catalogs: &catalogs,
					coast_from_kmh: coast_from,
					coast_to_kmh: coast_to,
					car: car.as_deref(),
				},
			)
			.await
		}
		None => {
			let device = a.device.requested().map(str::to_owned);
			let catalogs = catalogs(a.data.as_deref())?;
			run(
				async || open(device).await,
				Options {
					car: a.car.as_deref(),
					catalogs: &catalogs,
					full: a.full,
					minimal: a.minimal,
					marks: a.marks.0,
					accel_window_s: a.accel_window,
					out: a.out.as_deref(),
					quiet: a.quiet,
					mass_kg: a.mass,
					tyre: a.tyre.as_deref(),
					cda: a.cda,
					crr: a.crr,
					inertia_factor: a.inertia_factor,
					grade_percent: a.grade,
					headwind_ms: a.headwind,
					air_density: a.air_density,
					speed_scale: a.speed_scale,
				},
			)
			.await
		}
	}
}

#[cfg(test)]
mod tests {
	use super::*;

	#[test]
	fn the_marks_parser_rejects_a_pair_that_does_not_rise() {
		assert_eq!(parse_marks("0-100,50-100").unwrap(), Marks(vec![(0, 100), (50, 100)]));
		assert!(parse_marks("100-50").is_err(), "a mark runs upwards");
		assert!(parse_marks("abc").is_err());
		assert!(parse_marks("").is_err(), "an empty list is not a default");
		assert!(parse_marks("0-0").is_err());
		// The documented default is what the flag actually parses.
		assert_eq!(parse_marks(DEFAULT_MARKS).unwrap().0.len(), 6);
	}

	#[test]
	fn the_speed_scale_parser_refuses_anything_a_stopwatch_cannot_use() {
		assert_eq!(parse_speed_scale("0.97").unwrap(), 0.97);
		for bad in ["0", "-1", "nan", "inf", "x"] {
			assert!(parse_speed_scale(bad).is_err(), "{bad} was accepted");
		}
	}

	#[test]
	fn a_speed_is_converted_by_the_unit_the_catalog_gave_it() {
		// A conversion applied twice, or not at all, is the kind of error no
		// other test in this crate could see.
		assert!((speed_to_ms("km/h", 36.0).unwrap() - 10.0).abs() < 1e-12);
		assert_eq!(speed_to_ms("m/s", 10.0), Some(10.0));
		assert!((speed_to_ms("mph", 100.0).unwrap() - 44.704).abs() < 1e-9);
		// An unknown unit makes the channel absent rather than off by 3.6.
		assert_eq!(speed_to_ms("furlong/fortnight", 1.0), None);
	}

	#[test]
	fn a_cross_check_speed_enters_its_track_in_kilometres_per_hour_whatever_its_row_says() {
		// Every cross-check speed shares one track, and the track is in km/h. A
		// radar's row in m/s used to be pushed as it came, so 100 km/h and 27.8
		// sat in the same column; it is converted like the leading speed is, and a
		// row in a unit the conversion does not know contributes nothing.
		use std::borrow::Cow;
		use vag_data_labels::catalog::{MeasurementDef, ReadId, Scaling};
		use vag_data_labels::measure::{LinearScale, RawForm};
		let row = |key: &'static str, request: u16, did: u16, unit: &str, factor: f64| Resolved {
			key,
			request,
			did,
			def: MeasurementDef {
				name: Cow::Borrowed("Vehicle speed"),
				unit: Cow::Owned(unit.to_string()),
				address: ReadId::Uds(did),
				raw_form: RawForm::U16Be,
				scaling: Scaling::Linear(LinearScale { factor, offset: 0.0 }),
			},
			origin: channels::Origin::Words,
		};
		let leading = row("speed", 0x7E1, 0x1001, "km/h", 0.01);
		let in_kmh = row("cross-check speed", 0x70E, 0x2B00, "km/h", 1.0);
		let in_ms = row("cross-check speed", 0x757, 0x2600, "m/s", 1.0 / 256.0);
		let in_knots = row("cross-check speed", 0x760, 0x2700, "kn", 1.0);
		let set = channels::Set {
			leading: leading.clone(),
			leading_unit: vec![leading],
			background: vec![in_kmh.clone(), in_ms.clone(), in_knots.clone()],
			cross_check_speeds: vec![in_kmh, in_ms, in_knots],
			absent: Vec::new(),
		};
		let plan = Plan::build(&set, false);

		// One arrival per call, as the poll loop hands them over.
		let kmh = sample_set(&plan, &vec![(0x70E, 0x2B00, vec![0x00, 0x64])], 1.0);
		assert_eq!(kmh.others, vec![("cross-check speed", 1.0, 100.0)]);
		// 7111/256 m/s is 27.777 m/s, which is 100 km/h — and that is what the track gets.
		let ms = sample_set(&plan, &vec![(0x757, 0x2600, vec![0x1B, 0xC7])], 2.0);
		let [(key, at, value)] = ms.others.as_slice() else {
			panic!("one converted value, not {:?}", ms.others);
		};
		assert_eq!((*key, *at), ("cross-check speed", 2.0));
		assert!((value - 100.0).abs() < 0.01, "{value} is not 100 km/h");
		let knots = sample_set(&plan, &vec![(0x760, 0x2700, vec![0x00, 0x36])], 3.0);
		assert!(knots.others.is_empty(), "a unit nothing converts is not a value: {:?}", knots.others);

		// And the file says so: every cross-check descriptor is in km/h, the m/s
		// row's included, because that is what its values were converted to.
		let descriptors = channel_descriptors(&plan, false, 1.0);
		let cross_checks: Vec<&Value> = descriptors.iter().filter(|d| d["key"] == "cross_check_speed").collect();
		assert_eq!(cross_checks.len(), 3, "{descriptors:?}");
		assert!(cross_checks.iter().all(|d| d["unit"] == CROSS_CHECK_UNIT), "{cross_checks:?}");
		let radar = descriptors.iter().find(|d| d["did"] == "2600").expect("the m/s row's descriptor");
		assert_eq!(radar["unit"], "km/h");
	}

	#[test]
	fn a_channel_key_is_snake_case_in_the_file() {
		// One spelling in the document, so the reader never has to normalise.
		assert_eq!(file_key("engine speed"), "engine_speed");
		assert_eq!(file_key("boost actual"), "boost_actual");
		assert_eq!(file_key("cross-check speed"), "cross_check_speed");
	}

	/// A three-unit fixture with the roles these scheduling tests reason about
	/// — engine, gearbox and cluster — written to a temp directory as synthetic
	/// catalogs.
	///
	/// **Synthetic, not the reference car.** The proven rows a real vehicle
	/// yields are no longer in the repository — they live under
	/// this project's `measurements/` once a drive establishes them, and asserting their
	/// exact values is a job for the machine that measured them. What these tests
	/// need is not those numbers but a plan with the right *shape*: a required
	/// speed and gear, a pedal, a boost pair, and — on an emissions unit — the
	/// barometer and ambient sensor the density batch is built from. Round
	/// numbers serve that, and keep the poll scheduler and the read-only
	/// allowlist under test without shipping a car's data to do it.
	///
	/// The requests are kept at `0x7E0`/`0x7E1`/`0x714` because emissions
	/// addressing (`0x7E0..=0x7E7`) is what makes the OBD-II PIDs — speed,
	/// barometer, ambient, air mass — appear on the powertrain units at all.
	fn reference() -> (vag_data_labels::catalog::CatalogStore, Vec<crate::plan::UnitIdentity>) {
		use std::borrow::Cow;
		use vag_data_labels::catalog::{MeasurementCatalog, MeasurementDef, ReadId, Scaling};
		use vag_data_labels::measure::{LinearScale, RawForm};

		// Held for the life of the test process: the store reads the files
		// lazily, so the directory has to outlive every `reference()` call.
		static DIR: std::sync::OnceLock<tempfile::TempDir> = std::sync::OnceLock::new();
		let dir = DIR.get_or_init(|| {
			let dir = tempfile::tempdir().expect("a temp dir for the fixture catalogs");
			let linear = |name: &str, unit: &str, did: u16, form: RawForm, factor: f64| MeasurementDef {
				name: Cow::Owned(name.to_string()),
				unit: Cow::Owned(unit.to_string()),
				address: ReadId::Uds(did),
				raw_form: form,
				scaling: Scaling::Linear(LinearScale { factor, offset: 0.0 }),
			};
			let enumeration = |name: &str, did: u16, levels: Vec<(i32, &str)>| MeasurementDef {
				name: Cow::Owned(name.to_string()),
				unit: Cow::Borrowed(""),
				address: ReadId::Uds(did),
				raw_form: RawForm::U8First,
				scaling: Scaling::Enum {
					levels: levels.into_iter().map(|(c, s)| vag_data_labels::Level::point(c, s)).collect(),
				},
			};
			let write = |part: &str, defs: Vec<MeasurementDef>| {
				let json = MeasurementCatalog::new(defs).to_json().unwrap();
				std::fs::write(dir.path().join(format!("{part}.json")), json).unwrap();
			};

			// Engine: the two roles OBD-II does not carry — engine speed and the
			// boost pair. Speed, barometer, ambient and air mass arrive from the
			// OBD PIDs because the unit is emissions-addressed.
			write(
				"ENG00001",
				vec![
					linear("Engine speed", "/min", 0x8302, RawForm::U16Be, 1.0),
					linear("Boost pressure, specified", "bar", 0x8233, RawForm::U16Be, 0.001),
					linear("Boost pressure, actual", "bar", 0x8234, RawForm::U16Be, 0.001),
				],
			);
			// Gearbox: the shafts, the pedal, the selector, the gear, and its own
			// finer vehicle-speed row that outranks the OBD byte.
			write(
				"GBX00002",
				vec![
					linear("Input shaft speed", "/min", 0x380A, RawForm::U16Le, 1.0),
					linear("Output shaft speed", "/min", 0x380B, RawForm::U16Le, 1.0),
					linear("Accelerator pedal position", "%", 0x3804, RawForm::U8First, 0.4),
					linear("Vehicle speed", "km/h", 0xF40D, RawForm::U16Le, 0.01),
					enumeration("Selector lever", 0x3809, vec![(0x05, "D"), (0x06, "R")]),
					enumeration(
						"Selected gear",
						0x3816,
						vec![(0x00, "not engaged"), (0x02, "1"), (0x03, "2"), (0x0C, "R")],
					),
				],
			);
			// Cluster: a second speed, so a cross-check channel exists.
			write("CLU00003", vec![linear("Road speed", "km/h", 0x22D2, RawForm::U16Be, 1.0)]);
			dir
		});

		let store = vag_data_labels::catalog::CatalogStore::open(dir.path());
		let ident = |request, part: &str| crate::plan::UnitIdentity {
			request,
			part_number: Some(part.to_string()),
			odx_name: None,
			odx_version: None,
			component: None,
		};
		(store, vec![ident(0x7E0, "ENG00001"), ident(0x7E1, "GBX00002"), ident(0x714, "CLU00003")])
	}

	fn plan_for(full: bool, minimal: bool) -> Plan {
		let (store, units) = reference();
		let set = channels::resolve(&store, &crate::extracted::Extracted::none(), &units, full).expect("the reference car resolves");
		Plan::build(&set, minimal)
	}

	/// The keys a plan polls, so a test can talk about roles rather than about
	/// identifiers.
	fn polled_keys(plan: &Plan) -> Vec<&'static str> {
		plan
			.polled
			.iter()
			.filter_map(|p| plan.by_address.get(&(p.request, p.did)).map(|c| c.key))
			.collect()
	}

	fn density_keys(plan: &Plan) -> Vec<&'static str> {
		let mut keys: Vec<&str> = plan.density.iter().filter_map(|a| plan.by_address.get(a).map(|c| c.key)).collect();
		keys.sort_unstable();
		keys
	}

	#[test]
	fn the_channels_that_only_feed_the_power_model_are_not_polled_without_full() {
		// A read spent on a number nobody will look at is a read not spent on
		// speed, and a default-mode recording can never become a power figure
		// afterwards because the density its model needs was never sampled.
		let plan = plan_for(false, false);
		assert!(plan.density.is_empty(), "nothing to read them with");
		let polled = polled_keys(&plan);
		assert!(!polled.contains(&"barometer"), "{polled:?}");
		assert!(!polled.contains(&"ambient"), "{polled:?}");
		// And everything worth having on its own is still there.
		for wanted in ["speed", "engine speed", "gear", "pedal"] {
			assert!(polled.contains(&wanted), "{wanted} missing from {polled:?}");
		}
	}

	#[test]
	fn under_full_the_barometer_is_read_once_and_never_subscribed() {
		// Once per run, not per cycle: neither reading moves measurably in seven
		// seconds, and polling them at 20 Hz would cost reads for no information.
		let plan = plan_for(true, false);
		assert_eq!(density_keys(&plan), ["ambient", "barometer"]);
		let polled = polled_keys(&plan);
		assert!(!polled.contains(&"barometer"), "{polled:?}");
		assert!(!polled.contains(&"ambient"), "{polled:?}");
	}

	#[test]
	fn minimal_polls_only_what_the_stopwatch_needs() {
		let polled = polled_keys(&plan_for(false, true));
		assert!(polled.contains(&"speed"), "{polled:?}");
		assert!(polled.contains(&"gear"), "{polled:?}");
		assert!(!polled.contains(&"pedal"), "the telemetry is the trade: {polled:?}");
		assert!(!polled.contains(&"boost actual"), "{polled:?}");
	}

	#[test]
	fn the_speed_is_timed_alone_its_unit_follows_it_and_the_rest_runs_at_half_that() {
		use vag_cli_core::bus::Class;
		// Marks are timed from the leading speed alone, so it is the one read the
		// scheduler never thins; its unit keeps the rate the leading batch had,
		// and every other unit half of it, as the background batches had.
		let plan = plan_for(false, false);
		let timing: Vec<&Poll> = plan.polled.iter().filter(|p| p.class == Class::Timing).collect();
		assert_eq!(timing.len(), 1, "{:?}", plan.polled);
		assert_eq!((timing[0].request, timing[0].did), plan.speed);
		assert_eq!(timing[0].period, SPEED_PERIOD);
		assert_eq!(plan.by_address[&plan.speed].key, "speed");

		let leading = plan.speed.0;
		let others: Vec<&Poll> = plan.polled.iter().filter(|p| p.class != Class::Timing).collect();
		assert!(others.iter().any(|p| p.request != leading), "the reference car spans units");
		for poll in others {
			match poll.request == leading {
				true => assert_eq!((poll.class, poll.period), (Class::Foreground, LEADING_PERIOD), "{poll:?}"),
				false => assert_eq!((poll.class, poll.period), (Class::Background, BACKGROUND_PERIOD), "{poll:?}"),
			}
		}
		assert_eq!(BACKGROUND_PERIOD, LEADING_PERIOD * 2);
		let mut addresses: Vec<(u16, u16)> = plan.polled.iter().map(|p| (p.request, p.did)).collect();
		let before = addresses.len();
		addresses.sort_unstable();
		addresses.dedup();
		assert_eq!(addresses.len(), before, "one subscription per read");
	}

	/// A feed that hands out a script of arrivals and answers one-shot reads from a
	/// table, and counts what it was asked for. The seam the loop is tested behind —
	/// no CAN, no adapter.
	struct Fake {
		arrivals: std::collections::VecDeque<Arrival>,
		answers: BTreeMap<(u16, u16), Vec<u8>>,
		asked: Vec<Vec<(u16, u16)>>,
	}

	impl Feed for Fake {
		async fn next(&mut self) -> Option<Arrival> {
			self.arrivals.pop_front()
		}

		type Once = std::future::Ready<Vec<(u16, u16, Vec<u8>)>>;

		fn read_once(&mut self, reads: &[(u16, u16)]) -> Self::Once {
			self.asked.push(reads.to_vec());
			std::future::ready(
				reads
					.iter()
					.filter_map(|(request, did)| self.answers.get(&(*request, *did)).map(|data| (*request, *did, data.clone())))
					.collect(),
			)
		}
	}

	#[tokio::test]
	async fn the_density_is_read_once_and_lands_on_the_iso_2533_anchor() {
		let plan = plan_for(true, false);
		// 101 kPa and 15 °C, as SAE J1979 spells them: 1 kPa/bit and A − 40 °C.
		let answers = plan
			.by_address
			.iter()
			.filter_map(|((request, did), channel)| match channel.key {
				"barometer" => Some(((*request, *did), vec![101u8])),
				"ambient" => Some(((*request, *did), vec![55u8])),
				_ => None,
			})
			.collect();
		let mut feed = Fake {
			arrivals: Default::default(),
			answers,
			asked: Vec::new(),
		};
		let rho = density_from(&plan, feed.read_once(&plan.density).await).expect("both answered");
		assert_eq!(feed.asked.len(), 1, "once per run, both together");
		assert_eq!(feed.asked[0].len(), 2);
		assert!((rho - 1.2211).abs() < 1e-3, "{rho}");
	}

	#[tokio::test]
	async fn a_launch_off_the_feed_is_timed_and_written() {
		// The whole loop, from arrivals to the session file: a second and a half at a
		// standstill, then 20 km/h a second, the speed every 20 ms and the gear
		// beside it. The feed ending is the link closing, which ends the drive.
		let (store, units) = reference();
		let dir = tempfile::tempdir().unwrap();
		let out = dir.path().join("session.json");
		let out_text = out.to_string_lossy().to_string();
		let opts = Options {
			car: None,
			catalogs: "",
			full: false,
			minimal: false,
			marks: vec![(0, 50)],
			accel_window_s: 0.3,
			out: Some(&out_text),
			quiet: true,
			mass_kg: None,
			tyre: None,
			cda: None,
			crr: None,
			inertia_factor: None,
			grade_percent: 0.0,
			headwind_ms: 0.0,
			air_density: None,
			speed_scale: 1.0,
		};
		let prepared = prepare(&store, &crate::extracted::Extracted::none(), &units, None, &opts).expect("the fixture resolves");
		let speed = prepared.plan.speed;
		let gear = *prepared
			.plan
			.by_address
			.iter()
			.find(|(_, c)| c.key == "gear")
			.map(|(address, _)| address)
			.expect("a gear channel");
		let mut arrivals = std::collections::VecDeque::new();
		for i in 0..300u32 {
			let t = f64::from(i) * 0.02;
			let kmh = ((t - 1.5) * 20.0).clamp(0.0, 60.0);
			let raw = (kmh * 100.0).round() as u16;
			arrivals.push_back(Arrival {
				request: speed.0,
				did: speed.1,
				at: t,
				data: Some(raw.to_le_bytes().to_vec()),
			});
			if i % 3 == 0 {
				arrivals.push_back(Arrival {
					request: gear.0,
					did: gear.1,
					at: t + 0.005,
					data: Some(vec![0x02]),
				});
			}
		}
		let feed = Fake {
			arrivals,
			answers: BTreeMap::new(),
			asked: Vec::new(),
		};
		let ended = drive_to(feed, prepared, &opts, false, &mut |_: u8, _: &str| {}, &mut |_: &str| {}).await;
		assert!(ended.is_err(), "a feed that ends is a link that closed");

		let written: Value = serde_json::from_str(&std::fs::read_to_string(&out).expect("--out was written")).unwrap();
		let mark = &written["runs"][0]["marks"][0];
		let seconds = mark["seconds"].as_f64().expect("0-50 closed");
		assert!((seconds - 2.5).abs() < 0.1, "0-50 at 20 km/h a second is 2.5 s, timed {seconds}");
		assert_eq!(written["runs"].as_array().unwrap().len(), 1);
	}

	/// A launch, then nothing: the car's speed every 20 ms, 0 to 60 km/h at 20 km/h a
	/// second after a second and a half at a standstill, with the gear beside it.
	fn launch(plan: &Plan) -> std::collections::VecDeque<Arrival> {
		let speed = plan.speed;
		let gear = *plan
			.by_address
			.iter()
			.find(|(_, c)| c.key == "gear")
			.map(|(address, _)| address)
			.expect("a gear channel");
		let mut arrivals = std::collections::VecDeque::new();
		for i in 0..300u32 {
			let t = f64::from(i) * 0.02;
			let kmh = ((t - 1.5) * 20.0).clamp(0.0, 60.0);
			let raw = (kmh * 100.0).round() as u16;
			arrivals.push_back(Arrival {
				request: speed.0,
				did: speed.1,
				at: t,
				data: Some(raw.to_le_bytes().to_vec()),
			});
			if i % 3 == 0 {
				arrivals.push_back(Arrival {
					request: gear.0,
					did: gear.1,
					at: t + 0.005,
					data: Some(vec![0x02]),
				});
			}
		}
		arrivals
	}

	/// A feed whose one-shot reads never come back.
	struct NoDensity {
		arrivals: std::collections::VecDeque<Arrival>,
	}

	impl Feed for NoDensity {
		type Once = std::future::Pending<Vec<(u16, u16, Vec<u8>)>>;

		async fn next(&mut self) -> Option<Arrival> {
			self.arrivals.pop_front()
		}

		fn read_once(&mut self, _reads: &[(u16, u16)]) -> Self::Once {
			std::future::pending()
		}
	}

	#[tokio::test(start_paused = true)]
	async fn a_finished_run_is_written_before_a_density_read_that_never_answers() {
		let (store, units) = reference();
		let dir = tempfile::tempdir().unwrap();
		let out = dir.path().join("session.json");
		let out_text = out.to_string_lossy().to_string();
		// Round numbers, only so that `--full` has a car to compute power for.
		let car_path = dir.path().join("car.json");
		let mut car = carfile::CarFile::new("TESTVIN0000000000");
		car.i_wheels_kgm2 = Some(carfile::Sourced::new(1.0, carfile::Source::Stated));
		car.i_engine_kgm2 = Some(carfile::Sourced::new(0.1, carfile::Source::Stated));
		car.save(&car_path).unwrap();
		let car_text = car_path.to_string_lossy().to_string();
		let opts = Options {
			car: Some(&car_text),
			catalogs: "",
			full: true,
			minimal: false,
			marks: vec![(0, 50)],
			accel_window_s: 0.3,
			out: Some(&out_text),
			quiet: true,
			mass_kg: Some(1500.0),
			tyre: Some("205/55R16"),
			cda: Some(0.7),
			crr: Some(0.011),
			inertia_factor: None,
			grade_percent: 0.0,
			headwind_ms: 0.0,
			air_density: None,
			speed_scale: 1.0,
		};
		let prepared = prepare(&store, &crate::extracted::Extracted::none(), &units, None, &opts).expect("the fixture resolves under --full");
		assert!(!prepared.plan.density.is_empty(), "the density is read at the end of a run");
		let feed = NoDensity {
			arrivals: launch(&prepared.plan),
		};
		let ended = tokio::time::timeout(
			Duration::from_secs(3600),
			drive_to(feed, prepared, &opts, false, &mut |_: u8, _: &str| {}, &mut |_: &str| {}),
		)
		.await
		.expect("the drive does not hang on a density read that never answers");
		assert!(ended.is_err(), "a feed that ends is a link that closed");
		let written: Value = serde_json::from_str(&std::fs::read_to_string(&out).expect("--out was written")).unwrap();
		assert_eq!(written["runs"].as_array().map(Vec::len), Some(1), "{written}");
	}

	/// What a [`Watched`] feed was asked, in order, and when.
	#[derive(Debug, Clone, Copy, PartialEq, Eq)]
	enum Asked {
		Next,
		Density,
	}

	/// A feed whose one-shot reads never come back, logging every call in order.
	struct Watched {
		arrivals: std::collections::VecDeque<Arrival>,
		log: std::sync::Arc<std::sync::Mutex<Vec<(Asked, tokio::time::Instant)>>>,
	}

	impl Feed for Watched {
		async fn next(&mut self) -> Option<Arrival> {
			self.log.lock().unwrap().push((Asked::Next, tokio::time::Instant::now()));
			self.arrivals.pop_front()
		}

		type Once = std::future::Pending<Vec<(u16, u16, Vec<u8>)>>;

		fn read_once(&mut self, _reads: &[(u16, u16)]) -> Self::Once {
			self.log.lock().unwrap().push((Asked::Density, tokio::time::Instant::now()));
			std::future::pending()
		}
	}

	/// The density read at the end of a run can take a one-shot's whole deadline, and the
	/// car goes on meanwhile: the feed is read while the read waits, not after it.
	#[tokio::test(start_paused = true)]
	async fn the_feed_is_read_while_the_density_read_waits() {
		let (store, units) = reference();
		let dir = tempfile::tempdir().unwrap();
		let car_path = dir.path().join("car.json");
		let mut car = carfile::CarFile::new("TESTVIN0000000000");
		car.i_wheels_kgm2 = Some(carfile::Sourced::new(1.0, carfile::Source::Stated));
		car.i_engine_kgm2 = Some(carfile::Sourced::new(0.1, carfile::Source::Stated));
		car.save(&car_path).unwrap();
		let car_text = car_path.to_string_lossy().to_string();
		let opts = Options {
			car: Some(&car_text),
			catalogs: "",
			full: true,
			minimal: false,
			marks: vec![(0, 50)],
			accel_window_s: 0.3,
			out: None,
			quiet: true,
			mass_kg: Some(1500.0),
			tyre: Some("205/55R16"),
			cda: Some(0.7),
			crr: Some(0.011),
			inertia_factor: None,
			grade_percent: 0.0,
			headwind_ms: 0.0,
			air_density: None,
			speed_scale: 1.0,
		};
		let prepared = prepare(&store, &crate::extracted::Extracted::none(), &units, None, &opts).expect("the fixture resolves under --full");
		assert!(!prepared.plan.density.is_empty(), "the density is read at the end of a run");
		let log = std::sync::Arc::new(std::sync::Mutex::new(Vec::new()));
		let feed = Watched {
			arrivals: launch(&prepared.plan),
			log: log.clone(),
		};
		let ended = tokio::time::timeout(
			Duration::from_secs(3600),
			drive_to(feed, prepared, &opts, false, &mut |_: u8, _: &str| {}, &mut |_: &str| {}),
		)
		.await
		.expect("the drive ends");
		assert!(ended.is_err(), "a feed that ends is a link that closed");
		let log = log.lock().unwrap();
		let at = log
			.iter()
			.position(|(asked, _)| *asked == Asked::Density)
			.expect("the density was asked for at the end of the run");
		let (_, asked) = log[at];
		let (_, next) = *log[at..]
			.iter()
			.find(|(asked, _)| *asked == Asked::Next)
			.expect("the feed was read after the density was asked for");
		assert!(next - asked < FRAME, "the feed waited {:?} for the density read", next - asked);
	}

	/// A feed that plays its arrivals, answers the density read at once, and closes the
	/// second time it runs dry — the first wait is when that answer is taken in.
	struct Answered {
		arrivals: std::collections::VecDeque<Arrival>,
		answers: BTreeMap<(u16, u16), Vec<u8>>,
		waited: bool,
	}

	impl Feed for Answered {
		async fn next(&mut self) -> Option<Arrival> {
			if let Some(arrival) = self.arrivals.pop_front() {
				return Some(arrival);
			}
			if !self.waited {
				self.waited = true;
				std::future::pending::<()>().await;
			}
			None
		}

		type Once = std::future::Ready<Vec<(u16, u16, Vec<u8>)>>;

		fn read_once(&mut self, reads: &[(u16, u16)]) -> Self::Once {
			std::future::ready(
				reads
					.iter()
					.filter_map(|(request, did)| self.answers.get(&(*request, *did)).map(|data| (*request, *did, data.clone())))
					.collect(),
			)
		}
	}

	/// On the plain console a `--full` run's results go up at once and again when the
	/// density read answers. The second table says why it is there; the first does not.
	#[tokio::test(start_paused = true)]
	async fn the_plain_console_says_why_the_results_are_printed_again() {
		const AGAIN: &str = "With the measured air density:";
		let (store, units) = reference();
		let dir = tempfile::tempdir().unwrap();
		let car_path = dir.path().join("car.json");
		let mut car = carfile::CarFile::new("TESTVIN0000000000");
		car.i_wheels_kgm2 = Some(carfile::Sourced::new(1.0, carfile::Source::Stated));
		car.i_engine_kgm2 = Some(carfile::Sourced::new(0.1, carfile::Source::Stated));
		car.save(&car_path).unwrap();
		let car_text = car_path.to_string_lossy().to_string();
		let opts = Options {
			car: Some(&car_text),
			catalogs: "",
			full: true,
			minimal: false,
			marks: vec![(0, 50)],
			accel_window_s: 0.3,
			out: None,
			quiet: true,
			mass_kg: Some(1500.0),
			tyre: Some("205/55R16"),
			cda: Some(0.7),
			crr: Some(0.011),
			inertia_factor: None,
			grade_percent: 0.0,
			headwind_ms: 0.0,
			air_density: None,
			speed_scale: 1.0,
		};
		let prepared = prepare(&store, &crate::extracted::Extracted::none(), &units, None, &opts).expect("the fixture resolves under --full");
		// 101 kPa and 15 °C, as SAE J1979 spells them: 1 kPa/bit and A − 40 °C.
		let answers = prepared
			.plan
			.by_address
			.iter()
			.filter_map(|((request, did), channel)| match channel.key {
				"barometer" => Some(((*request, *did), vec![101u8])),
				"ambient" => Some(((*request, *did), vec![55u8])),
				_ => None,
			})
			.collect();
		let feed = Answered {
			arrivals: launch(&prepared.plan),
			answers,
			waited: false,
		};
		let mut printed: Vec<String> = Vec::new();
		let mut print = |text: &str| printed.push(text.to_string());
		let ended = tokio::time::timeout(
			Duration::from_secs(3600),
			drive_to(feed, prepared, &opts, false, &mut |_: u8, _: &str| {}, &mut print),
		)
		.await
		.expect("the drive ends");
		assert!(ended.is_err(), "a feed that ends is a link that closed");

		let tables: Vec<usize> = printed
			.iter()
			.enumerate()
			.filter(|(_, text)| text.contains("ρ "))
			.map(|(at, _)| at)
			.collect();
		assert_eq!(tables.len(), 2, "at once, then with the measured density: {printed:#?}");
		assert!(!printed[..tables[0]].iter().any(|text| text == AGAIN), "{printed:#?}");
		assert_eq!(printed[tables[1] - 1], AGAIN, "{printed:#?}");
		assert_eq!(printed.iter().filter(|text| *text == AGAIN).count(), 1, "{printed:#?}");
	}

	/// The speed is what closes a cycle. When the dash board refuses it — another host
	/// holds its one timing channel — the other readings keep coming and nothing is ever
	/// shown, so the run ends at once with the board's reason.
	#[tokio::test(flavor = "multi_thread")]
	async fn a_speed_reading_the_board_refuses_ends_the_run_with_the_boards_reason() {
		use vag_uds_transport::link::{self, Message, Outcome, Piece, Pipe, Reading, Reassembler, pipe_pair};
		const REFUSAL: &str = "the timing channel is held by another host";
		let (store, units) = reference();
		let opts = Options {
			car: None,
			catalogs: "",
			full: false,
			minimal: false,
			marks: vec![(0, 50)],
			accel_window_s: 0.3,
			out: None,
			quiet: true,
			mass_kg: None,
			tyre: None,
			cda: None,
			crr: None,
			inertia_factor: None,
			grade_percent: 0.0,
			headwind_ms: 0.0,
			air_density: None,
			speed_scale: 1.0,
		};
		let prepared = prepare(&store, &crate::extracted::Extracted::none(), &units, None, &opts).expect("the fixture resolves");
		let speed = prepared.plan.speed;
		let (host, mut board) = pipe_pair(244);
		let bus = vag_cli_core::bus::Bus::start_remote(host, "vagcan-dash", vag_cli_core::bus::Carrier::Ble);
		let feed = LiveFeed::new(bus, &prepared.plan);
		// The board: refuses the speed, and reads every other subscription every 20 ms.
		tokio::spawn(async move {
			let mut reassembler = Reassembler::new();
			let mut live: Vec<(u16, u16)> = Vec::new();
			let mut at_ms = 1_000u32;
			loop {
				let mut out = Vec::new();
				tokio::select! {
					chunk = board.read() => {
						let Some(chunk) = chunk else { return };
						for piece in reassembler.push(&chunk) {
							let Piece::Message(Message::Subscribe(s)) = piece else { continue };
							match (s.request_id, s.did) == speed {
								true => out.push(Reading { sub: s.sub, at_ms, outcome: Outcome::Refused(REFUSAL.into()) }),
								false => live.push((s.sub, s.did)),
							}
						}
					}
					() = tokio::time::sleep(Duration::from_millis(20)) => {
						at_ms += 20;
						for &(sub, did) in &live {
							let [hi, lo] = did.to_be_bytes();
							out.push(Reading { sub, at_ms, outcome: Outcome::Pdu(vec![0x62, hi, lo, 0x02]) });
						}
					}
				}
				for reading in out {
					if board.write(&link::encode(&Message::Reading(reading)).unwrap()).await.is_err() {
						return;
					}
				}
			}
		});
		let ended = tokio::time::timeout(
			Duration::from_secs(5),
			drive_to(feed, prepared, &opts, false, &mut |_: u8, _: &str| {}, &mut |_: &str| {}),
		)
		.await
		.expect("the run ends rather than wait for a speed that will not come");
		let why = ended.expect_err("ended by the refusal").to_string();
		assert!(why.contains(REFUSAL), "{why}");
	}

	/// Any other read the board refuses — its walk rule, its caps — goes on as a miss and
	/// the run goes on, but the reason is said, one line per read. A read that ends because
	/// the link broke is not among them: the link's reason ends the run.
	#[tokio::test(flavor = "multi_thread")]
	async fn a_reading_the_board_refuses_is_said_once_and_the_run_goes_on() {
		use vag_uds_transport::link::{self, Message, Outcome, Piece, Pipe, Reading, Reassembler, pipe_pair};
		const REFUSAL: &str = "8 evenly spaced identifiers";
		let (store, units) = reference();
		let opts = Options {
			car: None,
			catalogs: "",
			full: false,
			minimal: false,
			marks: vec![(0, 50)],
			accel_window_s: 0.3,
			out: None,
			quiet: true,
			mass_kg: None,
			tyre: None,
			cda: None,
			crr: None,
			inertia_factor: None,
			grade_percent: 0.0,
			headwind_ms: 0.0,
			air_density: None,
			speed_scale: 1.0,
		};
		let prepared = prepare(&store, &crate::extracted::Extracted::none(), &units, None, &opts).expect("the fixture resolves");
		let speed = prepared.plan.speed;
		let refused = prepared
			.plan
			.polled
			.iter()
			.map(|poll| (poll.request, poll.did))
			.find(|&address| address != speed)
			.expect("a read besides the speed");
		let name = prepared.plan.by_address[&refused].def.name.to_string();
		let (host, mut board) = pipe_pair(244);
		let bus = vag_cli_core::bus::Bus::start_remote(host, "vagcan-dash", vag_cli_core::bus::Carrier::Ble);
		let feed = LiveFeed::new(bus, &prepared.plan);
		// The board: refuses that one read, reads every other every 20 ms, then goes away.
		tokio::spawn(async move {
			let mut reassembler = Reassembler::new();
			let mut live: Vec<(u16, u16)> = Vec::new();
			let mut at_ms = 1_000u32;
			for _ in 0..40 {
				let mut out = Vec::new();
				tokio::select! {
					chunk = board.read() => {
						let Some(chunk) = chunk else { return };
						for piece in reassembler.push(&chunk) {
							let Piece::Message(Message::Subscribe(s)) = piece else { continue };
							match (s.request_id, s.did) == refused {
								true => out.push(Reading { sub: s.sub, at_ms, outcome: Outcome::Refused(REFUSAL.into()) }),
								false => live.push((s.sub, s.did)),
							}
						}
					}
					() = tokio::time::sleep(Duration::from_millis(20)) => {
						at_ms += 20;
						for &(sub, did) in &live {
							let [hi, lo] = did.to_be_bytes();
							out.push(Reading { sub, at_ms, outcome: Outcome::Pdu(vec![0x62, hi, lo, 0x02]) });
						}
					}
				}
				for reading in out {
					if board.write(&link::encode(&Message::Reading(reading)).unwrap()).await.is_err() {
						return;
					}
				}
			}
		});
		let mut said: Vec<String> = Vec::new();
		let mut say = |level: u8, line: &str| {
			if level == 0 {
				said.push(line.to_string())
			}
		};
		let ended = tokio::time::timeout(
			Duration::from_secs(5),
			drive_to(feed, prepared, &opts, false, &mut say, &mut |_: &str| {}),
		)
		.await
		.expect("the run ends when the board goes away");
		let why = ended.expect_err("ended by the link").to_string();
		assert!(why.contains("dropped"), "the run went on until the link went: {why}");
		assert_eq!(
			said,
			[format!(
				"{name} ({:03X} {:04X}) is no longer read: refused by the dash board — {REFUSAL}",
				refused.0, refused.1
			)]
		);
	}

	/// A feed from a car that says nothing for a while and then goes away, counting
	/// how often the loop came back to ask it.
	struct Quiet {
		calls: std::sync::Arc<std::sync::atomic::AtomicUsize>,
		silence: Duration,
	}

	impl Feed for Quiet {
		async fn next(&mut self) -> Option<Arrival> {
			self.calls.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
			tokio::time::sleep(self.silence).await;
			None
		}

		type Once = std::future::Ready<Vec<(u16, u16, Vec<u8>)>>;

		fn read_once(&mut self, _reads: &[(u16, u16)]) -> Self::Once {
			std::future::ready(Vec::new())
		}
	}

	#[tokio::test]
	async fn the_plain_console_waits_on_a_silent_car_instead_of_spinning() {
		// With no terminal and no cycle closed there is nothing to draw, so the loop
		// has nothing to wake for but the feed: asked again and again, it would spin.
		let (store, units) = reference();
		let opts = Options {
			car: None,
			catalogs: "",
			full: false,
			minimal: false,
			marks: vec![(0, 50)],
			accel_window_s: 0.3,
			out: None,
			quiet: true,
			mass_kg: None,
			tyre: None,
			cda: None,
			crr: None,
			inertia_factor: None,
			grade_percent: 0.0,
			headwind_ms: 0.0,
			air_density: None,
			speed_scale: 1.0,
		};
		let prepared = prepare(&store, &crate::extracted::Extracted::none(), &units, None, &opts).expect("the fixture resolves");
		let calls = std::sync::Arc::new(std::sync::atomic::AtomicUsize::new(0));
		let feed = Quiet {
			calls: calls.clone(),
			silence: Duration::from_millis(400),
		};
		let ended = tokio::time::timeout(
			Duration::from_secs(5),
			drive_to(feed, prepared, &opts, false, &mut |_: u8, _: &str| {}, &mut |_: &str| {}),
		)
		.await
		.expect("the drive ends when the feed does");
		assert!(ended.is_err());
		let asked = calls.load(std::sync::atomic::Ordering::SeqCst);
		assert!(asked <= 3, "the feed was asked {asked} times in 400 ms of silence");
	}

	/// A feed whose link broke, and which says why.
	struct Dropped;

	impl Feed for Dropped {
		type Once = std::future::Ready<Vec<(u16, u16, Vec<u8>)>>;

		async fn next(&mut self) -> Option<Arrival> {
			None
		}

		fn read_once(&mut self, _reads: &[(u16, u16)]) -> Self::Once {
			std::future::ready(Vec::new())
		}

		fn closed(&self) -> Option<String> {
			Some("the BLE connection to vagcan-dash dropped".to_string())
		}
	}

	#[tokio::test]
	async fn a_broken_link_ends_the_drive_with_its_own_reason() {
		let (store, units) = reference();
		let opts = Options {
			car: None,
			catalogs: "",
			full: false,
			minimal: false,
			marks: vec![(0, 50)],
			accel_window_s: 0.3,
			out: None,
			quiet: true,
			mass_kg: None,
			tyre: None,
			cda: None,
			crr: None,
			inertia_factor: None,
			grade_percent: 0.0,
			headwind_ms: 0.0,
			air_density: None,
			speed_scale: 1.0,
		};
		let prepared = prepare(&store, &crate::extracted::Extracted::none(), &units, None, &opts).expect("the fixture resolves");
		let ended = tokio::time::timeout(
			Duration::from_secs(5),
			drive_to(Dropped, prepared, &opts, false, &mut |_: u8, _: &str| {}, &mut |_: &str| {}),
		)
		.await
		.expect("the drive ends when the feed does");
		assert_eq!(
			ended.expect_err("ended by the link").to_string(),
			"the BLE connection to vagcan-dash dropped"
		);
	}

	/// A car that answers reads and remembers every byte it was sent.
	///
	/// Below the [`Feed`] seam on purpose. `Fake` proves what the loop does with
	/// what arrives; this proves what actually reaches the wire, which is the only
	/// level at which "no service outside the allowlist" can be checked.
	struct FakeCar {
		/// The service byte of every request, however it was framed.
		services: std::sync::Arc<std::sync::Mutex<Vec<u8>>>,
		/// Set by a first frame, cleared once the flow control is handed back.
		owes_flow_control: bool,
		/// Where the last request went, so the answer comes back on the id
		/// that unit actually answers on. Replying on one fixed id makes the
		/// client discard every frame and spin until its timeout.
		addressed: Option<u16>,
	}

	impl vag_uds_can::CanBackend for FakeCar {
		async fn send_frame(&mut self, id: u32, data: &[u8]) -> Result<(), vag_uds_can::CanError> {
			self.addressed = u16::try_from(id).ok();
			// ISO 15765-2: the high nibble of byte 0 is the frame type. The
			// service byte follows the length in a single frame (type 0) and
			// the two-byte length in a first frame (type 1). A consecutive
			// frame carries no service and must not be counted as one.
			let mut services = self.services.lock().unwrap();
			match data.first().map(|pci| pci >> 4) {
				Some(0) => services.extend(data.get(1)),
				Some(1) => {
					services.extend(data.get(2));
					self.owes_flow_control = true;
				}
				_ => {}
			}
			Ok(())
		}

		async fn recv_frame(&mut self, _timeout: std::time::Duration) -> Result<(u32, Vec<u8>), vag_uds_can::CanError> {
			// A request of several identifiers does not fit one frame, so the car
			// has to clear the sender to continue before it can answer at all.
			let from = self
				.addressed
				.and_then(vag_uds_client::address::UnitAddress::from_request)
				.map(|unit| u32::from(unit.response))
				.unwrap_or(0x7E8);
			if std::mem::take(&mut self.owes_flow_control) {
				return Ok((from, vec![0x30, 0x00, 0x00]));
			}
			// Then refuse. What was asked is the whole point here, and a car is
			// free to say no: `7F 22 31` is request-out-of-range, the ordinary
			// answer to an identifier a unit does not carry.
			Ok((from, vec![0x03, 0x7F, 0x22, 0x31]))
		}
	}

	#[tokio::test(flavor = "multi_thread")]
	async fn nothing_measure_can_ask_for_leaves_the_read_allowlist() {
		// A read-only tool can still provoke a control unit into misbehaving:
		// read-only bounds what can be changed about a car, not what can be
		// provoked. `0x10` — DiagnosticSessionControl — is what a sweep opens
		// with, and it is the service that must never appear on a bus this
		// command owns.
		//
		// Both plans, because `--full` adds units and the density read.
		for full in [false, true] {
			let plan = plan_for(full, false);
			let services = std::sync::Arc::new(std::sync::Mutex::new(Vec::new()));
			let car = FakeCar {
				services: services.clone(),
				owes_flow_control: false,
				addressed: None,
			};
			let bus = vag_cli_core::bus::Bus::start(car, vag_cli_core::bus::Budget::default());
			let mut feed = LiveFeed::new(bus, &plan);
			for _ in 0..40 {
				feed.next().await.expect("the bus is running");
			}
			if full {
				assert!(!plan.density.is_empty());
				feed.read_once(&plan.density).await;
			}
			drop(feed);

			let services = services.lock().unwrap().clone();
			assert!(!services.is_empty(), "the test proves nothing if nothing was sent");
			for service in &services {
				assert_eq!(
					*service, 0x22,
					"measure sent service 0x{service:02X} (full = {full}); the allowlist is \
                     0x22, 0x19, 0x10, 0x3E and this command needs only the first"
				);
			}
		}
	}

	/// A session with one launch mark, one rolling mark, and a car described
	/// well enough that the computed block exists.
	fn recorded_session() -> (Meta, Vec<Recorded>) {
		use session::{Mark, Run, Samples, Span};

		let mut samples = Samples::default();
		let mut t = -1.0;
		while t <= 8.0 {
			let v: f64 = if t <= 0.0 { 0.0 } else { 4.0 * t };
			samples.speed.push(t, v);
			samples.engine_speed.push(t, 1000.0 + 200.0 * v.min(20.0));
			samples.pedal.push(t, if t < 0.0 { 0.0 } else { 102.0 });
			samples.gear.push(t, if t < 3.0 { "1" } else { "2" });
			t += 0.05;
		}
		let run = Run {
			index: 1,
			samples,
			launch: None,
			marks: vec![
				Mark {
					from_kmh: 0,
					to_kmh: 100,
					closed_at: 6.944,
					seconds: 6.944,
					bracket: Some(Span {
						earliest: 6.85,
						latest: 7.04,
					}),
				},
				Mark {
					from_kmh: 50,
					to_kmh: 100,
					closed_at: 6.944,
					seconds: 3.472,
					bracket: None,
				},
			],
			aborted: false,
			degraded: false,
		};
		let setting = report::Setting::default();
		let derived = report::recompute(&run, &setting);
		let meta = Meta {
			vin: Some("TMBJJ7NE1J0000000".into()),
			units: Vec::new(),
			marks: vec![(0, 100), (50, 100)],
			speed_source: "7E1:F40D".into(),
			speed_scale: 1.0,
			accel_window_s: 0.3,
			setting,
			grade_percent: 0.0,
			headwind_ms: 0.0,
			car_file: None,
			channels: Vec::new(),
		};
		let recorded = vec![Recorded {
			run,
			derived,
			at: "2026-08-04T01:00:00+03:00".into(),
		}];
		(meta, recorded)
	}

	#[test]
	fn the_page_reads_the_field_names_the_writer_writes() {
		// This is the defect that already happened: the page was written
		// against `bias_s` — the one-signed launch model — while the writer
		// emitted `bracket_s`, so `measure view` silently dropped the interval
		// and printed a bare midpoint. Both sides were valid on their own, and
		// nothing failed; only opening the page in a browser showed it.
		//
		// So the contract is asserted directly: every field the page reads off
		// a mark or off the config must be one the writer emits.
		let page = include_str!("view.html");
		let (meta, recorded) = recorded_session();
		let document = document(&meta, &recorded, false, Some(21.3), Some(0.047));

		// Fields legitimately absent from *this* session, each for a reason
		// that is about the run and not about the contract.
		let absent: &[&str] = &[
			// Only a car file supplies the road load, and none is set here.
			"cda",
			"cda_source",
			"crr",
			"crr_source",
			"mass_kg",
			"tyre",
			// Same reason, one step removed: the air density is what the power
			// model divides by, so it is written exactly when there is a model
			// to use it. `--air-density` is refused without `--full` at parse
			// time, so a density with no model is not a state this tool has.
			"air_density_kg_m3",
			"air_density_source",
			// The bracket and the ± are exclusive by construction: a mark has
			// one or the other, never both, and the page reads both names.
			"sigma_s",
		];

		let config = document["config"].as_object().expect("a config object");
		for name in accessors(page, "CFG") {
			assert!(
				config.contains_key(&name) || absent.contains(&name.as_str()),
				"the page reads CFG.{name} and the writer never writes it"
			);
		}

		let marks = document["runs"][0]["marks"].as_array().expect("marks");
		let written: std::collections::BTreeSet<String> = marks
			.iter()
			.filter_map(|mark| mark.as_object())
			.flat_map(|mark| mark.keys().cloned())
			.collect();
		for name in accessors(page, "m") {
			assert!(
				written.contains(&name) || absent.contains(&name.as_str()),
				"the page reads m.{name} off a mark and the writer never writes it"
			);
		}
		// The test is worthless if it found nothing to check.
		assert!(written.contains("bracket_s"), "{written:?}");
		assert!(config.contains_key("speed_source"), "{config:?}");
	}

	/// The page's own crossing arithmetic (`crossingTime` in `view.html`): the first
	/// upward crossing of `kmh`, interpolated between the two samples either side.
	/// Ported so a test can ask where the page puts a mark.
	fn page_crossing(speed: &Value, kmh: f64) -> Option<f64> {
		let (t, v) = (speed["t"].as_array()?, speed["v"].as_array()?);
		(1..v.len()).find_map(|i| {
			let (a, b) = (v[i - 1].as_f64()?, v[i].as_f64()?);
			let (ta, tb) = (t[i - 1].as_f64()?, t[i].as_f64()?);
			(a < kmh && b >= kmh).then_some(ta + (kmh - a) / (b - a) * (tb - ta))
		})
	}

	fn peak(track: &Value) -> f64 {
		track["v"].as_array().unwrap().iter().filter_map(Value::as_f64).fold(f64::MIN, f64::max)
	}

	fn speed_unit(session: &Value) -> Value {
		let channels = session["channels"].as_array().expect("channels");
		channels.iter().find(|c| c["key"] == "speed").expect("a speed descriptor")["unit"].clone()
	}

	/// A written session with the reference fixture's descriptors: 4 m/s² from a
	/// standstill for 8 s, so 32 m/s (115.2 km/h) at the end, 0–100 closed at
	/// 6.944 s and 50–100 in 3.472 s.
	fn written_session() -> Value {
		let (mut meta, recorded) = recorded_session();
		meta.channels = channel_descriptors(&plan_for(false, false), false, meta.accel_window_s);
		document(&meta, &recorded, false, Some(21.3), Some(0.047))
	}

	#[test]
	fn the_file_labels_the_leading_speed_in_the_unit_its_series_is_written_in() {
		// The series holds m/s (`Samples::speed`); the descriptor said km/h, the
		// catalog's unit, and `measure view` believed it (measure/03).
		let session = written_session();
		assert_eq!(speed_unit(&session), "m/s");
		assert!((peak(&session["runs"][0]["series"]["speed"]) - 32.0).abs() < 1e-6);
	}

	#[test]
	fn the_page_draws_the_speed_in_kmh_and_crosses_the_marks_the_stopwatch_closed() {
		let mut session = written_session();
		for_the_page(&mut session);
		let run = &session["runs"][0];
		let speed = &run["series"]["speed"];
		assert_eq!(speed_unit(&session), "km/h", "the page's speed axis is km/h");
		assert!((peak(speed) - 115.2).abs() < 1e-6, "peak {} is not 32 m/s in km/h", peak(speed));

		// A launch mark is drawn at its own time; the page finds 100 km/h there.
		let full = page_crossing(speed, 100.0).expect("the page sees 100 km/h crossed");
		assert!((full - 6.944).abs() < 0.01, "100 km/h at {full}, the stopwatch said 6.944");
		// A rolling mark is a band from its lower crossing, as long as its time: with
		// the series peaking at "32 km/h", 50 was never crossed and the band never drawn.
		let lower = page_crossing(speed, 50.0).expect("the page sees 50 km/h crossed");
		let rolling = run["marks"].as_array().unwrap().iter().find(|m| m["from"] == 50).unwrap();
		let upper = lower + rolling["seconds"].as_f64().unwrap();
		assert!((upper - full).abs() < 0.01, "the 50–100 band ends at {upper}, not at 100 km/h ({full})");

		// The conversion is the page's alone: what is re-derived from the samples is
		// re-derived in m/s. ∫ 4t dt over 8 s is 128 m.
		let distance = run["derived"]["distance_m"].as_f64().unwrap();
		assert!((distance - 128.0).abs() < 0.5, "distance {distance} m");
		assert!((peak(&run["series"]["distance"]) - distance).abs() < 0.5);
	}

	#[test]
	fn a_session_written_before_the_label_was_fixed_draws_the_same() {
		// Every writer since the first (2026-08-04) stored the leading speed in m/s
		// and, until 2026-10-21, labelled it km/h: the 2026-09-26 session peaks at 6.59
		// under "km/h" while its own km/h cross-check peaks at 23.7. A label on disk is
		// not evidence of the unit, so the page converts whatever it says.
		let mut old = written_session();
		for channel in old["channels"].as_array_mut().unwrap() {
			if channel["key"] == "speed" {
				channel["unit"] = json!("km/h");
			}
		}
		let mut new = written_session();
		for_the_page(&mut old);
		for_the_page(&mut new);
		assert_eq!(old["runs"], new["runs"]);
		assert_eq!(speed_unit(&old), "km/h");
	}

	/// Every `<object>.<field>` the page reads, for one object name.
	///
	/// Deliberately not applied to the page's `d` (the derived block): `d` is
	/// also the parameter name of an unrelated callback over dropped series, so
	/// scanning for it would assert against fields that are not the writer's to
	/// provide. `CFG` and `m` are used for one thing each.
	fn accessors(page: &str, object: &str) -> std::collections::BTreeSet<String> {
		let mut out = std::collections::BTreeSet::new();
		let needle = format!("{object}.");
		for (at, _) in page.match_indices(&needle) {
			// `.foo` inside `bar.CFG.foo` is not an access on `CFG`.
			let before = page[..at].chars().next_back();
			if before.is_some_and(|c| c.is_alphanumeric() || c == '_' || c == '.') {
				continue;
			}
			let rest = &page[at + needle.len()..];
			let end = rest.find(|c: char| !c.is_alphanumeric() && c != '_').unwrap_or(rest.len());
			if end > 0 {
				out.insert(rest[..end].to_string());
			}
		}
		out
	}

	#[test]
	fn a_session_refuses_a_schema_it_does_not_know_by_name() {
		let dir = std::env::temp_dir().join(format!("vagcan-measure-{}", std::process::id()));
		std::fs::create_dir_all(&dir).unwrap();
		let path = dir.join("future.json");
		std::fs::write(&path, r#"{"schema": 99, "runs": []}"#).unwrap();
		let why = open_view(path.to_str().unwrap()).unwrap_err().to_string();
		assert!(why.contains("schema 99"), "{why}");

		std::fs::write(&path, r#"{"runs": []}"#).unwrap();
		assert!(open_view(path.to_str().unwrap()).unwrap_err().to_string().contains("no `schema`"));
		std::fs::remove_dir_all(&dir).ok();
	}

	/// The adapter `dispatch` hands `open` for this command line, or why it refused first.
	pub(crate) async fn adapter_opened(parsed: args::Args) -> Result<Option<String>> {
		let mut seen = None;
		let refused = dispatch(
			parsed,
			|_: Option<&str>| Ok("/definitely/not/here".to_string()),
			async |device| -> Result<vag_cli_core::bus::Bus> {
				seen = Some(device);
				anyhow::bail!("no adapter here")
			},
		)
		.await
		.expect_err("nothing to open");
		seen.ok_or(refused)
	}

	/// `setup` is a subcommand, so `--device`/`--ble` can be written before it as well as
	/// after it. Either place names setup's adapter; two different ones are refused rather
	/// than one of them dropped.
	#[tokio::test]
	async fn setup_takes_the_adapter_named_before_it_or_after_it() {
		use clap::Parser as _;
		let opened = async |args: &[&str]| adapter_opened(args::Measure::try_parse_from(args).unwrap().args).await;
		for (args, adapter) in [
			(&["measure", "--ble", "setup"][..], Some("ble")),
			(&["measure", "--device", "ble", "setup"], Some("ble")),
			(&["measure", "--device", "/dev/x", "setup"], Some("/dev/x")),
			(&["measure", "setup", "--ble"], Some("ble")),
			(&["measure", "setup", "--device", "/dev/x"], Some("/dev/x")),
			(&["measure", "--ble", "setup", "--device", "ble"], Some("ble")),
			(&["measure", "setup"], None),
		] {
			let opened = opened(args).await.unwrap_or_else(|e| panic!("{args:?}: {e}"));
			assert_eq!(opened.as_deref(), adapter, "{args:?}");
		}
		for args in [
			&["measure", "--ble", "setup", "--device", "/dev/x"][..],
			&["measure", "--device", "/dev/x", "setup", "--device", "/dev/y"],
		] {
			let refused = opened(args).await.expect_err("two adapters named");
			assert!(refused.to_string().contains("named twice"), "{args:?}: {refused}");
		}
	}

	/// No adapter, several, a dash board refused: `open` resolves the device, and a run that
	/// cannot name one has timed nothing, so it must not empty the runs already in `--out`.
	#[tokio::test]
	async fn a_device_that_does_not_resolve_leaves_an_existing_out_file_alone() {
		let dir = tempfile::tempdir().unwrap();
		let path = dir.path().join("runs.json");
		std::fs::write(&path, b"yesterday's runs").unwrap();
		let out = path.to_string_lossy().into_owned();
		let opts = Options {
			car: None,
			catalogs: "/definitely/not/here",
			full: false,
			minimal: false,
			marks: vec![(0, 50)],
			accel_window_s: 0.3,
			out: Some(&out),
			quiet: true,
			mass_kg: None,
			tyre: None,
			cda: None,
			crr: None,
			inertia_factor: None,
			grade_percent: 0.0,
			headwind_ms: 0.0,
			air_density: None,
			speed_scale: 1.0,
		};
		let refused = run(async || -> Result<vag_cli_core::bus::Bus> { anyhow::bail!("no adapter found") }, opts)
			.await
			.expect_err("no device");
		assert_eq!(refused.to_string(), "no adapter found");
		assert_eq!(std::fs::read(&path).unwrap(), b"yesterday's runs", "--out was truncated");
	}

	// -- what a run says, and at which level -------------------------------

	/// A plain run's flags: the default mode, the one mark the launch fixture closes.
	fn plain<'a>(out: Option<&'a str>) -> Options<'a> {
		Options {
			car: None,
			catalogs: "",
			full: false,
			minimal: false,
			marks: vec![(0, 50)],
			accel_window_s: 0.3,
			out,
			quiet: true,
			mass_kg: None,
			tyre: None,
			cda: None,
			crr: None,
			inertia_factor: None,
			grade_percent: 0.0,
			headwind_ms: 0.0,
			air_density: None,
			speed_scale: 1.0,
		}
	}

	/// What a run wrote at each level, 0 to 2, from the data it printed and the lines
	/// it said with their levels — the shape `verbosity::assert_split` checks.
	fn at_each_level(printed: &[String], said: &[(u8, String)]) -> Vec<vag_cli_core::verbosity::Captured> {
		let stdout: String = printed.iter().map(|text| format!("{text}\n")).collect();
		(0..=2u8)
			.map(|level| vag_cli_core::verbosity::Captured {
				stdout: stdout.clone(),
				stderr: said.iter().filter(|(at, _)| *at <= level).map(|(_, text)| format!("{text}\n")).collect(),
			})
			.collect()
	}

	#[test]
	fn a_run_starts_with_one_line_and_says_where_each_channel_came_from_at_v() {
		let (store, units) = reference();
		let prepared = prepare(&store, &crate::extracted::Extracted::none(), &units, None, &plain(None)).expect("the fixture resolves");
		let every_run: Vec<&str> = prepared
			.said
			.iter()
			.filter(|(level, _)| *level == 0)
			.map(|(_, text)| text.as_str())
			.collect();
		assert_eq!(every_run, ["12 channels on 3 control units · timing from 7E1:F40D · car file none"]);
		let notes: String = prepared
			.said
			.iter()
			.filter(|(level, _)| *level > 0)
			.map(|(_, text)| format!("{text}\n"))
			.collect();
		assert_eq!(
			notes,
			"car file  none: the car gave no VIN to look one up by; no power without one, vagcan measure setup measures the car\n\
             mode      times, speeds and telemetry; --full adds power\n\
             speed               7E1:F40D  Vehicle speed\n\
             \x20                   GBX00002 · drive-proven row\n\
             gear                7E1:3816  Selected gear\n\
             \x20                   GBX00002 · drive-proven row\n\
             pedal               7E1:3804  Accelerator pedal position\n\
             \x20                   GBX00002 · drive-proven row\n\
             selector            7E1:3809  Selector lever\n\
             \x20                   GBX00002 · drive-proven row\n\
             input shaft speed   7E1:380A  Input shaft speed\n\
             \x20                   GBX00002 · drive-proven row\n\
             output shaft speed  7E1:380B  Output shaft speed\n\
             \x20                   GBX00002 · drive-proven row\n\
             cross-check speed   714:22D2  Road speed\n\
             \x20                   CLU00003 · drive-proven row\n\
             cross-check speed   7E0:F40D  Vehicle speed\n\
             \x20                   ENG00001 · SAE J1979 PID 0D\n\
             engine speed        7E0:8302  Engine speed\n\
             \x20                   ENG00001 · drive-proven row\n\
             boost actual        7E0:8234  Boost pressure, actual\n\
             \x20                   ENG00001 · drive-proven row\n\
             boost specified     7E0:8233  Boost pressure, specified\n\
             \x20                   ENG00001 · drive-proven row\n\
             air mass            7E0:F410  Mass air flow\n\
             \x20                   ENG00001 · SAE J1979 PID 10\n\
             barometer           not read\n\
             \x20                   read only under --full\n\
             ambient             not read\n\
             \x20                   read only under --full\n"
		);
		vag_cli_core::verbosity::assert_split("measure start-up", &at_each_level(&[], &prepared.said));
	}

	#[test]
	fn another_cars_file_is_said_and_not_used() {
		let (store, units) = reference();
		let dir = tempfile::tempdir().unwrap();
		let path = dir.path().join("car.json");
		carfile::CarFile::new("XW8AD4NE9JH000123").save(&path).unwrap();
		let car = path.to_string_lossy().to_string();
		let opts = Options {
			car: Some(&car),
			..plain(None)
		};
		let prepared = prepare(
			&store,
			&crate::extracted::Extracted::none(),
			&units,
			Some("XW8AD4NE9JH008917".to_string()),
			&opts,
		)
		.expect("the run goes on without it");
		let every_run: Vec<&str> = prepared
			.said
			.iter()
			.filter(|(level, _)| *level == 0)
			.map(|(_, text)| text.as_str())
			.collect();
		assert_eq!(
			every_run,
			[
				"the car file is for XW8AD4NE9JH000123 and this car is XW8AD4NE9JH008917\n\
                 run `vagcan measure setup` for this car, or pass `--car` with its own file",
				"12 channels on 3 control units · timing from 7E1:F40D · car file none",
			]
		);
		assert_eq!(prepared.meta.car_file, None, "another car's mass and drag were applied");
		vag_cli_core::verbosity::assert_split("measure, another car's file", &at_each_level(&[], &prepared.said));
	}

	#[test]
	fn a_car_short_of_a_channel_is_refused_in_two_lines() {
		let empty = tempfile::tempdir().unwrap();
		let store = vag_data_labels::catalog::CatalogStore::open(empty.path().to_str().unwrap());
		let refused = prepare(&store, &crate::extracted::Extracted::none(), &[], None, &plain(None))
			.err()
			.expect("nothing resolves on no units");
		assert_eq!(
			vag_cli_core::report::render(&refused, 0, vag_cli_core::report::Colour::Never),
			"error: no speed, engine speed, gear, pedal channel in this car's catalogs\n\n\
			 help: run `vagcan setup <ODIS project or VCDS installation>` to bring the channels; `-v` lists what was looked for\n"
		);
	}

	#[tokio::test(start_paused = true)]
	async fn a_run_ends_with_its_tables_and_where_it_was_written_and_the_rest_at_v() {
		let (store, units) = reference();
		let dir = tempfile::tempdir().unwrap();
		let out = dir.path().join("session.json").to_string_lossy().to_string();
		let opts = plain(Some(&out));
		let prepared = prepare(&store, &crate::extracted::Extracted::none(), &units, None, &opts).expect("the fixture resolves");
		let feed = Fake {
			arrivals: launch(&prepared.plan),
			answers: BTreeMap::new(),
			asked: Vec::new(),
		};
		let (mut said, mut printed) = (Vec::new(), Vec::new());
		let ended = drive_to(
			feed,
			prepared,
			&opts,
			false,
			&mut |level: u8, text: &str| said.push((level, text.to_string())),
			&mut |text: &str| printed.push(text.to_string()),
		)
		.await;
		assert!(ended.is_err(), "a feed that ends is a link that closed");
		// The data: a line per cycle, the run's tables, and where it was written.
		let table = printed.iter().find(|text| text.contains("Run 1 — measured")).expect("the run's tables");
		assert!(!table.contains("A mark from a standstill"), "a sentence among the data:\n{table}");
		assert_eq!(printed.last().map(String::as_str), Some(format!("session  {out}").as_str()));
		// Saved as it went, so nothing is owed at level 0.
		assert!(!said.iter().any(|(level, _)| *level == 0), "{said:?}");
		let notes: Vec<&str> = said.iter().map(|(_, text)| text.as_str()).collect();
		assert!(
			notes.iter().any(|text| text.starts_with("a mark from a standstill is a range")),
			"{notes:?}"
		);
		assert!(notes.iter().any(|text| text.starts_with("rate  ")), "{notes:?}");
		vag_cli_core::verbosity::assert_split("measure, after the run", &at_each_level(&printed, &said));
	}

	#[tokio::test(start_paused = true)]
	async fn runs_never_written_are_counted_once_the_run_is_over() {
		// The plain console has no key to save with: without --out a run is never
		// written, and the count of what was lost is what every run says.
		let (store, units) = reference();
		let opts = plain(None);
		let prepared = prepare(&store, &crate::extracted::Extracted::none(), &units, None, &opts).expect("the fixture resolves");
		let feed = Fake {
			arrivals: launch(&prepared.plan),
			answers: BTreeMap::new(),
			asked: Vec::new(),
		};
		let (mut said, mut printed) = (Vec::new(), Vec::new());
		let _ = drive_to(
			feed,
			prepared,
			&opts,
			false,
			&mut |level: u8, text: &str| said.push((level, text.to_string())),
			&mut |text: &str| printed.push(text.to_string()),
		)
		.await;
		let every_run: Vec<&str> = said.iter().filter(|(level, _)| *level == 0).map(|(_, text)| text.as_str()).collect();
		assert_eq!(every_run, ["1 run not saved"]);
		assert!(!printed.iter().any(|text| text.starts_with("session")), "{printed:?}");
		vag_cli_core::verbosity::assert_split("measure, unsaved", &at_each_level(&printed, &said));
	}
}
