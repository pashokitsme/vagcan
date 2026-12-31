---
gsd_state_version: "1.0"
milestone: v0.5
milestone_name: Android Auto Telemetry & ESP32 BLE Bridge
current_phase: 9
current_phase_name: Android Companion & Rust-Backed BLE Telemetry Engine
status: executing
stopped_at: Completed 09-03-PLAN.md
last_updated: "2026-12-31T15:09:59Z"
last_activity: 2026-12-31
last_activity_desc: Completed Plan 09-03 (BleConstants, GattOperationQueue, IdleLeaseController, TelemetryStore, connectedDevice BleTelemetryService, VagcanApp, AndroidManifest.xml, and VagcanCarSession lease hook)
state_head: a47aff5c3cee6fcd32fb3aade372dd2a6be5eeda
progress:
  total_phases: 5
  completed_phases: 3
  total_plans: 10
  completed_plans: 9
  percent: 90
---

# Project State

## Project Reference

See: .planning/PROJECT.md (updated 2026-12-31)

**Core value:** Safe, read-only, data-driven VAG diagnostics and live telemetry that works on any VAG vehicle from user-supplied diagnostic data — never hardcoding car-specific data and never exposing write services.
**Current focus:** Phase 9 — Android Companion & Rust-Backed BLE Telemetry Engine

## Current Position

Phase: 9 of 10 (Android Companion & Rust-Backed BLE Telemetry Engine — 4 of 5 in v0.5)
Plan: 3 of 4 (09-03 complete)
Status: Executing Phase 9
Last activity: 2026-12-31 — Completed Plan 09-03 (BleConstants, GattOperationQueue, IdleLeaseController, TelemetryStore, connectedDevice BleTelemetryService, VagcanApp, AndroidManifest.xml, and VagcanCarSession lease hook)

Progress: [█████████░] 90%

## Performance Metrics

**Velocity (v0.4 baseline):**
- Total plans completed (v0.4): 13
- Average duration: 8.8 min
- Total execution time: 1.9 hours

**By Phase (v0.5):**

| Phase | Plans | Total | Avg/Plan |
|-------|-------|-------|----------|
| 06 | 1/2 | 6 min | 6 min |
| 07 | 0/TBD | - | - |
| 08 | 0/TBD | - | - |
| 09 | 0/TBD | - | - |
| 10 | 0/TBD | - | - |

*Updated after each plan completion*
**Per-Plan Metrics:**

| Plan | Duration | Tasks | Files |
|------|----------|-------|-------|
| Phase 06 P01 | 6min | 2 tasks | 23 files |
| Phase 08 P01 | 10min | 2 tasks | 9 files |
| Phase 8 P02 | 22min | 2 tasks | 10 files |
| Phase 09 P01 | 13m 26s | 2 tasks | 12 files |
| Phase 09 P02 | 5m 14s | 2 tasks | 12 files |
| Phase 09 P03 | 6m 5s | 2 tasks | 10 files |

## Accumulated Context

### Decisions

Decisions are logged in PROJECT.md Key Decisions table and `.planning/DECISIONS.md`.
Recent decisions affecting v0.5 work:

- [v0.5 Roadmap]: Gate full Android Auto UI investment behind Phase 6 (`AAPOC-01..03`) proving sideloaded `androidx.car.app` (`NAVIGATION` + `SurfaceCallback`) rendering on Pixel 9 + real vehicle without Google Play Console.
- [v0.5 Roadmap]: Use guarded `Subscribe` + rate-aware ride-along BLE batching and host-owned "quiet OLED" mode in `vag-dash-fw` (Phase 7) instead of raw `slcan` over BLE; enforce `just fw-ram` budget and `Guard` allowlist (`0x10`/`0x19`/`0x22`/`0x3E`).
- [v0.5 Roadmap]: Keep Android app 100% free of hardcoded vehicle data by exporting single-source (ODIS or VCDS, never mixed) per-car bundles via `vagcan export-profile <VIN>` with file + one-shot CSPRNG LAN QR transfer (Phase 8).
- [v0.5 Roadmap]: Share `vag-uds-transport::link` and `vag-uds-client` decoding with Kotlin via a `cargo-ndk` (`arm64-v8a`) + UniFFI Rust core crate (Phase 9) before building the custom 60 fps `SurfaceCallback` dashboard UI (Phase 10).
- [Phase 06]: Locked Android Auto PoC identity dev.vagcan.dash, label vagcan, minSdk 29, compileSdk 36, targetSdk 35, Gradle 8.13 + AGP 8.13.2 + Kotlin 2.1.21 + androidx.car.app 1.7.0.
- [Phase 06]: Attached minimal single-item no-op ActionStrip (vagcan, never Action.APP_ICON) to NavigationTemplate to satisfy AOSP NavigationTemplate.Builder.build() invariant while keeping D-02 clutter-free.
- [Phase 08]: Enable serde_json float_roundtrip in vag-data-profile for exact IEEE-754 f64 round-tripping
- [Phase 8]: Keep --qr LAN HTTP server open across multiple downloads until Ctrl-C with per-download stderr logging and query-free wire traces (D-04)
- [Phase 09]: Exposed pure no_std parse_rdbi_pdu and parse_dtc_by_status_mask_pdu in vag-uds-client with 0 B ESP32-C3 static-RAM delta
- [Phase 09]: Added workspace crate crates/mobile/vag-mobile-core (UniFFI 0.29.5 cdylib+rlib, vag-uds-client default-features=false, bindgen-gated uniffi-bindgen) with NDK r28 16 KB ELF alignment and JNA 5.18.1@aar
- [Phase 09]: Decoupled Kotlin data/BLE layers behind MobileCoreBridge/NativeMobileCore, enforced app-layer LAN IPv4 QrImportUrl + token redaction + atomic VIN-validated filesDir storage, and modeled SubscriptionDiffEngine cadence changes as Unsubscribe+Subscribe with fresh subId
- [Phase 09]: Serialized BluetoothGatt operations via GattOperationQueue + PendingGattOp matching, buffered NUS_TX notifications off Binder via FIFO Channel into Rust BleLinkReassembler, and paired ClientSource.ANDROID_AUTO leases with BIND_AUTO_CREATE in VagcanCarSession

### Pending Todos

- [2026-12-04] [docs] Replace synthetic SIM demos with real-car captures and fill missing media slots — [todo file](.planning/todos/pending/2026-12-05-replace-synthetic-sim-demos-with-real-car-captures-and-fill.md)

### Blockers/Concerns

None.

## Deferred Items

Items acknowledged and deferred at milestone close, most recent first:

| Category | Item | Status | Deferred At | Milestone |
|----------|------|--------|-------------|-----------|
| *(none)* | | | | |

## Session Continuity

Last session: 2026-12-31T15:09:59Z
Stopped at: Completed 09-03-PLAN.md
Resume file: None

## Operator Next Steps

- Proceed to Plan `09-04` (4-tab Jetpack Compose Dark Operate-Mode Phone Companion UI + Pixel 9 Pro / ESP32-C3 hardware checkpoint)
