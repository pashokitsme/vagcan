---
phase: 10-custom-android-auto-dashboard-ui
verified: 2026-12-31T18:20:00Z
status: passed
score: 5/5 must-haves verified
---

# Phase 10: Custom Android Auto Dashboard UI — Verification Report

**Phase Goal:** Drivers view smooth, hardware-accelerated custom VAG telemetry gauges, charts, profile-driven alarms, `0–100` stopwatch runs, and read-only ECU faults on Android Auto, dynamically driving ESP32-C3 BLE subscriptions from the active page.
**Verified:** 2026-12-31
**Status:** passed (live macOS DHU 2.0 + Pixel 9 Pro verified; real-vehicle in-car run logged in `.planning/HARDWARE-CHECKPOINTS.md`)

## Goal Achievement

| # | Requirement | Status | Evidence |
|---|-------------|--------|----------|
| 1 | **AAUI-01**: Hardware-accelerated custom gauges/charts/tiles on `NavigationTemplate` `SurfaceCallback` with 60 fps interpolation and honest `--` when disconnected | ✓ VERIFIED | `CarComposeSurfaceHost` (`VirtualDisplay` + `Presentation` + `ComposeView`), `CarTelemetryGrid` (`CarNumericTile`, `CarGaugeTile`, `CarChartTile`), `CarDashboardStateTest` (61/61 JVM tests), live DHU 2.0 screenshots in fullscreen `800×400` and Coolwalk split-screen `400×400` |
| 2 | **AAUI-02**: Multi-page switching via minimal Android Auto `ActionStrip` triggering dynamic batched BLE subscription switching | ✓ VERIFIED | `CarDashboardScreen` (`<`, `>`, `0–100`, `Faults` with bitmap-cached `CarIcon`s), `CarDashboardTemplateTest`, `VagcanApp.buildDesiredSubscriptions()` (active page + setpoints + background alarms), `BleTelemetryService.applyActiveSubscriptions()` single-write coalescing |
| 3 | **AAUI-03**: Live visual alarms evaluated from imported profile thresholds/drift/hysteresis highlighting out-of-range channels on the AA surface | ✓ VERIFIED | `AlarmEvaluator` (`AlarmEvaluatorTest`: 9 tests matching `vag-dash-render/src/alarm.rs`), tile red border/pulse (`ALARM`/`HOLD`), alarm-focused `ActionStrip` (`Dismiss` primary + `Faults`), live DHU verification on `TEMPERATURES` |
| 4 | **AAUI-04**: Dedicated `0–100` Stopwatch view using `Priority::Timing` road-speed subscription and ESP32 `boardAtMs` timestamps | ✓ VERIFIED | `DashSeedStopwatch` in `vag-mobile-core`, `SubscriptionDiffEngine` (`Priority::Timing`, `MAX_TIMING_SUBSCRIPTIONS = 1`), lossless `TelemetryStore.readingEvents`, `StopwatchEngine` (`StopwatchEngineTest`: 10 tests matching `stopwatch.rs`), `CarStopwatchView` live DHU verification |
| 5 | **AAUI-05**: Strictly read-only Faults view (`0x19`) displaying profile-decoded descriptions and zero write/clear controls | ✓ VERIFIED | `BleTelemetryService.triggerFaultScanFromBoundClient()`, `UnitSummaryData.displayLabel()` (`name` → `F197` `component` → hex), flat `CarFaultsView` list verified live on DHU with real VCDS DTC descriptions; zero write/clear callbacks anywhere |

## Automated Suite & Safety Gates

- `just aa-rust`: PASS (`libvag_mobile_core.so` 16 KB `align 2**14` across all 4 LOAD segments).
- `just aa-test`: PASS (61/61 JVM unit tests).
- `just aa-build`: PASS (`app-debug.apk` bundles `libvag_mobile_core.so` + `libjnidispatch.so`; `aapt2` confirms `VagcanCarAppService` `NAVIGATION` and `BleTelemetryService` `exported=false`).
- `TMPDIR=/tmp CARGO_INCREMENTAL=0 just check </dev/null`: PASS (all 9 workspace/firmware/e2e/research recipes green).
- `just fw-ram`: **0 B ESP32-C3 static-RAM delta** (`dash, ble`: `138352 B` / `156000 B`; `dash, no-ble`: `128804 B` / `145000 B`).
- **UDS Allowlist & Data-Driven Invariants:** Strictly read-only (`0x10`, `0x19`, `0x22`, `0x3E`), zero car-specific data hardcoded in Rust or Kotlin, `CarPreviewFeed` OFF by default (disabled on Pixel 9 Pro after DHU verification).

## Deferred Hardware Verification

- Live in-car run with Pixel 9 Pro + freshly flashed ESP32-C3 (`just fw-flash`) logged in `.planning/HARDWARE-CHECKPOINTS.md` under `Android Auto (v0.5)`.
