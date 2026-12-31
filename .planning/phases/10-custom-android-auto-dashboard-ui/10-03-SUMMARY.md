---
phase: 10-custom-android-auto-dashboard-ui
plan: 03
subsystem: android-auto-compose-ui
tags: [kotlin, android-auto, compose, virtual-display, presentation, navigation-template, action-strip, operate-ui]

requires:
  - phase: 10-custom-android-auto-dashboard-ui
    plan: 02
    provides: "Pure-Kotlin AlarmEvaluator, StopwatchEngine, CarDashboardController, CarDashboardState, CarHostActions, CarTemplateSignature, SurfaceViewport"
provides:
  - "7 Material 24dp vector drawables (ic_car_{prev,next,stopwatch,faults,dashboard,reset,refresh}.xml) for Android Auto ActionStrip CarIcon tinting"
  - "CarDashboardScreen NavigationTemplate with bounded 4-action ActionStrip across Telemetry, Alarm-Active Telemetry, Stopwatch, and Faults modes plus carAppApiLevel guards for @RequiresCarApi(4/5)"
  - "VAG Virtual Cockpit Operate Compose UI: CarDashboardRoot, CarTelemetryGrid (60 fps Canvas gauges/sparklines, pulsing alarms, responsive Coolwalk/fullscreen grid), CarStopwatchView, and strictly read-only CarFaultsView"
  - "CarComposeSurfaceHost hosting Jetpack Compose on private VirtualDisplay + Presentation (with ContextThemeWrapper display-context fallback), per-surface ViewTree owners, stableArea insets, and deterministic teardown"
  - "Updated VagcanCarSession wiring and hardened VagcanCarAppService host validator, plus retirement of Phase 6 PoC files"
affects:
  - 10-04

tech-stack:
  added: []
  patterns:
    - "Private VirtualDisplay + Presentation Compose host with all 4 ViewTree owners attached to both window.decorView and ComposeView and DisposeOnViewTreeLifecycleDestroyed"
    - "carAppApiLevel >= 4 / >= 5 runtime gating on Action.Builder setFlags/setEnabled to keep minCarApiLevel = 1 crash-safe and Lint-clean"
    - "Non-scrollable single-viewport BoxWithConstraints Compose grids adapting between Coolwalk 800x400 split-screen and 1280x720+ fullscreen inside stableArea safe insets"

key-files:
  created:
    - apps/android/app/src/main/res/drawable/ic_car_prev.xml
    - apps/android/app/src/main/res/drawable/ic_car_next.xml
    - apps/android/app/src/main/res/drawable/ic_car_stopwatch.xml
    - apps/android/app/src/main/res/drawable/ic_car_faults.xml
    - apps/android/app/src/main/res/drawable/ic_car_dashboard.xml
    - apps/android/app/src/main/res/drawable/ic_car_reset.xml
    - apps/android/app/src/main/res/drawable/ic_car_refresh.xml
    - apps/android/app/src/main/java/dev/vagcan/dash/car/CarDashboardScreen.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/CarComposeSurfaceHost.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/ui/CarDashboardRoot.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/ui/CarTelemetryGrid.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/ui/CarStopwatchView.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/ui/CarFaultsView.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/car/CarDashboardTemplateTest.kt
  modified:
    - apps/android/app/src/main/java/dev/vagcan/dash/car/VagcanCarSession.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/VagcanCarAppService.kt
  deleted:
    - apps/android/app/src/main/java/dev/vagcan/dash/car/PocNavigationScreen.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/PocSurfaceRenderer.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/FpsTracker.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/car/PocTemplateTest.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/car/FpsTrackerTest.kt

key-decisions:
  - "Gated Action.Builder.setFlags(FLAG_PRIMARY) behind carAppApiLevel >= 4 and Action.Builder.setEnabled(...) behind carAppApiLevel >= 5 so minCarApiLevel = 1 stays crash-safe and Lint-clean on older Android Auto hosts"
  - "Used rememberInfiniteTransition synced to AlarmEvaluator.BLINK_MS (400 ms) on alarmed tiles alongside animateFloatAsState 60 fps gauge/sparkline interpolation so animations run natively on Presentation's Choreographer frame clock"
  - "Kept all Android Auto views strictly non-scrollable single-viewport layouts inside stableArea safe insets, paginating Faults cards in sync with CarDashboardController.DEFAULT_FAULTS_PER_PAGE (4 per page) and sorting active/confirmed faults first"
  - "Pinned androidx.car.app.R.array.hosts_allowlist_sample on non-debuggable release builds in VagcanCarAppService while retaining ALLOW_ALL_HOSTS_VALIDATOR on FLAG_DEBUGGABLE builds for DHU 2.0 and local sideloading"

patterns-established:
  - "Honest -- telemetry fallback across numeric tiles, arc gauges, charts, volts pill, and stopwatch readouts whenever disconnected or unanswered — zero fake/demo feed"
  - "Strictly read-only Android Auto ActionStrip and Faults view (UDS 0x19 02 08 / 0x19 02 FF) with zero clear/erase/write actions enforced by CarDashboardTemplateTest"
  - "Deterministic surface teardown order (owner.destroy() -> presentation.dismiss() -> virtualDisplay.release()) without ever releasing Android Auto's host-owned Surface"

requirements-completed:
  - AAUI-01
  - AAUI-02
  - AAUI-03
  - AAUI-04
  - AAUI-05

duration: 6m 42s
completed: 2026-12-31
status: complete

actuals:
  tokens: 41665
  tasks: 3
  commits: 3
  plan_head_before: 7bbc7ab8b61aafc4aa68bf265c0fb76e2bd4c70a
  plan_head_after: 1b574cd53dc2eec5be6d605958a77d061b6433f7
---

# Phase 10 Plan 03: Compose VirtualDisplay Surface Host, 4-Button ActionStrip & VAG Virtual Cockpit Operate UI Summary

**Replaced the Phase 6 Android Auto PoC with the production Jetpack Compose `VirtualDisplay` + `Presentation` host (`CarComposeSurfaceHost`), 4-button `NavigationTemplate` `ActionStrip` (`CarDashboardScreen` + 7 Material vector drawables), session/service wiring (`VagcanCarSession`, hardened `VagcanCarAppService`), and VAG Virtual Cockpit Operate Compose views (`CarDashboardRoot`, `CarTelemetryGrid`, `CarStopwatchView`, `CarFaultsView`), verified with 59 passing JVM tests (`just aa-test`) and a clean debug APK build (`just aa-build`).**

## Performance

- **Duration:** 6m 42s
- **Started:** 2026-12-31T16:44:07Z
- **Completed:** 2026-12-31T16:50:49Z
- **Tasks:** 3
- **Files created:** 14 (7 vector drawables, 6 Kotlin production files, 1 JVM test suite)
- **Files modified:** 2 (`VagcanCarSession.kt`, `VagcanCarAppService.kt`)
- **Files deleted:** 5 (retired Phase 6 PoC files)

## Accomplishments

- **Task 1 (Vector Drawables + `CarDashboardScreen` + `CarDashboardTemplateTest`):** Added 7 crisp 24dp Material vector drawables (`ic_car_{prev,next,stopwatch,faults,dashboard,reset,refresh}.xml`), implemented `CarDashboardScreen.buildDashboardTemplate(...)` enforcing Android Auto's `1..4` action / `<= 1` primary / zero `Action.APP_ICON` / zero write-action invariants across `TELEMETRY` (normal & alarm-active), `STOPWATCH`, and `FAULTS` (single-page & multi-page) with `carAppApiLevel` runtime guards for `@RequiresCarApi(4/5)`, and added 8 JVM unit tests in `CarDashboardTemplateTest`.
- **Task 2 (VAG Virtual Cockpit Operate Compose UI):** Built `CarDashboardRoot`, `CarTelemetryGrid`, `CarStopwatchView`, and `CarFaultsView` following the `impeccable` Operate craft floor (`#0B0F14` edge-to-edge canvas, `#131A22` surface cards with `1dp` `#263241` hairline borders and `12dp` radii, `#38BDF8` single cyan accent, `#EF4444`/`#F59E0B` reserved for alerts, tabular monospace `tnum` numerals, 60 fps `animateFloatAsState` Canvas gauges and sparklines, pulsing alarm borders + compact top alert banner, responsive non-scrollable layouts for Coolwalk `800×400` and fullscreen `1280×720+` inside `stableArea` safe insets, honest `--` verbatim when disconnected/unanswered, and strictly read-only ECU DTC cards).
- **Task 3 (`CarComposeSurfaceHost` + `VagcanCarSession` + Hardened `VagcanCarAppService` + PoC Retirement):** Implemented `CarComposeSurfaceHost` with main-thread enforcement, private `VirtualDisplay` flags, DPI sanitization, `Presentation` + `ContextThemeWrapper` display-context fallback, all 4 `ViewTree*Owner` attachments on both `window.decorView` and `ComposeView` (`DisposeOnViewTreeLifecycleDestroyed`), `stableArea`/`visibleArea` inset mapping, and deterministic teardown (`owner.destroy() -> presentation.dismiss() -> virtualDisplay.release()`) without touching the host-owned `Surface`. Wired `VagcanCarSession` to `CarDashboardController`, `CarComposeSurfaceHost`, `CarDashboardScreen`, and bound `BleTelemetryService` actions (`triggerApplySubscriptions`, `triggerFaultScanFromBoundClient`), hardened `VagcanCarAppService.createHostValidator()` with `hosts_allowlist_sample` for release builds, and retired all 5 obsolete Phase 6 PoC files.

## Task Commits

Each task was committed atomically on `feat/android-auto`:

1. **Task 1: Add ActionStrip vector drawables, `CarDashboardScreen`, and `CarDashboardTemplateTest`** — `301215bb` (`feat(10-03): add ActionStrip vector icons, CarDashboardScreen, and template tests`)
2. **Task 2: Build VAG Virtual Cockpit Operate Compose UI (`CarDashboardRoot`, `CarTelemetryGrid`, `CarStopwatchView`, `CarFaultsView`)** — `99660b1f` (`feat(10-03): add VAG Virtual Cockpit Operate Compose views for Android Auto`)
3. **Task 3: Implement `CarComposeSurfaceHost`, wire `VagcanCarSession` & `VagcanCarAppService`, and retire PoC files** — `1b574cd5` (`feat(10-03): add CarComposeSurfaceHost, wire VagcanCarSession, and retire PoC files`)

## Verification & Metrics

- **Android JVM tests (`just aa-test`):** **59 passed, 0 failed, 0 errors, 0 skipped** across 10 suites:
  - `CarDashboardTemplateTest`: 8 passed
  - `AlarmEvaluatorTest`: 9 passed
  - `StopwatchEngineTest`: 10 passed
  - `CarDashboardStateTest`: 6 passed
  - `SubscriptionDiffEngineTest`: 7 passed
  - `TelemetryStoreTest`: 4 passed
  - `DashboardConfigTest`: 4 passed
  - `GattOperationQueueTest`: 4 passed
  - `QrImportUrlTest`: 4 passed
  - `IdleLeaseControllerTest`: 3 passed
  - *(Retired obsolete `PocTemplateTest` (2) and `FpsTrackerTest` (8) alongside PoC removal.)*
- **Android APK build (`just aa-build`):** `BUILD SUCCESSFUL` — `apps/android/app/build/outputs/apk/debug/app-debug.apk` built cleanly with zero Kotlin compiler warnings.
- **Android Lint spot-check (`:app:lintDebug`):** Zero errors and zero warnings across all files created or modified in Plan `10-03` (applied `Int.toDrawable()` KTX extension in `CarComposeSurfaceHost.kt` and `@SuppressLint("PrivateResource")` on `hosts_allowlist_sample` in `VagcanCarAppService.kt`; pre-existing out-of-scope lint findings in `BleTelemetryService.kt`, `MainActivity.kt`, and generated UniFFI bindings were left untouched per scope boundary).
- **PoC retirement & safety invariants:**
  - `grep -rnE "PocNavigationScreen|PocSurfaceRenderer|FpsTracker" apps/android/app/src/` returned zero matches.
  - Zero hardcoded CAN IDs, DIDs, scalings, or fake/demo telemetry; zero UDS write or fault-clearing controls; zero `TODO`/`FIXME`/stub placeholders in `dev/vagcan/dash/car/`.

## Deviations from Plan

None — plan executed cleanly as written (minor Lint cleanups `CANVAS_ARGB.toDrawable()` and `@SuppressLint("PrivateResource")` on `hosts_allowlist_sample` were applied before committing Task 3).

## Issues Encountered

None.

## User Setup Required

None — verified via `just aa-test` and `just aa-build`; live DHU 2.0 and Pixel 9 Pro / vehicle verification follows in Plan `10-04`.

## Next Phase Readiness

- Wave 4 (`10-04`: full workspace checks + macOS DHU 2.0 & Pixel 9 Pro / real-vehicle hardware checkpoint) can now run directly against the compiled `app-debug.apk` and full Android Auto Compose stack.

## Self-Check: PASSED

- Verified all 14 created files and 2 modified files exist on disk inside `/Users/pavel.smirnov/Source/repos/vcds-android-auto`.
- Verified all 5 retired Phase 6 PoC files are deleted with zero remaining references in `apps/android/app/src/`.
- Verified all 3 task commits (`301215bb`, `99660b1f`, `1b574cd5`) are ancestors of `HEAD` on `feat/android-auto`.
- Verified 59/59 JVM tests pass via `just aa-test` and debug APK builds cleanly via `just aa-build`.
