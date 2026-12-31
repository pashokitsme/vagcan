---
phase: 07-esp32-c3-ble-telemetry-transport-quiet-oled
plan: 02
subsystem: esp32-ble-notifier-and-quiet-oled
tags: [esp32-c3, ble, batching, quiet-oled, fw-ram, guard]
requires:
  - phase: 07-esp32-c3-ble-telemetry-transport-quiet-oled
    provides: vag-uds-client::remote subscription metadata, vag-dash-core::ble_batch, Hold::BleHost, Screen::ble_host(), Frame::BleHost
provides:
  - Rate-aware ride-along BLE batching wired into vag-dash-fw uds_server & notifier
  - Automatic quiet-OLED (BLE HOST) mode pausing panel/stalk/F187/fault-count polling with Adapter > BleHost > Panel precedence
  - Full just check green and documented just fw-ram deltas (+184 B ble, +24 B no-ble, 0 B IRAM)
affects: [09-android-companion-rust-backed-ble-telemetry-engine, 10-custom-android-auto-dashboard-ui]
tech-stack:
  added: []
  patterns: [ride-along BLE notification coalescing, automatic quiet-OLED on active BLE subs, single-writer riscv32imc atomic counters]
key-files:
  created: []
  modified: [crates/dash/vag-dash-fw/src/bin/dash.rs, .planning/HARDWARE-CHECKPOINTS.md]
key-decisions:
  - "Wired Batcher<UART_MTU> in notifier with select(OUTBOX.receive(), Timer::at(deadline)), overflow carry, and exact post-notify OUTBOX_BYTES crediting."
  - "Triggered quiet-OLED automatically when BLE_SUBS > 0 under Adapter > BleHost > Panel precedence, pausing panel/stalk/F187/fault-count polling and suppressing local commands via Screen::ble_host()."
  - "Deferred physical ESP32-C3 bench/car flash check to .planning/HARDWARE-CHECKPOINTS.md per owner approval after full just check and just fw-ram passed."
patterns-established:
  - "Zero wire-format changes to vag_uds_transport::link and zero modifications to vag_uds_client::guard::Guard."
requirements-completed: [FWBLE-01, FWBLE-02, FWBLE-03]
duration: 12min
completed: 2026-12-31
---

# Phase 7 Plan 02: Firmware Ride-Along BLE Batching & Quiet OLED Summary

**Wired rate-aware ride-along BLE batching and automatic quiet-OLED (`BLE HOST`) mode into `vag-dash-fw` with full `just check` green and `+184 B` (`ble`) / `+24 B` (`no-ble`) static-RAM delta (`0 B` IRAM).**

## Accomplishments

- Wired `ble_batch::Batcher<UART_MTU>` into `crates/dash/vag-dash-fw/src/bin/dash.rs` (`d370d153`): `uds_server` batch-drains ready readings, tags urgency from `Session::min_period_ms()`, and `notifier` coalesces slower readings into fast notifications up to 244 B with bounded `min(2 * min_period_ms, 250 ms)` fallback and leak-free `OUTBOX_BYTES` accounting.
- Wired automatic quiet-OLED mode (`415fe7b3`): `BLE_SUBS > 0` pauses panel/stalk/`F187`/fault-count (`Hold::BleHost`) bus activity under `Adapter > BleHost > Panel` precedence, suppresses physical inputs via `Screen::ble_host()`, renders `Frame::BleHost` to SSD1322 OLED and USB `dashsim`, reports `mode=ble-host` in `state_line()`, and restores panel polling automatically at `0` subs or BLE disconnect.
- Verified full `just check` green across all 9 CI recipes and verified `guard.rs` / `link.rs` untouched (0 changes).

## Firmware RAM Budget Delta (`just fw-ram`, `VAGCAN_DASH_NO_CAR=1`)

| Build | Static (Before → After) | Delta | Ceiling | `.stack` (Headroom) | IRAM Delta |
|---|---:|---:|---:|---:|---:|
| `ble` (default) | 137,832 B → 138,016 B | +184 B | 156,000 B | 167,172 B (+27,172 B) | 0 B |
| `no-ble` | 128,780 B → 128,804 B | +24 B | 145,000 B | 189,112 B (+21,112 B) | 0 B |

## Deviations from Plan

- Physical ESP32-C3 bench/car flash verification (Task 3) logged to `.planning/HARDWARE-CHECKPOINTS.md` by explicit owner approval so Phase 8 (`vagcan export-profile` + LAN QR) can proceed immediately.
