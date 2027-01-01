---
phase: 10-custom-android-auto-dashboard-ui
plan: 01
subsystem: mobile-core-and-ble-engine
tags: [rust, uniffi, vag-mobile-core, android, ble, subscriptions, telemetry, stopwatch, alarms, dtc]

requires:
  - phase: 09-android-phone-companion-ui
    provides: "VagcanApp, BleTelemetryService, SubscriptionDiffEngine, TelemetryStore, DashboardConfig, MobileCoreBridge/NativeMobileCore"
provides:
  - "Rust vag-mobile-core DashSeed exports drift_alarms (DashSeedDriftAlarm) and resolved stopwatch (DashSeedStopwatch) across UniFFI"
  - "SubscriptionDiffEngine.diffDesired() with Priority::Timing transitions and maxTimingSubscriptions = 1 enforcement"
  - "Lossless TelemetryStore.readingEvents SharedFlow<TelemetryReadingEvent> carrying ESP32 boardAtMs for Decoded and Unavailable readings"
  - "VagcanApp stopwatch timing override, desiredSubscriptions() (active page + drift specified + background alarms + volts strip), and page cycling helpers"
  - "BleTelemetryService.triggerFaultScanFromBoundClient() for background-safe read-only 0x19 02 DTC scans over local binder"
affects:
  - 10-02
  - 10-03
  - 10-04

tech-stack:
  added: []
  patterns:
    - "Pure-Kotlin subscription builder (VagcanApp.buildDesiredSubscriptions) separating subscription priority policy from Android Application lifecycle"
    - "Lossless SharedFlow(extraBufferCapacity = 64, DROP_OLDEST) alongside conflated StateFlow for high-rate ESP32 at_ms timing consumers"
    - "Bound local-service fault scan entry point avoiding Android 14-17 background startForegroundService restrictions"

key-files:
  created:
    - apps/android/app/src/test/java/dev/vagcan/dash/ble/TelemetryStoreTest.kt
  modified:
    - crates/mobile/vag-mobile-core/src/profile.rs
    - apps/android/app/src/main/java/dev/vagcan/dash/core/MobileCoreBridge.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/core/NativeMobileCore.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ble/SubscriptionDiffEngine.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ble/TelemetryStore.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ble/BleTelemetryService.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/VagcanApp.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/ble/SubscriptionDiffEngineTest.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/data/DashboardConfigTest.kt

key-decisions:
  - "Retained DashSeed.stopwatch_speed_channel alongside resolved DashSeed.stopwatch for backward compatibility and default-initialized Kotlin DashSeedData fields (driftAlarms = emptyList(), stopwatch = null)"
  - "Downgrade excess distinct TIMING requests beyond maxTimingSubscriptions to NORMAL inside SubscriptionDiffEngine.diffDesired() rather than dropping them, preventing ESP32 Refusal::TimingChannelHeld"
  - "Emit TelemetryReadingEvent.Unavailable unconditionally when boardAtMs != null on clearReadingsForDid() so consecutive unanswered frames preserve ESP32 timestamps for stopwatch silence detection"
  - "Extracted pure companion helper VagcanApp.buildDesiredSubscriptions() so subscription selection policy is unit-tested directly on JVM"

patterns-established:
  - "Unsubscribe-before-Subscribe invariant preserved across both cadence and NORMAL <-> TIMING priority transitions"
  - "Zero hardcoded car-specific DIDs, scalings, or CAN IDs; channels with responseId <= 0 or out-of-bounds indices are safely skipped"

requirements-completed:
  - AAUI-02
  - AAUI-03
  - AAUI-04
  - AAUI-05

duration: 4m 24s
completed: 2026-12-31
status: complete

actuals:
  tokens: 14396
  tasks: 3
  commits: 3
  plan_head_before: 507ccd2ff946c1dacd636bf8b5eafcdfc0abf340
  plan_head_after: 233ed81cb6dd3eb9d158b91172d37c68b4170cd5
---

# Phase 10 Plan 01: Rust DashSeed & BLE Engine Upgrades Summary

**Extended `vag-mobile-core` `DashSeed` with `drift_alarms` and resolved `DashSeedStopwatch` across UniFFI (0 B ESP32-C3 RAM delta), upgraded `SubscriptionDiffEngine` for `Priority::Timing` and `maxTimingSubscriptions = 1`, added lossless ESP32 `boardAtMs` `SharedFlow` on `TelemetryStore`, wired `VagcanApp` subscription/page controls, and added bound read-only fault scanning on `BleTelemetryService`.**

## Performance

- **Duration:** 4m 24s
- **Started:** 2026-12-31T16:30:47Z
- **Completed:** 2026-12-31T16:35:11Z
- **Tasks:** 3
- **Files modified:** 10 (9 modified, 1 created)

## Accomplishments

- **Task 1 (Tracer — Rust `DashSeed` → UniFFI → Kotlin):** Added `DashSeedDriftAlarm` and resolved `DashSeedStopwatch` (resolving `request_id`, `response_id`, `did`, bit layout, `label`, `unit_text`, `km_h_per_unit`, `marks`, with safe out-of-bounds `None` handling) to `crates/mobile/vag-mobile-core/src/profile.rs`, mirrored them in `MobileCoreBridge.kt` and `NativeMobileCore.kt`, regenerated `arm64-v8a` `.so` + UniFFI Kotlin bindings via `just aa-rust`, and proved exact 0 B ESP32-C3 static-RAM delta via `just fw-ram`.
- **Task 2 (`SubscriptionDiffEngine` Priority::Timing & cap):** Added `DesiredSubscription`, `maxTimingSubscriptions` (default `1`), and `diffDesired()` comparing both `periodMs` and `priority`, emitting `toUnsubscribe` strictly before `toSubscribe` on every cadence or priority transition, merging duplicates to fastest cadence + `TIMING` priority, and downgrading excess `TIMING` keys cleanly to `NORMAL`.
- **Task 3 (`TelemetryStore`, `VagcanApp`, `BleTelemetryService`):** Added lossless `TelemetryStore.readingEvents` (`SharedFlow<TelemetryReadingEvent>`, buffer 64, `DROP_OLDEST`) emitting `Decoded` and `Unavailable` events with ESP32 `boardAtMs`; added `VagcanApp.setStopwatchTimingSubscription()`, `desiredSubscriptions()`, `cycleActivePage()`, and `selectPageByIndex()`; wired `limits.maxTimingSubscriptions`, `app.desiredSubscriptions()`, `boardAtMs` forwarding on unavailable frames, and `triggerFaultScanFromBoundClient()` on `BleTelemetryService`.

## Task Commits

Each task was committed atomically on `feat/android-auto`:

1. **Task 1: Extend Rust `vag-mobile-core` `DashSeed` with `drift_alarms` and full `DashSeedStopwatch`, map in Kotlin bridge, and run `just aa-rust`** — `7f941e45` (`feat(10-01): extend DashSeed with drift alarms and resolved stopwatch`)
2. **Task 2: Upgrade `SubscriptionDiffEngine` for `Priority::Timing` and `maxTimingSubscriptions = 1` with unit tests** — `a2ae42b6` (`feat(10-01): upgrade SubscriptionDiffEngine for Priority::Timing and timing cap`)
3. **Task 3: Add lossless `TelemetryStore.readingEvents`, `VagcanApp` subscription/page helpers, and bound `BleTelemetryService` fault scan** — `233ed81c` (`feat(10-01): add lossless readingEvents stream, VagcanApp subscriptions, and bound fault scan`)

## Verification & Metrics

- **Rust tests (`cargo test -p vag-mobile-core`):** 6 passed, 0 failed (`loaded_profile_decodes_multifield_readings_dash_fallback_dtcs_and_dash_seed`, `dash_seed_returns_none_stopwatch_when_speed_channel_is_out_of_bounds`, plus 4 existing tests).
- **Rust quality (`just fmt-check`, `cargo clippy -p vag-mobile-core --all-targets -- -D warnings`, dead-code check):** 0 errors, 0 warnings in workspace crates.
- **Android JVM tests (`just aa-test`):** 36 passed, 0 failed, 0 errors, 0 skipped across 8 suites (`SubscriptionDiffEngineTest`: 7, `TelemetryStoreTest`: 4, `DashboardConfigTest`: 4, `FpsTrackerTest`: 8, `GattOperationQueueTest`: 4, `QrImportUrlTest`: 4, `IdleLeaseControllerTest`: 3, `PocTemplateTest`: 2).
- **Android APK build (`just aa-build`):** `apps/android/app/build/outputs/apk/debug/app-debug.apk` built cleanly.
- **ESP32-C3 RAM budget (`just fw-ram`):** Exact **0 B** delta:
  - `dash, ble`: static `138352 B` (before: `138352 B`, delta `0 B`), stack `157676 B` (delta `0 B`)
  - `dash, no-ble`: static `128804 B` (before: `128804 B`, delta `0 B`), stack `189112 B` (delta `0 B`)

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 1 - Bug] Fixed Kotlin expression-body return type inference on `TelemetryStore.recordDecodedReadings()`**
- **Found during:** Task 3 (`just aa-test`)
- **Issue:** `recordDecodedReadings(...) = synchronized(lock) { ... _readingEvents.tryEmit(...) }` inferred return type `Boolean` from `tryEmit`, conflicting with early `if (decoded.isEmpty()) return`.
- **Fix:** Switched `recordDecodedReadings` and `clearReadingsForDid` to explicit `Unit` block bodies wrapping `synchronized(lock)`.
- **Files modified:** `apps/android/app/src/main/java/dev/vagcan/dash/ble/TelemetryStore.kt`
- **Commit:** `233ed81c`

## Issues Encountered

None.

## User Setup Required

None - no external service configuration required.

## Next Phase Readiness

- Wave 2 (`10-02`: pure-Kotlin `AlarmEvaluator`, `StopwatchEngine`, and `CarDashboardController`) can now consume `DashSeedData.driftAlarms`, `DashSeedData.stopwatch`, `TelemetryStore.readingEvents`, `VagcanApp.setStopwatchTimingSubscription()`, `VagcanApp.cycleActivePage()`, and `BleTelemetryService.triggerFaultScanFromBoundClient()` directly.

## Self-Check: PASSED

- Verified all 10 created/modified files exist on disk in `/Users/pavel.smirnov/Source/repos/vcds-android-auto`.
- Verified all 3 task commits (`7f941e45`, `a2ae42b6`, `233ed81c`) are ancestors of `HEAD` on `feat/android-auto`.
- Verified zero stubs/TODOs, zero car-specific data, zero UDS write services, and 0 B ESP32-C3 RAM delta.
