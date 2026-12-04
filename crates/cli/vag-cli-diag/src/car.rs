//! The car commands that read one or a few identifiers and print them: `info`, `units`
//! (the listing, `--identify`, and `--identify <unit>`), `sensors`, and the F19E read
//! behind `dev vcds labels --from-car`.
//!
//! Each is generic over [`UnitLink`] and takes the link through `open`, called only once
//! every argument has been checked — so a command runs through the bus unchanged, and
//! against a scripted link in a test. Data goes to stdout and the rest to stderr at its
//! level ([`vag_cli_core::verbosity`]).

use anyhow::{Context as _, Result};
use vag_cli_core::{note, out, say};
use vag_uds_can::UnitLink;
use vag_uds_client::address::UnitAddress;
use vag_uds_client::{AsyncUdsClient, UdsReadExt};

use crate::{anomaly, plan, progress, props, render, safety, scan};
use vag_cli_core::marks::facts;
use vag_cli_core::report::Advice as _;

/// Parse how the user named a control unit — `01`, `17`, or a request id like
/// `70E`. Which id block it lives on, and therefore which response rule
/// applies, is decided by `vag_uds_client::address`.
///
/// `flag` is the flag the unit was typed on (`--unit`, `--identify`), and what an
/// error is said under.
pub fn parse_unit(flag: &str, text: &str) -> Result<UnitAddress> {
	vag_cli_core::unit_names::parse(flag, text)
}

/// A unit's short number as every table writes it — `01` — and `--` for one with none,
/// rather than a blank that reads as a column out of place.
pub fn unit_number(number: Option<u8>) -> String {
	number.map(|n| format!("{n:02X}")).unwrap_or_else(|| "--".to_string())
}

/// A unit as a line about it names it: its short number and the request id it was asked
/// on — `09 (70E)` — or the id alone when it has no short number.
fn both_names(unit: UnitAddress) -> String {
	let request = format!("{:03X}", unit.request);
	match unit.label() {
		label if label == request => request,
		label => format!("{label} ({request})"),
	}
}

/// Address one control unit over UDS.
fn address_unit<L: UnitLink>(link: L, unit: UnitAddress) -> AsyncUdsClient<L::Channel> {
	AsyncUdsClient::new(link.to_unit(
		vag_uds_transport::CanId::Standard(unit.request),
		vag_uds_transport::CanId::Standard(unit.response),
	))
}

/// The ODX file a unit names for itself (F19E), within the identification probe's short
/// deadline ([`vag_cli_core::units::PROBE`]); `None` when it does not answer.
async fn read_odx<T: vag_uds_transport::AsyncIsoTpTransport>(uds: &mut AsyncUdsClient<T>) -> Option<String> {
	vag_cli_core::units::probe_text(uds, 0xF19E).await
}

/// Identify the car (see the `Info` subcommand docs): the VIN, and the engine's and the
/// gearbox's identification, as a card (AGENTS.md, "Command output").
pub async fn info<L: UnitLink>(open: impl AsyncFnOnce() -> Result<L>) -> Result<()> {
	use vag_cli_core::units as walk;

	// One link: the gateway's list for the count of units, then the engine and the
	// gearbox, each addressed in turn on the link the one before released.
	let mut spinner = progress::Line::new();
	let (backend, listed) = walk::installed(open().await?, &mut spinner).await;
	spinner.finish();

	let engine_unit = vag_uds_client::address::parse("01").expect("01 is a unit number");
	let mut engine_uds = address_unit(backend, engine_unit);
	let engine = engine_uds.read_identity().await;
	let engine_odx = read_odx(&mut engine_uds).await;

	let gearbox_unit = vag_uds_client::address::parse("02").expect("02 is a unit number");
	let mut gearbox_uds = address_unit(L::release(engine_uds.into_transport()), gearbox_unit);
	let gearbox = gearbox_uds.read_identity().await;
	let gearbox_odx = read_odx(&mut gearbox_uds).await;

	if engine.is_empty() && gearbox.is_empty() && listed.is_err() {
		render::say_nothing_answered();
		return Ok(());
	}
	// Counted by the rule `units --identify` asks by ([`walk::to_identify`]): what the
	// gateway lists, the gateway itself and the powertrain, which it never lists — so the two
	// commands give one number for one car.
	let count = match &listed {
		Ok(ids) => {
			let all = car_units(ids);
			format!("{all} control {}", render::plural(all, "unit"))
		}
		Err(e) => {
			note!("the gateway gave no list of control units: {e}");
			String::new()
		}
	};
	let project = vag_cli_core::project::selected().ok().flatten().map(|p| p.id);
	let meta = facts([count, format!("read {}", chrono::Local::now().format("%Y-%m-%d %H:%M"))]);
	let units = [
		render::InfoUnit {
			title: "ENGINE",
			label: engine_unit.label(),
			request: engine_unit.request,
			identity: &engine,
			odx: engine_odx,
		},
		render::InfoUnit {
			title: "GEARBOX",
			label: gearbox_unit.label(),
			request: gearbox_unit.request,
			identity: &gearbox,
			odx: gearbox_odx,
		},
	];
	let vin = engine.vin.as_deref().or(gearbox.vin.as_deref());
	out!("{}", render::render_info(vin, project.as_deref(), &meta, &units));
	say!("  (use \"vagcan units\" for the other units, \"vagcan faults\" for their fault codes)");
	Ok(())
}

/// How many units `units --identify` asks of a car whose gateway listed `listed`: the walk's
/// list ([`vag_cli_core::units::to_identify`]), each once, those with a diagnostic address.
fn car_units(listed: &[u16]) -> usize {
	let mut asked = vag_cli_core::units::to_identify(listed, &[plan::ENGINE]);
	asked.sort_unstable();
	asked.dedup();
	asked.into_iter().filter(|id| UnitAddress::from_request(*id).is_some()).count()
}

/// Which link a command may be opened on. The command decides, once its arguments are
/// read; whoever opens the device carries it out.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Reach {
	/// Whatever `--device` names: a cable adapter, or the dash board on its cable or over BLE.
	AnyLink,
	/// A cable adapter only. Never through the dash board, unless `--slcan` makes the board
	/// a plain adapter — the rule for a sweep (`AGENTS.md`, Safety).
	CableOnly,
}

/// Read the standard OBD-II sensors (see the `Sensors` subcommand docs).
///
/// The table in `vag_data_labels::obd` is SAE J1979's, and J1979 is only binding on
/// the emissions-related units ISO 15765-4 addresses. Every identifier that
/// answers is still shown; whether its bytes become a number is decided by
/// `obd::conversion_for`, per parameter, from the unit's block and the width of
/// what it actually answered.
///
/// **Where it is a sweep, and where it is not.** `7E0`–`7E7` is the block ISO 15765-4
/// gives the legislated OBD servers, the emissions-related units. `F400`–`F4FF` is where
/// ISO 14229-1 (Annex C) and SAE J1979-2 put the J1979 parameters under `0x22`: the same
/// parameters a generic scan tool asks with service `01` of a running, moving car. Read off
/// a unit in that block they are what the regulation has that unit serve, and the
/// moving-car check is itself one of them (`F40D` off `7E0`,
/// [`safety::require_stationary`]). Plain
/// `sensors` is the engine (`--unit 01`), so it is not a sweep: it runs on any link and at
/// any speed, and over BLE the board's own guards apply. Outside the block nothing binds a
/// unit to these identifiers — the climate unit answers `F405` and means something else
/// ([`UnitAddress::is_emissions_related`]) — so there the reads are guesses at one
/// diagnostic server, which is a sweep, and it is guarded as `units --identify <unit>` is:
/// one named unit; the fixed list in `obd::PIDS`, never a range; refused on a moving car,
/// with "no answer" counted as moving; through a cable adapter only ([`Reach::CableOnly`]).
/// On every unit the read stops the moment the unit falls silent under it
/// ([`anomaly::Monitor`]).
pub async fn sensors<L: UnitLink>(open: impl AsyncFnOnce(Reach) -> Result<L>, unit_text: &str) -> Result<()> {
	use render::SensorLine;
	use vag_data_labels::obd::{self, PIDS};

	vag_cli_core::unit_names::install().await;
	let unit = parse_unit("--unit", unit_text)?;
	let established = unit.is_emissions_related();
	let mut backend = open(if established { Reach::AnyLink } else { Reach::CableOnly }).await?;
	if !established {
		backend = match safety::require_stationary(backend).await {
			Ok(backend) => backend,
			Err((_, why)) => {
				return Err(
					anyhow::anyhow!("{why}")
						.note(format!(
							"{} standard identifiers asked of a unit outside the emissions block (7E0–7E7) are a sweep, \
						 and a sweep can stop a unit doing its job while the car moves",
							PIDS.len()
						))
						.help(format!("park the car and run `vagcan sensors --unit {unit_text}` again")),
				);
			}
		};
	}
	let mut uds = address_unit(backend, unit);

	// Ask for every standard parameter; the unit refuses the ones it does not
	// implement, and those are skipped rather than failing the run. Each identifier is a
	// span of one: the list is fixed, and nothing between two of them is asked. No
	// witness and no keepalive: each identifier is asked once, and what the monitor can
	// see here is a unit that had been answering going quiet.
	let ranges: Vec<_> = PIDS
		.iter()
		.map(|p| {
			let did = obd::did_for_pid(p.pid);
			did..=did
		})
		.collect();
	let mut monitor = anomaly::Monitor::new(unit.request);
	let mut guard = scan::Guard {
		witness: None,
		monitor: &mut monitor,
	};
	let mut answered = Vec::new();
	let stats = scan::scan_dids(&mut uds, &ranges, std::time::Duration::ZERO, 0, &mut guard, |hit| {
		answered.push(hit.clone());
		Ok(())
	})
	.await?;
	if let Some(halt) = monitor.halted() {
		let mut progress = progress::Line::new();
		progress.notice(&halt.report());
		anyhow::bail!("the read was stopped: control unit {} changed while it was being read", halt.unit());
	}

	let mut lines = Vec::new();
	for scan::DidHit { did, data: bytes } in answered {
		let p = PIDS
			.iter()
			.find(|p| obd::did_for_pid(p.pid) == did)
			.expect("only the listed identifiers are asked");
		lines.push(match obd::conversion_for(p, established, &bytes) {
			Ok(def) => SensorLine::Converted {
				did,
				reading: vag_uds_client::Reading {
					name: def.name.to_string(),
					unit: def.unit.to_string(),
					value: def.interpret(&bytes),
					raw: bytes,
				},
			},
			Err(why) => SensorLine::Unconverted { did, bytes, why },
		});
	}

	if lines.is_empty() {
		// It said no to some or all: the counts, and only "refused all" when that is so.
		if stats.refused > 0 {
			render::say_all(&render::refused(
				&both_names(unit),
				stats.refused,
				stats.failed,
				PIDS.len(),
				"standard parameters",
			));
		} else if monitor.absent() {
			render::say_all(&render::absent(&both_names(unit), &render::quiet_from_the_start(monitor.silences())));
		} else {
			render::say_nothing_answered();
		}
		return Ok(());
	}
	let (data, notes) = render::render_sensors(&unit.label(), PIDS.len(), &lines);
	out!("{data}");
	note!(
		"{}",
		facts([format!("{} refused", stats.refused), format!("{} not answered", stats.failed)])
	);
	for line in notes {
		note!("{line}");
	}
	Ok(())
}

/// Read the ODX label-file name a control unit reports for itself (F19E).
pub async fn odx_name_from_car<L: UnitLink>(open: impl AsyncFnOnce() -> Result<L>, unit_text: &str) -> Result<String> {
	const ODX_FILE_NAME: u16 = 0xF19E;

	vag_cli_core::unit_names::install().await;
	let unit = parse_unit("--unit", unit_text)?;
	let mut uds = address_unit(open().await?, unit);
	let data = uds
		.read_data_by_identifier(ODX_FILE_NAME)
		.await
		.context("reading the ODX file name (F19E) from the control unit")?;
	let name = String::from_utf8_lossy(&data).trim_end_matches(['\0', ' ']).to_string();
	if name.is_empty() {
		anyhow::bail!("the control unit returned an empty ODX file name");
	}
	Ok(name)
}

/// List the car's control units (see the `Units` subcommand docs).
pub async fn units<L: UnitLink>(open: impl AsyncFnOnce() -> Result<L>, identify: bool) -> Result<()> {
	use vag_cli_core::unit_names::UnitNames;
	use vag_cli_core::units as walk;

	// The run's one source names and numbers the units — an ODIS project by what each unit's
	// `F19E` says it is, a VCDS installation by its part number — for any VAG car rather than
	// for a list written here, and never the other source (AGENTS.md). What `vagcan setup`
	// read is all it takes; a machine that has not run setup identifies units without names,
	// which is the ordinary "setup has not run yet" case, not an error.
	let names = UnitNames::for_run_async().await;
	match names.unnamed() {
		Some(unnamed) => {
			// An identification records what it reads; one whose naming broke says so first.
			if unnamed.warning && identify {
				return Err(anyhow::anyhow!("the units are not named: {}", unnamed.why));
			}
			let level = if unnamed.warning { "warning" } else { "note" };
			say!("{level}: the units are not named: {}", unnamed.why);
			if let Some(hint) = &unnamed.hint {
				say!("  ({hint})");
			}
		}
		None => {
			if let Some(what) = names.describe() {
				note!("unit names from {what}");
			}
		}
	}
	// The source's numbering, in force for the rest of the run: what each number *is*. Which
	// id answers it is learned below, from the car.
	names.install(&[]);

	// The same read `watch` and `measure` start from, so the three cannot come to
	// different lists.
	let mut spinner = progress::Line::new();
	let (backend, listed) = walk::installed(open().await?, &mut spinner).await;
	spinner.finish();
	// A gateway that does not answer its list ends the plain listing, which has
	// nothing else to show. With `--identify` it does not: `watch` in the same
	// state still identifies the powertrain and the gateway, and so does this,
	// with the cause kept in the one line that says so.
	let (ids, unlisted) = match listed {
		Ok(ids) => (ids, None),
		Err(e) if identify => (Vec::new(), Some(e)),
		Err(e) => {
			return Err(anyhow::Error::new(e).context("reading the car's list of control units from the gateway"));
		}
	};

	if !identify {
		if ids.is_empty() {
			say!("the gateway listed no control units");
			say!("  (use \"vagcan units --identify\" to ask the gateway and the powertrain themselves)");
			return Ok(());
		}
		// Names from this machine only — nothing more is asked of the car. A record
		// that does not read is no names, not a failed listing.
		let cars = walk::recorded_cars().unwrap_or_default();
		let record = record_of_these(&ids, &cars);
		let listing = render_listing(
			&ids,
			record.map(|car| car.units.as_slice()),
			|unit| names.of(unit),
			vag_uds_client::address::short_number,
		);
		out!("{}", listing.text);
		// The record is the one source here that may not be this car's: say whose it is.
		if let Some(car) = record {
			note!("part numbers and names from what {}'s units said to `vagcan units --identify`", car.vin);
		}
		let said: Vec<&plan::UnitIdentity> = record
			.map(|car| car.units.iter().filter(|u| ids.contains(&u.request)).collect())
			.unwrap_or_default();
		if !say_none_named(&names, &said) {
			say_unnamed(&names, listing.unnamed, ids.len(), record.is_none());
		}
		return Ok(());
	}

	// The walk `watch` and `measure` make, and no other request: the gateway's
	// list, the gateway itself and the powertrain, four identifiers each, then
	// the VIN off the engine — so that what is recorded here is what they would
	// record.
	let wanted = walk::to_identify(&ids, &[plan::ENGINE]);
	let (backend, found) = walk::identify_listed(backend, &wanted, &mut spinner).await;
	spinner.update("reading the vehicle identification number");
	let (_, vin) = walk::read_vin(backend).await;
	spinner.finish();
	// Written down for the commands that need this car's units without the car:
	// `setup`'s registry step, and the dash build — this is the command a dash
	// owner runs once. A write that fails is one line, and so is a car that gave
	// no VIN to file it under.
	walk::record_for(vin.as_deref(), &found);
	// And the channels of the units nothing has read yet, out of the VCDS
	// installation the project was set up from — as `watch` and `measure` do,
	// so that a dash owner who ran this once has channels to build from.
	vag_cli_core::registry::ensure_async(found.clone()).await;

	let mut asked: Vec<u16> = wanted;
	asked.sort_unstable();
	asked.dedup();
	// An empty list is not a stop either: the gateway and the powertrain are
	// asked, recorded and printed, as `watch` does in the same state.
	match (&unlisted, ids.is_empty()) {
		(Some(cause), _) => say!("warning: the gateway gave no list of control units ({cause}): only the gateway and the powertrain were asked"),
		(None, true) => say!("warning: the gateway listed no control units: only the gateway and the powertrain were asked"),
		(None, false) => {}
	}
	let mut table = vag_cli_core::table::Table::new(&["", "UNIT", "ID", "PART", "NAME", "COMPONENT"]);
	let mut answered = 0usize;
	let mut resolved = 0usize;
	let mut rows = 0usize;
	for id in &asked {
		let id = *id;
		if UnitAddress::from_request(id).is_none() {
			note!("skipped {id:03X}: no diagnostic address (700-795 or 7E0-7E7)");
			continue;
		}
		rows += 1;
		let unit = found.iter().find(|u| u.request == id);
		let part = unit.and_then(|u| u.part_number.clone()).unwrap_or_default();
		let component = unit.and_then(|u| u.component.clone()).unwrap_or_default();
		if part.is_empty() && component.is_empty() {
			table.row(vec![
				vag_cli_core::marks::FAIL.to_string(),
				unit_number(vag_uds_client::address::short_number(id)),
				format!("{id:03X}"),
				String::new(),
				String::new(),
				"(no answer)".to_string(),
			]);
			continue;
		}
		// Two names, both from data: the unit's own component string, and what the run's
		// source calls the unit it said it is — the latter also supplying the diagnostic
		// address people use.
		answered += 1;
		let named = unit.and_then(|u| names.of(u)).unwrap_or_default();
		if let Some(number) = named.number {
			// This is the pairing: the source says the unit is 44, the car says 0x712
			// answered as it. Neither half is in this program's source, and one read of
			// the car is what joins them.
			vag_uds_client::address::install([vag_uds_client::address::UnitNumber {
				number,
				request: Some(id),
				name: named.name.clone(),
			}]);
		}
		let name = named.name.unwrap_or_default();
		match (name.is_empty(), names.describe()) {
			(false, _) => resolved += 1,
			(true, Some(what)) => note!("{id:03X}: no name in {what}"),
			(true, None) => {}
		}
		// The number in force — the source's and the car's, then the built-in fallback's —
		// or nothing when nothing has paired one with it.
		table.row(vec![
			vag_cli_core::marks::OK.to_string(),
			unit_number(vag_uds_client::address::short_number(id)),
			format!("{id:03X}"),
			part,
			name,
			component,
		]);
	}
	let summary = facts([
		format!(
			"{rows} control {} {}",
			render::plural(rows, "unit"),
			match &vin {
				Some(vin) => format!("on {vin}"),
				None => "asked".to_string(),
			}
		),
		format!("{answered} answered"),
		format!("{} on the gateway's list", ids.len()),
		match names.describe() {
			Some(_) => format!("{resolved} named"),
			None => String::new(),
		},
	]);
	out!("{}", vag_cli_core::table::list(&summary, &table, vag_cli_core::table::terminal_width()));
	say_none_named(&names, &found.iter().collect::<Vec<_>>());
	Ok(())
}

/// The one line, at every level, for a run whose source names none of the units the car said
/// it has — and, where the other source would name some of them, the command that reads it.
/// Says whether it said anything.
fn say_none_named(names: &vag_cli_core::unit_names::UnitNames, units: &[&plan::UnitIdentity]) -> bool {
	let named = |names: &vag_cli_core::unit_names::UnitNames, u: &plan::UnitIdentity| names.of(u).and_then(|n| n.name).is_some();
	let Some(what) = names.describe() else { return false };
	if units.is_empty() || units.iter().any(|u| named(names, u)) {
		return false;
	}
	say!("note: {what} names none of these units");
	if let Some(other) = names.other()
		&& units.iter().any(|u| named(&other, u))
		&& let (Some(source), Some(theirs)) = (other.source(), other.describe())
	{
		let args: Vec<String> = std::env::args().skip(1).collect();
		say!(
			"  (use \"{}\" to name them from {theirs})",
			vag_cli_core::unit_names::retyped(&args, source)
		);
	}
	true
}

/// The plain listing's `-v` line that says some units go by their id: `unnamed` of `total`
/// have no name in the run's source. Nothing when every unit is named, or when the source
/// names none at all — that was said before the read. `--identify` says it in its summary
/// (`N named`), and so has no such line.
fn say_unnamed(names: &vag_cli_core::unit_names::UnitNames, unnamed: usize, total: usize, unrecorded: bool) {
	let Some(what) = names.describe() else { return };
	if unnamed == 0 {
		return;
	}
	let verb = if unnamed == 1 { "has" } else { "have" };
	note!("{unnamed} of {total} {} {verb} no name in {what}", render::plural(total, "unit"));
	if unrecorded {
		note!("  (use \"vagcan units --identify\" to name each unit by what it says it is)");
	}
}

/// The one recorded car whose record holds every unit the gateway listed, if there is exactly
/// one.
///
/// The plain listing reads no VIN, so it cannot ask which car this is. A record that covers
/// the list is this car's, or one built like it; with two or more there is no telling which,
/// so none is used.
pub fn record_of_these<'a>(listed: &[u16], cars: &'a [vag_cli_core::units::Recorded]) -> Option<&'a vag_cli_core::units::Recorded> {
	let mut covering = cars
		.iter()
		.filter(|car| listed.iter().all(|id| car.units.iter().any(|u| u.request == *id)));
	match (covering.next(), covering.next()) {
		(Some(one), None) => Some(one),
		_ => None,
	}
}

/// The plain `units` listing, and how many of its units the run's source does not name.
pub struct Listing {
	pub text: String,
	pub unnamed: usize,
}

/// The plain `units` listing, `gh pr list`'s shape: a count, then a table of each request
/// id, the short number it goes by, the part number recorded for it, the run's source's name
/// for it and what it calls itself.
///
/// The same rule as `--identify`: a unit is named by what it said it is (`by_unit`, from the
/// record an earlier `--identify` wrote down), never by its number — NAME is the run's source's
/// alone, and COMPONENT the unit's own (`F197`). With no record, just the id and its number. A
/// unit the source does not name is counted in [`Listing::unnamed`].
pub fn render_listing(
	ids: &[u16],
	record: Option<&[plan::UnitIdentity]>,
	by_unit: impl Fn(&plan::UnitIdentity) -> Option<vag_cli_core::unit_names::Named>,
	short: impl Fn(u16) -> Option<u8>,
) -> Listing {
	let mut table = vag_cli_core::table::Table::new(&["UNIT", "ID", "PART", "NAME", "COMPONENT"]);
	let mut unnamed = 0;
	for &id in ids {
		let said = record.and_then(|units| units.iter().find(|u| u.request == id));
		let part = said.and_then(|u| u.part_number.clone());
		let named = said.and_then(&by_unit).unwrap_or_default();
		let number = named.number.or_else(|| short(id));
		if named.name.is_none() {
			unnamed += 1;
		}
		table.row(vec![
			unit_number(number),
			format!("{id:03X}"),
			part.unwrap_or_default(),
			named.name.unwrap_or_default(),
			said.and_then(|u| u.component.clone()).unwrap_or_default(),
		]);
	}
	let summary = format!("{} control {} on the gateway's list", ids.len(), render::plural(ids.len(), "unit"));
	Listing {
		text: vag_cli_core::table::list(&summary, &table, vag_cli_core::table::terminal_width()),
		unnamed,
	}
}
/// Read one unit's whole identification block (`vagcan units --identify <unit>`).
///
/// The deeper of the two depths `units` has: the shallow one asks every unit
/// the four identifiers that name it, this asks one unit the whole
/// 256-identifier block and names what answers.
pub async fn identification<L: UnitLink>(open: impl AsyncFnOnce() -> Result<L>, unit_text: &str, while_driving: bool) -> Result<()> {
	// The run's numbering, so `--identify 44` is the unit the run's source numbers 44.
	vag_cli_core::unit_names::install().await;
	let unit = parse_unit("--identify", unit_text)?;
	let ranges = scan::parse_ranges(props::IDENT_RANGE).expect("the built-in range parses");

	let mut backend = open().await?;
	// 256 reads aimed at one control unit is a sweep, whatever the block they
	// are in is called. This was the one sweep-shaped path in the tool with no
	// road-speed check on it — `vagcan units --identify`, which anybody could run at
	// speed while the whole-car sweep refused to. Guarded now like the rest.
	if !while_driving {
		backend = match safety::require_stationary(backend).await {
			Ok(backend) => backend,
			Err((_, why)) => {
				let mut err = anyhow::anyhow!("{why}")
					.note("256 reads of one unit can stop it doing its job while the car moves")
					.help(format!("park the car and run `vagcan units --identify {unit_text}` again"));
				if matches!(why, safety::NotStationary::Moving(_)) {
					err = err.help("to read it while driving anyway, add `--while-driving`");
				}
				return Err(err);
			}
		};
	}
	let mut uds = address_unit(backend, unit);

	// First the one identifier every unit answers, within the identification walk's short
	// deadline: a unit that does not is absent, and is not asked the block (review of #55:
	// three timeouts at F100–F102 called a slow unit absent, and F187 was never asked).
	const PART_NUMBER: u16 = 0xF187;
	let mut monitor = anomaly::Monitor::new(unit.request);
	let witness = match uds.read_data_by_identifier_within(PART_NUMBER, vag_cli_core::units::PROBE).await {
		// The baseline the monitor judges the block against, and the witness it re-reads.
		Ok(_) => {
			monitor.seed(PART_NUMBER);
			Some(PART_NUMBER)
		}
		Err(e @ vag_uds_client::uds::UdsError::NegativeResponse { .. }) => {
			monitor.saw(PART_NUMBER, anomaly::Answer::of(&Err(e)));
			None
		}
		Err(_) => {
			render::say_all(&render::absent(
				&both_names(unit),
				&format!(
					"it did not answer F187 within {} ms, so its block was not asked",
					vag_cli_core::units::PROBE.as_millis()
				),
			));
			return Ok(());
		}
	};

	let mut found = Vec::new();
	// The read is bounded and the block is standardised, but the rule "stop
	// when something changes" is not about how big the read was.
	let mut guard = scan::Guard {
		witness,
		monitor: &mut monitor,
	};
	note!("reading {} of unit {}", props::IDENT_RANGE, unit.label());
	let stats = scan::scan_dids(&mut uds, &ranges, std::time::Duration::from_millis(2), 400, &mut guard, |hit| {
		found.push(props::Property {
			did: hit.did,
			data: hit.data.clone(),
		});
		Ok(())
	})
	.await?;
	if let Some(halt) = guard.monitor.halted() {
		let mut progress = progress::Line::new();
		progress.notice(&halt.report());
		anyhow::bail!("the read was stopped: control unit {} changed while it was being read", halt.unit());
	}

	if found.is_empty() {
		if guard.monitor.absent() {
			render::say_all(&render::absent(
				&both_names(unit),
				&render::quiet_from_the_start(guard.monitor.silences()),
			));
		} else if stats.refused > 0 {
			render::say_all(&render::refused(
				&both_names(unit),
				stats.refused,
				stats.failed,
				stats.asked,
				"identifiers of its identification block asked",
			));
		} else {
			render::say_nothing_answered();
		}
		return Ok(());
	}

	// Mode 09 lives outside the identification block and carries what a part
	// number cannot: which emissions calibration this unit is actually
	// running. Read through the same guard so a unit going quiet here stops
	// the run rather than printing a partial card.
	let info_ranges: Vec<std::ops::RangeInclusive<u16>> = vag_data_labels::obd::VEHICLE_INFO
		.iter()
		.map(|(pid, _)| {
			let did = vag_data_labels::obd::did_for_info_pid(*pid);
			did..=did
		})
		.collect();
	let mut info = Vec::new();
	scan::scan_dids(&mut uds, &info_ranges, std::time::Duration::from_millis(2), 0, &mut guard, |hit| {
		if let Some((_, name)) = vag_data_labels::obd::VEHICLE_INFO
			.iter()
			.find(|(pid, _)| vag_data_labels::obd::did_for_info_pid(*pid) == hit.did)
			&& let Some(items) = vag_data_labels::obd::decode_info_text(&hit.data)
		{
			info.push((hit.did, (*name).to_string(), items.join(", ")));
		}
		Ok(())
	})
	.await?;
	if guard.monitor.halted().is_none() {
		guard.confirm(&mut uds).await;
	}
	if let Some(halt) = monitor.halted() {
		let mut progress = progress::Line::new();
		progress.notice(&halt.report());
		anyhow::bail!("the read was stopped: control unit {} changed while it was being read", halt.unit());
	}
	out!(
		"{}",
		props::render(&unit, &found, &info, stats.asked, vag_cli_core::table::terminal_width())
	);
	Ok(())
}

#[cfg(test)]
mod tests {
	use super::*;

	fn identity(request: u16, part: &str, component: &str) -> plan::UnitIdentity {
		plan::UnitIdentity {
			request,
			part_number: Some(part.to_string()),
			component: Some(component.to_string()),
			..plan::UnitIdentity::default()
		}
	}

	#[test]
	fn the_plain_listing_names_each_unit_from_what_is_on_this_machine() {
		use vag_cli_core::unit_names::Named;
		// Invented parts and names; the rule is what is tested.
		let record = [identity(0x7E0, "PART-E", "ENGINE SELF"), identity(0x713, "PART-B", "BRAKES SELF")];
		let by_unit = |u: &plan::UnitIdentity| {
			(u.part_number.as_deref() == Some("PART-B")).then(|| Named {
				number: Some(0x03),
				name: Some("Brakes by source".to_string()),
			})
		};
		let short = |request: u16| (request == 0x7E0).then_some(0x01);
		let listing = render_listing(&[0x7E0, 0x713, 0x70A], Some(&record), by_unit, short);
		// The engine has a number and no name from the source: its NAME stays empty, whatever
		// the source would call unit 01 — a unit is named by what it said it is, not by its
		// number. What it calls itself is its COMPONENT.
		assert_eq!(
			listing.text,
			"3 control units on the gateway's list\n\
			 \n\
			 UNIT  ID   PART    NAME              COMPONENT\n\
			 01    7E0  PART-E                    ENGINE SELF\n\
			 03    713  PART-B  Brakes by source  BRAKES SELF\n\
			 --    70A\n"
		);
		assert_eq!(listing.unnamed, 2, "7E0 and 70A go by their ids");
		// Nothing on this machine: the ids, as before.
		let listing = render_listing(&[0x7E0], None, |_| None, |_| None);
		assert_eq!(
			listing.text,
			"1 control unit on the gateway's list\n\nUNIT  ID   PART  NAME  COMPONENT\n--    7E0\n"
		);
	}

	#[test]
	fn the_plain_listing_uses_a_record_only_when_one_car_covers_the_list() {
		let car = |vin: &str, requests: &[u16]| vag_cli_core::units::Recorded {
			vin: vin.to_string(),
			units: requests.iter().map(|r| identity(*r, "P", "C")).collect(),
		};
		let cars = [
			car("TESTVIN0000000001", &[0x7E0, 0x713]),
			car("TESTVIN0000000002", &[0x7E0, 0x713, 0x70A]),
		];
		assert_eq!(record_of_these(&[0x7E0, 0x70A], &cars).map(|c| c.vin.as_str()), Some("TESTVIN0000000002"));
		// Both cover it: no telling which this is.
		assert_eq!(record_of_these(&[0x7E0, 0x713], &cars), None);
		// A unit no record has: not a car recorded here.
		assert_eq!(record_of_these(&[0x7E0, 0x746], &cars), None);
	}

	struct ScriptedLink(vag_uds_transport::MockAsyncTransport);

	impl UnitLink for ScriptedLink {
		type Channel = vag_uds_transport::MockAsyncTransport;

		fn to_unit(self, _request: vag_uds_transport::CanId, _response: vag_uds_transport::CanId) -> Self::Channel {
			self.0
		}

		fn release(channel: Self::Channel) -> Self {
			ScriptedLink(channel)
		}
	}

	fn rdbi_req(did: u16) -> Vec<u8> {
		vec![0x22, (did >> 8) as u8, (did & 0xFF) as u8]
	}

	fn rdbi_resp(did: u16, data: &[u8]) -> Vec<u8> {
		let mut v = vec![0x62, (did >> 8) as u8, (did & 0xFF) as u8];
		v.extend_from_slice(data);
		v
	}

	fn rdbi_refused() -> Vec<u8> {
		vec![0x7F, 0x22, 0x31]
	}

	fn rdbi_silence() -> Vec<u8> {
		Vec::new()
	}

	/// Script for a stationary car whose engine (`01` / `7E0`) answers `F187` and
	/// refuses every other identifier in `F100-F1FF`, including the periodic witness
	/// re-reads at `asked == 64, 128, 192`.
	fn ident_block_script() -> Vec<(Vec<u8>, Vec<u8>)> {
		let mut script = vec![
			(rdbi_req(0xF40D), rdbi_resp(0xF40D, &[0])),
			(rdbi_req(0xF187), rdbi_resp(0xF187, b"SIM906000A")),
		];
		for (asked, did) in (0xF100u16..=0xF1FF).enumerate() {
			if asked > 0 && asked % anomaly::WITNESS_EVERY == 0 {
				script.push((rdbi_req(0xF187), rdbi_resp(0xF187, b"SIM906000A")));
			}
			let answer = if did == 0xF187 {
				rdbi_resp(0xF187, b"SIM906000A")
			} else {
				rdbi_refused()
			};
			script.push((rdbi_req(did), answer));
		}
		script
	}

	#[tokio::test]
	async fn identification_offers_while_driving_when_car_is_moving() {
		let link = ScriptedLink(vag_uds_transport::MockAsyncTransport::new(vec![(
			rdbi_req(0xF40D),
			rdbi_resp(0xF40D, &[30]),
		)]));
		let err = identification(async || Ok(link), "01", false)
			.await
			.expect_err("moving car must be refused");
		let rendered = vag_cli_core::report::render(&err, 0, vag_cli_core::report::Colour::Never);
		assert!(rendered.contains("--while-driving"), "{rendered}");
	}

	#[tokio::test]
	async fn identification_omits_while_driving_when_speed_is_unknown() {
		for bad_speed in [rdbi_refused(), rdbi_resp(0xF40D, &[0x00, 0x0A])] {
			let link = ScriptedLink(vag_uds_transport::MockAsyncTransport::new(vec![(rdbi_req(0xF40D), bad_speed)]));
			let err = identification(async || Ok(link), "01", false)
				.await
				.expect_err("unknown road speed must be refused");
			let rendered = vag_cli_core::report::render(&err, 0, vag_cli_core::report::Colour::Never);
			assert!(
				!rendered.contains("--while-driving"),
				"must not suggest --while-driving when road speed is unknown:\n{rendered}"
			);
		}
	}

	#[tokio::test]
	async fn identification_halts_when_unit_goes_silent_on_mode_09_reads() {
		let mut script = ident_block_script();
		for (pid, _) in vag_data_labels::obd::VEHICLE_INFO {
			script.push((rdbi_req(vag_data_labels::obd::did_for_info_pid(*pid)), rdbi_silence()));
		}
		let link = ScriptedLink(vag_uds_transport::MockAsyncTransport::new(script));
		let err = identification(async || Ok(link), "01", false)
			.await
			.expect_err("silence across Mode-09 reads must halt identification");
		assert!(err.to_string().contains("the read was stopped"), "{err}");
	}

	#[tokio::test]
	async fn identification_halts_when_final_confirm_witness_fails() {
		let mut script = ident_block_script();
		for (pid, _) in vag_data_labels::obd::VEHICLE_INFO {
			script.push((rdbi_req(vag_data_labels::obd::did_for_info_pid(*pid)), rdbi_refused()));
		}
		// Final `guard.confirm` re-read of 0xF187 after Mode-09 reads fails.
		script.push((rdbi_req(0xF187), rdbi_silence()));
		let link = ScriptedLink(vag_uds_transport::MockAsyncTransport::new(script));
		let err = identification(async || Ok(link), "01", false)
			.await
			.expect_err("failed final witness confirmation must halt identification");
		assert!(err.to_string().contains("the read was stopped"), "{err}");
	}
}
