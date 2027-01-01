//! Offline single-source per-car diagnostic profile compilation (`.vagprofile`).
//!
//! Compiles one recorded car's ECU inventory (`units.json`), all resolved
//! measurement channels and scaling formulas, ODX-scoped DTC fault dictionary
//! from the single active source (ODIS or VCDS — never mixed), and optional
//! `dash.toml` pages/alarms into a gzip-compressed JSON [`CarProfile`] bundle
//! with a SHA-256 digest and atomic disk persistence.

use std::collections::{BTreeMap, BTreeSet};
use std::io::IsTerminal as _;
use std::path::{Path, PathBuf};
use std::sync::Arc;

use anyhow::Result;

mod qr;
mod serve;
use vag_cli_core::config::Language;
use vag_cli_core::dash::{self, AlarmRule, Page, Plan, Standstill};
use vag_cli_core::marks::facts;
use vag_cli_core::plan::UnitIdentity;
use vag_cli_core::project::Stores;
use vag_cli_core::report::Advice as _;
use vag_cli_core::source::{Run, Source};
use vag_cli_core::unit_names::UnitNames;
use vag_data_labels::catalog::{CatalogStore, MeasurementDef, Scaling};
use vag_data_labels::measure::RawForm;
use vag_data_profile::{
	CarProfile, ChannelProfile, DashAlarm, DashAlarmRule, DashBound, DashChannel, DashPage, DashProfile, DashStandstill, DashStopwatch, DashStrip,
	DtcEntry, ProfileLevel, ProfileScaling, ProfileSource, SCHEMA_VERSION, SourceKind, UnitProfile,
};
use vag_uds_client::address::UnitAddress;

/// Options for `vagcan export-profile`.
#[derive(Debug, Clone)]
pub struct Options {
	pub vin: Option<String>,
	pub out: Option<PathBuf>,
	pub qr: bool,
	pub host: Option<String>,
	pub port: Option<u16>,
}

/// Execute `vagcan export-profile`: compile the active single-source `.vagprofile`, optionally
/// write it atomically to disk, and optionally serve it over LAN HTTP with a terminal QR code
/// until Ctrl-C (`SIGINT`).
pub async fn run(opts: Options) -> Result<()> {
	// Validate `--host` eagerly before opening label caches so typos fail fast.
	let host = if opts.qr {
		Some(serve::resolve_host(opts.host.as_deref())?)
	} else {
		None
	};

	let compiled = compile(opts.vin.as_deref()).await?;

	for note in &compiled.notes {
		vag_cli_core::note!("{note}");
	}
	for warning in &compiled.warnings {
		vag_cli_core::say!("{warning}");
	}

	let written = if let Some(out) = opts.out {
		write_bundle(&out, &compiled.gzip_bytes)?;
		Some(out)
	} else if !opts.qr {
		let path = default_output_path(&compiled.profile.vin)?;
		write_bundle(&path, &compiled.gzip_bytes)?;
		Some(path)
	} else {
		None
	};

	if let Some(host) = host {
		let (handle, task, _shutdown) = serve::start(
			compiled.profile.vin.clone(),
			Arc::new(compiled.gzip_bytes.clone()),
			compiled.sha256.clone(),
			host,
			opts.port.unwrap_or(0),
		)
		.await?;
		let ansi = vag_cli_core::report::Colour::for_stderr() == vag_cli_core::report::Colour::Always;
		if std::io::stdout().is_terminal() && std::io::stderr().is_terminal() {
			let (side, footer) = qr_side_metadata(&compiled, written.as_deref());
			let card = qr::render_qr_card(&handle.url, &side, &footer, ansi)?;
			vag_cli_core::say!("{card}");
		} else {
			vag_cli_core::out!("{}", render_card(&compiled, written.as_deref(), Some(&handle.url)));
			let qr_text = qr::render_qr(&handle.url, ansi)?;
			vag_cli_core::say!("\n{qr_text}\nScan on phone (same Wi-Fi); Ctrl-C ends it");
			vag_cli_core::say!(
				"listening on {}; pass --host <IP> if your phone cannot reach {}",
				handle.bind_addr,
				handle.advertised_host
			);
		}
		let _ = task.await;
		return Ok(());
	}

	vag_cli_core::out!("{}", render_card(&compiled, written.as_deref(), None));
	Ok(())
}

/// The compiled in-memory `.vagprofile` bundle ready to write to disk or serve over HTTP.
#[derive(Debug, Clone)]
pub struct Compiled {
	pub profile: CarProfile,
	pub gzip_bytes: Vec<u8>,
	pub sha256: String,
	pub warnings: Vec<String>,
	pub notes: Vec<String>,
}

/// Resolve a VIN (explicit or sole recorded car) and load its `units.json` inventory.
pub fn resolve_car(vin: Option<&str>) -> Result<(String, Vec<UnitIdentity>)> {
	resolve_car_in(&vag_cli_core::datadir::cars_dir()?, vin)
}

fn resolve_car_in(cars_dir: &Path, vin: Option<&str>) -> Result<(String, Vec<UnitIdentity>)> {
	match vin {
		Some(v) => {
			// Validate VIN through `datadir::units_record` (enforces ISO 3779 alphanumeric
			// folder name and rejects `/`, `\`, `..` traversal).
			let validated = vag_cli_core::datadir::units_record(v)?;
			let folder = validated
				.parent()
				.and_then(|p| p.file_name())
				.ok_or_else(|| anyhow::anyhow!("invalid VIN {v:?}"))?;
			let record = cars_dir.join(folder).join(vag_cli_core::datadir::UNITS_FILE);
			let units = vag_cli_core::units::read_record(&record)?.ok_or_else(|| dash::no_record(v, &record))?;
			Ok((folder.to_string_lossy().into_owned(), units))
		}
		None => {
			let mut cars = vag_cli_core::units::recorded_cars_in(cars_dir)?;
			cars.sort_by(|a, b| a.vin.cmp(&b.vin));
			match cars.len() {
				0 => Err(
					anyhow::anyhow!("no recorded cars under {}", vag_cli_core::datadir::tilde(cars_dir))
						.help("connect to the car and run `vagcan units --identify` or `vagcan watch` once"),
				),
				1 => {
					let car = cars.remove(0);
					Ok((car.vin, car.units))
				}
				_ => {
					let vins: Vec<&str> = cars.iter().map(|c| c.vin.as_str()).collect();
					Err(anyhow::anyhow!("several cars are recorded: {}", vins.join(", ")).help("name one: `vagcan export-profile <VIN>`"))
				}
			}
		}
	}
}

/// Default output path for a car's profile bundle: `~/.vagcan/cars/<VIN>/profile.vagprofile`.
pub fn default_output_path(vin: &str) -> Result<PathBuf> {
	Ok(vag_cli_core::datadir::car_dir(vin)?.join("profile.vagprofile"))
}

/// Compile a single-source `.vagprofile` bundle for `vin` (or the sole recorded car).
pub async fn compile(vin: Option<&str>) -> Result<Compiled> {
	let (vin, units) = resolve_car(vin)?;
	let stores = vag_cli_core::project::stores()?;
	let run = vag_cli_core::source::run(&stores)?.ok_or_else(|| vag_cli_core::missing::NoLabelData::new("nothing has been set up").into_error())?;
	if run.source == Source::Vcds {
		vag_cli_core::registry::ensure_async(units.clone()).await;
	}
	let dash_path = vag_cli_core::datadir::dash_dir(&vin)?.join("dash.toml");
	let rod_pool = vag_cli_core::project::rod_pool()?;
	let language = vag_cli_core::config::language(&vag_cli_core::config::load());
	let exported_at = chrono::Utc::now().to_rfc3339_opts(chrono::SecondsFormat::Secs, true);
	tokio::task::spawn_blocking(move || compile_with(&stores, &run, &vin, &units, Some(&dash_path), &rod_pool, language, exported_at)).await?
}

/// Write `.vagprofile` bytes atomically via [`vag_cli_core::datadir::replace_file`].
pub fn write_bundle(path: &Path, gzip_bytes: &[u8]) -> Result<()> {
	vag_cli_core::datadir::replace_file(path, gzip_bytes)
}

fn qr_side_metadata(compiled: &Compiled, written: Option<&Path>) -> (Vec<qr::SideLine>, Vec<String>) {
	let profile = &compiled.profile;
	let count = |n: usize, what: &str| format!("{n} {}", crate::render::plural(n, what));
	let source_label = match (&profile.source.kind, &profile.source.project) {
		(SourceKind::Odis, Some(project)) => format!("ODIS {project}"),
		(SourceKind::Odis, None) => "ODIS".to_string(),
		(SourceKind::Vcds, _) => "VCDS".to_string(),
	};
	let total_channels: usize = profile.units.iter().map(|u| u.channels.len()).sum();
	let total_dtcs: usize = profile.units.iter().map(|u| u.dtcs.len()).sum();
	let dash_summary = match &profile.dash {
		Some(d) => count(d.pages.len(), "dash page"),
		None => "no dash.toml".to_string(),
	};

	let side = vec![
		qr::SideLine::Bold(profile.vin.clone()),
		qr::SideLine::Muted(facts([source_label, format!("schema v{}", profile.schema_version)])),
		qr::SideLine::Blank,
		qr::SideLine::Muted(facts([count(profile.units.len(), "unit"), count(total_channels, "channel")])),
		qr::SideLine::Muted(facts([count(total_dtcs, "fault text"), dash_summary])),
		qr::SideLine::Blank,
		qr::SideLine::Muted("Scan on phone (same Wi-Fi)".to_string()),
		qr::SideLine::Muted("Ctrl-C ends it".to_string()),
		qr::SideLine::Muted("--host <IP> if unreachable".to_string()),
	];

	let mut footer = Vec::new();
	if let Some(path) = written {
		let size = compiled.gzip_bytes.len();
		footer.push(format!(
			"written {} ({} {})",
			vag_cli_core::datadir::tilde(path),
			size,
			crate::render::plural(size, "byte")
		));
	}
	(side, footer)
}

/// Render the `gh pr view`-style stdout summary card for an exported profile.
pub fn render_card(compiled: &Compiled, written: Option<&Path>, url: Option<&str>) -> String {
	let profile = &compiled.profile;
	let count = |n: usize, what: &str| format!("{n} {}", crate::render::plural(n, what));
	let source_label = match (&profile.source.kind, &profile.source.project) {
		(SourceKind::Odis, Some(project)) => format!("ODIS {project}"),
		(SourceKind::Odis, None) => "ODIS".to_string(),
		(SourceKind::Vcds, _) => "VCDS".to_string(),
	};
	let total_channels: usize = profile.units.iter().map(|u| u.channels.len()).sum();
	let total_dtcs: usize = profile.units.iter().map(|u| u.dtcs.len()).sum();
	let dash_summary = match &profile.dash {
		Some(d) => count(d.pages.len(), "dash page"),
		None => "no dash.toml".to_string(),
	};
	let mut out = format!(
		"{}\n{}\nsha256    {}\n",
		facts([profile.vin.clone(), source_label, format!("schema v{}", profile.schema_version),]),
		facts([
			count(profile.units.len(), "unit"),
			count(total_channels, "channel"),
			count(total_dtcs, "fault text"),
			dash_summary,
		]),
		compiled.sha256
	);
	if let Some(path) = written {
		let size = compiled.gzip_bytes.len();
		out.push('\n');
		out.push_str(&vag_cli_core::table::section(
			"WRITTEN",
			[format!(
				"{} ({} {})",
				vag_cli_core::datadir::tilde(path),
				size,
				crate::render::plural(size, "byte")
			)],
		));
	}
	if let Some(url) = url {
		out.push('\n');
		let no_color = std::env::var_os("NO_COLOR").is_some_and(|v| !v.is_empty());
		let styled_url = if std::io::stdout().is_terminal() && !no_color {
			format!("\x1b[1;4;96m{url}\x1b[0m")
		} else {
			url.to_string()
		};
		out.push_str(&vag_cli_core::table::section("URL", [styled_url]));
	}
	out
}

fn raw_form_geometry(form: &RawForm) -> (u32, u8, bool, bool) {
	match *form {
		RawForm::U8First => (0, 8, false, true),
		RawForm::U8Second => (8, 8, false, true),
		RawForm::U16Be => (0, 16, false, true),
		RawForm::U16Le => (0, 16, false, false),
		RawForm::I16Be => (0, 16, true, true),
		RawForm::U24Be => (0, 24, false, true),
		RawForm::U32Be => (0, 32, false, true),
		RawForm::Int {
			byte_offset,
			byte_length,
			signed,
			big_endian,
		} => (u32::from(byte_offset) * 8, byte_length.saturating_mul(8), signed, big_endian),
		RawForm::Bits {
			bit_offset,
			bit_length,
			signed,
		} => (bit_offset, bit_length, signed, true),
	}
}

fn channel_from_def(did: u16, def: &MeasurementDef, named: Option<&str>, text_id: Option<String>, proven: bool) -> ChannelProfile {
	let (bit_offset, bit_length, signed, big_endian) = raw_form_geometry(&def.raw_form);
	let (name, raw_name) = match named {
		Some(label) if label != def.name.as_ref() => (label.to_string(), def.name.as_ref().to_string()),
		Some(label) => (label.to_string(), String::new()),
		None => (def.name.as_ref().to_string(), String::new()),
	};
	let scaling = match &def.scaling {
		Scaling::Linear(s) => ProfileScaling::Linear {
			factor: s.factor,
			offset: s.offset,
		},
		Scaling::Enum { levels } => ProfileScaling::Enum {
			levels: levels
				.iter()
				.map(|l| ProfileLevel {
					lower: l.lower(),
					upper: l.upper(),
					name: l.name().to_string(),
				})
				.collect(),
		},
		Scaling::Anchor { raw, value } => ProfileScaling::Anchor { raw: *raw, value: *value },
	};
	ChannelProfile {
		did,
		bit_offset,
		bit_length,
		signed,
		big_endian,
		name,
		raw_name,
		unit: def.unit.as_ref().to_string(),
		text_id,
		proven,
		scaling,
	}
}

fn dash_profile_from_plan(plan: &Plan) -> DashProfile {
	DashProfile {
		language: plan.language.clone(),
		channels: plan
			.channels
			.iter()
			.map(|c| DashChannel {
				unit: c.unit,
				did: c.did,
				bit_offset: c.bit_offset,
				bit_length: u8::try_from(c.bit_length).unwrap_or(0),
				signed: c.signed,
				big_endian: c.big_endian,
				factor: c.factor,
				offset: c.offset,
				decimals: c.decimals,
				unit_text: c.unit_text.clone(),
				label: c.label.clone(),
				proven: c.proven,
				hz: c.hz,
				source: c.source.clone(),
				setpoint: c.setpoint,
				zero_at_rest: c.zero_at_rest,
			})
			.collect(),
		pages: plan
			.pages
			.iter()
			.map(|p| match p {
				Page::Chart {
					title,
					channel,
					min,
					max,
					volts,
				} => DashPage::Chart {
					title: title.clone(),
					channel: *channel,
					min: *min,
					max: *max,
					volts: *volts,
				},
				Page::Values { title, cells, volts } => DashPage::Values {
					title: title.clone(),
					cells: cells.clone(),
					volts: *volts,
				},
			})
			.collect(),
		alarms: plan
			.alarms
			.iter()
			.map(|a| DashAlarm {
				channel: a.channel,
				page: a.page,
				rule: match &a.rule {
					AlarmRule::Bounds { max, min } => DashAlarmRule::Bounds {
						max: max.map(|b| DashBound { at: b.at, off: b.off }),
						min: min.map(|b| DashBound { at: b.at, off: b.off }),
					},
					AlarmRule::Drift {
						specified,
						percent,
						off_percent,
						hold_ms,
						min_setpoint,
					} => DashAlarmRule::Drift {
						specified: *specified,
						percent: *percent,
						off_percent: *off_percent,
						hold_ms: *hold_ms,
						min_setpoint: *min_setpoint,
					},
				},
			})
			.collect(),
		stopwatch: plan.stopwatch.as_ref().map(|s| DashStopwatch {
			speed: s.speed,
			km_h_per_unit: s.km_h_per_unit,
			marks: s.marks.clone(),
		}),
		strip: plan.strip.map(|s| DashStrip { volts: s.volts }),
		standstill: plan.standstill.map(|s| match s {
			Standstill::Speed { channel } => DashStandstill::Speed { channel },
		}),
	}
}

#[allow(clippy::too_many_arguments)]
fn compile_with(
	stores: &Stores,
	run: &Run,
	vin: &str,
	units: &[UnitIdentity],
	dash_path: Option<&Path>,
	rod_pool: &Path,
	language: Language,
	exported_at: String,
) -> Result<Compiled> {
	let mut sorted_units = units.to_vec();
	sorted_units.sort_by_key(|u| u.request);

	let unit_names = UnitNames::of_run(Some(run.clone()));
	unit_names.install(&[vag_cli_core::units::Recorded {
		vin: vin.to_string(),
		units: sorted_units.clone(),
	}]);

	let extracted = vag_cli_core::extracted::open_run(run).for_car(Some(vin));
	let catalog_store = CatalogStore::open(stores.measurements_dir());
	let recorded_requests: BTreeSet<u16> = sorted_units.iter().map(|u| u.request).collect();
	let all_channels = vag_cli_core::plan::available(&catalog_store, &extracted, &sorted_units);

	let mut channels_by_request: BTreeMap<u16, Vec<ChannelProfile>> = BTreeMap::new();
	for ch in all_channels {
		if !recorded_requests.contains(&ch.request) {
			continue;
		}
		let Some(def) = &ch.def else { continue };
		channels_by_request
			.entry(ch.request)
			.or_default()
			.push(channel_from_def(ch.did, def, ch.named.as_deref(), ch.text_id, ch.proven));
	}
	for list in channels_by_request.values_mut() {
		list.sort_by_key(|c| (c.did, c.bit_offset));
	}

	let mut warnings = Vec::new();
	let mut notes = Vec::new();
	let mut dtcs_by_request: BTreeMap<u16, BTreeMap<String, DtcEntry>> = BTreeMap::new();
	let fault_language: Option<String>;

	match run.source {
		Source::Odis => {
			let mut odis = crate::odisfaults::OdisFaults::open_run(run);
			fault_language = odis.as_ref().and_then(crate::odisfaults::OdisFaults::effective_language);
			if let Some(note) = odis.as_ref().and_then(crate::odisfaults::OdisFaults::choice_note) {
				notes.push(note);
			}
			for unit in &sorted_units {
				let Some(odx) = unit.odx_name.as_deref() else { continue };
				let Some(odis_ref) = odis.as_mut() else { continue };
				let texts = odis_ref.unit(odx, unit.odx_version.as_deref().unwrap_or(""));
				let mut map = BTreeMap::new();
				for (code, naming) in odis_ref.all_named(&texts) {
					map.insert(
						format!("{code:06X}"),
						DtcEntry {
							code,
							display_code: naming.display_code,
							text: naming.text.map(|t| t.replace('\n', " / ")),
							level: (naming.level > 0).then_some(naming.level),
							settled: naming.confirmed && !naming.disagrees,
						},
					);
				}
				dtcs_by_request.insert(unit.request, map);
			}
		}
		Source::Vcds => {
			fault_language = crate::odisfaults::VcdsBuild::of(rod_pool)
				.language
				.map(|l| crate::config::short_language(&l));
			if !crate::faultnames::has_fault_labels(rod_pool) {
				notes.push("VCDS installation has no fault text — exported without DTC descriptions".to_string());
			} else {
				match crate::faultnames::Namer::open(rod_pool, &run.store.rod_keys()) {
					Ok(mut namer) => {
						if let Some(note) = namer.redirect_note() {
							notes.push(note.to_string());
						}
						for unit in &sorted_units {
							let Some(odx) = unit.odx_name.as_deref() else { continue };
							let lookup = namer.unit(odx, unit.odx_version.as_deref().unwrap_or(""));
							if let Some(note) = crate::faultnames::unit_note(&lookup, "codes only") {
								notes.push(note);
							}
							if let vag_data_labels::dtc::UnitLookup::Found {
								catalogue, sealed_before, ..
							} = lookup
							{
								let mut map = BTreeMap::new();
								for code in catalogue.codes() {
									let bytes = [(code >> 16) as u8, (code >> 8) as u8, code as u8];
									if let crate::faultnames::Naming::Named { text, sae, failure_type } = namer.name(&catalogue, bytes) {
										let display_code = match (sae, failure_type) {
											(Some(sae), Some(ftb)) => Some(format!("{sae}{ftb:02X}")),
											(Some(sae), None) => Some(sae),
											_ => None,
										};
										map.insert(
											format!("{code:06X}"),
											DtcEntry {
												code,
												display_code,
												text: Some(text.replace('\n', " / ")),
												level: None,
												settled: sealed_before.is_none(),
											},
										);
									}
								}
								dtcs_by_request.insert(unit.request, map);
							}
						}
					}
					Err(e) => {
						warnings.push(format!("warning: skipped VCDS fault text: {e:#}"));
					}
				}
			}
		}
	}

	let unit_profiles: Vec<UnitProfile> = sorted_units
		.iter()
		.map(|unit| {
			let response_id = UnitAddress::from_request(unit.request)
				.map(|a| a.response)
				.unwrap_or_else(|| unit.request.wrapping_add(8));
			let named = unit_names.of(unit);
			UnitProfile {
				request_id: unit.request,
				response_id,
				number: named.as_ref().and_then(|n| n.number),
				name: named.and_then(|n| n.name),
				part_number: unit.part_number.clone(),
				odx_name: unit.odx_name.clone(),
				odx_version: unit.odx_version.clone(),
				component: unit.component.clone(),
				channels: channels_by_request.remove(&unit.request).unwrap_or_default(),
				dtcs: dtcs_by_request.remove(&unit.request).unwrap_or_default(),
			}
		})
		.collect();

	let dash = match dash_path.filter(|p| p.is_file()) {
		None => None,
		Some(path) => {
			let resolved = (|| -> Result<DashProfile, String> {
				let text = std::fs::read_to_string(path).map_err(|e| e.to_string())?;
				let input = dash::parse_input(&text).map_err(|e| e.to_string())?;
				if !input.vin.eq_ignore_ascii_case(vin) {
					return Err(format!("dash.toml VIN {:?} does not match {vin}", input.vin));
				}
				let built = dash::build(&input, &catalog_store, &extracted, &sorted_units, language).map_err(|e| e.to_string())?;
				Ok(dash_profile_from_plan(&built.plan))
			})();
			match resolved {
				Ok(profile) => Some(profile),
				Err(why) => {
					warnings.push(format!("warning: skipped {}: {why}", vag_cli_core::datadir::tilde(path)));
					None
				}
			}
		}
	};

	let source = ProfileSource {
		kind: match run.source {
			Source::Odis => SourceKind::Odis,
			Source::Vcds => SourceKind::Vcds,
		},
		project: (run.source == Source::Odis).then(|| run.store.id.clone()),
		fault_language,
	};

	let profile = CarProfile {
		schema_version: SCHEMA_VERSION,
		vin: vin.to_string(),
		exported_at,
		source,
		language: language.code().to_string(),
		units: unit_profiles,
		dash,
	};
	let (gzip_bytes, sha256) = vag_data_profile::encode_bundle(&profile)?;
	Ok(Compiled {
		profile,
		gzip_bytes,
		sha256,
		warnings,
		notes,
	})
}

#[cfg(test)]
mod tests {
	use std::borrow::Cow;

	use super::*;
	use vag_cli_core::config::Language;
	use vag_cli_core::project::{Project, Stores};
	use vag_cli_core::source::{Run, Source};
	use vag_data_labels::catalog::{Level, MeasurementCatalog, MeasurementDef, ReadId, Scaling};
	use vag_data_labels::measure::{LinearScale, RawForm};
	use vag_data_labels::odis::{Fault, Reading, UnitName};
	use vag_data_profile::{DecodedValue, SCHEMA_VERSION, SourceKind, decode_bundle, decode_channel, verify_sha256};

	/// Local test-only TEA-CBC encryptor (inverse of `vag_data_labels::tea::tea_cbc_decrypt`)
	/// for synthesizing genuine VCDS `.rod` and `Codes.dat` fixtures.
	fn tea_cbc_encrypt(plain: &[u8], iv: [u8; 8]) -> Vec<u8> {
		const KEY_ROD: [u32; 4] = [0x029b_76a4, 0xcb6d_b50a, 0x7139_5d29, 0x0dbc_09c2];
		const DELTA: u32 = 0x9E37_79B9;
		assert_eq!(plain.len() % 8, 0);
		let mut out = Vec::with_capacity(plain.len());
		let mut prev = iv;
		for block in plain.chunks_exact(8) {
			let mut xored = [0u8; 8];
			for i in 0..8 {
				xored[i] = block[i] ^ prev[i];
			}
			let mut v0 = u32::from_le_bytes(xored[0..4].try_into().unwrap());
			let mut v1 = u32::from_le_bytes(xored[4..8].try_into().unwrap());
			let mut s = 0u32;
			for _ in 0..32 {
				s = s.wrapping_add(DELTA);
				v0 = v0.wrapping_add((v1 << 4).wrapping_add(KEY_ROD[0]) ^ v1.wrapping_add(s) ^ (v1 >> 5).wrapping_add(KEY_ROD[1]));
				v1 = v1.wrapping_add((v0 << 4).wrapping_add(KEY_ROD[2]) ^ v0.wrapping_add(s) ^ (v0 >> 5).wrapping_add(KEY_ROD[3]));
			}
			let mut cipher = [0u8; 8];
			cipher[0..4].copy_from_slice(&v0.to_le_bytes());
			cipher[4..8].copy_from_slice(&v1.to_le_bytes());
			out.extend_from_slice(&cipher);
			prev = cipher;
		}
		out
	}

	/// Build a synthetic zlib-compressed `[DTC]` `.rod` file keyed by `iv3to8` stored in `IvCache`.
	fn synth_dtc_rod(plain: &[u8], iv3to8: [u8; 5]) -> Vec<u8> {
		// Precomputed `rod_block0_iv(b"DTC")[0..3]` for tag "DTC".
		let mut iv = [0xC9, 0x3C, 0xEC, 0, 0, 0, 0, 0];
		iv[3..8].copy_from_slice(&iv3to8);
		// Minimal RFC 1950 + RFC 1951 stored-block zlib stream (with 0x78 0xDA header).
		let len = u16::try_from(plain.len()).unwrap();
		let (mut s1, mut s2) = (1u32, 0u32);
		for &b in plain {
			s1 = (s1 + u32::from(b)) % 65_521;
			s2 = (s2 + s1) % 65_521;
		}
		let adler = (s2 << 16) | s1;
		let mut body = Vec::with_capacity(plain.len() + 11);
		body.extend_from_slice(&[0x78, 0xDA, 0x01]);
		body.extend_from_slice(&len.to_le_bytes());
		body.extend_from_slice(&(!len).to_le_bytes());
		body.extend_from_slice(plain);
		body.extend_from_slice(&adler.to_be_bytes());
		while body.len() % 8 != 0 {
			body.push(0);
		}
		let cipher = tea_cbc_encrypt(&body, iv);
		let read1 = cipher.len() as u32;
		let mut out = b"[DTC]\r\n".to_vec();
		out.extend_from_slice(&read1.to_be_bytes()[1..]);
		out.extend_from_slice(&(plain.len() as u32).to_be_bytes()[1..]);
		out.extend_from_slice(&cipher);
		out.extend_from_slice(b"\r\n[/DTC]\r\n");
		out
	}

	/// Build one `Codes.dat` record (file_constant = 0).
	fn synth_codes_record(key: u32, text: &str) -> Vec<u8> {
		let bytes = text.as_bytes();
		let mut padded = bytes.to_vec();
		padded.resize(bytes.len().div_ceil(8) * 8, 0);
		let cipher = tea_cbc_encrypt(&padded, vag_data_labels::codes::block0_iv(key, 0));
		let mut out = format!("{key:08} ").into_bytes();
		out.push(cipher.len() as u8);
		out.push(bytes.len() as u8);
		out.extend_from_slice(&cipher);
		out.extend_from_slice(b"\r\n");
		out
	}

	fn linear_reading(did: u16, name: &str, text_id: &str, factor: f64, offset: f64, unit: &str) -> Reading {
		Reading {
			did,
			name: name.to_string(),
			unit: Some(unit.to_string()),
			bit_offset: 0,
			bit_length: 16,
			signed: false,
			big_endian: true,
			scaling: Scaling::Linear(LinearScale { factor, offset }),
			text_id: Some(text_id.to_string()),
		}
	}

	fn synth_units() -> Vec<UnitIdentity> {
		vec![UnitIdentity {
			request: 0x7E0,
			part_number: Some("000906001A".to_string()),
			odx_name: Some("EV_SynthEngine".to_string()),
			odx_version: Some("001001".to_string()),
			component: Some("SYNTH ENG".to_string()),
		}]
	}

	#[test]
	fn cross_parity_all_raw_forms_and_scalings_match_vag_data_labels() {
		let forms = [
			RawForm::U8First,
			RawForm::U8Second,
			RawForm::U16Be,
			RawForm::U16Le,
			RawForm::I16Be,
			RawForm::U24Be,
			RawForm::U32Be,
			RawForm::Int {
				byte_offset: 2,
				byte_length: 2,
				signed: true,
				big_endian: false,
			},
			RawForm::Int {
				byte_offset: 0,
				byte_length: 4,
				signed: false,
				big_endian: false,
			},
			RawForm::Bits {
				bit_offset: 13,
				bit_length: 3,
				signed: true,
			},
			RawForm::Bits {
				bit_offset: 9,
				bit_length: 1,
				signed: true,
			},
		];
		let payloads: &[&[u8]] = &[
			&[0x00, 0x00, 0x00, 0x00],
			&[0x57, 0xE9, 0x30, 0xFF],
			&[0xFF, 0xFE, 0x00, 0x80],
			&[0x80, 0x00, 0x00, 0x00],
			&[0x00, 0xA6, 0x7F, 0xFF],
			&[0x01],
		];

		for form in forms {
			let (bit_offset, bit_length, signed, big_endian) = super::raw_form_geometry(&form);
			let linear_def = MeasurementDef {
				name: Cow::Borrowed("Lin"),
				unit: Cow::Borrowed(""),
				address: ReadId::Uds(0x1000),
				raw_form: form,
				scaling: Scaling::Linear(LinearScale { factor: 0.25, offset: -10.0 }),
			};
			let linear_ch = super::channel_from_def(0x1000, &linear_def, None, None, false);

			let enum_def = MeasurementDef {
				name: Cow::Borrowed("En"),
				unit: Cow::Borrowed(""),
				address: ReadId::Uds(0x1001),
				raw_form: form,
				scaling: Scaling::Enum {
					levels: vec![
						Level::range(i32::MIN, 0, "neg_or_zero"),
						Level::point(-2, "minus_two"),
						Level::range(1, 100, "small"),
						Level::range(1000, i32::MAX, "huge"),
					],
				},
			};
			let enum_ch = super::channel_from_def(0x1001, &enum_def, None, None, false);

			let anchor_def = MeasurementDef {
				name: Cow::Borrowed("Anc"),
				unit: Cow::Borrowed(""),
				address: ReadId::Uds(0x1002),
				raw_form: form,
				scaling: Scaling::Anchor { raw: 0x57E9, value: 12.5 },
			};
			let anchor_ch = super::channel_from_def(0x1002, &anchor_def, None, None, false);

			for payload in payloads {
				assert_eq!(
					vag_data_profile::extract_raw(payload, bit_offset, bit_length, signed, big_endian),
					form.read(payload),
					"raw mismatch for {form:?} on {payload:02X?}"
				);
				assert_eq!(
					decode_channel(&linear_ch, payload),
					linear_def.interpret(payload).map(DecodedValue::Number),
					"linear mismatch for {form:?} on {payload:02X?}"
				);
				assert_eq!(
					decode_channel(&enum_ch, payload),
					enum_def.describe(payload).map(DecodedValue::State),
					"enum mismatch for {form:?} on {payload:02X?}"
				);
				assert_eq!(
					decode_channel(&anchor_ch, payload),
					anchor_def.interpret(payload).map(DecodedValue::Number),
					"anchor mismatch for {form:?} on {payload:02X?}"
				);
			}
		}
	}

	#[test]
	fn odis_only_compilation_extracts_channels_dtcs_dash_and_writes_atomically() {
		let dir = tempfile::tempdir().unwrap();
		let odis_dir = dir.path().join("data/SYNTH1");
		let vcds_dir = dir.path().join("vcds");
		std::fs::create_dir_all(odis_dir.join("measurements")).unwrap();
		std::fs::create_dir_all(&vcds_dir).unwrap();

		let cache = odis_dir.join("cache.sqlite");
		let odis_reading = linear_reading(0x2001, "Coolant_temp", "IDE00025", 0.75, -48.0, "°C");
		vag_data_db::put_all_readings(&cache, "/odis/SYNTH1", [("EV_SynthEngine_001", &[odis_reading][..])]).unwrap();
		vag_data_db::put_unit_names(
			&cache,
			"/odis/SYNTH1",
			&[UnitName {
				variant: "EV_SynthEngine_001".to_string(),
				base_variant: "BV_SynthEngine".to_string(),
				link: "LL_SynthEngine".to_string(),
				address: Some(0x01),
				name: Some("Engine".to_string()),
			}],
		)
		.unwrap();
		let fault = Fault {
			dop: "DTCDOP_VAGUDS".to_string(),
			code: 0x000129,
			display_code: Some("P000129".to_string()),
			text: Some("Synthetic line 1\nline 2".to_string()),
			text_id: None,
			short_name: None,
			level: 2,
			temporary: false,
		};
		vag_data_db::put_all_faults(&cache, "/odis/SYNTH1", [("EV_SynthEngine_001", &[fault][..])]).unwrap();
		vag_data_db::record_language(&cache, vag_data_db::ODIS, "/odis/SYNTH1", "eng").unwrap();

		// Proven measurement overrides extracted row for 0x2001
		let proven_catalog = MeasurementCatalog::new(vec![MeasurementDef {
			name: Cow::Borrowed("Proven coolant"),
			unit: Cow::Borrowed("°C"),
			address: ReadId::Uds(0x2001),
			raw_form: RawForm::U16Be,
			scaling: Scaling::Linear(LinearScale { factor: 0.1, offset: -40.0 }),
		}]);
		std::fs::write(odis_dir.join("measurements/000906001A.json"), proven_catalog.to_json().unwrap()).unwrap();

		// Optional dash.toml referencing ODIS channel
		let vin = "TMBZZZ00000000001";
		let dash_path = dir.path().join("dash/dash.toml");
		std::fs::create_dir_all(dash_path.parent().unwrap()).unwrap();
		std::fs::write(
			&dash_path,
			format!("vin = \"{vin}\"\n\n[[channel]]\nref = \"01:2001\"\n\n[[page]]\nkind = \"values\"\ncells = [\"01:2001\"]\n"),
		)
		.unwrap();

		let stores = Stores {
			project: Some(Project {
				id: "SYNTH1".to_string(),
				dir: odis_dir,
			}),
			vcds: Project {
				id: "VCDS".to_string(),
				dir: vcds_dir,
			},
		};
		let run = Run::of(&stores, Source::Odis).unwrap();
		let compiled = super::compile_with(
			&stores,
			&run,
			vin,
			&synth_units(),
			Some(&dash_path),
			&dir.path().join("rod"),
			Language::En,
			"2026-12-31T13:30:00Z".to_string(),
		)
		.unwrap();

		assert_eq!(compiled.profile.schema_version, SCHEMA_VERSION);
		assert_eq!(compiled.profile.source.kind, SourceKind::Odis);
		assert_eq!(compiled.profile.source.project.as_deref(), Some("SYNTH1"));
		assert_eq!(compiled.profile.source.fault_language.as_deref(), Some("en"));
		assert_eq!(compiled.profile.units.len(), 1);

		let unit = &compiled.profile.units[0];
		assert_eq!(unit.request_id, 0x7E0);
		assert_eq!(unit.response_id, 0x7E8);
		assert_eq!(unit.number, Some(0x01));
		assert_eq!(unit.name.as_deref(), Some("Engine"));

		// Proven row overrides extracted at 0x2001
		let ch = unit.channels.iter().find(|c| c.did == 0x2001).expect("0x2001 present");
		assert!(ch.proven);
		assert_eq!(ch.name, "Proven coolant");
		assert_eq!(ch.scaling, vag_data_profile::ProfileScaling::Linear { factor: 0.1, offset: -40.0 });
		// OBD-II mirror present because 0x7E0 is in recorded units
		assert!(unit.channels.iter().any(|c| c.did == 0xF40D));

		// ODX-scoped DTC present with flattened text
		let dtc = compiled.profile.lookup_dtc(0x7E0, [0x00, 0x01, 0x29]).expect("DTC present");
		assert_eq!(dtc.display_code.as_deref(), Some("P000129"));
		assert_eq!(dtc.text.as_deref(), Some("Synthetic line 1 / line 2"));
		assert_eq!(dtc.level, Some(2));
		assert!(dtc.settled);

		// Dash resolved cleanly
		let dash = compiled.profile.dash.as_ref().expect("dash resolved");
		assert_eq!(dash.pages.len(), 1);
		assert_eq!(dash.channels.len(), 1);
		assert!(compiled.warnings.is_empty(), "warnings: {:?}", compiled.warnings);

		// Atomic write + round-trip verification
		let out_path = dir.path().join("out/profile.vagprofile");
		write_bundle(&out_path, &compiled.gzip_bytes).unwrap();
		let on_disk = std::fs::read(&out_path).unwrap();
		assert!(verify_sha256(&on_disk, &compiled.sha256));
		let decoded = decode_bundle(&on_disk, Some(&compiled.sha256)).unwrap();
		assert_eq!(decoded, compiled.profile);

		// Summary card contains key facts without literal glyphs
		let card = render_card(&compiled, Some(&out_path), None);
		assert!(card.contains(vin));
		assert!(card.contains("ODIS SYNTH1"));
		assert!(card.contains(&compiled.sha256));
		assert!(card.contains("WRITTEN"));
	}

	#[test]
	fn vcds_only_compilation_works_with_and_without_rod_fault_pool() {
		let dir = tempfile::tempdir().unwrap();
		let vcds_dir = dir.path().join("vcds");
		let labels_dir = dir.path().join("vcds-labels");
		std::fs::create_dir_all(&vcds_dir).unwrap();
		std::fs::create_dir_all(&labels_dir).unwrap();

		// Synthetic VCDS .lbl file so UnitNames::of resolves unit 01 Engine from F187
		std::fs::write(
			labels_dir.join("000-906-001-SYN.lbl"),
			";\n; 01 Engine (SYNTH)\n;\nREDIRECT,000-906-001-SYN.lbl,000-906-001-A\n",
		)
		.unwrap();
		let vcds_cache = vcds_dir.join("cache.sqlite");
		vag_data_db::build_db(&labels_dir, &vcds_cache).unwrap();
		let vcds_reading = linear_reading(0x1003, "VCDS_Boost", "IDE00191", 0.001, 0.0, "bar");
		vag_data_db::put_all_vcds_readings(&vcds_cache, &labels_dir.to_string_lossy(), [("EV_SynthEngine_001", &[vcds_reading][..])]).unwrap();

		// Non-0x7E0 unit to also prove OBD-II mirrors do not fabricate a phantom 0x7E0 unit
		let units = vec![UnitIdentity {
			request: 0x7E1,
			part_number: Some("000906001A".to_string()),
			odx_name: Some("EV_SynthEngine".to_string()),
			odx_version: Some("001001".to_string()),
			component: Some("SYNTH TCU".to_string()),
		}];

		let stores = Stores {
			project: None,
			vcds: Project {
				id: "VCDS".to_string(),
				dir: vcds_dir.clone(),
			},
		};
		let run = Run::of(&stores, Source::Vcds).unwrap();

		// Case A: no rod fault pool -> empty DTCs gracefully + note
		let empty_rod = dir.path().join("rod-empty");
		let compiled_no_rod = super::compile_with(
			&stores,
			&run,
			"TMBZZZ00000000002",
			&units,
			None,
			&empty_rod,
			Language::En,
			"2026-12-31T13:30:00Z".to_string(),
		)
		.unwrap();
		assert_eq!(compiled_no_rod.profile.source.kind, SourceKind::Vcds);
		assert_eq!(compiled_no_rod.profile.source.project, None);
		assert_eq!(compiled_no_rod.profile.units.len(), 1);
		assert_eq!(compiled_no_rod.profile.units[0].request_id, 0x7E1);
		assert_eq!(compiled_no_rod.profile.units[0].response_id, 0x7E9);
		assert!(compiled_no_rod.profile.units[0].channels.iter().any(|c| c.did == 0x1003));
		assert!(compiled_no_rod.profile.units[0].dtcs.is_empty());
		assert!(compiled_no_rod.notes.iter().any(|n| n.contains("no fault text")));

		// Case B: synthetic rod pool with RD.rod + EV_SynthEngine_001.rod + Codes.dat + rod-keys.json
		let rod_pool = dir.path().join("rod-full");
		let uds_ev = rod_pool.join("UDS_EV");
		std::fs::create_dir_all(&uds_ev).unwrap();
		let key = [1, 2, 3, 4, 5];
		// Registry row 1: table key 531 -> codes_key 120543 (C103F), failure_type 0x4B (from dtc.rs test vector)
		let rd_plain = b"000531,.-0238,3P,,,,,\r\n";
		std::fs::write(uds_ev.join("RD.rod"), synth_dtc_rod(rd_plain, key)).unwrap();
		std::fs::write(uds_ev.join("EV_SynthEngine_001.rod"), synth_dtc_rod(b"1,07\r\n", key)).unwrap();
		std::fs::write(rod_pool.join("Codes.dat"), synth_codes_record(120_543, "Synthetic VCDS Fault Text")).unwrap();
		let mut iv_cache = vag_data_labels::rod::IvCache::default();
		iv_cache.insert("RD.rod", "DTC", key);
		iv_cache.insert("EV_SynthEngine_001.rod", "DTC", key);
		iv_cache.save(&vcds_dir.join("rod-keys.json")).unwrap();

		let compiled_with_rod = super::compile_with(
			&stores,
			&run,
			"TMBZZZ00000000002",
			&units,
			None,
			&rod_pool,
			Language::En,
			"2026-12-31T13:30:00Z".to_string(),
		)
		.unwrap();
		let dtc = compiled_with_rod
			.profile
			.lookup_dtc(0x7E1, [0x00, 0x02, 0x13])
			.expect("VCDS DTC 531 (0x000213) resolved");
		assert_eq!(dtc.code, 531);
		assert_eq!(dtc.text.as_deref(), Some("Synthetic VCDS Fault Text"));
		assert_eq!(dtc.level, None);
		assert!(dtc.settled);
		assert!(dtc.display_code.as_deref().is_some_and(|c| c.ends_with("4B")));
	}

	#[test]
	fn two_source_isolation_keeps_odis_and_vcds_strictly_separate_and_skips_incompatible_dash() {
		let dir = tempfile::tempdir().unwrap();
		let odis_dir = dir.path().join("data/SYNTH1");
		let vcds_dir = dir.path().join("vcds");
		let labels_dir = dir.path().join("vcds-labels");
		std::fs::create_dir_all(&odis_dir).unwrap();
		std::fs::create_dir_all(&vcds_dir).unwrap();
		std::fs::create_dir_all(&labels_dir).unwrap();

		// ODIS holds DID 0x2001 only
		let odis_cache = odis_dir.join("cache.sqlite");
		let odis_reading = linear_reading(0x2001, "ODIS_Only", "IDE00001", 1.0, 0.0, "u");
		vag_data_db::put_all_readings(&odis_cache, "/odis/SYNTH1", [("EV_SynthEngine_001", &[odis_reading][..])]).unwrap();

		// VCDS holds DID 0x1003 only
		std::fs::write(labels_dir.join("000-906-001-SYN.lbl"), "; 01 Engine\n").unwrap();
		let vcds_cache = vcds_dir.join("cache.sqlite");
		vag_data_db::build_db(&labels_dir, &vcds_cache).unwrap();
		let vcds_reading = linear_reading(0x1003, "VCDS_Only", "IDE00002", 1.0, 0.0, "u");
		vag_data_db::put_all_vcds_readings(&vcds_cache, &labels_dir.to_string_lossy(), [("EV_SynthEngine_001", &[vcds_reading][..])]).unwrap();

		// dash.toml references VCDS-only channel 01:1003
		let vin = "TMBZZZ00000000003";
		let dash_path = dir.path().join("dash.toml");
		std::fs::write(
			&dash_path,
			format!("vin = \"{vin}\"\n\n[[channel]]\nref = \"01:1003\"\n\n[[page]]\nkind = \"values\"\ncells = [\"01:1003\"]\n"),
		)
		.unwrap();

		let stores = Stores {
			project: Some(Project {
				id: "SYNTH1".to_string(),
				dir: odis_dir,
			}),
			vcds: Project {
				id: "VCDS".to_string(),
				dir: vcds_dir,
			},
		};
		let units = synth_units();
		let empty_rod = dir.path().join("rod-empty");

		// Under ODIS: exports 0x2001, NEVER 0x1003; warns and sets dash = None
		let odis_run = Run::of(&stores, Source::Odis).unwrap();
		let odis_out = super::compile_with(
			&stores,
			&odis_run,
			vin,
			&units,
			Some(&dash_path),
			&empty_rod,
			Language::En,
			"2026-12-31T13:30:00Z".to_string(),
		)
		.unwrap();
		assert!(odis_out.profile.units[0].channels.iter().any(|c| c.did == 0x2001));
		assert!(!odis_out.profile.units[0].channels.iter().any(|c| c.did == 0x1003));
		assert!(odis_out.profile.dash.is_none());
		assert!(odis_out.warnings.iter().any(|w| w.contains("warning: skipped")));

		// Under VCDS: exports 0x1003, NEVER 0x2001; dash resolves to Some
		let vcds_run = Run::of(&stores, Source::Vcds).unwrap();
		let vcds_out = super::compile_with(
			&stores,
			&vcds_run,
			vin,
			&units,
			Some(&dash_path),
			&empty_rod,
			Language::En,
			"2026-12-31T13:30:00Z".to_string(),
		)
		.unwrap();
		assert!(vcds_out.profile.units[0].channels.iter().any(|c| c.did == 0x1003));
		assert!(!vcds_out.profile.units[0].channels.iter().any(|c| c.did == 0x2001));
		assert!(vcds_out.profile.dash.is_some());
		assert!(vcds_out.warnings.is_empty());
	}

	#[test]
	fn resolve_car_handles_zero_one_many_and_rejects_traversal() {
		let dir = tempfile::tempdir().unwrap();
		let cars = dir.path().join("cars");
		std::fs::create_dir_all(&cars).unwrap();

		// 0 cars -> cargo-style error with help
		let err0 = resolve_car_in(&cars, None).unwrap_err();
		let msg0 = format!("{err0:#}");
		assert!(msg0.contains("no recorded cars"), "{msg0}");
		assert!(
			vag_cli_core::report::hints(&err0)
				.iter()
				.any(|h| matches!(h, vag_cli_core::report::Hint::Help(s) if s.contains("vagcan units --identify")))
		);

		// 1 car -> auto-selected
		let vin1 = "TMBZZZ00000000001";
		vag_cli_core::units::record_to(&cars.join(vin1).join("units.json"), vin1, &synth_units()).unwrap();
		let (picked, units) = resolve_car_in(&cars, None).unwrap();
		assert_eq!(picked, vin1);
		assert_eq!(units.len(), 1);

		// >1 cars -> error listing all available VINs
		let vin2 = "TMBZZZ00000000002";
		vag_cli_core::units::record_to(&cars.join(vin2).join("units.json"), vin2, &synth_units()).unwrap();
		let err2 = resolve_car_in(&cars, None).unwrap_err();
		let msg2 = format!("{err2:#}");
		assert!(msg2.contains(vin1) && msg2.contains(vin2), "{msg2}");
		assert!(
			vag_cli_core::report::hints(&err2)
				.iter()
				.any(|h| matches!(h, vag_cli_core::report::Hint::Help(s) if s.contains("vagcan export-profile <VIN>")))
		);

		// Explicit VIN works
		let (explicit, _) = resolve_car_in(&cars, Some(vin2)).unwrap();
		assert_eq!(explicit, vin2);

		// Path traversal rejected via datadir::units_record
		assert!(resolve_car_in(&cars, Some("../evil")).is_err());
		assert!(resolve_car_in(&cars, Some("a/b")).is_err());
		assert!(default_output_path("../evil").is_err());
	}
}
