//! The dash: reads the plan's channels off the car, draws them, and serves the
//! car over BLE.
//!
//! * **The bus** is one task, `can_task`, and one scheduler:
//!   [`vag_uds_client::schedule::Planner`]. The panel subscribes to the
//!   channels of the page on the glass at their own rates and to the rest at
//!   1 Hz; a BLE host's requests and subscriptions go through the same planner
//!   (`ARCHITECTURE.md`, "The dash"). One exchange is in flight at a time.
//! * **BLE** is always visible (owner, 2026-09-13/14): the board advertises from
//!   boot, accepts one central, serves it, and advertises again when it leaves.
//!   Two real profiles: **DIS** (0x180A, who this thing is) and **NUS**, the
//!   Nordic UART Service, which carries `dashcfg`'s text commands and the framed
//!   UDS link (`vag_uds_transport::link`) side by side. A host across the radio
//!   is not trusted, so every framed request passes the board's own guard
//!   (`vag_uds_client::guard`, `ARCHITECTURE.md` "The dash").
//! * **USB** carries the same framed link, for a host on the cable, which is trusted
//!   more (`Guard::cable`): a second client of the planner with a session of its own,
//!   beside the BLE one. The cable also carries `dashsim`'s `FRAME` and `BTN` lines and
//!   the log, and **one task writes it** (`usb_writer_task`), so no line lands inside
//!   a frame. What each incoming byte is, `vag_uds_client::console` decides.
//! * **Adapter mode** (`ARCHITECTURE.md`, "The dash" — USB cable): an slcan command line on the cable
//!   while no link client holds a session there makes the board a plain slcan adapter
//!   — `vagcan --slcan` — running `vag_dash_fw::slcan`, the standalone `slcan` image's
//!   bridge. The planner then sends nothing (its subscriptions stay), framed requests
//!   over either carrier are refused, and the panel shows the adapter's counters. It
//!   ends on `C`, or when the host's start-of-frame packets stop (the cable pulled).
//! * **Alarms** (`ARCHITECTURE.md`, "Permanent dash invariants"): every channel with an alarm in `dash.toml`
//!   (`alarm_max`, `alarm_min`, `drift_*`) is read at its rate on every page; past its
//!   bound the first values page showing it — else its chart page, the header for the cell —
//!   takes the glass with its cell blinking inverted (steady through the hold once the value
//!   is back), every other channel out on that page with it, and any press silences what is on the glass
//!   ([`vag_dash_render::screen`]). The adapter screen runs none.
//! * **Input** (`ARCHITECTURE.md`, "Permanent dash invariants" — input is commands): the plan's `[[button]]`s on GPIO 3, 4 and
//!   5, the cruise lever and `dashsim`'s presses each turn a press into a [`Command`]; every
//!   command goes through one queue
//!   ([`vag_dash_core::input`]) to one task, `control_task`, which applies it to the screen
//!   ([`Screen::command`]) and the settings. No input knows what a press does. The board's
//!   own BOOT and RESET buttons are not inputs (owner, 2026-09-27): `GPIO9` is left alone.
//!   The lever also closes the stopwatch — cruise taken, or its data missing over 3 s
//!   ([`Closer`]) — and that is no command: the bus task ends the mode directly
//!   ([`Screen::close_stopwatch`]).
//! * **The fault count** (`ARCHITECTURE.md`, "The dash"): once per boot, ten seconds in and once a plan unit
//!   has answered, the bus task reads the gateway's list of units and each unit's stored codes
//!   through the planner, in the background, never while the board's stopwatch is up or a host
//!   holds its timing channel, each exchange ending 2 s from its start, the send included
//!   ([`vag_dash_core::faults`]). The panel draws the count beside a triangle at the status
//!   strip's right end, `?` when there is no count; `state` says `faults=`.
//!
//! There is no Battery Service (0x180F). Phones show its level as the device's
//! battery, and this board has no battery and no reading of the rail (the
//! divider was retired), so anything it notified there would be invented — it
//! once was, a 100→0 ramp. It comes back only with a real measurement behind it.
//!
//! BLE is the `ble` feature, on by default. `--no-default-features` builds the dash with no
//! radio at all — for a board whose BLE controller does not start (2026-09-22,
//! `research/dash/can-bring-up.md` §9.13); every other part above runs unchanged.
//!
//! What none of these do is put the device in the phone's *Settings* list —
//! see `ARCHITECTURE.md` ("The dash" — BLE, always on). That needs HID-over-GATT and nothing else.

#![no_std]
#![no_main]
#![deny(
	clippy::mem_forget,
	reason = "mem::forget is generally not safe to do with esp_hal types, especially those \
    holding buffers for the duration of a data transfer."
)]

use alloc::vec::Vec;
#[cfg(feature = "ble")]
use bt_hci::controller::ExternalController;
use core::cell::RefCell;
use core::fmt::Write as _;
use core::sync::atomic::{AtomicBool, AtomicU8, AtomicU32, Ordering};
use embassy_executor::Spawner;
#[cfg(feature = "ble")]
use embassy_futures::join::join;
use embassy_futures::select::{Either, Either3, Either4, select, select3, select4};
use embassy_sync::blocking_mutex::Mutex as BlockingMutex;
use embassy_sync::blocking_mutex::raw::CriticalSectionRawMutex;
use embassy_sync::blocking_mutex::raw::NoopRawMutex;
use embassy_sync::channel::Channel;
use embassy_sync::mutex::Mutex;
use embassy_sync::signal::Signal;
use embassy_sync::waitqueue::MultiWakerRegistration;
use embassy_time::{Delay, Duration, Instant, Timer, with_timeout};
use esp_backtrace as _;
use esp_hal::Async;
use esp_hal::clock::CpuClock;
use esp_hal::gpio::{Input, InputConfig, Pull};
use esp_hal::gpio::{Level, Output, OutputConfig};
use esp_hal::peripherals::{GPIO1, GPIO3, GPIO4, GPIO5, GPIO6, TWAI0};
use esp_hal::spi::master::{Config as SpiConfig, Spi};
use esp_hal::time::Rate;
use esp_hal::timer::systimer::SystemTimer;
#[cfg(feature = "ble")]
use esp_hal::timer::timg::TimerGroup;
use esp_hal::twai::filter::SingleStandardFilter;
use esp_hal::twai::{BaudRate, StandardId, TwaiConfiguration, TwaiMode};
use esp_hal::usb_serial_jtag::{UsbSerialJtag, UsbSerialJtagRx, UsbSerialJtagTx};
#[cfg(feature = "ble")]
use esp_wifi::ble::controller::BleConnector;
use log::{info, warn};
use static_cell::StaticCell;
#[cfg(feature = "ble")]
use trouble_host::prelude::*;
#[cfg(feature = "ble")]
use vag_dash_core::ble_batch::{self, Batcher, PushOutcome, Urgency};
use vag_dash_core::bus_rate::{self, BusRate, ConsoleLine};
use vag_dash_core::exchange::{Ended, Heard, Timeouts, Waits};
use vag_dash_core::faults::{self, Count, Found, Hold, Line as FaultLine, Now};
use vag_dash_core::frames::FRAME_MS;
use vag_dash_core::input::{CommandQueue, Source};
use vag_dash_core::panel::Framebuffer;
use vag_dash_core::saving::{Flash, RunWrite, Saving};
use vag_dash_core::ssd1322::{self, Shown, Ssd1322};
use vag_dash_core::unit_check::{Action, Check, SILENT_AFTER, UnitCheck, part_answer};
use vag_dash_core::values::{STALE_MS, Slot, fresh_for_ms};
use vag_dash_fw::can::TwaiBackend;
use vag_dash_fw::config::{self, Config, Fitted, SavedAgainst};
use vag_dash_fw::plan::{ALARM_COUNT, BUTTON_COUNT, CHANNEL_COUNT, CHART_COUNT, PAGE_COUNT, PLAN, PLAN_ID, UNIT_COUNT};
use vag_dash_fw::slcan::{self, Adapter, CommandLine, Commands, Line, Packet, Port};
use vag_dash_fw::store::{Error as StoreError, Store};
use vag_dash_fw::ui::{Button, DEBOUNCE_MS, Press, Visibility};
use vag_dash_fw::usb;
use vag_dash_render::alarm::Slot as AlarmSlot;
use vag_dash_render::control::{self, Command, PinButton};
#[cfg(feature = "ble")]
use vag_dash_render::pages;
use vag_dash_render::plan::{Mode as ReadMode, Page, PartCheck, Timing};
use vag_dash_render::screen::{Change, Outcome, Screen};
use vag_dash_render::stalk::{Close, Closer, STALE_CLOSE_MS, Stalk, States};
use vag_dash_render::stopwatch::{self, Event as Lap, Phase, Stopwatch};
use vag_uds_can::{FilterFollower, IsoTpCan, StandardFilter};
use vag_uds_client::console::{self, Console, Ignored, Input as ConsoleInput, Mode};
use vag_uds_client::guard::{Guard, MAX_SUBSCRIPTIONS};
use vag_uds_client::identity::did;
use vag_uds_client::remote::{MAX_AWAITED, Session};
use vag_uds_client::schedule::{Answer, Budget, Class, Delivery, Miss, Next, Planner, ReqId, SubId, Unit, expects_no_answer};
use vag_uds_transport::link::{self, HelloReply, Message};
#[cfg(feature = "ble")]
use vag_uds_transport::link::{Piece, Reassembler};
use vag_uds_transport::{AsyncIsoTpTransport, CanId, TransportError};

extern crate alloc;

esp_bootloader_esp_idf::esp_app_desc!();

/// The name the phone shows. Kept in sync with the Wi-Fi AP so one device is
/// recognisable in both lists, and with `vag_dash_ble::BOARD_NAME`, by which the laptop
/// knows the board when its scan missed the scan response.
#[cfg(feature = "ble")]
const DEVICE_NAME: &str = "vagcan-dash";

/// One central at a time is all a dash needs.
#[cfg(feature = "ble")]
const CONNECTIONS_MAX: usize = 1;
/// Signalling + ATT.
#[cfg(feature = "ble")]
const L2CAP_CHANNELS_MAX: usize = 2;

/// The longest payload the UART service carries in one go.
///
/// This is the characteristic's *storage*, and it is the real limit: a write
/// longer than this is refused by the server with ATT `Invalid Offset` (0x07)
/// no matter how large the negotiated MTU is. macOS negotiates ATT MTU 251,
/// so 248 bytes are usable on the air; 244 leaves room for a framing header
/// and stays inside the MTU-255 packet pool.
#[cfg(feature = "ble")]
const UART_MTU: usize = 244;

/// The payload of one notification before the central has negotiated anything:
/// ATT's default MTU of 23 less the 3-byte notification header (Bluetooth Core,
/// Vol 3 Part F §3.2.8). The floor under [`notify_size`].
#[cfg(feature = "ble")]
const ATT_DEFAULT_PAYLOAD: usize = 20;

#[cfg(feature = "ble")]
type UartData = heapless::Vec<u8, UART_MTU>;

/// The GATT macro backs every characteristic with `[u8; T::MAX_SIZE]`, so the
/// type must have a bounded size. `&'static str` does not — its `MAX_SIZE` is
/// `usize::MAX` and the array fails to lay out. A `heapless::String` does.
#[cfg(feature = "ble")]
type DisString = heapless::String<16>;

#[cfg(feature = "ble")]
fn dis(s: &str) -> DisString {
	DisString::try_from(s).expect("DIS string too long")
}

#[cfg(feature = "ble")]
#[gatt_server]
struct Server {
	dis: DeviceInformationService,
	uart: NordicUartService,
}

/// 0x180A. Static strings, read-only — this is what "a profile" mostly is.
#[cfg(feature = "ble")]
#[gatt_service(uuid = service::DEVICE_INFORMATION)]
struct DeviceInformationService {
	#[characteristic(uuid = characteristic::MANUFACTURER_NAME_STRING, read, value = dis("vagcan"))]
	manufacturer: DisString,
	#[characteristic(uuid = characteristic::MODEL_NUMBER_STRING, read, value = dis("dash-c3"))]
	model: DisString,
	#[characteristic(uuid = characteristic::FIRMWARE_REVISION_STRING, read, value = dis("recon-0.1"))]
	firmware: DisString,
}

/// The Nordic UART Service. Note the direction names are from the *central's*
/// point of view, which is the usual source of confusion: `rx` is what the
/// phone writes to us, `tx` is what we notify back.
#[cfg(feature = "ble")]
#[gatt_service(uuid = "6e400001-b5a3-f393-e0a9-e50e24dcca9e")]
struct NordicUartService {
	#[characteristic(uuid = "6e400002-b5a3-f393-e0a9-e50e24dcca9e", write, write_without_response)]
	rx: UartData,
	#[characteristic(uuid = "6e400003-b5a3-f393-e0a9-e50e24dcca9e", read, notify)]
	tx: UartData,
}

/// Everything the configuration commands touch. One task owns it, so a
/// `RefCell` is the whole synchronisation story — no mutex, no static.
struct Settings {
	/// `None` when the board was flashed against the default partition table
	/// and has nowhere to keep anything. The panel still works; it just forgets.
	store: Option<Store>,
	config: Config,
	/// What of `config` flash does not hold: a change not saved, and a finished run in
	/// `config.last_run` waiting for a standstill or a `save` ([`store_run`]). Without it,
	/// "did that survive?" is answered by a reboot instead of by looking.
	saving: Saving,
}

/// Shared because several tasks touch it: `control_task` turns pages, the GATT
/// handler edits and saves. An **async** mutex, not a blocking one — a save
/// erases and writes a flash sector, and holding a critical section for that
/// long would stall the radio.
type Shared = Mutex<CriticalSectionRawMutex, Settings>;

static SETTINGS: StaticCell<Shared> = StaticCell::new();

/// The one scheduler of the bus, shared by the bus task and the BLE session.
///
/// A **blocking** mutex, held only for a planner call — a few map operations,
/// microseconds — and never across an `.await`. What waits on the bus waits
/// outside it.
type Bus = BlockingMutex<NoopRawMutex, RefCell<Planner>>;

static BUS: StaticCell<Bus> = StaticCell::new();

/// Raised by whoever gives the planner work while the bus task sleeps, so a
/// BLE request does not wait for the panel's next due read.
static BUS_WAKE: Signal<CriticalSectionRawMutex, ()> = Signal::new();

/// Raised by whatever changes what the panel's subscriptions follow, so the bus task re-reads
/// it: the page on the glass ([`ON_GLASS`]), the cursor, the lever's gate, the stopwatch's mode
/// and phase, whether the lever's unit answers, and a host's timing subscriptions. **The one
/// way the bus task learns of it** (`ARCHITECTURE.md`, "Permanent dash invariants"): every change raises it, so no
/// poll stands behind it — a change that does not raise it is the bug, not something a recheck
/// would catch a second later.
static PAGES_CHANGED: Signal<CriticalSectionRawMutex, ()> = Signal::new();

/// What the panel last drew, for the bus task, which reads the page on the glass in the
/// foreground: written by the panel each frame, raising [`PAGES_CHANGED`] when it moves.
#[derive(Clone, Copy, PartialEq, Eq)]
enum OnGlass {
	/// Before the first frame: the cursor's page, about to be drawn.
	Cursor,
	/// A plan page — the cursor's, or an alarm's during a takeover.
	Page(u8),
	/// The stopwatch: no page's cells are in the foreground, the speed is (`Plan::rates_in`).
	Stopwatch,
}

static ON_GLASS: BlockingMutex<CriticalSectionRawMutex, core::cell::Cell<OnGlass>> = BlockingMutex::new(core::cell::Cell::new(OnGlass::Cursor));

/// Raised whenever something a connected client would want to know changes.
static STATE_CHANGED: Signal<CriticalSectionRawMutex, ()> = Signal::new();

/// What the fault count found (`ARCHITECTURE.md`, "The dash"), for the panel's badge and `state`'s `faults=`:
/// `None` until it ends. Written by the bus task once, read by the panel every frame. A
/// `core::cell::Cell` (the panel's `Cell` is a cell of a page) behind a blocking mutex, held
/// for a copy of 12 bytes.
static FAULTS: BlockingMutex<CriticalSectionRawMutex, core::cell::Cell<Option<Found>>> = BlockingMutex::new(core::cell::Cell::new(None));

/// The bus's last closed window of [`bus_rate::WINDOW_MS`], for `state`'s `exch=`: `None` until
/// one closes in panel mode, and again while the board is an adapter. Written by the bus task
/// once a window, read by `state`; about 50 bytes, held for a copy. No push on a change: a client
/// polls it.
static BUS_RATE: BlockingMutex<CriticalSectionRawMutex, core::cell::Cell<Option<bus_rate::Window>>> = BlockingMutex::new(core::cell::Cell::new(None));

/// Publish what the fault count found, and tell a connected client once it changes.
fn publish_faults(found: Option<Found>) {
	if FAULTS.lock(|faults| faults.replace(found)) != found {
		STATE_CHANGED.signal(());
	}
}

/// Queue a line for the laptop, in [`usb::LINES`] with the log. Drops it if the queue
/// is full rather than waiting: a note is never worth stalling the thing it is
/// describing.
///
/// The USB port carries the frame stream, and **exactly one task may write to
/// it** (`usb_writer_task`): a log line printed from anywhere else lands in the middle
/// of a frame and destroys it. This is the same rule
/// ESP32-C3 bring-up established for Wi-Fi event handlers (`ARCHITECTURE.md`),
/// arrived at from the other direction: a callback may push to a channel; the
/// writing belongs to one task.
macro_rules! note {
    ($($arg:tt)*) => {
        vag_dash_fw::usb::say(format_args!($($arg)*))
    };
}

/// One framed-link client of the planner — the BLE connection, or the host on the USB
/// cable — as the bus task reaches it. Each has a session of its own.
struct Client {
	/// Answers to the session's raw exchanges, as the planner delivered them: the request,
	/// the answer, and the board's clock when it went out and when it arrived (a radio host
	/// is charged the time between). The session waits for one at a time, so **one
	/// slot** holds every answer it will read; one left over from a session that is gone is
	/// ignored by the next (S-F4: a raw answer keeps its full ~4.1 KB, so the queue is one
	/// deep, not four).
	answers: Channel<CriticalSectionRawMutex, Delivery, 1>,
	/// Planner deliveries for the session's subscriptions. **Drop semantics**
	/// (owner, 2026-09-14): a reading that finds this full is thrown away and
	/// counted in `dropped` — the next one is newer anyway, and a bus that waited
	/// for a host would starve the panel. In steady state every reading is at most
	/// `MAX_READING_BYTES`: a subscription whose reading is larger ends on its first
	/// delivery (`Session::deliver`, S-F4), so a big record is delivered once and never
	/// again — the 16 slots hold ~0.5 KB each rather than filling with ~4.1 KB records.
	readings: Channel<CriticalSectionRawMutex, Delivery, 16>,
	dropped: AtomicU32,
	/// What the session owns now, where the bus task can see it: a delivery for none
	/// of it is nobody's and is dropped there (`remote`).
	owned: BlockingMutex<CriticalSectionRawMutex, RefCell<Owned>>,
}

struct Owned {
	subs: heapless::Vec<SubId, MAX_SUBSCRIPTIONS>,
	/// `Session::awaited`: the exchanges whose answers are the session's.
	awaited: heapless::Vec<ReqId, MAX_AWAITED>,
	/// `Session::is_active`: while it holds, the USB console takes no slcan line.
	active: bool,
	/// `Session::queued_bytes`, for the reader that stops at `QUEUED_PDU_BYTES`.
	queued_bytes: usize,
}

impl Client {
	const fn new() -> Self {
		Client {
			answers: Channel::new(),
			readings: Channel::new(),
			dropped: AtomicU32::new(0),
			owned: BlockingMutex::new(RefCell::new(Owned {
				subs: heapless::Vec::new(),
				awaited: heapless::Vec::new(),
				active: false,
				queued_bytes: 0,
			})),
		}
	}

	/// Publish what `session` owns now. Held for a copy of at most
	/// [`MAX_SUBSCRIPTIONS`] ids. Called after every step of the session with no await
	/// in between, so the bus task never sees an exchange it has not been told is owned.
	fn publish(&self, session: &Session) {
		self.owned.lock(|owned| {
			let mut owned = owned.borrow_mut();
			owned.subs.clear();
			for id in session.subscriptions() {
				let _ = owned.subs.push(id);
			}
			owned.awaited.clear();
			for req in session.awaited() {
				let _ = owned.awaited.push(req);
			}
			owned.active = session.is_active();
			owned.queued_bytes = session.queued_bytes();
		});
	}

	fn queued_bytes(&self) -> usize {
		self.owned.lock(|owned| owned.borrow().queued_bytes)
	}

	fn owns(&self, sub: SubId) -> bool {
		self.owned.lock(|owned| owned.borrow().subs.contains(&sub))
	}

	fn awaits(&self, req: ReqId) -> bool {
		self.owned.lock(|owned| owned.borrow().awaited.contains(&req))
	}

	fn active(&self) -> bool {
		self.owned.lock(|owned| owned.borrow().active)
	}

	/// A new session: nothing queued for the last one is this one's, and drops counted
	/// before it subscribed anything are not its drops.
	fn reset(&self) {
		self.answers.clear();
		self.readings.clear();
		self.dropped.store(0, Ordering::Relaxed);
	}

	/// Say, on each doubling, that readings were dropped. `said` is the count last said.
	fn say_dropped(&self, carrier: &str, said: &mut u32) {
		let dropped = self.dropped.load(Ordering::Relaxed);
		if dropped != *said && dropped >= said.saturating_mul(2).max(1) {
			*said = dropped;
			note!("{carrier}: {dropped} reading(s) dropped — the link is slower than its subscriptions");
		}
	}
}

static BLE_CLIENT: Client = Client::new();
static USB_CLIENT: Client = Client::new();

/// Which of its two jobs the board is doing ([`Mode`] as a byte): read by the BLE and USB
/// sessions, the bus task, the panel and the writer, each without waiting for another.
static MODE: AtomicU8 = AtomicU8::new(MODE_PANEL);
const MODE_PANEL: u8 = 0;
const MODE_ADAPTER: u8 = 1;

/// Raised with every mode change, one per consumer: a signal wakes one waiter.
static MODE_FOR_BUS: Signal<CriticalSectionRawMutex, ()> = Signal::new();
static MODE_FOR_BLE: Signal<CriticalSectionRawMutex, ()> = Signal::new();
static MODE_FOR_USB: Signal<CriticalSectionRawMutex, ()> = Signal::new();

/// Raised when the cable host takes the board's timing channel (S-F3), so the BLE session
/// wakes to end its preempted subscription and tell its host — a BLE session with nothing
/// else live would otherwise not wake until its next event.
static TIMING_TAKEN: Signal<CriticalSectionRawMutex, ()> = Signal::new();

/// What a host asking for the bus in adapter mode is told.
const ADAPTER_MODE: &str = "the board is in adapter mode";

fn adapter_mode() -> bool {
	MODE.load(Ordering::Relaxed) == MODE_ADAPTER
}

fn set_mode(mode: Mode) {
	MODE.store(if mode == Mode::Adapter { MODE_ADAPTER } else { MODE_PANEL }, Ordering::Relaxed);
	MODE_FOR_BUS.signal(());
	MODE_FOR_BLE.signal(());
	MODE_FOR_USB.signal(());
	STATE_CHANGED.signal(());
}

/// Bytes the central wrote to the UART service, in arrival order. Small on
/// purpose: a full one holds the next write's ATT response back, which is the
/// host's back-pressure.
#[cfg(feature = "ble")]
static INBOX: Channel<CriticalSectionRawMutex, UartData, 4> = Channel::new();

/// What goes back to the central. One task notifies, so a framed message cut
/// into chunks is never interleaved with a text line.
#[cfg(feature = "ble")]
static OUTBOX: Channel<CriticalSectionRawMutex, Outgoing, 8> = Channel::new();

/// The bytes in `OUTBOX` and in the notifier's hands.
#[cfg(feature = "ble")]
static OUTBOX_BYTES: QueuedBytes = QueuedBytes::new();

/// Active BLE subscriptions held by the connected host (`0` outside quiet-OLED mode).
#[cfg(feature = "ble")]
static BLE_SUBS: AtomicU8 = AtomicU8::new(0);

/// BLE `Reading` frames sent to the central (for the quiet-OLED rate display).
#[cfg(feature = "ble")]
static BLE_READINGS: AtomicU32 = AtomicU32::new(0);

/// BLE GATT notifications sent to the central (for the quiet-OLED rate display).
#[cfg(feature = "ble")]
static BLE_NOTIFIES: AtomicU32 = AtomicU32::new(0);

/// CAN UDS exchanges completed in panel mode (for the quiet-OLED rate display).
#[cfg(feature = "ble")]
static CAN_EXCHANGES: AtomicU32 = AtomicU32::new(0);

/// Single-writer atomic increment: `riscv32imc` has no atomic compare-and-swap / `fetch_add`.
#[cfg(feature = "ble")]
fn bump(counter: &AtomicU32, delta: u32) {
	counter.store(counter.load(Ordering::Relaxed).wrapping_add(delta), Ordering::Relaxed);
}

#[cfg(feature = "ble")]
fn ble_subs() -> u8 {
	BLE_SUBS.load(Ordering::Relaxed)
}

#[cfg(feature = "ble")]
fn ble_host_active() -> bool {
	ble_subs() > 0
}

#[cfg(not(feature = "ble"))]
fn ble_host_active() -> bool {
	false
}

/// Publish what `session` owns and its active subscription count, toggling automatic quiet-OLED
/// mode whenever active BLE subscriptions cross `0 <-> >=1`.
#[cfg(feature = "ble")]
fn publish_ble(session: &Session) {
	BLE_CLIENT.publish(session);
	let count = session.subscription_count().min(usize::from(u8::MAX)) as u8;
	let was = BLE_SUBS.load(Ordering::Relaxed) > 0;
	BLE_SUBS.store(count, Ordering::Relaxed);
	let now = count > 0;
	if was != now {
		if now {
			note!("ble: host subscribed ({count}) — quiet OLED mode (panel polling paused)");
		} else {
			note!("ble: host subscriptions ended — panel polling resumed");
		}
		PAGES_CHANGED.signal(());
		STATE_CHANGED.signal(());
	}
}

/// Bytes one queue for a host may hold — sent and not yet written out — before the task
/// that fills it waits: back-pressure, nothing dropped. Per queue: `OUTBOX` (BLE) and
/// `USB_OUT` (the cable).
///
/// A queue counts eight items, and an item is a 20-byte text line or an encoded link frame
/// of up to 4.2 KB (`link::MAX_BODY` and its header): eight frames were 33.6 KB. Counted in
/// bytes a queue holds at most 8 KB, the item its writer is putting on the wire included:
/// an item goes past the cap only into an empty queue, and no item is larger than the cap.
/// Worst case per queue beside that: each task waiting to send holds its one encoded item —
/// a frame of 4.2 KB from the session on either carrier — so about 12.2 KB a queue, 24.4 KB
/// for both. Not measured.
const QUEUED_OUT_BYTES: usize = 8 * 1024;

/// A queue's bytes, counted from the send until its writer has put them on the wire
/// ([`QUEUED_OUT_BYTES`]).
struct QueuedBytes {
	/// Bytes counted, and the tasks waiting for room. Two senders to the cable's queue are
	/// two tasks, so not a `Signal`: it holds one waiter, and two would wake each other
	/// without end.
	state: BlockingMutex<CriticalSectionRawMutex, RefCell<(usize, MultiWakerRegistration<4>)>>,
}

impl QueuedBytes {
	const fn new() -> Self {
		QueuedBytes {
			state: BlockingMutex::new(RefCell::new((0, MultiWakerRegistration::new()))),
		}
	}

	/// Send `item`, of `bytes`, once they fit under the cap — an empty queue takes any item.
	/// Cancelled before the queue has it — a session ending while it waits — nothing is
	/// counted.
	async fn send<T, const N: usize>(&self, queue: &Channel<CriticalSectionRawMutex, T, N>, item: T, bytes: usize) {
		core::future::poll_fn(|cx| {
			self.state.lock(|state| {
				let (queued, waiting) = &mut *state.borrow_mut();
				if *queued == 0 || *queued + bytes <= QUEUED_OUT_BYTES {
					*queued += bytes;
					core::task::Poll::Ready(())
				} else {
					waiting.register(cx.waker());
					core::task::Poll::Pending
				}
			})
		})
		.await;
		let mut refund = Refund {
			counted: self,
			bytes,
			armed: true,
		};
		queue.send(item).await;
		refund.armed = false;
	}

	/// `bytes` are out of the writer's hands.
	fn written(&self, bytes: usize) {
		self.state.lock(|state| {
			let (queued, waiting) = &mut *state.borrow_mut();
			*queued = queued.saturating_sub(bytes);
			waiting.wake();
		});
	}

	/// The queue was cleared, and whatever its writer held is gone with it.
	#[cfg_attr(not(feature = "ble"), allow(dead_code))]
	fn clear(&self) {
		self.state.lock(|state| {
			let (queued, waiting) = &mut *state.borrow_mut();
			*queued = 0;
			waiting.wake();
		});
	}
}

/// Gives counted bytes back when a send is dropped before its queue took the item.
struct Refund<'a> {
	counted: &'a QueuedBytes,
	bytes: usize,
	/// Still the sender's: the queue has not taken the item.
	armed: bool,
}

impl Drop for Refund<'_> {
	fn drop(&mut self) {
		if self.armed {
			self.counted.written(self.bytes);
		}
	}
}

#[cfg(feature = "ble")]
enum Outgoing {
	/// One text line (`dashcfg` reply or `state` push): always immediate.
	Text(Vec<u8>),
	/// One encoded link frame with its ride-along urgency and whether it is a `Reading`.
	Frame { bytes: Vec<u8>, urgency: Urgency, is_reading: bool },
}

#[cfg(feature = "ble")]
impl Outgoing {
	fn bytes(&self) -> &[u8] {
		match self {
			Self::Text(bytes) | Self::Frame { bytes, .. } => bytes,
		}
	}

	fn urgency(&self) -> Urgency {
		match self {
			Self::Text(_) => Urgency::Immediate,
			Self::Frame { urgency, .. } => *urgency,
		}
	}

	fn is_reading(&self) -> bool {
		match self {
			Self::Text(_) => false,
			Self::Frame { is_reading, .. } => *is_reading,
		}
	}
}

/// `Visibility as u8`. An atomic rather than the mutex because the panel's link icons
/// read it every frame and must never wait for a flash write.
static VISIBILITY: AtomicU8 = AtomicU8::new(Visibility::Dark as u8);

/// Presses arriving from the panel simulator over USB, for `input_task`. What they ask for
/// goes through the same queue and the same `control_task` as every input's, so the rig
/// exercises the board's own path; a short press is `Command::Next`.
static REMOTE_PRESS: Signal<CriticalSectionRawMutex, Press> = Signal::new();

/// Every input's commands, to `control_task` ([`vag_dash_core::input`]): four wait at most,
/// and one that finds the queue full is dropped and said.
static COMMANDS: CommandQueue = CommandQueue::new();

/// Offer a command to `control_task`, never waiting: a full queue drops it, and says so.
fn send(source: Source, command: Command) {
	if !COMMANDS.offer(source, command) {
		note!(
			"{source}: {} dropped — {} commands are already waiting",
			command.name(),
			vag_dash_core::input::CAPACITY
		);
	}
}

/// A `[[button]]` of the plan on its pin: the input, pulled up, and the machine that
/// debounces it.
struct PinInput {
	pin: u8,
	input: Input<'static>,
	button: PinButton,
}

/// The plan's `[[button]]`s, one per entry of `PLAN.buttons`: in `.bss` rather than in the
/// input task's future, which the shared arena would hold. `None` for one the board could
/// not give its pin — which the image's build already refuses.
static PINS: StaticCell<[Option<PinInput>; BUTTON_COUNT]> = StaticCell::new();

/// The plan's alarms and what the glass showed last: polled by the panel every frame,
/// commanded by `control_task`. The page cursor is not in it — that stays
/// `Config::active_page`, passed in each time. A **blocking** mutex, held for one call and
/// never across an `.await`.
type ScreenCell = BlockingMutex<CriticalSectionRawMutex, RefCell<Screen<'static, [AlarmSlot; ALARM_COUNT]>>>;

static SCREEN: StaticCell<ScreenCell> = StaticCell::new();

/// The stopwatch page's machine (`ARCHITECTURE.md`, "The dash"): fed by the bus task one speed answer at a
/// time, drawn and reset by the panel task. In `.bss` rather than in either task's future,
/// where its few hundred bytes would come out of the shared arena. A **blocking** mutex,
/// held for one call.
type StopwatchCell = BlockingMutex<CriticalSectionRawMutex, RefCell<Stopwatch<'static>>>;

static STOPWATCH: StaticCell<StopwatchCell> = StaticCell::new();

fn visibility() -> Visibility {
	match VISIBILITY.load(Ordering::Relaxed) {
		1 => Visibility::Advertising,
		2 => Visibility::Connected,
		_ => Visibility::Dark,
	}
}

#[cfg(feature = "ble")]
fn set_visibility(v: Visibility) {
	VISIBILITY.store(v as u8, Ordering::Relaxed);
}

/// Which hosts the board is serving, for the icons at the status strip's right end: a host on the
/// cable that said Hello ([`USB_LINKED`]), and a BLE central connected
/// ([`Visibility::Connected`]), `dashcfg` included.
fn links() -> vag_dash_render::Links {
	vag_dash_render::Links {
		usb: USB_LINKED.load(Ordering::Relaxed),
		ble: visibility() == Visibility::Connected,
	}
}

/// The board's clock in milliseconds since boot — what the planner, the guard
/// and every timestamp sent to a host are on.
fn ms() -> u64 {
	Instant::now().as_millis()
}

#[esp_hal_embassy::main]
async fn main(spawner: Spawner) {
	// First: the log is queued for the one USB writer, never printed (`vag_dash_fw::usb`).
	vag_dash_fw::usb::init_logger();

	let peripherals = esp_hal::init(esp_hal::Config::default().with_cpu_clock(CpuClock::max()));
	esp_alloc::heap_allocator!(size: 72 * 1024);

	let timer0 = SystemTimer::new(peripherals.SYSTIMER);
	esp_hal_embassy::init(timer0.alarm0);

	// Reset reason, last panic, watchdog — armed here, before the radio, so a
	// hang during start-up reboots too. See `health.rs`.
	vag_dash_fw::health::init(spawner);

	// GPIO8, the SuperMini's blue LED, is the glass's SDIN (owner 2026-09-30, from GPIO7): the
	// LED flickers with the panel's data and says nothing of its own any more — the link icons
	// on the glass say what it said.
	// GPIO9, the SuperMini's BOOT button, is not configured: it is technical, not an input
	// (owner, 2026-09-27), and a strapping pin the ROM reads at reset.
	let pins = PINS.init(pin_buttons(peripherals.GPIO3, peripherals.GPIO4, peripherals.GPIO5));

	// The glass: an SSD1322 on SPI2 — SCLK `GPIO10`, SDIN `GPIO8`, D/C `GPIO0`, CS `GPIO20`,
	// RES `GPIO21` (`research/dash/can-bring-up.md`; CS and RES swapped by the owner, 2026-09-30, `.planning/DECISIONS.md`). The link is write-only, so a board with no
	// panel fitted runs the same: five pins driven into nothing.
	static OLED: StaticCell<Oled> = StaticCell::new();
	let oled = match Spi::new(peripherals.SPI2, SpiConfig::default().with_frequency(Rate::from_hz(ssd1322::CLOCK_HZ))) {
		Ok(spi) => {
			let spi = spi.with_sck(peripherals.GPIO10).with_mosi(peripherals.GPIO8).into_async();
			let pin = OutputConfig::default();
			let dc = Output::new(peripherals.GPIO0, Level::Low, pin);
			let cs = Output::new(peripherals.GPIO20, Level::High, pin);
			let res = Output::new(peripherals.GPIO21, Level::High, pin);
			Some(OLED.init(Oled::new(Ssd1322::new(spi, dc, cs, res))))
		}
		Err(_) => {
			warn!("glass: no SPI bus — the panel goes to the cable only");
			None
		}
	};

	// Which car this image is for, said once, before anything is asked of the
	// bus: a plan and a car that disagree is the first thing to look for.
	info!(
		"plan: VIN {}, {} unit(s), {} channel(s), {} page(s), {} alarm(s), labels in {:?}",
		PLAN.vin,
		PLAN.units.len(),
		PLAN.channels.len(),
		PLAN.pages.len(),
		PLAN.alarms.len(),
		PLAN.language
	);
	for unit in PLAN.units {
		info!("plan: unit {:03X}/{:03X} part {}", unit.request, unit.response, unit.part_number);
	}
	for button in PLAN.buttons {
		info!("plan: button on GPIO{} → {}", button.pin, button.action.name());
	}
	note!(
		"plan: VIN {} — {} unit(s), {} channel(s), plan {PLAN_ID:016x}",
		PLAN.vin,
		PLAN.units.len(),
		PLAN.channels.len()
	);

	// Settings are read before the radio starts: a panel that cannot find its
	// configuration should say so at boot, not when somebody connects.
	let settings: &'static Shared = SETTINGS.init(Mutex::new(open_settings()));
	let bus: &'static Bus = BUS.init(BlockingMutex::new(RefCell::new(Planner::new(Budget::board()))));
	let screen: &'static ScreenCell = SCREEN.init(BlockingMutex::new(RefCell::new(Screen::new(
		PLAN.alarms,
		PLAN.pages,
		[AlarmSlot::CLEAR; ALARM_COUNT],
		PLAN.stopwatch.is_some(),
	))));
	// With no `[stopwatch]` in the plan the machine is never fed: no press reaches the page.
	let stopwatch: &'static StopwatchCell = STOPWATCH.init(BlockingMutex::new(RefCell::new(match PLAN.stopwatch {
		Some(plan) => Stopwatch::new(plan.marks, plan.km_h_per_unit),
		None => Stopwatch::new(&[], 0.0),
	})));

	#[cfg(feature = "ble")]
	let rng = esp_hal::rng::Rng::new(peripherals.RNG);
	#[cfg(feature = "ble")]
	let timer1 = TimerGroup::new(peripherals.TIMG0);
	#[cfg(feature = "ble")]
	let wifi_init = esp_wifi::init(timer1.timer0, rng).expect("radio init");

	// The controller stays up for the life of the device. Tearing it down would
	// free ~46 KB and reintroduce the one allocation pattern that can fragment
	// this heap (see `ARCHITECTURE.md`, "Permanent dash invariants" — BLE, always on).
	#[cfg(feature = "ble")]
	let transport = BleConnector::new(&wifi_init, peripherals.BT);
	#[cfg(feature = "ble")]
	let controller: ExternalController<_, 20> = ExternalController::new(transport);

	// One driver owns the USB port: one task writes it (frames, answers, the log),
	// one reads it (the framed link, `dashsim`'s buttons, slcan lines). Nothing
	// else touches the peripheral while they run.
	let (usb_rx, usb_tx) = UsbSerialJtag::new(peripherals.USB_DEVICE).into_async().split();

	// Never `.ok()` a spawn: the arena is finite and a full one fails silently.
	if let Err(e) = spawner.spawn(usb_writer_task(usb_tx)) {
		warn!("SPAWN usb writer FAILED: {e:?}");
	}
	if let Err(e) = spawner.spawn(usb_reader_task(usb_rx)) {
		warn!("SPAWN usb reader FAILED: {e:?}");
	}
	if let Err(e) = spawner.spawn(usb_presence_task()) {
		warn!("SPAWN usb presence FAILED: {e:?}");
	}
	if let Err(e) = spawner.spawn(usb_session_task(bus)) {
		warn!("SPAWN usb session FAILED: {e:?}");
	}
	if let Err(e) = spawner.spawn(panel_task(settings, screen, stopwatch, oled)) {
		warn!("SPAWN panel FAILED: {e:?}");
	}
	if let Err(e) = spawner.spawn(control_task(settings, screen)) {
		warn!("SPAWN control FAILED: {e:?}");
	}
	if let Err(e) = spawner.spawn(input_task(pins)) {
		warn!("SPAWN input FAILED: {e:?}");
	}
	if let Err(e) = spawner.spawn(heap_task()) {
		warn!("SPAWN heap FAILED: {e:?}");
	}
	// The bus. GPIO1 reads the transceiver's RXD, GPIO6 drives its TXD — the
	// wiring is in `research/dash/can-bring-up.md`. The task builds the controller
	// itself, once per mode: filtered and in normal mode for the planner, as the
	// adapter's host asks for in adapter mode.
	let shared = Panel { settings, screen, stopwatch };
	if let Err(e) = spawner.spawn(can_task(peripherals.TWAI0, peripherals.GPIO1, peripherals.GPIO6, bus, shared)) {
		warn!("SPAWN can FAILED: {e:?}");
	}

	#[cfg(feature = "ble")]
	run(controller, settings, bus).await;
	// Without the radio every job is a spawned task; `main` only has to stay.
	#[cfg(not(feature = "ble"))]
	core::future::pending::<()>().await;
}

fn open_settings() -> Settings {
	match Store::open() {
		Ok(mut store) => {
			let (offset, len, used) = store.partition();
			info!("config partition at 0x{offset:06x}, {len} bytes ({used} in use: 2 slots)");
			// Flash's newest record may be a newer image's: this one runs on the record before
			// it, or on the defaults, and what it runs is then not what flash holds.
			let saving = Saving {
				unsaved: store.unreadable().is_some(),
				..Saving::default()
			};
			say_unreadable(&store);
			match store.load() {
				// A stored record saved against another plan is kept: brightness and the run
				// do not depend on the plan, and a page this plan does not have is the first
				// (`schema::fit`). Not `unsaved`: the next boot makes the same of the same
				// record, so what runs is what a reboot comes back to; the next write names
				// this plan. Until 2026-10-19 a record carried a copy of the plan's pages, and
				// any `dash.toml` change put brightness and the page back to the defaults.
				Ok(stored) => {
					let fitted = config::fit(stored);
					say_fitted(&fitted);
					info!("config loaded, newest generation {}: {:?}", store.generation(), fitted.config);
					Settings {
						store: Some(store),
						config: fitted.config,
						saving,
					}
				}
				Err(StoreError::Empty) => {
					info!("nothing this image reads is stored, running on defaults");
					Settings {
						store: Some(store),
						config: config::defaults(),
						saving,
					}
				}
				Err(e) => {
					warn!("config unreadable ({e:?}), running on defaults");
					// `unsaved`: flash may hold the owner's configuration, and RAM runs on the
					// defaults. Left saved, a run's write took the whole of RAM — the defaults —
					// over it (PR #12 review); unsaved, the run is added to what flash holds.
					Settings {
						store: Some(store),
						config: config::defaults(),
						saving: Saving {
							unsaved: true,
							..Saving::default()
						},
					}
				}
			}
		}
		Err(e) => {
			warn!("no settings storage ({e:?}) — changes will not survive a reboot");
			Settings {
				store: None,
				config: config::defaults(),
				saving: Saving::default(),
			}
		}
	}
}

/// Says what of a stored record this plan changed ([`Config::fit`]): saved against another
/// plan, or its page past this plan's pages. Notes, not `warn!`s: a note is a whole line of
/// its own between frames, where `dashsim` and a laptop's log show it.
fn say_fitted(fitted: &Fitted) {
	let kept = match fitted.page_reset {
		None => "brightness, page and last run kept",
		Some(_) => "brightness and last run kept",
	};
	match fitted.saved_against {
		SavedAgainst::This => {}
		SavedAgainst::Other(id) => note!("settings: saved against plan {id:016x}, this image runs plan {PLAN_ID:016x} — {kept}"),
		SavedAgainst::Unknown => note!("settings: saved by an image from before plans had an id — {kept}"),
	}
	if let Some(page) = fitted.page_reset {
		note!("settings: page {} is past this plan's {PAGE_COUNT} — showing page 1", u16::from(page) + 1);
	}
}

/// Says so when flash's newest record is one this image cannot read (`Store::unreadable`): a
/// newer image wrote it. Said at boot and on `load`; a stopwatch run is not written over it,
/// and only `save` is.
fn say_unreadable(store: &Store) {
	if let Some(version) = store.unreadable() {
		note!(
			"settings: flash's newest record, generation {}, is version {version} — a newer image's, which this one cannot read; running on the one before it or the defaults, and nothing writes over it on its own",
			store.generation()
		);
	}
}

/// The plan's `[[button]]`s on their pins, each an input with the pin's pull-up: a button to
/// GND reads low while it is pressed. A pin no button names is not touched — no pull-up,
/// nothing. The typed pins, no stolen peripheral: GPIO 3, 4 and 5 are the free ones
/// (`vag_dash_render::control::BUTTON_PINS`), and `vag_dash_fw::plan` refuses at build time
/// a plan naming another or one twice, so the last arm and a pin taken twice never happen.
fn pin_buttons(gpio3: GPIO3<'static>, gpio4: GPIO4<'static>, gpio5: GPIO5<'static>) -> [Option<PinInput>; BUTTON_COUNT] {
	let (mut gpio3, mut gpio4, mut gpio5) = (Some(gpio3), Some(gpio4), Some(gpio5));
	let pulled_up = InputConfig::default().with_pull(Pull::Up);
	core::array::from_fn(|i| {
		let plan = PLAN.buttons[i];
		let input = match plan.pin {
			3 => gpio3.take().map(|pin| Input::new(pin, pulled_up)),
			4 => gpio4.take().map(|pin| Input::new(pin, pulled_up)),
			5 => gpio5.take().map(|pin| Input::new(pin, pulled_up)),
			_ => None,
		};
		if input.is_none() {
			warn!("button on GPIO{}: the board has no input for it — not read", plan.pin);
		}
		input.map(|input| PinInput {
			pin: plan.pin,
			input,
			button: PinButton::new(plan.action),
		})
	})
}

/// Polls the plan's `[[button]]`s and takes `dashsim`'s presses, and sends what each press
/// asks for to `control_task`.
///
/// A pin button's press is its `action` ([`PinButton`]): debounced, one press per
/// [`PRESS_GAP_MS`](vag_dash_fw::ui::PRESS_GAP_MS), and a hold never repeats. `dashsim`'s
/// short press is [`Command::Next`] ([`control::remote`]); its long press asks for nothing,
/// and is only said. Its presses go through a button machine's gate too: taking a remote
/// press at face value is what turned one held space bar into a dozen page turns.
#[embassy_executor::task]
async fn input_task(pins: &'static mut [Option<PinInput>; BUTTON_COUNT]) -> ! {
	let mut gate = Button::new();
	loop {
		// With no pin to poll only `dashsim` wakes the task. With pins, half the debounce
		// interval: fast enough that no edge is missed, slow enough to be free.
		let remote = if BUTTON_COUNT == 0 {
			Some(REMOTE_PRESS.wait().await)
		} else {
			match select(Timer::after(Duration::from_millis(DEBOUNCE_MS / 2)), REMOTE_PRESS.wait()).await {
				Either::First(()) => None,
				Either::Second(press) => Some(press),
			}
		};
		let now = ms();
		match remote {
			Some(press) => {
				let press = gate.remote(press, now);
				if press == Some(Press::Long) {
					note!("dashsim: long press — nothing to do");
				}
				if let Some(command) = press.and_then(control::remote) {
					send(Source::Sim, command);
				}
			}
			None => {
				for pin in pins.iter_mut().flatten() {
					if let Some(command) = pin.button.poll(pin.input.is_low(), now) {
						send(Source::Pin(pin.pin), command);
					}
				}
			}
		}
	}
}

/// Applies every input's commands, one at a time, in the order they came: through the
/// screen ([`Screen::command`]) — which silences an alarm, turns the page, or turns the
/// stopwatch on or off — then the settings, the log line and the state push. `set page`
/// over BLE is not a command and does not come here.
#[embassy_executor::task]
async fn control_task(settings: &'static Shared, screen: &'static ScreenCell) -> ! {
	loop {
		let (source, command) = COMMANDS.next().await;
		let mut s = settings.lock().await;
		let before = s.config.active_page;
		let outcome = screen.lock(|cell| {
			let mut screen = cell.borrow_mut();
			if ble_host_active() && !adapter_mode() {
				screen.ble_host();
			}
			screen.command(command, &mut s.config.active_page, PAGE_COUNT)
		});
		if s.config.active_page != before {
			s.saving.changed();
		}
		// One-based: this line is read by a person, and "page 0 of 2" reads as no page at
		// all. The `state` line stays zero-based — it is a protocol.
		let (page, count) = (usize::from(s.config.active_page) + 1, PAGE_COUNT);
		drop(s);
		match outcome {
			Outcome::Paged => {
				note!("{source}: page {page} of {count}");
				STATE_CHANGED.signal(());
				PAGES_CHANGED.signal(());
			}
			Outcome::Silenced => note!("{source}: alarm silenced until its value comes back"),
			Outcome::StopwatchOn => {
				note!("{source}: the stopwatch");
				PAGES_CHANGED.signal(());
			}
			Outcome::StopwatchOff => {
				note!("{source}: back to page {page}");
				PAGES_CHANGED.signal(());
			}
			Outcome::NoStopwatch => note!("{source}: stopwatch — the plan has no [stopwatch]"),
			Outcome::StopwatchHeld => note!("{source}: {} does nothing while the stopwatch is up", command.name()),
			Outcome::Ignored => note!(
				"{source}: {} does nothing on the {} screen",
				command.name(),
				if adapter_mode() { "adapter" } else { "BLE host" }
			),
		}
	}
}

/// Prints the heap every fifteen seconds. The number that matters is not
/// `Current usage` but whether `Total allocated` drifts up while the workload
/// is unchanged: only turnover can fragment a first-fit heap.
#[embassy_executor::task]
async fn heap_task() -> ! {
	loop {
		Timer::after(Duration::from_secs(15)).await;
		info!("heap:\n{}", esp_alloc::HEAP.stats());
	}
}

#[cfg(feature = "ble")]
async fn run<C: Controller>(controller: C, settings: &'static Shared, bus: &'static Bus) {
	// A fixed random address keeps the device recognisable across reflashes.
	// A shipping device would derive this from its own MAC.
	let address = Address::random([0xf2, 0xa6, 0x1c, 0x11, 0x5e, 0xc3]);
	info!("BLE address = {address:?}");

	let mut resources: HostResources<DefaultPacketPool, CONNECTIONS_MAX, L2CAP_CHANNELS_MAX> = HostResources::new();
	let stack = trouble_host::new(controller, &mut resources).set_random_address(address);
	let Host { mut peripheral, runner, .. } = stack.build();

	let server = Server::new_with_config(GapConfig::Peripheral(PeripheralConfig {
		name: DEVICE_NAME,
		appearance: &appearance::power_device::GENERIC_POWER_DEVICE,
	}))
	.expect("gatt server");
	// The Device Information service is read over the air, never from Rust, so
	// nothing here reads `dis` and the dead-code lint says so. An `allow` cannot
	// quiet it: trouble-host's `#[gatt_server]` rebuilds the struct and drops
	// every attribute on it and its fields — which is how the one that stood on
	// the field stopped working unnoticed. Naming the field is the read.
	let _ = &server.dis;

	info!("heap after host build:\n{}", esp_alloc::HEAP.stats());

	// The radio's session, one for the board's life: a close frees a connection's
	// subscriptions and queue, never what its guard remembers (`guard` module docs, "Memory").
	let mut session = Session::new();
	let _ = join(ble_task(runner), async {
		// Always visible (owner, 2026-09-13: "мы можем видимость всегда включенной
		// держать … антенна всё равно далеко не бьёт"; 2026-09-14: zero friction).
		// There is no gate to open: the board advertises from boot, serves one
		// central, and advertises again as soon as it leaves. What a stranger in
		// range can do is what the guard allows, and that was accepted with it.
		loop {
			let advertiser = match start_advertising(DEVICE_NAME, &mut peripheral).await {
				Ok(a) => a,
				Err(e) => {
					set_visibility(Visibility::Dark);
					warn!("[adv] could not start: {e:?}");
					Timer::after(Duration::from_secs(1)).await;
					continue;
				}
			};
			set_visibility(Visibility::Advertising);
			info!("[adv] advertising as {DEVICE_NAME}");

			match advertiser.accept().await {
				Ok(conn) => match conn.with_attribute_server(&server) {
					Ok(conn) => {
						set_visibility(Visibility::Connected);
						info!("[adv] connected");
						serve(&server, &conn, settings, bus, &mut session).await;
						info!("[adv] connection over, advertising again");
					}
					Err(e) => warn!("[adv] attribute server: {e:?}"),
				},
				Err(e) => warn!("[adv] accept failed: {e:?}"),
			}
		}
	})
	.await;
}

/// Must run forever alongside everything else; it is the host's pump.
#[cfg(feature = "ble")]
async fn ble_task<C: Controller, P: PacketPool>(mut runner: Runner<'_, C, P>) {
	loop {
		if let Err(e) = runner.run().await {
			panic!("[ble_task] error: {e:?}");
		}
	}
}

#[cfg(feature = "ble")]
async fn start_advertising<'values, C: Controller>(
	name: &'values str,
	peripheral: &mut Peripheral<'values, C, DefaultPacketPool>,
) -> Result<Advertiser<'values, C, DefaultPacketPool>, BleHostError<C::Error>> {
	// 31 bytes is the whole budget. Flags (3) + name (2 + 11) leaves no room
	// for a 128-bit UUID (18), so the UART service UUID goes in the scan
	// response — which is exactly what the scan response is for.
	let mut adv_data = [0u8; 31];
	let adv_len = AdStructure::encode_slice(
		&[
			AdStructure::Flags(LE_GENERAL_DISCOVERABLE | BR_EDR_NOT_SUPPORTED),
			AdStructure::ServiceUuids16(&[service::DEVICE_INFORMATION.to_le_bytes()]),
			AdStructure::CompleteLocalName(name.as_bytes()),
		],
		&mut adv_data[..],
	)?;
	let mut scan_data = [0u8; 31];
	let scan_len = AdStructure::encode_slice(&[AdStructure::ServiceUuids128(&[NUS_UUID_LE])], &mut scan_data[..])?;

	peripheral
		.advertise(
			&Default::default(),
			Advertisement::ConnectableScannableUndirected {
				adv_data: &adv_data[..adv_len],
				scan_data: &scan_data[..scan_len],
			},
		)
		.await
}

/// 6e400001-b5a3-f393-e0a9-e50e24dcca9e, little-endian as the air format wants.
#[cfg(feature = "ble")]
const NUS_UUID_LE: [u8; 16] = [
	0x9e, 0xca, 0xdc, 0x24, 0x0e, 0xe5, 0xa9, 0xe0, 0x93, 0xf3, 0xa3, 0xb5, 0x01, 0x00, 0x40, 0x6e,
];

/// One connection, from accept to disconnect.
///
/// Four jobs, and the first one to end — the GATT event loop, on disconnect —
/// ends them all. Then the session is closed: the host's subscriptions leave
/// the planner (drop semantics) and the reassembler goes. The session itself is the
/// board's, `run` keeps one for every connection: its radio guard remembers what the
/// last host asked (`vag_uds_client::guard`, "Memory"), so a reconnect is no reset.
#[cfg(feature = "ble")]
async fn serve<P: PacketPool>(
	server: &Server<'_>,
	conn: &GattConnection<'_, '_, P>,
	settings: &'static Shared,
	bus: &'static Bus,
	session: &mut Session,
) {
	// Nothing from a previous connection is this one's.
	INBOX.clear();
	OUTBOX.clear();
	// The last connection's notifier may have ended with an item in its hands, uncounted out.
	OUTBOX_BYTES.clear();
	BLE_CLIENT.reset();
	info!("[gatt] ATT MTU {} at connect", conn.raw().att_mtu());

	select4(
		gatt_events(server, conn),
		notifier(server, conn),
		state_pushes(settings),
		uds_server(session, settings, bus),
	)
	.await;
	// The host is gone: what it wrote and nobody read yet is not sent to the car, the
	// exchange it has queued is cancelled, and its subscriptions leave the planner.
	INBOX.clear();
	OUTBOX.clear();
	OUTBOX_BYTES.clear();
	bus.lock(|planner| session.close(ms(), &mut planner.borrow_mut()));
	publish_ble(session);
	BUS_WAKE.signal(());
	// A timing channel it held is free again: a run's speed takes it back.
	PAGES_CHANGED.signal(());
}

/// How many timing subscriptions the planner holds, every client's — what a host's session step
/// is compared by ([`host_timing_moved`]).
fn timing_held(bus: &Bus) -> usize {
	bus.lock(|p| p.borrow().timing_subscriptions())
}

/// A host's session step moved the planner's timing subscriptions — the host took the board's
/// timing channel or let it go — so a run's speed yields to it or takes it back
/// ([`host_clock`]): the panel's subscriptions follow.
fn host_timing_moved(bus: &Bus, before: usize) {
	if timing_held(bus) != before {
		PAGES_CHANGED.signal(());
	}
}

/// The bytes of one notification: the negotiated ATT MTU less the 3-byte
/// header, never above the characteristic's storage ([`UART_MTU`]) and never
/// below ATT's default payload.
///
/// trouble-host 0.2.4 exposes the MTU as `Connection::att_mtu` and does not
/// clip a notification to it, so this is where it is kept. macOS asks for 251
/// at connect (the figure `UART_MTU`'s note records), which makes this 244.
#[cfg(feature = "ble")]
fn notify_size<P: PacketPool>(conn: &GattConnection<'_, '_, P>) -> usize {
	usize::from(conn.raw().att_mtu()).saturating_sub(3).clamp(ATT_DEFAULT_PAYLOAD, UART_MTU)
}

/// Writes into the UART characteristic, handed on as they came.
#[cfg(feature = "ble")]
async fn gatt_events<P: PacketPool>(server: &Server<'_>, conn: &GattConnection<'_, '_, P>) {
	let rx = &server.uart.rx;
	let reason = loop {
		match conn.next().await {
			GattConnectionEvent::Disconnected { reason } => break reason,
			GattConnectionEvent::Gatt { event } => {
				if let GattEvent::Write(e) = &event {
					if e.handle() == rx.handle {
						let mut chunk = UartData::new();
						let data = e.data();
						let _ = chunk.extend_from_slice(&data[..data.len().min(UART_MTU)]);
						// Awaited before the write is acknowledged: a host that
						// writes faster than the board reads is held at the ATT
						// layer instead of being queued without end. Raced against
						// the connection, because while this waits no event —
						// the disconnect included — is read, and a session left
						// open serves a host that is gone.
						if let Either::Second(()) = select(INBOX.send(chunk), gone(conn)).await {
							info!("[gatt] disconnected while the session was full");
							return;
						}
					}
				}
				// Dropping the event also replies, but the reply is the point,
				// so send it where it can be seen to fail.
				match event.accept() {
					Ok(reply) => reply.send().await,
					Err(e) => warn!("[gatt] reply failed: {e:?}"),
				}
			}
			_ => {}
		}
	};
	info!("[gatt] disconnected: {reason:?}");
}

/// How often a stalled write looks whether its connection is still there.
#[cfg(feature = "ble")]
const GONE_POLL: Duration = Duration::from_millis(50);

/// Resolves once the connection has dropped. Polled, because the event that says
/// so is the one `gatt_events` cannot read while it waits.
#[cfg(feature = "ble")]
async fn gone<P: PacketPool>(conn: &GattConnection<'_, '_, P>) {
	while conn.raw().is_connected() {
		Timer::after(GONE_POLL).await;
	}
}

/// One text line as the link carries it: its bytes and a `\n`, which is how a client
/// knows where a line cut into several notifications ends.
#[cfg(feature = "ble")]
fn text_line(text: &str) -> Vec<u8> {
	let mut line = Vec::with_capacity(text.len() + 1);
	line.extend_from_slice(text.as_bytes());
	line.push(b'\n');
	line
}

/// The one writer of notifications, using rate-aware ride-along batching ([`Batcher`]).
#[cfg(feature = "ble")]
async fn notifier<P: PacketPool>(server: &Server<'_>, conn: &GattConnection<'_, '_, P>) {
	let tx = &server.uart.tx;
	let mut said_mtu = 0;
	let mut carry: Option<Outgoing> = None;
	let mut batcher: Batcher<UART_MTU> = Batcher::new();

	let notify_chunk = async |bytes: &[u8]| {
		let mut out = UartData::new();
		let _ = out.extend_from_slice(bytes);
		if let Err(e) = tx.notify(conn, &out).await {
			// A chunk lost is a hole in the host's stream with nothing to say so: its
			// reassembler takes the next message's bytes for this one's rest, and a text
			// line runs into the next. A notification is not sent again, so the
			// connection ends — the host reconnects and says Hello — and the disconnect
			// ends `gatt_events`, and with it this session.
			note!("ble: a notification failed ({e:?}) — ending the connection, the host's stream has a hole");
			conn.raw().disconnect();
			core::future::pending::<()>().await;
		}
		bump(&BLE_NOTIFIES, 1);
	};

	loop {
		let size = notify_size(conn);
		if size != said_mtu {
			said_mtu = size;
			note!("ble: notifications of {size} bytes (ATT MTU {})", conn.raw().att_mtu());
		}

		// Obtain the next item (carried, immediately queued, or awaited with optional fallback deadline).
		let incoming = if let Some(item) = carry.take() {
			Some(item)
		} else if let Ok(item) = OUTBOX.try_receive() {
			Some(item)
		} else if batcher.should_flush(ms(), size) {
			None
		} else if let Some(deadline) = batcher.deadline_ms() {
			match select(OUTBOX.receive(), Timer::at(Instant::from_millis(deadline))).await {
				Either::First(item) => Some(item),
				Either::Second(()) => None,
			}
		} else {
			Some(OUTBOX.receive().await)
		};

		// Feed `incoming` into `batcher`, handling MTU overflow or oversize direct send.
		// Strict invariant: `OUTBOX_BYTES` equals `OUTBOX` + `carry` + `batcher`; bytes are
		// credited only after `tx.notify()` finishes, for the exact flushed byte length.
		if let Some(item) = incoming {
			match batcher.push(item.bytes(), item.urgency(), item.is_reading(), ms(), size) {
				PushOutcome::Accepted => {}
				PushOutcome::NeedFlushFirst => {
					carry = Some(item);
					let bytes = batcher.as_bytes();
					let len = bytes.len();
					let readings = u32::from(batcher.readings());
					for piece in link::chunks(bytes, size) {
						notify_chunk(piece).await;
					}
					if readings > 0 {
						bump(&BLE_READINGS, readings);
					}
					batcher.clear();
					OUTBOX_BYTES.written(len);
					continue;
				}
				PushOutcome::SendDirect => {
					// Batcher is empty and `item` exceeds `size` (e.g. initial state push at 20 B MTU
					// or a large Answer/Reading): cut at the notification size as before.
					let len = item.bytes().len();
					let is_reading = item.is_reading();
					for piece in link::chunks(item.bytes(), size) {
						notify_chunk(piece).await;
					}
					if is_reading {
						bump(&BLE_READINGS, 1);
					}
					OUTBOX_BYTES.written(len);
					continue;
				}
			}
		}

		// When ready to flush, opportunistically pack any already-queued OUTBOX items that fit
		// into the same notification (up to `size`) before sending.
		if batcher.should_flush(ms(), size) {
			while batcher.len() < size {
				let Ok(next) = OUTBOX.try_receive() else { break };
				match batcher.push(next.bytes(), next.urgency(), next.is_reading(), ms(), size) {
					PushOutcome::Accepted => {}
					PushOutcome::NeedFlushFirst | PushOutcome::SendDirect => {
						carry = Some(next);
						break;
					}
				}
			}
			let bytes = batcher.as_bytes();
			let len = bytes.len();
			let readings = u32::from(batcher.readings());
			for piece in link::chunks(bytes, size) {
				notify_chunk(piece).await;
			}
			if readings > 0 {
				bump(&BLE_READINGS, readings);
			}
			batcher.clear();
			OUTBOX_BYTES.written(len);
		}
	}
}

/// Pushes the state line: once on connecting, and again whenever `STATE_CHANGED` says the
/// board changed it on its own — an input turned the page, the board turned adapter or panel, a
/// run was kept or written. A client that has to poll to notice a page turn is a client that
/// shows the wrong thing most of the time.
#[cfg(feature = "ble")]
async fn state_pushes(settings: &Shared) {
	loop {
		let line = text_line(&state_line(settings).await);
		let bytes = line.len();
		OUTBOX_BYTES.send(&OUTBOX, Outgoing::Text(line), bytes).await;
		STATE_CHANGED.wait().await;
	}
}

/// Requests in flight in the session past which the board stops reading the
/// link, so the host waits at the ATT layer. A host that awaits each answer
/// never has more than one.
const SESSION_QUEUE_MAX: usize = 4;

/// PDU bytes one carrier's host may have waiting on the board — in its session, and for
/// the cable in `USB_MESSAGES` too — past which the board stops reading that carrier.
/// Back-pressure: nothing is dropped, the host waits.
///
/// Worst case for one carrier's host, all the queues it can pin at once on the 72 KB heap
/// (not measured: the bench was down when this was written):
///
/// - **inbound**, sending nothing but 4095-byte requests: under this cap (4 KB) when a read
///   is allowed, plus the request that read completes (4 KB), the reassembler's frame in
///   progress (4.2 KB), and the one exchange the planner holds (4 KB) — about 16.5 KB;
/// - **outbound** ([`QUEUED_OUT_BYTES`], 8 KB) plus the one encoded item the notifier/writer
///   holds (4.2 KB) — about 12 KB;
/// - **answers** ([`Client::answers`]), one raw answer of up to 4.1 KB;
/// - **readings** ([`Client::readings`]), 16 records each capped at `MAX_READING_BYTES`
///   (`Session::deliver` ends a bigger one, S-F4) — about 8 KB.
///
/// About 41 KB for one carrier, ~57 KB for both at once (only one holds a full raw answer at
/// a time), beside the radio stack's share. The readings and answers queues are the S-F4
/// additions; before them this counted only the inbound side.
const QUEUED_PDU_BYTES: usize = 4096;

/// The PDU bytes a message brings.
fn pdu_bytes(message: &Message) -> usize {
	match message {
		Message::Request(request) => request.pdu.len(),
		_ => 0,
	}
}

/// When a session with nothing to wake for wakes anyway: an hour away, not
/// `Instant::MAX` — an alarm that far out is a question for the time driver a session
/// loop does not need to ask.
fn session_wake(session: &Session) -> Instant {
	session.wake_at().map_or(Instant::now() + Duration::from_secs(3600), Instant::from_millis)
}

/// The link's two protocols over BLE: `dashcfg`'s text commands, answered as before,
/// and framed UDS messages, through the session.
#[cfg(feature = "ble")]
async fn uds_server(session: &mut Session, settings: &'static Shared, bus: &'static Bus) {
	let client = &BLE_CLIENT;
	let mut reassembler = Reassembler::with_max_body(console::MAX_HOST_BODY);
	let mut dropped_said = 0;
	loop {
		let wake = session_wake(session);
		let full = session.queued() >= SESSION_QUEUE_MAX || session.queued_bytes() >= QUEUED_PDU_BYTES;
		let inbox = async {
			if full {
				core::future::pending::<()>().await;
			}
			INBOX.receive().await
		};
		let event = select3(
			select4(inbox, client.answers.receive(), client.readings.receive(), Timer::at(wake)),
			MODE_FOR_BLE.wait(),
			// The cable took this session's timing channel (S-F3): wake to poll, which ends
			// the preempted subscription and tells the host why.
			TIMING_TAKEN.wait(),
		)
		.await;
		let timing = timing_held(bus);
		let out = match event {
			Either3::First(Either4::First(chunk)) => {
				let mut out = Vec::new();
				for piece in reassembler.push(&chunk) {
					match piece {
						Piece::Text(bytes) => {
							let line = text_line(&command(settings, &bytes).await);
							let bytes = line.len();
							OUTBOX_BYTES.send(&OUTBOX, Outgoing::Text(line), bytes).await;
						}
						Piece::Message(message) => out.extend(take_message(session, bus, message)),
						Piece::Error(e) => note!("ble: a malformed frame from the host was dropped: {e}"),
					}
				}
				out
			}
			Either3::First(Either4::Second(delivery)) => bus.lock(|p| session.answered(&mut p.borrow_mut(), &delivery)),
			Either3::First(Either4::Third(delivery)) => {
				let mut out = Vec::new();
				let now = ms();
				bus.lock(|p| {
					let mut planner = p.borrow_mut();
					if let Some(msg) = session.deliver(now, &mut planner, &delivery) {
						out.push(msg);
					}
					// Drain every reading already queued from the same multi-DID CAN answer
					// so they enter OUTBOX together and coalesce into one BLE notification.
					while let Ok(more) = client.readings.try_receive() {
						if let Some(msg) = session.deliver(now, &mut planner, &more) {
							out.push(msg);
						}
					}
				});
				out
			}
			Either3::First(Either4::Fourth(())) | Either3::Third(()) => bus.lock(|p| session.poll(ms(), &mut p.borrow_mut())),
			Either3::Second(()) => mode_changed(session, bus),
		};
		// Whatever the session did may have given the planner work, and changed which
		// subscriptions are its. The radio never takes the timing channel from a run (it is
		// refused while one holds it), so a count that moved is all the panel needs to hear.
		publish_ble(session);
		BUS_WAKE.signal(());
		host_timing_moved(bus, timing);
		let min_period = session.min_period_ms();
		for message in out {
			let (urgency, is_reading) = match &message {
				Message::Reading(r) => {
					let meta = session.subscription(r.sub);
					let is_err = matches!(r.outcome, link::Outcome::Refused(_) | link::Outcome::BusError(_));
					let urgency = ble_batch::reading_urgency(
						meta.map(|m| m.period_ms),
						meta.is_some_and(|m| m.priority == link::Priority::Timing),
						min_period,
						is_err,
					);
					(urgency, true)
				}
				_ => (Urgency::Immediate, false),
			};
			match link::encode(&message) {
				Ok(frame) => {
					let bytes = frame.len();
					OUTBOX_BYTES
						.send(
							&OUTBOX,
							Outgoing::Frame {
								bytes: frame,
								urgency,
								is_reading,
							},
							bytes,
						)
						.await;
				}
				Err(e) => note!("ble: an answer for the host did not encode: {e}"),
			}
		}
		client.say_dropped("ble", &mut dropped_said);
	}
}

/// One framed message from a host, on either carrier.
///
/// A Hello starts the session over — whatever an earlier host left on this carrier is
/// closed, except what the radio guard remembers — and is answered with what this image
/// is. In adapter mode everything that would reach the bus is refused, and says why.
fn take_message(session: &mut Session, bus: &Bus, message: Message) -> Vec<Message> {
	bus.lock(|p| {
		let mut planner = p.borrow_mut();
		match message {
			Message::Hello => {
				session.close(ms(), &mut planner);
				alloc::vec![hello_reply()]
			}
			message if adapter_mode() => session.push_refused(ms(), &mut planner, message, ADAPTER_MODE),
			message => session.push(ms(), &mut planner, message),
		}
	})
}

/// The board changed mode: entering adapter mode refuses what the session's host waits
/// for. Its subscriptions stay, and resume with the bus.
fn mode_changed(session: &mut Session, bus: &Bus) -> Vec<Message> {
	match adapter_mode() {
		true => bus.lock(|p| session.refuse_pending(&mut p.borrow_mut(), ADAPTER_MODE)),
		false => Vec::new(),
	}
}

/// What this image is, for a Hello.
fn hello_reply() -> Message {
	Message::HelloReply(HelloReply {
		image: "dash".into(),
		version: env!("CARGO_PKG_VERSION").into(),
		plan: Some(PLAN_ID),
	})
}

/// `chart` or `values`, as `state` and `get` name a page's kind.
#[cfg(feature = "ble")]
fn kind_of(page: &Page) -> &'static str {
	match page {
		Page::Chart { .. } => "chart",
		Page::Values { .. } => "values",
	}
}

/// The longest line [`state_line`] writes: every key at its widest — a `u8` page and count,
/// a `u32` generation, the plan's id, the longest mode (`ble-host`), the fault count's two `u32`s and its
/// units, the bus's rate at its cap, a values page of
/// [`MAX_VALUE_CELLS`](vag_dash_render::plan::MAX_VALUE_CELLS) five-digit cells: 235 bytes.
#[cfg(feature = "ble")]
const STATE_LINE_LONGEST: usize = "state page=255/255 brightness=255 unsaved=1 run_pending=1 gen=4294967295".len()
	+ " plan=0123456789abcdef".len()
	+ " mode=ble-host".len()
	+ faults::STATE_LONGEST
	+ bus_rate::STATE_LONGEST
	+ " kind=values cells=[".len()
	+ vag_dash_render::plan::MAX_VALUE_CELLS * "65535".len()
	+ (vag_dash_render::plan::MAX_VALUE_CELLS - 1) * ", ".len()
	+ "]".len();
// `state_line` writes into a `heapless::String<UART_MTU>`, and what does not fit is dropped by
// its `let _ = write!`: a longer line would lose its end. (The notifier cuts a line into
// notifications of the negotiated size itself.)
#[cfg(feature = "ble")]
const _: () = assert!(STATE_LINE_LONGEST <= UART_MTU, "the state line must fit the UART characteristic");

/// Renders the one line that describes the device completely enough for a
/// client to draw its own view of it.
#[cfg(feature = "ble")]
async fn state_line(settings: &Shared) -> heapless::String<UART_MTU> {
	let mut out: heapless::String<UART_MTU> = heapless::String::new();
	let s = settings.lock().await;
	let _ = write!(
		out,
		"state page={}/{} brightness={} unsaved={} run_pending={} gen={}",
		s.config.active_page,
		PAGE_COUNT,
		s.config.brightness,
		u8::from(s.saving.unsaved),
		// A finished run only RAM holds, lost at power-off: `unsaved=0` alone said "saved"
		// over it (PR #12 review). `dashcfg` skips a key it does not know.
		u8::from(s.saving.run_pending),
		s.store.as_ref().map_or(0, Store::generation)
	);
	// Which plan the image was built with: what `vagcan dev dash build` printed for it.
	let _ = write!(out, " plan={PLAN_ID:016x}");
	// Which job the board is doing: `dashcfg` ignores keys it does not know, and over
	// BLE this is how a person sees that the cable made the board an adapter or that a
	// BLE host owns the bus in quiet-OLED mode.
	let mode = if adapter_mode() {
		"adapter"
	} else if ble_host_active() {
		"ble-host"
	} else {
		"panel"
	};
	let _ = write!(out, " mode={mode}");
	// The fault count: `faults=9 failing=1 units=17/18`, `faults=?`, or `faults=-` until it ends
	// (`ARCHITECTURE.md`, "The dash").
	let _ = write!(out, "{}", faults::State(FAULTS.lock(|faults| faults.get())));
	// The bus's exchanges a second and how long an answered one takes, over the last window
	// (`bus_rate.rs`): the per-exchange time the build's bus estimate waits for.
	let _ = write!(out, "{}", bus_rate::StateKeys(BUS_RATE.lock(|r| r.get())));
	if let Some(page) = PLAN.pages.get(usize::from(s.config.active_page)) {
		let _ = write!(out, " kind={} cells={:?}", kind_of(page), pages::cells(page));
	}
	out
}

/// How old a value may be and still be shown: the store's [`STALE_MS`]
/// (`vag_dash_core::values`), and a slow channel's three periods past it
/// ([`fresh_for_ms`]).
const STALE: Duration = Duration::from_millis(STALE_MS);

/// One slot per plan channel ([`Slot`]: the last thing the car said about it, and when) — the
/// whole of what the bus task tells the panel task. Sized by the plan, so a channel the plan does not have has nowhere to
/// be stored, which is the same property `config.rs` has for cells.
static VALUES: Mutex<CriticalSectionRawMutex, [Slot; CHANNEL_COUNT]> = Mutex::new([Slot::EMPTY; CHANNEL_COUNT]);

/// How long an answer may take to start: its single frame, or the first frame of a multi-frame
/// answer. A unit that is there answers a read in milliseconds; this is also what a silent
/// unit costs the bus per attempt, so it stays short. 500 ms rather than the 300 the
/// round-robin used: room for a unit behind the gateway. The rest of a multi-frame answer is
/// not in it: each consecutive frame has ISO 15765-2's N_Cr from the one before
/// (`vag_uds_can::isotp`), all of them [`ANSWER_TAIL`]. Until 2026-10-28 this covered every
/// frame together, and slow units' long fault lists — `19 02 FF` to a climate unit and an
/// infotainment unit, 127 and 169 codes, 748 and 979 ms whole through a host's own ISO-TP —
/// came back through the board as no answer.
const RESPONSE_TIMEOUT: core::time::Duration = core::time::Duration::from_millis(vag_dash_core::exchange::RESPONSE_TIMEOUT_MS);
// The stopwatch aborts a run whose speed has not answered for `SILENCE_MS`. Between two
// speed answers two other reads may each hold the bus for a whole `RESPONSE_TIMEOUT` (the
// exchange on the bus when the speed came due, and a silent unit's read of the panel's floor,
// which goes ahead of a run's speed), and the speed may be read as slowly as
// `SLOWEST_SPEED_PERIOD_MS`. A silence threshold under that aborts a run whose speed never
// missed (PR #12 review): lengthening this timeout means lengthening that.
//
// The bound above is on reads that do not answer: a silent unit's read ends at this timeout.
// An answer that started inside it runs to its end, as a `78` run does: the panel's own reads
// are a frame or a few, done in milliseconds; a host's long fault list from a slow unit, asked
// during a run, can hold the bus for up to a second and abort the run, as its `78` could.
//
// A speed read that ends busy (`Answer::Busy`: a late answer to an earlier request on its id,
// and its own answer later than `RESPONSE_TIMEOUT`) is one of those two timeouts: it holds the
// bus as a silent read does, in the place of the exchange that was on the bus when the speed
// came due. It adds no backoff — the planner waits for a unit a run is timing only from its
// second `Busy` in a row (review round 4: the 250 ms it waited after the first pushed the gap
// to 1.6–1.8 s beside a silent page unit; `crates/dash/vag-dash-core/tests/stopwatch_silence.rs` holds
// it under the silence). A busy speed read, an exchange already out and a silent unit of the
// floor in one gap are three, a bus in trouble, as three silent units are: the run aborts. One
// unit that has just gone silent can be two of the three: its first backoff (250 ms) is shorter
// than a gap, so its first two reads can land in one — a page unit read at 100 ms and again at
// 1100 ms around a busy speed read leaves a 1550 ms gap, and the run aborts, with or without
// the free first `Busy` (review round 5).
//
// The fault count's exchanges hold the bus for up to `faults::DEADLINE_MS`, longer than the
// silence, and still never fall between two speed answers of a run: none starts while the
// stopwatch is up (`Count::step`), and one already out when it opens ends before the stopwatch
// can arm — the mode's turn resets it, and it arms only after `ARMING_HOLD_MS` of standstill
// answers, none of which come while the count's exchange holds the bus.
const _: () = assert!(
	stopwatch::SILENCE_MS as u128 > 2 * RESPONSE_TIMEOUT.as_millis() + stopwatch::SLOWEST_SPEED_PERIOD_MS as u128,
	"the stopwatch's silence must outlast two answer timeouts and a period of the speed"
);
/// How long a request that suppressed its positive response (`3E 80`, `10 81`) waits
/// for the refusal that is its only possible answer. ISO 14229-2's default
/// P2server_max is 50 ms; three times that leaves room for a unit behind the gateway.
const SUPPRESSED_WAIT: core::time::Duration = core::time::Duration::from_millis(150);
/// After `7F xx 78` (response pending), how long to wait for the next answer:
/// ISO 14229-2's default P2*server_max, 5000 ms.
const PENDING_WAIT: Duration = Duration::from_secs(5);
/// The most a run of `7F xx 78` may hold the bus, all of them together. Past it
/// the exchange is no answer and the next one goes out. Twice P2*: one unit's
/// slow operation, not an open-ended one — the panel waits while it lasts.
const PENDING_DEADLINE: Duration = Duration::from_secs(10);
/// The transmit side of an exchange. The transport's receive has its own
/// deadline; its send has none, and what every state of the controller does to
/// a transmit future is not this loop's to find out — so it gets one, and past
/// it the request is dropped (which aborts the transmission).
const SEND_DEADLINE: Duration = Duration::from_secs(1);
/// How long an answer that started in time may run on, all its consecutive frames together.
/// Each frame has N_Cr (1 s) on its own, so a whole 4095-byte answer at that pace would hold the
/// bus for minutes; this caps one answer as [`PENDING_DEADLINE`] caps a run of `78`s — one unit's
/// slow answer, not an open-ended one. A long fault list from a slow unit takes about a second.
const ANSWER_TAIL: Duration = PENDING_DEADLINE;
/// After a bus-off, before the restarted controller is asked anything.
const BUS_OFF_GAP: Duration = Duration::from_secs(1);
/// The waits above, as every exchange's [`Waits`] reads them.
const TIMEOUTS: Timeouts = Timeouts {
	answer_ms: RESPONSE_TIMEOUT.as_millis() as u64,
	tail_ms: ANSWER_TAIL.as_millis(),
	suppressed_ms: SUPPRESSED_WAIT.as_millis() as u64,
	pending_wait_ms: PENDING_WAIT.as_millis(),
	pending_deadline_ms: PENDING_DEADLINE.as_millis(),
};

/// The acceptance filter for the plan's own answer ids; `None` when the plan
/// polls nobody, since a filter matching nothing would be the same silence with
/// a harder-to-find cause. See [`vag_uds_can::filter`] for why a filter at all.
fn plan_filter() -> Option<StandardFilter> {
	StandardFilter::covering(PLAN.units.iter().map(|unit| unit.response))
}

/// The same filter in esp-hal's type: one ESP32 "single standard" filter, an
/// 11-bit code and, in this API's direction, a mask whose set bits are the ones
/// that must match. Data frames only: nothing in UDS is remote-transmission.
fn twai_filter(filter: StandardFilter) -> Option<SingleStandardFilter> {
	Some(SingleStandardFilter::new_from_code_mask(
		StandardId::new(filter.code)?,
		StandardId::new(filter.must_match)?,
		// RTR clear, and that much is insisted on.
		false,
		true,
		// Any payload: the first two bytes are an ISO-TP header, not a key.
		[0, 0],
		[0, 0],
	))
}

/// Moves the controller's filter, and says so the first time with what it cost.
///
/// esp-hal `=1.0.0-rc.0` sets a filter only in reset mode: `stop()` enters it,
/// `set_filter` stores the value, `start()` writes it to the acceptance
/// registers and leaves reset (clearing the error counters, as the bus-off
/// restart relies on). That is a handful of register writes — the measured
/// cost is the note — plus, on the wire, the 11 recessive bits a controller
/// leaving reset waits for before it takes part: at most one frame's length on
/// a busy bus, well under a millisecond. It happens only between exchanges,
/// after nothing is in flight and before the stale-frame sweep, so no answer
/// can be lost to it. The async driver's receive queue is software and survives
/// the restart; the sweep empties it.
fn refilter(backend: TwaiBackend<'static>, filter: StandardFilter, said: &mut bool) -> TwaiBackend<'static> {
	let Some(twai_filter) = twai_filter(filter) else {
		return backend;
	};
	let started = Instant::now();
	let backend = backend.refilter(twai_filter);
	let cost = started.elapsed();
	if !*said {
		*said = true;
		note!(
			"can: the filter follows the exchange — moved to {:03X}/{:03X} in {} µs (said once)",
			filter.code,
			filter.must_match,
			cost.as_micros()
		);
	}
	backend
}

/// How an exchange ended with no answer to hand the planner.
enum Stop {
	/// The transport's own error, or silence ([`TransportError::Timeout`]).
	Transport(TransportError),
	/// The unit was heard — a `78`, or late answers to earlier requests — and did not answer in
	/// time ([`Ended::Busy`]): [`Answer::Busy`], a unit that is there.
	Busy { asked_for_time: bool },
}

/// One exchange, done: its answer or why there is none, the stale frames swept before it, and
/// its waits — the late answers to other requests it dropped among them.
struct Exchanged<'a> {
	result: Result<Vec<u8>, Stop>,
	swept: usize,
	waits: Waits<'a>,
}

/// One exchange: sweep, address, send, wait out `7F xx 78`, unwrap.
///
/// The wrappers are stateless, so building them per exchange costs nothing,
/// and the sweep is what it buys: whatever the controller queued *since the
/// last answer* — a reply that came in past its deadline, a frame from
/// another tester on the same response id — is thrown away here rather than
/// taken as this request's answer, which is how every read of a unit ends up
/// one behind until a request gets nothing back. What arrives *during* the exchange and
/// answers another request is dropped by its waits ([`Waits::heard`]).
///
/// The backend is lent, not given: an exchange given up for adapter mode leaves the
/// controller with its caller, which quiesces it before dropping it.
///
/// `limit_ms` is the exchange's own deadline, if it has one ([`transact`]).
async fn exchange<'a>(backend: &mut TwaiBackend<'static>, unit: Unit, pdu: &'a [u8], limit_ms: Option<u64>) -> Exchanged<'a> {
	let swept = backend.drain().await;
	let mut link = IsoTpCan::new(backend, CanId::Standard(unit.request), CanId::Standard(unit.response));
	let mut waits = Waits::new(pdu, TIMEOUTS, limit_ms);
	let result = transact(&mut link, pdu, &mut waits).await;
	Exchanged { result, swept, waits }
}

/// One unit's ISO-TP over the lent controller.
type Link<'a> = IsoTpCan<&'a mut TwaiBackend<'static>>;

/// Send, and wait as `waits` says ([`vag_dash_core::exchange`]): for the first answer, out a run
/// of `7F xx 78`, and on past a late answer to another request, which is dropped.
///
/// An exchange with a deadline of its own (in its `waits`) — the fault count's,
/// [`faults::DEADLINE_MS`] from the start, `78`s included (owner, 2026-09-27) — has every wait
/// cut to it, an answer's tail too ([`Waits::receive_bound`]). Every other exchange keeps
/// [`RESPONSE_TIMEOUT`], [`ANSWER_TAIL`] and [`PENDING_DEADLINE`] as they are.
async fn transact(link: &mut Link<'_>, pdu: &[u8], waits: &mut Waits<'_>) -> Result<Vec<u8>, Stop> {
	let start = Instant::now();
	let held = || start.elapsed().as_millis();
	let Some(send_ms) = waits.send_wait(SEND_DEADLINE.as_millis()) else {
		return Err(Stop::Transport(TransportError::Timeout));
	};
	match with_timeout(Duration::from_millis(send_ms), link.send(pdu)).await {
		Ok(sent) => sent.map_err(Stop::Transport)?,
		Err(_elapsed) => return Err(Stop::Transport(TransportError::Timeout)),
	}
	waits.sent(held());
	loop {
		let now = held();
		let (Some(wait), Some(bound)) = (waits.next_wait(now), waits.receive_bound(now)) else {
			return Err(stopped(waits.ended()));
		};
		match receive(link, core::time::Duration::from_millis(wait), Duration::from_millis(bound)).await {
			Ok(answer) => match waits.heard(&answer, held()) {
				Heard::Answer => return Ok(answer),
				// Waited out here: the planner takes a `78` that reaches it as a refusal
				// (`schedule` module docs).
				Heard::Pending => {}
				// A late answer to another request: dropped, and the wait goes on.
				Heard::Stray => {}
			},
			Err(TransportError::Timeout) => return Err(stopped(waits.ended())),
			Err(e) => return Err(Stop::Transport(e)),
		}
	}
}

/// How an exchange's waits ended, as [`transact`] says it.
fn stopped(ended: Ended) -> Stop {
	match ended {
		Ended::Silent => Stop::Transport(TransportError::Timeout),
		Ended::Busy { asked_for_time } => Stop::Busy { asked_for_time },
	}
}

/// One answer PDU that starts within `timeout` — the transport bounds the rest of it frame by
/// frame (N_Ar for its flow control, N_Cr for each consecutive frame) — and is whole within
/// `bound`: the answer's tail, cut to the exchange's own deadline.
async fn receive(link: &mut Link<'_>, timeout: core::time::Duration, bound: Duration) -> Result<Vec<u8>, TransportError> {
	with_timeout(bound, link.recv(timeout)).await.unwrap_or(Err(TransportError::Timeout))
}

/// What the planner is told about an exchange of `request`. Silence after a request
/// that asked for it is [`Answer::NotExpected`], not an absent unit: the panel keeps
/// reading that unit and nothing is backed off. A unit heard from during the exchange that did
/// not answer in time is [`Answer::Busy`], not an absent unit either.
fn answer_of(request: &[u8], result: Result<Vec<u8>, Stop>) -> Answer {
	match result {
		Ok(pdu) => Answer::Pdu(pdu),
		Err(Stop::Busy { asked_for_time }) => Answer::Busy { asked_for_time },
		Err(Stop::Transport(TransportError::Timeout)) if expects_no_answer(request) => Answer::NotExpected,
		Err(Stop::Transport(TransportError::Timeout)) => Answer::NoAnswer,
		Err(Stop::Transport(_)) => Answer::BusError,
	}
}

/// The controller after an exchange: restarted if it went bus-off.
///
/// Bus-off is sticky. Once the controller has counted its way there, esp-hal
/// answers every transmit and receive with `BusOff` until it is put through
/// reset mode again — so without this, one bad moment on the bus would be
/// dashes until somebody pulled the plug. `stop()` hands back the
/// configuration, mode and all; `start()` clears the error counters and
/// leaves reset; both keep the async driver and the filter's registers.
async fn settle(backend: TwaiBackend<'static>, result: &Result<Vec<u8>, Stop>, bus_off: &mut bool) -> TwaiBackend<'static> {
	if let Err(Stop::Transport(TransportError::Disconnected)) = result {
		if !*bus_off {
			*bus_off = true;
			note!("can: controller went bus-off — restarting it");
		}
		let backend = TwaiBackend::new(backend.into_twai().stop().start());
		Timer::after(BUS_OFF_GAP).await;
		return backend;
	}
	if *bus_off {
		*bus_off = false;
		note!("can: controller is back on the bus");
	}
	backend
}

/// The bus: one planner, one exchange at a time, and the panel as its first
/// consumer.
///
/// **One conversation at a time, re-addressed per exchange** — the same shape
/// as the laptop's `vag_cli_core::bus`: there is one CAN controller, one ISO-TP
/// state, and a unit is a `(request, response)` pair the transport is built
/// around. The planner says what goes out next — the visible page's channels
/// at their rates, hidden pages at 1 Hz, a BLE host's requests between them —
/// and when; this task puts it on the pair, waits for the answer, stamps its
/// arrival, and routes what the planner makes of it.
///
/// **The pins are this task's in both modes.** In panel mode it builds the planner's
/// controller ([`open_panel_bus`]) and runs [`panel_bus`] until the console asks for
/// adapter mode; then it gives the same pins to [`vag_dash_fw::slcan`] until that
/// session ends, and builds the planner's controller again. The panel's subscriptions
/// and part checks outlive both: the planner keeps them, and they resume.
#[embassy_executor::task]
async fn can_task(twai0: TWAI0<'static>, rx_pin: GPIO1<'static>, tx_pin: GPIO6<'static>, bus: &'static Bus, shared: Panel) -> ! {
	// The fault count's machine, in `.bss` rather than in this task's future: the arena every
	// task shares is finite, and a full one fails a spawn silently.
	static COUNT: StaticCell<Count> = StaticCell::new();
	let settings = shared.settings;
	let mut panel = PanelReads::new(shared, COUNT.init(Count::new()));
	panel.start(bus);
	loop {
		// SAFETY: `clone_unchecked` asks that a clone and its original never both drive
		// the peripheral. The originals stay in this task and are used for nothing but
		// making clones, and one set of clones at a time is alive: `panel_bus` owns its
		// controller until it returns and drops it, and `slcan::serve` returns with the
		// adapter's controller closed, the adapter dropped at the end of its block.
		// (`vag_dash_fw::slcan::Adapter` keeps the same invariant for its own clones.)
		let (twai, rx, tx) = unsafe { (twai0.clone_unchecked(), rx_pin.clone_unchecked(), tx_pin.clone_unchecked()) };
		if adapter_wanted() {
			SLCAN_PORT.reset_counts();
			let mut adapter = Adapter::new(&SLCAN_PORT, twai, rx, tx);
			slcan::serve(&mut adapter, &mut QueuedCommands).await;
			// That session took its `Leave`; the next one has not ended.
			ADAPTER_ENDING.store(false, Ordering::Relaxed);
			// Queued after the adapter's last reply is in its ring, and the writer takes the
			// ring before log lines when both are ready, so the host sees the `\r` first.
			// `load` then `store`, not `swap`: riscv32imc has no atomic compare-and-swap. One
			// executor on one core, and nothing sets it between the two.
			if ADAPTER_LEFT_BY_C.load(Ordering::Relaxed) {
				ADAPTER_LEFT_BY_C.store(false, Ordering::Relaxed);
				note!("usb: adapter mode is over — the panel reads the car again");
			}
			continue;
		}
		panel_bus(open_panel_bus(twai, rx, tx), &mut panel, bus, settings).await;
		// An adapter's exchanges are the host's: `exch=` says nothing of them.
		BUS_RATE.lock(|r| r.set(None));
		// Nothing of the lever is read while the board is an adapter.
		panel.stalk.lost();
		panel.closer.lost();
	}
}

/// The planner's controller.
///
/// **Normal mode, not the listen-only default `can.rs` argues for**, and the reason is
/// the whole job: a `0x22` request has to be transmitted, and a controller that cannot
/// acknowledge cannot be answered either. What goes out is what the planner sends: the
/// plan's reads, and a host's requests after the board's guard — all inside the same
/// read-only allowlist.
///
/// The controller is told which ids to hand up **before** it is started, because a
/// car's powertrain bus is not quiet: the engine alone broadcasts thousands of frames a
/// second, the driver's receive queue is 32 deep, and a full queue drops what arrives
/// next. Without a filter that "next" is the answer to the request we just sent, and
/// the first run on the car said so — every exchange opened by sweeping the queue's
/// full 32 entries. The filter starts as the plan's own answer ids and follows each
/// exchange from there ([`panel_bus`]), so nothing about any car reaches the source.
fn open_panel_bus(twai0: TWAI0<'static>, rx_pin: GPIO1<'static>, tx_pin: GPIO6<'static>) -> TwaiBackend<'static> {
	let mut twai = TwaiConfiguration::new(twai0, rx_pin, tx_pin, BaudRate::B500K, TwaiMode::Normal);
	if let Some(filter) = plan_filter().and_then(twai_filter) {
		twai.set_filter(filter);
	}
	TwaiBackend::new(twai.into_async().start())
}

/// The bus in panel mode, until the board has to become an adapter. Returns with the
/// controller dropped.
async fn panel_bus(mut backend: TwaiBackend<'static>, panel: &mut PanelReads, bus: &'static Bus, settings: &'static Shared) {
	// The controller was just built with the plan's filter.
	let mut filter = FilterFollower::new(plan_filter());
	let mut filter_said = false;
	let mut swept_said = false;
	let mut strays_said = false;
	let mut bus_off = false;
	// Every exchange that ends, counted a window at a time (`bus_rate.rs`).
	let mut rate = BusRate::new(ms());
	// Into panel mode, at boot or back from the adapter: the subscriptions follow the pages
	// once before anything has said they changed.
	PAGES_CHANGED.signal(());

	loop {
		if adapter_wanted() {
			return;
		}
		// A window of the bus closed: said on the console, kept for `state`'s `exch=`.
		if let Some(window) = rate.tick(ms()) {
			BUS_RATE.lock(|r| r.set(Some(window)));
			note!("{}", ConsoleLine(&window));
		}
		// Reset before the pages are read, so a change after the read raises it again.
		if PAGES_CHANGED.signaled() {
			PAGES_CHANGED.reset();
			panel.follow_pages(bus, settings).await;
		}
		if !panel.paused {
			panel.ask_again_when_due(bus);
			// A lever unit gone silent answers nothing, and its stopwatch still has to close.
			panel.lever_tick();
		}
		// Last before `due`, with no await between: whether the stopwatch is up (or quiet-OLED
		// is active) is what it is when the planner picks the next exchange, and nothing is on the bus.
		panel.count_step(bus);

		let next = bus.lock(|p| p.borrow_mut().due(ms()));
		match next {
			Next::Send(out) => {
				if let Some(moved) = filter.before(out.unit.response) {
					backend = refilter(backend, moved, &mut filter_said);
				}
				// The fault count's exchanges end 2 s from their start, the send included; every
				// other keeps the board's deadlines.
				let limit_ms = bus.lock(|p| panel.count.deadline_ms(p.borrow().flying_raw()));
				// The mode is polled first, every time the two are woken: once the board is an
				// adapter the exchange is not polled again, so no frame of it — a flow control
				// half way through an answer — starts after that.
				let sent = ms();
				let exchanged = select(adapter_requested(), exchange(&mut backend, out.unit, &out.pdu, limit_ms)).await;
				let done = match exchanged {
					Either::Second(done) => done,
					Either::First(()) => {
						// The exchange is given up. A frame of it may be on the wire: the
						// controller is quiesced before it is dropped, so it is not reset in
						// the middle of one. The planner still has to hear of the exchange,
						// or it would wait for this answer forever.
						backend.quiesce().await;
						// The count's exchange given up is the board's doing, not the car's answer:
						// the count asks the same again when the panel is back.
						let flying = bus.lock(|p| p.borrow().flying_raw());
						panel.count.given_up(flying, &mut |line: &FaultLine<'_>| note!("{line}"));
						let deliveries = bus.lock(|p| p.borrow_mut().answered(ms(), out.token, Answer::BusError));
						deliver(deliveries, panel, bus).await;
						return;
					}
				};
				let at = ms();
				let Exchanged { result, swept, waits } = done;
				// Answered is any answer PDU, a refusal too: the unit took the time to say it.
				rate.ended(out.unit.request, sent, at, result.is_ok());
				#[cfg(feature = "ble")]
				bump(&CAN_EXCHANGES, 1);
				if swept > 0 && !swept_said {
					swept_said = true;
					note!(
						"can: swept {swept} stale frame(s) before {:03X} {:02X?} — a late reply, or another tester",
						out.unit.request,
						&out.pdu[..out.pdu.len().min(3)]
					);
				}
				if let Some(stray) = waits.first_stray() {
					if !strays_said {
						strays_said = true;
						note!(
							"can: dropped {} late answer(s) to an earlier request ({stray:02X?} …) on {:03X} while waiting for its answer to {:02X?} (said once)",
							waits.strays(),
							out.unit.response,
							&out.pdu[..out.pdu.len().min(3)]
						);
					}
				}
				backend = settle(backend, &result, &mut bus_off).await;
				let deliveries = bus.lock(|p| p.borrow_mut().answered(at, out.token, answer_of(&out.pdu, result)));
				deliver(deliveries, panel, bus).await;
			}
			Next::Idle { until_ms } => {
				// The earliest of what has a time of its own; with none, a signal wakes it.
				let until = [
					(!panel.paused).then(|| panel.next_retry()).flatten(),
					(!panel.paused).then(|| panel.next_close()).flatten(),
					panel.count.wake_ms(ms()).map(Instant::from_millis),
					until_ms.map(Instant::from_millis),
					// An idle bus still closes its window: `exch=` says the bus went quiet.
					Some(Instant::from_millis(rate.closes_at_ms())),
				]
				.into_iter()
				.flatten()
				.min()
				.unwrap_or(Instant::MAX);
				let woke = select4(Timer::at(until), BUS_WAKE.wait(), PAGES_CHANGED.wait(), adapter_requested()).await;
				if let Either4::Third(()) = woke {
					// `wait` consumed the signal; the top of the loop looks for it.
					PAGES_CHANGED.signal(());
				}
			}
		}
	}
}

/// Each delivery to the panel if it is the panel's, and to a host's session otherwise.
async fn deliver(deliveries: impl IntoIterator<Item = Delivery>, panel: &mut PanelReads, bus: &Bus) {
	for delivery in deliveries {
		if let Some(delivery) = panel.take(delivery, bus).await {
			remote(delivery);
		}
	}
}

/// How many lines the adapter's ring holds in this image: an eighth of a second of a
/// saturated bus, 512 lines, 18 KB. The standalone `slcan` image holds 2,048; this one
/// keeps its radio, its heap and its panel beside the ring, and a host that stalls for
/// longer is told by `F` bit 3, as it would be there.
const ADAPTER_RING: usize = 512;

/// The adapter's output, waiting for `usb_writer_task`, and its counters for the panel.
static SLCAN_PORT: Port<ADAPTER_RING> = Port::new();

/// What the console hands the adapter.
enum SlcanIn {
	/// One slcan command line.
	Line(CommandLine),
	/// Adapter mode is over: close the channel and give the pins back.
	Leave,
}

/// The console's slcan lines, in order. A full one holds the USB reader back, which
/// holds the host back.
static SLCAN_IN: Channel<CriticalSectionRawMutex, SlcanIn, 16> = Channel::new();

/// The adapter's commands in this image: the console's queue, ending at `Leave`.
struct QueuedCommands;

/// Set, and raised, when the console queues `Leave`: the session is ending. Cleared once
/// the session has taken its `Leave`.
static ADAPTER_ENDING: AtomicBool = AtomicBool::new(false);
static ADAPTER_ENDING_RAISED: Signal<CriticalSectionRawMutex, ()> = Signal::new();

impl Commands for QueuedCommands {
	/// A channel's `receive` is cancel-safe, so this is too.
	async fn next(&mut self) -> Option<CommandLine> {
		match SLCAN_IN.receive().await {
			SlcanIn::Line(line) => Some(line),
			SlcanIn::Leave => None,
		}
	}

	async fn ending(&self) {
		while !ADAPTER_ENDING.load(Ordering::Relaxed) {
			ADAPTER_ENDING_RAISED.wait().await;
		}
	}
}

/// Whether an adapter session has to run: the board is in adapter mode, or lines of one
/// are already queued. The second matters when the console entered and left adapter
/// mode before this task noticed: those lines, and the `Leave` behind them, still
/// belong to an adapter session and are run through one, rather than left for the next.
fn adapter_wanted() -> bool {
	adapter_mode() || !SLCAN_IN.is_empty()
}

/// Resolves once an adapter session has to run.
async fn adapter_requested() {
	while !adapter_wanted() {
		MODE_FOR_BUS.wait().await;
	}
}

/// A delivery that is not the panel's is a host's — the session that owns it, over BLE
/// or the cable. A reading for a subscription nobody owns any more (a unit the panel
/// just dropped, or a host that left) is nobody's: dropped here, and not counted as a
/// drop; so is the answer to an exchange whose session closed after it went out.
fn remote(delivery: Delivery) {
	let clients = [&BLE_CLIENT, &USB_CLIENT];
	match delivery {
		Delivery::Raw { req, .. } => {
			let Some(client) = clients.into_iter().find(|client| client.awaits(req)) else {
				return;
			};
			if client.answers.try_send(delivery).is_err() {
				note!("link: an answer found its queue full and was lost");
			}
		}
		Delivery::Reading { sub, .. } | Delivery::Missed { sub, .. } => {
			let Some(client) = clients.into_iter().find(|client| client.owns(sub)) else {
				return;
			};
			if client.readings.try_send(delivery).is_err() {
				// No compare-and-swap on this core (riscv32imc), and one writer: this task.
				client
					.dropped
					.store(client.dropped.load(Ordering::Relaxed).wrapping_add(1), Ordering::Relaxed);
			}
		}
		// The panel is the only one that reads once.
		Delivery::Once { .. } => {}
	}
}

/// What the bus task shares with the panel: the settings the pages are in, the screen whose
/// stopwatch and alarms the rates follow, the stopwatch it feeds.
#[derive(Clone, Copy)]
struct Panel {
	settings: &'static Shared,
	screen: &'static ScreenCell,
	stopwatch: &'static StopwatchCell,
}

/// How old the cruise status may be and still open the gate: three of its periods. Older is
/// no answer, and no answer keeps the lever cruise's.
const CRUISE_FRESH: Duration = Duration::from_millis(3 * vag_dash_render::plan::CRUISE_PERIOD_MS as u64);

/// One panel subscription.
#[derive(Clone, Copy, PartialEq, Eq)]
struct PanelSub {
	id: SubId,
	/// `Timing` for a run's speed, `Foreground` for what the glass and the alarms need,
	/// `Background` for the pages not shown.
	class: Class,
	period_ms: u32,
}

/// The panel as a consumer of the planner: the part-number check per unit, a
/// subscription per channel worth reading, and the notes about both.
///
/// Before a unit's channels are subscribed its part number is read and compared
/// to the plan's (`05`, "the car check"). This image is built for one car; on
/// another the same identifiers answer and the answers mean something else. A
/// mismatch is said once and the unit is left alone for the rest of the run. No
/// answer is said once and retried — ignition off looks like that — as often as
/// the planner's backoff allows, which doubles to 2 s a unit. A matched unit is
/// taken for silent after [`SILENT_AFTER`] unanswered reads in a row, and one that
/// refuses `F187` or answers it with no number, at boot or after it matched, is asked
/// again after the backoff's cap, never struck off. Each unit's state and what to do
/// next are [`UnitCheck`]'s (`vag-dash-core`, host-tested there); this does what it says
/// and says it.
///
/// Every failure lands in [`VALUES`] as `None` before anything else happens, so
/// the panel never shows a number the bus has stopped confirming; what is
/// *said* about a failure is said on the change, because the USB line is shared
/// with the frame stream and a note per reading would be noise.
struct PanelReads {
	/// Each unit's part check: what is known of it, its retry, its unanswered reads.
	units: [UnitCheck; UNIT_COUNT],
	/// The part-number read out for each unit, if one is.
	part_reads: [Option<ReqId>; UNIT_COUNT],
	subs: [Option<PanelSub>; CHANNEL_COUNT],
	/// Per channel: whether the last reading decoded, or `None` before the first.
	answering: [Option<bool>; CHANNEL_COUNT],
	/// What the pages ask for now: the page on the glass, and every page.
	shown: Vec<u16>,
	listed: Vec<u16>,
	dead_bus: bool,
	shared: Panel,
	/// The lever's gate and press detector, fed once per answer of the rocker's identifier.
	stalk: Stalk,
	/// When the lever's witnesses close the stopwatch: fed the same reads, and the clock.
	closer: Closer,
	/// The lever's gate and the stopwatch as the subscriptions last followed them.
	mode: ReadMode,
	/// A host holds the board's timing channel ([`host_clock`]): a run's speed yields to it,
	/// as the subscriptions last followed it.
	host_clock: bool,
	/// The car's stored codes, counted once after boot (`ARCHITECTURE.md`, "The dash"): its requests go through
	/// the planner as the part checks do, and its answers come back through [`PanelReads::take`].
	count: &'static mut Count,
	/// True while a BLE host holds active subscriptions ("quiet OLED" mode): panel/stalk
	/// subscriptions, `F187` retries, and the boot fault count are paused to yield 100% of CAN bus budget.
	paused: bool,
}

impl PanelReads {
	fn new(shared: Panel, count: &'static mut Count) -> Self {
		// A plan without a lever never feeds this; its states are the plan's where there is one.
		let states = PLAN.stalk.map_or(
			States {
				next: vag_dash_render::stalk::StateIndex(0),
				previous: vag_dash_render::stalk::StateIndex(0),
				measure: vag_dash_render::stalk::StateIndex(0),
				switch_off: vag_dash_render::stalk::StateIndex(0),
				cruise_off: vag_dash_render::stalk::StateIndex(0),
			},
			|plan| plan.states,
		);
		PanelReads {
			units: [UnitCheck::NEW; UNIT_COUNT],
			part_reads: [None; UNIT_COUNT],
			subs: [None; CHANNEL_COUNT],
			answering: [None; CHANNEL_COUNT],
			shown: Vec::new(),
			listed: Vec::new(),
			dead_bus: false,
			shared,
			stalk: Stalk::new(states),
			// With no `[stalk]` it never closes anything.
			closer: Closer::new(PLAN.stalk.map(|plan| plan.states)),
			mode: ReadMode::default(),
			host_clock: false,
			count,
			paused: false,
		}
	}

	/// The fault count's turn ([`Count::step`]): start it once ten seconds have passed and a plan
	/// unit has answered, queue its next request, or take back the one waiting while the
	/// stopwatch is up. Called with nothing on the bus.
	fn count_step(&mut self, bus: &Bus) {
		let answered = self
			.units
			.iter()
			.filter(|unit| matches!(unit.check(), Check::Matched | Check::Mismatch | Check::Refusing))
			.count();
		let stopwatch = self.shared.screen.lock(|cell| cell.borrow().stopwatch());
		let (count, subs) = (&mut *self.count, &self.subs);
		bus.lock(|p| {
			let mut planner = p.borrow_mut();
			// A BLE host holding subscriptions (quiet-OLED mode) or a host's `measure` through the
			// board owns the bus: a 2 s exchange of the count's would steal its slots.
			let hold = if self.paused {
				Some(Hold::BleHost)
			} else if stopwatch {
				Some(Hold::Stopwatch)
			} else if host_clock(&planner, subs) {
				Some(Hold::HostTiming)
			} else {
				None
			};
			let now = Now {
				ms: ms(),
				bus_on: faults::bus_on(PLAN.units.len(), answered),
				hold,
			};
			count.step(now, &mut planner, &mut |line: &FaultLine<'_>| note!("{line}"));
		});
		// A step can end the count too (a request the planner refused).
		publish_faults(self.count.found());
	}

	/// The lever's gate and the stopwatch, as the rates are to follow them now.
	fn read_mode(&self) -> ReadMode {
		let up = self.shared.screen.lock(|cell| cell.borrow().stopwatch());
		let stopwatch = match (up, self.shared.stopwatch.lock(|w| w.borrow().phase())) {
			// With the factor not measured nothing is timed: the speed is not worth a read.
			(false, _) | (true, Phase::NotMeasured) => Timing::Off,
			(true, Phase::Armed | Phase::Running) => Timing::Timing,
			(true, Phase::Idle | Phase::Done) => Timing::Up,
		};
		ReadMode {
			gate_open: self.stalk.gate_open(),
			stopwatch,
			// The cruise status is read only for a lever that can be (PR #12 review).
			lever: lever_unit().is_some_and(|u| self.units[u].check() == Check::Matched),
		}
	}

	/// A unit's check moved: if it is the rocker's, the cruise status — on its own unit,
	/// maybe — starts or stops being worth a read, and the subscriptions follow.
	fn checked(&self, u: usize, before: Check) {
		if lever_unit() == Some(u) && (before == Check::Matched) != (self.units[u].check() == Check::Matched) {
			PAGES_CHANGED.signal(());
		}
	}

	/// Ask again every unit whose retry ([`UnitCheck::take_due`]) has come.
	fn ask_again_when_due(&mut self, bus: &Bus) {
		let now = ms();
		for u in 0..PLAN.units.len() {
			if self.units[u].take_due(now) {
				self.ask_part_number(u, bus);
			}
		}
	}

	/// When the next such retry is due, for the bus task's sleep.
	fn next_retry(&self) -> Option<Instant> {
		let now = ms();
		let left = self.units.iter().filter_map(|unit| unit.retry_in_ms(now)).min()?;
		Some(Instant::from_millis(now + left))
	}

	/// Do what a unit's check said ([`Action`]).
	async fn act(&mut self, u: usize, action: Action, bus: &Bus) {
		if self.paused {
			if action == Action::DropAndAsk {
				self.unsubscribe_unit(u, bus).await;
			}
			return;
		}
		match action {
			Action::None => {}
			Action::Subscribe => self.subscribe_unit(u, bus),
			Action::Ask => self.ask_part_number(u, bus),
			Action::DropAndAsk => {
				self.unsubscribe_unit(u, bus).await;
				self.ask_part_number(u, bus);
			}
		}
	}

	/// Ask every unit its part number.
	fn start(&mut self, bus: &Bus) {
		for u in 0..PLAN.units.len() {
			self.ask_part_number(u, bus);
		}
	}

	fn ask_part_number(&mut self, u: usize, bus: &Bus) {
		let unit = unit_of(u);
		self.part_reads[u] = Some(bus.lock(|p| p.borrow_mut().read_once(ms(), Class::Foreground, unit, did::PART_NUMBER)));
	}

	/// Re-read the pages and move every subscription that no longer matches them.
	async fn follow_pages(&mut self, bus: &Bus, settings: &Shared) {
		if ble_host_active() {
			if !self.paused {
				self.paused = true;
				for (index, slot) in self.subs.iter_mut().enumerate() {
					if let Some(sub) = slot.take() {
						bus.lock(|p| p.borrow_mut().unsubscribe(sub.id));
					}
					store(index, None, STALE).await;
				}
				bus.lock(|p| {
					let mut planner = p.borrow_mut();
					for req in &mut self.part_reads {
						if let Some(id) = *req {
							if planner.cancel(id) {
								*req = None;
							}
						}
					}
				});
				self.stalk.lost();
				self.closer.lost();
			}
			return;
		}
		let was_paused = self.paused;
		self.paused = false;

		let (shown, listed) = {
			let s = settings.lock().await;
			// The page on the glass, which during a takeover is the alarm's and not the
			// cursor's: its cells are the ones being looked at (`Glass::page_changed`).
			let glass = match ON_GLASS.lock(|glass| glass.get()) {
				OnGlass::Cursor => Some(s.config.active_page),
				OnGlass::Page(page) => Some(page),
				// No page's cells, no voltage: the mode brings the speed.
				OnGlass::Stopwatch => None,
			};
			// Its cells and the voltage its strip shows (`Page::reads`, as the replay reads them).
			let shown: Vec<u16> = glass
				.and_then(|page| PLAN.pages.get(usize::from(page)))
				.into_iter()
				.flat_map(Page::reads)
				.collect();
			// Every page's, charts included: a chart samples its channel every frame whether or
			// not it is shown.
			let listed: Vec<u16> = PLAN.pages.iter().flat_map(Page::reads).collect();
			(shown, listed)
		};
		let mode = self.read_mode();
		let (lost, host_clock) = bus.lock(|p| {
			let planner = p.borrow();
			(
				self.subs.iter().flatten().any(|sub| !planner.holds(sub.id)),
				host_clock(&planner, &self.subs),
			)
		});
		if !was_paused && shown == self.shown && listed == self.listed && mode == self.mode && !lost && host_clock == self.host_clock {
			return;
		}
		if host_clock != self.host_clock && PLAN.stopwatch.is_some() {
			match host_clock {
				true => note!("stopwatch: a host holds the board's timing channel — a run's speed yields to it"),
				false => note!("stopwatch: the board's timing channel is free again"),
			}
		}
		self.shown = shown;
		self.listed = listed;
		self.mode = mode;
		self.host_clock = host_clock;
		if was_paused {
			let now = ms();
			for u in 0..PLAN.units.len() {
				if matches!(self.units[u].check(), Check::Pending | Check::Absent) && self.part_reads[u].is_none() && self.units[u].retry_in_ms(now).is_none()
				{
					self.ask_part_number(u, bus);
				}
			}
		}
		for u in 0..PLAN.units.len() {
			if self.units[u].check() == Check::Matched {
				self.subscribe_unit(u, bus);
			}
		}
	}

	/// Make one unit's subscriptions what the pages ask for: subscribe what is
	/// missing, move what changed class or rate, drop what is on no page. A subscription the
	/// planner no longer holds — a cable host's stopwatch took the board's timing channel from
	/// a run (`remote` module docs, S-F3) — is missing, and is subscribed again.
	///
	/// A run's speed is read as `Class::Timing` (PR #12 review: as foreground a host's reads
	/// took its slots and every run aborted), unless a host already holds the board's one
	/// timing channel: then it yields and is read in the foreground. On the same identifier
	/// the two share one read, which goes at the host's timing rank anyway.
	fn subscribe_unit(&mut self, u: usize, bus: &Bus) {
		let unit = unit_of(u);
		let mut wanted: [Option<(Class, u32)>; CHANNEL_COUNT] = [None; CHANNEL_COUNT];
		for rate in PLAN.rates_in(&self.shown, &self.listed, self.mode) {
			let class = match (rate.timing, rate.foreground) {
				(true, _) if !self.host_clock => Class::Timing,
				(_, true) => Class::Foreground,
				(_, false) => Class::Background,
			};
			wanted[usize::from(rate.channel)] = Some((class, rate.period_ms));
		}
		let now = ms();
		bus.lock(|p| {
			let mut planner = p.borrow_mut();
			for (index, channel) in PLAN.channels_of(u) {
				let index = usize::from(index);
				let current = self.subs[index];
				match (current, wanted[index]) {
					(Some(sub), Some((class, period_ms))) if sub.class == class && sub.period_ms == period_ms && planner.holds(sub.id) => {}
					(current, wanted) => {
						if let Some(sub) = current {
							planner.unsubscribe(sub.id);
						}
						self.subs[index] = wanted.map(|(class, period_ms)| PanelSub {
							id: planner.subscribe(now, class, unit, channel.did, period_ms, None),
							class,
							period_ms,
						});
					}
				}
			}
		});
	}

	/// Drop every subscription of one unit and clear its values.
	async fn unsubscribe_unit(&mut self, u: usize, bus: &Bus) {
		for (index, _) in PLAN.channels_of(u) {
			let index = usize::from(index);
			if let Some(sub) = self.subs[index].take() {
				bus.lock(|p| p.borrow_mut().unsubscribe(sub.id));
			}
			store(index, None, STALE).await;
			// The rocker's own miss may never arrive once its subscription is gone: a read
			// that did not come breaks a press's pair, so the lever hears of it here.
			self.lever_read(index, None).await;
		}
	}

	/// Take a delivery if it is the panel's; hand it back otherwise.
	async fn take(&mut self, delivery: Delivery, bus: &Bus) -> Option<Delivery> {
		match &delivery {
			Delivery::Once { req, result, at_ms, .. } => {
				let Some(u) = self.part_reads.iter().position(|r| *r == Some(*req)) else {
					return Some(delivery);
				};
				self.part_reads[u] = None;
				let previous = self.units[u].check();
				let part = judge(u, result.as_deref(), previous, self.units[u].matched_before());
				let action = self.units[u].on_part(part, *at_ms);
				self.act(u, action, bus).await;
				self.checked(u, previous);
				self.say_dead_bus();
				None
			}
			Delivery::Reading { sub, data, at_ms, .. } => {
				let Some(index) = self.channel_of(*sub) else {
					return Some(delivery);
				};
				let channel = &PLAN.channels[index];
				// An answer, whatever it decodes to: the unit is there.
				let action = self.units[usize::from(channel.unit)].on_reading(*at_ms);
				self.act(usize::from(channel.unit), action, bus).await;
				let value = channel.decode(data);
				store(index, value, self.fresh_for(index)).await;
				self.lever_read(index, Some(data)).await;
				self.time(index, value, *at_ms);
				if self.answering[index] != Some(value.is_some()) {
					self.answering[index] = Some(value.is_some());
					match value {
						None => note!(
							"can: {:03X} {:04X} answered {} byte(s), the plan wants bits {}+{}",
							PLAN.unit(channel).request,
							channel.did,
							data.len(),
							channel.bit_offset,
							channel.bit_length
						),
						Some(_) => note!(
							"can: {:03X} {:04X} {} is answering",
							PLAN.unit(channel).request,
							channel.did,
							channel.label
						),
					}
				}
				None
			}
			Delivery::Missed { sub, why, at_ms, .. } => {
				let Some(index) = self.channel_of(*sub) else {
					return Some(delivery);
				};
				let channel = &PLAN.channels[index];
				store(index, None, STALE).await;
				// A read that did not come breaks a press's pair of reads.
				self.lever_read(index, None).await;
				if self.answering[index] != Some(false) {
					self.answering[index] = Some(false);
					note!(
						"can: {:03X} {:04X} {}: {}",
						PLAN.unit(channel).request,
						channel.did,
						channel.label,
						miss_text(*why)
					);
				}
				// A unit that stops answering — `SILENT_AFTER` reads in a row — is asked one
				// thing, its part number, until it speaks, not every channel.
				let u = usize::from(channel.unit);
				let previous = self.units[u].check();
				let action = self.units[u].on_miss(*why, *at_ms);
				if action == Action::DropAndAsk {
					note!(
						"can: {:03X} went silent ({SILENT_AFTER} reads unanswered) — will keep asking",
						PLAN.units[u].request
					);
				}
				self.act(u, action, bus).await;
				self.checked(u, previous);
				self.say_dead_bus();
				None
			}
			// The fault count's answer, or a host's.
			Delivery::Raw { .. } => {
				let theirs = self.count.take(delivery, &mut |line: &FaultLine<'_>| note!("{line}"));
				if theirs.is_none() {
					publish_faults(self.count.found());
				}
				theirs
			}
		}
	}

	/// One answer of the rocker's identifier, or its absence: one read of the lever
	/// (`Stalk::read` is fed exactly once per answer). The switch is in the same bytes; the
	/// cruise status is the latest one read, if it is fresh.
	async fn lever_read(&mut self, index: usize, data: Option<&[u8]>) {
		let Some(plan) = PLAN.stalk else { return };
		if index != usize::from(plan.rocker) {
			return;
		}
		let cruise = fresh(usize::from(plan.cruise), CRUISE_FRESH).await.map(|value| value as i64);
		let read = plan.read(
			data.and_then(|data| PLAN.channels[index].raw(data)),
			data.and_then(|data| PLAN.channels[usize::from(plan.switch)].raw(data)),
			cruise,
		);
		let was_open = self.stalk.gate_open();
		let press = self.stalk.read(read);
		if self.stalk.gate_open() != was_open {
			note!("lever: {}", if was_open { "cruise's again" } else { "ours — cruise is off" });
			// The lever's rate follows the gate.
			PAGES_CHANGED.signal(());
		}
		// Applied by `control_task`, like every input's: the bus task never waits for the settings.
		if let Some(command) = press {
			send(Source::Lever, command);
		}
		let close = self.closer.read(&read, ms());
		self.close_stopwatch(close);
	}

	/// The closer on the clock alone, between the lever's answers.
	fn lever_tick(&mut self) {
		let close = self.closer.tick(ms());
		self.close_stopwatch(close);
	}

	/// When [`PanelReads::lever_tick`] next has something to do: while the stopwatch is up, the
	/// moment the lever's data has been missing too long. `None` while it is down, so a lever long
	/// silent does not wake the bus task for nothing.
	fn next_close(&self) -> Option<Instant> {
		let due = self.closer.due()?;
		let up = self.shared.screen.lock(|cell| cell.borrow().stopwatch());
		up.then(|| Instant::from_millis(due))
	}

	/// The lever's witnesses took the stopwatch away (`.planning/DECISIONS.md`, owner 2026-09-27): cruise
	/// switched on, or the lever's data missing too long. Applied here, on the screen, the way
	/// the adapter screen ends it — not through the command queue: it is no driver's command,
	/// so it must not silence an alarm, and it must not be dropped by a full queue or wait
	/// behind a flash write holding the settings. Said only when the stopwatch was up.
	fn close_stopwatch(&self, close: Option<Close>) {
		let Some(close) = close else { return };
		if !self.shared.screen.lock(|cell| cell.borrow_mut().close_stopwatch()) {
			return;
		}
		match close {
			Close::Engaged => note!("lever: cruise engaged — stopwatch closed"),
			Close::Stale => note!("lever: cruise not seen off for {} s — stopwatch closed", STALE_CLOSE_MS / 1000),
		}
		// The speed's subscription goes, and the lever's rate follows the mode.
		PAGES_CHANGED.signal(());
	}

	/// One answer of the stopwatch's speed while the page is up, at the time it came.
	fn time(&mut self, index: usize, value: Option<f32>, at_ms: u64) {
		let Some(plan) = PLAN.stopwatch else { return };
		if index != usize::from(plan.speed) {
			return;
		}
		let Some(turns) = self.shared.screen.lock(|cell| {
			let screen = cell.borrow();
			screen.stopwatch().then(|| screen.stopwatch_turns())
		}) else {
			return;
		};
		let (before, lap, after, run) = self.shared.stopwatch.lock(|w| {
			let mut watch = w.borrow_mut();
			// A turn of the mode since the last answer starts over, before this one counts.
			watch.follow(turns);
			let before = watch.phase();
			let lap = watch.sample(value, at_ms);
			(before, lap, watch.phase(), watch.run())
		});
		// Armed and running read the speed alone in the foreground; the rest do not. Followed by
		// the phase, since a move out of `Armed` (going backwards) says no event.
		let timing = |phase| matches!(phase, Phase::Armed | Phase::Running);
		if timing(before) != timing(after) {
			PAGES_CHANGED.signal(());
		}
		let Some(lap) = lap else { return };
		match lap {
			Lap::Armed => note!("stopwatch: armed"),
			Lap::Started => note!("stopwatch: started"),
			Lap::Crossed { .. } => {}
			Lap::Finished | Lap::Aborted => {
				let mut line: heapless::String<96> = heapless::String::new();
				let _ = write!(line, "stopwatch: {}", if lap == Lap::Finished { "finished" } else { "aborted" });
				for (i, mark) in plan.marks.iter().enumerate() {
					match run.and_then(|run| run.time(i)) {
						Some(seconds) => {
							let _ = write!(line, " 0-{mark} {seconds:.2} s");
						}
						None => {
							let _ = write!(line, " 0-{mark} --");
						}
					}
				}
				note!("{line}");
			}
		}
	}

	fn channel_of(&self, sub: SubId) -> Option<usize> {
		self.subs.iter().position(|s| s.is_some_and(|s| s.id == sub))
	}

	/// How long a reading of channel `index` may be shown, by the rate it is read at
	/// ([`fresh_for_ms`]).
	fn fresh_for(&self, index: usize) -> Duration {
		let period = self.subs[index].map_or(0, |s| s.period_ms);
		Duration::from_millis(fresh_for_ms(period))
	}

	/// Said on the change: no unit answers, or one does again.
	fn say_dead_bus(&mut self) {
		// `is_empty` on the plan rather than `UNIT_COUNT > 0`: with the empty plan a
		// CI build links, the constant comparison is one clippy refuses.
		let dead = !PLAN.units.is_empty() && self.units.iter().all(|unit| unit.check() == Check::Absent);
		if dead != self.dead_bus {
			self.dead_bus = dead;
			if dead {
				note!(
					"can: no unit answers — asking each for its part number every {} s at most until one does",
					Budget::default().backoff_cap_ms / 1000
				);
			} else {
				note!("can: the bus is answering again");
			}
		}
	}
}

/// Whether a host holds the board's timing channel: a `Class::Timing` subscription in the
/// planner that is not one of the panel's own. The board keeps one stopwatch at a time and the
/// first to take it keeps it — a radio host asking while a run holds it is refused
/// (`Refusal::TimingChannelHeld`), a cable host takes it (S-F3) — so while one does, a run's
/// speed does not take a second.
fn host_clock(planner: &Planner, subs: &[Option<PanelSub>]) -> bool {
	let own = subs
		.iter()
		.flatten()
		.filter(|sub| sub.class == Class::Timing && planner.holds(sub.id))
		.count();
	planner.timing_subscriptions() > own
}

/// The plan's unit the rocker is read from, by index, if the plan has a lever.
fn lever_unit() -> Option<usize> {
	Some(usize::from(PLAN.channels[usize::from(PLAN.stalk?.rocker)].unit))
}

fn unit_of(u: usize) -> Unit {
	Unit {
		request: PLAN.units[u].request,
		response: PLAN.units[u].response,
	}
}

fn miss_text(why: Miss) -> heapless::String<32> {
	let mut out = heapless::String::new();
	let _ = match why {
		Miss::NoAnswer => write!(out, "no answer"),
		Miss::BusError => write!(out, "bus error"),
		Miss::Refused(nrc) => write!(out, "refused, NRC {nrc:02X}"),
		Miss::Absent => write!(out, "left out of the answer"),
		Miss::Malformed => write!(out, "answer did not parse"),
		Miss::Busy => write!(out, "busy, no answer in time"),
	};
	out
}

/// What the unit's part-number answer means, decided by
/// [`vag_dash_render::plan::Unit::check_part`] (host-tested there) and said here, once
/// per change: a match, a mismatch (another part number — never polled this run), a refusal
/// (asked again after the backoff's cap; `matched_before` says whether the unit had matched
/// this run, which the line names), a record with no number in it or an answer that did not
/// parse (asked again after the backoff's cap), or silence (asked again under the planner's
/// backoff). What is done about it is [`UnitCheck::on_part`]'s.
fn judge(u: usize, answer: Result<&[u8], &Miss>, previous: Check, matched_before: bool) -> PartCheck {
	let unit = &PLAN.units[u];
	let check = unit.check_part(part_answer(answer));
	match (check, answer) {
		(PartCheck::Matched, _) => note!("can: {:03X} is {} as planned", unit.request, unit.part_number),
		// A mismatch is text, by `check_part`.
		(PartCheck::Mismatch, Ok(data)) => note!(
			"can: {:03X} is {:?}, the plan was built for {} — not polling it",
			unit.request,
			core::str::from_utf8(data).unwrap_or_default().trim_end_matches([' ', '\0']),
			unit.part_number
		),
		(PartCheck::RetryLater, Ok(data)) if previous != Check::Absent => note!(
			"can: {:03X} answered F187 with no part number ({:02X?}) — asking again",
			unit.request,
			&data[..data.len().min(16)]
		),
		(PartCheck::Refused, Err(Miss::Refused(nrc))) if previous != Check::Refusing => match matched_before {
			true => note!("can: {:03X} refused F187 (NRC {nrc:02X}) after matching — asking again", unit.request),
			false => note!("can: {:03X} refused F187 (NRC {nrc:02X}) — asking again", unit.request),
		},
		(PartCheck::RetryLater, Err(Miss::Busy)) if previous != Check::Absent => {
			note!(
				"can: {:03X} is busy, no answer to F187 in time — will ask its part number again",
				unit.request
			);
		}
		(PartCheck::RetryLater, Err(Miss::Refused(nrc))) if previous != Check::Absent => {
			note!("can: {:03X} is busy (NRC {nrc:02X}) — will ask its part number again", unit.request);
		}
		(PartCheck::Absent | PartCheck::RetryLater, Err(why)) if previous != Check::Absent => {
			note!("can: {:03X} did not answer F187 ({}) — will keep asking", unit.request, miss_text(*why));
		}
		_ => {}
	}
	check
}

/// A channel's value from the store, if it is younger than `within`.
async fn fresh(index: usize, within: Duration) -> Option<f32> {
	let values = VALUES.lock().await;
	values.get(index)?.within(Instant::now().as_micros(), within.as_micros())
}

/// Puts one reading in the store, heard now, to be shown for `fresh_for`. `None` is no value
/// at once.
async fn store(index: usize, value: Option<f32>, fresh_for: Duration) {
	let mut values = VALUES.lock().await;
	if let Some(slot) = values.get_mut(index) {
		*slot = Slot::heard(value, Instant::now().as_micros(), fresh_for.as_millis());
	}
}

/// The window the adapter screen's kb/s is measured over: a figure a person can read
/// before it changes, five frames long.
const RATE_WINDOW_MS: u64 = 1000;

/// The last frame drawn, for `usb_writer_task`, which encodes its `FRAME` line as it writes
/// it ([`Framebuffer::frame_line`]): no buffer holds the line, which is up to
/// [`LINE_MAX`](vag_dash_core::panel::LINE_MAX) — 32 KB — for a picture of single-pixel runs. A
/// copy and not the panel task's framebuffer, so the next frame draws while this one goes out;
/// a static and not a task local, because two kilobytes in the embassy arena, which every task
/// shares, is a tenth of it.
static PANEL_PICTURE: Mutex<CriticalSectionRawMutex, Framebuffer> = Mutex::new(Framebuffer::new());

/// Raised when [`PANEL_PICTURE`] holds a frame not yet written.
static PANEL_READY: Signal<CriticalSectionRawMutex, ()> = Signal::new();

/// Every this many frames the glass is sent the whole picture, changed or not: ten seconds.
/// Nothing can be read back from it, so this is what repairs a byte lost on the wire, and
/// what bounds how long a row the checksums took for unchanged can stay stale.
const RESEND_FRAMES: u32 = 50;

type Glass = Ssd1322<Spi<'static, Async>, Output<'static>>;

/// The OLED: its controller, what it was last sent, and whether the last frame went out.
/// One static (`main`), so none of it is in the panel task's future.
struct Oled {
	glass: Glass,
	shown: Shown,
	/// The brightness the controller was last told; `None` until it is, and at a resend.
	brightness: Option<u8>,
	frames: u32,
	failed: bool,
}

impl Oled {
	fn new(glass: Glass) -> Self {
		Self {
			glass,
			shown: Shown::new(),
			brightness: None,
			frames: 0,
			failed: false,
		}
	}

	/// Puts the framebuffer on the glass at the settings' `brightness`: the rows that changed
	/// since the last frame, or all of them every [`RESEND_FRAMES`], and the brightness when
	/// it changed or with a resend. A frame that does not go out is said once, and the next
	/// one goes whole.
	async fn show(&mut self, frame: &Framebuffer, brightness: u8) {
		self.frames = self.frames.wrapping_add(1);
		if self.frames % RESEND_FRAMES == 0 {
			self.shown.forget();
			self.brightness = None;
		}
		let mut sent = Ok(());
		if self.brightness != Some(brightness) {
			sent = self.glass.brightness(brightness).await;
			self.brightness = sent.is_ok().then_some(brightness);
		}
		if let Some((first, last)) = self.shown.changed(frame.rows()) {
			let rows = self
				.glass
				.rows(first, frame.rows().skip(first).take(last - first + 1), ssd1322::FULL)
				.await;
			if rows.is_err() {
				self.shown.forget();
			}
			sent = sent.and(rows);
		}
		if sent.is_err() != self.failed {
			self.failed = sent.is_err();
			match sent {
				Ok(()) => note!("glass: frames go out again"),
				Err(_) => note!("glass: a frame did not go out"),
			}
		}
	}
}

/// Draws the current page and leaves its pixels for the USB port.
///
/// This is the real renderer on real pixels: `vag_dash_render::draw_page` into a 256×64
/// framebuffer. What the laptop shows is not an impression of the panel, it is
/// the panel.
///
/// Labels, units and decimals come from the plan; values come from
/// [`VALUES`], where the bus task left them. A cell whose channel has not
/// answered is drawn with `None`, and the renderer draws a dash. Nothing here
/// invents a number. The frame itself — the screen's answer, the charts' samples, the page
/// composed — is [`vag_dash_core::frames`], which `dev recording dash` runs too.
///
/// In adapter mode the page is the adapter's: `SLCAN`, the bit rate and the counters.
/// It is drawn into the framebuffer — the glass, when the panel is fitted — and not
/// sent as a `FRAME` line, because then the cable is an slcan host's.
///
/// Which page is drawn is [`Screen::frame`]'s answer: the page cursor, unless an alarm
/// has taken the glass, in which case its page is drawn with the offending channel's cell
/// inverted on the frames `Glass::inverted` names: every other `alarm::BLINK_MS` from the
/// takeover while the rule fires, every frame through the hold. The alarms see the same
/// values the cells do, `None` once stale. On the adapter screen they are not polled.
///
/// While the stopwatch mode is on and no alarm holds the glass the stopwatch page is drawn
/// instead (`ARCHITECTURE.md`, "The dash"): the phase over the speed, each mark's time. The machine is reset
/// whenever the mode turns on or off, however it did ([`Screen::stopwatch_turns`]), and a run
/// whose speed goes quiet is aborted here, where a frame comes whether or not an answer does.
/// A run that finishes is kept in the settings and written to flash at the next standstill
/// the stopwatch sees, held for the arming hold and confirmed by a fresh answer
/// (`Stopwatch::still_for_a_write`) — never at speed (owner, 2026-09-26), never once `GO`
/// shows: the stopwatch does not arm while the write waits, and arms once it is tried (PR #12
/// review) — never as the board turns adapter — or by a `save`.
#[embassy_executor::task]
async fn panel_task(
	settings: &'static Shared,
	screen: &'static ScreenCell,
	stopwatch: &'static StopwatchCell,
	mut oled: Option<&'static mut Oled>,
) -> ! {
	use vag_dash_core::frames::{Frames, StopwatchView};
	use vag_dash_render::history::History;
	use vag_dash_render::{Board, Frame, Rates, Theme, draw_with};
	use vag_uds_can::wire::BitRate;

	static FRAMEBUFFER: StaticCell<Framebuffer> = StaticCell::new();
	let framebuffer = FRAMEBUFFER.init(Framebuffer::new());
	let theme = Theme::bold_mono();

	// The glass is set up once, here: reset, the controller's settings, a dark picture, on.
	if let Some(oled) = oled.as_deref_mut() {
		match oled.glass.start(&mut Delay, false).await {
			Ok(()) => info!("glass: the SSD1322 is set up ({} Hz)", ssd1322::CLOCK_HZ),
			Err(_) => warn!("glass: setting the SSD1322 up failed"),
		}
	}

	// One history per chart the plan has, in the plan's order — a chart page's
	// own `slot` says which is its. Every one of them takes a sample **every
	// frame, whether or not a chart is on the glass**, so the chart page comes
	// up with its last `WIDTH × FRAME_MS` already drawn. Sampling only while
	// the chart was shown, and starting over on each entry, is why it used to
	// come up empty (2026-09-13). A history is of one channel and ends at a
	// missing value — `History` says why.
	//
	// Static rather than a local: a task's locals live in the embassy arena
	// (20 KiB for every task together), and these are
	// `CHART_COUNT × (WIDTH × 4 + 8)` bytes — 1032 per chart — which belong in
	// `.bss` next to the framebuffer.
	static HISTORIES: StaticCell<[History<{ vag_dash_core::panel::WIDTH }>; CHART_COUNT]> = StaticCell::new();
	let mut frames = Frames::new(&PLAN, HISTORIES.init(core::array::from_fn(|_| History::new())));
	let mut last_compromised = false;
	enum PanelMeters {
		Adapter(BitRate, BitRate),
		#[cfg(feature = "ble")]
		BleHost {
			readings: BitRate,
			notifies: BitRate,
			exch: BitRate,
		},
	}

	// Rate meters for non-panel status screens (`Adapter` or `BleHost`): fresh on every mode
	// entry so the first window starts there and nothing from an earlier session leaks in.
	let mut meters: Option<PanelMeters> = None;
	// How often the stopwatch's speed is read, for how old its last zero may be at a write.
	let speed_period_ms = PLAN
		.stopwatch
		.and_then(|plan| PLAN.channel(plan.speed))
		.map_or(0, |channel| u64::from(channel.period_ms()));

	loop {
		Timer::after(Duration::from_millis(FRAME_MS)).await;

		let turns = screen.lock(|cell| cell.borrow().stopwatch_turns());
		let now_ms = ms();
		let (finished, silent, timing_changed, still) = stopwatch.lock(|w| {
			let mut watch = w.borrow_mut();
			let timing = |phase| matches!(phase, Phase::Armed | Phase::Running);
			let before = watch.phase();
			watch.follow(turns);
			let silent = watch.silence(now_ms);
			let after = watch.phase();
			(
				watch.take_finished(),
				silent,
				timing(before) != timing(after),
				watch.still_for_a_write(now_ms, speed_period_ms),
			)
		});
		if silent == Some(Lap::Aborted) {
			note!("stopwatch: the speed went quiet — the run is aborted");
		}
		// Out of armed or running the page cells come back to the foreground.
		if timing_changed {
			PAGES_CHANGED.signal(());
		}
		if let Some(run) = finished {
			keep_run(settings, run).await;
		}
		// A standstill held for the arming hold, its zero fresh, the stopwatch not armed while
		// the write waits (`still_for_a_write`): the car is not moving and no launch can start,
		// so a flash write that stalls the executor costs a frame of the glass and nothing on
		// the road. Not as the board turns adapter: the write would stall the adapter's first
		// frames, and the host's.
		// Not as the board turns adapter or while a BLE host streams telemetry: a flash write
		// would stall the executor and drop frames.
		if still && !adapter_wanted() && !ble_host_active() {
			store_run(settings).await;
		}
		// Whether a kept run still waits for its write — kept, tried, dropped by `load` or
		// `defaults`, written by `save`: the stopwatch arms by it (`Stopwatch::hold`).
		let (write_waits, brightness) = {
			let s = settings.lock().await;
			(s.saving.write_waits(), s.config.brightness)
		};
		stopwatch.lock(|w| w.borrow_mut().hold(write_waits));

		if adapter_mode() {
			screen.lock(|cell| cell.borrow_mut().adapter());
			if !matches!(meters, Some(PanelMeters::Adapter(_, _))) {
				meters = Some(PanelMeters::Adapter(BitRate::new(RATE_WINDOW_MS), BitRate::new(RATE_WINDOW_MS)));
			}
			let Some(PanelMeters::Adapter(tx_meter, rx_meter)) = &mut meters else {
				unreachable!()
			};
			let (tx_bits, rx_bits) = SLCAN_PORT.bits();
			let now = ms();
			let rates = match (tx_meter.update(now, tx_bits), rx_meter.update(now, rx_bits)) {
				(Some(tx_bps), Some(rx_bps)) => Some(Rates { tx_bps, rx_bps }),
				_ => None,
			};
			framebuffer.clear_all();
			let board = Board {
				links: links(),
				rates,
				faults: None,
			};
			let report = draw_with(&Frame::Adapter(SLCAN_PORT.status()), &board, &theme, framebuffer);
			let compromised = report != vag_dash_render::render::Report::default();
			if compromised != last_compromised {
				last_compromised = compromised;
				note!("panel: {report:?}");
			}
			if let Some(oled) = oled.as_deref_mut() {
				oled.show(framebuffer, brightness).await;
			}
			continue;
		}
		#[cfg(feature = "ble")]
		if ble_host_active() {
			screen.lock(|cell| cell.borrow_mut().ble_host());
			if !matches!(meters, Some(PanelMeters::BleHost { .. })) {
				meters = Some(PanelMeters::BleHost {
					readings: BitRate::new(RATE_WINDOW_MS),
					notifies: BitRate::new(RATE_WINDOW_MS),
					exch: BitRate::new(RATE_WINDOW_MS),
				});
			}
			let Some(PanelMeters::BleHost { readings, notifies, exch }) = &mut meters else {
				unreachable!()
			};
			let now = ms();
			let readings_per_s = readings.update(now, BLE_READINGS.load(Ordering::Relaxed));
			let notifies_per_s = notifies.update(now, BLE_NOTIFIES.load(Ordering::Relaxed));
			let can_exch_per_s = exch.update(now, CAN_EXCHANGES.load(Ordering::Relaxed));
			framebuffer.clear_all();
			let board = Board {
				links: links(),
				rates: None,
				faults: None,
			};
			let state = vag_dash_render::frame::BleHost {
				subs: ble_subs(),
				readings_per_s,
				notifies_per_s,
				can_exch_per_s,
			};
			let report = draw_with(&Frame::BleHost(state), &board, &theme, framebuffer);
			let compromised = report != vag_dash_render::render::Report::default();
			if compromised != last_compromised {
				last_compromised = compromised;
				note!("panel: {report:?}");
			}
			if let Some(oled) = oled.as_deref_mut() {
				oled.show(framebuffer, brightness).await;
			}
			// Mirror the live BLE HOST status screen over USB so `dashsim` shows it on the bench.
			PANEL_PICTURE.lock().await.copy_from(framebuffer);
			PANEL_READY.signal(());
			continue;
		}
		meters = None;
		// The fault count's badge, on every page and the stopwatch's: nothing until it ends.
		let board = Board {
			links: links(),
			rates: None,
			faults: FAULTS.lock(|faults| faults.get()).map(Found::badge),
		};

		// A copy, so the lock is held for a memcpy and not for a frame.
		let values = *VALUES.lock().await;
		let now_us = Instant::now().as_micros();
		// The cursor is read here and passed in, never copied into the screen: it is what
		// `set page` and `save` act on, and what an alarm hands back to.
		let (glass, saved) = {
			let s = settings.lock().await;
			let glass = screen.lock(|cell| frames.glass(&mut cell.borrow_mut(), s.config.active_page, &values, now_us));
			let mut saved: heapless::Vec<(u16, f32), { stopwatch::MAX_MARKS }> = heapless::Vec::new();
			for (mark, ms) in &s.config.last_run {
				let _ = saved.push((*mark, *ms as f32 / 1000.0));
			}
			(glass, saved)
		};
		// Every chart's sample and a page miss to say; a page the plan does not have draws
		// nothing this frame.
		let Some(step) = frames.step(&glass, &values, now_us) else {
			continue;
		};
		// Asked after the frame: the frame is what decides whether an alarm holds the glass.
		let on_stopwatch = screen.lock(|cell| cell.borrow().stopwatch_on_glass());
		// The bus reads the page on the glass in the foreground, so a takeover and a
		// hand-back move its subscriptions as much as a page turn does — and the stopwatch is
		// on the glass through an alarm's hand-back too, not the cursor's page under it.
		let drawn = if on_stopwatch { OnGlass::Stopwatch } else { OnGlass::Page(glass.page) };
		let before = ON_GLASS.lock(|on| on.replace(drawn));
		if before != drawn || glass.page_changed {
			PAGES_CHANGED.signal(());
		}
		let page_no = usize::from(glass.page) + 1;
		match glass.change {
			Some(Change::Took { rule }) if glass.missed.is_none() => note!(
				"alarm: rule {} — {} took the screen, page {page_no}",
				rule + 1,
				glass.offending.and_then(|c| PLAN.channel(c.0)).map_or("?", |c| c.label)
			),
			Some(Change::Over) if on_stopwatch => note!("alarm: over — back to the stopwatch"),
			Some(Change::Silenced) if on_stopwatch => note!("alarm: silenced — back to the stopwatch"),
			Some(Change::Over) => note!("alarm: over — back to page {page_no}"),
			Some(Change::Silenced) => note!("alarm: silenced — back to page {page_no}"),
			_ => {}
		}
		if let Some(page) = step.missed {
			note!(
				"alarm: its page {} is not on this board — showing page {page_no}; rebuild the plan",
				usize::from(page) + 1
			);
		}

		// The page composed, or the stopwatch's row under a strip of links and the badge alone.
		// In a block, so the composed cells are gone before the awaits below and take no room
		// in the task's future.
		let report = {
			let watch = on_stopwatch.then(|| stopwatch.lock(|w| *w.borrow()));
			let view = watch.map(|watch| StopwatchView { watch, saved: &saved });
			let Some(picture) = frames.picture(&glass, &values, now_us, view) else {
				continue;
			};
			framebuffer.clear_all();
			picture.draw(&board, &theme, framebuffer)
		};
		// The renderer reports what it had to compromise — a label too long, a unit or a
		// difference it had to drop. Compared against the whole default rather than field by
		// field, so a flag added to `Report` is reported here without being listed twice
		// (review, 2026-09-15). It is the same answer every frame, so say it when it changes
		// and never otherwise.
		let compromised = report != vag_dash_render::render::Report::default();
		if compromised != last_compromised {
			last_compromised = compromised;
			note!("panel: {report:?}");
		}

		if let Some(oled) = oled.as_deref_mut() {
			oled.show(framebuffer, brightness).await;
		}

		// Left for the writer, which puts it on the wire whole between everything else.
		PANEL_PICTURE.lock().await.copy_from(framebuffer);
		PANEL_READY.signal(());
	}
}

/// A finished run into the settings: its marks and times, the rest of the configuration as
/// it is. Not written here: the run finishes at its highest mark, at speed, and a flash
/// write erases a sector with the executor stalled — the glass frozen, answers and BLE
/// events missed. [`store_run`] writes it once the car stands (owner, 2026-09-26).
async fn keep_run(settings: &Shared, run: stopwatch::Run) {
	let Some(plan) = PLAN.stopwatch else { return };
	let mut times: heapless::Vec<(u16, u32), { stopwatch::MAX_MARKS }> = heapless::Vec::new();
	for (i, mark) in plan.marks.iter().enumerate() {
		if let Some(seconds) = run.time(i) {
			// Positive and under an hour on any run a panel shows: the cast cannot wrap.
			let _ = times.push((*mark, (seconds * 1000.0 + 0.5) as u32));
		}
	}
	// A run the launch fit could not time (the speed read too slowly) has crossings and no
	// times: it replaces no run that has them.
	if times.is_empty() {
		note!("stopwatch: the run has no times (no launch fit — is the speed read fast enough?); not kept");
		return;
	}
	let mut s = settings.lock().await;
	s.config.last_run = times;
	s.saving.run_kept();
	drop(s);
	STATE_CHANGED.signal(());
	// Written by the stopwatch, which is fed only while it is up: a run whose stopwatch is left
	// before the car stands is in RAM alone until `save`, or the stopwatch's next standstill.
	note!("stopwatch: the run is in RAM only — written to flash once the car stands with the stopwatch up");
}

/// The run [`keep_run`] left waiting, written to flash — called at a standstill, before the
/// stopwatch arms. What flash holds gets the run and nothing else: with other changes waiting
/// for a `save`, the run goes into the configuration flash already holds — or, flash holding
/// none, into the defaults the next boot would run on — and those changes stay the person's
/// to keep or not. Tried once; a run it could not write stays pending, for the next `save`
/// ([`Saving::at_standstill`] decides, and says why in its tests).
async fn store_run(settings: &Shared) {
	let mut guard = settings.lock().await;
	let s = &mut *guard;
	let before = s.saving;
	write_run(s);
	if s.saving != before {
		STATE_CHANGED.signal(());
	}
}

/// [`store_run`] with the settings in hand.
fn write_run(s: &mut Settings) {
	if !s.saving.write_waits() {
		return;
	}
	let Some(store) = s.store.as_mut() else {
		// Nowhere to write it; the boot said so, and `save` says so. It waits for nothing more.
		if s.saving.at_standstill(Flash::Unusable) != RunWrite::Nothing {
			s.saving.not_written();
		}
		return;
	};
	// What flash holds, and the configuration a run would be added to.
	let unreadable = store.unreadable();
	let (flash, stored) = match unreadable {
		Some(_) => (Flash::Unreadable, None),
		None => match store.load() {
			Ok(stored) => (Flash::Holds, Some(stored)),
			Err(StoreError::Empty) => (Flash::Empty, None),
			Err(e) => {
				note!("stopwatch: flash could not be read ({e:?})");
				(Flash::Unusable, None)
			}
		},
	};
	let config = match (s.saving.at_standstill(flash), stored) {
		(RunWrite::Whole, _) => s.config.clone(),
		// What a boot would make of the stored record — this plan's id, its page in range — with
		// the run added, so a record this image writes never names another plan (PR review).
		(RunWrite::AddToStored, Some(stored)) => {
			let mut stored = config::fit(stored).config;
			stored.last_run = s.config.last_run.clone();
			stored
		}
		// A board never saved, or erased: the next boot would run on the defaults, so the run
		// goes into them (PR #12 review).
		(RunWrite::AddToDefaults, _) => Config {
			last_run: s.config.last_run.clone(),
			..config::defaults()
		},
		(RunWrite::Nothing | RunWrite::AddToStored, _) => {
			match unreadable {
				Some(version) => note!(
					"stopwatch: the run is not written — flash's newest record is version {version}, a newer image's, and nothing writes over it on its own; the run stays in RAM"
				),
				None => note!("stopwatch: the run is not written — no configuration from flash to add it to; it stays in RAM"),
			}
			return;
		}
	};
	match store.save(&config) {
		Ok(_) => {
			s.saving.run_written();
			note!("stopwatch: the run is saved");
		}
		Err(e) => {
			s.saving.not_written();
			note!("stopwatch: the run could not be written ({e:?}); it stays in RAM");
		}
	}
}

/// Framed messages from the host on the cable, for its session. Small: a full one holds
/// the reader back, and so the host.
static USB_MESSAGES: Channel<CriticalSectionRawMutex, Message, 4> = Channel::new();

/// Bytes for the cable, each written whole.
static USB_OUT: Channel<CriticalSectionRawMutex, UsbOut, 8> = Channel::new();

/// The bytes in `USB_OUT` and in the writer's hands ([`QUEUED_OUT_BYTES`]).
static USB_OUT_BYTES: QueuedBytes = QueuedBytes::new();

enum UsbOut {
	/// One encoded link frame. Cut short by a stall, it is closed with filler later.
	Frame(Vec<u8>),
	/// Text, such as the `\r` a bare `C` is answered with.
	Text(Vec<u8>),
}

/// PDU bytes of requests the reader has put in `USB_MESSAGES` that the session has not
/// taken yet: the channel's share of `QUEUED_PDU_BYTES`. Two writers, so changed in a
/// critical section.
static USB_INBOUND_BYTES: AtomicU32 = AtomicU32::new(0);

/// Raised whenever the cable's session has taken something in, or let something go: the
/// reader, stopped at the cap, looks again.
static USB_ROOM: Signal<CriticalSectionRawMutex, ()> = Signal::new();

fn inbound(add: usize, take: usize) {
	critical_section::with(|_| {
		let now = USB_INBOUND_BYTES.load(Ordering::Relaxed) as usize;
		USB_INBOUND_BYTES.store(now.saturating_add(add).saturating_sub(take) as u32, Ordering::Relaxed);
	});
}

/// What the host on the cable has waiting on the board, in PDU bytes.
fn usb_backlog() -> usize {
	USB_INBOUND_BYTES.load(Ordering::Relaxed) as usize + USB_CLIENT.queued_bytes()
}

/// The host is gone, for the console: its cable was pulled. One signal per consumer.
static USB_GONE_FOR_CONSOLE: Signal<CriticalSectionRawMutex, ()> = Signal::new();
/// The host is gone or not reading, for its session.
static USB_GONE_FOR_SESSION: Signal<CriticalSectionRawMutex, ()> = Signal::new();

/// Whether a host is attached: its start-of-frame counter moved at the last look.
static USB_PRESENT: AtomicBool = AtomicBool::new(false);

/// A framed-link host holds the cable, for its icon: set by its Hello, cleared when its
/// session closes (the cable pulled, a host that stopped reading while it held something)
/// and whenever the cable stops taking what is written. The last is what ends the icon of
/// a host that exited between commands: its session held nothing, so nothing closed it,
/// and a port nobody has open takes no packets. A cable that only powers the board, or
/// `dashsim` reading the panel, says no Hello and shows no icon.
static USB_LINKED: AtomicBool = AtomicBool::new(false);

/// How often the host's start-of-frame counter is looked at. It moves every millisecond
/// while a host is attached (USB 2.0 full speed), so a hundred milliseconds without a
/// move is a cable pulled or a host asleep, never a slow one.
const PRESENCE_POLL: Duration = Duration::from_millis(100);

/// How long one write may wait for the host to take it. A host that reads takes a
/// packet within a few milliseconds; one that has not taken it in a second is not
/// reading — a port nobody has open, a process stopped — and waiting longer only
/// stalls every other line behind it.
const WRITE_STALL: Duration = Duration::from_secs(1);

/// Watches for the host: esp-hal `=1.0.0-rc.0` has no event for a USB disconnect, and
/// the peripheral's start-of-frame counter is one (`vag_dash_fw::usb::sof_frame`).
#[embassy_executor::task]
async fn usb_presence_task() -> ! {
	let mut last = usb::sof_frame();
	loop {
		Timer::after(PRESENCE_POLL).await;
		let frame = usb::sof_frame();
		let present = frame != last;
		last = frame;
		let was = USB_PRESENT.load(Ordering::Relaxed);
		USB_PRESENT.store(present, Ordering::Relaxed);
		match (was, present) {
			(true, false) => {
				// Said when a host next reads: nothing reaches one before.
				note!("usb: the host went away — its session is closed, adapter mode is over");
				USB_GONE_FOR_CONSOLE.signal(());
				USB_GONE_FOR_SESSION.signal(());
			}
			(false, true) => USB_GONE_FOR_SESSION.reset(),
			_ => {}
		}
	}
}

/// The one task that writes the cable. Everything the board says there comes through
/// here, whole: the host's link frames first, then the adapter's lines, then log lines
/// and notes, then the panel's `FRAME` line — so a log line can never be written in
/// the middle of a frame's bytes. In adapter mode no log line and no panel line goes out:
/// the host there is an slcan client, whose reader takes a line starting with `t` for a CAN
/// frame. Link frames and the `\r` a bare `C` is answered with go out in either mode — a
/// Hello is answered in adapter mode too, and the probe (`vag_uds_can::slcan::ask_board`)
/// relies on both.
///
/// While no host is attached nothing but the adapter's ring is taken off the queues, so
/// what was said at boot is there when one arrives; the queues that fill drop as they
/// always do. The ring is drained, its lines counted as lost: nothing else reads it, and a
/// full ring would hold the adapter's next reply — and the adapter — until a host came.
#[embassy_executor::task]
async fn usb_writer_task(usb: UsbSerialJtagTx<'static, Async>) -> ! {
	let mut writer = Writer {
		usb,
		stalled: false,
		owed: 0,
		broken_owed: false,
	};
	let mut carry: Option<Line> = None;
	let mut packet = Packet::new();
	loop {
		if !USB_PRESENT.load(Ordering::Relaxed) {
			writer.stalled = true;
			// `owed` stays. A stopped frame counter is a pulled cable *or a host asleep*, and a
			// host that wakes without a bus reset still holds the cut frame's head: without the
			// zeros and the broken header its reassembler takes whatever comes next as that
			// frame's body, and a message with a genuine `seq` decodes out of it (review round 2).
			// A new host reads the filler first and discards it: its handshake scans for a
			// HelloReply, and `dashsim` skips lines that hold a NUL.
			let drained = select(Timer::after(PRESENCE_POLL), SLCAN_PORT.next_packet(&mut carry, &mut packet)).await;
			if let Either::Second(packed) = drained {
				SLCAN_PORT.lost(packed);
				SLCAN_PORT.written(packed, &mut carry);
			}
			continue;
		}
		let event = select4(
			USB_OUT.receive(),
			SLCAN_PORT.next_packet(&mut carry, &mut packet),
			usb::LINES.receive(),
			PANEL_READY.wait(),
		)
		.await;
		match event {
			// Counted out once written, or given up on: either way out of the writer's hands.
			Either4::First(UsbOut::Frame(bytes)) => {
				writer.put(&bytes, true).await;
				USB_OUT_BYTES.written(bytes.len());
			}
			Either4::First(UsbOut::Text(bytes)) => {
				writer.put(&bytes, false).await;
				USB_OUT_BYTES.written(bytes.len());
			}
			Either4::Second(packed) => {
				if !writer.put(&packet, false).await {
					SLCAN_PORT.lost(packed);
				}
				SLCAN_PORT.written(packed, &mut carry);
			}
			Either4::Third(line) => {
				if !adapter_mode() && writer.put(line.as_bytes(), false).await {
					writer.put(b"\r\n", false).await;
				}
			}
			Either4::Fourth(()) => {
				if !adapter_mode() {
					let picture = PANEL_PICTURE.lock().await;
					// Encoded a packet at a time, so every packet but the last is full, as when
					// the line was written whole; a packet not taken ends it, as it did then.
					let mut line = picture.frame_line();
					let mut piece = [0u8; USB_PACKET];
					let whole = loop {
						let n = line.fill(&mut piece);
						if n == 0 {
							break true;
						}
						if !writer.put(&piece[..n], false).await {
							break false;
						}
					};
					if whole {
						writer.put(b"\r\n", false).await;
					}
				}
			}
		}
	}
}

/// The port, and whether the host stopped taking what is written.
struct Writer {
	usb: UsbSerialJtagTx<'static, Async>,
	/// A write gave up waiting, and its last packet may still be in the endpoint.
	stalled: bool,
	/// Body bytes of a link frame cut short by a stall, not yet sent as filler.
	owed: usize,
	/// The [`link::BROKEN_FRAME`] header that follows a cut frame's filler, not yet in the
	/// endpoint. Apart from `owed`, so a stall inside the filler does not lose it.
	broken_owed: bool,
}

/// One USB-Serial-JTAG packet: what the endpoint holds, and what esp-hal writes at a time.
const USB_PACKET: usize = 64;

impl Writer {
	/// Write `bytes` whole; `false` when they were not written whole, because no host is
	/// taking them.
	///
	/// esp-hal's write waits for the host to take each packet, which with no host
	/// reading is forever, so each packet gets [`WRITE_STALL`]. A packet whose wait ran
	/// out is already in the endpoint; the rest is not written. Until the host has taken
	/// that packet nothing more is written, because a write into a full endpoint overruns
	/// it.
	///
	/// A link frame (`frame`) cut that way is a frame the host's reassembler is still
	/// inside: whatever came next would be read as its body. So when the host takes
	/// packets again, the rest of its length goes first as zeros, and then
	/// [`link::BROKEN_FRAME`], a header nobody sends. The zeros close the cut frame where
	/// it was declared to end; the header makes a host that goes on reading drop the link
	/// as having lost data. (The cut frame itself may decode, padded — its first packet
	/// holds its header and status, and zeros are a valid payload — and reach that host
	/// just before the header ends its link. A new host's handshake discards both.)
	async fn put(&mut self, bytes: &[u8], frame: bool) -> bool {
		if self.stalled {
			if !usb::packet_taken() {
				return false;
			}
			self.stalled = false;
			if self.owed > 0 || self.broken_owed {
				const ZEROS: [u8; USB_PACKET] = [0; USB_PACKET];
				while self.owed > 0 {
					let n = self.owed.min(USB_PACKET);
					if !self.packet(&ZEROS[..n]).await {
						self.owed -= n;
						return false;
					}
					self.owed -= n;
				}
				// Owed apart from the zeros: a host that stops reading again during the filler
				// still gets the header once it takes packets, or it would read the padded
				// frame and carry on (review round 3). A packet whose wait ran out is in the
				// endpoint all the same, so it is paid either way.
				let taken = self.packet(&link::BROKEN_FRAME).await;
				self.broken_owed = false;
				if !taken {
					return false;
				}
			}
		}
		let mut sent = 0;
		for chunk in bytes.chunks(USB_PACKET) {
			sent += chunk.len();
			if !self.packet(chunk).await {
				if frame {
					self.owed = bytes.len() - sent;
					// Only a real cut: a stall on a frame's last packet leaves it whole once taken.
					self.broken_owed = self.owed > 0;
				}
				return false;
			}
		}
		true
	}

	/// One packet of at most [`USB_PACKET`] bytes; `false` when the host did not take it in
	/// [`WRITE_STALL`] — it is in the endpoint all the same.
	async fn packet(&mut self, bytes: &[u8]) -> bool {
		if with_timeout(WRITE_STALL, embedded_io_async::Write::write_all(&mut self.usb, bytes))
			.await
			.is_ok()
		{
			return true;
		}
		self.stalled = true;
		USB_LINKED.store(false, Ordering::Relaxed);
		if adapter_mode() {
			// The slcan host stopped reading: its process is gone or stopped. Adapter mode
			// ends as it does when the cable is pulled, so a host that died does not leave
			// the panel blank. A quiet bus with a dead host writes nothing and so never
			// stalls: that still takes `C`, the cable, or the next host's `\rC\r`.
			note!("usb: the slcan host stopped reading — adapter mode is over");
			USB_GONE_FOR_CONSOLE.signal(());
		}
		if USB_CLIENT.active() {
			note!("usb: the host stopped reading — its session is closed");
			USB_GONE_FOR_SESSION.signal(());
		}
		false
	}
}

/// Everything the host sends on the cable, through `vag_uds_client::console`.
#[embassy_executor::task]
async fn usb_reader_task(mut usb: UsbSerialJtagRx<'static, Async>) -> ! {
	let mut console = Console::new();
	let mut buffer = [0u8; 64];
	loop {
		// What the board waited on since the last chunk — `USB_ROOM` below, or a full
		// `USB_MESSAGES`, `SLCAN_IN` or `USB_OUT` while handing that chunk on — is its own
		// back-pressure, not the host's silence: the host's rest of a frame was sent meanwhile
		// and sits in the FIFO. Counted, a 200 ms wait gave the frame up and read its tail as
		// text, which could switch the board into adapter mode. Only the read counts.
		console.resume(ms());
		// Past the cap the host is not read: it waits, and nothing it sent is dropped.
		let full = usb_backlog() >= QUEUED_PDU_BYTES;
		let read = async {
			if full {
				USB_ROOM.wait().await;
				return None;
			}
			// esp-hal 1.0.0-rc.0's async read can sleep through data already in the FIFO: its
			// futures enable their interrupt with a read-modify-write of `int_ena` that the
			// handler also writes, so a receive interrupt landing inside the transmit side's
			// write is written back as still armed, and the read waits for a packet the host
			// cannot send until this one is taken. Seen on the bench: a 4095-byte flood with
			// BLE running left the board deaf on USB for good (2026-09-22, §9.14). A read
			// begins by draining the FIFO, so starting it again picks such bytes up — and only
			// then: a new read is one more of those writes, and the mirror race would stall
			// the writer instead. Inside this wait, so the host's silence is still one gap.
			loop {
				let mut read = core::pin::pin!(embedded_io_async::Read::read(&mut usb, &mut buffer));
				loop {
					match select(read.as_mut(), Timer::after(USB_READ_RECHECK)).await {
						Either::First(read) => return Some(read),
						Either::Second(()) if vag_dash_fw::usb::rx_waiting() => break,
						Either::Second(()) => {}
					}
				}
			}
		};
		let event = select(read, USB_GONE_FOR_CONSOLE.wait()).await;
		match event {
			Either::First(None) => {}
			Either::First(Some(read)) => {
				// The async read cannot fail on this peripheral, but going through
				// `Result` keeps the shape right if it ever moves to a UART.
				let n = read.unwrap_or(0);
				for input in console.push_at(&buffer[..n], USB_CLIENT.active(), ms()) {
					take_console_input(input).await;
				}
			}
			Either::Second(()) => {
				if let Some(input) = console.disconnected() {
					take_console_input(input).await;
				}
			}
		}
	}
}

/// How long a USB read waits before it looks at the FIFO again (`usb_reader_task`).
const USB_READ_RECHECK: Duration = Duration::from_millis(50);

/// Set when a `C` ended adapter mode, so the session's end is noted by the adapter's
/// task once `serve` has returned — after the `C`'s own `\r`, not before it. Noted from
/// the console, the line reached the host ahead of the reply: a Lawicel host reading the
/// answer to `C` took the note's first byte for it (bench, 2026-09-14).
static ADAPTER_LEFT_BY_C: AtomicBool = AtomicBool::new(false);

/// Act on one thing the console decided.
async fn take_console_input(input: ConsoleInput) {
	match input {
		ConsoleInput::Message(message) => {
			inbound(pdu_bytes(&message), 0);
			USB_MESSAGES.send(message).await;
		}
		ConsoleInput::Malformed(why) => note!("usb: a malformed frame from the host was dropped: {why}"),
		// The simulator's presses become commands in `input_task`, like every input's.
		ConsoleInput::Press(console::Button::Short) => REMOTE_PRESS.signal(Press::Short),
		ConsoleInput::Press(console::Button::Long) => REMOTE_PRESS.signal(Press::Long),
		ConsoleInput::EnterAdapter => {
			// The cable is an slcan host's now, not a link host's: after `C` the icon waits
			// for a Hello again, whoever keeps the port open.
			USB_LINKED.store(false, Ordering::Relaxed);
			note!("usb: slcan on the cable — the board is a CAN adapter until C or the cable is pulled");
			set_mode(Mode::Adapter);
		}
		ConsoleInput::Slcan(line) => SLCAN_IN.send(SlcanIn::Line(line)).await,
		ConsoleInput::LeaveAdapter => {
			// Said before the queue is waited on: the adapter may be the one holding it up.
			ADAPTER_ENDING.store(true, Ordering::Relaxed);
			ADAPTER_ENDING_RAISED.signal(());
			ADAPTER_LEFT_BY_C.store(true, Ordering::Relaxed);
			SLCAN_IN.send(SlcanIn::Leave).await;
			set_mode(Mode::Panel);
		}
		ConsoleInput::Closed => USB_OUT_BYTES.send(&USB_OUT, UsbOut::Text(alloc::vec![b'\r']), 1).await,
		ConsoleInput::Ignored {
			line,
			why: Ignored::LinkActive,
		} => note!("usb: {line:?} not taken — a link client holds a session on the cable"),
		ConsoleInput::Ignored {
			line,
			why: Ignored::NotACommand,
		} => note!("remote: ignoring {line:?}"),
	}
}

/// The host on the cable: a second client of the planner, beside BLE, with a session
/// of its own held to the cable's guard (`Guard::cable`).
#[embassy_executor::task]
async fn usb_session_task(bus: &'static Bus) -> ! {
	let client = &USB_CLIENT;
	let mut session = Session::with_guard(Guard::cable());
	let mut dropped_said = 0;
	loop {
		let wake = session_wake(&session);
		let full = session.queued() >= SESSION_QUEUE_MAX || session.queued_bytes() >= QUEUED_PDU_BYTES;
		let inbox = async {
			if full {
				core::future::pending::<()>().await;
			}
			USB_MESSAGES.receive().await
		};
		let event = select3(
			select4(inbox, client.answers.receive(), client.readings.receive(), Timer::at(wake)),
			MODE_FOR_USB.wait(),
			USB_GONE_FOR_SESSION.wait(),
		)
		.await;
		let timing = timing_held(bus);
		let out = match event {
			Either3::First(Either4::First(message)) => {
				inbound(0, pdu_bytes(&message));
				if message == Message::Hello {
					// A host that says hello is here and reading, whatever an earlier stall said.
					USB_GONE_FOR_SESSION.reset();
					client.reset();
					USB_LINKED.store(true, Ordering::Relaxed);
				}
				let subscribe = matches!(message, Message::Subscribe(_));
				let out = take_message(&mut session, bus, message);
				// A cable subscribe may have taken the board's timing channel from the radio
				// (S-F3); wake the BLE session so it ends that subscription and tells its host.
				TIMING_TAKEN.signal(());
				// Or from the panel's run, which leaves the count as it was: its speed follows at
				// once, in the foreground.
				if subscribe {
					PAGES_CHANGED.signal(());
				}
				out
			}
			Either3::First(Either4::Second(delivery)) => bus.lock(|p| session.answered(&mut p.borrow_mut(), &delivery)),
			Either3::First(Either4::Third(delivery)) => bus.lock(|p| session.deliver(ms(), &mut p.borrow_mut(), &delivery)).into_iter().collect(),
			Either3::First(Either4::Fourth(())) => bus.lock(|p| session.poll(ms(), &mut p.borrow_mut())),
			Either3::Second(()) => mode_changed(&mut session, bus),
			Either3::Third(()) => {
				close_usb_session(&mut session, bus);
				Vec::new()
			}
		};
		client.publish(&session);
		USB_ROOM.signal(());
		BUS_WAKE.signal(());
		host_timing_moved(bus, timing);
		for message in out {
			let frame = match link::encode(&message) {
				Ok(frame) => frame,
				Err(e) => {
					note!("usb: an answer for the host did not encode: {e}");
					continue;
				}
			};
			let bytes = frame.len();
			if let Either::Second(()) = select(USB_OUT_BYTES.send(&USB_OUT, UsbOut::Frame(frame), bytes), USB_GONE_FOR_SESSION.wait()).await {
				close_usb_session(&mut session, bus);
				client.publish(&session);
				break;
			}
		}
		client.say_dropped("usb", &mut dropped_said);
	}
}

/// The host on the cable is gone: its subscriptions leave the planner, its queued
/// exchange is cancelled, and nothing it sent and nobody read is sent to the car.
fn close_usb_session(session: &mut Session, bus: &Bus) {
	USB_LINKED.store(false, Ordering::Relaxed);
	bus.lock(|p| session.close(ms(), &mut p.borrow_mut()));
	USB_MESSAGES.clear();
	critical_section::with(|_| USB_INBOUND_BYTES.store(0, Ordering::Relaxed));
	USB_CLIENT.reset();
	USB_CLIENT.publish(session);
	USB_ROOM.signal(());
	BUS_WAKE.signal(());
	// A timing channel it held is free again: a run's speed takes it back.
	PAGES_CHANGED.signal(());
}

/// The configuration protocol, in its first and deliberately dumbest form:
/// lines of text. It shares the UART service with the framed UDS link, which
/// starts every message with a NUL that no text line has (`link`'s docs), and
/// text is what a person with a terminal can drive by hand.
#[cfg(feature = "ble")]
async fn command(settings: &Shared, raw: &[u8]) -> heapless::String<UART_MTU> {
	let mut out: heapless::String<UART_MTU> = heapless::String::new();
	let Ok(line) = core::str::from_utf8(raw) else {
		let _ = write!(out, "err: not utf-8");
		return out;
	};
	let line = line.trim();
	let mut words = line.split_whitespace();

	match words.next() {
		Some("help") => {
			let _ = write!(out, "state | get | set brightness N | set page N | save | load | defaults | erase");
		}
		// The machine-readable form of `get`. A client that has to parse prose
		// is a client that breaks when the prose is improved.
		Some("state") => return state_line(settings).await,
		Some("get") => {
			let s = settings.lock().await;
			// What is saved comes before the pages: eight pages of four cells run past the
			// line, and what flash holds is the part a person must not lose off its end.
			let _ = write!(
				out,
				"brightness {} page {} of {PAGE_COUNT} | {} gen {} | plan {PLAN_ID:016x}",
				s.config.brightness,
				s.config.active_page,
				s.saving.said(),
				s.store.as_ref().map_or(0, Store::generation)
			);
			for (i, page) in PLAN.pages.iter().enumerate() {
				let _ = write!(out, " | {i}:{}{:?}", kind_of(page), pages::cells(page));
			}
		}
		Some("set") => match (words.next(), words.next()) {
			(Some("brightness"), Some(value)) => match value.parse::<u8>() {
				Ok(v) => {
					let mut s = settings.lock().await;
					s.config.brightness = v;
					s.saving.changed();
					let _ = write!(out, "ok: brightness {v}");
				}
				Err(_) => {
					let _ = write!(out, "err: brightness takes 0..255");
				}
			},
			(Some("page"), Some(value)) => match value.parse::<u8>() {
				Ok(v) => {
					let mut s = settings.lock().await;
					// Against the plan's pages, not `PAGE_COUNT`: on the empty plan CI builds that
					// constant is 0, and clippy calls the comparison always true.
					if usize::from(v) >= PLAN.pages.len() {
						let _ = write!(out, "err: only {PAGE_COUNT} pages");
					} else {
						s.config.active_page = v;
						s.saving.changed();
						PAGES_CHANGED.signal(());
						let _ = write!(out, "ok: page {v}");
					}
				}
				Err(_) => {
					let _ = write!(out, "err: page takes a number");
				}
			},
			_ => {
				let _ = write!(out, "err: set brightness N | set page N");
			}
		},
		Some("save") => {
			let mut s = settings.lock().await;
			// Always this plan's: the defaults, or a record `fit` made this plan's, and `set page`
			// refuses a page the plan does not have.
			let config = s.config.clone();
			match s.store.as_mut() {
				None => {
					let _ = write!(out, "err: no config partition on this board");
				}
				Some(store) => match store.save(&config) {
					Ok(generation) => {
						s.saving.agreed();
						let _ = write!(out, "ok: saved, generation {generation}");
					}
					Err(e) => {
						let _ = write!(out, "err: save failed {e:?}");
					}
				},
			}
		}
		Some("load") => {
			let mut s = settings.lock().await;
			match s.store.as_mut() {
				None => {
					let _ = write!(out, "err: no config partition on this board");
				}
				Some(store) => match store.load() {
					Ok(stored) => {
						// The record before flash's newest, where this image cannot read that
						// one: what runs is then not what flash holds.
						let unreadable = store.unreadable();
						let fitted = config::fit(stored);
						say_fitted(&fitted);
						s.config = fitted.config;
						s.saving.agreed();
						PAGES_CHANGED.signal(());
						let _ = write!(out, "ok: reloaded from flash");
						match fitted.saved_against {
							SavedAgainst::This => {}
							SavedAgainst::Other(id) => {
								let _ = write!(out, " — saved against plan {id:016x}");
							}
							SavedAgainst::Unknown => {
								let _ = write!(out, " — saved before plans had an id");
							}
						}
						if let Some(page) = fitted.page_reset {
							let _ = write!(out, " — its page {page} is past this plan's, showing page 0");
						}
						if let Some(version) = unreadable {
							s.saving.changed();
							let _ = write!(
								out,
								" — the one before its newest record, version {version}, which this image cannot read"
							);
						}
					}
					Err(e) => {
						let _ = write!(out, "err: {e:?}");
					}
				},
			}
		}
		Some("defaults") => {
			let mut s = settings.lock().await;
			s.config = config::defaults();
			s.saving.defaults();
			PAGES_CHANGED.signal(());
			let _ = write!(out, "ok: defaults in memory — 'save' to keep them");
		}
		Some("erase") => {
			let mut s = settings.lock().await;
			match s.store.as_mut() {
				None => {
					let _ = write!(out, "err: no config partition on this board");
				}
				Some(store) => match store.erase() {
					Ok(()) => {
						// RAM keeps what was on the glass, now unsaved: a run's write goes into the
						// defaults rather than writing it all back (PR #12 review).
						s.saving.erased();
						let _ = write!(out, "ok: erased — next boot uses defaults");
					}
					Err(e) => {
						let _ = write!(out, "err: {e:?}");
					}
				},
			}
		}
		Some(other) => {
			let _ = write!(out, "err: no such command '{other}' — try 'help'");
		}
		None => {
			let _ = write!(out, "err: empty");
		}
	}
	out
}
