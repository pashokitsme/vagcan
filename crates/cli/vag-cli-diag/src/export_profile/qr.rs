//! UTF-8 half-block QR code renderer for `vagcan export-profile --qr`.
//!
//! Pairs two vertical QR module rows into each terminal row using Unicode half-blocks
//! (` `, `▀`, `▄`, `█`) with a 2-module quiet zone so a ~160-character tokenized LAN URL
//! fits comfortably inside an 80-column terminal.

use anyhow::Result;
use qrcodegen::{QrCode, QrCodeEcc};

/// Quiet zone width in QR modules around all four edges of the symbol.
const QUIET_ZONE: i32 = 2;

/// Left indent before every QR row so the block sits comfortably away from the terminal edge.
const LEFT_INDENT: &str = "        ";

/// Render `payload` as a UTF-8 half-block QR code.
///
/// - When `ansi_black_on_white` is `true` (TTY with colour enabled), every line is wrapped in
///   black-on-white ANSI (`\x1b[30;47m...\x1b[0m`) with dark modules rendered in foreground
///   and light modules / quiet zone in background, guaranteeing high-contrast scanning on both
///   dark and light terminal themes.
/// - When `ansi_black_on_white` is `false` (`NO_COLOR` or non-TTY), emits zero ANSI escape
///   sequences with inverted polarity (`█` for light modules and the 2-module quiet zone,
///   space for dark modules) so dark terminals remain scannable.
pub fn render_qr(payload: &str, ansi_black_on_white: bool) -> Result<String> {
	let qr = QrCode::encode_text(payload, QrCodeEcc::Low).map_err(|e| anyhow::anyhow!("QR code payload too long ({} bytes): {e}", payload.len()))?;
	let size = qr.size();
	let total = size + 2 * QUIET_ZONE;
	let is_dark = |x: i32, y: i32| -> bool {
		let (mx, my) = (x - QUIET_ZONE, y - QUIET_ZONE);
		mx >= 0 && my >= 0 && mx < size && my < size && qr.get_module(mx, my)
	};

	let mut out = String::new();
	let mut y = 0;
	while y < total {
		out.push_str(LEFT_INDENT);
		if ansi_black_on_white {
			out.push_str("\x1b[30;47m");
		}
		for x in 0..total {
			let top_dark = is_dark(x, y);
			let bot_dark = y + 1 < total && is_dark(x, y + 1);
			let (top_fg, bot_fg) = if ansi_black_on_white {
				(top_dark, bot_dark)
			} else {
				(!top_dark, !bot_dark)
			};
			let ch = match (top_fg, bot_fg) {
				(true, true) => '\u{2588}',
				(true, false) => '\u{2580}',
				(false, true) => '\u{2584}',
				(false, false) => ' ',
			};
			out.push(ch);
		}
		if ansi_black_on_white {
			out.push_str("\x1b[0m");
		}
		out.push('\n');
		y += 2;
	}
	Ok(out)
}

#[cfg(test)]
mod tests {
	use super::*;

	const SAMPLE_URL: &str = "http://192.168.100.200:54321/profile/SIMVIN00000000001?t=a1b2c3";

	#[test]
	fn ansi_qr_fits_80_columns_and_wraps_every_line_black_on_white() {
		let rendered = render_qr(SAMPLE_URL, true).expect("QR renders");
		let lines: Vec<&str> = rendered.lines().collect();
		assert!(!lines.is_empty());
		let mut widths = Vec::new();
		for line in &lines {
			let body = line.strip_prefix(LEFT_INDENT).expect("missing 2-space left indent");
			assert!(body.starts_with("\x1b[30;47m"), "missing black-on-white prefix: {line:?}");
			assert!(body.ends_with("\x1b[0m"), "missing reset suffix: {line:?}");
			let inner = &body["\x1b[30;47m".len()..body.len() - "\x1b[0m".len()];
			assert!(!inner.contains('\x1b'), "unexpected inner escape");
			let width = LEFT_INDENT.len() + inner.chars().count();
			assert!(width <= 80, "QR line width {width} exceeds 80 columns");
			widths.push(width);
		}
		assert!(widths.iter().all(|&w| w == widths[0]), "non-uniform line widths: {widths:?}");
		// Top quiet zone row (rows 0 and 1 are both light) -> all spaces in black-on-white mode.
		let top_body = lines[0].strip_prefix(LEFT_INDENT).unwrap();
		let top_inner = &top_body["\x1b[30;47m".len()..top_body.len() - "\x1b[0m".len()];
		assert!(top_inner.chars().all(|c| c == ' '), "top quiet zone should be light: {top_inner:?}");
	}

	#[test]
	fn no_color_qr_is_ansi_free_half_blocks_with_inverted_quiet_zone_border() {
		let rendered = render_qr(SAMPLE_URL, false).expect("QR renders");
		assert!(!rendered.contains('\x1b'), "NO_COLOR output must contain zero ANSI escapes");
		let lines: Vec<&str> = rendered.lines().collect();
		assert!(lines.len() >= 10);
		for line in &lines {
			let width = line.chars().count();
			assert!(width <= 80, "QR line width {width} exceeds 80 columns");
			let body = line.strip_prefix(LEFT_INDENT).expect("missing 2-space left indent");
			for ch in body.chars() {
				assert!(
					matches!(ch, ' ' | '\u{2580}' | '\u{2584}' | '\u{2588}'),
					"unexpected character {ch:?} in QR output"
				);
			}
			// Left and right 2-module quiet zones are solid inverted blocks.
			let chars: Vec<char> = body.chars().collect();
			assert_eq!(&chars[0..2], &['\u{2588}', '\u{2588}'], "left 2-module quiet zone missing");
			assert_eq!(&chars[chars.len() - 2..], &['\u{2588}', '\u{2588}'], "right 2-module quiet zone missing");
		}
		// Top and bottom quiet zone rows are all solid inverted blocks.
		assert!(
			lines[0].strip_prefix(LEFT_INDENT).unwrap().chars().all(|c| c == '\u{2588}'),
			"top 2-module quiet zone missing: {:?}",
			lines[0]
		);
		assert!(
			lines[lines.len() - 1].strip_prefix(LEFT_INDENT).unwrap().chars().all(|c| c == '\u{2588}'),
			"bottom 2-module quiet zone missing: {:?}",
			lines[lines.len() - 1]
		);
	}
}
