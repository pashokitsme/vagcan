//! Opaque [`LoadedProfile`] UniFFI object wrapping `vag-data-profile` bundle loading,
//! catalog queries, `dash.toml` seed mapping, UDS `0x22` measurement scaling, and
//! ODX-scoped `0x19 02` DTC decoding.

use std::sync::Arc;

use vag_data_profile::{
	CarProfile, ChannelProfile, DashAlarmRule, DashPage, DecodedValue, ProfileScaling, SourceKind, UnitProfile, decode_bundle, decode_channel,
	extract_raw, sha256_hex,
};
use vag_uds_client::{UnitAddress, dtc, parse_dtc_by_status_mask_pdu, parse_rdbi_pdu};

use crate::MobileCoreError;

/// High-level metadata summary of an imported `.vagprofile` bundle.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ProfileSummary {
	pub vin: String,
	pub exported_at: String,
	pub source_kind: String,
	pub project: Option<String>,
	pub language: String,
	pub fault_language: Option<String>,
	pub sha256: String,
	pub unit_count: u32,
	pub channel_count: u32,
	pub dtc_count: u32,
	pub has_dash_plan: bool,
}

/// Summary of one identified ECU in a loaded profile.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct UnitSummary {
	pub request_id: u16,
	pub response_id: u16,
	pub number: Option<u8>,
	pub name: Option<String>,
	pub part_number: Option<String>,
	pub odx_name: Option<String>,
	pub odx_version: Option<String>,
	pub component: Option<String>,
	pub channel_count: u32,
	pub dtc_count: u32,
}

/// Catalog summary of one measurement channel on an ECU.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ChannelSummary {
	pub request_id: u16,
	pub response_id: u16,
	pub unit_name: Option<String>,
	pub did: u16,
	pub bit_offset: u32,
	pub bit_length: u8,
	pub name: String,
	pub unit_text: String,
	pub text_id: Option<String>,
	pub proven: bool,
	pub scaling_kind: String,
}

/// Decoded engineering value of one channel field.
#[derive(Debug, Clone, PartialEq, uniffi::Enum)]
pub enum DecodedValueKind {
	Number { value: f64 },
	State { label: String },
}

impl From<DecodedValue> for DecodedValueKind {
	fn from(value: DecodedValue) -> Self {
		match value {
			DecodedValue::Number(v) => DecodedValueKind::Number { value: v },
			DecodedValue::State(label) => DecodedValueKind::State { label },
		}
	}
}

/// One decoded measurement reading extracted from a UDS `0x22` response PDU.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DecodedChannelReading {
	pub did: u16,
	pub bit_offset: u32,
	pub bit_length: u8,
	pub name: String,
	pub unit_text: String,
	pub value: DecodedValueKind,
}

/// One decoded fault entry from a UDS `0x19 0x02` response PDU.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct DecodedDtc {
	pub raw_code_hex: String,
	pub display_code: Option<String>,
	pub text: Option<String>,
	pub status_byte: u8,
	pub is_confirmed: bool,
	pub is_active: bool,
	pub settled: bool,
}

/// Channel entry from `CarProfile.dash`, with `response_id` resolved from the profile's units.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DashSeedChannel {
	pub request_id: u16,
	pub response_id: u16,
	pub did: u16,
	pub bit_offset: u32,
	pub bit_length: u8,
	pub decimals: u8,
	pub unit_text: String,
	pub label: String,
	pub proven: bool,
	pub hz: f64,
	pub setpoint: Option<u16>,
}

/// Initial dashboard page seeded from `CarProfile.dash`.
#[derive(Debug, Clone, PartialEq, uniffi::Enum)]
pub enum DashSeedPage {
	Values {
		title: String,
		channel_indices: Vec<u16>,
		volts: bool,
	},
	Chart {
		title: String,
		channel_index: u16,
		min: f64,
		max: f64,
		volts: bool,
	},
}

/// Hysteresis bound alarm seeded from `DashAlarmRule::Bounds`.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DashSeedBoundAlarm {
	pub channel_index: u16,
	pub page_index: u16,
	pub max_at: Option<f64>,
	pub max_off: Option<f64>,
	pub min_at: Option<f64>,
	pub min_off: Option<f64>,
}

/// Actual-vs-specified drift alarm seeded from `DashAlarmRule::Drift`.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DashSeedDriftAlarm {
	pub channel_index: u16,
	pub specified_channel_index: u16,
	pub page_index: u16,
	pub percent: f64,
	pub off_percent: f64,
	pub hold_ms: u64,
	pub min_setpoint: f64,
}

/// Resolved stopwatch configuration exported from `CarProfile.dash.stopwatch`.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DashSeedStopwatch {
	pub speed_channel: u16,
	pub request_id: u16,
	pub response_id: u16,
	pub did: u16,
	pub bit_offset: u32,
	pub bit_length: u8,
	pub signed: bool,
	pub big_endian: bool,
	pub label: String,
	pub unit_text: String,
	pub km_h_per_unit: f64,
	pub marks: Vec<u16>,
}

/// Hardware-agnostic dashboard seed exported from `CarProfile.dash`.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DashSeed {
	pub channels: Vec<DashSeedChannel>,
	pub pages: Vec<DashSeedPage>,
	pub bound_alarms: Vec<DashSeedBoundAlarm>,
	pub drift_alarms: Vec<DashSeedDriftAlarm>,
	pub strip_volts_channel: Option<u16>,
	pub stopwatch_speed_channel: Option<u16>,
	pub stopwatch: Option<DashSeedStopwatch>,
}

fn resolve_response_id(profile: &CarProfile, request_id: u16) -> u16 {
	profile
		.unit(request_id)
		.map(|u| u.response_id)
		.or_else(|| UnitAddress::from_request(request_id).map(|addr| addr.response))
		.unwrap_or(0)
}

fn scaling_kind_str(scaling: &ProfileScaling) -> &'static str {
	match scaling {
		ProfileScaling::Linear { .. } => "linear",
		ProfileScaling::Enum { .. } => "enum",
		ProfileScaling::Anchor { .. } => "anchor",
	}
}

fn channel_summary(unit: &UnitProfile, ch: &ChannelProfile) -> ChannelSummary {
	ChannelSummary {
		request_id: unit.request_id,
		response_id: unit.response_id,
		unit_name: unit.name.clone(),
		did: ch.did,
		bit_offset: ch.bit_offset,
		bit_length: ch.bit_length,
		name: ch.name.clone(),
		unit_text: ch.unit.clone(),
		text_id: ch.text_id.clone(),
		proven: ch.proven,
		scaling_kind: scaling_kind_str(&ch.scaling).to_string(),
	}
}

/// Immutable loaded `.vagprofile` bundle held in native memory behind an `Arc`.
#[derive(uniffi::Object)]
pub struct LoadedProfile {
	profile: CarProfile,
	sha256: String,
}

#[uniffi::export]
impl LoadedProfile {
	/// Verify optional SHA-256 digest, bounded gunzip, and `schema_version = 1` JSON bundle.
	#[uniffi::constructor]
	pub fn from_bundle_bytes(gzip_bytes: Vec<u8>, expected_sha256: Option<String>) -> Result<Arc<Self>, MobileCoreError> {
		let profile = decode_bundle(&gzip_bytes, expected_sha256.as_deref()).map_err(|e| MobileCoreError::Profile { detail: e.to_string() })?;
		let sha256 = sha256_hex(&gzip_bytes);
		Ok(Arc::new(Self { profile, sha256 }))
	}

	/// High-level profile summary.
	pub fn summary(&self) -> ProfileSummary {
		let source_kind = match self.profile.source.kind {
			SourceKind::Odis => "odis",
			SourceKind::Vcds => "vcds",
		};
		let channel_count: usize = self.profile.units.iter().map(|u| u.channels.len()).sum();
		let dtc_count: usize = self.profile.units.iter().map(|u| u.dtcs.len()).sum();
		ProfileSummary {
			vin: self.profile.vin.clone(),
			exported_at: self.profile.exported_at.clone(),
			source_kind: source_kind.to_string(),
			project: self.profile.source.project.clone(),
			language: self.profile.language.clone(),
			fault_language: self.profile.source.fault_language.clone(),
			sha256: self.sha256.clone(),
			unit_count: self.profile.units.len() as u32,
			channel_count: channel_count as u32,
			dtc_count: dtc_count as u32,
			has_dash_plan: self.profile.dash.is_some(),
		}
	}

	/// Every identified ECU in the profile.
	pub fn units(&self) -> Vec<UnitSummary> {
		self
			.profile
			.units
			.iter()
			.map(|u| UnitSummary {
				request_id: u.request_id,
				response_id: u.response_id,
				number: u.number,
				name: u.name.clone(),
				part_number: u.part_number.clone(),
				odx_name: u.odx_name.clone(),
				odx_version: u.odx_version.clone(),
				component: u.component.clone(),
				channel_count: u.channels.len() as u32,
				dtc_count: u.dtcs.len() as u32,
			})
			.collect()
	}

	/// All measurement channels defined for `request_id`.
	pub fn channels_for_unit(&self, request_id: u16) -> Vec<ChannelSummary> {
		match self.profile.unit(request_id) {
			Some(unit) => unit.channels.iter().map(|ch| channel_summary(unit, ch)).collect(),
			None => Vec::new(),
		}
	}

	/// All measurement channels across all ECUs in the profile.
	pub fn all_channels(&self) -> Vec<ChannelSummary> {
		self
			.profile
			.units
			.iter()
			.flat_map(|unit| unit.channels.iter().map(move |ch| channel_summary(unit, ch)))
			.collect()
	}

	/// Optional dashboard seed mapped from `CarProfile.dash` (when present).
	pub fn dash_seed(&self) -> Option<DashSeed> {
		let dash = self.profile.dash.as_ref()?;
		let channels = dash
			.channels
			.iter()
			.map(|ch| {
				let response_id = resolve_response_id(&self.profile, ch.unit);
				DashSeedChannel {
					request_id: ch.unit,
					response_id,
					did: ch.did,
					bit_offset: ch.bit_offset,
					bit_length: ch.bit_length,
					decimals: ch.decimals,
					unit_text: ch.unit_text.clone(),
					label: ch.label.clone(),
					proven: ch.proven,
					hz: ch.hz,
					setpoint: ch.setpoint,
				}
			})
			.collect();
		let pages = dash
			.pages
			.iter()
			.map(|page| match page {
				DashPage::Values { title, cells, volts } => DashSeedPage::Values {
					title: title.clone(),
					channel_indices: cells.clone(),
					volts: *volts,
				},
				DashPage::Chart {
					title,
					channel,
					min,
					max,
					volts,
				} => DashSeedPage::Chart {
					title: title.clone(),
					channel_index: *channel,
					min: *min,
					max: *max,
					volts: *volts,
				},
			})
			.collect();
		let bound_alarms = dash
			.alarms
			.iter()
			.filter_map(|alarm| match &alarm.rule {
				DashAlarmRule::Bounds { max, min } => Some(DashSeedBoundAlarm {
					channel_index: alarm.channel,
					page_index: alarm.page,
					max_at: max.map(|b| b.at),
					max_off: max.map(|b| b.off),
					min_at: min.map(|b| b.at),
					min_off: min.map(|b| b.off),
				}),
				DashAlarmRule::Drift { .. } => None,
			})
			.collect();
		let drift_alarms = dash
			.alarms
			.iter()
			.filter_map(|alarm| match &alarm.rule {
				DashAlarmRule::Drift {
					specified,
					percent,
					off_percent,
					hold_ms,
					min_setpoint,
				} => Some(DashSeedDriftAlarm {
					channel_index: alarm.channel,
					specified_channel_index: *specified,
					page_index: alarm.page,
					percent: *percent,
					off_percent: *off_percent,
					hold_ms: *hold_ms,
					min_setpoint: *min_setpoint,
				}),
				DashAlarmRule::Bounds { .. } => None,
			})
			.collect();
		let stopwatch = dash.stopwatch.as_ref().and_then(|sw| {
			let ch = dash.channels.get(usize::from(sw.speed))?;
			Some(DashSeedStopwatch {
				speed_channel: sw.speed,
				request_id: ch.unit,
				response_id: resolve_response_id(&self.profile, ch.unit),
				did: ch.did,
				bit_offset: ch.bit_offset,
				bit_length: ch.bit_length,
				signed: ch.signed,
				big_endian: ch.big_endian,
				label: ch.label.clone(),
				unit_text: ch.unit_text.clone(),
				km_h_per_unit: sw.km_h_per_unit,
				marks: sw.marks.clone(),
			})
		});
		Some(DashSeed {
			channels,
			pages,
			bound_alarms,
			drift_alarms,
			strip_volts_channel: dash.strip.map(|s| s.volts),
			stopwatch_speed_channel: dash.stopwatch.as_ref().map(|s| s.speed),
			stopwatch,
		})
	}

	/// Decode all matching fields of a UDS `0x22` response PDU for `(request_id, did)`.
	///
	/// Decodes every matching [`ChannelProfile`] on `request_id` (supporting multi-field DIDs
	/// across Linear, Enum, and Anchor scalings), then falls back to any `dash.toml`-seeded
	/// channel matching `(request_id, did)` whose `(bit_offset, bit_length)` was not already
	/// emitted from `unit.channels`.
	pub fn decode_reading_pdu(&self, request_id: u16, did: u16, pdu: Vec<u8>) -> Result<Vec<DecodedChannelReading>, MobileCoreError> {
		let payload = parse_rdbi_pdu(did, &pdu).map_err(|e| MobileCoreError::Uds { detail: e.to_string() })?;
		let mut readings = Vec::new();
		let mut emitted: Vec<(u32, u8)> = Vec::new();

		if let Some(unit) = self.profile.unit(request_id) {
			for ch in unit.channels.iter().filter(|c| c.did == did) {
				if let Some(val) = decode_channel(ch, &payload) {
					readings.push(DecodedChannelReading {
						did: ch.did,
						bit_offset: ch.bit_offset,
						bit_length: ch.bit_length,
						name: ch.name.clone(),
						unit_text: ch.unit.clone(),
						value: val.into(),
					});
					emitted.push((ch.bit_offset, ch.bit_length));
				}
			}
		}

		if let Some(dash) = self.profile.dash.as_ref() {
			for ch in dash.channels.iter().filter(|c| c.unit == request_id && c.did == did) {
				let key = (ch.bit_offset, ch.bit_length);
				if emitted.contains(&key) {
					continue;
				}
				if let Some(raw) = extract_raw(&payload, ch.bit_offset, ch.bit_length, ch.signed, ch.big_endian) {
					readings.push(DecodedChannelReading {
						did: ch.did,
						bit_offset: ch.bit_offset,
						bit_length: ch.bit_length,
						name: ch.label.clone(),
						unit_text: ch.unit_text.clone(),
						value: DecodedValueKind::Number {
							value: f64::from(raw) * ch.factor + ch.offset,
						},
					});
					emitted.push(key);
				}
			}
		}

		Ok(readings)
	}

	/// Decode a UDS `0x19 0x02` response PDU for `request_id` against the unit's ODX/VCDS DTC table.
	///
	/// Unknown 24-bit codes return their uppercase 6-char hex with `display_code = None`,
	/// `text = None`, and `settled = false` — never invented text.
	pub fn decode_dtc_pdu(&self, request_id: u16, pdu: Vec<u8>) -> Result<Vec<DecodedDtc>, MobileCoreError> {
		let raw_dtcs = parse_dtc_by_status_mask_pdu(&pdu).map_err(|e| MobileCoreError::Uds { detail: e.to_string() })?;
		let decoded = raw_dtcs
			.into_iter()
			.map(|raw| {
				let raw_code_hex = format!("{:02X}{:02X}{:02X}", raw.code[0], raw.code[1], raw.code[2]);
				let entry = self.profile.lookup_dtc(request_id, raw.code);
				DecodedDtc {
					raw_code_hex,
					display_code: entry.and_then(|e| e.display_code.clone()),
					text: entry.and_then(|e| e.text.clone()),
					status_byte: raw.status,
					is_confirmed: (raw.status & dtc::CONFIRMED) != 0,
					is_active: (raw.status & dtc::FAILED_NOW) != 0,
					settled: entry.is_some_and(|e| e.settled),
				}
			})
			.collect();
		Ok(decoded)
	}

	/// Return up to `limit` named DTC entries from `request_id`'s ODX/VCDS dictionary
	/// for offline UI preview (strictly read-only, zero hardcoded fault strings).
	pub fn sample_dtcs(&self, request_id: u16, limit: u32) -> Vec<DecodedDtc> {
		let max = (limit as usize).min(8);
		if max == 0 {
			return Vec::new();
		}
		let Some(unit) = self.profile.unit(request_id) else {
			return Vec::new();
		};
		let mut entries: Vec<_> = unit
			.dtcs
			.values()
			.filter(|e| e.text.as_deref().is_some_and(|t| !t.trim().is_empty()))
			.collect();
		if entries.is_empty() {
			return Vec::new();
		}
		let step = (entries.len() / max).max(1);
		entries
			.drain(..)
			.step_by(step)
			.take(max)
			.enumerate()
			.map(|(idx, entry)| {
				let is_active = idx == 0;
				let status_byte = if is_active { dtc::CONFIRMED | dtc::FAILED_NOW } else { dtc::CONFIRMED };
				DecodedDtc {
					raw_code_hex: format!("{:06X}", entry.code & 0x00FF_FFFF),
					display_code: entry.display_code.clone(),
					text: entry.text.clone(),
					status_byte,
					is_confirmed: true,
					is_active,
					settled: entry.settled,
				}
			})
			.collect()
	}
}

#[cfg(test)]
mod tests {
	use std::collections::BTreeMap;

	use vag_data_profile::{
		DashAlarm, DashBound, DashChannel, DashProfile, DashStandstill, DashStopwatch, DashStrip, DtcEntry, ProfileLevel, ProfileSource, SCHEMA_VERSION,
		encode_bundle,
	};

	use super::*;

	fn synthetic_profile() -> CarProfile {
		let mut dtcs = BTreeMap::new();
		dtcs.insert(
			"000129".to_string(),
			DtcEntry {
				code: 0x000129,
				display_code: Some("P000129".to_string()),
				text: Some("Synthetic Fuel Valve Circuit".to_string()),
				level: Some(2),
				settled: true,
			},
		);
		CarProfile {
			schema_version: SCHEMA_VERSION,
			vin: "TMBZZZ00000000001".to_string(),
			exported_at: "2026-12-31T14:00:00Z".to_string(),
			source: ProfileSource {
				kind: SourceKind::Odis,
				project: Some("SYNTH_PROJ".to_string()),
				fault_language: Some("en".to_string()),
			},
			language: "en".to_string(),
			units: vec![UnitProfile {
				request_id: 0x7E0,
				response_id: 0x7E8,
				number: Some(0x01),
				name: Some("Synthetic Engine".to_string()),
				part_number: Some("000000000A".to_string()),
				odx_name: Some("EV_SynthEngine".to_string()),
				odx_version: Some("001001".to_string()),
				component: Some("SYNTH ECU".to_string()),
				channels: vec![
					// Multi-field DID 0x1001: Linear 16-bit at bit 0 + Enum 8-bit at bit 16 + Anchor 16-bit at bit 24
					ChannelProfile {
						did: 0x1001,
						bit_offset: 0,
						bit_length: 16,
						signed: false,
						big_endian: true,
						name: "Synth Speed".to_string(),
						raw_name: "Spd".to_string(),
						unit: "/min".to_string(),
						text_id: Some("IDE00001".to_string()),
						proven: true,
						scaling: ProfileScaling::Linear { factor: 0.25, offset: 0.0 },
					},
					ChannelProfile {
						did: 0x1001,
						bit_offset: 16,
						bit_length: 8,
						signed: false,
						big_endian: true,
						name: "Synth Mode".to_string(),
						raw_name: String::new(),
						unit: String::new(),
						text_id: None,
						proven: true,
						scaling: ProfileScaling::Enum {
							levels: vec![
								ProfileLevel {
									lower: 0,
									upper: 0,
									name: "Idle".to_string(),
								},
								ProfileLevel {
									lower: 1,
									upper: 1,
									name: "Active".to_string(),
								},
							],
						},
					},
					ChannelProfile {
						did: 0x1001,
						bit_offset: 24,
						bit_length: 16,
						signed: false,
						big_endian: true,
						name: "Synth Anchor".to_string(),
						raw_name: String::new(),
						unit: "deg".to_string(),
						text_id: None,
						proven: false,
						scaling: ProfileScaling::Anchor { raw: 0x5555, value: 0.0 },
					},
				],
				dtcs,
			}],
			dash: Some(DashProfile {
				language: "en".to_string(),
				channels: vec![
					DashChannel {
						unit: 0x7E0,
						did: 0x1001,
						bit_offset: 0,
						bit_length: 16,
						signed: false,
						big_endian: true,
						factor: 0.25,
						offset: 0.0,
						decimals: 0,
						unit_text: "/min".to_string(),
						label: "RPM".to_string(),
						proven: true,
						hz: 5.0,
						source: "IDE00001".to_string(),
						setpoint: None,
						zero_at_rest: false,
					},
					// Extra dash-seeded channel absent from unit.channels to test fallback decode
					DashChannel {
						unit: 0x7E0,
						did: 0x2002,
						bit_offset: 0,
						bit_length: 8,
						signed: false,
						big_endian: true,
						factor: 0.1,
						offset: 0.0,
						decimals: 1,
						unit_text: "V".to_string(),
						label: "Batt".to_string(),
						proven: true,
						hz: 1.0,
						source: "dash".to_string(),
						setpoint: None,
						zero_at_rest: false,
					},
				],
				pages: vec![
					DashPage::Values {
						title: "Main".to_string(),
						cells: vec![0, 1],
						volts: true,
					},
					DashPage::Chart {
						title: "Trend".to_string(),
						channel: 0,
						min: 0.0,
						max: 7000.0,
						volts: false,
					},
				],
				alarms: vec![
					DashAlarm {
						channel: 0,
						page: 0,
						rule: DashAlarmRule::Bounds {
							max: Some(DashBound { at: 6500.0, off: 6200.0 }),
							min: Some(DashBound { at: 500.0, off: 600.0 }),
						},
					},
					DashAlarm {
						channel: 0,
						page: 1,
						rule: DashAlarmRule::Drift {
							specified: 1,
							percent: 15.0,
							off_percent: 10.0,
							hold_ms: 1000,
							min_setpoint: 100.0,
						},
					},
				],
				stopwatch: Some(DashStopwatch {
					speed: 0,
					km_h_per_unit: 1.0,
					marks: vec![100],
				}),
				strip: Some(DashStrip { volts: 1 }),
				standstill: Some(DashStandstill::Speed { channel: 0 }),
			}),
		}
	}

	#[test]
	fn loaded_profile_verifies_bundle_and_rejects_bad_digest_schema_or_gzip() {
		let profile = synthetic_profile();
		let (bytes, sha) = encode_bundle(&profile).unwrap();

		let loaded = LoadedProfile::from_bundle_bytes(bytes.clone(), Some(sha.clone())).unwrap();
		let summary = loaded.summary();
		assert_eq!(summary.vin, "TMBZZZ00000000001");
		assert_eq!(summary.source_kind, "odis");
		assert_eq!(summary.project.as_deref(), Some("SYNTH_PROJ"));
		assert_eq!(summary.sha256, sha);
		assert_eq!(summary.unit_count, 1);
		assert_eq!(summary.channel_count, 3);
		assert_eq!(summary.dtc_count, 1);
		assert!(summary.has_dash_plan);

		// Tampered digest
		let mut tampered = bytes.clone();
		let last = tampered.len() - 1;
		tampered[last] ^= 0xFF;
		assert!(matches!(
			LoadedProfile::from_bundle_bytes(tampered, Some(sha)),
			Err(MobileCoreError::Profile { .. })
		));

		// Bad schema version
		let mut bad_schema = profile.clone();
		bad_schema.schema_version = 2;
		let (bad_bytes, bad_sha) = encode_bundle(&bad_schema).unwrap();
		assert!(matches!(
			LoadedProfile::from_bundle_bytes(bad_bytes, Some(bad_sha)),
			Err(MobileCoreError::Profile { .. })
		));

		// Malformed gzip
		assert!(matches!(
			LoadedProfile::from_bundle_bytes(vec![0xDE, 0xAD, 0xBE, 0xEF], None),
			Err(MobileCoreError::Profile { .. })
		));
	}

	#[test]
	fn loaded_profile_decodes_multifield_readings_dash_fallback_dtcs_and_dash_seed() {
		let (bytes, sha) = encode_bundle(&synthetic_profile()).unwrap();
		let loaded = LoadedProfile::from_bundle_bytes(bytes, Some(sha)).unwrap();

		// Catalog queries
		let units = loaded.units();
		assert_eq!(units.len(), 1);
		assert_eq!(units[0].request_id, 0x7E0);
		assert_eq!(units[0].response_id, 0x7E8);
		assert_eq!(loaded.channels_for_unit(0x7E0).len(), 3);
		assert_eq!(loaded.all_channels().len(), 3);
		assert!(loaded.channels_for_unit(0x7E1).is_empty());

		// Multi-field DID 0x1001: 0x0BB8 (3000 * 0.25 = 750.0), 0x01 ("Active"), 0x5555 (Anchor 0.0)
		let readings = loaded
			.decode_reading_pdu(0x7E0, 0x1001, vec![0x62, 0x10, 0x01, 0x0B, 0xB8, 0x01, 0x55, 0x55])
			.unwrap();
		assert_eq!(readings.len(), 3);
		assert_eq!(readings[0].name, "Synth Speed");
		assert_eq!(readings[0].value, DecodedValueKind::Number { value: 750.0 });
		assert_eq!(readings[1].name, "Synth Mode");
		assert_eq!(readings[1].value, DecodedValueKind::State { label: "Active".to_string() });
		assert_eq!(readings[2].name, "Synth Anchor");
		assert_eq!(readings[2].value, DecodedValueKind::Number { value: 0.0 });

		// Fallback to dash.toml linear channel absent from unit.channels (DID 0x2002: 142 * 0.1 = 14.2 V)
		let dash_fallback = loaded.decode_reading_pdu(0x7E0, 0x2002, vec![0x62, 0x20, 0x02, 142]).unwrap();
		assert_eq!(dash_fallback.len(), 1);
		assert_eq!(dash_fallback[0].name, "Batt");
		assert_eq!(dash_fallback[0].unit_text, "V");
		match dash_fallback[0].value {
			DecodedValueKind::Number { value } => assert!((value - 14.2).abs() < 1e-9),
			ref other => panic!("expected numeric reading, got {other:?}"),
		}

		// Negative UDS response surfaces as MobileCoreError::Uds
		assert!(matches!(
			loaded.decode_reading_pdu(0x7E0, 0x1001, vec![0x7F, 0x22, 0x31]),
			Err(MobileCoreError::Uds { .. })
		));

		// DTC decoding: 1 known (confirmed + active) + 1 unknown (active only, no invented text)
		let dtcs = loaded
			.decode_dtc_pdu(0x7E0, vec![0x59, 0x02, 0xFF, 0x00, 0x01, 0x29, 0x09, 0xAB, 0xCD, 0xEF, 0x01])
			.unwrap();
		assert_eq!(dtcs.len(), 2);
		assert_eq!(dtcs[0].raw_code_hex, "000129");
		assert_eq!(dtcs[0].display_code.as_deref(), Some("P000129"));
		assert_eq!(dtcs[0].text.as_deref(), Some("Synthetic Fuel Valve Circuit"));
		assert_eq!(dtcs[0].status_byte, 0x09);
		assert!(dtcs[0].is_confirmed);
		assert!(dtcs[0].is_active);
		assert!(dtcs[0].settled);

		assert_eq!(dtcs[1].raw_code_hex, "ABCDEF");
		assert_eq!(dtcs[1].display_code, None);
		assert_eq!(dtcs[1].text, None);
		assert_eq!(dtcs[1].status_byte, 0x01);
		assert!(!dtcs[1].is_confirmed);
		assert!(dtcs[1].is_active);
		assert!(!dtcs[1].settled);

		// dash_seed mapping
		let seed = loaded.dash_seed().expect("dash seed present");
		assert_eq!(seed.channels.len(), 2);
		assert_eq!(seed.channels[0].request_id, 0x7E0);
		assert_eq!(seed.channels[0].response_id, 0x7E8);
		assert_eq!(seed.channels[1].response_id, 0x7E8);
		assert_eq!(seed.pages.len(), 2);
		assert_eq!(
			seed.pages[0],
			DashSeedPage::Values {
				title: "Main".to_string(),
				channel_indices: vec![0, 1],
				volts: true,
			}
		);
		assert_eq!(
			seed.pages[1],
			DashSeedPage::Chart {
				title: "Trend".to_string(),
				channel_index: 0,
				min: 0.0,
				max: 7000.0,
				volts: false,
			}
		);
		assert_eq!(seed.bound_alarms.len(), 1);
		assert_eq!(seed.bound_alarms[0].max_at, Some(6500.0));
		assert_eq!(seed.bound_alarms[0].max_off, Some(6200.0));
		assert_eq!(seed.bound_alarms[0].min_at, Some(500.0));
		assert_eq!(seed.bound_alarms[0].min_off, Some(600.0));
		assert_eq!(seed.drift_alarms.len(), 1);
		assert_eq!(
			seed.drift_alarms[0],
			DashSeedDriftAlarm {
				channel_index: 0,
				specified_channel_index: 1,
				page_index: 1,
				percent: 15.0,
				off_percent: 10.0,
				hold_ms: 1000,
				min_setpoint: 100.0,
			}
		);
		assert_eq!(seed.strip_volts_channel, Some(1));
		assert_eq!(seed.stopwatch_speed_channel, Some(0));
		assert_eq!(
			seed.stopwatch,
			Some(DashSeedStopwatch {
				speed_channel: 0,
				request_id: 0x7E0,
				response_id: 0x7E8,
				did: 0x1001,
				bit_offset: 0,
				bit_length: 16,
				signed: false,
				big_endian: true,
				label: "RPM".to_string(),
				unit_text: "/min".to_string(),
				km_h_per_unit: 1.0,
				marks: vec![100],
			})
		);
	}

	#[test]
	fn dash_seed_returns_none_stopwatch_when_speed_channel_is_out_of_bounds() {
		let mut profile = synthetic_profile();
		profile.dash.as_mut().unwrap().stopwatch = Some(DashStopwatch {
			speed: 99,
			km_h_per_unit: 1.0,
			marks: vec![60, 100],
		});
		let (bytes, sha) = encode_bundle(&profile).unwrap();
		let loaded = LoadedProfile::from_bundle_bytes(bytes, Some(sha)).unwrap();
		let seed = loaded.dash_seed().expect("dash seed present");
		assert_eq!(seed.stopwatch_speed_channel, Some(99));
		assert_eq!(seed.stopwatch, None);
	}
}
