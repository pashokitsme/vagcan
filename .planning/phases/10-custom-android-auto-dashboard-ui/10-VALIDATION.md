---
phase: 10
slug: custom-android-auto-dashboard-ui
status: draft
nyquist_compliant: true
wave_0_complete: false
created: 2026-12-31
---

# Phase 10 — Validation Strategy

> Per-phase Nyquist validation contract for Phase 10 (`AAUI-01..05`).

---

## Test Infrastructure

| Property | Value |
|----------|-------|
| **Framework** | Rust `cargo test` (`just check`) + Android Gradle JUnit `4.13.2` / `kotlinx-coroutines-test:1.10.2` (`just aa-test`) |
| **Config file** | `Cargo.toml` (workspace), `apps/android/app/build.gradle.kts`, `justfile` |
| **Quick run command** | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && cargo test -p vag-mobile-core && just aa-test` |
| **Full suite command** | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-rust && just aa-test && just aa-build && just check </dev/null` |
| **Estimated runtime** | ~15–40 seconds incremental (`cargo test -p vag-mobile-core` + `just aa-test`); ~90–150 seconds full (`just aa-build` + `just check`) |

---

## Sampling Rate

- **After every task commit:** Run the task's `<verify><automated>` command (`cargo test -p vag-mobile-core`, `just aa-test`, or `just aa-build`).
- **After every plan wave:**
  - Wave 1 (`10-01`): `cargo test -p vag-mobile-core && just aa-rust && just aa-test && just aa-build && just fw-ram` (0 B ESP32-C3 delta).
  - Wave 2 (`10-02`): `just aa-test` (`AlarmEvaluatorTest`, `StopwatchEngineTest`, `CarDashboardStateTest`).
  - Wave 3 (`10-03`): `just aa-test && just aa-build` (all PoC files retired, zero broken refs).
  - Wave 4 (`10-04`): `just aa-rust && just aa-test && just aa-build && just check </dev/null` + `just aa-install` + live macOS DHU 2.0 (`just aa-dhu`) + Pixel 9 Pro / real-vehicle hardware checkpoint.
- **Before `/gsd-verify-work`:** Full combined Rust + Android suite must be 100% green AND DHU 2.0 / hardware checkpoint approved.
- **Max feedback latency:** < 45 seconds per task test run; < 150 seconds for full combined Rust + Android verification.

---

## Per-Task Verification Map

| Task ID | Plan | Wave | Requirement | Threat Ref | Secure Behavior | Test Type | Automated Command | File Exists | Status |
|---------|------|------|-------------|------------|-----------------|-----------|-------------------|-------------|--------|
| 10-01-01 | 10-01 | 1 | AAUI-03, AAUI-04 | T-10-02, T-10-SC | Rust `vag-mobile-core` `DashSeed` exports `drift_alarms` and resolved `DashSeedStopwatch` (`request_id`, `response_id`, `did`, `bit_offset`, `bit_length`, `signed`, `big_endian`, `km_h_per_unit`, `marks`; `None` on out-of-bounds index); Kotlin `MobileCoreBridge`/`NativeMobileCore` map new records; `just aa-rust` regenerates UniFFI bindings with exact 0 B ESP32-C3 `fw-ram` delta | unit (Rust + JVM) + firmware RAM gate | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just fmt-check && cargo test -p vag-mobile-core && just aa-rust && just aa-test && just fw-ram` | ✅ existing `profile.rs` & `DashboardConfigTest.kt` | ⬜ pending |
| 10-01-02 | 10-01 | 1 | AAUI-02, AAUI-04 | T-10-01 | `SubscriptionDiffEngine.diffDesired()` compares both `periodMs` and `priority` (`NORMAL` ↔ `TIMING`), caps `maxTimingSubscriptions = 1` (downgrading excess to `NORMAL`), caps `maxSubscriptions = 32`, and emits `toUnsubscribe` strictly before `toSubscribe` | unit (JVM) | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-test` | ✅ existing `SubscriptionDiffEngineTest.kt` | ⬜ pending |
| 10-01-03 | 10-01 | 1 | AAUI-02, AAUI-03, AAUI-04, AAUI-05 | T-10-01, T-10-02 | `TelemetryStore.readingEvents` losslessly emits `Decoded` and `Unavailable` carrying ESP32 `boardAtMs` without `StateFlow` conflation; `VagcanApp.desiredSubscriptions()` supports Stopwatch `Priority::Timing` override + background alarm channels + page cycling; `BleTelemetryService.triggerFaultScanFromBoundClient()` runs read-only `0x19 02 08` over local binder avoiding background FGS crash | unit (JVM) + APK build | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-test && just aa-build` | ❌ W0 (`TelemetryStoreTest.kt`) | ⬜ pending |
| 10-02-01 | 10-02 | 2 | AAUI-03 | T-10-03 | `AlarmEvaluator` matches `vag-dash-render/src/alarm.rs` (`Bounds` + `Drift`, `HOLD_MS = 2_500`, `BLINK_MS = 400`, `Clear → Rising → Firing → Holding → Clear` + `Silenced`, priority-ordered cross-page takeover, `NaN`/`Infinity`/zero-setpoint guards) | unit (JVM) | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-test` | ❌ W0 (`AlarmEvaluatorTest.kt`) | ⬜ pending |
| 10-02-02 | 10-02 | 2 | AAUI-04 | T-10-03 | `StopwatchEngine` matches `vag-dash-render/src/stopwatch.rs` strictly using ESP32 `boardAtMs` (`ARMING_HOLD_MS = 1_000`, `START_FIT_MS = 400`, `MIN_FIT_SAMPLES = 3`, `SILENCE_MS = 1_300`, constant-jerk `√v` + 2-point bracket launch fit, linear mark interpolation, ESP32 `at_ms` wrap/reboot reset, session best, honest `UNCONFIGURED`/`NOT_MEASURED` states) | unit (JVM) | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-test` | ❌ W0 (`StopwatchEngineTest.kt`) | ⬜ pending |
| 10-02-03 | 10-02 | 2 | AAUI-01, AAUI-02, AAUI-03, AAUI-04, AAUI-05 | T-10-04 | `CarDashboardController` manages `TELEMETRY`/`STOPWATCH`/`FAULTS` modes, page switching & alarm auto-switch, Stopwatch `Priority::Timing` override enter/exit, read-only fault scan & pagination, honest `--` disconnected readings, and `SurfaceViewport` `stableArea` safe-inset calculation | unit (JVM) | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-test` | ❌ W0 (`CarDashboardStateTest.kt`) | ⬜ pending |
| 10-03-01 | 10-03 | 3 | AAUI-02, AAUI-05 | T-10-07 | 7 Material vector drawables (`ic_car_*.xml`) + `CarDashboardScreen` `NavigationTemplate` 4-action `ActionStrip` complies with `<= 4` actions, `<= 1` `FLAG_PRIMARY`, zero `Action.APP_ICON`, and zero write/clear controls across all modes | unit (JVM) | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-test` | ❌ W0 (`CarDashboardTemplateTest.kt`) | ⬜ pending |
| 10-03-02 | 10-03 | 3 | AAUI-01, AAUI-03, AAUI-04, AAUI-05 | T-10-07 | VAG Virtual Cockpit Operate Compose views (`CarDashboardRoot`, `CarTelemetryGrid`, `CarStopwatchView`, `CarFaultsView`) render 60 fps `animateFloatAsState` Canvas gauges/sparklines, tabular `tnum`, pulsing `#EF4444` alarm border + banner, honest `--`, non-scrollable responsive `800×400` / `1280×720+` layouts, and strictly read-only faults | APK compile | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-build` | ❌ W0 (`car/ui/*.kt`) | ⬜ pending |
| 10-03-03 | 10-03 | 3 | AAUI-01, AAUI-02, AAUI-03, AAUI-04, AAUI-05 | T-10-05, T-10-06 | `CarComposeSurfaceHost` (`VirtualDisplay` + `Presentation` + `ContextThemeWrapper` fallback + `SurfaceLifecycleOwner` on `decorView` & `ComposeView` + deterministic teardown), `VagcanCarSession` wiring, `VagcanCarAppService` release `HostValidator` allowlist pinning, and clean retirement of Phase 6 PoC files (`PocNavigationScreen`, `PocSurfaceRenderer`, `FpsTracker`) | unit (JVM) + APK build | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-test && just aa-build` | ✅ existing `VagcanCarSession.kt` / `VagcanCarAppService.kt` | ⬜ pending |
| 10-04-01 | 10-04 | 4 | AAUI-01, AAUI-02, AAUI-03, AAUI-04, AAUI-05 | T-10-08 | Full `just aa-rust && just aa-test && just aa-build && just check </dev/null` green with exact 0 B ESP32-C3 `fw-ram` delta, `aapt2` manifest & 16 KB `.so` verification, and `just aa-install` onto Pixel 9 Pro | full CI + packaging | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-rust && just aa-test && just aa-build && just check </dev/null` | ✅ existing `justfile` | ⬜ pending |
| 10-04-02 | 10-04 | 4 | AAUI-01, AAUI-02, AAUI-03, AAUI-04, AAUI-05 | T-10-06, T-10-08 | Live macOS DHU 2.0 (`just aa-dhu`) + Pixel 9 Pro visual check (Coolwalk `800×400` & fullscreen `1280×720+`, zero crashes/clipping, 4-button `ActionStrip`, honest `--` disconnected) & real-vehicle / ESP32-C3 hardware checkpoint | manual-only (DHU + hardware gate) | `just aa-install` + `just aa-dhu` + physical Pixel 9 Pro (+ ESP32-C3 / vehicle) | Hardware gate | ⬜ pending |

*Status: ⬜ pending · ✅ green · ❌ red · ⚠️ flaky*

---

## Wave 0 Requirements

- [ ] Extend `crates/mobile/vag-mobile-core/src/profile.rs` unit tests for `drift_alarms` and resolved `DashSeedStopwatch` (Plan `10-01` Task 1, tracer TDD)
- [ ] Extend `apps/android/app/src/test/java/dev/vagcan/dash/ble/SubscriptionDiffEngineTest.kt` for `Priority::Timing` and `maxTimingSubscriptions = 1` (Plan `10-01` Task 2, TDD)
- [ ] Create `apps/android/app/src/test/java/dev/vagcan/dash/ble/TelemetryStoreTest.kt` for lossless `TelemetryReadingEvent` delivery (Plan `10-01` Task 3, TDD)
- [ ] Create `apps/android/app/src/test/java/dev/vagcan/dash/car/AlarmEvaluatorTest.kt` (Plan `10-02` Task 1, TDD)
- [ ] Create `apps/android/app/src/test/java/dev/vagcan/dash/car/StopwatchEngineTest.kt` (Plan `10-02` Task 2, TDD)
- [ ] Create `apps/android/app/src/test/java/dev/vagcan/dash/car/CarDashboardStateTest.kt` (Plan `10-02` Task 3, TDD)
- [ ] Create `apps/android/app/src/test/java/dev/vagcan/dash/car/CarDashboardTemplateTest.kt` replacing retired `PocTemplateTest.kt` (Plan `10-03` Task 1, TDD)

---

## Manual-Only Verifications

| Behavior | Requirement | Why Manual | Test Instructions |
|----------|-------------|------------|-------------------|
| Live Compose `VirtualDisplay` + `Presentation` rendering on macOS DHU 2.0 across `800×400` Coolwalk split-screen and `1280×720+` fullscreen, 4-button `ActionStrip` interaction, zero clipping/crashes, and honest `--` disconnected display | AAUI-01, AAUI-02, AAUI-03, AAUI-04, AAUI-05 | Requires real Android `SurfaceFlinger` / `DisplayManager` / `Presentation` compositor and Android Auto DHU 2.0 projection host on Pixel 9 Pro. | Run `just aa-install`, enable AA Developer Settings → Head Unit Server on Pixel 9 Pro, run `just aa-dhu`, launch `vagcan`, cycle all imported pages with `◀`/`▶`, toggle `0–100` and `Faults`, resize Coolwalk ↔ fullscreen, and verify `adb logcat` is free of `ViewTreeLifecycleOwner`/`BadTokenException`. |
| Real-vehicle / ESP32-C3 end-to-end live telemetry (MTU 247, `Quiet OLED`, 60 fps 10–20 Hz gauges/charts, dynamic subscription switching, live alarm highlight + banner, `Priority::Timing` `0–100` run, read-only `0x19` fault scan, and clean BLE disconnect restoring OLED) | AAUI-01, AAUI-02, AAUI-03, AAUI-04, AAUI-05 | Requires physical ESP32-C3 BLE peripheral + CAN vehicle/bench bus + Pixel 9 Pro + vehicle head unit. | Connect Pixel 9 Pro to vehicle head unit with ESP32-C3 powered on OBD-II; verify live gauges/charts, page switching, alarm highlight, `0–100` run, read-only fault scan, and clean ESP32 OLED recovery on AA exit. |

---

## Validation Sign-Off

- [x] All tasks have `<automated>` verify or explicit Wave 0 dependencies (Task `10-04-02` is an explicit blocking DHU / hardware checkpoint)
- [x] Sampling continuity: no 3 consecutive tasks without automated verify
- [x] Wave 0 covers all MISSING references
- [x] All Threat IDs (`T-10-01`..`T-10-08` + reserved `T-10-SC`) are unique across plans and mapped in the verification matrix
- [x] No watch-mode flags
- [x] Feedback latency < 150s
- [x] `nyquist_compliant: true` set in frontmatter

**Approval:** pending execution
