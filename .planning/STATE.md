---
gsd_state_version: "1.0"
milestone: v0.5
milestone_name: Android Auto Telemetry & ESP32 BLE Bridge
current_phase: 6
current_phase_name: Android Auto PoC & Pixel 9 Sideload Gate
status: roadmapped
stopped_at: Phase 6 context gathered
last_updated: "2026-12-31T11:54:03.024Z"
last_activity: 2026-12-31
last_activity_desc: Milestone v0.5 roadmap created (Phases 6–10, 18/18 requirements mapped)
state_head: aceb9d564abc9cab8bb21b6e40ee4ddc3529a4d9
progress:
  total_phases: 5
  completed_phases: 0
  total_plans: 0
  completed_plans: 0
  percent: 0
---

# Project State

## Project Reference

See: .planning/PROJECT.md (updated 2026-12-31)

**Core value:** Safe, read-only, data-driven VAG diagnostics and live telemetry that works on any VAG vehicle from user-supplied diagnostic data — never hardcoding car-specific data and never exposing write services.
**Current focus:** Phase 6 — Android Auto PoC & Pixel 9 Sideload Gate

## Current Position

Phase: 6 of 10 (Android Auto PoC & Pixel 9 Sideload Gate — 1 of 5 in v0.5)
Plan: Not started (TBD)
Status: Roadmapped — ready to plan Phase 6
Last activity: 2026-12-31 — Milestone v0.5 roadmap created (Phases 6–10, 18/18 requirements mapped)

Progress: [░░░░░░░░░░] 0%

## Performance Metrics

**Velocity (v0.4 baseline):**
- Total plans completed (v0.4): 13
- Average duration: 8.8 min
- Total execution time: 1.9 hours

**By Phase (v0.5):**

| Phase | Plans | Total | Avg/Plan |
|-------|-------|-------|----------|
| 06 | 0/TBD | - | - |
| 07 | 0/TBD | - | - |
| 08 | 0/TBD | - | - |
| 09 | 0/TBD | - | - |
| 10 | 0/TBD | - | - |

*Updated after each plan completion*

## Accumulated Context

### Decisions

Decisions are logged in PROJECT.md Key Decisions table and `.planning/DECISIONS.md`.
Recent decisions affecting v0.5 work:

- [v0.5 Roadmap]: Gate full Android Auto UI investment behind Phase 6 (`AAPOC-01..03`) proving sideloaded `androidx.car.app` (`NAVIGATION` + `SurfaceCallback`) rendering on Pixel 9 + real vehicle without Google Play Console.
- [v0.5 Roadmap]: Use guarded `Subscribe` + rate-aware ride-along BLE batching and host-owned "quiet OLED" mode in `vag-dash-fw` (Phase 7) instead of raw `slcan` over BLE; enforce `just fw-ram` budget and `Guard` allowlist (`0x10`/`0x19`/`0x22`/`0x3E`).
- [v0.5 Roadmap]: Keep Android app 100% free of hardcoded vehicle data by exporting single-source (ODIS or VCDS, never mixed) per-car bundles via `vagcan export-profile <VIN>` with file + one-shot CSPRNG LAN QR transfer (Phase 8).
- [v0.5 Roadmap]: Share `vag-uds-transport::link` and `vag-uds-client` decoding with Kotlin via a `cargo-ndk` (`arm64-v8a`) + UniFFI Rust core crate (Phase 9) before building the custom 60 fps `SurfaceCallback` dashboard UI (Phase 10).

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

Last session: 2026-12-31T11:54:03.007Z
Stopped at: Phase 6 context gathered
Resume file: .planning/phases/06-android-auto-poc-pixel-9-sideload-gate/06-CONTEXT.md

## Operator Next Steps

- Review `.planning/ROADMAP.md` and proceed to `/gsd-discuss-phase 6` or `/gsd-plan-phase 6`
