//! UTF-8 half-block QR code renderer for `vagcan export-profile --qr`.
//!
//! Renders a dark-native framed QR code (no white background patch) paired side-by-side
//! with profile metadata and a prominent clickable URL below. Pairs two vertical QR module
//! rows into each terminal row using Unicode half-blocks (` `, `▀`, `▄`, `█`) while staying
//! within 80 columns in both TTY colour and `NO_COLOR` / non-TTY modes.

use anyhow::Result;
use qrcodegen::{QrCode, QrCodeEcc};

/// Horizontal quiet zone in QR modules on each side of the symbol.
const QUIET_X: i32 = 2;

/// Vertical quiet zone in QR modules above and below the symbol (combined with one empty
/// framed row top and bottom for generous breathing room).
const QUIET_Y: i32 = 1;

/// Horizontal dark breathing room inside the rounded box border around the quiet zone.
const PAD_X: usize = 2;

/// Left margin before the framed QR block and the URL line below it.
const LEFT_INDENT: &str = "  ";

/// Gap between the right border of the QR frame and the side-by-side metadata column.
const SIDE_GAP: &str = "   ";

/// Frame title embedded in the top border of the QR box.
const FRAME_TITLE: &str = " scan to import ";

// Truecolor ANSI accents matching the vagcan dark UI palette.
const RST: &str = "\x1b[0m";
const FG_QR: &str = "\x1b[38;2;226;232;240m"; // #E2E8F0 soft off-white modules
const FG_FRAME: &str = "\x1b[38;2;71;85;105m"; // #475569 muted slate border
const FG_MUTED: &str = "\x1b[38;2;148;163;184m"; // #94A3B8 metadata & frame label
const FG_BOLD: &str = "\x1b[1;38;2;248;250;252m"; // #F8FAFC bright VIN heading
const FG_LINK: &str = "\x1b[1;4;38;2;56;189;248m"; // #38BDF8 bold underlined URL

/// A single styled line in the side-by-side metadata column next to the QR frame.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum SideLine {
	Bold(String),
	Muted(String),
	Blank,
}

fn encode_qr(payload: &str) -> Result<QrCode> {
	QrCode::encode_text(payload, QrCodeEcc::Low).map_err(|e| anyhow::anyhow!("QR code payload too long ({} bytes): {e}", payload.len()))
}

/// Build the raw half-block QR lines (light modules rendered as foreground glyphs on the
/// terminal's dark background) and return `(char_width, rows)`.
fn half_block_rows(qr: &QrCode) -> (usize, Vec<String>) {
	let size = qr.size();
	let w = size + 2 * QUIET_X;
	let h = size + 2 * QUIET_Y;
	let is_dark = |x: i32, y: i32| -> bool {
		let (mx, my) = (x - QUIET_X, y - QUIET_Y);
		mx >= 0 && my >= 0 && mx < size && my < size && qr.get_module(mx, my)
	};

	let mut rows = Vec::with_capacity((h as usize).div_ceil(2));
	let mut y = 0;
	while y < h {
		let mut line = String::with_capacity(w as usize * 3);
		for x in 0..w {
			let t = is_dark(x, y);
			let b = y + 1 < h && is_dark(x, y + 1);
			line.push(match (t, b) {
				(true, true) => '\u{2588}',
				(true, false) => '\u{2580}',
				(false, true) => '\u{2584}',
				(false, false) => ' ',
			});
		}
		rows.push(line);
		y += 2;
	}
	(w as usize, rows)
}

/// Build the rounded framed QR box lines (`╭── scan to import ──╮` ... `╰──╯`), with optional
/// ANSI colour styling. Every line has identical visual column width `frame_width`.
fn framed_qr_lines(qr: &QrCode, ansi: bool) -> (usize, Vec<String>) {
	let (qr_w, rows) = half_block_rows(qr);
	let inner_w = qr_w + PAD_X * 2;
	let pad = " ".repeat(PAD_X);
	let empty_inner = " ".repeat(inner_w);
	let right_dashes = "─".repeat(inner_w.saturating_sub(FRAME_TITLE.len() + 2));
	let bottom_dashes = "─".repeat(inner_w);

	let mut lines = Vec::with_capacity(rows.len() + 4);
	if ansi {
		lines.push(format!("{FG_FRAME}╭──{FG_MUTED}{FRAME_TITLE}{FG_FRAME}{right_dashes}╮{RST}"));
		lines.push(format!("{FG_FRAME}│{empty_inner}│{RST}"));
		for row in &rows {
			lines.push(format!("{FG_FRAME}│{pad}{FG_QR}{row}{RST}{pad}{FG_FRAME}│{RST}"));
		}
		lines.push(format!("{FG_FRAME}│{empty_inner}│{RST}"));
		lines.push(format!("{FG_FRAME}╰{bottom_dashes}╯{RST}"));
	} else {
		lines.push(format!("╭──{FRAME_TITLE}{right_dashes}╮"));
		lines.push(format!("│{empty_inner}│"));
		for row in &rows {
			lines.push(format!("│{pad}{row}{pad}│"));
		}
		lines.push(format!("│{empty_inner}│"));
		lines.push(format!("╰{bottom_dashes}╯"));
	}
	(inner_w + 2, lines)
}

/// Render `payload` as a standalone rounded dark-native UTF-8 half-block QR code.
///
/// When `ansi` is `false` (`NO_COLOR` or non-TTY), emits zero ANSI escape sequences.
pub fn render_qr(payload: &str, ansi: bool) -> Result<String> {
	let qr = encode_qr(payload)?;
	let (_, lines) = framed_qr_lines(&qr, ansi);
	let mut out = String::new();
	for line in &lines {
		out.push_str(LEFT_INDENT);
		out.push_str(line);
		out.push('\n');
	}
	Ok(out)
}

/// Render the combined dark-native framed QR code on the left with vertically centered
/// metadata lines on the right and a prominent clickable URL (plus optional extra footer
/// lines) cleanly below.
///
/// When `ansi` is `false` (`NO_COLOR` or non-TTY), emits zero ANSI escape sequences.
pub fn render_qr_card(payload: &str, side: &[SideLine], footer: &[String], ansi: bool) -> Result<String> {
	let qr = encode_qr(payload)?;
	let (_, frame_lines) = framed_qr_lines(&qr, ansi);
	let start = frame_lines.len().saturating_sub(side.len()) / 2;

	let mut out = String::new();
	out.push('\n');
	for (i, fline) in frame_lines.iter().enumerate() {
		out.push_str(LEFT_INDENT);
		out.push_str(fline);
		if i >= start && i - start < side.len() {
			match &side[i - start] {
				SideLine::Bold(text) if ansi => {
					out.push_str(SIDE_GAP);
					out.push_str(FG_BOLD);
					out.push_str(text);
					out.push_str(RST);
				}
				SideLine::Muted(text) if ansi => {
					out.push_str(SIDE_GAP);
					out.push_str(FG_MUTED);
					out.push_str(text);
					out.push_str(RST);
				}
				SideLine::Bold(text) | SideLine::Muted(text) => {
					out.push_str(SIDE_GAP);
					out.push_str(text);
				}
				SideLine::Blank => {}
			}
		}
		out.push('\n');
	}
	out.push('\n');
	if ansi {
		out.push_str(&format!("{LEFT_INDENT}{FG_LINK}{payload}{RST}\n"));
		for line in footer {
			out.push_str(&format!("{LEFT_INDENT}{FG_MUTED}{line}{RST}\n"));
		}
	} else {
		out.push_str(&format!("{LEFT_INDENT}{payload}\n"));
		for line in footer {
			out.push_str(&format!("{LEFT_INDENT}{line}\n"));
		}
	}
	Ok(out)
}

#[cfg(test)]
mod tests {
	use super::*;

	const SAMPLE_V3_URL: &str = "http://10.0.0.2:57285/p/SIMVIN00000000001?t=a1b2c3";
	const SAMPLE_V4_URL: &str = "http://192.168.100.200:54321/p/SIMVIN00000000001?t=a1b2c3";

	fn strip_ansi(s: &str) -> String {
		let mut out = String::with_capacity(s.len());
		let mut chars = s.chars().peekable();
		while let Some(ch) = chars.next() {
			if ch == '\x1b' && chars.peek() == Some(&'[') {
				chars.next();
				for c in chars.by_ref() {
					if c.is_ascii_alphabetic() {
						break;
					}
				}
			} else {
				out.push(ch);
			}
		}
		out
	}

	#[test]
	fn short_lan_url_encodes_as_compact_version_3_qr() {
		let qr = encode_qr(SAMPLE_V3_URL).expect("encodes");
		assert_eq!(qr.size(), 29, "50-byte /p/<VIN> URL should fit QR Version 3 (29x29)");
	}

	#[test]
	fn standalone_qr_has_uniform_rounded_frame_and_fits_80_columns() {
		for ansi in [true, false] {
			let rendered = render_qr(SAMPLE_V3_URL, ansi).expect("QR renders");
			if !ansi {
				assert!(!rendered.contains('\x1b'), "NO_COLOR output must contain zero ANSI escapes");
			} else {
				assert!(rendered.contains('\x1b'), "ANSI output should include styling escapes");
			}
			let lines: Vec<String> = rendered.lines().map(strip_ansi).collect();
			assert!(lines.len() >= 18);
			assert!(lines[0].starts_with(&format!("{LEFT_INDENT}╭──{FRAME_TITLE}")));
			assert!(lines[0].ends_with('╮'));
			assert!(lines.last().unwrap().starts_with(&format!("{LEFT_INDENT}╰")));
			assert!(lines.last().unwrap().ends_with('╯'));
			let expected_width = lines[0].chars().count();
			assert!(expected_width <= 80, "width {expected_width} exceeds 80 columns");
			for line in &lines {
				assert_eq!(line.chars().count(), expected_width, "non-uniform frame width: {line:?}");
			}
		}
	}

	#[test]
	fn side_by_side_card_fits_80_columns_for_v3_and_v4_and_honors_no_color() {
		let side = vec![
			SideLine::Bold("SIMVIN00000000001".to_string()),
			SideLine::Muted("ODIS SYNTH1 · schema v1".to_string()),
			SideLine::Blank,
			SideLine::Muted("15 units · 6463 channels".to_string()),
			SideLine::Muted("5205 fault texts · 6 dash pages".to_string()),
			SideLine::Blank,
			SideLine::Muted("Scan on phone (same Wi-Fi)".to_string()),
			SideLine::Muted("Ctrl-C ends it".to_string()),
			SideLine::Muted("--host <IP> if unreachable".to_string()),
		];

		for url in [SAMPLE_V3_URL, SAMPLE_V4_URL] {
			for ansi in [true, false] {
				let card = render_qr_card(url, &side, &[], ansi).expect("card renders");
				if !ansi {
					assert!(!card.contains('\x1b'), "NO_COLOR card must contain zero ANSI escapes");
				}
				assert!(card.contains(url), "card must contain transfer URL");
				assert!(card.contains("SIMVIN00000000001"), "card must contain VIN");
				for line in card.lines() {
					let visible_width = strip_ansi(line).chars().count();
					assert!(visible_width <= 80, "card line width {visible_width} exceeds 80 columns: {line:?}");
				}
			}
		}
	}
}
