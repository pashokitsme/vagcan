---
phase: 10-custom-android-auto-dashboard-ui
plan: 04
subsystem: android-auto-ui
tags: [android-auto, jetpack-compose, dhu, verification, ble, uniffi]

requires:
  - phase: 10-01
    provides: Extended `DashSeed` (`drift_alarms`, `stopwatch`, `setpoint`, `sample_dtcs`), `Priority::Timing` diff engine, lossless `TelemetryStore.readingEvents`, bound fault scan
  - phase: 10-02
    provides: Pure-Kotlin `AlarmEvaluator`, `StopwatchEngine` (ESP32 `boardAtMs`), `CarDashboardController`
  - phase: 10-03
    provides: `CarComposeSurfaceHost` (`VirtualDisplay` + `Presentation` + `ComposeView`), `CarDashboardScreen`, VAG Virtual Cockpit Operate Compose UI
provides:
  - Full combined Rust + Android CI verification (`just aa-rust`, `just aa-test`, `just aa-build`, `TMPDIR=/tmp CARGO_INCREMENTAL=0 just check </dev/null`) with 0 B ESP32-C3 static-RAM delta
  - Live macOS DHU 2.0 + Pixel 9 Pro visual & interaction verification across all 6 telemetry pages, Coolwalk split-screen (`400×400`) and fullscreen (`800×400`), `0–100` stopwatch, visual alarms, and read-only ECU faults
  - Batched BLE RX subscription writes (`applyActiveSubscriptions` single-write coalescing) and `1/5/10/20 Hz` cadence support
affects: [v0.5-milestone-audit, HARDWARE-CHECKPOINTS, README]

tech-stack:
  added: []
  patterns:
    - "Bitmap-cached CarIcon rendering (`IconCompat.createWithBitmap`) to avoid Android Auto Gearhead stale `R.drawable` ID caching across APK updates"
    - "ActionStrip-aligned two-line left header (`stableTopDp`) with zero overlap and zero layout jump on strip auto-hide"
    - "Batched multi-frame BLE RX writes (`Unsubscribe` + `Subscribe`) parsed by ESP32 `link::Reassembler` in 1 GATT round-trip"

key-files:
  created: []
  modified:
    - apps/android/app/src/main/java/dev/vagcan/dash/car/CarDashboardScreen.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/CarPreviewFeed.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/VagcanCarSession.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/ui/CarDashboardRoot.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/ui/CarTelemetryGrid.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/ui/CarStopwatchView.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/ui/CarFaultsView.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ble/BleTelemetryService.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/core/MobileCoreBridge.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/data/DashboardConfig.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ui/PagesEditorTab.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/VagcanApp.kt
    - README.md

key-decisions:
  - "Render ActionStrip vector drawables to cached 64x64 ARGB bitmaps (`IconCompat.createWithBitmap`) so Gearhead never serves shifted icons when `R.drawable.*` IDs change across sideload updates"
  - "Align two-line left-anchored header (`title` over `page · volts`) to `viewport.stableArea.top` so long titles (`IGNITION TIMING ANGLE`) and battery voltage never collide with floating right-side `ActionStrip` controls and never jump on auto-hide"
  - "Focus `ActionStrip` strictly on `Dismiss` (primary) and `Faults` while an alarm is active, hiding page arrows and `0–100`"
  - "Resolve ECU display names cleanly from profile metadata (`name` -> UDS `F197` `component` -> `ECU 0xXXX`) across Android Auto Faults, Phone Faults, and Pages Editor"
  - "Coalesce all `Unsubscribe` + `Subscribe` frames into a single batched BLE RX GATT write on page switches"

patterns-established:
  - "Opt-in profile-driven `CarPreviewFeed` (OFF by default, auto-disables on live BLE, badged `PREVIEW`) for zero-hardcoded-data DHU verification"

requirements-completed: [AAUI-01, AAUI-02, AAUI-03, AAUI-04, AAUI-05]

duration: 95min
completed: 2026-12-31
---

# Phase 10 Plan 04: Combined CI Verification & Live DHU 2.0 Checkpoint Summary

**Full Rust + Android CI verified green (0 B ESP32-C3 static-RAM delta, 61/61 JVM tests, 16 KB ELF alignment, manifest verified) and live Jetpack Compose VAG Virtual Cockpit Operate UI iterated and accepted on macOS DHU 2.0 + Pixel 9 Pro.**

## Performance

- **Duration:** ~95 min (including live interactive DHU 2.0 visual polish loop across fullscreen & Coolwalk split-screen)
- **Completed:** 2026-12-31
- **Tasks:** 2/2 complete (real-vehicle in-car run logged in `.planning/HARDWARE-CHECKPOINTS.md`)

## Verification Evidence

### Automated Rust + Firmware + Android Gate
- `just aa-rust`: `libvag_mobile_core.so` (`arm64-v8a`, `1,297,880 B`) built cleanly; `llvm-objdump -p` confirms all 4 `LOAD` segments `align 2**14` (16 KB Android 15–17 compliant).
- `just aa-test`: `BUILD SUCCESSFUL` — 61/61 JVM unit tests pass (covering `AlarmEvaluator`, `StopwatchEngine`, `CarDashboardController`, `CarDashboardScreen` `ActionStrip` constraints, `SubscriptionDiffEngine`, `UnitSummaryData.displayLabel()`, `formatSignedDrift()`, `snapCadenceHz`).
- `just aa-build`: `app-debug.apk` built cleanly; `unzip -l` confirms `lib/arm64-v8a/libvag_mobile_core.so` + `lib/arm64-v8a/libjnidispatch.so`; `aapt2 dump xmltree` confirms `VagcanCarAppService` (`androidx.car.app.category.NAVIGATION`, `exported=true`) and `BleTelemetryService` (`exported=false`, `connectedDevice`).
- `TMPDIR=/tmp CARGO_INCREMENTAL=0 just check </dev/null`: exited `0` across all 9 recipes (`fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `research-check`, `fw-check`, `fw-ram`, `dead-code`).
- **ESP32-C3 `just fw-ram` static-RAM delta: 0 B**:
  - `dash, ble`: static `138352 B` (ceiling `156000 B`, `17648 B` left), stack `157676 B` (floor `140000 B`, `17676 B` to spare).
  - `dash, no-ble`: static `128804 B` (ceiling `145000 B`, `16196 B` left), stack `189112 B` (floor `168000 B`, `21112 B` to spare).

### Live macOS DHU 2.0 + Pixel 9 Pro Checkpoint (`dhu-approved`)
- Installed via `just aa-install` (`adb install -r -i com.android.vending`, verified `installer=com.android.vending`) on Pixel 9 Pro (Android 17 / AA `18.2.664664-release`) with the user's real 15-ECU / 5,622-channel / 3,540-DTC / 6-page VCDS `.vagprofile` imported offline.
- Verified live on macOS DHU 2.0 across fullscreen (`800×400`) and Coolwalk split-screen (`400×400`) via direct DHU framebuffer screenshots:
  - Centered large tabular numerals (`58–68 sp` fullscreen, `46–48 sp` split-screen), zero clipping, full-width bottom single-tile span (`BOOST` / `TO NEXT`), and centered `SPEC · DRIFT` (`actual − specified`) subline.
  - Two-line left header aligned cleanly beside floating `ActionStrip` pills with zero overlap even on `IGNITION TIMING ANGLE`.
  - Alarm takeover highlights offending tile only (`ALARM`/`HOLD`), focuses `ActionStrip` strictly on `Dismiss` (primary) + `Faults`, and restores `<`/`>`/`0–100`/`Faults` when dismissed.
  - `0–100` stopwatch (`HOLD AT 0` → `READY / GO` → `RUNNING` → `DONE`) and split cards (`0–60`, `0–100`, `Best 0–100`) render cleanly in both fullscreen and split-screen.
  - Strictly read-only flat `ECU Faults` list displays ODX/VCDS descriptions, ECU self-reported `F197` component names (`PDC 4 Kanal`, `Lenks.Modul`, `BCM MQBAB M+`), SAE/VAG codes, and optional mileage/timestamp with zero clear/write controls.
- Preview mode disabled on Pixel 9 Pro (`ACTION_SET_PREVIEW --ez enabled false`) after DHU sign-off so the device displays honest `--` when disconnected.
- Real-vehicle + flashed ESP32-C3 in-car checkpoint recorded in `.planning/HARDWARE-CHECKPOINTS.md`.

## Notable Polish & Fixes Applied During Live DHU Verification
- `f219ddb7`: Satisfied `clippy::needless_bool` in `serve::is_usable_lan_ipv4`.
- `a677b1af`: Added opt-in profile-driven `CarPreviewFeed` (OFF by default), fixed `Back` exit from Faults/Stopwatch + `onBackPressedDispatcher`.
- `705b35c9`: Converted Faults to vertical list, removed duplicate alarm banner, capped card heights, switched `ActionStrip` icons to cached bitmaps (`IconCompat.createWithBitmap`).
- `51fd4bdd`: Wired `DashChannel.setpoint` end-to-end, auto-dismissed alarm takeover on page switch, removed redundant per-tile green status dots.
- `8ef69489`: Removed header clutter (`OLED Quiet`, `Connected`, VIN tail).
- `55f0d0e8`: Flat borderless Faults list without clipping, `UnitSummaryData.displayLabel()` with `F197` `component` fallback, signed `DRIFT` display, `10 Hz` cadence support, and `Stopwatch` `Best 0–100` split-screen fix.
- `72954602`: Centered and enlarged telemetry numerals across all tiles.
- `25ac58d4`: Centered `SPEC · DRIFT` subline beneath hero value and coalesced BLE RX `Unsubscribe`+`Subscribe` frames into a single GATT write (`BleTelemetryService.applyActiveSubscriptions`).
- `d8782a04`, `7bb81e4`, `e89bfbc9`: Two-line `ActionStrip`-aligned left header (`title` over `page · volts`) preventing overlap on long page titles.
- `29ca900`: Alarm-active `ActionStrip` focused exclusively on `Dismiss` (primary) and `Faults`.

---
*Phase: 10-custom-android-auto-dashboard-ui*
*Completed: 2026-12-31*
