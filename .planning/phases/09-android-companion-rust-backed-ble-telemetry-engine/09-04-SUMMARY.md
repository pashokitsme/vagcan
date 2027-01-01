---
phase: 09-android-companion-rust-backed-ble-telemetry-engine
plan: 04
subsystem: android-ui
tags: [android, kotlin, jetpack-compose, material3, qr-scanner, ble, operate-mode]

requires:
  - phase: 09-03
    provides: BleTelemetryService, TelemetryStore, IdleLeaseController, VagcanApp, and DashboardConfig wiring
provides:
  - 4-tab Material 3 dark Operate-mode Jetpack Compose phone companion app (Status/Connect, Pages & Channels, Live Readings, Read-Only Faults)
  - Live Pixel 9 Pro verification of 16 KB aligned Rust `.so` loading, Play Services QR profile import over LAN HTTP (`/profile/<VIN>?t=<6-hex>` + `X-Vagcan-Sha256`), NoActionBar dark window theme, and inline import feedback
affects: [10-custom-android-auto-dashboard-ui]

tech-stack:
  added: [Theme.Vagcan (android:Theme.Material.NoActionBar)]
  patterns: [Operate-mode dark Compose theme with tabular monospace telemetry typography, Channel-backed non-cancelling snackbar events + inline ActiveProfileCard error banner, compact `/profile/<VIN>?t=<6-hex>` LAN QR transfer with header SHA-256 verification and `X-Vagcan-Client` device logging]

key-files:
  created:
    - apps/android/app/src/main/java/dev/vagcan/dash/ui/theme/Theme.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ui/CompanionViewModel.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ui/CompanionApp.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ui/DashboardTab.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ui/PagesEditorTab.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ui/LiveReadingsTab.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ui/FaultsTab.kt
    - apps/android/app/src/main/res/values/themes.xml
  modified:
    - apps/android/app/src/main/AndroidManifest.xml
    - apps/android/app/src/main/java/dev/vagcan/dash/MainActivity.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/data/QrImportUrl.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/data/ProfileImporter.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/data/QrImportUrlTest.kt
    - crates/cli/vag-cli-diag/src/export_profile.rs
    - crates/cli/vag-cli-diag/src/export_profile/qr.rs
    - crates/cli/vag-cli-diag/src/export_profile/serve.rs

key-decisions:
  - "Prefer RFC 1918 LAN routes first in `export_profile/serve.rs::detect_lan_ipv4()` and exclude RFC 2544 TUN ranges (`198.18.0.0/15`) so VPN/FakeIP default routes never shadow Wi-Fi LAN peers"
  - "Shorten LAN QR URL to `http://<ip>:<port>/profile/<VIN>?t=<6-hex>` and verify SHA-256 internally via the `X-Vagcan-Sha256` response header (shrinking terminal QR from Version 9 to Version 3–4)"
  - "Use `Channel<String>` snackbar events + inline `ActiveProfileCard` status/error banner and `android:Theme.Material.NoActionBar` (`#0B0F14` windowBackground) on `MainActivity`"

requirements-completed: [BLEAPP-01, BLEAPP-02, BLEAPP-03, BLEAPP-04]

duration: 28m
completed: 2026-12-31
---

# Phase 9 Plan 04: Compose Phone Companion UI & Pixel 9 Pro Hardware Checkpoint Summary

**Built the 4-tab Material 3 dark Operate-mode Jetpack Compose phone companion app and verified live APK installation, 16 KB `.so` + JNA native execution, and LAN QR profile transfer end-to-end on Pixel 9 Pro.**

## Performance

- **Completed:** 2026-12-31
- **Tasks:** 2/2 (Task 1 auto implementation + Task 2 live Pixel 9 Pro checkpoint & real-device bugfixes)

## Accomplishments

- **4-Tab Compose Companion (`96718ab4`):**
  - `Theme.kt` (`#0B0F14` canvas, `#131A22` surface, `#38BDF8` accent, tabular monospace `tnum` numerals).
  - `CompanionViewModel.kt` + `CompanionApp.kt` + `MainActivity.kt` (`enableEdgeToEdge()`, Play Services Code Scanner without `CAMERA` permission, SAF `OpenDocument` `.vagprofile` picker, runtime BLE/notification permission flow, `PHONE_UI` lease lifecycle).
  - `DashboardTab.kt` (BLE status/MTU/rate/quiet-OLED card, live Board Picker bottom sheet, Active Profile card + QR/File/URL import + offline profile manager).
  - `PagesEditorTab.kt` (page CRUD, searchable full profile channel catalog picker with zero hardcoded channels, `20`/`5`/`1` Hz cadence + `Numeric`/`Gauge`/`Chart` widget styles, `N / 32 DIDs` cap, slot reorder/remove).
  - `LiveReadingsTab.kt` (active page switcher driving `SubscriptionDiffEngine`, Numeric/Canvas Gauge/Canvas Sparkline cards, honest `--` when unanswered).
  - `FaultsTab.kt` (strictly read-only `0x19 02 08` / `0x19 02 FF` sequential ECU scan + `rustc`-style unwrapped fault cards with zero clear/write controls).
- **Live Pixel 9 Pro Hardware Checkpoint Fixes (`abdcfcf`, `c7d1faf`, `4a73faa`):**
  - Fixed `export_profile/serve.rs::detect_lan_ipv4()` so RFC 1918 LAN interfaces take precedence over VPN/FakeIP TUN default routes (`198.18.0.0/15`), and allowed RFC 6598 (`100.64.0.0/10`) in `QrImportUrl`.
  - Fixed Compose `LaunchedEffect` snackbar cancellation bug (moved to `Channel<String>` flow) and added inline download status + dismissible error banner in `ActiveProfileCard`.
  - Added `res/values/themes.xml` (`Theme.Vagcan` from `android:Theme.Material.NoActionBar`) to eliminate the duplicate system ActionBar above the Compose `TopAppBar`.
  - Shortened QR URL to `http://<ip>:<port>/profile/<VIN>?t=<6-hex>`, moved SHA-256 verification cleanly into `X-Vagcan-Sha256` response header + Rust core, switched terminal QR to `QrCodeEcc::Low`, highlighted URL on TTY, and updated transfer log to `sent <VIN> to <Device> (<IP>)` via `X-Vagcan-Client`.

## Hardware Verification Status

- **Verified live on Pixel 9 Pro (Android 17, API 37):** `just aa-install` (`installer=com.android.vending`), cold launch with zero native loader errors (`libvag_mobile_core.so` + `libjnidispatch.so` 16 KB aligned), `Theme.Vagcan` NoActionBar, live `vagcan export-profile --qr` LAN QR scan & Rust SHA-256 verified offline `.vagprofile` import (`198,825 B` VCDS profile, 15 units, 5,622 channels, 3,540 fault texts, 6 dash pages).
- **Deferred to `.planning/HARDWARE-CHECKPOINTS.md`:** Live ESP32-C3 BLE NUS `MTU 247` + quiet-OLED + clean disconnect test (board not on bench during this check; queued with Phase 10 in-car check).

## Deviations from Plan

- Compacted the LAN QR transfer URL from `/profile.vagprofile?t=<32-hex>&sha256=<64-hex>` to `/profile/<VIN>?t=<6-hex>` with internal `X-Vagcan-Sha256` header verification and `QrCodeEcc::Low` based on live Pixel 9 Pro testing feedback.

---
*Phase: 09-android-companion-rust-backed-ble-telemetry-engine*
*Completed: 2026-12-31*
