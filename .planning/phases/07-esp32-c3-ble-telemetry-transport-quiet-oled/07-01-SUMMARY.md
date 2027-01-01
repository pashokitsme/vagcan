---
phase: 07-esp32-c3-ble-telemetry-transport-quiet-oled
plan: 01
subsystem: firmware-core
tags: [rust, no-std, ble, batching, oled, embedded-graphics, uds, riscv32imc]

# Dependency graph
requires: []
provides:
  - "`vag_uds_client::remote::SubscriptionMeta` and `Session::{subscription_count, min_period_ms, subscription}`"
  - "Allocation-free `#![no_std]` `vag_dash_core::ble_batch::{Batcher, Urgency, PushOutcome, reading_urgency, fallback_ms, MAX_FALLBACK_MS}`"
  - "`vag_dash_core::faults::Hold::BleHost` with waiting display line and pause/resume integration tests"
  - "`vag_dash_render::screen::Screen::ble_host()` 3-state `Surface` suppressing all local commands with `Outcome::Ignored`"
  - "`vag_dash_render::frame::{BleHost, Frame::BleHost}` and ASCII-safe `AdapterFonts` renderer, `dashsim` preview shots, and `dashcfg` `mode=ble-host` parse test"
affects:
  - 07-02-esp32-c3-ble-telemetry-transport-quiet-oled

# Actuals (#2632, #3968)
actuals:
  tokens: 13958
  tasks: 2
  commits: 3
  plan_head_before: 88759a2b38d8ceb5544fa656d05969106669abad
  plan_head_after: 00d45c50c6ab6389d13079b137f2aa17515057bb

# Tech tracking
tech-stack:
  added:
    - "vag-uds-transport (workspace-internal dev-dependency only in vag-dash-core for Reassembler round-trip tests)"
  patterns:
    - "Pure no_std allocation-free Batcher<CAP> with zero-delay immediate flush and bounded ride-along fallback"
    - "3-state Screen Surface enum (Page | Adapter | BleHost) preserving zero RAM overhead while isolating quiet-OLED input suppression"
    - "ASCII-only formatting on u8g2_font_9x15B_mr main line paired with Latin-1 middot on u8g2_font_6x10_tf detail line"

key-files:
  created:
    - crates/dash/vag-dash-core/src/ble_batch.rs
    - crates/dash/vag-dash-core/tests/ble_batch.rs
  modified:
    - crates/uds/vag-uds-client/src/remote.rs
    - crates/uds/vag-uds-client/src/remote/tests.rs
    - crates/dash/vag-dash-core/Cargo.toml
    - crates/dash/vag-dash-core/src/lib.rs
    - crates/dash/vag-dash-core/src/faults.rs
    - crates/dash/vag-dash-core/tests/fault_count.rs
    - crates/dash/vag-dash-render/src/frame.rs
    - crates/dash/vag-dash-render/src/render.rs
    - crates/dash/vag-dash-render/src/screen.rs
    - crates/dash/vag-dash-host/src/bin/dashsim.rs
    - crates/dash/vag-dash-cfg/src/main.rs

key-decisions:
  - "Placed the pure no_std ride-along batcher in `vag_dash_core::ble_batch` with `vag-uds-transport` added strictly as a workspace-internal `[dev-dependencies]` entry so `vag-dash-core` stays allocation-free with zero runtime dependency additions."
  - "Replaced `Screen::adapter: bool` with a 3-state `Surface { Page, Adapter, BleHost }` enum so quiet-OLED suppresses `Next`, `Previous`, and `Stopwatch` (`Outcome::Ignored`) without changing `Adapter` paging or growing struct size."
  - "Formatted `Frame::BleHost`'s main line on `u8g2_font_9x15B_mr` strictly in ASCII (`{subs} sub  {can} exch/s`) and placed the Latin-1 middot (`·`) exclusively on `u8g2_font_6x10_tf` (`ble {rdg} rdg/s · {ntf} ntf/s`) to prevent missing-glyph drops."

patterns-established:
  - "Ride-along batching contract: `Immediate` flushes buffered slow frames at 0 ms delay; `RideAlong` buffers up to `mtu.min(CAP)` with non-extending `min(2 * min_period_ms, 250 ms)` deadline; oversize frames on empty buffer return `PushOutcome::SendDirect`."
  - "Quiet-OLED screen bypass: `draw_page` matches `Frame::Adapter(_) | Frame::BleHost(_)` to draw full 256x64 status screens with no status strip, link runes, or fault badge."

requirements-completed: [FWBLE-01, FWBLE-02, FWBLE-03]

coverage:
  - id: D1
    description: "`vag_uds_client::remote::Session` tracks live subscription `period_ms` and `priority` (`SubscriptionMeta`) with `subscription_count()`, `min_period_ms()`, and `subscription(host_sub)` immune to refused subscribes and cleaned up across all termination paths."
    requirement: FWBLE-01
    verification:
      - kind: unit
        ref: "cargo test -p vag-uds-client remote::tests (43 passed)"
        status: pass
      - kind: unit
        ref: "cargo test -p vag-uds-client guard::tests (63 passed)"
        status: pass
    human_judgment: false
  - id: D2
    description: "`vag_dash_core::ble_batch` implements allocation-free `#![no_std]` ride-along `Batcher<CAP>`, `Urgency`, `PushOutcome`, `reading_urgency()`, and `fallback_ms()` with lossless `vag_uds_transport::link::Reassembler` wire round-trip compatibility."
    requirement: FWBLE-01
    verification:
      - kind: unit
        ref: "cargo test -p vag-dash-core ble_batch (6 passed)"
        status: pass
      - kind: integration
        ref: "cargo test -p vag-dash-core --test ble_batch (4 passed)"
        status: pass
    human_judgment: false
  - id: D3
    description: "`vag_dash_core::faults::Hold::BleHost` pauses boot fault counts before start and mid-walk, cancels queued planner requests, excludes paused time from `took_ms`, and resumes cleanly."
    requirement: FWBLE-02
    verification:
      - kind: integration
        ref: "cargo test -p vag-dash-core --test fault_count (23 passed)"
        status: pass
    human_judgment: false
  - id: D4
    description: "`vag_dash_render::screen::Screen::ble_host()` suppresses all local commands (`Outcome::Ignored`), closes active stopwatch, suspends alarms, and signals `page_changed = true` on return; `Frame::BleHost` renders cleanly with `Report::default()`, `dashsim` preview shots, and `dashcfg` `mode=ble-host` parse coverage."
    requirement: FWBLE-02
    verification:
      - kind: unit
        ref: "cargo test -p vag-dash-render (253 passed)"
        status: pass
      - kind: unit
        ref: "cargo test -p vag-dash-host (40 passed) && cargo test -p vag-dash-cfg (11 passed)"
        status: pass
    human_judgment: false
  - id: D5
    description: "Zero changes to `vag_uds_client::guard::Guard` or `vag_uds_transport::link` wire format; workspace clippy, WASM/workspace tests, `riscv32imc-unknown-none-elf` `no_std` cross-checks, and `just dead-code` all pass."
    requirement: FWBLE-03
    verification:
      - kind: other
        ref: "just fmt && just clippy && just test && just no-std && just dead-code"
        status: pass
    human_judgment: false

# Metrics
duration: 9min
completed: 2026-12-31
status: complete
---

# Phase 7 Plan 01: Pure `#![no_std]` BLE Batcher & Quiet-OLED Building Blocks Summary

**Allocation-free `#![no_std]` ride-along BLE batcher, `Session` subscription cadence metadata, `Hold::BleHost` fault-count pausing, `Screen::ble_host()` command suppression, and `Frame::BleHost` OLED renderer with full host and `riscv32imc` verification**

## Performance

- **Duration:** 9 min (8m 39s)
- **Started:** 2026-12-31T13:01:23Z
- **Completed:** 2026-12-31T13:10:02Z
- **Tasks:** 2
- **Files modified:** 13 (2 created, 11 modified)

## Accomplishments
- Extended `vag_uds_client::remote::Session` with `SubscriptionMeta` (`period_ms`, `priority`) stored strictly inside `Verdict::Forward`, plus `subscription_count()`, `min_period_ms()`, and `subscription(host_sub)` verified across subscribe, replace, unsubscribe, refused subscribe (`MIN_PERIOD_MS`, `MAX_SUBSCRIPTIONS`, `TimingChannelHeld`, `push_refused`), `close()`, `ReadingTooLarge`, `Walk` lock, and cable timing preemption.
- Built allocation-free `#![no_std]` `vag_dash_core::ble_batch` (`Batcher<CAP>`, `Urgency`, `PushOutcome`, `reading_urgency()`, `fallback_ms()`, `MAX_FALLBACK_MS = 250`) and verified multi-cadence ride-along packing, MTU overflow carry, pre-negotiation `SendDirect`, silent-fast-ECU fallback expiry, and lossless `vag_uds_transport::link::Reassembler` decoding with zero wire-format changes.
- Added `vag_dash_core::faults::Hold::BleHost` pausing boot fault counts before start and mid-walk while cancelling queued planner requests and excluding paused duration from `took_ms`.
- Upgraded `vag_dash_render::screen::Screen` from `adapter: bool` to a 3-state `Surface { Page, Adapter, BleHost }` enum with `Screen::ble_host()` suppressing all local commands (`Next`, `Previous`, `Stopwatch` -> `Outcome::Ignored`), ending active stopwatches, suspending alarms without silencing, and flagging `page_changed = true` on return to `frame()`.
- Implemented `Frame::BleHost(BleHost)` and `ble_host` OLED renderer reusing `AdapterFonts` (`7x13B_tr` heading `"BLE HOST"`, strictly ASCII `9x15B_mr` main line `"{subs} sub(s)  {can} exch/s"`, `6x10_tf` detail lines `"ble {rdg} rdg/s · {ntf} ntf/s"` and `"panel paused"`), bypassing the status strip/runes/badge with `Report::default()`, plus `ble-host-active` / `ble-host-measuring` shots in `dashsim` and `mode=ble-host` parse tests in `dashcfg`.

## Task Commits

Each task was committed atomically:

1. **Task 1: Add Session subscription metadata (vag-uds-client) and allocation-free ride-along Batcher (vag-dash-core)** - `6facc164` (`feat(07-01)`)
   - Clippy follow-up (`clippy::useless_vec` in integration test): `ea1cde0a` (`fix(07-01)`)
2. **Task 2: Add faults::Hold::BleHost, Screen::ble_host(), Frame::BleHost renderer, dashsim shots, and dashcfg parse test** - `00d45c50` (`feat(07-01)`)

## Files Created/Modified
- `crates/uds/vag-uds-client/src/remote.rs` - Added `SubscriptionMeta`, extended `Live` with `period_ms`/`priority`, and exposed `subscription_count()`, `min_period_ms()`, and `subscription()`.
- `crates/uds/vag-uds-client/src/remote/tests.rs` - Added subscription metadata unit tests across multi-rate subs, replacements, refusals, close, `ReadingTooLarge`, walk locks, and cable timing preemption.
- `crates/dash/vag-dash-core/Cargo.toml` - Added workspace-internal `vag-uds-transport` under `[dev-dependencies]` only.
- `crates/dash/vag-dash-core/src/lib.rs` - Exported `pub mod ble_batch;` and updated crate doc comment.
- `crates/dash/vag-dash-core/src/ble_batch.rs` - Created allocation-free `#![no_std]` ride-along `Batcher<CAP>`, `Urgency`, `PushOutcome`, `reading_urgency()`, `fallback_ms()`, and unit tests.
- `crates/dash/vag-dash-core/tests/ble_batch.rs` - Created integration tests proving ride-along coalescing, MTU carry, `SendDirect`, bounded fallback expiry, and `link::Reassembler` round-trip decoding.
- `crates/dash/vag-dash-core/src/faults.rs` - Added `Hold::BleHost` and `Line::Waiting(Hold::BleHost)` display arm.
- `crates/dash/vag-dash-core/tests/fault_count.rs` - Added `Hold::BleHost` display assertion and pre-start/mid-walk pause/resume integration test.
- `crates/dash/vag-dash-render/src/frame.rs` - Added `BleHost` struct and `Frame::BleHost(BleHost)` variant.
- `crates/dash/vag-dash-render/src/screen.rs` - Replaced `adapter: bool` with `Surface { Page, Adapter, BleHost }`, added `Screen::ble_host()` suppressing all commands, and added unit tests.
- `crates/dash/vag-dash-render/src/render.rs` - Bypassed status strip for `Frame::BleHost`, added `ble_host` renderer reusing `AdapterFonts` with strictly ASCII `9x15B_mr` main line, and added layout/no-strip tests.
- `crates/dash/vag-dash-host/src/bin/dashsim.rs` - Added `ble-host-active` and `ble-host-measuring` preview shots and updated preview count assertion (30 -> 32) with `Report::default()` checks.
- `crates/dash/vag-dash-cfg/src/main.rs` - Added unit test verifying `DashState::parse` and `DashState::bus()` handle `mode=ble-host` cleanly.

## Decisions Made
- Followed plan specifications directly; `vag_uds_client::guard` and `vag_uds_transport::link` were left completely untouched.

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 1 - Bug] Fixed `clippy::useless_vec` in `ble_batch` integration test**
- **Found during:** Task 2 full-workspace `just clippy` verification
- **Issue:** `crates/dash/vag-dash-core/tests/ble_batch.rs:202` passed `&vec![0x62; 40]` instead of `&[0x62; 40]`, failing `cargo clippy --workspace --all-targets -- -D warnings`.
- **Fix:** Replaced `&vec![0x62; 40]` with `&[0x62; 40]`.
- **Files modified:** `crates/dash/vag-dash-core/tests/ble_batch.rs`
- **Verification:** `just clippy` exited 0 with zero warnings.
- **Committed in:** `ea1cde0a`

**2. [Rule 3 - Blocking] Updated `dashsim` preview count assertion for two new `ble-host-*` shots**
- **Found during:** Task 2 (`dashsim.rs`)
- **Issue:** `every_preview_is_named_as_one_and_names_are_unique` in `crates/dash/vag-dash-host/src/bin/dashsim.rs` asserted `assert_eq!(shots.len(), 30)`.
- **Fix:** Updated the expected shot count from `30` to `32` and added explicit `Report::default()` assertions for both `preview-ble-host-*` shots.
- **Files modified:** `crates/dash/vag-dash-host/src/bin/dashsim.rs`
- **Verification:** `cargo test -p vag-dash-host` (40 passed) and `just test` exited 0.
- **Committed in:** `00d45c50`

---

**Total deviations:** 2 auto-fixed (1 Rule 1 bug, 1 Rule 3 blocking)
**Impact on plan:** Both auto-fixes were required for `-D warnings` clippy compliance and test suite consistency. Zero scope creep.

## Issues Encountered
- Running `just test` under an attached PTY caused an interactive `vag-cli-core` setup test (`io::stdin().is_terminal()`) to block waiting for input; running `just test </dev/null` (matching non-interactive CI stdin) resolved it cleanly and passed the entire workspace suite including WASM build.

## User Setup Required
None - no external service configuration required.

## Verification Summary
- `cargo test -p vag-uds-client remote::tests`: 43 passed
- `cargo test -p vag-uds-client guard::tests`: 63 passed
- `cargo test -p vag-dash-core ble_batch`: 6 passed
- `cargo test -p vag-dash-core --test ble_batch`: 4 passed
- `cargo test -p vag-dash-core --test fault_count`: 23 passed
- `cargo test -p vag-dash-render`: 253 passed (2 suites)
- `cargo test -p vag-dash-cfg`: 11 passed (2 suites)
- `cargo test -p vag-dash-host`: 40 passed (7 suites)
- `just fmt && just clippy && just test </dev/null && just no-std && just dead-code`: exit 0 (including `VAGCAN_DASH_WASM_REQUIRED=1` WASM renderer build and `riscv32imc-unknown-none-elf` `no_std` cross-checks)
- `git diff --stat 88759a2b -- crates/uds/vag-uds-client/src/guard.rs crates/uds/vag-uds-transport/src/link.rs`: empty (0 changes)

## Next Phase Readiness
- All pure `#![no_std]` Phase 7 building blocks are implemented, host-tested, and `riscv32imc` cross-checked.
- Ready for Plan `07-02` to wire Embassy async glue in `crates/dash/vag-dash-fw/src/bin/dash.rs`, measure `just fw-ram` static-RAM deltas (`ble` and `no-ble`), run full `just check`, and execute the ESP32-C3 hardware checkpoint.

## Self-Check: PASSED

- All 2 created files and 11 modified files verified on disk.
- All 3 commit hashes (`6facc164`, `ea1cde0a`, `00d45c50`) verified as ancestors of `HEAD`.

---
*Phase: 07-esp32-c3-ble-telemetry-transport-quiet-oled*
*Completed: 2026-12-31*
