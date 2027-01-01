# Phase 7: ESP32-C3 BLE Telemetry Transport & Quiet OLED - Research

**Researched:** 2026-12-31
**Domain:** ESP32-C3 `no_std` Embassy firmware (`vag-dash-fw`), BLE GATT NUS telemetry batching, SSD1322 OLED rendering (`vag-dash-render`), and shared UDS scheduler/guard (`vag-uds-client`, `vag-dash-core`)
**Confidence:** HIGH

<user_constraints>
## User Constraints (from CONTEXT.md)

### Locked Decisions
- **D-01:** Automatically enter "quiet OLED" (`BLE HOST`) mode whenever the connected BLE session holds **≥ 1 active `Subscribe`** — no new BLE command is required. Automatically restore normal OLED panel pages as soon as active BLE subscriptions drop to **0** (explicit `Unsubscribe` of last sub, `Hello` session reset, or BLE disconnect). One-shot BLE commands (`dashcfg` text, `vagcan info --ble`, `vagcan faults --ble`) leave the normal OLED panel running.
- **D-02:** Render a compact status screen on the 256×64 SSD1322 OLED reusing the existing `Frame::Adapter` renderer style — heading (`BLE HOST`), active subscription count, BLE reading/notification rate, and CAN exchange rate (`exch/s`), keeping static-RAM overhead near zero.
- **D-03:** Implement rate-aware ride-along batching for BLE `Reading` frames (pure host-testable core logic in `no_std` crate + Embassy timer integration in `vag-dash-fw` `notifier`):
  - Track active BLE subscriptions' `period_ms` to compute `min_period_ms` (the fastest active subscription cadence).
  - Flush immediately (**0 ms added latency**) on any fast-tier `Reading` (`period_ms <= min_period_ms`), any `Priority::Timing` `Reading`, any one-shot `Answer`, or any `dashcfg` `Text` line — packing all buffered slower `Reading` frames into the same notification up to `notify_size(conn)` (`UART_MTU = 244 B`).
  - Buffer slower `Reading` frames (`period_ms > min_period_ms`) without triggering an immediate `tx.notify()` until either (a) a fast/immediate frame arrives, (b) adding the next frame would exceed `notify_size(conn)`, or (c) the bounded fallback deadline **`min(2 * min_period_ms, 250 ms)`** expires (protecting slow channels if the fastest ECU goes temporarily silent / backed off).
  - Preserve 100% wire compatibility with `vag_uds_transport::link` (`Reassembler` already splits concatenated frames from one BLE chunk).
- **D-04:** Suppress cruise-stalk polling and local button/stalk page or stopwatch transitions while quiet-OLED mode is active (matching `Adapter` mode behavior) — all interaction comes from the Android Auto screen, no stalk polling competes for CAN bus slots, and normal OLED/stalk/button behavior resumes automatically when quiet-OLED ends.
- **D-05:** All board-side radio `Guard` invariants remain permanently enforced (`0x10`/`0x19`/`0x22`/`0x3E` read-only allowlist, road-speed check for session changes, subscription/sweep/walk limits, no raw `slcan` over BLE). Report exact `just fw-ram` static-RAM and `.stack` deltas (before vs after) for both `ble` and `no-ble` builds.

### the agent's Discretion
- Exact module placement of the pure `no_std` ride-along batcher state machine (e.g. `vag-dash-core` or `vag-uds-client`) so it can be thoroughly unit-tested on the host (`cargo test`) without hardware.
- Exact wording/fields of the `mode=` key in `dashcfg state` (e.g., `mode=ble-host` vs `mode=panel`/`mode=adapter`, keeping existing `dashcfg` / e2e parsers compatible).
- Exact visual layout/spacing of the `BLE HOST` screen inside `vag-dash-render` matching `Frame::Adapter`'s typography and `dashsim` preview support.

### Deferred Ideas (OUT OF SCOPE)
- Explicit `host on` / `host off` BLE text toggle (not needed since automatic activation on ≥1 active BLE subscription covers both AA and CLI `watch --ble` / `measure --ble` cleanly; could be revisited only if a user later wants simultaneous OLED + BLE `watch`).
- Plan-snapshot binary frame (`0x09 PlanSnapshot`) — unnecessary once OLED pauses in quiet-OLED mode and BLE subscriptions own 100% of the CAN bus directly.
- `2026-12-05-replace-synthetic-sim-demos-with-real-car-captures-and-fill.md` — v0.4 README documentation media todo; unrelated to Phase 7 firmware BLE transport.
</user_constraints>

<phase_requirements>
## Phase Requirements

| ID | Description | Research Support |
|----|-------------|------------------|
| FWBLE-01 | `vag-dash-fw` `notifier` implements rate-aware ride-along batching for `Reading` frames: readings at the fastest active subscription cadence (plus `Priority::Timing`, one-shot `Answer`, and `dashcfg` text) flush immediately with zero added delay, while slower readings buffer and piggyback in the same notification up to `UART_MTU` (244 B) with a bounded fallback deadline if the fastest ECU goes silent — zero wire-format breaking changes to `vag_uds_transport::link`. | Pure allocation-free `vag_dash_core::ble_batch::Batcher<UART_MTU>` + `reading_urgency()` + `fallback_ms()`, `vag_uds_client::remote::Session` subscription metadata (`period_ms`, `priority`, `min_period_ms()`), `uds_server` batch-draining of `BLE_CLIENT.readings`, and `notifier` `select(OUTBOX.receive(), Timer::at(deadline))` with leak-free `OUTBOX_BYTES` accounting. |
| FWBLE-02 | `vag-dash-fw` supports a host-owned bus ("quiet OLED") session mode triggered over BLE where OLED page polling pauses and the OLED displays an AA/host status screen (yielding 100% CAN budget to the connected host), automatically restoring normal OLED pages on disconnect or session end. | `BLE_SUBS: AtomicU8` published from every `BLE_CLIENT.publish(session)` site; `PanelReads::paused` pausing panel/stalk subscriptions, `F187` `part_reads` retries, and boot fault count via `faults::Hold::BleHost`; `Screen::ble_host()` suppressing all local `Command`s (`Outcome::Ignored`); `Frame::BleHost(BleHost)` rendered in `Adapter` style with 1 s `BitRate` meters and `dashsim` preview; `state_line()` `mode=ble-host` verified compatible with `dashcfg`. |
| FWBLE-03 | All radio `Guard` safety invariants remain enforced (`0x10`/`0x19`/`0x22`/`0x3E` read-only allowlist, road-speed check for session changes, subscription/sweep/walk limits, no raw `slcan` over BLE) and `just fw-ram` stays within budget with static-RAM delta documented. | `vag_uds_client::guard::Guard` remains untouched; refused `Subscribe`s never enter `Session::subs` and never trigger quiet-OLED; `Walk` locks end unit subscriptions and auto-exit quiet-OLED if 0 remain; exact baseline `just fw-ram` captured (`ble` static 137,832 B / stack 167,356 B; `no-ble` static 128,780 B / stack 189,136 B) with projected static delta < 100 B. |
</phase_requirements>

## Project Constraints (from GEMINI.md / AGENTS.md)

- **Safety (MANDATORY):** Never add a write service; UDS allowlist stays strictly `0x22`, `0x19`, `0x10`, `0x3E`. Over BLE, `vag-uds-client::guard` enforces the allowlist, road-speed check, rate/bus-time share, sweep/walk rules, and subscription caps on the board. Never expose raw `slcan` over BLE.
- **No car-specific data in code (MANDATORY):** Never hardcode any vehicle DIDs, scalings, unit names, or part numbers.
- **Firmware RAM budget (MANDATORY):** `just fw-ram` (`crates/dash/vag-dash-fw/ram-budget.sh`) enforces static-RAM ceilings and `.stack` floors for both `ble` and `--no-default-features` (`no-ble`) builds. Every change to `vag-dash-fw` or linked `no_std` crates (`vag-uds-*`, `vag-dash-render`, `vag-dash-core`) must report its exact static-RAM delta; growth over 1 KB must be justified. Panel pixels stay 1-bit packed.
- **Formatting & excluded crates:** Rust edition 2024, hard tabs (`tab_spaces = 2`), `max_width = 150`, Unix newlines (`rustfmt.toml`). Run `just fmt` before committing (formats workspace + excluded `vag-dash-fw` + research crates).
- **Commands & verification:** Use `just` recipes (`just check` = `fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `research-check`, `fw-check`, `fw-ram`, `dead-code`). Never pass `--all-targets` to `dead-code`.
- **Single bus owner:** `Planner` (`BUS`) remains the sole scheduler; one UDS exchange in flight at a time.
- **Commit conventions:** Impersonal Conventional Commits ending with `Assisted-By: <Model Name> <noreply@provider>` (never `Co-Authored-By:`).

## Summary

Phase 7 modifies four existing crates — `vag-uds-client`, `vag-dash-core`, `vag-dash-render`, and the excluded firmware crate `vag-dash-fw` (plus minimal preview/test additions in `vag-dash-host` and `vag-dash-cfg`) — with **zero new external dependencies** and **zero wire-format changes** to `vag_uds_transport::link`. All pure decision logic belongs in host-tested `no_std` crates (`vag-dash-core`, `vag-dash-render`, `vag-uds-client`), leaving `vag-dash-fw/src/bin/dash.rs` as thin Embassy async glue.

Baseline `just fw-ram` measurements show substantial headroom: **`ble`** sits at `137,832 B` static (`18,168 B` below the `156,000 B` ceiling) and `167,356 B` `.stack` (`27,356 B` above the `140,000 B` floor); **`no-ble`** sits at `128,780 B` static (`16,220 B` below `145,000 B`) and `189,136 B` `.stack` (`21,136 B` above `168,000 B`). Because the ride-along batcher holds at most `UART_MTU = 244 B` inside `notifier` and the BLE host telemetry counters use three `AtomicU32`s plus one `AtomicU8` (`13 B` in `.bss`), expected static-RAM growth is well under 100 bytes on `ble` and near 0 bytes on `no-ble`.

Two subtle findings from reading the source files verbatim prevent costly regressions during execution:
1. **`Screen::adapter()` does NOT suppress `Command::Next`/`Previous`** (`crates/dash/vag-dash-render/src/screen.rs:216-222` moves the page cursor on the adapter screen and only ignores `Command::Stopwatch`). Because **D-04** requires suppressing *both* page and stopwatch transitions during quiet-OLED, `Screen` needs an explicit `ble_host()` surface state distinct from `adapter()` where **every** `Command` returns `Outcome::Ignored`.
2. **Pausing only panel channel subscriptions does NOT yield 100% of the CAN bus:** `PanelReads` also schedules `F187` part-number retries every 2 s for absent/refusing units (`500 ms` timeout each) and a once-per-boot multi-ECU `19 02 08` fault count at `t = 10 s` (`2,000 ms` deadline per ECU). Quiet-OLED mode must pause all three (`self.subs`, `self.part_reads`/retries, and `self.count` via a new `faults::Hold::BleHost` variant) and restore all three cleanly when active BLE subscriptions return to 0.

**Primary recommendation:** Implement the pure allocation-free `Batcher<UART_MTU>` + urgency policy in `vag_dash_core::ble_batch`, expose live subscription metadata on `vag_uds_client::remote::Session`, add `Frame::BleHost` + `Screen::ble_host()` in `vag-dash-render` and `Hold::BleHost` in `vag_dash_core::faults`, and wire `BLE_SUBS` / `notifier` / `PanelReads` / `panel_task` / `control_task` / `state_line` in `vag-dash-fw/src/bin/dash.rs`.

## Architectural Responsibility Map

| Capability | Primary Tier | Secondary Tier | Rationale |
|------------|-------------|----------------|-----------|
| Subscription metadata (`period_ms`, `priority`, `min_period_ms`, active count) | `vag-uds-client` (`remote::Session`) | `vag-dash-fw` (`BLE_CLIENT` / `BLE_SUBS`) | `Session` already owns `subs: BTreeMap<u16, Live>` and `Guard` enforcement; deriving count/min-period from `Session` ensures refused or ended subscriptions never desync quiet-OLED or batching tiers. |
| Ride-along batching state machine & fallback deadline math | `vag-dash-core` (`ble_batch`) | `vag-dash-fw` (`notifier` + `OUTBOX_BYTES`) | Pure `no_std`, allocation-free state machine is 100% host-testable (`cargo test`); `notifier` only drives it with Embassy `select(OUTBOX.receive(), Timer::at(deadline))` and `tx.notify()`. |
| Quiet-OLED bus pausing (panel subs, stalk subs, `F187` retries, fault count hold) | `vag-dash-fw` (`can_task` / `PanelReads`) | `vag-dash-core` (`faults::Hold::BleHost`) | `can_task` owns `PanelReads` and drives `Planner`; `Hold::BleHost` reuses the proven `Count` pause/resume state machine without duplicating fault-count logic. |
| Quiet-OLED screen state & local input suppression | `vag-dash-render` (`Screen::ble_host`) | `vag-dash-fw` (`panel_task`, `control_task`) | `Screen` is the host-tested single source of truth for glass state, stopwatch termination, alarm suspension, and `Command` outcomes. |
| `BLE HOST` OLED layout rendering | `vag-dash-render` (`Frame::BleHost`) | `vag-dash-fw` (`panel_task`), `vag-dash-host` (`dashsim`) | Reuses `AdapterFonts` (`u8g2_font_7x13B_tr`, `9x15B_mr`, `6x10_tf`) and `embedded-graphics` layout tests; `dashsim` renders live USB `FRAME` mirror and offline preview shots. |
| Wire framing & radio `Guard` safety | `vag-uds-transport::link`, `vag-uds-client::guard` | — | Permanently unchanged; `Reassembler::push` already splits concatenated frames from one notification, and `Guard` stays unconditionally enforced. |

## Standard Stack

### Core (Existing Workspace & Firmware Stack — No New Crates)

| Library | Version | Purpose | Why Standard |
|---------|---------|---------|--------------|
| Rust toolchain (firmware) | `stable` (`rustc 1.100.0`, edition `2024`, target `riscv32imc-unknown-none-elf`) [VERIFIED: `crates/dash/vag-dash-fw/rust-toolchain.toml:1-4`, `rustc --version`] | ESP32-C3 `no_std` firmware compilation | Configured by `rust-toolchain.toml` and `Cargo.toml` (`rust-version = "1.86"`). |
| `trouble-host` | `0.2.4` [VERIFIED: `crates/dash/vag-dash-fw/Cargo.toml:159`] | BLE GATT peripheral & NUS `tx.notify()` | Existing BLE stack; exposes `conn.raw().att_mtu()` clamped by `notify_size(conn)` to `20..=244 B`. |
| `embassy-time` / `embassy-futures` / `embassy-sync` | `0.4.0` / `0.1.1` / `0.7.2` [VERIFIED: `crates/dash/vag-dash-fw/Cargo.toml:107,169-170`] | `Timer::at`, `select`, `Channel`, `Signal`, `BlockingMutex` | Existing async runtime on ESP32-C3 (`task-arena-size-20480`). |
| `heapless` | `0.8.0` [VERIFIED: `crates/dash/vag-dash-core/Cargo.toml:28`] | Fixed-capacity `no_std` collections | Already linked by `vag-dash-core` and `vag-dash-fw`. |
| `embedded-graphics` / `u8g2-fonts` | `0.8` / `0.8` [VERIFIED: `crates/dash/vag-dash-render/Cargo.toml:9-10`] | 256×64 monochrome OLED rendering & bitmap fonts | Already linked by `vag-dash-render`; `AdapterFonts` glyphs are already in flash. |
| `vag-uds-can::wire::BitRate` | workspace [VERIFIED: `crates/uds/vag-uds-can/src/wire.rs:36-69`] | Wrapping-counter per-second window rate meter | Already linked in `vag-dash-fw` and used by `panel_task` for `Frame::Adapter`; directly reusable for BLE reading/s, notify/s, and CAN exch/s meters. |

### Installation & Package Legitimacy Audit

No external packages are installed or added in Phase 7. All changes use existing workspace crates and dependencies already pinned in `Cargo.lock` and `crates/dash/vag-dash-fw/Cargo.lock`.

## Baseline Firmware RAM Budget (Measured)

Measured verbatim via `just fw-ram` (`crates/dash/vag-dash-fw/ram-budget.sh`, `VAGCAN_DASH_NO_CAR=1`, release profile) on `2026-12-31` [VERIFIED: `just fw-ram` output]:

| Build | `.data` | `.bss` | `.noinit` | `iram` (`.rwdata_dummy`) | `static` (ceiling) | Static Headroom | `.stack` (floor) | Stack Headroom |
|-------|--------:|-------:|----------:|------------------------:|-------------------:|----------------:|-----------------:|---------------:|
| `ble` (default) | 7,708 B | 130,124 B | 0 B | 15,318 B | **137,832 B** (`156,000 B`) | 18,168 B | **167,356 B** (`140,000 B`) | 27,356 B |
| `no-ble` (`--no-default-features`) | 1,980 B | 126,800 B | 0 B | 2,590 B | **128,780 B** (`145,000 B`) | 16,220 B | **189,136 B** (`168,000 B`) | 21,136 B |

Key statics from `ble` baseline [VERIFIED: `just fw-ram` output]:
- `HEAP`: `73,728 B`, `embassy_executor::_export::ARENA`: `20,484 B` (`task-arena-size-20480`), `SLCAN_PORT`: `18,500 B`, `usb::LINES`: `4,192 B`, `DEFAULT_POOL`: `4,100 B`, `PANEL_PICTURE`: `2,064 B`, `FRAMEBUFFER`: `2,049 B`, `INBOX`: `1,024 B`, `USB_CLIENT`: `936 B`, `BLE_CLIENT`: `936 B`.

**Projected Phase 7 static-RAM delta:**
- New statics on `ble`: `BLE_SUBS: AtomicU8` (1 B), `BLE_READINGS: AtomicU32` (4 B), `BLE_NOTIFIES: AtomicU32` (4 B), `CAN_EXCHANGES: AtomicU32` (4 B) → **~16 B** in `.bss` (aligned).
- `Screen::surface` replaces `Screen::adapter: bool` → **0 B** delta.
- `PanelReads::paused: bool` → **≤ 4 B** (likely 0 B in struct padding).
- `Batcher<UART_MTU>` (~272 B) lives inside `notifier`'s async state (in `main`'s future inside `ARENA`, which is fixed at `20,484 B` in `.bss`) → **0 B** `.bss` growth; verify `spawner.spawn` succeeds and `just fw-ram` `.stack` stays well above `140,000 B`.
- On `no-ble`: `BLE_SUBS`, `BLE_READINGS`, `BLE_NOTIFIES`, and `Batcher` are gated behind `#[cfg(feature = "ble")]` → **≤ 8 B** delta (`CAN_EXCHANGES` can also be `#[cfg(feature = "ble")]` for **0 B** delta on `no-ble`!).

## Architecture Patterns

### System Architecture Diagram

```text
                       ┌─────────────────────────────────────────────────────────────┐
                       │                 ESP32-C3 (vag-dash-fw)                      │
                       │                                                             │
 BLE RX Write ────────►│ INBOX ──► uds_server ──► Session (Guard + subs meta)        │
 (NUS 6e400002)        │              │               │           │                  │
                       │              │               │           ▼ publish          │
                       │              │               │     BLE_SUBS (AtomicU8)      │
                       │              │               │     (0 ⇄ >=1 triggers        │
                       │              │               │      PAGES_CHANGED +         │
                       │              │               │      STATE_CHANGED)          │
                       │              │               ▼                              │
                       │              │         Planner (BUS) ◄──── can_task         │
                       │              │               │               │  ▲           │
                       │              │               │     paused? ──┘  │           │
                       │              │               │  (if BLE_SUBS>0: │           │
                       │              │               │   drop panel/    │           │
                       │              │               │   stalk subs,    │           │
                       │              │               │   pause F187,    │           │
                       │              │               │   Hold::BleHost) │           │
                       │              │               ▼                  │           │
                       │              │    BLE_CLIENT.readings/answers   │           │
                       │              │    (batch-drained per turn)      │           │
                       │              ▼                                  │           │
                       │    Outgoing { bytes, Urgency, is_reading }      │           │
                       │              │  (via OUTBOX_BYTES.send)         │           │
                       │              ▼                                  │           │
                       │    OUTBOX ──► notifier                          │           │
                       │               ├─ Batcher<244> (vag-dash-core)   │           │
                       │               ├─ Immediate: flush NOW (+drain)  │           │
                       │               ├─ RideAlong: hold until fast,    │           │
                       │               │    MTU full, or min(2*min,250ms)│           │
                       │               ├─ tx.notify() ──► BLE TX Notify  │           │
                       │               └─ OUTBOX_BYTES.written(flushed)  │           │
                       │                                                 │           │
 Physical Buttons / ──►│ input_task ─► COMMANDS ─► control_task ──► Screen           │
 dashsim BTN           │                             (BleHost =>     │               │
                       │                              Outcome::      ▼               │
                       │                              Ignored)   panel_task (200ms)  │
                       │                                         ├─ adapter_mode()?  │
                       │                                         │    Frame::Adapter │
                       │                                         ├─ ble_host_active()?│
                       │                                         │    Frame::BleHost │
                       │                                         │    -> OLED + USB  │
                       │                                         └─ else: normal     │
                       │                                              OLED + USB     │
                       └─────────────────────────────────────────────────────────────┘
```

### Pattern 1: Subscription Metadata on `vag_uds_client::remote::Session`

**What:** Extend `Live` in `crates/uds/vag-uds-client/src/remote.rs:157-161` to retain `period_ms: u16` and `priority: Priority` from `Subscribe` (`crates/uds/vag-uds-transport/src/link.rs:256-267`), and expose read-only query helpers on `Session`.

Existing verbatim `Live` definition [VERIFIED: `crates/uds/vag-uds-client/src/remote.rs:157-161`]:
```rust
#[derive(Debug, Clone, Copy)]
struct Live {
	id: SubId,
	request_id: u16,
}
```
Existing verbatim `Subscribe` fields [VERIFIED: `crates/uds/vag-uds-transport/src/link.rs:256-267`]:
```rust
pub struct Subscribe {
	pub sub: u16,
	pub request_id: u16,
	pub response_id: u16,
	pub did: u16,
	pub period_ms: u16,
	pub priority: Priority,
}
```

**Prescribed extension in `crates/uds/vag-uds-client/src/remote.rs`:**
```rust
/// Rate and priority of one live subscription, for carrier-side batching policy.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SubscriptionMeta {
	pub period_ms: u16,
	pub priority: Priority,
}

#[derive(Debug, Clone, Copy)]
struct Live {
	id: SubId,
	request_id: u16,
	period_ms: u16,
	priority: Priority,
}

// On `impl Session`:
pub fn subscription_count(&self) -> usize {
	self.subs.len()
}

pub fn min_period_ms(&self) -> Option<u16> {
	self.subs.values().map(|live| live.period_ms).min()
}

pub fn subscription(&self, host_sub: u16) -> Option<SubscriptionMeta> {
	self.subs.get(&host_sub).map(|live| SubscriptionMeta {
		period_ms: live.period_ms,
		priority: live.priority,
	})
}
```

**Why this is exact:**
- Every path that ends a subscription (`Unsubscribe`, `Subscribe` replacement, `close()`/`Hello`, `ReadingTooLarge` in `deliver()`, `Walk` in `end_unit()`, cable timing preemption in `drain_taken_timing()`) removes from `self.subs`.
- Every refused `Subscribe` (`Verdict::Refuse(...)` or `push_refused(...)`) never inserts into `self.subs`.
- Therefore `session.subscription_count() > 0` is an exact, tamper-proof invariant for quiet-OLED activation, and `session.min_period_ms()` is always exact at the moment `uds_server` classifies each outgoing `Message::Reading`.

### Pattern 2: Pure `no_std` Allocation-Free Ride-Along Batcher in `vag_dash_core::ble_batch`

**What:** New module `crates/dash/vag-dash-core/src/ble_batch.rs` (allocation-free `#![no_std]`, matching `vag-dash-core`'s contract in `crates/dash/vag-dash-core/src/lib.rs:4`).

**Constants & policy functions:**
```rust
/// Upper bound on how long a slow `Reading` waits for a fast-tier ride-along
/// before flushing on its own (D-03).
pub const MAX_FALLBACK_MS: u64 = 250;

/// Bounded fallback wait for slower subscriptions when `min_period_ms` is the fastest active cadence.
pub const fn fallback_ms(min_period_ms: u16) -> u64 {
	let twice = (min_period_ms as u64).saturating_mul(2);
	if twice < MAX_FALLBACK_MS { twice } else { MAX_FALLBACK_MS }
}

/// Delivery urgency of one encoded BLE payload.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Urgency {
	/// Flush immediately (0 ms added delay), carrying any buffered ride-along frames.
	Immediate,
	/// Buffer to ride along with the next immediate flush, MTU fill, or `fallback_ms` deadline.
	RideAlong { fallback_ms: u64 },
}

/// Classify a `Message::Reading` against the active session's cadence metadata.
///
/// Immediate on:
/// - error/refusal outcomes (`Outcome::Refused`, `Outcome::BusError`) or ended/unknown sub (`meta == None`),
/// - `Priority::Timing` (`is_timing == true`),
/// - fast-tier cadence (`period_ms <= min_period_ms`), or no active `min_period_ms`.
///
/// RideAlong otherwise, with `fallback_ms(min_period_ms)`.
pub const fn reading_urgency(
	period_ms: Option<u16>,
	is_timing: bool,
	min_period_ms: Option<u16>,
	is_error_or_refusal: bool,
) -> Urgency {
	if is_error_or_refusal || is_timing {
		return Urgency::Immediate;
	}
	let (Some(period), Some(fastest)) = (period_ms, min_period_ms) else {
		return Urgency::Immediate;
	};
	if period <= fastest {
		Urgency::Immediate
	} else {
		Urgency::RideAlong {
			fallback_ms: fallback_ms(fastest),
		}
	}
}
```

**State machine (`Batcher<const CAP: usize>`):**
```rust
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PushOutcome {
	/// Appended into the batch buffer; check `should_flush(now_ms, mtu)` (or wait for `deadline_ms()`).
	Accepted,
	/// Did not fit alongside existing buffered bytes (flush existing buffer first, then retry item).
	NeedFlushFirst,
	/// Buffer is empty and item alone exceeds `mtu.min(CAP)` (send item directly in `link::chunks`).
	SendDirect,
}

pub struct Batcher<const CAP: usize> {
	buf: [u8; CAP],
	len: usize,
	deadline_ms: Option<u64>,
	flush_now: bool,
	readings: u16,
}
```

**Exact `Batcher` transition rules:**
1. **`push(bytes, urgency, is_reading, now_ms, mtu)`** with `limit = mtu.min(CAP)`:
   - If `bytes.is_empty()`: return `PushOutcome::Accepted`.
   - If `self.len == 0 && bytes.len() > limit`: return `PushOutcome::SendDirect`.
   - If `self.len > 0 && self.len + bytes.len() > limit`: return `PushOutcome::NeedFlushFirst`.
   - Copy `bytes` into `self.buf[self.len..self.len + bytes.len()]`, advance `self.len += bytes.len()`, increment `self.readings += u16::from(is_reading)`.
   - Match `urgency`:
     - `Urgency::Immediate` → `self.flush_now = true; self.deadline_ms = None;`
     - `Urgency::RideAlong { fallback_ms }`:
       - If `!self.flush_now`:
         - `let target = now_ms.saturating_add(fallback_ms);`
         - `self.deadline_ms = Some(match self.deadline_ms { Some(cur) => cur.min(target), None => target });`
   - If `self.len >= limit`: `self.flush_now = true; self.deadline_ms = None;`
   - Return `PushOutcome::Accepted`.
2. **`should_flush(now_ms, mtu) -> bool`**:
   - `!self.is_empty() && (self.flush_now || self.len >= mtu.min(CAP) || self.deadline_ms.is_some_and(|d| now_ms >= d))`
3. **`deadline_ms() -> Option<u64>`**:
   - `if self.is_empty() || self.flush_now { None } else { self.deadline_ms }`
4. **`as_bytes() -> &[u8]`**, **`readings() -> u16`**, **`clear()`** (resets `len = 0`, `deadline_ms = None`, `flush_now = false`, `readings = 0`).

### Pattern 3: `uds_server`, `Outgoing`, `OUTBOX_BYTES`, and `notifier` Integration (`vag-dash-fw`)

**1. `Outgoing` enum (`crates/dash/vag-dash-fw/src/bin/dash.rs:557-563`):**
Existing verbatim definition [VERIFIED: `crates/dash/vag-dash-fw/src/bin/dash.rs:557-563`]:
```rust
#[cfg(feature = "ble")]
enum Outgoing {
	/// One text line, one notification.
	Text(Vec<u8>),
	/// One encoded link frame, cut at the notification size.
	Frame(Vec<u8>),
}
```
Update to carry batching metadata:
```rust
#[cfg(feature = "ble")]
enum Outgoing {
	/// One text line (`dashcfg` reply or `state` push): always immediate.
	Text(Vec<u8>),
	/// One encoded link frame with its ride-along urgency and whether it is a `Reading`.
	Frame {
		bytes: Vec<u8>,
		urgency: Urgency,
		is_reading: bool,
	},
}
```
Add helper methods `bytes(&self) -> &[u8]`, `urgency(&self) -> Urgency` (`Text` → `Urgency::Immediate`), `is_reading(&self) -> bool` (`Text` → `false`).

**2. `uds_server` batch-draining of `client.readings` & urgency tagging (`dash.rs:1380-1416`):**
- When `Either3::First(Either4::Third(delivery))` fires:
  ```rust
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
  ```
- When encoding each `message` in `out`:
  ```rust
  let min_period = session.min_period_ms();
  for message in out {
      let (urgency, is_reading) = match &message {
          Message::Reading(r) => {
              let meta = session.subscription(r.sub);
              let is_err = matches!(r.outcome, link::Outcome::Refused(_) | link::Outcome::BusError(_));
              let u = ble_batch::reading_urgency(
                  meta.map(|m| m.period_ms),
                  meta.is_some_and(|m| m.priority == link::Priority::Timing),
                  min_period,
                  is_err,
              );
              (u, true)
          }
          _ => (Urgency::Immediate, false),
      };
      match link::encode(&message) {
          Ok(frame) => {
              let bytes = frame.len();
              OUTBOX_BYTES
                  .send(&OUTBOX, Outgoing::Frame { bytes: frame, urgency, is_reading }, bytes)
                  .await;
          }
          Err(e) => note!("ble: an answer for the host did not encode: {e}"),
      }
  }
  ```
- Note on `ReadingTooLarge`: if `session.deliver` unsubscribed `r.sub`, `session.subscription(r.sub)` is `None` AND `r.outcome` is `Outcome::Refused(_)`, so `reading_urgency` returns `Urgency::Immediate`.

**3. `notifier` loop (`dash.rs:1246-1298`) with exact `OUTBOX_BYTES` accounting:**
```rust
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

		// 1. Obtain the next item (carried, immediately queued, or awaited with optional deadline).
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

		// 2. Feed `incoming` into `batcher`, handling overflow or oversize direct send.
		if let Some(item) = incoming {
			match batcher.push(item.bytes(), item.urgency(), item.is_reading(), ms(), size) {
				PushOutcome::Accepted => {}
				PushOutcome::NeedFlushFirst => {
					carry = Some(item);
					// Flush existing batch immediately below.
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
					// Batcher is guaranteed empty; item exceeds `size` (e.g. large Answer or Text at MTU 20).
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

		// 3. If ready to flush, opportunistically pack any already-queued OUTBOX items that fit.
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
```

**Why `OUTBOX_BYTES` stays 100% leak-free:**
- Every byte enqueued via `OUTBOX_BYTES.send(&OUTBOX, item, bytes)` is held in exactly one place: `OUTBOX`, `carry`, or `batcher`.
- `OUTBOX_BYTES.written(len)` is called **only** after `notify_chunk` finishes, for the exact `len` flushed (never including `carry`).
- `batcher` holds at most `UART_MTU = 244 B` out of `QUEUED_OUT_BYTES = 8,192 B` (`< 3%`), so buffering can never stall producers.
- On disconnect, `serve()` (`dash.rs:1148-1154`) cancels `notifier` and should clear `OUTBOX.clear(); OUTBOX_BYTES.clear();` on exit in addition to entry (`dash.rs:1133-1135`) so no buffered `Vec<u8>`s linger on the 72 KB heap between connections.

### Pattern 4: Quiet-OLED Lifecycle, Precedence & `PanelReads` Pausing (`FWBLE-02`)

**1. Shared state & transition helper (`dash.rs`):**
- `#[cfg(feature = "ble")] static BLE_SUBS: AtomicU8 = AtomicU8::new(0);`
- `#[cfg(feature = "ble")] static BLE_READINGS: AtomicU32 = AtomicU32::new(0);`
- `#[cfg(feature = "ble")] static BLE_NOTIFIES: AtomicU32 = AtomicU32::new(0);`
- `#[cfg(feature = "ble")] static CAN_EXCHANGES: AtomicU32 = AtomicU32::new(0);`
- Single-writer atomic increment helper (safe on `riscv32imc` without CAS):
  ```rust
  #[cfg(feature = "ble")]
  fn bump(counter: &AtomicU32, delta: u32) {
      counter.store(counter.load(Ordering::Relaxed).wrapping_add(delta), Ordering::Relaxed);
  }
  ```
- Query helpers (clean on both `ble` and `no-ble`):
  ```rust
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
  ```
- Publish helper called at BOTH BLE publish sites (`uds_server` line `1404` and `serve()` disconnect line `1150`):
  ```rust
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
  ```
  Notice: `BLE_CLIENT.publish(session)` is called on every single step of `uds_server` (`Subscribe`, `Unsubscribe`, `Hello`, `deliver` including `ReadingTooLarge`, `poll` including `Walk` lock and `drain_taken_timing`) AND on `serve()` exit (BLE disconnect). Calling `publish_ble(session)` at those two sites covers **100%** of subscription lifecycle transitions automatically.

**2. Precedence rule (`Adapter` > `BleHost` > `Panel`):**
- `can_task`: `adapter_wanted()` takes TWAI pins for `slcan::serve`; BLE subscriptions stay registered in `Planner` and resume when adapter mode ends.
- `panel_task`: `if adapter_mode() { ... } else if ble_host_active() { ... } else { ... }`.
- `state_line()`:
  ```rust
  let mode = if adapter_mode() {
      "adapter"
  } else if ble_host_active() {
      "ble-host"
  } else {
      "panel"
  };
  ```
- `STATE_LINE_LONGEST` (`dash.rs:1473`): update `" mode=adapter".len()` (13) to `" mode=ble-host".len()` (14); total grows from 234 to 235 B, still well inside `UART_MTU = 244 B` (compile-time `assert!(STATE_LINE_LONGEST <= UART_MTU)` verified).
- `vag-dash-cfg` (`crates/dash/vag-dash-cfg/src/main.rs:115,163-176`): `DashState::parse` stores `mode` as `Option<String>` and `DashState::bus()` matches `Some("adapter")` vs `_ => "not counted yet"`, while showing `exch=…/s` normally when a window has closed. `mode=ble-host` is 100% compatible with existing `dashcfg` and e2e tests.

**3. `PanelReads` pausing & restoring in `can_task` (`dash.rs:1890-2494`):**
Add `paused: bool` to `PanelReads` (initialized to `false`).
- In `panel_bus` loop (`dash.rs:1890-1989`):
  - After `PAGES_CHANGED` check (`panel.follow_pages(bus, settings).await`), **skip** `panel.ask_again_when_due(bus)` and `panel.lever_tick()` while `panel.paused` is `true`!
  - `panel.count_step(bus)` STILL runs, passing `hold = Some(Hold::BleHost)` when `panel.paused` is `true`, which cancels any queued fault-count request in `Planner` and pauses the walk cleanly.
  - After `rate.ended(...)` (`dash.rs:1945`), call `#[cfg(feature = "ble")] bump(&CAN_EXCHANGES, 1);`.
  - In `Next::Idle` (`dash.rs:1971-1978`), pass `(!panel.paused).then(|| panel.next_retry()).flatten()` and `(!panel.paused).then(|| panel.next_close()).flatten()` so the bus task doesn't wake pointlessly for paused retries/lever timers.
- In `PanelReads::follow_pages` (`dash.rs:2294-2342`):
  - Read `let paused = ble_host_active();`
  - If `paused`:
    - If `!self.paused`:
      - Set `self.paused = true;`
      - Unsubscribe every `self.subs[index]` (`0..CHANNEL_COUNT`) in `Planner` and clear `VALUES` (`store(index, None, STALE).await`), matching `unsubscribe_unit`.
      - Cancel every queued `self.part_reads[u]` (`if planner.cancel(req) { self.part_reads[u] = None; }`).
      - Reset lever state: `self.stalk.lost(); self.closer.lost();` (identical to `can_task` adapter exit at `dash.rs:1847-1848`).
    - Return immediately (do not subscribe any panel/stalk channels!).
  - If `!paused` and `self.paused` was `true`:
    - Set `self.paused = false;`
    - Re-ask part numbers for any unit still `Check::Pending | Check::Absent` with `self.part_reads[u].is_none()` and `self.units[u].retry_in_ms(now).is_none()`.
    - Proceed through normal `follow_pages` reconciliation (guaranteed to run because `was_paused` is included in the early-return check, re-subscribing all `Check::Matched` units immediately!).
- In `PanelReads::act` (`dash.rs:2269-2279`):
  - If `self.paused`: on `Action::Subscribe` or `Action::Ask`, do nothing (the unit's `Check` state is already updated; `follow_pages` acts when `paused` ends); on `Action::DropAndAsk`, call `self.unsubscribe_unit(u, bus).await` without re-asking.
- In `vag_dash_core::faults` (`crates/dash/vag-dash-core/src/faults.rs:84-89, 215-217`):
  - Add `Hold::BleHost` variant:
    ```rust
    /// A BLE host holds active subscriptions and owns the CAN bus ("quiet OLED" mode).
    BleHost,
    ```
  - Display in `Line::Waiting(Hold::BleHost)`:
    ```rust
    Line::Waiting(Hold::BleHost) => f.write_str("waiting while a BLE host owns the bus"),
    ```

### Pattern 5: `Screen::ble_host()` and `Frame::BleHost` (`vag-dash-render`)

**1. `Screen` in `crates/dash/vag-dash-render/src/screen.rs`:**
Replace `adapter: bool` (`screen.rs:105`) with:
```rust
#[derive(Clone, Copy, PartialEq, Eq)]
enum Surface {
	Page,
	Adapter,
	BleHost,
}
```
- `Screen::frame(...)`: `self.surface = Surface::Page;`
- `Screen::adapter(&mut self)`: `self.surface = Surface::Adapter; self.drawn = None; self.set_stopwatch(false); self.alarms.glass_lost();`
- `Screen::ble_host(&mut self)`: `self.surface = Surface::BleHost; self.drawn = None; self.set_stopwatch(false); self.alarms.glass_lost();`
- `Screen::command(&mut self, command: Command, cursor: &mut u8, pages: u8) -> Outcome`:
  ```rust
  match self.surface {
      Surface::BleHost => return Outcome::Ignored,
      Surface::Adapter => {
          return match command {
              Command::Next => page(cursor, pages::next(*cursor, pages)),
              Command::Previous => page(cursor, pages::previous(*cursor, pages)),
              Command::Stopwatch => Outcome::Ignored,
          };
      }
      Surface::Page => {}
  }
  ```
- In `control_task` (`dash.rs:964`), before calling `command(...)`:
  ```rust
  let outcome = screen.lock(|cell| {
      let mut screen = cell.borrow_mut();
      if ble_host_active() && !adapter_mode() {
          screen.ble_host();
      }
      screen.command(command, &mut s.config.active_page, PAGE_COUNT)
  });
  ```
  This eliminates the 0..200 ms race between `BLE_SUBS` becoming `> 0` and `panel_task`'s next tick.
- Update `Outcome::Ignored` log at `dash.rs:989`:
  ```rust
  Outcome::Ignored => note!(
      "{source}: {} does nothing on the {} screen",
      command.name(),
      if adapter_mode() { "adapter" } else { "BLE host" }
  ),
  ```

**2. `Frame::BleHost` in `crates/dash/vag-dash-render/src/frame.rs` and `render.rs`:**
- Add `pub struct BleHost` to `frame.rs` (and `pub use frame::BleHost;` or keep in `frame`, matching `Adapter`):
  ```rust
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
  ```
- Add `BleHost(BleHost)` variant to `pub enum Frame<'a>` (`frame.rs:86-120`).
- In `render.rs:270`:
  ```rust
  if matches!(frame, Frame::Adapter(_) | Frame::BleHost(_)) {
      return draw_frame(frame, board.rates, theme, target, true);
  }
  ```
- In `render.rs:356`:
  ```rust
  Frame::BleHost(state) => ble_host(state, target),
  ```
- **Typography & exact lines in `ble_host` (`render.rs`, reusing `AdapterFonts` verbatim [VERIFIED: `crates/dash/vag-dash-render/src/render.rs:624-638`]):**
  - **Title (`u8g2_font_7x13B_tr`, top-left at `(ADAPTER_LEFT=4, ADAPTER_TOP=2)`):** `"BLE HOST"`
  - **Main line (`u8g2_font_9x15B_mr`, centred, STRICTLY ASCII — no `·`!):**
    - `"{subs} sub  {can} exch/s"` (singular when `subs == 1`, `"subs"` otherwise; `can` is `"{n}"` or `"--"` when `None`).
    - Width check: worst case `"32 subs  999 exch/s"` = 19 chars × 9 px = 171 px ≤ 256 px.
  - **Detail line 1 (`u8g2_font_6x10_tf`, centred, supports `\u{b7}`):**
    - `"ble {rdg} rdg/s \u{b7} {ntf} ntf/s"` (with `"--"` for `None`).
    - Width check: worst case `"ble 999 rdg/s · 999 ntf/s"` = 25 chars × 6 px = 150 px ≤ 256 px.
  - **Detail line 2 (`u8g2_font_6x10_tf`, centred):**
    - `"panel paused"` (12 chars × 6 px = 72 px ≤ 256 px).
  - Vertical geometry reuses the exact `adapter_layout` formula (`band = title_y + title_h + LINE_GAP`, `block = main_h + LINE_GAP + small_h + LINE_GAP + small_h`, `top = band + ((height - band - block) / 2).max(0)`), guaranteed zero overlap and `Report::default()` on 256×64 `PANEL`.
- **In `panel_task` (`dash.rs:2886, 2938-2964`):**
  - Replace `let mut meters: Option<(BitRate, BitRate)> = None;` with a small enum `enum PanelMeters { Adapter(BitRate, BitRate), #[cfg(feature = "ble")] BleHost { readings: BitRate, notifies: BitRate, exch: BitRate } }` so both modes share one `Option<PanelMeters>` slot in the task future.
  - When `ble_host_active()` (after checking `if adapter_mode()`):
    - Call `screen.lock(|cell| cell.borrow_mut().ble_host());`
    - Update the three `BitRate::new(RATE_WINDOW_MS)` meters from `BLE_READINGS`, `BLE_NOTIFIES`, `CAN_EXCHANGES`.
    - Draw `Frame::BleHost(BleHost { subs: ble_subs(), readings_per_s, notifies_per_s, can_exch_per_s })` via `draw_with(...)`.
    - Show on OLED (`oled.show(framebuffer, brightness).await`).
    - **Also publish to `PANEL_PICTURE` + `PANEL_READY.signal(())`** so `just dashsim` over USB mirrors the live `BLE HOST` screen during bench testing!
- **In `dashsim` (`crates/dash/vag-dash-host/src/bin/dashsim.rs:942`):**
  - Add `ble-host-active` and `ble-host-measuring` shots in `shots::render_all()` alongside the `adapter-*` shots so `dashsim --shots` previews and checks `Frame::BleHost`.

### Anti-Patterns to Avoid
- **Putting `·` (`\u{b7}`) in `u8g2_font_9x15B_mr`:** `_mr` is ASCII-only (`0x20..=0x7F`); using `·` sets `Report::glyph_missing = true` and drops the character. Use `·` only in `u8g2_font_6x10_tf`.
- **Using `AtomicU32::fetch_add` or `AtomicBool::swap`:** `riscv32imc-unknown-none-elf` lacks atomic CAS instructions (`dash.rs:1835, 2082`). Always use single-writer `load` + `wrapping_add` + `store`.
- **Using `Screen::adapter()` for quiet-OLED:** `Screen::adapter()` still lets `Command::Next`/`Previous` turn pages (`screen.rs:216-222`), violating D-04.
- **Holding `OUTBOX` items without keeping them in `OUTBOX_BYTES`:** Crediting `OUTBOX_BYTES.written(...)` before `tx.notify()` breaks back-pressure; failing to credit flushed bytes (or double-crediting `carry`) leaks `OUTBOX_BYTES` until `QUEUED_OUT_BYTES` permanently blocks `uds_server` and `state_pushes`.
- **Adding a `0x09` wire frame or changing `vag_uds_transport::link` framing:** Explicitly out of scope (D-03, Deferred Ideas); `Reassembler::push` already handles concatenated frames per BLE notification.
- **Leaving `part_reads` (`F187`) or `Count` (`19 02 08`) active during quiet-OLED:** Either one steals 500–2,000 ms blocks of CAN bus time from the BLE host.

## Don't Hand-Roll

| Problem | Don't Build | Use Instead | Why |
|---------|-------------|-------------|-----|
| Multi-frame BLE stream splitting | Custom batch header or length prefix in BLE notifications | Existing `vag_uds_transport::link` concatenation + `Reassembler::push` [VERIFIED: `crates/uds/vag-uds-transport/src/link.rs:655-716`] | `Reassembler` already decodes arbitrary concatenated `Reading`/`Answer`/`Text` pieces from one BLE chunk with zero wire-format breakage. |
| Per-second rate estimation on OLED | Custom sliding timestamp ring buffer | Existing `vag_uds_can::wire::BitRate` [VERIFIED: `crates/uds/vag-uds-can/src/wire.rs:36-69`] | Allocation-free 32 B wrapping-counter window meter, already linked in `vag-dash-fw`, handles counter wrap and clock-backwards edge cases. |
| Boot fault-count pausing | Ad-hoc boolean skip in `can_task` that orphans a queued `ReqId` | Existing `vag_dash_core::faults::Count` + new `Hold::BleHost` [VERIFIED: `crates/dash/vag-dash-core/src/faults.rs:345-361`] | `Count::step` already cancels queued planner requests, logs waiting/resumed once, and accounts `paused_ms` separately from `took_ms`. |
| New OLED fonts for `BLE HOST` | Importing extra `u8g2_fonts` faces | Existing `AdapterFonts` (`7x13B_tr`, `9x15B_mr`, `6x10_tf`) [VERIFIED: `crates/dash/vag-dash-render/src/render.rs:630-638`] | Zero additional flash/RAM footprint and guaranteed visual consistency with `Frame::Adapter`. |

## Common Pitfalls

### Pitfall 1: `OUTBOX_BYTES` Accounting Drift Under Carry / Oversize / Disconnect
**What goes wrong:** `uds_server` and `state_pushes` hang forever waiting in `OUTBOX_BYTES.send(...)` because `queued` drifted up, or heap grows unbounded because `written()` was called early.
**Why it happens:** `carry` or `Batcher` holds bytes already added to `OUTBOX_BYTES`, and a naive flush credits `incoming.len()` instead of `batcher.len()`, or fails to clear `OUTBOX_BYTES` on disconnect.
**How to avoid:** Maintain the invariant: `OUTBOX_BYTES.queued == sum(OUTBOX) + sum(carry) + batcher.len()`. Only call `OUTBOX_BYTES.written(len)` for the exact `len` passed to `notify_chunk` after `tx.notify()` completes; clear `OUTBOX` and `OUTBOX_BYTES` on both entry and exit of `serve()`.
**Warning signs:** `dashcfg state` stops answering or `BLE_CLIENT.dropped` climbs steadily after several minutes of subscriptions.

### Pitfall 2: Same-Exchange Multi-DID Readings Splitting Into Separate BLE Notifications
**What goes wrong:** A single `22 d1 d2 d3 d4` CAN exchange produces 4 `Delivery::Reading` items at the same `at_ms`, but `uds_server` yields after pushing the first fast reading and `notifier` fires a 16-byte notification before readings 2–4 enter `OUTBOX`.
**Why it happens:** `uds_server` currently calls `client.readings.receive().await` once per loop iteration (`dash.rs:1397`), encoding 1 delivery per iteration.
**How to avoid:** In `uds_server`'s `Either4::Third(delivery)` arm, drain all immediately queued items via `while let Ok(more) = client.readings.try_receive()` before publishing/encoding, and in `notifier` drain `OUTBOX.try_receive()` up to `size` right before flushing.
**Warning signs:** `ntf/s` equals `rdg/s` even when multiple channels share one ECU at the same cadence.

### Pitfall 3: `no-ble` Build Failing `fw-check` Clippy or `dead-code`
**What goes wrong:** `just fw-check` runs `cargo clippy --release --bins --no-default-features -- -D warnings` (`justfile:57`). Un-gated BLE statics, imports (`ble_batch`), or `PanelMeters::BleHost` trigger `dead_code` / `unused_imports` warnings and fail CI.
**Why it happens:** `vag-dash-fw` has `default = ["ble"]`, so `cargo clippy` with default features hides `no-ble` warnings.
**How to avoid:** Gate `BLE_SUBS`, `BLE_READINGS`, `BLE_NOTIFIES`, `CAN_EXCHANGES`, `bump`, `publish_ble`, `ble_subs`, `PanelMeters::BleHost`, and `ble_batch` imports with `#[cfg(feature = "ble")]`; provide `#[cfg(not(feature = "ble"))] fn ble_host_active() -> bool { false }`. Always run `just fw-check` and `just fw-ram`.
**Warning signs:** Warnings under `--no-default-features`.

### Pitfall 4: `PanelReads` Not Restoring Absent/Pending Units After Quiet-OLED Ends
**What goes wrong:** If BLE connects before ignition-on (while plan units are still `Check::Pending` or `Check::Absent`) and disconnects after ignition-on, cancelling `part_reads` on entering quiet-OLED without re-asking on exit would leave those units stuck with `part_reads[u] == None` and no retry timer forever!
**Why it happens:** `UnitCheck::NEW` (`Check::Pending`) and `PartCheck::Absent` have `retry_in_ms() == None` — they expect a `read_once` to already be in `Planner`.
**How to avoid:** On `paused: true -> false` in `PanelReads::follow_pages`, iterate `0..PLAN.units.len()`: subscribe `Check::Matched` units AND call `ask_part_number(u, bus)` for any `Check::Pending | Check::Absent` unit whose `part_reads[u].is_none()` and `units[u].retry_in_ms(now).is_none()`.
**Warning signs:** OLED shows `--` on a unit after BLE disconnect when BLE connected before ignition-on.

### Pitfall 5: `Batcher` Handling Oversize Frames Before MTU Exchange (`mtu = 20 B`)
**What goes wrong:** On initial BLE connection before ATT MTU negotiation completes, `notify_size(conn)` returns `ATT_DEFAULT_PAYLOAD = 20 B` (`dash.rs:174, 1180`), while the initial `state` push is ~100–235 B and a `Reading` can be up to `512 + 11 = 523 B`.
**Why it happens:** Assuming every frame fits into `Batcher<244>` or `mtu` would panic or stall.
**How to avoid:** `Batcher::push` returns `PushOutcome::SendDirect` when `self.is_empty() && bytes.len() > mtu.min(CAP)`, and `notifier` streams it via `link::chunks(bytes, size)` immediately (preserving existing `dash.rs:1284` chunking behavior).
**Warning signs:** Truncated `state` line on connect or panic on `Reading` > 244 B.

## Code Examples

### Verbatim In-Repo Values & Signatures Verified This Session

1. **`UART_MTU` and `notify_size` [VERIFIED: `crates/dash/vag-dash-fw/src/bin/dash.rs:168,174,1179-1181`]:**
```rust
const UART_MTU: usize = 244;
const ATT_DEFAULT_PAYLOAD: usize = 20;
fn notify_size<P: PacketPool>(conn: &GattConnection<'_, '_, P>) -> usize {
	usize::from(conn.raw().att_mtu()).saturating_sub(3).clamp(ATT_DEFAULT_PAYLOAD, UART_MTU)
}
```

2. **`Guard` radio limits [VERIFIED: `crates/uds/vag-uds-client/src/guard.rs:86-139`]:**
```rust
pub const RATE_LIMIT: u32 = 20;
pub const RATE_WINDOW_MS: u64 = 10_000;
pub const RADIO_BUS_SHARE_PERMILLE: u64 = 250;
pub const MAX_REQUEST_BYTES: usize = 64;
pub const MAX_IDENTIFIERS_PER_REQUEST: usize = 4;
pub const MAX_DISTINCT_IDENTIFIERS: usize = 32;
pub const WALK_RUN: usize = 8;
pub const RADIO_MEMORY_MS: u64 = 10 * 60_000;
pub const MAX_UNITS: usize = 64;
pub const MAX_SUBSCRIPTIONS: usize = 32;
pub const MIN_PERIOD_MS: u16 = 20;
pub const MAX_TIMING_SUBSCRIPTIONS: usize = 1;
```

3. **`Session::deliver` reading cap & refusal path [VERIFIED: `crates/uds/vag-uds-client/src/remote.rs:117,440-447`]:**
```rust
pub const MAX_READING_BYTES: usize = 512;
// inside Session::deliver:
if 3 + data.len() > MAX_READING_BYTES {
	self.unsubscribe(now_ms, planner, host_sub);
	return Some(refused_reading(host_sub, *at_ms, Refusal::ReadingTooLarge));
}
```

4. **`Screen::command` adapter behavior [VERIFIED: `crates/dash/vag-dash-render/src/screen.rs:215-222`]:**
```rust
pub fn command(&mut self, command: Command, cursor: &mut u8, pages: u8) -> Outcome {
	if self.adapter {
		return match command {
			Command::Next => page(cursor, pages::next(*cursor, pages)),
			Command::Previous => page(cursor, pages::previous(*cursor, pages)),
			Command::Stopwatch => Outcome::Ignored,
		};
	}
```

5. **`AdapterFonts` & layout constants [VERIFIED: `crates/dash/vag-dash-render/src/render.rs:630-641,758-759`]:**
```rust
AdapterFonts {
	title: FontRenderer::new::<u8g2_fonts::fonts::u8g2_font_7x13B_tr>(),
	speed: FontRenderer::new::<u8g2_fonts::fonts::u8g2_font_9x15B_mr>(),
	small: FontRenderer::new::<u8g2_fonts::fonts::u8g2_font_6x10_tf>(),
}
const LINE_GAP: i32 = 2;
const ADAPTER_TOP: i32 = 2;
const ADAPTER_LEFT: i32 = 4;
```

6. **`state_line` length & `mode=` [VERIFIED: `crates/dash/vag-dash-fw/src/bin/dash.rs:1471-1484,1508`]:**
```rust
const STATE_LINE_LONGEST: usize = "state page=255/255 brightness=255 unsaved=1 run_pending=1 gen=4294967295".len()
	+ " plan=0123456789abcdef".len()
	+ " mode=adapter".len()
	+ faults::STATE_LONGEST
	+ bus_rate::STATE_LONGEST
	+ " kind=values cells=[".len()
	+ vag_dash_render::plan::MAX_VALUE_CELLS * "65535".len()
	+ (vag_dash_render::plan::MAX_VALUE_CELLS - 1) * ", ".len()
	+ "]".len();
const _: () = assert!(STATE_LINE_LONGEST <= UART_MTU, "the state line must fit the UART characteristic");
// ...
let _ = write!(out, " mode={}", if adapter_mode() { "adapter" } else { "panel" });
```

## Assumptions Log

| # | Claim | Section | Risk if Wrong |
|---|-------|---------|---------------|
| — | *(Empty — every technical claim, constant, struct signature, baseline RAM measurement, and tool version in this research was verified directly against workspace source files and local commands in this session.)* | — | — |

## Open Questions (RESOLVED)

All design and integration questions are resolved:

1. **Where does the pure `no_std` ride-along batcher live?**
   - **Resolved:** `crates/dash/vag-dash-core/src/ble_batch.rs` — allocation-free `#![no_std]`, host-tested via `cargo test -p vag-dash-core`, cross-checked for ESP32-C3 via `just no-std`, and linked by `vag-dash-fw`.
2. **How do `Reading` frames carry cadence/priority metadata from `Session` to `notifier` without breaking `OUTBOX_BYTES`?**
   - **Resolved:** `vag_uds_client::remote::Session` stores `period_ms` + `priority` in `Live` and exposes `subscription_count()`, `min_period_ms()`, and `subscription(host_sub)`. `uds_server` tags each encoded `Outgoing::Frame { bytes, urgency, is_reading }` and batch-drains ready `client.readings`. `notifier` holds `Batcher<UART_MTU>` + `carry: Option<Outgoing>` and credits `OUTBOX_BYTES.written(flushed_len)` strictly after `tx.notify()` succeeds, clearing `OUTBOX` and `OUTBOX_BYTES` on both entry and exit of `serve()`.
3. **Does `mode=ble-host` break `dashcfg` or e2e tests, or overflow `STATE_LINE_LONGEST`?**
   - **Resolved:** Verified in `crates/dash/vag-dash-cfg/src/main.rs:115,163-176` and `dash.rs:1471-1484`: `DashState::parse` accepts any `mode=` string, `DashState::bus()` handles it cleanly, zero `tests/e2e/` assertions match `mode=`, and `STATE_LINE_LONGEST` increases from 234 to 235 B (≤ `UART_MTU = 244 B`).
4. **How does quiet-OLED interact with USB `--slcan` adapter mode, USB framed host, `F187` part checks, boot fault count, cruise stalk, and `dashsim`?**
   - **Resolved:** Precedence is `Adapter` > `BleHost` > `Panel`. During `BleHost`, `PanelReads::paused` drops all panel/stalk subscriptions, cancels queued `F187` retries, pauses boot fault count via `faults::Hold::BleHost`, and restores all three cleanly on exit; `Screen::ble_host()` suppresses all local `Command`s (`Outcome::Ignored`); `panel_task` draws `Frame::BleHost` to both SSD1322 OLED and USB `PANEL_PICTURE` so `dashsim` previews it live.

## Environment Availability

| Dependency | Required By | Available | Version | Fallback |
|------------|------------|-----------|---------|----------|
| `rustc` / `cargo` (host + `riscv32imc-unknown-none-elf`) | Workspace tests, `just no-std`, `just fw-check`, `just fw-ram` | ✓ | `1.100.0` (`riscv32imc-unknown-none-elf` installed) [VERIFIED: `rustc --version`] | — |
| `just` | All build/check/flash recipes | ✓ | `1.43.0` [VERIFIED: `just --version`] | — |
| `espflash` | Hardware checkpoint flashing (`just fw-flash`) | ✓ | `4.4.0` (`/Users/pavel.smirnov/.cargo/bin/espflash`) [VERIFIED: `espflash --version`] | — |
| `llvm-size` / `llvm-nm` (`llvm-tools`) | `just fw-ram` | ✓ | Installed and verified via `just fw-ram` | — |
| ESP32-C3 rev v1.1 board + macOS `Terminal.app` BLE | End-of-phase Hardware Checkpoint | Manual (owner bench / car) | — | Host unit tests + `dashsim` shots verify all pure logic prior to flashing |

**Missing dependencies with no fallback:** None.

## Validation Architecture

### Test Framework
| Property | Value |
|----------|-------|
| Framework | Rust built-in test harness (`cargo test`, edition 2024) + `trycmd` (`tests/e2e/`) + `embedded-graphics-simulator` (`vag-dash-render`) + `ram-budget.sh` |
| Config file | Workspace `Cargo.toml`, `crates/dash/vag-dash-fw/Cargo.toml`, `justfile` |
| Quick run command | `cargo test -p vag-dash-core -p vag-dash-render -p vag-uds-client -p vag-dash-cfg && just no-std && just fw-check && just fw-ram` |
| Full suite command | `just check` (`fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `research-check`, `fw-check`, `fw-ram`, `dead-code`) |

### Phase Requirements → Test Map
| Req ID | Behavior | Test Type | Automated Command | File Exists? |
|--------|----------|-----------|-------------------|-------------|
| FWBLE-01 | Urgency classification (`period_ms <= min_period_ms`, `Priority::Timing`, errors/refusals, unknown sub → `Immediate`; slower → `RideAlong` with `min(2*min, 250)`) | unit | `cargo test -p vag-dash-core ble_batch` | ❌ Wave 0 (`crates/dash/vag-dash-core/src/ble_batch.rs`) |
| FWBLE-01 | Ride-along batching: 0 ms fast flush carrying buffered slow frames, MTU overflow carry, oversize `SendDirect`, silent-fast-ECU fallback expiry, deadline shortening, `link::Reassembler` round-trip | unit + integration | `cargo test -p vag-dash-core --test ble_batch` | ❌ Wave 0 (`crates/dash/vag-dash-core/tests/ble_batch.rs`) |
| FWBLE-01 | `Session::subscription_count()`, `min_period_ms()`, `subscription(sub)` across `Subscribe`, replace, `Unsubscribe`, `close`/`Hello`, `ReadingTooLarge`, `Walk`, timing preemption | unit | `cargo test -p vag-uds-client remote::tests` | ✅ (extend `crates/uds/vag-uds-client/src/remote/tests.rs`) |
| FWBLE-02 | `Screen::ble_host()` suppresses `Next`/`Previous`/`Stopwatch` (`Outcome::Ignored`), closes stopwatch, suspends alarms, and restores with `page_changed = true` on `frame()` | unit | `cargo test -p vag-dash-render screen::tests` | ✅ (extend `crates/dash/vag-dash-render/src/screen.rs`) |
| FWBLE-02 | `Frame::BleHost` renders heading, sub count, BLE reading/notify rates, CAN `exch/s`, and `panel paused` with `Report::default()`, zero overlap, no strip/runes/badge | unit | `cargo test -p vag-dash-render render::tests` | ✅ (extend `crates/dash/vag-dash-render/src/render.rs`) |
| FWBLE-02 | `faults::Hold::BleHost` pauses boot fault count before start and mid-walk, cancels queued planner request, and resumes cleanly | integration | `cargo test -p vag-dash-core --test fault_count` | ✅ (extend `crates/dash/vag-dash-core/tests/fault_count.rs`) |
| FWBLE-02 | `dashcfg` `DashState::parse` accepts `mode=ble-host` cleanly | unit | `cargo test -p vag-dash-cfg` | ✅ (extend `crates/dash/vag-dash-cfg/src/main.rs`) |
| FWBLE-03 | Refused `Subscribe`s never increment `subscription_count()` or trigger quiet-OLED; all `Guard` allowlist/speed/rate/walk/unit caps intact | unit | `cargo test -p vag-uds-client guard::tests && cargo test -p vag-uds-client remote::tests` | ✅ (extend `remote/tests.rs`) |
| FWBLE-03 | Firmware compiles cleanly for `ble`, `no-ble`, `--all-features`, `no-std`, `dead-code`, and stays within `just fw-ram` budgets with exact deltas reported | build / budget gate | `just check` | ✅ (`justfile`) |
| FWBLE-01/02/03 | **Hardware Checkpoint (ESP32-C3 Bench / Car):** Coalesced BLE notifications, `BLE HOST` OLED transition & live rates, button suppression, automatic OLED recovery on disconnect/unsubscribe, and `Guard` enforcement | manual hardware gate | `just fw-flash` + `just dashsim` + BLE client from `Terminal.app` | Manual checkpoint |

### Sampling Rate
- **Per task commit:** `cargo test -p vag-dash-core -p vag-dash-render -p vag-uds-client -p vag-dash-cfg && just no-std && just fw-check`
- **Per wave merge:** `just check` (including `just fw-ram` delta capture)
- **Phase gate:** Full `just check` green + ESP32-C3 hardware checkpoint verified

### Wave 0 Gaps
- [ ] `crates/dash/vag-dash-core/src/ble_batch.rs` — pure `no_std` ride-along batcher + unit tests (FWBLE-01)
- [ ] `crates/dash/vag-dash-core/tests/ble_batch.rs` — integration tests including `vag_uds_transport::link::Reassembler` multi-frame round-trip verification (FWBLE-01)
  *(Note: check `vag-dash-core/Cargo.toml` `[dev-dependencies]` — add `vag-uds-transport = { path = "../../uds/vag-uds-transport", default-features = false }` as a dev-dependency so the integration test can encode/reassemble real `link::Message::Reading` frames without adding any non-test dependency to `vag-dash-core`!)*

## Security Domain

`security_enforcement` is enabled (`security_asvs_level: 1`, `security_block_on: "high"` in `.planning/config.json`).

### Applicable ASVS Categories

| ASVS Category | Applies | Standard Control |
|---------------|---------|-----------------|
| V2 Authentication | No (unpaired BLE peripheral by design) | Compensating control: board-side `vag_uds_client::guard::Guard` treats every BLE central as untrusted (`ARCHITECTURE.md` / `AGENTS.md`). |
| V3 Session Management | Yes | Single `Session` lifetime on the board; `Session::close` releases subscriptions/queues on `Hello`/disconnect while preserving radio `Guard` memory (`RADIO_MEMORY_MS`) and bus-time share (`RADIO_BUS_SHARE_PERMILLE`) across reconnects. |
| V4 Access Control | Yes | Read-only UDS allowlist (`0x22`, `0x19`, `0x10`, `0x3E`), `10 02` outright refusal, fresh road-speed `0` check (`SPEED_FRESH_MS = 100 ms`) for non-default sessions, no raw `slcan` over BLE. |
| V5 Input Validation | Yes | `link::Reassembler::with_max_body(console::MAX_HOST_BODY)`, `Guard::admit` (`MAX_REQUEST_BYTES = 64`), `MAX_READING_BYTES = 512`, `MIN_PERIOD_MS = 20`, `MAX_SUBSCRIPTIONS = 32`, `MAX_UNITS = 64`, `WALK_RUN = 8`. |
| V6 Cryptography | No | No secrets or cryptographic primitives in Phase 7 BLE transport. |

### Known Threat Patterns for ESP32-C3 BLE Bridge

| Pattern | STRIDE | Standard Mitigation |
|---------|--------|---------------------|
| Unauthenticated BLE attacker triggering quiet-OLED via malformed/refused `Subscribe` | Denial of Service | Quiet-OLED triggers strictly on `Session::subscription_count() > 0` after `Guard::check_subscribe` returns `Verdict::Forward`; refused subscribes never enter `Session::subs`. |
| Slow-reading buffer exhaustion / `OUTBOX_BYTES` starvation | Denial of Service | `Batcher<UART_MTU>` caps buffered payload at `244 B` (`< 3%` of `QUEUED_OUT_BYTES = 8,192 B`), bounded fallback flush `<= 250 ms`, and disconnect clears `OUTBOX` + `OUTBOX_BYTES`. |
| Arbitrary CAN TX or write UDS services over BLE | Tampering / Safety | `Guard` allowlist (`0x22`/`0x19`/`0x10`/`0x3E`) and `slcan` USB-only boundary remain untouched and verified by `vag-uds-client` tests. |
| Session-control change while vehicle is moving | Safety / Elevation | `Guard::speed` + `SPEED_FRESH_MS = 100 ms` + `Planner::exchange_until` remain untouched. |

## Sources

### Primary (HIGH confidence)
- [crates/dash/vag-dash-fw/src/bin/dash.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/dash/vag-dash-fw/src/bin/dash.rs) — full read of `notifier`, `OUTBOX`, `OUTBOX_BYTES`, `uds_server`, `serve`, `can_task`, `panel_bus`, `PanelReads`, `panel_task`, `control_task`, `state_line`, `usb_session_task`
- [crates/dash/vag-dash-fw/ram-budget.sh](file:///Users/pavel.smirnov/Source/repos/vcds/crates/dash/vag-dash-fw/ram-budget.sh) + live `just fw-ram` execution — exact baseline static RAM & `.stack` budgets for `ble` and `no-ble`
- [crates/uds/vag-uds-client/src/remote.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/uds/vag-uds-client/src/remote.rs) & [guard.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/uds/vag-uds-client/src/guard.rs) & [schedule/mod.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/uds/vag-uds-client/src/schedule/mod.rs) — `Session`, `Live`, `Guard` constants, `Budget::board()`
- [crates/uds/vag-uds-transport/src/link.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/uds/vag-uds-transport/src/link.rs) — `Subscribe`, `Reading`, `Reassembler::push`
- [crates/dash/vag-dash-render/src/screen.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/dash/vag-dash-render/src/screen.rs), [render.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/dash/vag-dash-render/src/render.rs), [frame.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/dash/vag-dash-render/src/frame.rs) — `Screen`, `Frame::Adapter`, `AdapterFonts`, `draw_page`
- [crates/dash/vag-dash-core/src/lib.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/dash/vag-dash-core/src/lib.rs), [faults.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/dash/vag-dash-core/src/faults.rs), [bus_rate.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/dash/vag-dash-core/src/bus_rate.rs), [unit_check.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/dash/vag-dash-core/src/unit_check.rs) — `Hold`, `Count`, `BusRate`, `UnitCheck`
- [crates/uds/vag-uds-can/src/wire.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/uds/vag-uds-can/src/wire.rs) — `BitRate` meter
- [crates/dash/vag-dash-cfg/src/main.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/dash/vag-dash-cfg/src/main.rs) & [crates/dash/vag-dash-host/src/bin/dashsim.rs](file:///Users/pavel.smirnov/Source/repos/vcds/crates/dash/vag-dash-host/src/bin/dashsim.rs) — `DashState::parse` and `dashsim` preview shots
- [justfile](file:///Users/pavel.smirnov/Source/repos/vcds/justfile) + live `just no-std` / `just fw-check` / `just fw-ram` runs

## Metadata

**Confidence breakdown:**
- Standard stack: HIGH — zero new dependencies; all crate versions, targets, and `just` checks verified live.
- Architecture: HIGH — every call site of `Frame::Adapter`, `adapter_mode`, `Screen`, `Hold`, `OUTBOX`, and `Session` inspected directly in source.
- Pitfalls: HIGH — subtle real-codebase traps (`Screen::adapter()` paging, `u8g2_font_9x15B_mr` ASCII-only glyphs, `riscv32imc` lack of atomic CAS, `F187` retries & boot fault count pausing, `OUTBOX_BYTES` carry accounting) caught directly from source.

**Research date:** 2026-12-31
**Valid until:** 2027-01-30 (stable internal Rust workspace; re-measure baseline `just fw-ram` only if unrelated firmware commits land first)
