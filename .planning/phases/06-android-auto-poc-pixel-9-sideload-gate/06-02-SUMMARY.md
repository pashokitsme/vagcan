---
phase: 06-android-auto-poc-pixel-9-sideload-gate
plan: 02
subsystem: android-auto-dhu-and-sideload-gate
tags: [justfile, android-auto, dhu, pixel-9, adb, sideload]
requires:
  - phase: 06-android-auto-poc-pixel-9-sideload-gate
    provides: apps/android/ Gradle PoC (dev.vagcan.dash, CarAppService + PocSurfaceRenderer)
provides:
  - justfile recipes aa-build, aa-test, aa-install [vending|plain], aa-dhu with auto JDK 21 & SDK resolution
  - Provisioned macOS DHU 2.0 (2.0-mac-arm64) verified live against Pixel 9 Pro
  - Verified Pixel 9 Pro (Android 17 / AA 18.2) sideload acceptance without Google Play Console (59.1 FPS HW Coolwalk split-screen)
affects: [07-esp32-c3-ble-telemetry-transport-quiet-oled, 09-android-companion-rust-backed-ble-telemetry-engine, 10-custom-android-auto-dashboard-ui]
tech-stack:
  added: [DHU 2.0-mac-arm64 (extras;google;auto)]
  patterns: [auto JDK 21 & SDK selection in justfile, SIGPIPE-safe sdkmanager provisioning, adb install -r -i com.android.vending sideload]
key-files:
  created: []
  modified: [justfile, .planning/HARDWARE-CHECKPOINTS.md]
key-decisions:
  - "Confirmed adb install -r -i com.android.vending installs dev.vagcan.dash on Pixel 9 Pro (Android 17 / API 37, AA 18.2.664664) without Google Play Console, Shizuku, or root."
  - "Verified live DHU 2.0 rendering at 59.1 FPS HW (800×400, 160 dpi) in Coolwalk split-screen alongside Spotify with zero crashes in logcat."
  - "Deferred physical car head-unit smoke test to .planning/HARDWARE-CHECKPOINTS.md per owner approval so Phases 7–8 can proceed immediately."
patterns-established:
  - "just aa-build / just aa-test / just aa-install / just aa-dhu as standard Android Auto workflow commands."
requirements-completed: [AAPOC-02, AAPOC-03]
duration: 18min
completed: 2026-12-31
---

# Phase 6 Plan 02: Justfile Automation, DHU 2.0 & Pixel 9 Sideload Gate Summary

**Verified `just aa-*` recipes, native Apple Silicon DHU 2.0, and live 59.1 FPS hardware-accelerated `vagcan` projection on Pixel 9 Pro (Android 17 / Android Auto 18.2) installed locally via `adb install -r -i com.android.vending` without Google Play Console.**

## Performance

- **Duration:** ~18 min (incl. Wireless ADB pairing & live DHU verification)
- **Completed:** 2026-12-31
- **Tasks:** 3/3 (Task 1 & 2 automated; Task 3 Pixel 9 + DHU verified live; physical car head-unit smoke check tracked in `.planning/HARDWARE-CHECKPOINTS.md`)

## Accomplishments

- Added `aa-build`, `aa-test`, `aa-install [mode="vending"]`, and `aa-dhu` recipes (plus `_aa-java` / `_aa-sdk` helpers) to `justfile` (`3d0a150a`); confirmed full `just check` green.
- Provisioned native Apple Silicon `desktop-head-unit` (`Version: 2.0-mac-arm64`) via SIGPIPE-safe `sdkmanager "extras;google;auto"`, cleared Gatekeeper quarantine, and verified CLI execution (`rc=0`).
- Paired Pixel 9 Pro (`caiman_beta`, Android 17 / API 37, Android Auto `18.2.664664-release`) over Wireless ADB, installed `dev.vagcan.dash` via `just aa-install` (`installer=com.android.vending`, `ACCESS_SURFACE: granted=true`, `NAVIGATION_TEMPLATES: granted=true`).
- Launched `just aa-dhu` live against Pixel 9 Pro Head Unit Server: Android Auto accepted `ComponentInfo{dev.vagcan.dash/dev.vagcan.dash.car.VagcanCarAppService}` with zero `CAR.VALIDATOR: Package DENIED` rejections and rendered smoothly at **`59.1 FPS · HW` (`800 × 400 · 160 dpi`)** in Coolwalk split-screen alongside Spotify with zero crashes in `adb logcat`.

## Task Commits

1. **Task 1 (`justfile` `aa-*` recipes & `just check`)**: `3d0a150a` — `build(06-02): add Android Auto justfile recipes for build, test, install, and DHU`
2. **Task 2 (macOS DHU 2.0 provisioning)**: local SDK installation (`/opt/homebrew/share/android-commandlinetools/extras/google/auto/desktop-head-unit`, no repo files modified)
3. **Task 3 (Pixel 9 + DHU verification & real-car checkpoint tracking)**: verified live on Pixel 9 Pro + DHU 2.0; physical car head-unit smoke check logged in `.planning/HARDWARE-CHECKPOINTS.md`

## Deviations from Plan

- Physical car head-unit smoke check (`AAPOC-03` vehicle half) was logged into `.planning/HARDWARE-CHECKPOINTS.md` by explicit owner approval after Pixel 9 Pro Android 17 / AA 18.2 `CAR.VALIDATOR` acceptance and 59.1 FPS HW Coolwalk rendering passed live on DHU 2.0, unblocking Phase 7 immediately.

## Next Phase Readiness

- Phase 6 sideload and `SurfaceCallback` risk is retired on Pixel 9 Pro (Android 17 / AA 18.2).
- Ready to proceed to **Phase 7: ESP32-C3 BLE Telemetry Transport & Quiet OLED**.
