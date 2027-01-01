//! One picture's worth of already-decided facts.
//!
//! Everything here is past tense: the value has been scaled, the label has been
//! translated, the alarm has already fired. Nothing in this module can fail,
//! because every way of failing happened earlier — in the plan, on the bus, in
//! the decoder — and arrived here as an [`Option`].

/// One cell of a values page: a label, a number, a unit.
///
/// `value` is an [`Option`] and that is the most important type in this crate.
/// A cell whose channel has not answered draws a dash, never a zero. A number
/// the car never gave is the failure this whole project is built against, and on
/// a panel with no room for a footnote it matters more, not less.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Cell<'a> {
	/// Already in the reader's language. Ten characters at most in a four-column
	/// layout — see [`crate::render`], which reports an overrun rather than
	/// quietly clipping it.
	pub label: &'a str,
	/// Scaled, in the unit named by `unit`. `None` means the channel has not
	/// answered.
	pub value: Option<f32>,
	/// `"°C"`, `"bar"`, `"Nm"` — or empty, for a count.
	pub unit: &'a str,
	/// Places after the point. Boost wants two, a temperature wants none, and
	/// deciding per cell is cheaper than deciding per panel.
	pub decimals: u8,
	/// What the unit asked for, against what it got.
	///
	/// A pair the plan wrote down (`docs/dash/dash-toml.md`): boost commanded and
	/// boost measured. The difference is what a person can read at a glance; the two numbers
	/// side by side are two numbers to subtract while driving.
	pub deviation: Deviation,
	/// Draw this cell inverted — black on white.
	///
	/// This is how an alarm shows *which* cylinder. Filling the whole panel
	/// would lose exactly the thing the alarm view exists to say; inverting one
	/// cell keeps the label and the number, they simply swap with the ground.
	/// The alarm blinks it by setting this on alternate halves of a blink
	/// ([`Glass::inverted`](crate::screen::Glass::inverted)): each frame draws the half
	/// its clock is in.
	pub alarm: bool,
}

impl<'a> Cell<'a> {
	pub const fn new(label: &'a str, value: Option<f32>, unit: &'a str, decimals: u8) -> Self {
		Cell {
			label,
			value,
			unit,
			decimals,
			deviation: Deviation::None,
			alarm: false,
		}
	}

	pub const fn alarmed(mut self) -> Self {
		self.alarm = true;
		self
	}

	pub const fn with_deviation(mut self, deviation: Deviation) -> Self {
		self.deviation = deviation;
		self
	}
}

/// How far a channel is from the value its control unit asked for.
///
/// Three states and not an `Option<f32>`, because "this channel has no specified value" and
/// "it has one and nobody has answered yet" are different things on the glass: the first keeps
/// the cell's three lines, the second keeps four and draws a dash in the fourth. Collapsing
/// them would make the row jump the moment a setpoint stopped answering.
#[derive(Debug, Clone, Copy, PartialEq, Default)]
pub enum Deviation {
	/// The plan pairs this channel with nothing.
	#[default]
	None,
	/// It is paired, and one of the two has not answered.
	Unknown,
	/// `actual − specified`, in the cell's own unit.
	Value(f32),
}

/// What to draw.
pub enum Frame<'a> {
	/// Up to four cells across. The photograph's layout, and the one the
	/// per-cylinder screens use unchanged — one column per cylinder.
	Values { cells: &'a [Cell<'a>] },
	/// One channel: the value large on the left, its recent history on the right.
	Chart {
		cell: Cell<'a>,
		/// The vertical scale, **fixed**, from the plan.
		///
		/// Not autoscaled, and this is a decision rather than an omission.
		/// Autoscale lies twice: it turns a flat trace into drama, and the first
		/// outlier widens the range until a real collapse reads as flat. A boost
		/// trace that always fills the box says nothing at all.
		min: f32,
		max: f32,
		/// Oldest first, one per pixel column. Fewer samples than columns draws
		/// a shorter trace — never an invented point.
		samples: &'a [f32],
		/// How long one sample is — the poll period, in seconds.
		///
		/// The *window* the header prints is derived from it here rather than
		/// passed in, because only the renderer knows how many columns the plot
		/// got: one pixel is one poll, so a history deeper than the plot is wide
		/// has its oldest samples dropped, and a caller multiplying its whole
		/// history by the period prints a window twice what the screen shows.
		/// A window is printed at all because one nobody can see is a chart
		/// nobody can read — the same argument `watch/history.rs` makes for
		/// printing its own.
		seconds_per_sample: f32,
	},
	/// The board as a plain CAN adapter — the `dash` image's mode 2, `vagcan --slcan`:
	/// the host drives the pair and the panel says so instead of showing cells
	/// (`ARCHITECTURE.md`, "The dash" — USB cable).
	Adapter(Adapter),
	/// A connected BLE host holds active subscriptions and owns the CAN bus ("quiet OLED" mode):
	/// local panel polling pauses and the glass displays BLE/CAN host telemetry status.
	BleHost(BleHost),
}

/// The status strip across the top of a page (owner, 2026-10-19): the page's title in the
/// middle and the battery voltage at the left, in the rows [`STRIP_ROWS`](crate::render::STRIP_ROWS)
/// above the page, which is drawn in the rows under them; the right end is the [`Board`]'s, its
/// link runes and fault badge. Every values and chart page has one, the stopwatch page
/// included ([`Strip::NONE`]); the adapter screen has none ([`crate::render::draw_page`]).
///
/// Not part of [`Frame`], for the reason [`Board`] is not: every `Frame` literal stays valid.
#[derive(Debug, Clone, Copy, PartialEq, Default)]
pub struct Strip<'a> {
	/// The page's `title`, as the plan wrote it; empty for none. On a chart page it replaces
	/// the label in the chart's own header, which would otherwise say the same word twice.
	pub title: &'a str,
	pub volts: Volts,
}

/// The voltage in the strip, or not.
#[derive(Debug, Clone, Copy, PartialEq, Default)]
pub enum Volts {
	/// Not on this page: no `[strip] volts`, the page's `volts = false`, or the page shows the
	/// same channel as a cell already.
	#[default]
	Hidden,
	/// Shown: the reading in volts, `None` while the channel has not answered — drawn as the
	/// dash a cell draws for one, never a zero.
	Shown(Option<f32>),
}

impl Strip<'_> {
	/// No title and no voltage: a strip that holds only what the board says about itself — the
	/// stopwatch page's, and a plan page's that has neither.
	pub const NONE: Strip<'static> = Strip {
		title: "",
		volts: Volts::Hidden,
	};
}

/// What the board says about itself, drawn at the right end of the strip over whichever page
/// is up ([`crate::render::draw_page`]).
///
/// Not part of [`Frame`], and on purpose: a page is built from the plan and the car's
/// values, while these come from the board's own links — a different owner. It also keeps
/// every `Frame` literal the firmware writes today valid: a field added to a variant
/// would break each of them, and wiring these in is its own change. [`crate::draw`]
/// draws none of it: the frame alone, with no strip.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct Board {
	/// Which hosts are connected. Drawn as runes at the strip's right end, the plug left of the
	/// Bluetooth rune; the adapter screen draws none, its `SLCAN` already says the host is on
	/// the cable.
	pub links: Links,
	/// The bus traffic the adapter screen's main line shows. `None` until the board
	/// measures it, and drawn as `--`, never as a zero.
	pub rates: Option<Rates>,
	/// The car's stored fault codes, counted once after boot. Drawn as a warning triangle and
	/// the count in the strip, left of the link runes, on every values and chart page — alarm
	/// pages and the stopwatch included — with `?` for the number when the count failed, and
	/// not at all while there is no count or it is zero. Always on the strip's dark ground: an
	/// alarmed cell under the strip changes nothing in it. The adapter screen draws none, as it
	/// draws no link runes.
	pub faults: Option<Faults>,
}

/// What the board's one fault read found (`ARCHITECTURE.md`, "The dash").
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Faults {
	/// The count.
	Counted {
		/// Stored codes — confirmed, as `vagcan faults` counts them — across every unit that
		/// answered. None stored draws no badge.
		stored: u32,
		/// At least one of them is failing now: the badge is drawn inverted, dark on a lit
		/// ground. Steady, never blinking — blinking is an alarm's.
		failing_now: bool,
	},
	/// No count could be made: on the board, the gateway gave no list of its units, a list the
	/// board refused to walk, or no unit of the walk could be counted. The triangle with `?` for
	/// the number, laid out as a
	/// one-digit count, never inverted — nothing says a code fails now (owner, 2026-09-27).
	Failed,
}

/// Which hosts the board is serving.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct Links {
	/// A host on the USB cable.
	pub usb: bool,
	/// A host over BLE.
	pub ble: bool,
}

impl Links {
	pub const NONE: Links = Links { usb: false, ble: false };
}

/// Bits per second on the bus in each direction, as the board estimates them.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct Rates {
	/// What the host put on the bus.
	pub tx_bps: u32,
	/// What was taken off it.
	pub rx_bps: u32,
}

/// What the adapter screen shows.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Adapter {
	/// The open channel's bit rate in kbit/s; `None` while the channel is closed.
	pub kbit: Option<u32>,
	/// The channel is open listen-only: nothing is acknowledged and nothing sent.
	pub listen_only: bool,
	/// Frames taken off the bus.
	pub rx: u32,
	/// Frames the host put on the bus that completed.
	pub tx: u32,
	/// What went wrong: frames the ring had no room for, transmits refused,
	/// controller faults.
	pub errors: u32,
}

/// What the BLE host ("quiet OLED") screen shows while a connected BLE host owns the bus.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct BleHost {
	/// Active BLE subscriptions held by the connected host.
	pub subs: u8,
	/// BLE `Reading` frames sent per second; `None` until the first window closes.
	pub readings_per_s: Option<u32>,
	/// BLE GATT notifications sent per second; `None` until the first window closes.
	pub notifies_per_s: Option<u32>,
	/// CAN UDS exchanges per second; `None` until the first window closes.
	pub can_exch_per_s: Option<u32>,
}
