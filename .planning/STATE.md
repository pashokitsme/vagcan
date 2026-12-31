---
gsd_state_version: "1.0"
milestone: v0.5
milestone_name: Android Auto Telemetry & ESP32 BLE Bridge
current_phase: 8
current_phase_name: Per-Car Profile Export & LAN QR Transfer
status: discussing
stopped_at: Phase 7 complete; starting Phase 8 discuss
last_updated: "2026-12-31T13:23:00.000Z"
last_activity: 2026-12-31
last_activity_desc: Phase 7 complete (BLE batching + Quiet OLED, +184 B ble / +24 B no-ble); starting Phase 8
progress:
  total_phases: 5
  completed_phases: 2
  total_plans: 4
  completed_plans: 4
  percent: 40
---

# Project State

## Project Reference

See: .planning/PROJECT.md (updated 2026-12-31)

**Core value:** Safe, read-only, data-driven VAG diagnostics and live telemetry that works on any VAG vehicle from user-supplied diagnostic data — never hardcoding car-specific data and never exposing write services.
**Current focus:** Phase 8 — Per-Car Profile Export & LAN QR Transfer

## Current Position

Phase: 8 of 10 (Per-Car Profile Export & LAN QR Transfer — 3 of 5 in v0.5)
Plan: Not started (discussing Phase 8)
Status: Discussing Phase 8
Last activity: 2026-12-31 — Phase 7 complete (BLE batching + Quiet OLED, +184 B ble / +24 B no-ble); starting Phase 8

Progress: [████░░░░░░] 40%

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

Last session: 2026-12-31T12:42:35.512Z
Stopped at: Phase 6 complete; starting Phase 7 discuss
Resume file: .planning/phases/06-android-auto-poc-pixel-9-sideload-gate/06-VERIFICATION.md

## Operator Next Steps

- Proceed to Plan `06-02` (`justfile` `aa-*` recipes, DHU 2.0 verification, Pixel 9 + real vehicle sideload gate)
