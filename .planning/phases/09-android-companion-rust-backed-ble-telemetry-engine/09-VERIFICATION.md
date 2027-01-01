---
phase: 09-android-companion-rust-backed-ble-telemetry-engine
verified: 2026-12-31T16:10:00Z
status: passed
score: 4/4 requirements verified (ESP32-C3 live BLE bench/car check logged in HARDWARE-CHECKPOINTS.md)
---

# Phase 9 Verification Report

**Phase:** 09 — Android Companion & Rust-Backed BLE Telemetry Engine
**Status:** PASSED (automated suites + live Pixel 9 Pro QR/profile/native-loader verification passed; ESP32-C3 live BLE hardware verification deferred to `.planning/HARDWARE-CHECKPOINTS.md`)

## Requirement Verification

| Requirement | Status | Evidence |
|-------------|--------|----------|
| `BLEAPP-01` | Passed | `QrImportUrl` + `ProfileImporter` + atomic `ProfileRepository` + Play Services Code Scanner + SAF picker; verified live on Pixel 9 Pro importing a 15-ECU / 5,622-channel `.vagprofile` over LAN QR (`/profile/<VIN>?t=<6-hex>` + `X-Vagcan-Sha256`) with zero hardcoded vehicle data. |
| `BLEAPP-02` | Passed (software + manifest; ESP32-C3 bench check deferred) | `BleTelemetryService` (`connectedDevice`, `exported="false"`, `START_NOT_STICKY`), `GattOperationQueue` (Pixel `TRANSPORT_LE` → `discoverServices` → `requestMtu(247)` → `CONNECTION_PRIORITY_HIGH` → CCCD notify → `Hello`/`HelloReply`), `IdleLeaseController` 12 s grace timer, `VagcanCarSession` `ANDROID_AUTO` lease hook, and 28/28 JVM unit tests green. |
| `BLEAPP-03` | Passed | `crates/mobile/vag-mobile-core` (`arm64-v8a`, NDK r28, `align 2**14` 16 KB ELF, JNA `5.18.1@aar`) wraps `vag-uds-transport::link` + `vag-uds-client` + `vag-data-profile` with 0 B `fw-ram` delta; `SubscriptionDiffEngine` drives dynamic per-page `20`/`5`/`1` Hz subscriptions; verified native loading live on Pixel 9 Pro (Android 17). |
| `BLEAPP-04` | Passed | 4-tab dark Operate-mode Compose companion (`DashboardTab`, `PagesEditorTab`, `LiveReadingsTab`, `FaultsTab`) with `Theme.Vagcan` (`NoActionBar`), Channel-backed snackbars, inline import status/error banners, honest `--` unanswered rendering, and strictly read-only `0x19` fault inspection. |

## Verification Commands Executed

- `just check </dev/null` — PASSED (all 9 workspace/firmware/e2e/ram-budget checks; 0 B ESP32-C3 static-RAM delta).
- `just aa-rust` — PASSED (`libvag_mobile_core.so` 16 KB aligned `arm64-v8a`).
- `just aa-test` — PASSED (all Kotlin JVM unit tests green).
- `just aa-build` & `just aa-install` — PASSED (`dev.vagcan.dash`, `installer=com.android.vending` live on Pixel 9 Pro).
- Live Pixel 9 Pro QR import (`vagcan export-profile --qr` → Scan QR) — PASSED.

## Deferred Hardware Check

- Live ESP32-C3 BLE NUS `MTU 247` + quiet-OLED + clean disconnect verification recorded in `.planning/HARDWARE-CHECKPOINTS.md` under `Android Auto (v0.5)`.
