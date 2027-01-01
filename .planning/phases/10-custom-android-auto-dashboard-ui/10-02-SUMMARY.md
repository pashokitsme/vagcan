---
phase: 10-custom-android-auto-dashboard-ui
plan: 02
subsystem: android-auto-domain-engines
tags: [kotlin, android-auto, alarms, stopwatch, state-controller, viewport, jvm-tests]

requires:
  - phase: 10-custom-android-auto-dashboard-ui
    plan: 01
    provides: "DashSeedData.driftAlarms, DashSeedData.stopwatch, SubscriptionDiffEngine.diffDesired(TIMING), TelemetryStore.readingEvents (lossless boardAtMs), VagcanApp subscriptions/page cycling, bound read-only fault scan"
provides:
  - "Pure-Kotlin AlarmEvaluator & AlarmRuleBuilder reproducing vag-dash-render/src/alarm.rs semantics verbatim (Bounds + Drift, HOLD_MS = 2500, BLINK_MS = 400, per-episode silence, priority page takeover)"
  - "Pure-Kotlin StopwatchEngine & StopwatchConfig reproducing vag-dash-render/src/stopwatch.rs strictly on ESP32 boardAtMs (1000 ms standstill arm, 400 ms / >= 3-sample constant-jerk sqrt(v) + 2-point bracket launch fit, linear crossing interpolation, 1300 ms silence abort, reboot/wrap reset)"
  - "Session-scoped CarDashboardController, CarDashboardMode, CarDashboardState, CarHostActions, CarTemplateSignature, IntRect, SafeInsetsPx, and SurfaceViewport"
affects:
  - 10-03
  - 10-04

tech-stack:
  added: []
  patterns:
    - "Zero-Android-import pure-Kotlin domain engines with synthetic-clock and ESP32 boardAtMs injection for 100% deterministic JVM tests"
    - "Rule-equality diffing inside CarDashboardController preserving alarm hysteresis/silence episodes across normal page switches"
    - "CarTemplateSignature change detection triggering Android Auto screen invalidation strictly when ActionStrip state changes"

key-files:
  created:
    - apps/android/app/src/main/java/dev/vagcan/dash/car/AlarmEvaluator.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/StopwatchEngine.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/CarDashboardController.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/car/AlarmEvaluatorTest.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/car/StopwatchEngineTest.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/car/CarDashboardStateTest.kt
  modified: []

key-decisions:
  - "Retained pure-Kotlin IntRect inside SurfaceViewport so safe-inset clamping and Coolwalk/fullscreen compact classification run on JVM without android.graphics.Rect; CarComposeSurfaceHost will map android.graphics.Rect in Wave 3"
  - "Preserved AlarmEvaluator episode state across DashboardConfig activePageId changes by rebuilding the evaluator only when the active profile VIN or compiled List<AlarmRule> changes"
  - "Separated ESP32 boardAtMs timing strictly inside StopwatchEngine.onSample from external radio-silence watchdog elapsed intervals (onWallSilenceElapsed), keeping zero System.currentTimeMillis() calls inside StopwatchEngine"
  - "Invoked all CarHostActions callbacks outside the controller lock to prevent re-entrant lock inversion with VagcanApp and CarDashboardScreen"

patterns-established:
  - "AlarmEvaluator priority order: DashSeed boundAlarms, DashSeed driftAlarms, then deduplicated user-configured ChannelSlot bounds"
  - "Disconnected CarDashboardState strictly exposes empty readings and null voltsReading (honest --, zero fake/demo telemetry)"
  - "CarHostActions exposes strictly read-only triggerFaultScan(includeAllStatus) with zero write or DTC-clear APIs"

requirements-completed:
  - AAUI-01
  - AAUI-02
  - AAUI-03
  - AAUI-04
  - AAUI-05

duration: 6m 32s
completed: 2026-12-31
status: complete

actuals:
  tokens: 30707
  tasks: 3
  commits: 3
  plan_head_before: cd919b91cf8e32f7d5093f3053e972f4e7624395
  plan_head_after: 6412fac1afa5d51cba15103ef6d6a8c0b28ed988
---

# Phase 10 Plan 02: Pure-Kotlin Domain Engines & Session Controller Summary

**Implemented pure-Kotlin, zero-Android-import `AlarmEvaluator` (verbatim `alarm.rs` parity), `StopwatchEngine` (verbatim `stopwatch.rs` parity strictly on ESP32 `boardAtMs`), and session-scoped `CarDashboardController` with `SurfaceViewport` safe-inset math, backed by 25 new deterministic JVM unit tests (61 total passing via `just aa-test`).**

## Performance

- **Duration:** 6m 32s
- **Started:** 2026-12-31T16:36:25Z
- **Completed:** 2026-12-31T16:42:57Z
- **Tasks:** 3
- **Files created:** 6 (3 production pure-Kotlin files, 3 JVM test suites)

## Accomplishments

- **Task 1 (`AlarmEvaluator` + `AlarmEvaluatorTest`):** Ported `vag-dash-render/src/alarm.rs` semantics verbatim into pure Kotlin (`Bounds` + `Drift`, `HOLD_MS = 2_500L`, `BLINK_MS = 400L`, `Clear → Rising → Firing → Holding → Clear`, per-episode `Silenced` re-arming only past `off`, `Blinking` beating `Steady` on shared channels, priority-ordered cross-page takeover, `glassLost()`, and strict finite-value guards) plus `AlarmRuleBuilder` deduplicating user `ChannelSlot` bounds against `DashSeedData` rules.
- **Task 2 (`StopwatchEngine` + `StopwatchEngineTest`):** Ported `vag-dash-render/src/stopwatch.rs` strictly on ESP32 `boardAtMs` (`ARMING_HOLD_MS = 1_000L`, `START_FIT_MS = 400L`, `MIN_FIT_SAMPLES = 3`, `SILENCE_MS = 1_300L`, `MAX_MARKS = 3`, constant-jerk `sqrt(v)` least-squares + 2-point line bracket midpoint launch reconstruction, linear crossing interpolation, standstill/silence aborts, ESP32 reboot/wrap reset, session best tracking, and honest `UNCONFIGURED`/`NOT_MEASURED` states with zero `System.currentTimeMillis()` calls).
- **Task 3 (`CarDashboardController` + `CarDashboardStateTest`):** Built session-scoped `CarDashboardController` coordinating `TELEMETRY` / `STOPWATCH` / `FAULTS` modes, cross-page alarm takeover & dismissal without mutating persisted `activePageId`, `Priority::Timing` `50 ms` stopwatch subscription override activation & teardown, lossless `readingEvents` ingestion, strictly read-only `0x19 02 08` fault scan dispatch & non-scrollable pagination, `CarTemplateSignature` invalidation gating, honest empty readings when disconnected, and `SurfaceViewport` safe-inset calculation (`stableArea` over `visibleArea`, bounds clamping, compact Coolwalk vs wide fullscreen classification).

## Task Commits

Each task was committed atomically on `feat/android-auto`:

1. **Task 1: Implement pure-Kotlin `AlarmEvaluator` (parity with `alarm.rs`) and `AlarmEvaluatorTest`** — `770cf2d5` (`feat(10-02): add pure-Kotlin AlarmEvaluator with firmware parity`)
2. **Task 2: Implement pure-Kotlin `StopwatchEngine` (parity with `stopwatch.rs`) and `StopwatchEngineTest`** — `e8de9b3f` (`feat(10-02): add pure-Kotlin StopwatchEngine using ESP32 boardAtMs`)
3. **Task 3: Implement `CarDashboardController` & `SurfaceViewport` safe-inset model with `CarDashboardStateTest`** — `6412fac1` (`feat(10-02): add CarDashboardController, SurfaceViewport, and state tests`)

## Verification & Metrics

- **Android JVM tests (`just aa-test`):** **61 passed, 0 failed, 0 errors, 0 skipped** across 11 suites:
  - `AlarmEvaluatorTest`: 9 passed
  - `StopwatchEngineTest`: 10 passed
  - `CarDashboardStateTest`: 6 passed
  - Existing 8 suites (`SubscriptionDiffEngineTest`: 7, `TelemetryStoreTest`: 4, `DashboardConfigTest`: 4, `FpsTrackerTest`: 8, `GattOperationQueueTest`: 4, `QrImportUrlTest`: 4, `IdleLeaseControllerTest`: 3, `PocTemplateTest`: 2): 36 passed
- **Static & safety invariants:**
  - Zero `android.*` imports in `AlarmEvaluator.kt`, `StopwatchEngine.kt`, and `CarDashboardController.kt`.
  - Zero `System.currentTimeMillis()` calls in `StopwatchEngine.kt`.
  - Zero hardcoded CAN IDs/DIDs/scalings, zero fake/demo telemetry, zero UDS write or DTC-clear APIs, and zero Kotlin compiler warnings.

## Deviations from Plan

None - plan executed cleanly as written (minor compile-time syntax fix in `AlarmEvaluator.ruleReading` expression body and test-harness `runCurrent()` pacing in `CarDashboardStateTest` to avoid overflowing the 64-entry `SharedFlow` buffer during synchronous 141-sample bursts were resolved inline before each task commit).

## Issues Encountered

None.

## User Setup Required

None - pure-Kotlin JVM domain layer.

## Next Phase Readiness

- Wave 3 (`10-03`: `CarComposeSurfaceHost`, `CarDashboardScreen` 4-button `ActionStrip`, and Operate-mode AA Compose views) can consume `CarDashboardController`, `CarDashboardState`, `CarHostActions`, `SurfaceViewport`, `AlarmHighlight`, `ActiveAlarmBanner`, and `StopwatchSnapshot` directly.

## Self-Check: PASSED

- Verified all 6 created files exist on disk inside `/Users/pavel.smirnov/Source/repos/vcds-android-auto`.
- Verified all 3 task commits (`770cf2d5`, `e8de9b3f`, `6412fac1`) are ancestors of `HEAD` on `feat/android-auto`.
- Verified zero stubs/TODOs, zero Android imports in pure-Kotlin domain files, zero `System.currentTimeMillis()` in `StopwatchEngine.kt`, zero car-specific DIDs, and 61/61 JVM tests passing via `just aa-test`.
