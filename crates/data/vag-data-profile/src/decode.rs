//! Pure UDS raw bit/byte field extraction and Linear/Enum/Anchor scaling.
//!
//! Mirrors `vag-data-labels::measure::RawForm::read` and
//! `vag-data-labels::catalog::{level_for, MeasurementDef}` verbatim so Phase 9
//! mobile decoders agree with laptop `vagcan` on every channel geometry.

use crate::{ChannelProfile, ProfileLevel, ProfileScaling};

/// Decoded value of a UDS measurement channel.
#[derive(Debug, Clone, PartialEq)]
pub enum DecodedValue {
	Number(f64),
	State(String),
}

/// Extract a raw integer from a UDS `0x22` response payload (bytes after `62 <DID hi> <DID lo>`).
///
/// - Whole-byte fields (`bit_offset % 8 == 0 && bit_length % 8 == 0`, 1..=4 bytes):
///   big-endian or little-endian, two's-complement sign extension when `signed`,
///   and `i32::try_from` when unsigned (values `> i32::MAX` return `None`).
/// - Sub-byte / unaligned fields (`bit_length` in `1..=8`, staying within one byte):
///   extracted **LSB-first** within the byte per ASAM MCD-2D, sign-extended only
///   when `signed && bit_length > 1`.
pub fn extract_raw(payload: &[u8], bit_offset: u32, bit_length: u8, signed: bool, big_endian: bool) -> Option<i32> {
	if bit_length == 0 {
		return None;
	}
	if bit_offset % 8 == 0 && bit_length % 8 == 0 {
		let byte_length = usize::from(bit_length / 8);
		if byte_length == 0 || byte_length > 4 {
			return None;
		}
		let start = (bit_offset / 8) as usize;
		let end = start.checked_add(byte_length)?;
		let field = payload.get(start..end)?;
		let mut wide: u32 = 0;
		if big_endian {
			for &b in field {
				wide = (wide << 8) | u32::from(b);
			}
		} else {
			for &b in field.iter().rev() {
				wide = (wide << 8) | u32::from(b);
			}
		}
		if signed {
			let shift = 32 - u32::from(bit_length);
			Some(((wide << shift) as i32) >> shift)
		} else {
			i32::try_from(wide).ok()
		}
	} else {
		if bit_length > 8 {
			return None;
		}
		let shift = bit_offset % 8;
		if shift + u32::from(bit_length) > 8 {
			return None;
		}
		let byte = *payload.get((bit_offset / 8) as usize)?;
		let mask = if bit_length == 8 { 0xFFu32 } else { (1u32 << bit_length) - 1 };
		let raw = (u32::from(byte) >> shift) & mask;
		if signed && bit_length > 1 && (raw >> (bit_length - 1)) != 0 {
			Some(raw as i32 - (1i32 << bit_length))
		} else {
			Some(raw as i32)
		}
	}
}

/// Apply `scaling` to a raw integer extracted by [`extract_raw`].
pub fn apply_scaling(raw: i32, scaling: &ProfileScaling) -> Option<DecodedValue> {
	match scaling {
		ProfileScaling::Linear { factor, offset } => Some(DecodedValue::Number(f64::from(raw) * factor + offset)),
		ProfileScaling::Enum { levels } => {
			let is_unbounded = |level: &ProfileLevel| level.lower == i32::MIN || level.upper == i32::MAX;
			let contains = |level: &ProfileLevel| level.lower <= raw && raw <= level.upper;
			levels
				.iter()
				.filter(|l| !is_unbounded(l))
				.chain(levels.iter().filter(|l| is_unbounded(l)))
				.find(|l| contains(l))
				.map(|l| DecodedValue::State(l.name.clone()))
		}
		ProfileScaling::Anchor { raw: expected, value } => (raw == *expected).then_some(DecodedValue::Number(*value)),
	}
}

/// Extract and scale one [`ChannelProfile`] from a UDS `0x22` response payload.
pub fn decode_channel(channel: &ChannelProfile, payload: &[u8]) -> Option<DecodedValue> {
	let raw = extract_raw(payload, channel.bit_offset, channel.bit_length, channel.signed, channel.big_endian)?;
	apply_scaling(raw, &channel.scaling)
}

#[cfg(test)]
mod tests {
	use super::*;
	use crate::ProfileLevel;

	#[test]
	fn extract_raw_covers_all_whole_byte_geometries() {
		let d = [0x57u8, 0xE9, 0x12, 0x34];
		// U8First / U8Second
		assert_eq!(extract_raw(&d, 0, 8, false, true), Some(0x57));
		assert_eq!(extract_raw(&d, 8, 8, false, false), Some(0xE9));
		// U16Be / U16Le / I16Be / I16Le
		assert_eq!(extract_raw(&d, 0, 16, false, true), Some(0x57E9));
		assert_eq!(extract_raw(&d, 0, 16, false, false), Some(0xE957));
		assert_eq!(extract_raw(&[0xFF, 0xFE], 0, 16, true, true), Some(-2));
		assert_eq!(extract_raw(&[0x30, 0xFF], 0, 16, true, false), Some(-208));
		// U24Be & I24Be
		assert_eq!(extract_raw(&[0x03, 0x3F, 0x18], 0, 24, false, true), Some(212_760));
		assert_eq!(extract_raw(&[0xFF, 0xFF, 0xFE], 0, 24, true, true), Some(-2));
		// U32Be / U32Le / I32Le & > i32::MAX refusal
		assert_eq!(extract_raw(&[0x0C, 0xAF, 0x39, 0x8D], 0, 32, false, true), Some(212_810_125));
		assert_eq!(extract_raw(&[0x7F, 0xFF, 0xFF, 0xFF], 0, 32, false, true), Some(i32::MAX));
		assert_eq!(extract_raw(&[0x80, 0x00, 0x00, 0x00], 0, 32, false, true), None);
		assert_eq!(extract_raw(&[0x00, 0x00, 0x00, 0x80], 0, 32, false, false), None);
		assert_eq!(extract_raw(&[0x00, 0x00, 0x00, 0x80], 0, 32, true, false), Some(i32::MIN));
		// Offset past byte 1 & signed 1-byte
		assert_eq!(extract_raw(&[0x00, 0x01, 0x02, 0x03, 0x12, 0x34], 32, 16, false, true), Some(0x1234));
		assert_eq!(extract_raw(&[0x00, 0x00, 0x00, 0xFE], 24, 8, true, true), Some(-2));
		// Short payload & invalid widths
		assert_eq!(extract_raw(&[0x01], 0, 16, false, true), None);
		assert_eq!(extract_raw(&[0x01, 0x02, 0x03, 0x04, 0x05], 0, 40, false, true), None);
		assert_eq!(extract_raw(&[0x01], 0, 0, false, true), None);
	}

	#[test]
	fn extract_raw_decodes_bits_lsb_first_with_signed_only_above_one_bit() {
		// 0b1010_0110 at byte 1
		let data = [0x00, 0xA6];
		assert_eq!(extract_raw(&data, 8, 1, false, true), Some(0));
		assert_eq!(extract_raw(&data, 9, 1, false, true), Some(1));
		// 1-bit signed field is NOT sign-extended (matches measure.rs: signed && bit_length > 1)
		assert_eq!(extract_raw(&data, 9, 1, true, true), Some(1));
		assert_eq!(extract_raw(&data, 8, 4, false, true), Some(0b0110));
		assert_eq!(extract_raw(&data, 12, 4, false, true), Some(0b1010));
		// Bits 5..7 are 0b101 => -3 signed, 5 unsigned
		assert_eq!(extract_raw(&data, 13, 3, true, true), Some(-3));
		assert_eq!(extract_raw(&data, 13, 3, false, true), Some(5));
		// Crossing byte boundary or out-of-bounds returns None
		assert_eq!(extract_raw(&data, 6, 4, false, true), None);
		assert_eq!(extract_raw(&data, 24, 1, false, true), None);
	}

	#[test]
	fn decode_channel_evaluates_linear_enum_and_anchor() {
		let make = |bit_length, scaling| ChannelProfile {
			did: 0x1000,
			bit_offset: 0,
			bit_length,
			signed: false,
			big_endian: true,
			name: "Test".to_string(),
			raw_name: String::new(),
			unit: String::new(),
			text_id: None,
			proven: false,
			scaling,
		};

		let linear = make(8, ProfileScaling::Linear { factor: 0.75, offset: -48.0 });
		assert_eq!(decode_channel(&linear, &[0x80]), Some(DecodedValue::Number(48.0)));

		// Enum with bounded-before-unbounded (ODX INFINITE) rules
		let enum_ch = make(
			16,
			ProfileScaling::Enum {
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
		);
		assert_eq!(decode_channel(&enum_ch, &[0x00, 0x05]), Some(DecodedValue::State("five".to_string())));
		assert_eq!(
			decode_channel(&enum_ch, &[0x00, 0x32]),
			Some(DecodedValue::State("at most 100".to_string()))
		);
		assert_eq!(decode_channel(&enum_ch, &[0x00, 0xFA]), Some(DecodedValue::State("mid".to_string())));
		assert_eq!(
			decode_channel(&enum_ch, &[0x01, 0x90]),
			Some(DecodedValue::State("at least 200".to_string()))
		);
		assert_eq!(decode_channel(&enum_ch, &[0x00, 0x78]), None);

		// Anchor matches exact raw only
		let anchor = make(16, ProfileScaling::Anchor { raw: 0x5555, value: 0.0 });
		assert_eq!(decode_channel(&anchor, &[0x55, 0x55]), Some(DecodedValue::Number(0.0)));
		assert_eq!(decode_channel(&anchor, &[0x55, 0x56]), None);
	}
}
