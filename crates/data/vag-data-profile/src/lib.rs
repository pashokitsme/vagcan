//! Pure-Rust per-car diagnostic profile schema (`schema_version = 1`),
//! RFC 1952 gzip-JSON + SHA-256 bundle codec, and UDS field/DTC decoder.
//!
//! Designed with zero C, SQLite, rayon, or async dependencies so both the
//! laptop `vagcan export-profile` CLI and Android `cargo-ndk` / UniFFI
//! consumers share the exact same schema and decoding rules.

pub mod decode;

use std::collections::BTreeMap;
use std::io::{Read, Write};

use flate2::Compression;
use flate2::read::GzDecoder;
use flate2::write::GzEncoder;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

pub use decode::{DecodedValue, apply_scaling, decode_channel, extract_raw};

/// Wire schema version of `.vagprofile` bundles produced and accepted by this crate.
pub const SCHEMA_VERSION: u32 = 1;

/// Maximum allowed decompressed JSON payload size (64 MiB) to guard against gzip bombs.
pub const MAX_DECOMPRESSED_BYTES: usize = 64 * 1024 * 1024;

/// A self-contained, single-source per-car diagnostic profile.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct CarProfile {
	pub schema_version: u32,
	pub vin: String,
	/// RFC 3339 UTC timestamp (e.g. `"2026-12-31T13:30:00Z"`).
	pub exported_at: String,
	pub source: ProfileSource,
	pub language: String,
	pub units: Vec<UnitProfile>,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub dash: Option<DashProfile>,
}

impl CarProfile {
	/// Find an identified ECU by its CAN request ID.
	pub fn unit(&self, request_id: u16) -> Option<&UnitProfile> {
		self.units.iter().find(|u| u.request_id == request_id)
	}

	/// Look up a 24-bit raw UDS fault code `[b0, b1, b2]` on the unit with `request_id`.
	pub fn lookup_dtc(&self, request_id: u16, code: [u8; 3]) -> Option<&DtcEntry> {
		let key = format!("{:02X}{:02X}{:02X}", code[0], code[1], code[2]);
		self.unit(request_id)?.dtcs.get(&key)
	}
}

/// Which single offline source compiled this profile.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum SourceKind {
	Odis,
	Vcds,
}

/// Provenance of the single diagnostic source used during export.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ProfileSource {
	pub kind: SourceKind,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub project: Option<String>,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub fault_language: Option<String>,
}

/// One identified ECU's identity, measurement channels, and ODX-scoped DTC dictionary.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct UnitProfile {
	pub request_id: u16,
	pub response_id: u16,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub number: Option<u8>,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub name: Option<String>,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub part_number: Option<String>,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub odx_name: Option<String>,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub odx_version: Option<String>,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub component: Option<String>,
	pub channels: Vec<ChannelProfile>,
	/// Keyed by 6-char uppercase hex 24-bit raw fault code (e.g. `"000129"`).
	pub dtcs: BTreeMap<String, DtcEntry>,
}

/// One measurement channel on a control unit.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ChannelProfile {
	pub did: u16,
	pub bit_offset: u32,
	pub bit_length: u8,
	pub signed: bool,
	pub big_endian: bool,
	pub name: String,
	#[serde(default, skip_serializing_if = "String::is_empty")]
	pub raw_name: String,
	#[serde(default, skip_serializing_if = "String::is_empty")]
	pub unit: String,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub text_id: Option<String>,
	pub proven: bool,
	pub scaling: ProfileScaling,
}

/// Raw-to-engineering scaling for a [`ChannelProfile`].
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "lowercase")]
pub enum ProfileScaling {
	Linear { factor: f64, offset: f64 },
	Enum { levels: Vec<ProfileLevel> },
	Anchor { raw: i32, value: f64 },
}

/// One inclusive raw-value interval of a [`ProfileScaling::Enum`].
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ProfileLevel {
	pub lower: i32,
	pub upper: i32,
	pub name: String,
}

/// One ODX-scoped DTC fault description entry.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DtcEntry {
	pub code: u32,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub display_code: Option<String>,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub text: Option<String>,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub level: Option<u32>,
	pub settled: bool,
}

/// Optional resolved `dash.toml` pages, channels, alarms, stopwatch, strip, and standstill
/// (hardware-agnostic subset of `vag_cli_core::dash::Plan`, omitting ESP32 GPIO buttons/stalk).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct DashProfile {
	pub language: String,
	pub channels: Vec<DashChannel>,
	pub pages: Vec<DashPage>,
	pub alarms: Vec<DashAlarm>,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub stopwatch: Option<DashStopwatch>,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub strip: Option<DashStrip>,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub standstill: Option<DashStandstill>,
}

/// One channel referenced by a [`DashProfile`].
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct DashChannel {
	pub unit: u16,
	pub did: u16,
	pub bit_offset: u32,
	pub bit_length: u8,
	pub signed: bool,
	pub big_endian: bool,
	pub factor: f64,
	pub offset: f64,
	pub decimals: u8,
	pub unit_text: String,
	pub label: String,
	pub proven: bool,
	pub hz: f64,
	pub source: String,
	#[serde(default, skip_serializing_if = "Option::is_none")]
	pub setpoint: Option<u16>,
	#[serde(default)]
	pub zero_at_rest: bool,
}

/// One dashboard page in a [`DashProfile`].
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "lowercase")]
pub enum DashPage {
	Chart {
		title: String,
		channel: u16,
		min: f64,
		max: f64,
		volts: bool,
	},
	Values {
		title: String,
		cells: Vec<u16>,
		volts: bool,
	},
}

/// One hysteresis bound (`at` threshold and `off` release value).
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct DashBound {
	pub at: f64,
	pub off: f64,
}

/// Alarm rule for a [`DashAlarm`].
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "lowercase")]
pub enum DashAlarmRule {
	Bounds {
		#[serde(default, skip_serializing_if = "Option::is_none")]
		max: Option<DashBound>,
		#[serde(default, skip_serializing_if = "Option::is_none")]
		min: Option<DashBound>,
	},
	Drift {
		specified: u16,
		percent: f64,
		off_percent: f64,
		hold_ms: u64,
		min_setpoint: f64,
	},
}

/// One resolved alarm rule attached to a channel and page index.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct DashAlarm {
	pub channel: u16,
	pub page: u16,
	#[serde(flatten)]
	pub rule: DashAlarmRule,
}

/// Resolved `[stopwatch]` settings.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct DashStopwatch {
	pub speed: u16,
	pub km_h_per_unit: f64,
	pub marks: Vec<u16>,
}

/// Resolved `[strip]` settings.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct DashStrip {
	pub volts: u16,
}

/// Resolved standstill source.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "lowercase")]
pub enum DashStandstill {
	Speed { channel: u16 },
}

/// Errors produced while encoding or decoding `.vagprofile` bundles.
#[derive(Debug, thiserror::Error)]
pub enum ProfileError {
	#[error("i/o error: {0}")]
	Io(#[from] std::io::Error),
	#[error("invalid profile JSON: {0}")]
	Json(#[from] serde_json::Error),
	#[error("profile SHA-256 mismatch: expected {expected}, got {actual}")]
	ChecksumMismatch { expected: String, actual: String },
	#[error("unsupported profile schema version {found} (supported: {supported})")]
	UnsupportedSchema { found: u32, supported: u32 },
	#[error("decompressed profile exceeds maximum allowed size of {max} bytes")]
	TooLarge { max: usize },
}

/// Compute lowercase 64-char hex SHA-256 digest of `bytes`.
pub fn sha256_hex(bytes: &[u8]) -> String {
	let digest = Sha256::digest(bytes);
	let mut out = String::with_capacity(64);
	for byte in digest {
		use std::fmt::Write as _;
		let _ = write!(&mut out, "{byte:02x}");
	}
	out
}

fn constant_time_eq_hex(actual_lower: &str, expected: &str) -> bool {
	let expected_lower = expected.trim().to_ascii_lowercase();
	if actual_lower.len() != expected_lower.len() {
		return false;
	}
	let mut diff = 0u8;
	for (a, b) in actual_lower.bytes().zip(expected_lower.bytes()) {
		diff |= a ^ b;
	}
	diff == 0
}

/// Constant-time check that `bytes`'s SHA-256 matches `expected_hex` (case-insensitive hex).
pub fn verify_sha256(bytes: &[u8], expected_hex: &str) -> bool {
	let actual = sha256_hex(bytes);
	constant_time_eq_hex(&actual, expected_hex)
}

/// Serialize `profile` as RFC 1952 gzip-compressed JSON and return `(gzip_bytes, sha256_hex)`.
pub fn encode_bundle(profile: &CarProfile) -> Result<(Vec<u8>, String), ProfileError> {
	let json = serde_json::to_vec(profile)?;
	let mut encoder = GzEncoder::new(Vec::new(), Compression::default());
	encoder.write_all(&json)?;
	let gzip_bytes = encoder.finish()?;
	let digest = sha256_hex(&gzip_bytes);
	Ok((gzip_bytes, digest))
}

/// Verify optional SHA-256 digest (before decompression), gunzip with [`MAX_DECOMPRESSED_BYTES`]
/// cap, deserialize JSON, and enforce `schema_version == SCHEMA_VERSION`.
pub fn decode_bundle(gzip_bytes: &[u8], expected_sha256: Option<&str>) -> Result<CarProfile, ProfileError> {
	decode_bundle_with_limit(gzip_bytes, expected_sha256, MAX_DECOMPRESSED_BYTES)
}

/// Like [`decode_bundle`], with an explicit decompressed byte limit (useful for deterministic tests).
pub fn decode_bundle_with_limit(gzip_bytes: &[u8], expected_sha256: Option<&str>, max_bytes: usize) -> Result<CarProfile, ProfileError> {
	if let Some(expected) = expected_sha256 {
		let actual = sha256_hex(gzip_bytes);
		if !constant_time_eq_hex(&actual, expected) {
			return Err(ProfileError::ChecksumMismatch {
				expected: expected.to_string(),
				actual,
			});
		}
	}
	let decoder = GzDecoder::new(gzip_bytes);
	let mut limited = decoder.take((max_bytes as u64).saturating_add(1));
	let mut json_bytes = Vec::new();
	limited.read_to_end(&mut json_bytes)?;
	if json_bytes.len() > max_bytes {
		return Err(ProfileError::TooLarge { max: max_bytes });
	}
	let profile: CarProfile = serde_json::from_slice(&json_bytes)?;
	if profile.schema_version != SCHEMA_VERSION {
		return Err(ProfileError::UnsupportedSchema {
			found: profile.schema_version,
			supported: SCHEMA_VERSION,
		});
	}
	Ok(profile)
}

#[cfg(test)]
mod tests {
	use super::*;

	fn sample_profile() -> CarProfile {
		let mut dtcs = BTreeMap::new();
		dtcs.insert(
			"000129".to_string(),
			DtcEntry {
				code: 0x000129,
				display_code: Some("P000129".to_string()),
				text: Some("Fuel Volume Regulator Control Circuit".to_string()),
				level: Some(2),
				settled: true,
			},
		);
		CarProfile {
			schema_version: SCHEMA_VERSION,
			vin: "TMBZZZ00000000001".to_string(),
			exported_at: "2026-12-31T13:30:00Z".to_string(),
			source: ProfileSource {
				kind: SourceKind::Odis,
				project: Some("SYNTH1".to_string()),
				fault_language: Some("en".to_string()),
			},
			language: "en".to_string(),
			units: vec![UnitProfile {
				request_id: 0x7E0,
				response_id: 0x7E8,
				number: Some(0x01),
				name: Some("Engine".to_string()),
				part_number: Some("000000000A".to_string()),
				odx_name: Some("EV_SynthEngine".to_string()),
				odx_version: Some("001001".to_string()),
				component: Some("SYNTH ECU".to_string()),
				channels: vec![
					ChannelProfile {
						did: 0x1001,
						bit_offset: 0,
						bit_length: 16,
						signed: false,
						big_endian: true,
						name: "Engine speed".to_string(),
						raw_name: "EngSpd".to_string(),
						unit: "/min".to_string(),
						text_id: Some("IDE00001".to_string()),
						proven: true,
						scaling: ProfileScaling::Linear { factor: 0.25, offset: 0.0 },
					},
					ChannelProfile {
						did: 0x1002,
						bit_offset: 0,
						bit_length: 8,
						signed: false,
						big_endian: true,
						name: "Switch".to_string(),
						raw_name: String::new(),
						unit: String::new(),
						text_id: None,
						proven: false,
						scaling: ProfileScaling::Enum {
							levels: vec![
								ProfileLevel {
									lower: i32::MIN,
									upper: 100,
									name: "at most 100".to_string(),
								},
								ProfileLevel {
									lower: 5,
									upper: 5,
									name: "five".to_string(),
								},
								ProfileLevel {
									lower: 200,
									upper: i32::MAX,
									name: "at least 200".to_string(),
								},
								ProfileLevel {
									lower: 150,
									upper: 300,
									name: "mid".to_string(),
								},
							],
						},
					},
					ChannelProfile {
						did: 0x1003,
						bit_offset: 0,
						bit_length: 16,
						signed: false,
						big_endian: true,
						name: "Zero point".to_string(),
						raw_name: String::new(),
						unit: "deg".to_string(),
						text_id: None,
						proven: true,
						scaling: ProfileScaling::Anchor { raw: 0x5555, value: 0.0 },
					},
				],
				dtcs,
			}],
			dash: Some(DashProfile {
				language: "en".to_string(),
				channels: vec![DashChannel {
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
				}],
				pages: vec![DashPage::Values {
					title: "Main".to_string(),
					cells: vec![0],
					volts: true,
				}],
				alarms: vec![DashAlarm {
					channel: 0,
					page: 0,
					rule: DashAlarmRule::Bounds {
						max: Some(DashBound { at: 6500.0, off: 6200.0 }),
						min: None,
					},
				}],
				stopwatch: None,
				strip: Some(DashStrip { volts: 0 }),
				standstill: Some(DashStandstill::Speed { channel: 0 }),
			}),
		}
	}

	#[test]
	fn bundle_round_trips_with_gzip_header_and_sha256() {
		let profile = sample_profile();
		let (bytes, sha256) = encode_bundle(&profile).expect("encode succeeds");
		// RFC 1952 gzip magic bytes
		assert!(bytes.len() > 10);
		assert_eq!(&bytes[..2], &[0x1F, 0x8B]);
		assert_eq!(sha256.len(), 64);
		assert!(sha256.chars().all(|c| c.is_ascii_hexdigit() && !c.is_ascii_uppercase()));
		assert!(verify_sha256(&bytes, &sha256));
		assert!(verify_sha256(&bytes, &sha256.to_uppercase()));
		let decoded = decode_bundle(&bytes, Some(&sha256)).expect("decode succeeds");
		assert_eq!(decoded, profile);
		assert_eq!(decoded.schema_version, SCHEMA_VERSION);
	}

	#[test]
	fn tampered_bytes_refused_before_decompression() {
		let profile = sample_profile();
		let (mut bytes, sha256) = encode_bundle(&profile).expect("encode succeeds");
		let last = bytes.len() - 1;
		bytes[last] ^= 0x01;
		assert!(!verify_sha256(&bytes, &sha256));
		let err = decode_bundle(&bytes, Some(&sha256)).unwrap_err();
		assert!(matches!(err, ProfileError::ChecksumMismatch { .. }), "got {err:?}");
	}

	#[test]
	fn unsupported_schema_version_is_refused() {
		let mut profile = sample_profile();
		profile.schema_version = 99;
		let (bytes, sha256) = encode_bundle(&profile).expect("encode succeeds");
		let err = decode_bundle(&bytes, Some(&sha256)).unwrap_err();
		assert!(matches!(err, ProfileError::UnsupportedSchema { found: 99, supported: 1 }), "got {err:?}");
	}

	#[test]
	fn gzip_bomb_exceeding_limit_is_refused() {
		use std::io::Write;
		let big = vec![b' '; 8192];
		let mut encoder = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::best());
		encoder.write_all(&big).unwrap();
		let gz = encoder.finish().unwrap();
		let sha = sha256_hex(&gz);
		let err = decode_bundle_with_limit(&gz, Some(&sha), 1024).unwrap_err();
		assert!(matches!(err, ProfileError::TooLarge { max: 1024 }), "got {err:?}");
	}

	#[test]
	fn dtc_lookup_resolves_known_and_ignores_unknown() {
		let profile = sample_profile();
		let entry = profile.lookup_dtc(0x7E0, [0x00, 0x01, 0x29]).expect("known dtc");
		assert_eq!(entry.code, 0x000129);
		assert_eq!(entry.display_code.as_deref(), Some("P000129"));
		assert!(entry.settled);
		assert!(profile.lookup_dtc(0x7E0, [0x00, 0x01, 0x2A]).is_none());
		assert!(profile.lookup_dtc(0x7E1, [0x00, 0x01, 0x29]).is_none());
		assert!(profile.unit(0x7E0).is_some());
		assert!(profile.unit(0x7E1).is_none());
	}
}
