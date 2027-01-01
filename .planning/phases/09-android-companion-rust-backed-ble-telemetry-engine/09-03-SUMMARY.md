---
phase: 09-android-companion-rust-backed-ble-telemetry-engine
plan: 03
subsystem: android-ble-telemetry-engine
tags: [kotlin, android, ble, nus, foreground-service, coroutines, android-auto, junit]
status: complete
requires:
  - phase: 09-android-companion-rust-backed-ble-telemetry-engine
    plan: 02
    provides: "MobileCoreBridge/NativeMobileCore, ProfileRepository, DashboardConfigRepository, and SubscriptionDiffEngine"
provides:
  - "BleConstants matching vag-dash-ble and vag-dash-fw NUS UUIDs, WRITE_CHUNK_MAX=180, REQUESTED_MTU=247, and timing/DTC masks"
  - "GattOperationQueue pure-Kotlin coroutine serializer enforcing 1 GATT op in flight with 5 s timeout and disconnect failAll"
  - "IdleLeaseController reference-counting PHONE_UI and ANDROID_AUTO leases with cancellable 12-second grace disconnect timer"
  - "TelemetryStore process-wide StateFlow holding BLE status, MTU, HelloReply, live readings (-- when absent), 60-sample history, 1 s rate window, discovered boards, and fault scans"
  - "Non-exported connectedDevice BleTelemetryService with dual OR'd NUS/vagcan-dash scan filters, saved MAC reconnect, Pixel 9 MTU/priority/CCCD/Hello init, API 33+ vs 29-32 notification guard, Rust BleLinkReassembler coalesced dispatch, dynamic quiet-OLED subscriptions, sequential read-only 0x19 DTC scan, and clean teardown"
  - "VagcanApp singleton, API 29-37 AndroidManifest.xml permissions/service config, and VagcanCarSession ANDROID_AUTO lease hook"
affects: [09-04, 10-android-auto-dashboard]
tech-stack:
  added: []
  patterns:
    - "Single-op-in-flight GattOperationQueue paired with PendingGattOp callback matching to prevent unsolicited Android 14+ onMtuChanged interference"
    - "Unbounded FIFO Channel draining NUS_TX notifications off Binder callback threads into Rust BleLinkReassembler"
    - "Reference-counted ClientSource (PHONE_UI / ANDROID_AUTO) leases + BIND_AUTO_CREATE Android Auto binding with guarded connectedDevice FGS startup"
key-files:
  created:
    - apps/android/app/src/main/java/dev/vagcan/dash/ble/BleConstants.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ble/GattOperationQueue.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ble/IdleLeaseController.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ble/TelemetryStore.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ble/BleTelemetryService.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/VagcanApp.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/ble/GattOperationQueueTest.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/ble/IdleLeaseControllerTest.kt
  modified:
    - apps/android/app/src/main/AndroidManifest.xml
    - apps/android/app/src/main/java/dev/vagcan/dash/car/VagcanCarSession.kt
key-decisions:
  - "Caught TimeoutCancellationException explicitly before CancellationException in GattOperationQueue.enqueue so GATT timeouts return Result.failure without cancelling the caller's coroutine scope while preserving real coroutine cancellation"
  - "Tracked active PendingGattOp alongside GattOperationQueue so unsolicited Android 14+ onMtuChanged callbacks cannot prematurely complete an in-flight discoverServices or writeDescriptor call"
  - "Routed NUS_TX notifications through an unbounded FIFO coroutine Channel into Rust BleLinkReassembler so Android's BLE Binder thread returns immediately and coalesced multi-frame ordering stays deterministic"
  - "Bound BleTelemetryService with BIND_AUTO_CREATE from VagcanCarSession alongside ClientSource.ANDROID_AUTO lease acquisition to stay resilient against Android 14-17 background FGS restrictions"
patterns-established:
  - "All BLE writes chunk to min(negotiatedMtu - 3, 180) bytes with WRITE_TYPE_DEFAULT using API 33+ vs 29-32 compat branches"
  - "All unexpected disconnects close BluetoothGatt immediately to prevent Android status=133 client leaks and clear stale SubscriptionDiffEngine entries"
  - "All UDS fault queries run strictly sequentially via MobileCoreBridge.encodeReadDtcPdu + encodeRequest with >= 120 ms inter-ECU pacing and zero write/clear services"
requirements-completed: [BLEAPP-02, BLEAPP-03]
duration: 6m 5s
completed: 2026-12-31
actuals:
  tokens: 26370
  tasks: 2
  commits: 2
  plan_head_before: 7db7ba0e4fdc24dd991d311969f0e22d1b747736
  plan_head_after: a47aff5c3cee6fcd32fb3aade372dd2a6be5eeda
---

# Phase 9 Plan 03: BLE NUS Telemetry Service, GATT Queue, Idle Lease Controller & Android Auto Hook Summary

**Serialized `GattOperationQueue`, 12-second `IdleLeaseController`, `TelemetryStore`, guarded `connectedDevice` `BleTelemetryService` with Rust `BleLinkReassembler` dispatch and sequential read-only `0x19` DTC scanning, `VagcanApp`, API 29–37 `AndroidManifest.xml`, and `VagcanCarSession` `ANDROID_AUTO` lease hooks passing 7 JVM test suites (28 tests) and clean debug APK + `aapt2` manifest verification**

## Performance

- **Duration:** 6m 5s (`2026-12-31T15:03:54Z` → `2026-12-31T15:09:59Z`)
- **Tasks:** 2/2 completed
- **Files created/modified:** 8 files created, 2 files modified

## Accomplishments

- Added `BleConstants` matching `vag-dash-ble` and `vag-dash-fw` verbatim (`NUS_SERVICE`, `NUS_RX`, `NUS_TX`, `CCCD_UUID`, `BOARD_NAME = "vagcan-dash"`, `WRITE_CHUNK_MAX = 180`, `REQUESTED_MTU = 247`, `IDLE_GRACE_MS = 12_000L`, `HELLO_TIMEOUT_MS = 5_000L`, `DTC_REQUEST_TIMEOUT_MS = 3_000L`, `DTC_PACE_MS = 120L`).
- Built pure-Kotlin `GattOperationQueue` (`Mutex` + `CompletableDeferred<Int>` + `withTimeout`), `IdleLeaseController` (`PHONE_UI` / `ANDROID_AUTO` ref-count + cancellable 12 s grace timer + `forceDisconnectNow()`), and `TelemetryStore` (`StateFlow<TelemetryState>` with bounded 60-sample sparkline history, 1 s rolling `readingsPerSecond` window, `--` absence semantics, discovered board list, and per-ECU `FaultScanState`).
- Implemented non-exported `connectedDevice` `BleTelemetryService` (`START_NOT_STICKY`) with runtime `BLUETOOTH_CONNECT` pre-checks and `SecurityException`/`ForegroundServiceStartNotAllowedException` handling, dual OR'd `ScanFilter`s (`NUS_SERVICE` OR `"vagcan-dash"`), saved-MAC auto-reconnect (`vagcan_ble_prefs`), serialized Pixel 9 GATT init (`TRANSPORT_LE` → `discoverServices` → `requestMtu(247)` → `CONNECTION_PRIORITY_HIGH` → CCCD notify → `Hello`/`HelloReply`), API 33+ vs 29–32 `writeDescriptor`/`writeCharacteristic`/`onCharacteristicChanged` guards, FIFO Rust `BleLinkReassembler` dispatch, dynamic quiet-OLED subscriptions via `SubscriptionDiffEngine`, sequential read-only `0x19 0x02` DTC scanning (`>= 120 ms` pacing), exponential backoff reconnect (`2 s → 4 s → 8 s`), and clean `Unsubscribe` + `gatt.disconnect()` + `gatt.close()` teardown.
- Added `VagcanApp` singleton wiring `NativeMobileCore`, `ProfileRepository`, `DashboardConfigRepository`, `ProfileImporter`, `TelemetryStore`, and `IdleLeaseController`; updated `AndroidManifest.xml` for API 29–37 BLE/FGS/INTERNET permissions, `allowBackup="false"`, `networkSecurityConfig`, and `BleTelemetryService`; and wired `VagcanCarSession` to acquire/release `ClientSource.ANDROID_AUTO` and bind `BleTelemetryService` without altering Phase 6 PoC rendering.

## Task Commits

1. **Task 1:** `c8ea06f0` — `feat(09-03): add BLE constants, GATT queue, idle lease controller, and telemetry store`
2. **Task 2:** `a47aff5c` — `feat(09-03): implement connectedDevice BleTelemetryService, VagcanApp, manifest, and AA lease hook`

## Verification Evidence

- `just aa-test`: **BUILD SUCCESSFUL** — 7 test suites, **28 tests passed, 0 failed, 0 skipped**:
  - `GattOperationQueueTest` (4 tests)
  - `IdleLeaseControllerTest` (3 tests)
  - `SubscriptionDiffEngineTest` (3 tests)
  - `QrImportUrlTest` (4 tests)
  - `DashboardConfigTest` (4 tests)
  - `FpsTrackerTest` (8 tests)
  - `PocTemplateTest` (2 tests)
- `just aa-build`: **BUILD SUCCESSFUL** — produced `apps/android/app/build/outputs/apk/debug/app-debug.apk` with 0 errors and 0 warnings.
- `aapt2 dump badging` & `aapt2 dump xmltree` on `app-debug.apk`:
  - `android:name="dev.vagcan.dash.VagcanApp"`, `android:allowBackup=false`, `android:networkSecurityConfig=@0x7f0d0001` (`@xml/network_security_config`)
  - `BleTelemetryService`: `android:exported=false`, `android:foregroundServiceType=0x00000010` (`connectedDevice`)
  - Permissions verified: `INTERNET`, `BLUETOOTH_SCAN` (`usesPermissionFlags='neverForLocation'`), `BLUETOOTH_CONNECT`, legacy API 29–30 `BLUETOOTH`/`BLUETOOTH_ADMIN`/`ACCESS_FINE_LOCATION` (`maxSdkVersion='30'`), `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS`, `uses-feature-not-required: android.hardware.bluetooth_le`.

## Decisions Made

- Caught `TimeoutCancellationException` before `CancellationException` inside `GattOperationQueue.enqueue` so a timed-out GATT callback returns `Result.failure(TimeoutCancellationException)` cleanly without cancelling the enclosing coroutine scope, while genuine cancellation still propagates.
- Guarded `GattOperationQueue.complete(status)` per callback type (`PendingGattOp`) inside `BleTelemetryService` so unsolicited Android 14+ `onMtuChanged` callbacks cannot prematurely resolve another in-flight GATT operation.
- Funneled `NUS_TX` notifications through an unbounded FIFO coroutine `Channel` into Rust `BleLinkReassembler`, keeping Android's BLE Binder callback non-blocking while preserving strict multi-frame byte order.
- Added `BIND_AUTO_CREATE` binding in `VagcanCarSession` alongside `ClientSource.ANDROID_AUTO` lease acquisition so Android Auto sessions can connect cleanly even if background `startForegroundService` is restricted on Android 14–17.

## Deviations from Plan

None - plan executed exactly as written.

## Known Stubs

None.

## Threat Flags

None (all security mitigations `T-09-06`, `T-09-07`, and `T-09-SC-03` implemented and verified via unit tests and compiled APK manifest inspection).

## Next Phase Readiness

- Plan `09-04` (Jetpack Compose 4-tab Phone Companion UI: Dashboard/Connection + Profile Manager, Live Readings, Pages & Channels Editor, and Read-Only Faults) can now observe `VagcanApp.telemetryStore`, `VagcanApp.activeProfile`, `VagcanApp.profiles`, and `VagcanApp.dashboardConfig`, acquire/release `ClientSource.PHONE_UI`, and dispatch `BleTelemetryService` actions directly.

## Self-Check: PASSED
