---
phase: "07"
slug: "esp32-c3-ble-telemetry-transport-quiet-oled"
status: draft
nyquist_compliant: false
wave_0_complete: false
created: "2026-12-31"
---

# Phase 07 — Validation Strategy

> Per-phase validation contract for feedback sampling during execution.

---

## Test Infrastructure

| Property | Value |
|----------|-------|
| **Framework** | Rust built-in test harness (`cargo test`, edition 2024) + `trycmd` (`tests/e2e/`) + `embedded-graphics-simulator` (`vag-dash-render`) + `ram-budget.sh` (`just fw-ram`) |
| **Config file** | Workspace `Cargo.toml`, `crates/dash/vag-dash-core/Cargo.toml`, `crates/dash/vag-dash-fw/Cargo.toml`, `justfile` |
| **Quick run command** | `cargo test -p vag-uds-client -p vag-dash-core -p vag-dash-render -p vag-dash-cfg && just no-std && just fw-check` |
| **Full suite command** | `just check` (`fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `research-check`, `fw-check`, `fw-ram`, `dead-code`) |
| **Estimated runtime** | ~25 seconds (targeted crate tests + `no-std`) / ~95 seconds (full `just check` including `fw-check` and `fw-ram`) |

---

## Sampling Rate

- **After every task commit:** Run the task's `<automated>` verification command (`cargo test ... && just no-std`, `just fmt && just fw-check`, or full `just check`)
- **After every plan wave:** Run `just fmt && just clippy && just test && just no-std && just dead-code` (Wave 1) and full `just check` with before/after `just fw-ram` delta report (Wave 2)
- **Before `/gsd-verify-work`:** Full `just check` green, `ble` & `no-ble` `just fw-ram` deltas documented, AND ESP32-C3 hardware checkpoint passed (or explicitly deferred in `.planning/HARDWARE-CHECKPOINTS.md`)
- **Max feedback latency:** 95 seconds

---

## Per-Task Verification Map

| Task ID | Plan | Wave | Requirement | Threat Ref | Secure Behavior | Test Type | Automated Command | File Exists | Status |
|---------|------|------|-------------|------------|-----------------|-----------|-------------------|-------------|--------|
| 07-01-01 | 01 | 1 | FWBLE-01, FWBLE-03 | T-07-01, T-07-02, T-07-03, T-07-SC-01 | Refused `Subscribe`s never increment `Session::subscription_count()`; `Batcher<CAP>` is allocation-free, caps buffered bytes at `mtu.min(CAP)`, handles oversize `SendDirect`, enforces `fallback_ms <= 250`, and round-trips losslessly through `link::Reassembler` with zero `Guard` or `link` wire changes | unit + integration + `no_std` | `cargo test -p vag-uds-client remote::tests && cargo test -p vag-uds-client guard::tests && cargo test -p vag-dash-core ble_batch && cargo test -p vag-dash-core --test ble_batch && just no-std` | ❌ W1 (`ble_batch.rs`, `tests/ble_batch.rs`) / ✅ (`remote/tests.rs`) | ⬜ pending |
| 07-01-02 | 01 | 1 | FWBLE-02, FWBLE-03 | T-07-03 | `Hold::BleHost` pauses/resumes boot fault count cleanly; `Screen::ble_host()` suppresses all `Command`s (`Outcome::Ignored`) without mutating cursor or silencing suspended alarms; `Frame::BleHost` renders ASCII-only `9x15B_mr` line with `Report::default()`, no strip/runes/badge; workspace `clippy`, `test`, `no-std`, and `dead-code` green | unit + integration + `no_std` + lint | `just fmt && just clippy && just test && just no-std && just dead-code` | ✅ Existing (`fault_count.rs`, `screen.rs`, `render.rs`, `dashsim.rs`, `vag-dash-cfg`) | ⬜ pending |
| 07-02-01 | 02 | 2 | FWBLE-01, FWBLE-03 | T-07-04, T-07-06, T-07-07, T-07-SC-02 | `uds_server` batch-drains ready readings and tags urgency; `notifier` drives `Batcher<UART_MTU>` with leak-free `OUTBOX_BYTES` accounting, `serve()` exit cleanup, and `riscv32imc`-safe single-writer atomics; all 3 firmware feature matrices (`ble`, `no-ble`, `all-features`) compile with `-D warnings` | firmware compile + clippy | `just fmt && just fw-check` | ✅ Existing (`dash.rs`) | ⬜ pending |
| 07-02-02 | 02 | 2 | FWBLE-02, FWBLE-03 | T-07-05, T-07-06, T-07-07 | `BLE_SUBS` engages quiet-OLED strictly on `> 0` accepted BLE subs under `Adapter > BleHost > Panel` precedence, pauses panel/stalk/`F187`/fault-count bus polling, suppresses inputs, draws `Frame::BleHost` to OLED & USB `PANEL_PICTURE`, emits `mode=ble-host` within `UART_MTU`, and auto-restores at `0`; full `just check` and `just fw-ram` (`ble` + `no-ble`) pass within budget | full CI suite + RAM budget | `just fmt && just check` | ✅ Existing (`dash.rs`, `ram-budget.sh`) | ⬜ pending |
| 07-02-03 | 02 | 2 | FWBLE-01, FWBLE-02, FWBLE-03 | T-07-04, T-07-05, T-07-07 | Flashed ESP32-C3 board confirms coalesced BLE NUS notifications (`ntf/s < rdg/s`), automatic `BLE HOST` OLED transition, local button/stalk suppression, automatic OLED recovery on disconnect/unsubscribe, and radio `Guard` refusal enforcement | manual-only (hardware gate) | `just fw-flash` + `just dashsim` + BLE client from `Terminal.app` (`checkpoint:human-verify`) | N/A (hardware) | ⬜ pending |

*Status: ⬜ pending · ✅ green · ❌ red · ⚠️ flaky*

---

## Wave 0 / Greenfield Test Files (Scoped into Plan `07-01`)

- [ ] `crates/dash/vag-dash-core/src/ble_batch.rs` — `#![no_std]` allocation-free ride-along `Batcher<CAP>`, `reading_urgency`, `fallback_ms`, and unit tests (`FWBLE-01`) — created in Plan `07-01` Task 1
- [ ] `crates/dash/vag-dash-core/tests/ble_batch.rs` — integration tests including `vag_uds_transport::link::Reassembler` multi-frame round-trip verification (`FWBLE-01`) — created in Plan `07-01` Task 1
- [ ] `crates/uds/vag-uds-client/src/remote/tests.rs` — extended with `subscription_count()`, `min_period_ms()`, `subscription()`, and refused-`Subscribe` / `Walk` / `ReadingTooLarge` / `close` / preemption tests (`FWBLE-01`, `FWBLE-03`) — updated in Plan `07-01` Task 1
- [ ] `crates/dash/vag-dash-core/tests/fault_count.rs` — extended with `Hold::BleHost` pause/cancel/resume and `Line::Waiting(Hold::BleHost)` display tests (`FWBLE-02`) — updated in Plan `07-01` Task 2
- [ ] `crates/dash/vag-dash-render/src/screen.rs` & `render.rs` — extended with `Screen::ble_host()` total command suppression and `Frame::BleHost` layout / `Report::default()` tests (`FWBLE-02`) — updated in Plan `07-01` Task 2
- [ ] `crates/dash/vag-dash-cfg/src/main.rs` — extended with `mode=ble-host` `DashState::parse` unit test (`FWBLE-02`) — updated in Plan `07-01` Task 2

---

## Manual-Only Verifications

| Behavior | Requirement | Why Manual | Test Instructions |
|----------|-------------|------------|-------------------|
| Coalesced BLE NUS notifications (`ntf/s < rdg/s`) with 0 ms fast-tier delivery, `BLE HOST` SSD1322 OLED transition, physical button/stalk suppression, `mode=ble-host` state reporting, automatic OLED recovery on disconnect/unsubscribe, and `Guard` refusal enforcement on physical ESP32-C3 | FWBLE-01, FWBLE-02, FWBLE-03 | Requires physical ESP32-C3 rev v1.1 board + SSD1322 OLED + macOS `Terminal.app` CoreBluetooth BLE radio + bench ECU or vehicle | Flash via `just fw-flash`, mirror via `just dashsim`, confirm `just dashcfg state` keeps `mode=panel`, start multi-rate BLE subscriptions from `Terminal.app`, verify `BLE HOST` screen (`subs`, `exch/s`, `rdg/s`, `ntf/s`), confirm `ntf/s < rdg/s` and button suppression, disconnect BLE, and verify automatic OLED recovery |

---

## Validation Sign-Off

- [x] All automated tasks (`07-01-01`, `07-01-02`, `07-02-01`, `07-02-02`) have runnable `<automated>` verify commands
- [x] Sampling continuity: no 3 consecutive tasks without automated verify (4 automated tasks followed by 1 blocking end-of-phase hardware checkpoint)
- [x] Wave 0 / greenfield test files explicitly scoped into Plan `07-01` Tasks 1–2
- [x] No watch-mode flags in any verify command
- [x] Every automated command is SIGPIPE-safe under `bash -euo pipefail`
- [x] Feedback latency <= 95s
- [ ] `nyquist_compliant: true` set in frontmatter (to be updated upon phase verification)

**Approval:** pending
