# Roadmap: vagcan

## Milestones

- ✅ **v0.4 — Repository Cleanup, Safety & Visual Docs** — Phases 1–5 (shipped 2026-12-04)
- 🚧 **v0.5 — Android Auto Telemetry & ESP32 BLE Bridge** — Phases 6–10 (in progress)

## Overview

Milestone v0.5 delivers live, read-only VAG telemetry, visual alarms, acceleration timing, and decoded fault inspection on Android Auto (Pixel 9) over the ESP32-C3 BLE bridge — driven entirely by exported single-source per-car profiles without Google Play Console distribution, hardcoded vehicle data, or UDS write services. Phase 6 serves as a mandatory risk-retirement gate proving sideloaded `androidx.car.app` (`NAVIGATION` + `SurfaceCallback`) projection on Pixel 9 and the real vehicle before investing in the full telemetry stack. Phases 7 and 8 then prepare the two upstream producers in parallelizable order (ESP32-C3 rate-aware BLE batching + quiet-OLED session mode, and `vagcan export-profile` with LAN QR transfer), Phase 9 connects them via a `cargo-ndk`/UniFFI Rust-backed Android companion and BLE telemetry engine, and Phase 10 renders the bespoke 60 fps Android Auto dashboard UI.

## Phases

<details>
<summary>✅ v0.4 — Repository Cleanup, Safety & Visual Docs (Phases 1–5) — SHIPPED 2026-12-04</summary>

- [x] Phase 1: Repository Archive & Selective Clutter Cleanup (2/2 plans) — completed 2026-12-04
- [x] Phase 2: Multi-Runtime Agent Consolidation & Git Hygiene (3/3 plans) — completed 2026-12-04
- [x] Phase 3: Lossless `todo/` to GSD Migration & Retirement (3/3 plans) — completed 2026-12-04
- [x] Phase 4: Vehicle-Safety Fixes & CI Hygiene (2/2 plans) — completed 2026-12-04
- [x] Phase 5: Documentation Overhaul & Visual Demo Pipeline (3/3 plans) — completed 2026-12-04

Full details archived in [`.planning/milestones/v0.4-ROADMAP.md`](milestones/v0.4-ROADMAP.md), [`.planning/milestones/v0.4-REQUIREMENTS.md`](milestones/v0.4-REQUIREMENTS.md), and [`.planning/milestones/v0.4-MILESTONE-AUDIT.md`](milestones/v0.4-MILESTONE-AUDIT.md).

</details>

### 🚧 v0.5 — Android Auto Telemetry & ESP32 BLE Bridge (In Progress)

**Milestone Goal:** Deliver live VAG telemetry, diagnostics, and custom graphics on Android Auto (Pixel 9) over ESP32-C3 BLE, driven by exported per-car profiles without Play Store distribution, hardcoded vehicle data, or UDS write services.

- [x] **Phase 6: Android Auto PoC & Pixel 9 Sideload Gate** - Prove `CarAppService` (`NAVIGATION` + `SurfaceCallback`) custom rendering via DHU and sideloaded on Pixel 9 + real vehicle without Play Console (2/2 plans, completed 2026-12-31)
- [x] **Phase 7: ESP32-C3 BLE Telemetry Transport & Quiet OLED** - Add rate-aware ride-along BLE batching and host-owned "quiet OLED" mode in `vag-dash-fw` while preserving `Guard` invariants and `just fw-ram` budgets (2/2 plans, completed 2026-12-31)
- [x] **Phase 8: Per-Car Profile Export & LAN QR Transfer** - Implement `vagcan export-profile <VIN>` for single-source offline bundles and one-shot CSPRNG-tokenized LAN HTTP + terminal QR delivery (2/2 plans, completed 2026-12-31)
- [x] **Phase 9: Android Companion & Rust-Backed BLE Telemetry Engine** - Build the `cargo-ndk`/UniFFI Rust core, `ForegroundService` BLE NUS engine, QR/file profile import, and companion phone UI on Pixel 9 (4/4 plans, completed 2026-12-31)
- [x] **Phase 10: Custom Android Auto Dashboard UI** - Render bespoke 60 fps gauges, charts, multi-page controls, profile alarms, `Priority::Timing` stopwatch, and read-only faults on Android Auto (4/4 plans, completed 2026-12-31)

## Phase Details

### Phase 6: Android Auto PoC & Pixel 9 Sideload Gate
**Goal**: Prove that a locally sideloaded `androidx.car.app` (`NAVIGATION` + `SurfaceCallback`) app appears in Android Auto and renders live custom graphics on Pixel 9 and the real vehicle head unit without Google Play Console before investing in the full telemetry UI.
**Depends on**: Nothing (first phase of v0.5; mandatory risk-retirement gate)
**Requirements**: AAPOC-01, AAPOC-02, AAPOC-03
**Success Criteria** (what must be TRUE):
  1. Minimal Gradle/Kotlin project under `apps/android/` implements `androidx.car.app.CarAppService` (`NAVIGATION` category) with `NavigationTemplate` and `SurfaceCallback` (`ACCESS_SURFACE`), rendering a live animated test canvas with an FPS counter.
  2. Developer can build the APK and verify live `SurfaceCallback` rendering locally on macOS against Android Auto Desktop Head Unit (DHU) using a documented `just` recipe.
  3. **Hardware Checkpoint (Pixel 9 + Real Vehicle):** Installing the PoC onto Pixel 9 (Android 15/16) via local `adb install` / `adb install -i com.android.vending` (no Google Play Console) makes the app launchable in Android Auto and visibly rendering smooth animated test graphics on the real vehicle head unit.
**Plans**: 2/2 plans executed

Plans:
- [x] 06-01-PLAN.md — Scaffold `apps/android/` Gradle/Kotlin PoC (`CarAppService` + `NavigationTemplate` + `PocSurfaceRenderer`), JVM unit tests, and `.gitignore`
- [x] 06-02-PLAN.md — Add `justfile` `aa-*` recipes, provision/verify macOS DHU 2.0, and run Pixel 9 + real vehicle sideload hardware gate
**UI hint**: yes

### Phase 7: ESP32-C3 BLE Telemetry Transport & Quiet OLED
**Goal**: Upgrade `vag-dash-fw` so BLE telemetry delivers zero added delay on fastest channels while piggybacking slower readings up to `UART_MTU`, and so a connected BLE host can pause local OLED polling for 100% CAN bus budget safely within firmware RAM and `Guard` invariants.
**Depends on**: Phase 6
**Requirements**: FWBLE-01, FWBLE-02, FWBLE-03
**Success Criteria** (what must be TRUE):
  1. `vag-dash-fw` `notifier` flushes readings at the fastest active subscription cadence (plus `Priority::Timing`, one-shot `Answer`, and `dashcfg` text) immediately with zero added delay, while slower `Reading` frames piggyback in the same BLE notification up to `UART_MTU` (244 B) with a bounded fallback deadline when the fastest ECU goes silent — preserving `vag_uds_transport::link` wire compatibility.
  2. Triggering the host-owned bus ("quiet OLED") session mode over BLE pauses local OLED page polling, displays an AA/host status screen on the SSD1322 OLED (yielding 100% CAN budget to the connected host), and automatically restores normal OLED pages on BLE disconnect or session end.
  3. Board-side radio `Guard` remains strictly enforced (`0x10`/`0x19`/`0x22`/`0x3E` read-only allowlist, road-speed check for session changes, subscription/sweep/walk limits, no raw `slcan` over BLE); full `just check` and `just fw-ram` pass with the ESP32-C3 static-RAM delta documented (any >1 KB growth justified).
  4. **Hardware Checkpoint (ESP32-C3 Bench / Car):** Flashed firmware on ESP32-C3 confirms coalesced BLE NUS notifications, quiet-OLED status transition, and automatic OLED recovery on host disconnect.
**Plans**: 2/2 plans executed

Plans:
- [x] 07-01-PLAN.md — Pure `#![no_std]` core crates: `Session` subscription metadata, allocation-free `ble_batch` ride-along batcher + `Reassembler` tests, `faults::Hold::BleHost`, `Screen::ble_host()`, `Frame::BleHost` renderer, `dashsim` shots, and `dashcfg` parse test
- [x] 07-02-PLAN.md — `vag-dash-fw` ride-along `notifier`/`uds_server` batching, automatic quiet-OLED (`BLE HOST`) mode, full `just check` + `just fw-ram` delta report, and ESP32-C3 hardware checkpoint

### Phase 8: Per-Car Profile Export & LAN QR Transfer
**Goal**: Users can export any vehicle's self-contained, single-source diagnostic profile from `~/.vagcan/` atomically to disk or transfer it directly to a phone over the local network using a one-shot terminal QR code.
**Depends on**: Phase 6
**Requirements**: PROF-01, PROF-02, PROF-03
**Success Criteria** (what must be TRUE):
  1. `vagcan export-profile <VIN>` compiles a versioned, self-contained, single-source (ODIS or VCDS, never mixed) profile bundle from `~/.vagcan/` containing vehicle metadata, identified ECU inventory (`units.json` with CAN IDs / `F187` / `F19E`), resolved measurement channels and scaling formulas, ODX-scoped DTC fault dictionary, and optional `dash.toml` pages/alarms.
  2. `vagcan export-profile <VIN> -o <path>` writes the bundle atomically to disk with schema version and integrity digest, verified by independent ODIS-only and VCDS-only unit tests and `trycmd` e2e tests (`just check` green) on synthetic fixtures with zero hardcoded vehicle data.
  3. `vagcan export-profile <VIN> --qr` serves the bundle over a one-shot LAN HTTP server bound to the local network with a per-run 128-bit CSPRNG token, renders the download URL as a scannable UTF-8 QR code in the terminal following `vagcan` CLI output conventions, and shuts down automatically after successful download, timeout, or Ctrl-C.
**Plans**: 2/2 plans executed

Plans:
- [x] 08-01-PLAN.md — Pure-Rust `crates/data/vag-data-profile` schema/gzip-JSON+SHA-256 codec/UDS+DTC decoder, read-only ODIS/VCDS DTC enumerators, and single-source `export_profile` compiler + atomic writer
- [x] 08-02-PLAN.md — `--qr` UTF-8 half-block QR renderer + tokenized in-memory LAN HTTP/1.1 server (stays open until Ctrl-C), `vag-cli` `export-profile` wiring, ODIS/VCDS/two-source `trycmd` e2e suites, `docs/commands.md`, and full `just check`

### Phase 9: Android Companion & Rust-Backed BLE Telemetry Engine
**Goal**: Pixel 9 imports exported car profiles offline, manages a reliable high-throughput BLE NUS link to the ESP32-C3 backed by shared Rust UDS/link/decoding logic, and lets the user inspect live telemetry and read-only faults directly on the phone.
**Depends on**: Phase 7, Phase 8
**Requirements**: BLEAPP-01, BLEAPP-02, BLEAPP-03, BLEAPP-04
**Success Criteria** (what must be TRUE):
  1. Android app imports a car profile via built-in QR scanner (LAN HTTP download from `vagcan export-profile --qr` with schema version and integrity digest validation) or local file picker and stores it offline on Pixel 9 with zero car-specific data hardcoded in app code.
  2. `ForegroundService` (`connectedDevice`) manages the ESP32-C3 BLE NUS link (`6e400001-...`), executing the Pixel initialization sequence (`connectGatt(TRANSPORT_LE)` → `discoverServices` → `requestMtu(247)` → `CONNECTION_PRIORITY_HIGH` → CCCD notify), `Hello`/`HelloReply` handshake, quiet-OLED session activation, auto-reconnect, and clean disconnect when Android Auto exits so the board resumes advertising and normal OLED pages.
  3. Shared Rust core crate compiled for Android (`arm64-v8a`) via `cargo-ndk` + UniFFI wraps `vag-uds-transport::link` framing/reassembly (handling multi-frame coalesced BLE notifications), `vag-uds-client` UDS/DTC helpers, and profile-driven scaling/DTC decoding — exposed to Kotlin with dynamic per-screen subscriptions (20/5/1 Hz) and clean unsubscribe on screen switch, while workspace `just check` stays green.
  4. Companion phone UI displays BLE and profile status, allows importing/switching profiles and configuring pages/channels, and renders live decoded telemetry readings and read-only fault codes on the phone when not projected.
  5. **Hardware Checkpoint (Pixel 9 + ESP32-C3):** End-to-end QR profile import from laptop to Pixel 9, live BLE connection to ESP32-C3 at MTU 247, quiet-OLED mode activation, live decoded values on phone, and clean disconnect/reconnect verified on hardware.
**Plans**: 4/4 plans executed

Plans:
- [x] 09-01-PLAN.md — Rust `vag-mobile-core` UniFFI crate, `vag-uds-client` pure PDU helpers (0 B `fw-ram` delta), and `just aa-rust` Android NDK r28 / JNA / Compose Gradle wiring
- [x] 09-02-PLAN.md — UniFFI bridge, LAN QR/URL/SAF profile repository, shared `DashboardConfig`, and `SubscriptionDiffEngine` with JVM tests
- [x] 09-03-PLAN.md — BLE NUS `ForegroundService (connectedDevice)`, `GattOperationQueue`, `IdleLeaseController`, `TelemetryStore`, `VagcanApp`, and `VagcanCarSession` lease hook
- [x] 09-04-PLAN.md — 4-tab Jetpack Compose Dark Operate-Mode Phone Companion UI + Pixel 9 Pro / ESP32-C3 hardware checkpoint
**UI hint**: yes

### Phase 10: Custom Android Auto Dashboard UI
**Goal**: Drivers view smooth, hardware-accelerated custom VAG telemetry gauges, charts, profile-driven alarms, `0–100` stopwatch runs, and read-only ECU faults on Android Auto, dynamically driving ESP32-C3 BLE subscriptions from the active page.
**Depends on**: Phase 9
**Requirements**: AAUI-01, AAUI-02, AAUI-03, AAUI-04, AAUI-05
**Success Criteria** (what must be TRUE):
  1. Custom hardware-accelerated dashboard rendered on `NavigationTemplate` `SurfaceCallback` displays bespoke telemetry gauges and live charts with smooth 60 fps interpolation on Pixel 9 from 10–20 Hz BLE updates, showing `--` when a channel is unanswered (never invented values).
  2. Driver can switch between multiple telemetry pages (e.g., Engine, Gearbox, Electrical/Temps) via minimal Android Auto action strip controls, triggering dynamic BLE unsubscription/subscription switching for only the visible page's DIDs.
  3. Live visual alarms evaluated from imported profile thresholds and hysteresis highlight out-of-range channels directly on the Android Auto dashboard surface.
  4. Dedicated Stopwatch / acceleration run view (`0–100`, splits) uses a `Priority::Timing` road-speed subscription with ESP32 `at_ms` timestamps and displays run results on the AA surface.
  5. Read-only Faults view queries ECU DTCs (`0x19`) via guarded BLE requests and renders decoded fault descriptions from the imported profile with zero write or fault-clearing controls; verified on DHU and at a **Hardware Checkpoint (Pixel 9 + ESP32-C3 + Real Vehicle)** covering all pages, alarms, stopwatch, faults, and clean disconnect in-car.
**Plans**: 4/4 plans executed

Plans:
- [x] 10-01-PLAN.md — Rust `vag-mobile-core` `DashSeed` (`drift_alarms` + resolved `DashSeedStopwatch`, 0 B `fw-ram`), `SubscriptionDiffEngine` `Priority::Timing`, lossless `TelemetryStore.readingEvents`, `VagcanApp` subscription/page helpers, and bound `BleTelemetryService` fault scan
- [x] 10-02-PLAN.md — Pure-Kotlin `AlarmEvaluator` (parity with `alarm.rs`), `StopwatchEngine` (parity with `stopwatch.rs` on ESP32 `boardAtMs`), `CarDashboardController`, and full JVM test suites
- [x] 10-03-PLAN.md — Material vector `CarIcon`s, `CarComposeSurfaceHost` (`VirtualDisplay` + `Presentation` + `ComposeView`), 4-button `CarDashboardScreen` `ActionStrip`, `VagcanCarSession` / `VagcanCarAppService` wiring, PoC retirement, and VAG Virtual Cockpit Operate Compose UI
- [x] 10-04-PLAN.md — Full Rust + Android CI (`just check` / 0 B `fw-ram` / `just aa-build`), `just aa-install`, and live macOS DHU 2.0 + Pixel 9 Pro / real-vehicle hardware checkpoint
**UI hint**: yes

## Progress

**Execution Order:**
v0.5 phases execute in numeric order: 6 → 7 → 8 → 9 → 10 (Phases 7 and 8 both depend only on the Phase 6 sideload gate and converge at Phase 9).

| Phase | Milestone | Plans Complete | Status | Completed |
|-------|-----------|----------------|--------|-----------|
| 1. Repository Archive & Selective Clutter Cleanup | v0.4 | 2/2 | Complete | 2026-12-04 |
| 2. Multi-Runtime Agent Consolidation & Git Hygiene | v0.4 | 3/3 | Complete | 2026-12-04 |
| 3. Lossless `todo/` to GSD Migration & Retirement | v0.4 | 3/3 | Complete | 2026-12-04 |
| 4. Vehicle-Safety Fixes & CI Hygiene | v0.4 | 2/2 | Complete | 2026-12-04 |
| 5. Documentation Overhaul & Visual Demo Pipeline | v0.4 | 3/3 | Complete | 2026-12-04 |
| 6. Android Auto PoC & Pixel 9 Sideload Gate | v0.5 | 2/2 | Complete | 2026-12-31 |
| 7. ESP32-C3 BLE Telemetry Transport & Quiet OLED | v0.5 | 2/2 | Complete | 2026-12-31 |
| 8. Per-Car Profile Export & LAN QR Transfer | v0.5 | 2/2 | Complete | 2026-12-31 |
| 9. Android Companion & Rust-Backed BLE Telemetry Engine | v0.5 | 4/4 | Complete | 2026-12-31 |
| 10. Custom Android Auto Dashboard UI | v0.5 | 4/4 | Complete | 2026-12-31 |
