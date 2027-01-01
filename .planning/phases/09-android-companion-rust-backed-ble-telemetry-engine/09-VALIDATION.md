---
phase: 9
slug: android-companion-rust-backed-ble-telemetry-engine
status: draft
nyquist_compliant: true
wave_0_complete: false
created: 2026-12-31
---

# Phase 9 — Validation Strategy

> Per-phase validation contract for feedback sampling during execution.

---

## Test Infrastructure

| Property | Value |
|----------|-------|
| **Framework** | Rust `cargo test` (`just check`) + Android Gradle JUnit `4.13.2` / `kotlinx-coroutines-test:1.10.2` (`just aa-test`) |
| **Config file** | `Cargo.toml` (workspace), `apps/android/app/build.gradle.kts`, `justfile` |
| **Quick run command** | `cargo test -p vag-mobile-core && just aa-test` |
| **Full suite command** | `just aa-rust && just aa-test && just aa-build && just check </dev/null` |
| **Estimated runtime** | ~15–40 seconds incremental (`cargo test -p vag-mobile-core` + `just aa-test`); ~90–150 seconds full (`just aa-build` + `just check`) |

---

## Sampling Rate

- **After every task commit:** Run the task's `<verify><automated>` command (`cargo test -p vag-uds-client && cargo test -p vag-mobile-core`, `just aa-rust && just aa-test && just aa-build`, or `just aa-test`).
- **After every plan wave:**
  - Wave 1 (`09-01`): `just check </dev/null` (0 B `fw-ram` delta) + `just aa-rust && just aa-test && just aa-build` + 16 KB ELF alignment check.
  - Wave 2 (`09-02`): `just aa-test && just aa-build`.
  - Wave 3 (`09-03`): `just aa-test && just aa-build`.
  - Wave 4 (`09-04`): `just aa-test && just aa-build && just check </dev/null` + Pixel 9 Pro (+ ESP32-C3) hardware checkpoint.
- **Before `/gsd-verify-work`:** Full `just aa-rust && just aa-test && just aa-build && just check </dev/null` must be 100% green AND Pixel 9 Pro hardware checkpoint approved.
- **Max feedback latency:** < 45 seconds per task test run; < 150 seconds for full combined Rust + Android verification.

---

## Per-Task Verification Map

| Task ID | Plan | Wave | Requirement | Threat Ref | Secure Behavior | Test Type | Automated Command | File Exists | Status |
|---------|------|------|-------------|------------|-----------------|-----------|-------------------|-------------|--------|
| 09-01-01 | 09-01 | 1 | BLEAPP-03 | T-09-01, T-09-02, T-09-03 | `vag-uds-client` pure `no_std` PDU helpers (`parse_rdbi_pdu`, `parse_dtc_by_status_mask_pdu`) with 0 B `fw-ram` delta; `crates/mobile/vag-mobile-core` enforces read-only UDS allowlist (`0x10`/`0x19`/`0x22`/`0x3E`, blocks `0x10 0x02` & `> 64 B`), reassembles multi-frame coalesced BLE notifications, verifies `.vagprofile` SHA-256 + `schema_version = 1` + bounded inflate, exposes `DashSeedChannel.response_id`, decodes multi-field Linear/Enum/Anchor readings (with `dash.channels` fallback) and ODX/VCDS DTCs (raw hex on unknown) | unit + full workspace CI | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && cargo test -p vag-uds-client && cargo test -p vag-mobile-core && just check </dev/null` | ❌ W0 (`crates/mobile/vag-mobile-core/`) | ⬜ pending |
| 09-01-02 | 09-01 | 1 | BLEAPP-03 | T-09-SC-01 | `just aa-rust` provisions NDK r28 (`ndk;28.2.13676358`) & `cargo-ndk 4.1.2`, compiles 16 KB ELF-aligned `arm64-v8a/libvag_mobile_core.so`, generates Kotlin UniFFI bindings, and Gradle builds APK with `jna:5.18.1@aar`, Compose BOM `2025.05.01`, `kotlinx-serialization-json:1.8.1`, `play-services-code-scanner:16.1.0`, and `useLegacyPackaging = false` | build + ELF alignment smoke | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-rust && just aa-test && just aa-build && dump="$(llvm-objdump -p apps/android/app/src/main/jniLibs/arm64-v8a/libvag_mobile_core.so)" && echo "$dump" \| awk '/LOAD/ { found++; if ($0 !~ /align 2\*\*(1[4-9]\|[2-9][0-9])/) bad++ } END { if (found == 0 \|\| bad > 0) exit 1 }' && apk_list="$(unzip -l apps/android/app/build/outputs/apk/debug/app-debug.apk)" && grep -q 'lib/arm64-v8a/libvag_mobile_core.so' <<<"$apk_list" && grep -q 'lib/arm64-v8a/libjnidispatch.so' <<<"$apk_list" && test -f apps/android/app/src/generated/uniffi/kotlin/dev/vagcan/mobile/vag_mobile_core.kt` | ✅ existing `justfile` + W0 `aa-rust` | ⬜ pending |
| 09-02-01 | 09-02 | 2 | BLEAPP-01, BLEAPP-03 | T-09-04, T-09-SC-02 | `NativeMobileCore` wraps Rust UniFFI with zero Kotlin protocol duplication; `QrImportUrl` rejects non-LAN IPs, hostnames, bad paths, duplicate/invalid params, and redacts `?t=`; `ProfileImporter` enforces `instanceFollowRedirects = false` and 16 MiB cap; `ProfileRepository` validates via Rust before atomic `filesDir/profiles/` write with VIN sanitization | unit (JVM) | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-test` | ❌ W0 (`QrImportUrlTest`) | ⬜ pending |
| 09-02-02 | 09-02 | 2 | BLEAPP-03, BLEAPP-04 | T-09-05, T-09-SC-02 | Shared `@Serializable DashboardConfig` seeds from `CarProfile.dash` (using `DashSeedChannel.responseId`, or clean data-driven starter page) and round-trips JSON atomically under `filesDir/dashboards/<vin>.json`; `SubscriptionDiffEngine` deduplicates DIDs to fastest cadence (`20`/`5`/`1` Hz), caps at `MAX_SUBSCRIPTIONS = 32` & `MIN_PERIOD_MS = 20`, and emits minimal unsub/sub diffs | unit (JVM) + APK build | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-test && just aa-build` | ❌ W0 (`DashboardConfigTest`, `SubscriptionDiffEngineTest`) | ⬜ pending |
| 09-03-01 | 09-03 | 3 | BLEAPP-02 | T-09-07 | `GattOperationQueue` enforces strictly 1 GATT op in flight with 5 s virtual-time timeout and `failAll` abort; `IdleLeaseController` ref-counts `PHONE_UI` + `ANDROID_AUTO` with cancellable 12 s grace timer and immediate `forceDisconnectNow()`; `TelemetryStore` exposes immutable `StateFlow` without invented values | unit (JVM) | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-test` | ❌ W0 (`GattOperationQueueTest`, `IdleLeaseControllerTest`) | ⬜ pending |
| 09-03-02 | 09-03 | 3 | BLEAPP-02, BLEAPP-03 | T-09-06, T-09-07, T-09-SC-03 | `BleTelemetryService` (`connectedDevice`, `exported="false"`, `START_NOT_STICKY`) guards runtime `BLUETOOTH_CONNECT`, uses dual OR'd `ScanFilter`s (`NUS_SERVICE` OR `"vagcan-dash"`), API 33+ vs 29–32 callback guards, Pixel MTU/priority/`Hello` init, `<= min(mtu-3, 180)` chunking, Rust `BleLinkReassembler` coalesced dispatch, dynamic quiet-OLED subscriptions, sequential read-only `0x19` DTC scan, clean 12 s idle teardown, `VagcanApp`, and `VagcanCarSession` `ANDROID_AUTO` lease hook | unit (JVM) + APK build | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-test && just aa-build` | ✅ existing `justfile` | ⬜ pending |
| 09-04-01 | 09-04 | 4 | BLEAPP-01, BLEAPP-02, BLEAPP-03, BLEAPP-04 | T-09-08, T-09-09, T-09-10 | 4-tab Material 3 Dark Operate-Mode Compose UI (`DashboardTab`, `PagesEditorTab`, `LiveReadingsTab`, `FaultsTab`) compiles cleanly with zero hardcoded vehicle data, honest `--` unanswered states, Play Services Code Scanner QR / SAF / Manual URL import (redacted errors), and zero UDS write/clear buttons | unit (JVM) + APK build + full Rust CI | `cd /Users/pavel.smirnov/Source/repos/vcds-android-auto && just aa-test && just aa-build && just check </dev/null` | ✅ existing `justfile` | ⬜ pending |
| 09-04-02 | 09-04 | 4 | BLEAPP-01, BLEAPP-02, BLEAPP-03, BLEAPP-04 | T-09-SC-04 | Hardware verification on Pixel 9 Pro (+ ESP32-C3): `just aa-install`, 16 KB native `.so` load with zero crash, live `vagcan export-profile --qr` -> QR scan -> offline persistence + page editor + BLE MTU 247 connect + quiet-OLED activation + live readings + read-only faults + clean disconnect restoring normal OLED & advertising | manual-only (hardware checkpoint) | `just aa-install` + physical Pixel 9 Pro (+ ESP32-C3) | Hardware gate | ⬜ pending |

*Status: ⬜ pending · ✅ green · ❌ red · ⚠️ flaky*

---

## Wave 0 Requirements

- [ ] Provision `ndk;28.2.13676358` and `cargo-ndk 4.1.2` (automated inside `just _aa-ndk` / `just aa-rust` in Plan `09-01` Task 2)
- [ ] Create `crates/mobile/vag-mobile-core/` with host unit tests (Plan `09-01` Task 1, TDD tracer)
- [ ] Create `QrImportUrlTest.kt` under `apps/android/app/src/test/java/dev/vagcan/dash/data/` (Plan `09-02` Task 1, TDD)
- [ ] Create `DashboardConfigTest.kt` and `SubscriptionDiffEngineTest.kt` under `apps/android/app/src/test/java/dev/vagcan/dash/` (Plan `09-02` Task 2, TDD)
- [ ] Create `GattOperationQueueTest.kt` and `IdleLeaseControllerTest.kt` under `apps/android/app/src/test/java/dev/vagcan/dash/ble/` (Plan `09-03` Task 1, TDD)

*(Existing Rust `just check` harness and Android `just aa-test` / `just aa-build` / `just aa-install` recipes with `FpsTrackerTest` and `PocTemplateTest` are already operational.)*

---

## Manual-Only Verifications

| Behavior | Requirement | Why Manual | Test Instructions |
|----------|-------------|------------|-------------------|
| Pixel 9 Pro 16 KB native `.so` + JNA load, Play Services QR scan from `vagcan export-profile --qr`, offline persistence, and Compose UI usability | BLEAPP-01, BLEAPP-03, BLEAPP-04 | Requires real Android 15–17 16 KB kernel, Google Play Services Barcode UI module, and physical camera scan of terminal QR. | Run `just aa-install`, launch `vagcan` on Pixel 9 Pro, run `just vagcan export-profile --qr` on Mac, scan QR via **Scan QR** button, verify VIN/ECU/channel/DTC summary, force-close & relaunch offline, edit pages/channels in **Pages** tab. |
| Live ESP32-C3 BLE NUS connect (`MTU >= 247`, `CONNECTION_PRIORITY_HIGH`, `HelloReply`), Phase 7 quiet-OLED transition (`BLE HOST`), coalesced live readings, read-only `0x19` faults, and 12 s idle disconnect restoring OLED + advertising | BLEAPP-02, BLEAPP-03, BLEAPP-04 | Requires real ESP32-C3 BLE radio peripheral + Pixel 9 Pro BLE stack (`BluetoothGatt` / `connectedDevice` FGS). | Connect via **Status** tab / **Select Board**, confirm `MTU >= 247` + `HelloReply` + `BLE HOST` on ESP32-C3 OLED, inspect **Live** tab + page switch + **Faults** tab, then background/close app and wait ~15 s (or tap Disconnect) to confirm ESP32-C3 restores normal OLED pages and resumes advertising. |

---

## Validation Sign-Off

- [x] All tasks have `<automated>` verify or Wave 0 dependencies (Task `09-04-02` is an explicit blocking hardware checkpoint)
- [x] Sampling continuity: no 3 consecutive tasks without automated verify
- [x] Wave 0 covers all MISSING references
- [x] No watch-mode flags
- [x] Feedback latency < 150s
- [x] `nyquist_compliant: true` set in frontmatter

**Approval:** pending execution
