# Phase 9: Android Companion & Rust-Backed BLE Telemetry Engine - Research

**Researched:** 2026-12-31
**Domain:** Rust ↔ Kotlin UniFFI (`cargo-ndk` `arm64-v8a`), Android 14–17 BLE NUS `ForegroundService (connectedDevice)`, Jetpack Compose Material 3 companion UI, and LAN QR `.vagprofile` import
**Confidence:** HIGH

<user_constraints>
## User Constraints (from CONTEXT.md)

### Locked Decisions
### Shared Rust Core (`cargo-ndk` + UniFFI, `BLEAPP-03`)
- **D-01:** Compile a shared Rust library crate for Android (`arm64-v8a` / `aarch64-linux-android`, already installed in `rustup`) via `cargo-ndk` + UniFFI exposing:
  - `vag_uds_transport::link` frame encoding (`Hello`, `Request`, `Subscribe`, `Unsubscribe`) and stateful `Reassembler` decoding (handling multi-frame coalesced BLE notifications from Phase 7's ride-along batcher).
  - `vag_data_profile` `.vagprofile` gzip-JSON decoding, SHA-256 integrity verification, schema version checking, raw UDS measurement scaling (`decode_reading`), and ODX-scoped DTC fault decoding (`decode_dtcs` using `vag-uds-client` + `vag-data-profile`).
  - Keep `just check` (Rust workspace) and `just fw-ram` completely green with 0 B firmware RAM delta; add reproducible `just` recipes (`just aa-rust`, `just aa-build`, `just aa-test`) that auto-provision/locate Android NDK and `cargo-ndk` cleanly under JDK 21.

### Profile Import & Offline Storage (`BLEAPP-01`)
- **D-02:** Support three import paths in the Pixel 9 companion app:
  1. **System QR scanner** via `com.google.android.gms:play-services-code-scanner` (no `CAMERA` permission needed on Pixel 9, lightweight APK) scanning `vagcan export-profile --qr` URLs (`http://<lan-ip>:<port>/profile.vagprofile?t=<token>&sha256=<digest>`).
  2. **System file picker** (Android Storage Access Framework `ACTION_OPEN_DOCUMENT`) for local `.vagprofile` files.
  3. **Manual URL input** fallback for quick LAN debugging.
  Verify SHA-256 digest and `schema_version = 1` via the Rust core before persisting offline in app-private storage (`filesDir/profiles/`). Allow cleartext HTTP only as needed for LAN profile import (`network_security_config.xml`). Zero car-specific data hardcoded anywhere in Kotlin or Rust.

### BLE NUS Engine & ForegroundService Lifecycle (`BLEAPP-02`)
- **D-03:** Implement a `ForegroundService` (`foregroundServiceType="connectedDevice"`) managing the ESP32-C3 BLE NUS link (`6e400001-b5a3-f393-e0a9-e50e24dcca9e`, `RX ...0002`, `TX ...0003`):
  - **Discovery & device selection:** Auto-scan filtering by NUS service UUID / device name `vagcan-dash`, persist the last selected board MAC address for fast auto-reconnect, plus a manual device picker screen for switching between boards.
  - **Pixel 9 init sequence:** `connectGatt(..., TRANSPORT_LE)` → `discoverServices()` → `requestMtu(247)` (await `onMtuChanged`) → `requestConnectionPriority(CONNECTION_PRIORITY_HIGH)` → enable CCCD `NOTIFY` on `NUS_TX` → framed `Hello` / `HelloReply` handshake.
  - **Dynamic subscriptions:** Subscribe only to the active page's channels at their configured cadences (`20` / `5` / `1` Hz), automatically engaging ESP32-C3's Phase 7 quiet-OLED mode, and cleanly `Unsubscribe` removed channels on page switch.
  - **Lifecycle & clean release:** Start automatically when Android Auto opens OR when the user taps Connect on the phone; auto-disconnect cleanly ~10–15 seconds after both Android Auto and the phone companion UI are inactive so the ESP32-C3 resumes advertising and restores normal OLED pages.

### Companion Phone UI & Shared Page Model (`BLEAPP-04`)
- **D-04:** Build the phone companion UI in **100% Kotlin + Jetpack Compose** (Material 3 dark Operate-mode theme, zero Android Studio dependency, built via Gradle CLI):
  - **Dashboard / Connection tab:** BLE connection status (device, MTU, `HelloReply` version/`plan_id`, packet/reading stats), active car profile summary (VIN, source ODIS/VCDS, ECU/channel/DTC counts), Connect/Disconnect & device picker, and Profile Manager (QR scan, file import, URL import, switch/delete profiles).
  - **Pages & Channel Editor:** Seed initial pages from the imported profile's `dash.toml` pages/alarms when present (or clean starter pages if absent). Allow creating/editing pages right on the phone: pick any channel from the imported profile's full resolved catalog (searchable by unit/name/DID), choose per-channel cadence (`20 Hz` / `5 Hz` / `1 Hz`) and display style (`Numeric` / `Gauge` / `Chart`), and reorder/remove slots. Persist the page config locally in a shared data model that **both** the phone Live tab and Phase 10's Android Auto Compose dashboard consume directly.
  - **Live Readings tab:** Show live decoded telemetry for the selected page directly on the phone (displaying `--` when unanswered — never invented values) using the same dynamic BLE subscriptions.
  - **Read-Only Faults tab:** Request DTCs (`0x19 02 FF` / `0x19 02 08`) across identified profile ECUs via guarded BLE `Request`/`Answer` frames and display decoded fault codes/descriptions from the imported profile — strictly read-only, zero fault-clearing or write controls.

### Safety & Workspace Isolation
- **D-05:** Strictly read-only UDS requests (`0x22`, `0x19`, `0x10`, `0x3E` — never write/clear services), zero hardcoded car data, `just check` green, `just fw-ram` 0 B delta, and work strictly in the `/Users/pavel.smirnov/Source/repos/vcds-android-auto` (`feat/android-auto`) worktree.

### the agent's Discretion
- Exact Rust mobile bridge crate path (e.g. `crates/mobile/vag-mobile-core` or `apps/android/rust-core`, either in workspace or excluded from default `cargo test --workspace` if cdylib/uniffi flags conflict with host tests — prefer clean host-testable workspace crate so `cargo test` tests the UniFFI API directly on macOS!).
- Exact UniFFI version (`0.28` / `0.29`, proc-macro mode vs UDL — proc-macro mode avoids separate `.udl` drift!) and Kotlin JNA binding generation flow via `just aa-rust`.
- Exact Android NDK version (`ndk;27.x` LTS via `sdkmanager`) and Kotlin/Compose BOM versions compatible with AGP `8.13.2` + Kotlin `2.1.21` + JDK 21.

### Deferred Ideas (OUT OF SCOPE)
- Android Auto custom dashboard rendering (gauges, charts, alarms, stopwatch, faults on `SurfaceCallback`) — Phase 10 (`AAUI-01..05`).
- Bidirectional `dashcfg` OLED settings editor from phone — Future (`FUT-01`).
- Trip CSV/JSONL recording export from phone — Future (`FUT-02`).
</user_constraints>

<phase_requirements>
## Phase Requirements

| ID | Description | Research Support |
|----|-------------|------------------|
| BLEAPP-01 | Android app imports a car profile via built-in QR scanner (LAN HTTP download with schema/checksum validation) or local file picker and stores it offline on Pixel 9 with zero car-specific data hardcoded in app code. | `play-services-code-scanner:16.1.0` (no `CAMERA` perm), SAF `ActivityResultContracts.OpenDocument`, manual URL dialog, strict LAN IPv4 + `/profile.vagprofile?t=<32-hex>&sha256=<64-hex>` parser matching `serve.rs:19,126`, bounded `HttpURLConnection` (no redirects, 16 MiB cap), `network_security_config.xml`, Rust `LoadedProfile::from_bundle_bytes` SHA-256 + `schema_version = 1` validation, atomic write into `filesDir/profiles/`. |
| BLEAPP-02 | `ForegroundService` (`connectedDevice`) manages the ESP32-C3 BLE NUS link (`6e400001-...`), executing the Pixel initialization sequence (`connectGatt(TRANSPORT_LE)` → `discoverServices` → `requestMtu(247)` → `CONNECTION_PRIORITY_HIGH` → CCCD notify), `Hello`/`HelloReply` handshake, auto-reconnect, and clean disconnect when Android Auto exits so the board resumes advertising. | Manifest permissions for API 29–37 (`BLUETOOTH_SCAN` `neverForLocation`, `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS`), runtime `BLUETOOTH_CONNECT` pre-check + `SecurityException`/`ForegroundServiceStartNotAllowedException` guard, dual scan filter (`NUS_SERVICE` OR `"vagcan-dash"`), serialized `GattOperationQueue`, API 33+ vs 29–32 `writeCharacteristic`/`onCharacteristicChanged` split, `WRITE_CHUNK = 180` chunking, ref-counted `ClientSource` leases (`PHONE_UI`, `ANDROID_AUTO`) with 12 s idle grace timer + clean `Unsubscribe` + `gatt.disconnect()` + `gatt.close()`. |
| BLEAPP-03 | Shared Rust core crate compiled for Android (`arm64-v8a`) via `cargo-ndk` + UniFFI wraps `vag-uds-transport::link` framing/reassembly (handling multi-frame coalesced BLE notifications), `vag-uds-client` UDS/DTC helpers, and profile-driven scaling/DTC decoding — exposed to Kotlin with dynamic per-screen subscriptions (20/5/1 Hz) and clean unsubscribe on screen switch. | Workspace member `crates/mobile/vag-mobile-core` (`crate-type = ["cdylib", "rlib"]`, `uniffi = "0.29.5"`, proc-macro `uniffi::setup_scaffolding!()`, optional `bindgen` feature for `uniffi-bindgen` binary), `vag-uds-client` with `default-features = false` (pure `no_std` + `alloc`, zero `vag-data-labels`/`rayon` bloat) + two tiny `pub` PDU parse wrappers (0 B `fw-ram` delta), NDK r28 (`ndk;28.2.13676358`, 16 KB ELF aligned by default) + `cargo-ndk 4.1.2` + `net.java.dev.jna:jna:5.18.1@aar` (16 KB aligned), `SubscriptionDiffEngine` for clean page-switch `Unsubscribe`/`Subscribe` diffing. |
| BLEAPP-04 | Companion phone UI displays BLE/profile status, lets the user import/switch profiles, configure pages/channels, and inspect live readings and fault codes on the phone when not projected. | 100% Kotlin + Jetpack Compose Material 3 dark Operate-mode theme (`compose-bom:2025.05.01`, Kotlin `2.1.21` Compose Compiler plugin, `kotlinx-serialization-json:1.8.1`), 4-tab navigation (Dashboard/Connection, Live Readings, Pages & Channels Editor, Read-Only Faults), shared `DashboardConfig` persisted in `filesDir/dashboards/<vin>.json` seeded from `CarProfile.dash` and consumed by both Phone Live tab and Phase 10 Android Auto Compose UI. |
</phase_requirements>

## Project Constraints (from AGENTS.md / GEMINI.md)

- **Worktree isolation:** All work stays strictly inside `/Users/pavel.smirnov/Source/repos/vcds-android-auto` (`feat/android-auto`). Never modify `/Users/pavel.smirnov/Source/repos/vcds`.
- **Commit conventions:** Conventional Commits (`feat:`, `fix:`, …), impersonal subjects, mandatory `Assisted-By: <Model Name> <noreply@provider>` trailer (never `Co-Authored-By:`).
- **`just` recipes (MANDATORY):** Add new build/check steps as `justfile` recipes (`just aa-rust`, `just aa-build`, `just aa-test`, `just aa-install`). `just check` (`fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `research-check`, `fw-check`, `fw-ram`, `dead-code`) MUST stay green.
- **Formatting & Rust edition:** `rustfmt.toml` (hard tabs, `tab_spaces = 2`, `max_width = 150`, edition `2024`, MSRV `1.85` per `Cargo.toml:80-82`). Run `just fmt` before committing.
- **Crate naming:** Crate directory MUST equal package name (`crates/<family>/<pkg>` per `AGENTS.md:98`, `Cargo.toml:31-32`) → `crates/mobile/vag-mobile-core`.
- **Dead-code gate:** `just dead-code` runs `RUSTFLAGS='--force-warn dead_code' cargo check --workspace` (never `--all-targets`) and fails on any warning under `crates/`. Every helper in `crates/mobile/vag-mobile-core` and any new `pub` helper in `vag-uds-client` must be called or exported cleanly without dead-code warnings.
- **Firmware RAM budget:** `just fw-ram` MUST show **0 B** static-RAM delta (both `ble` and `no-ble`) if `vag-uds-client` exposes thin `pub` PDU parsing helpers (no statics added).
- **Safety (MANDATORY):** Strictly read-only UDS allowlist `0x10`, `0x19`, `0x22`, `0x3E` (`vag-uds-client/src/pdu.rs:16`), never write/clear/coding/flash services; refuse `0x10 0x02` programming session; never add raw `slcan` or blind sweeps over BLE.
- **No car-specific data in code (MANDATORY):** Zero hardcoded DIDs, scalings, unit names, part numbers, or coding bytes in Kotlin or Rust. Everything resolves from the imported `.vagprofile` bundle.
- **ODIS and VCDS independence (MANDATORY):** Profiles are single-source (`SourceKind::Odis` or `SourceKind::Vcds`); unknown DTCs or missing metadata display raw hex/number — never invented descriptions, and unanswered channels display `--`.

## Summary

Phase 9 bridges the Phase 6 Android Auto scaffold (`apps/android/`), Phase 7 ESP32-C3 ride-along BLE NUS firmware (`vag-dash-fw`), and Phase 8 per-car `.vagprofile` export (`vag-data-profile` + `vagcan export-profile --qr`) into a working Pixel 9 companion app and shared Rust telemetry engine.

Three verified technical findings shape the implementation and prevent costly failures on Pixel 9 (Android 17, `arm64-v8a`, 16 KB page-size kernel) and in Rust CI:

1. **16 KB ELF Page Alignment is mandatory on Pixel 9 (Android 15–17):** Both the compiled Rust `libvag_mobile_core.so` and JNA's `libjnidispatch.so` MUST be 16 KB aligned. Pre-5.17 JNA crashes with `SIGSEGV` on 16 KB Android devices. Using **Android NDK r28 (`ndk;28.2.13676358`)** (16 KB ELF alignment by default, verified available in local `sdkmanager`), **`cargo-ndk 4.1.2`**, **`net.java.dev.jna:jna:5.18.1@aar`** (16 KB fixed), and `packaging { jniLibs { useLegacyPackaging = false } }` solves this cleanly.
2. **Rust Workspace + Edition 2024 + `uniffi 0.29.5`:** Placing the bridge at `crates/mobile/vag-mobile-core` as a regular workspace member (`crate-type = ["cdylib", "rlib"]`) with `uniffi = "0.29.5"` (MSRV 1.82 <= workspace 1.85; Rust 2024 `#[unsafe(no_mangle)]` supported since 0.29.2), proc-macro mode (`uniffi::setup_scaffolding!()`), `vag-uds-client` with `default-features = false` (avoiding `vag-data-labels` + `rayon`), and gating the `uniffi-bindgen` binary behind `required-features = ["bindgen"]` keeps `just check` (including `clippy`, `test`, `dead-code`, `no-std`) 100% green while letting macOS `cargo test -p vag-mobile-core` test every UniFFI function natively.
3. **Kotlin 2.1.21 Version Pinning + Android 14–17 BLE Hygiene:** `kotlinx-serialization-json:1.9.0+` requires Kotlin 2.2.0 and will break Kotlin `2.1.21` compilation — pin **`1.8.1`** (requires Kotlin `2.1.20`). Pair with **`compose-bom:2025.05.01`** (`ui:1.8.2`, `material3:1.3.2`), **`activity-compose:1.10.1`**, **`lifecycle-*-compose:2.9.0`**, **`kotlinx-coroutines-android:1.10.2`**, and **`play-services-code-scanner:16.1.0`**. In `BleTelemetryService`, serialize all `BluetoothGatt` operations through a single coroutine queue, handle API 33+ vs 29–32 `writeCharacteristic` and `onCharacteristicChanged` without double-delivery, guard `startForeground(..., FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)` with a runtime `BLUETOOTH_CONNECT` check + exception handling, and manage connection lifetime via reference-counted client leases (`PHONE_UI`, `ANDROID_AUTO`) with a 12-second idle grace timer.

**Primary recommendation:** Build `crates/mobile/vag-mobile-core` (UniFFI `0.29.5` proc-macro library mode + `LoadedProfile` & `BleLinkReassembler` opaque objects + NDK r28 `ndk;28.2.13676358` + `cargo-ndk 4.1.2`), pair with a pure-Kotlin testable `BleTelemetryService` + `GattOperationQueue` + `SubscriptionDiffEngine` + `DashboardConfig` JSON model, and expose the 4-tab Jetpack Compose Material 3 Operate-mode companion UI on Pixel 9.

## Architectural Responsibility Map

| Capability | Primary Tier | Secondary Tier | Rationale |
|------------|-------------|----------------|-----------|
| `.vagprofile` SHA-256 verify, bounded gunzip, JSON schema v1 decode, raw UDS scaling, ODX DTC lookup | Rust Native Core (`crates/mobile/vag-mobile-core`) | `vag-data-profile`, `vag-uds-client` | Single source of truth shared with laptop `vagcan`; zero duplicated bit/byte scaling or DTC decoding in Kotlin. |
| Framed `link` encode (`Hello`, `Request`, `Subscribe`, `Unsubscribe`), read-only allowlist pre-check, multi-frame `Reassembler` | Rust Native Core (`crates/mobile/vag-mobile-core`) | `vag-uds-transport::link`, `vag-uds-client::check_read_only` | Exact byte-for-byte wire compatibility with Phase 7 ride-along batched BLE notifications and board `Guard`. |
| BLE scanning, GATT serialized ops, MTU/priority init, `Hello` handshake, auto-reconnect, quiet-OLED subscription diffing, 12 s idle release | Android `ForegroundService` (`BleTelemetryService`, `connectedDevice`) | `GattOperationQueue`, `SubscriptionDiffEngine`, `IdleLeaseController` | Survives phone screen-off during Android Auto projection; single owner of `BluetoothGatt` prevents concurrent GATT drops. |
| Offline `.vagprofile` persistence & shared `DashboardConfig` (pages/slots/cadences/widgets) | Android App-Private Storage (`filesDir/profiles/`, `filesDir/dashboards/`) | `ProfileRepository`, `DashboardConfigRepository` | Zero external storage permissions; shared JSON model directly consumed by Phone Live tab and Phase 10 Android Auto UI. |
| QR scan, LAN HTTP download, SAF file picker, Manual URL import | Android Companion UI (`MainActivity` + `ProfileImporter`) | `play-services-code-scanner:16.1.0`, `QrImportUrl` validator | Out-of-process Play Services scanner needs no `CAMERA` permission; app-layer LAN IPv4 validation prevents SSRF. |
| Connection/Profile Dashboard, Page/Channel Editor, Live Readings, Read-Only Faults UI | Android Companion UI (Jetpack Compose Material 3) | `CompanionViewModel` (`StateFlow`) | Reactive dark Operate-mode UI observing `TelemetryEngine` state; never touches `BluetoothGatt` directly. |
| Android Auto session lifecycle hook | Android Auto Service (`VagcanCarSession`) | `BleTelemetryService` (`ClientSource.ANDROID_AUTO` lease) | Auto-starts BLE when AA opens and releases lease on AA exit (Phase 10 later renders telemetry on `SurfaceCallback`). |

## Standard Stack

### Core
| Library | Version | Purpose | Why Standard |
|---------|---------|---------|--------------|
| `uniffi` (crates.io) | `0.29.5` [VERIFIED: crates.io] | Rust ↔ Kotlin FFI scaffolding & bindgen | Mozilla official FFI generator; MSRV 1.82 <= workspace 1.85; Rust 2024 `#[unsafe(no_mangle)]` fixed in 0.29.2 [CITED: github.com/mozilla/uniffi-rs]; proc-macro mode avoids `.udl` drift. |
| `cargo-ndk` (crates.io CLI) | `4.1.2` [VERIFIED: crates.io] | Cross-compile `arm64-v8a` `.so` into `jniLibs/` | Standard Rust Android NDK wrapper; auto-wires clang/linker for `--platform 29` (`minSdk`) and outputs `jniLibs/arm64-v8a/libvag_mobile_core.so`. |
| Android NDK (`sdkmanager`) | `ndk;28.2.13676358` (r28 LTS) [VERIFIED: local `sdkmanager --list`] | Android C/linker toolchain for `aarch64-linux-android` | NDK r28 enables 16 KB ELF page alignment by default (mandatory for Pixel 9 Android 15–17) [CITED: developer.android.com]. |
| `net.java.dev.jna:jna` | `5.18.1@aar` [VERIFIED: Maven Central] | Native `.so` dispatch runtime required by UniFFI Kotlin bindings | UniFFI requires JNA >= 5.12.0; JNA >= 5.17.0 fixes 16 KB page-size `SIGSEGV` in `libjnidispatch.so` on Android 15+ [CITED: github.com/java-native-access/jna]. |
| `org.jetbrains.kotlin.plugin.compose` | `2.1.21` [VERIFIED: Gradle Plugin Portal] | Kotlin 2.1 Compose Compiler Gradle plugin | Required by Kotlin 2.x (replaces legacy `kotlinCompilerExtensionVersion`); matches existing Kotlin `2.1.21` (`apps/android/build.gradle.kts:3`). |
| `androidx.compose:compose-bom` | `2025.05.01` (`ui:1.8.2`, `material3:1.3.2`, `material-icons-extended:1.7.8`) [VERIFIED: Google Maven] | Jetpack Compose UI & Material 3 | Verified Kotlin `2.1.x` & `compileSdk 36` compatible (`androidx.core:1.12.0+` floor). |
| `com.google.android.gms:play-services-code-scanner` | `16.1.0` [VERIFIED: Google Maven] | System QR code scanner (locked by D-02) | Runs in Google Play Services — zero `CAMERA` permission, tiny APK overhead, supports `.enableAutoZoom()` since `16.1.0` [CITED: developers.google.com/ml-kit]. |

### Supporting
| Library | Version | Purpose | When to Use |
|---------|---------|---------|-------------|
| `androidx.activity:activity-compose` | `1.10.1` [VERIFIED: Google Maven] | `ComponentActivity.setContent`, `rememberLauncherForActivityResult` | Hosts Compose root + SAF `OpenDocument` + runtime BLE permission launchers. |
| `androidx.lifecycle:lifecycle-runtime-compose` | `2.9.0` [VERIFIED: Google Maven] | `collectAsStateWithLifecycle()` | Lifecycle-aware `StateFlow` collection in Compose tabs. |
| `androidx.lifecycle:lifecycle-viewmodel-compose` | `2.9.0` [VERIFIED: Google Maven] | `viewModel()` helper | Holds phone UI state across configuration changes. |
| `androidx.core:core-ktx` | `1.16.0` [VERIFIED: Google Maven] | `ContextCompat`, `NotificationCompat`, `ServiceCompat` | Clean compat wrappers for `startForeground` API 29–37 and notifications. |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.10.2` [VERIFIED: Maven Central] | Coroutines + `StateFlow` + `Dispatchers.IO`/`Main` | Powers `GattOperationQueue`, BLE reconnect loops, HTTP download, and idle grace timer. |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` | `1.8.1` + plugin `2.1.21` [VERIFIED: Maven Central] | Type-safe JSON persistence for `DashboardConfig` & app prefs | Pure JVM + Android compatible (unlike `org.json` which is stubbed in Android unit tests!); `1.8.1` pins `kotlin-stdlib:2.1.20` (compatible with Kotlin `2.1.21`). |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test` | `1.10.2` [VERIFIED: Maven Central] | Deterministic `runTest` / virtual time (`advanceTimeBy`) | Tests 12 s idle disconnect timer, reconnect backoff, and `GattOperationQueue` timeouts in milliseconds. |

### Alternatives Considered
| Instead of | Could Use | Tradeoff |
|------------|-----------|----------|
| `uniffi 0.29.5` | `uniffi 0.31.2` / `0.33.0` | `0.31.2` raises MSRV to 1.85 (at workspace limit) and `0.32+` is very recent; `0.29.5` has MSRV 1.82, Rust 2024 support, and mature Kotlin bindings. |
| `ndk;28.2.13676358` (r28 LTS) | `ndk;27.2.12479018` (r27 LTS) | NDK r27 defaults to 4 KB ELF alignment and requires extra linker flags everywhere; NDK r28 defaults to 16 KB alignment out of the box and is available in local `sdkmanager`. |
| `kotlinx-serialization-json:1.8.1` | `1.9.0+` or `org.json` | `1.9.0+` requires Kotlin `2.2.0` (fails Kotlin `2.1.21` metadata check); `org.json` throws/returns defaults in JVM unit tests without Robolectric. |
| `java.net.HttpURLConnection` | OkHttp / Ktor Client | We only perform one simple LAN `GET /profile.vagprofile?t=...` with bounded read and `instanceFollowRedirects = false`; `HttpURLConnection` adds 0 dependencies and 0 APK size. |
| Simple `enum Tab` bottom navigation | `androidx.navigation:navigation-compose` | 4 flat top-level tabs + modal sheets (Device Picker, Channel Picker, Manual URL) are simpler, smaller, and easier to unit test without string-route boilerplate. |

**Installation (one-time toolchain provisioning, automated inside `just aa-rust` / `_aa-ndk`):**
```bash
# Install Android NDK r28 LTS into existing Android SDK
JAVA_HOME="$(/usr/libexec/java_home -v 21)" \
  /opt/homebrew/share/android-commandlinetools/cmdline-tools/latest/bin/sdkmanager \
  --sdk_root=/opt/homebrew/share/android-commandlinetools "ndk;28.2.13676358"

# Install cargo-ndk (prebuilt or cargo install)
cargo install cargo-ndk --version 4.1.2 --locked
```

## Package Legitimacy Audit

| Package | Registry | Age | Downloads | Source Repo | Verdict | Disposition |
|---------|----------|-----|-----------|-------------|---------|-------------|
| `uniffi` (`0.29.5`) | crates.io | 6 yrs (2020-09-11) | 862K/wk (24.5M total) | `github.com/mozilla/uniffi-rs` | [OK] | Approved (`gsd-tools` verdict `OK`) |
| `cargo-ndk` (`4.1.2`) | crates.io | 8 yrs (2018-04-14) | 138K/wk (5.7M total) | `github.com/bbqsrc/cargo-ndk` | [OK] | Approved (`gsd-tools` verdict `OK`) |
| `net.java.dev.jna:jna` (`5.18.1@aar`) | Maven Central | 15+ yrs | Official JNA | `github.com/java-native-access/jna` | [OK] | Approved (verified HTTP 200 `.aar` on `repo1.maven.org`) |
| `androidx.compose:compose-bom` (`2025.05.01`) | Google Maven | Official Jetpack | Official Google | `android.googlesource.com` | [OK] | Approved (verified POM on `dl.google.com`) |
| `androidx.activity:activity-compose` (`1.10.1`) | Google Maven | Official Jetpack | Official Google | `android.googlesource.com` | [OK] | Approved (verified `.module` on `dl.google.com`) |
| `androidx.lifecycle:lifecycle-*-compose` (`2.9.0`) | Google Maven | Official Jetpack | Official Google | `android.googlesource.com` | [OK] | Approved (verified `.module` on `dl.google.com`) |
| `androidx.core:core-ktx` (`1.16.0`) | Google Maven | Official Jetpack | Official Google | `android.googlesource.com` | [OK] | Approved (verified `.module` on `dl.google.com`) |
| `com.google.android.gms:play-services-code-scanner` (`16.1.0`) | Google Maven | Official GMS | Official Google | Google ML Kit / GMS | [OK] | Approved (locked in D-02; verified POM on `dl.google.com`) |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` (`1.10.2`) | Maven Central | Official JetBrains | Official Kotlin | `github.com/Kotlin/kotlinx.coroutines` | [OK] | Approved (verified `.module` on `repo1.maven.org`) |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` (`1.8.1`) | Maven Central | Official JetBrains | Official Kotlin | `github.com/Kotlin/kotlinx.serialization` | [OK] | Approved (verified `.module` on `repo1.maven.org`) |

**Packages removed due to `[SLOP]` verdict:** none
**Packages flagged as suspicious `[SUS]`:** none

## Architecture Patterns

### System Architecture Diagram

```text
  [Laptop: vagcan export-profile --qr]       [Local .vagprofile file]
                │ HTTP GET (LAN IPv4 only,           │ SAF ACTION_OPEN_DOCUMENT
                │ /profile.vagprofile?t=&sha256=)    │
                ▼                                    ▼
      ┌─────────────────────────────────────────────────────┐
      │   ProfileImporter + QrImportUrl (Kotlin)            │
      │   - Play Services Code Scanner (no CAMERA perm)     │
      │   - Strict RFC1918/loopback IPv4 + 16 MiB cap       │
      └───────────────────────┬─────────────────────────────┘
                              │ gzip bytes + optional expected_sha256
                              ▼
  ┌─────────────────────────────────────────────────────────────────────┐
  │  Rust Native Core: crates/mobile/vag-mobile-core (UniFFI 0.29.5)    │
  │  ┌────────────────────────────┐  ┌────────────────────────────────┐ │
  │  │ LoadedProfile (Arc Object) │  │ Link Codec & BleLinkReassembler│ │
  │  │ - SHA-256 + gunzip (64MiB) │  │ - encode_hello/request/sub/unsub│
  │  │ - schema_version == 1      │  │ - check_read_only allowlist    │ │
  │  │ - decode_reading_pdu()     │  │ - push(ble_chunk) -> Vec<Piece>│ │
  │  │ - decode_dtc_pdu()         │  │   (splits Phase 7 coalesced RX)│ │
  │  └─────────────┬──────────────┘  └───────────────┬────────────────┘ │
  └────────────────┼─────────────────────────────────┼──────────────────┘
                   │ summary / dash_seed / decoded   │ framed bytes / pieces
                   ▼                                 ▼
  ┌─────────────────────────────────┐  ┌────────────────────────────────┐
  │ Local Repositories (filesDir/)  │  │ BleTelemetryService (FGS)      │
  │ - profiles/<vin>.vagprofile     │  │ - foregroundServiceType=       │
  │ - profiles/index.json           │  │   connectedDevice              │
  │ - dashboards/<vin>.json         │  │ - GattOperationQueue (1 op)    │
  │   (Shared Phone + Phase 10 AA)  │  │ - SubscriptionDiffEngine       │
  └────────────────┬────────────────┘  │ - ClientLease refcount (12s)   │
                   │                   └───────┬─────────────▲──────────┘
                   │                           │ NUS RX      │ NUS TX
                   │                           │ (<=180 B)   │ (<=244 B coalesced)
                   │                           ▼             │
                   │                   ┌─────────────────────┴──────────┐
                   │                   │ ESP32-C3 (vag-dash-fw)         │
                   │                   │ - Guard allowlist & caps       │
                   │                   │ - Quiet OLED when subs >= 1    │
                   │                   └────────────────────────────────┘
                   ▼
  ┌─────────────────────────────────────────────────────────────────────┐
  │ TelemetryStore (Process Singleton StateFlow<TelemetryUiState>)      │
  ├───────────────────────────────┬─────────────────────────────────────┤
  │ Phone Companion UI (Compose)  │ Android Auto (VagcanCarSession)     │
  │ - Dashboard / Profiles tab    │ - Acquires ANDROID_AUTO lease       │
  │ - Live Readings tab           │ - Phase 10 consumes DashboardConfig │
  │ - Pages & Channel Editor tab  │   + TelemetryStore directly         │
  │ - Read-Only Faults tab        │                                     │
  └───────────────────────────────┴─────────────────────────────────────┘
```

### Recommended Project Structure

```text
crates/mobile/vag-mobile-core/           # Workspace member (crates/<family>/<pkg>)
├── Cargo.toml                           # crate-type = ["cdylib", "rlib"], optional `bindgen` feature
├── uniffi.toml                          # [bindings.kotlin] package_name = "dev.vagcan.mobile"
└── src/
    ├── lib.rs                           # uniffi::setup_scaffolding!(), link encode/reassembler, read-only guard
    ├── profile.rs                       # LoadedProfile UniFFI Object (bundle load, search, dash seed, decode reading/DTC)
    └── bin/
        └── uniffi_bindgen.rs            # fn main() { uniffi::uniffi_bindgen_main(); } (required-features = ["bindgen"])

apps/android/app/src/
├── generated/uniffi/kotlin/             # GITIGNORED — generated by `just aa-rust` (survives `./gradlew clean`)
├── main/
│   ├── jniLibs/arm64-v8a/               # GITIGNORED — libvag_mobile_core.so built by `just aa-rust`
│   ├── res/xml/
│   │   ├── automotive_app_desc.xml      # existing
│   │   └── network_security_config.xml  # cleartext permitted for LAN profile import
│   └── java/dev/vagcan/dash/
│       ├── VagcanApp.kt                 # Application singleton holding TelemetryRuntime & repositories
│       ├── MainActivity.kt              # ComponentActivity hosting Compose dark Operate-mode CompanionApp
│       ├── core/
│       │   ├── MobileCoreBridge.kt      # Clean Kotlin interface wrapping UniFFI (swappable in JVM unit tests)
│       │   └── NativeMobileCore.kt      # Production adapter calling dev.vagcan.mobile.* UniFFI bindings
│       ├── data/
│       │   ├── DashboardConfig.kt       # Shared @Serializable page/slot/alarm model (Phone + Phase 10 AA)
│       │   ├── ProfileRepository.kt     # filesDir/profiles/ atomic store + index + active VIN selection
│       │   ├── DashboardConfigRepo.kt   # filesDir/dashboards/<vin>.json + seeding from ProfileDashSeed
│       │   ├── QrImportUrl.kt           # Strict LAN IPv4 + /profile.vagprofile?t=&sha256= parser
│       │   └── ProfileImporter.kt       # Bounded HttpURLConnection download + SAF stream import
│       ├── ble/
│       │   ├── BleConstants.kt          # NUS UUIDs, CCCD UUID, BOARD_NAME, WRITE_CHUNK = 180
│       │   ├── GattOperationQueue.kt    # Pure-Kotlin serialized 1-op-at-a-time GATT queue (JVM tested)
│       │   ├── SubscriptionDiffEngine.kt# Pure-Kotlin page→(SubId, Unsub, Sub) diff engine (JVM tested)
│       │   ├── IdleLeaseController.kt   # Pure-Kotlin PHONE_UI/ANDROID_AUTO refcount + 12 s grace timer
│       │   ├── BleTelemetryService.kt   # ForegroundService(connectedDevice) owning BluetoothGatt + Reassembler
│       │   └── TelemetryStore.kt        # Shared StateFlow for connection, live readings, fault scans, active page
│       ├── car/
│       │   ├── VagcanCarAppService.kt   # existing CarAppService
│       │   ├── VagcanCarSession.kt      # acquires/releases ClientSource.ANDROID_AUTO lease on start/stop
│       │   └── ...                      # existing PoC screen/renderer (replaced in Phase 10)
│       └── ui/
│           ├── theme/Theme.kt           # Material 3 dark Operate-mode palette (#0B0F14 bg, crisp telemetry typography)
│           ├── CompanionApp.kt          # 4-tab Scaffold + runtime permission gate + modals
│           ├── DashboardTab.kt          # BLE status, device picker sheet, active profile card, Profile Manager (QR/File/URL)
│           ├── LiveReadingsTab.kt       # Page selector strip + live Numeric/Gauge/Sparkline cards (`--` unanswered)
│           ├── PagesEditorTab.kt        # Page CRUD, searchable channel picker, cadence (20/5/1 Hz), widget style, reorder
│           └── FaultsTab.kt             # Read-only ECU DTC scan (`0x19 02 08` / `0x19 02 FF`), grouped rustc-style cards
└── test/java/dev/vagcan/dash/
    ├── car/                             # existing FpsTrackerTest, PocTemplateTest
    ├── data/QrImportUrlTest.kt          # LAN URL validation, SSRF rejection, duplicate param rejection
    ├── data/DashboardConfigTest.kt      # JSON round-trip, dash.toml seeding, starter page fallback
    └── ble/
        ├── GattOperationQueueTest.kt    # Strict serialization, timeout recovery, reset on disconnect
        ├── SubscriptionDiffEngineTest.kt# Page switch diff, cadence change resubscribe, MAX_SUBSCRIPTIONS cap
        └── IdleLeaseControllerTest.kt   # Refcount PHONE_UI + ANDROID_AUTO, 12 s grace timer cancel & fire
```

### Pattern 1: Exact In-Repo Protocol Constants & Thin `vag-uds-client` Exposure
Every discrete constant used across Rust and Kotlin MUST match the source-of-truth files verbatim:
- **BLE NUS UUIDs & limits** ([VERIFIED: crates/dash/vag-dash-ble/src/lib.rs:27-29,67,275] and [VERIFIED: crates/dash/vag-dash-fw/src/bin/dash.rs:153,170,215-220]):
  - `pub const NUS_SERVICE: Uuid = uuid!("6e400001-b5a3-f393-e0a9-e50e24dcca9e");`
  - `pub const NUS_RX: Uuid = uuid!("6e400002-b5a3-f393-e0a9-e50e24dcca9e");` (`write`, `write_without_response`)
  - `pub const NUS_TX: Uuid = uuid!("6e400003-b5a3-f393-e0a9-e50e24dcca9e");` (`read`, `notify`)
  - `pub const BOARD_NAME: &str = "vagcan-dash";` / `const DEVICE_NAME: &str = "vagcan-dash";`
  - `pub const WRITE_CHUNK: usize = 180;` / `const UART_MTU: usize = 244;`
- **Read-only UDS & board `Guard` constants** ([VERIFIED: crates/uds/vag-uds-client/src/pdu.rs:16] and [VERIFIED: crates/uds/vag-uds-client/src/guard.rs:102,126,128,139]):
  - `pub(crate) const READ_ONLY_ALLOWLIST: &[u8] = &[0x10, 0x19, 0x22, 0x3E];`
  - `pub const MAX_REQUEST_BYTES: usize = 64;`
  - `pub const MAX_SUBSCRIPTIONS: usize = 32;`
  - `pub const MIN_PERIOD_MS: u16 = 20;`
  - `pub const MAX_TIMING_SUBSCRIPTIONS: usize = 1;`
- **DTC status bits** ([VERIFIED: crates/uds/vag-uds-client/src/dtc.rs:5,9]):
  - `pub const CONFIRMED: u8 = 0x08;`
  - `pub const FAILED_NOW: u8 = 0x01;`
- **Profile bundle schema & limits** ([VERIFIED: crates/data/vag-data-profile/src/lib.rs:22,25]):
  - `pub const SCHEMA_VERSION: u32 = 1;`
  - `pub const MAX_DECOMPRESSED_BYTES: usize = 64 * 1024 * 1024;`
- **QR HTTP endpoint contract** ([VERIFIED: crates/cli/vag-cli-diag/src/export_profile/serve.rs:19,126,258]):
  - `const PROFILE_PATH: &str = "/profile.vagprofile";`
  - `let url = format!("http://{host}:{actual_port}{PROFILE_PATH}?t={token}&sha256={sha256}");`
  - Response header: `X-Vagcan-Sha256: {sha256}`
- **Thin `vag-uds-client` public PDU parse wrappers (0 B firmware RAM delta):**
  Currently `parse_rdbi_response`, `parse_dtc_response`, and `classify_response_ref` in `crates/uds/vag-uds-client/src/pdu.rs:64-129` are `pub(crate)`. Expose two tiny pure `pub fn` helpers in `crates/uds/vag-uds-client/src/lib.rs` (or `pub mod pdu` selective re-exports):
  - `pub fn parse_rdbi_pdu(did: u16, pdu: &[u8]) -> Result<Vec<u8>, UdsError>` (calls `classify_response_ref(0x22, pdu)` + `parse_rdbi_response(did, data)`)
  - `pub fn parse_dtc_by_status_mask_pdu(pdu: &[u8]) -> Result<Vec<RawDtc>, UdsError>` (calls `classify_response_ref(0x19, pdu)` + `parse_dtc_response(data)`)
  Zero statics are added, so `just fw-ram` stays at exact **0 B delta**, `just no-std` stays green, and `vag-mobile-core` calls both so `just dead-code` stays green.

### Pattern 2: Opaque Rust `LoadedProfile` + `BleLinkReassembler` over UniFFI
**What:** Hold the parsed `CarProfile` and stateful `link::Reassembler` inside Rust `#[derive(uniffi::Object)]` handles instead of marshaling thousands of channels and DTCs across JNA on every read.
**When to use:** Always for mobile FFI wrapping large read-only catalogs and high-frequency (20 Hz) streaming frame reassembly.
**Key details:**
- `LoadedProfile` stores `CarProfile` + its `sha256_hex` immutably inside `Arc<LoadedProfile>` (`Send + Sync` without even needing a mutex!).
- `BleLinkReassembler` wraps `std::sync::Mutex<vag_uds_transport::link::Reassembler>` (recovering cleanly via `.unwrap_or_else(|e| e.into_inner())`).
- `decode_reading_pdu(request_id, did, pdu)` parses `62 <DID>` once and returns decoded values for every matching `(bit_offset, bit_length)` channel under that `(request_id, did)` — supporting multi-field DIDs cleanly.
- `encode_request(...)` enforces BOTH `vag_uds_client::check_read_only(&pdu)` AND `pdu.len() <= MAX_REQUEST_BYTES` AND rejects `0x10 0x02` (`[0x10, s]` where `s & 0x7F == 0x02`) on the phone before any byte ever touches BLE.

### Pattern 3: Shared `DashboardConfig` Model (Phase 9 Phone + Phase 10 Android Auto)
**What:** A versioned `@Serializable` Kotlin JSON model stored per VIN at `filesDir/dashboards/<vin>.json` that completely decouples page layout from both the phone Compose UI and Phase 10's Android Auto `SurfaceCallback` renderer.
**Schema:**
```kotlin
@Serializable
data class DashboardConfig(
    val version: Int = 1,
    val vin: String,
    val pages: List<DashboardPage>,
    val activePageId: String? = null,
)

@Serializable
data class DashboardPage(
    val id: String,
    val title: String,
    val showVoltsStrip: Boolean = true,
    val slots: List<ChannelSlot>,
)

@Serializable
enum class WidgetStyle { NUMERIC, GAUGE, CHART }

@Serializable
data class ChannelSlot(
    val id: String,
    val requestId: Int,       // 11-bit CAN request ID (e.g. 0x7E0)
    val responseId: Int,      // 11-bit CAN response ID (e.g. 0x7E8)
    val did: Int,             // UDS 0x22 DID
    val bitOffset: Int,       // uniquely identifies sub-field within DID
    val bitLength: Int,
    val label: String,        // user-editable display label
    val unitText: String,     // from profile
    val decimals: Int = 1,
    val cadenceHz: Int = 5,   // 20, 5, or 1 -> periodMs = 1000 / cadenceHz (50, 200, 1000)
    val widgetStyle: WidgetStyle = WidgetStyle.NUMERIC,
    val chartMin: Double? = null,
    val chartMax: Double? = null,
    val alarmMaxAt: Double? = null,
    val alarmMaxOff: Double? = null,
    val alarmMinAt: Double? = null,
    val alarmMinOff: Double? = null,
)
```
**Seeding rules:**
- When a profile is imported and `profile.dashSeed()` is present (`CarProfile.dash != None`), seed `DashboardPage`s verbatim from `DashPage::Values` (`WidgetStyle.NUMERIC`) and `DashPage::Chart` (`WidgetStyle.CHART`, preserving `min`/`max`), carrying `DashChannel` labels/decimals/`hz` (snapped to nearest `20`/`5`/`1` Hz) and `DashAlarmRule::Bounds` (`at`/`off` hysteresis) directly into each `ChannelSlot`!
- When `CarProfile.dash == None`, seed 1 clean starter page (`"Live"`) with up to 4 proven linear channels from the first identified ECU (purely data-driven from the imported profile — zero hardcoded DIDs or unit names!), or an empty page with an "Add channels" prompt if the profile has no proven channels.
- **Deduplicated DID subscriptions:** Multiple `ChannelSlot`s on the same page can share one `(requestId, responseId, did)` (different `bitOffset`). `SubscriptionDiffEngine` deduplicates by `(requestId, responseId, did)` and subscribes at the **fastest** `cadenceHz` (`min(periodMs)`) requested by any slot on that DID, capping total active subscriptions at `MAX_SUBSCRIPTIONS` (32) and enforcing `periodMs >= MIN_PERIOD_MS` (20 ms).

### Pattern 4: Pixel 9 Serialized GATT Queue + Dual API 33+ Callbacks + Ref-Counted FGS
- **Scan filter:** Register two `ScanFilter`s (OR'd by Android): one matching `ParcelUuid(NUS_SERVICE)` and one matching `deviceName = "vagcan-dash"` — matching `vag-dash-ble/src/lib.rs:76-82` so scan-response drops never miss the board.
- **Init sequence (strictly serialized via `GattOperationQueue`):**
  1. `device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)` → await `STATE_CONNECTED`.
  2. `gatt.discoverServices()` → await `onServicesDiscovered(GATT_SUCCESS)`.
  3. Locate `NUS_SERVICE` → `NUS_RX` & `NUS_TX` (and `00002902-0000-1000-8000-00805f9b34fb` CCCD).
  4. `gatt.requestMtu(247)` → await `onMtuChanged` (accept any `mtu >= 23`; Android 14+ may negotiate `517` or board-capped `247`/`251`; cap outgoing chunks at `min(mtu - 3, 180)`).
  5. `gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)` (fire-and-forget; no callback on API < 26 and `onConnectionUpdated` is hidden).
  6. `gatt.setCharacteristicNotification(txChar, true)` + `writeDescriptor(cccd, ENABLE_NOTIFICATION_VALUE)` → await `onDescriptorWrite(GATT_SUCCESS)`.
  7. Reset `BleLinkReassembler`, send `encode_hello()` chunked to `NUS_RX` (`WRITE_TYPE_DEFAULT`), await `LinkPiece.HelloReply` (5 s timeout).
  8. Immediately apply active page's subscriptions via `SubscriptionDiffEngine` (engaging ESP32-C3 quiet-OLED mode automatically).
- **Read-Only DTC Scan (Faults Tab):**
  - Strictly sequential over `BleTelemetryService.sendRequest(requestId, responseId, pdu)` (one UDS exchange in flight at a time, honoring board `Guard`'s `RATE_LIMIT = 20 / 10 s` by pacing ECU queries cleanly or surfacing `Refused`/`NoAnswer` per ECU without spamming!).
  - Sends `[0x19, 0x02, 0x08]` (Stored/Confirmed) or `[0x19, 0x02, 0xFF]` (All status bits) per identified ECU from `LoadedProfile.units()`.
  - Decodes `LinkOutcome.Pdu` via Rust `LoadedProfile.decodeDtcPdu(requestId, pdu)`.
  - Zero write or clear buttons anywhere in UI or Rust.

### Anti-Patterns to Avoid
- **Never duplicate bit/byte scaling or `link` binary parsing in Kotlin:** All protocol framing, reassembly, gzip/SHA-256 verification, scaling, and DTC decoding MUST live in `crates/mobile/vag-mobile-core`.
- **Never issue concurrent `BluetoothGatt` writes/descriptor ops:** Always enqueue through `GattOperationQueue`.
- **Never call `startForeground(..., FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)` without checking `BLUETOOTH_CONNECT`:** Instant `SecurityException` crash on Android 14–17.
- **Never double-process `onCharacteristicChanged` on API 33+:** Override the 3-arg API 33+ callback AND guard the deprecated 2-arg callback with `if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU)`.
- **Never leave `BluetoothGatt` unclosed on disconnect:** Always call `gatt.close()` in `STATE_DISCONNECTED` / cleanup to avoid Android's `status=133` GATT client exhaustion.
- **Never commit `.so` binaries or generated UniFFI `.kt` files:** Keep both gitignored and reproducibly built by `just aa-rust`.
- **Never link `vag-uds-client` with default features into `vag-mobile-core`:** Default `std` feature pulls `vag-data-labels` + `rayon` unnecessarily; use `default-features = false`.

## Don't Hand-Roll

| Problem | Don't Build | Use Instead | Why |
|---------|-------------|-------------|-----|
| Raw UDS bit/byte extraction & Linear/Enum/Anchor scaling | Kotlin bit-twiddling decoder | `vag-data-profile::decode` via `vag-mobile-core` | Edge cases in LSB-first sub-byte fields, signed 1-bit exception, ODX bounded-before-unbounded `Enum` priority (`decode.rs:24-93`). |
| Multi-frame coalesced BLE notification framing | Kotlin byte ring buffer | `vag_uds_transport::link::Reassembler` via `vag-mobile-core` | Resynchronization on `BROKEN_FRAME`, text vs binary interleaving, `HelloReply` optional `plan_id` NUL framing (`link.rs:563-716`). |
| UDS `0x19 02` DTC response parsing & ODX lookup | Kotlin byte splitter | `vag-uds-client` + `CarProfile::lookup_dtc` via `vag-mobile-core` | Negative response (`0x7F`) classification, 4-byte alignment checks, uppercase 6-char hex lookup key (`lib.rs:48-51`). |
| QR camera preview, focus, zoom & barcode decoding | CameraX + ZXing | `com.google.android.gms:play-services-code-scanner:16.1.0` | Zero `CAMERA` permission, built-in auto-zoom, Play Services managed UI, tiny APK. |
| Kotlin JSON serialization | Hand-rolled `org.json` builders | `kotlinx-serialization-json:1.8.1` | Type-safe schema evolution, works identically in JVM `just aa-test` without Android framework stubs. |
| Android NDK cross-compile environment wiring | Manual `CC`/`AR`/`CARGO_TARGET_*_LINKER` shell scripts | `cargo-ndk 4.1.2` | Handles NDK r28 clang wrapper paths, API level target selection (`--platform 29`), and `jniLibs/arm64-v8a/` layout automatically. |

**Key insight:** Every byte of vehicle protocol logic already exists and is unit-tested in Rust (`vag-uds-transport`, `vag-uds-client`, `vag-data-profile`). Wrapping it with UniFFI takes ~350 lines of Rust glue and eliminates an entire class of cross-language protocol drift bugs.

## Common Pitfalls

### Pitfall 1: JNA < 5.17 `SIGSEGV` & 4 KB ELF Alignment on Pixel 9 (Android 15–17)
**What goes wrong:** App crashes immediately on `System.loadLibrary("vag_mobile_core")` / `jnidispatch` on Pixel 9 with 16 KB kernel page size, or fails Android 15+ 16 KB alignment checks.
**Why it happens:** JNA < `5.17.0` shipped 4 KB-aligned `libjnidispatch.so` (JNA issues #1618/#1647); NDK r27 and older default to 4 KB ELF alignment.
**How to avoid:** Use `net.java.dev.jna:jna:5.18.1@aar`, NDK r28 (`ndk;28.2.13676358`), explicit `packaging { jniLibs { useLegacyPackaging = false } }`, and verify `llvm-objdump -p libvag_mobile_core.so | grep LOAD` shows `align 2**14` (16384).
**Warning signs:** `SIGSEGV` in `libjnidispatch.so` or `dlopen failed: empty/missing DT_HASH / not 16KB aligned` in Logcat.

### Pitfall 2: Kotlin `2.1.21` Metadata Version Mismatch from `kotlinx-serialization-json:1.9.0+`
**What goes wrong:** Gradle fails at `compileDebugKotlin` with `Module was compiled with an incompatible version of Kotlin. The binary version of its metadata is 2.2.0, expected version is 2.1.0`.
**Why it happens:** Verified from Maven Central `.module` metadata: `kotlinx-serialization-json:1.9.0` bumped `kotlin-stdlib` requirement to `2.2.0`, while `1.8.1` targets `2.1.20`.
**How to avoid:** Pin `kotlinx-serialization-json:1.8.1` alongside `org.jetbrains.kotlin.plugin.serialization` `2.1.21` and `compose-bom:2025.05.01`.
**Warning signs:** Metadata version error during `just aa-build`.

### Pitfall 3: `vag-mobile-core` Breaking `just dead-code`, `just clippy`, or Android Cross-Compile
**What goes wrong:** (a) Including `uniffi` `cli` feature unconditionally compiles `clap` + `cargo_metadata` into the Android `.so`, bloating binary size or failing Android build; (b) `vag-uds-client` with default features drags in `vag-data-labels` + `rayon`; (c) non-`pub` helpers fail `just dead-code`.
**Why it happens:** `just clippy` runs `--workspace --all-targets -- -D warnings`, and `just dead-code` runs `RUSTFLAGS='--force-warn dead_code' cargo check --workspace`.
**How to avoid:** Gate `uniffi/cli` + `[[bin]] name = "uniffi-bindgen"` behind `bindgen = ["uniffi/cli"]` + `required-features = ["bindgen"]`; depend on `vag-uds-client = { path = "../../uds/vag-uds-client", default-features = false }`; use `uniffi = "0.29.5"` (Rust 2024 compatible).
**Warning signs:** `just dead-code` failing on `crates/mobile/vag-mobile-core` or Android `.so` > 5 MB.

### Pitfall 4: Android BLE Silent Packet Drops & API 33+ Double Notifications
**What goes wrong:** CCCD enable or `Hello` / `Subscribe` writes silently vanish, or every BLE `Reading` notification is fed to `Reassembler` twice, corrupting framing.
**Why it happens:** Android's `BluetoothGatt` rejects overlapping GATT calls silently, and on API 33+ both 3-arg and (if called via `super`) 2-arg `onCharacteristicChanged` can fire unless guarded by `Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU`.
**How to avoid:** Serialize every GATT call through `GattOperationQueue` (awaiting exact callback + 5 s timeout), use `WRITE_TYPE_DEFAULT` (write-with-response) on API 33+ and API 29–32, and guard the deprecated 2-arg `onCharacteristicChanged` with an API `< 33` check.
**Warning signs:** `Hello` timeout after connect, or `LinkPiece.FrameError` on every notification.

### Pitfall 5: Android 14–17 `SecurityException` / `ForegroundServiceStartNotAllowedException`
**What goes wrong:** Calling `startForeground(id, notif, FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)` crashes immediately if `BLUETOOTH_CONNECT` is not granted yet or if started from an unexempted background state.
**Why it happens:** Android 14+ strictly enforces runtime `BLUETOOTH_CONNECT` prerequisite for `connectedDevice` FGS type, and `START_STICKY` null-intent restarts violate background FGS rules.
**How to avoid:** Return `START_NOT_STICKY`, verify `BLUETOOTH_CONNECT` before `startForegroundService()` AND inside `onStartCommand()`, wrap `startForeground(...)` in `try/catch (SecurityException | ForegroundServiceStartNotAllowedException)` updating `TelemetryStore` with an actionable permission status instead of crashing, and bind from `VagcanCarSession` (`BIND_AUTO_CREATE`).
**Warning signs:** Crash in `BleTelemetryService.onStartCommand` on first launch before permissions are granted.

### Pitfall 6: ESP32-C3 Stuck in Quiet-OLED / Non-Advertising State After Exit
**What goes wrong:** After closing the phone app or exiting Android Auto, the ESP32-C3 OLED stays stuck on `BLE HOST` and cannot be discovered by laptop `vagcan --ble` or `dashcfg`.
**Why it happens:** `BleTelemetryService` kept the `BluetoothGatt` connection open or forgot to call `gatt.disconnect()` + `gatt.close()`.
**How to avoid:** `IdleLeaseController` tracks active leases (`PHONE_UI`, `ANDROID_AUTO`). When the last lease releases, wait 12 s (cancelling if either client resumes), then send best-effort `Unsubscribe` for all active subs, call `gatt.disconnect()`, `gatt.close()`, `stopForeground(STOP_FOREGROUND_REMOVE)`, and `stopSelf()`.

### Pitfall 7: `vag-dash-fw` Scan-Response Drop & Pixel 9 MTU 517
**What goes wrong:** (a) Filtering BLE scans solely by `NUS_SERVICE` misses ~10% of scans because ESP32-C3 puts the 128-bit UUID in the scan response (`vag-dash-ble/src/lib.rs:76-82`); (b) failing connect if `onMtuChanged` reports `517` or `251` instead of exact `247`.
**Why it happens:** Android 14+ auto-requests MTU 517 on GATT connect; ESP32-C3 caps its ATT MTU around 247–251 and its RX characteristic storage at `UART_MTU = 244`.
**How to avoid:** Use dual OR'd `ScanFilter`s (`NUS_SERVICE` OR `deviceName = "vagcan-dash"`), accept any negotiated `mtu >= 23`, and always chunk outgoing RX writes to `min(mtu - 3, 180)`.

## Code Examples

### 1. `crates/mobile/vag-mobile-core/Cargo.toml` & `uniffi.toml`
```toml
# crates/mobile/vag-mobile-core/Cargo.toml
[package]
name = "vag-mobile-core"
version = "0.1.0"
edition.workspace = true
rust-version.workspace = true
license.workspace = true

[lib]
name = "vag_mobile_core"
crate-type = ["cdylib", "rlib"]

[[bin]]
name = "uniffi-bindgen"
path = "src/bin/uniffi_bindgen.rs"
required-features = ["bindgen"]

[dependencies]
uniffi = "0.29.5"
thiserror = { workspace = true, features = ["std"] }
vag-data-profile = { path = "../../data/vag-data-profile" }
vag-uds-transport = { path = "../../uds/vag-uds-transport", default-features = false }
vag-uds-client = { path = "../../uds/vag-uds-client", default-features = false }

[features]
default = []
bindgen = ["uniffi/cli"]
```

```toml
# crates/mobile/vag-mobile-core/uniffi.toml
[bindings.kotlin]
package_name = "dev.vagcan.mobile"
cdylib_name = "vag_mobile_core"
```

### 2. `justfile` `aa-rust` Recipe (Auto-Locating NDK r28 + `cargo-ndk` + Bindgen)
```just
aa_ndk_ver := "28.2.13676358"
aa_jni_dir := "apps/android/app/src/main/jniLibs"
aa_uniffi_out := "apps/android/app/src/generated/uniffi/kotlin"

# resolve or install Android NDK r28 LTS under the Android SDK
_aa-ndk:
    #!/usr/bin/env bash
    set -euo pipefail
    if [ -n "${ANDROID_NDK_HOME:-}" ] && [ -d "$ANDROID_NDK_HOME" ]; then
        echo "$ANDROID_NDK_HOME"; exit 0
    fi
    sdk_root="$(just _aa-sdk)"
    ndk_dir="${sdk_root}/ndk/{{aa_ndk_ver}}"
    if [ ! -d "$ndk_dir" ]; then
        java_home="$(just _aa-java)"
        sdkmanager_bin="${sdk_root}/cmdline-tools/latest/bin/sdkmanager"
        [ -x "$sdkmanager_bin" ] || sdkmanager_bin="$(command -v sdkmanager || true)"
        [ -x "$sdkmanager_bin" ] || { echo "error: sdkmanager not found; install Android NDK {{aa_ndk_ver}}." >&2; exit 1; }
        echo "Installing Android NDK {{aa_ndk_ver}}..." >&2
        { yes || true; } | JAVA_HOME="$java_home" "$sdkmanager_bin" --sdk_root="$sdk_root" "ndk;{{aa_ndk_ver}}"
    fi
    echo "$ndk_dir"

# compile vag-mobile-core for Android arm64-v8a and regenerate UniFFI Kotlin bindings
aa-rust:
    #!/usr/bin/env bash
    set -euo pipefail
    command -v cargo-ndk >/dev/null || { echo "error: cargo-ndk not installed. Run: cargo install cargo-ndk --version 4.1.2 --locked" >&2; exit 1; }
    ndk_home="$(just _aa-ndk)"
    mkdir -p "{{aa_jni_dir}}" "{{aa_uniffi_out}}"
    ANDROID_NDK_HOME="$ndk_home" cargo ndk \
        -t arm64-v8a \
        --platform 29 \
        -o "{{aa_jni_dir}}" \
        build --release -p vag-mobile-core --lib
    so="{{aa_jni_dir}}/arm64-v8a/libvag_mobile_core.so"
    cargo run --release -q -p vag-mobile-core --features bindgen --bin uniffi-bindgen -- \
        generate --library "$so" --language kotlin --out-dir "{{aa_uniffi_out}}" \
        --config crates/mobile/vag-mobile-core/uniffi.toml
```
*(Wire `aa-build: aa-rust` and `aa-test: aa-rust` — or ensure bindings exist — so a fresh checkout builds cleanly with one `just aa-build` or `just aa-test`!)*

### 3. `apps/android/app/src/main/res/xml/network_security_config.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <!-- vagcan makes zero public internet requests; LAN QR import uses dynamic RFC1918 IPv4 HTTP.
         Application-layer QrImportUrl enforces literal private/link-local/loopback IPv4 + /profile.vagprofile. -->
    <base-config cleartextTrafficPermitted="true" />
</network-security-config>
```

### 4. `AndroidManifest.xml` Additions (API 29–37 Safe)
```xml
    <!-- LAN QR profile import (strictly RFC1918/loopback enforced in QrImportUrl) -->
    <uses-permission android:name="android.permission.INTERNET" />

    <!-- BLE: API 31+ (neverForLocation avoids ACCESS_FINE_LOCATION on Pixel 9) -->
    <uses-permission
        android:name="android.permission.BLUETOOTH_SCAN"
        android:usesPermissionFlags="neverForLocation"
        tools:targetApi="s" />
    <uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />

    <!-- BLE: API 29-30 legacy compatibility -->
    <uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />
    <uses-permission android:name="android.permission.BLUETOOTH_ADMIN" android:maxSdkVersion="30" />
    <uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" android:maxSdkVersion="30" />

    <!-- ForegroundService (connectedDevice) + API 33+ notification -->
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

    <uses-feature android:name="android.hardware.bluetooth_le" android:required="false" />
```
And inside `<application android:networkSecurityConfig="@xml/network_security_config" ...>`:
```xml
        <service
            android:name=".ble.BleTelemetryService"
            android:exported="false"
            android:foregroundServiceType="connectedDevice" />
```

### 5. Serialized `GattOperationQueue` Pattern (Pure Kotlin, JVM-Testable)
```kotlin
class GattOperationQueue(
    private val defaultTimeoutMs: Long = 5_000L,
) {
    private val mutex = Mutex()
    private var inFlight: CompletableDeferred<Int>? = null

    suspend fun <T> enqueue(
        timeoutMs: Long = defaultTimeoutMs,
        initiate: () -> Boolean,
        onComplete: (status: Int) -> T,
    ): Result<T> = mutex.withLock {
        val deferred = CompletableDeferred<Int>()
        inFlight = deferred
        try {
            if (!initiate()) {
                return Result.failure(IllegalStateException("GATT operation initiation returned false"))
            }
            val status = withTimeout(timeoutMs) { deferred.await() }
            Result.success(onComplete(status))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            if (inFlight === deferred) inFlight = null
        }
    }

    fun complete(status: Int) {
        inFlight?.complete(status)
    }

    fun failAll(cause: Throwable) {
        inFlight?.completeExceptionally(cause)
        inFlight = null
    }
}
```

## State of the Art

| Old Approach | Current Approach | When Changed | Impact |
|--------------|------------------|--------------|--------|
| UniFFI separate `.udl` file + `uniffi-bindgen` external CLI | Proc-macro `uniffi::setup_scaffolding!()` + library-mode `uniffi-bindgen` binary in crate (`0.29.5`) | UniFFI 0.27–0.29 | Zero `.udl` schema drift; exact version lock between crate and bindgen. |
| NDK r26/r27 (4 KB default ELF alignment) + JNA `5.14` | NDK r28 (`ndk;28.2.13676358`, 16 KB ELF default) + JNA `5.18.1@aar` | Android 15 / 2025 | Prevents `SIGSEGV` and 16 KB loader failures on Pixel 9 Android 15–17. |
| Legacy `composeOptions { kotlinCompilerExtensionVersion }` | `org.jetbrains.kotlin.plugin.compose` version `2.1.21` | Kotlin 2.0+ | Compiler plugin versioned in lockstep with Kotlin; zero mismatch errors. |
| CameraX + ZXing + `CAMERA` permission | `com.google.android.gms:play-services-code-scanner:16.1.0` with `.enableAutoZoom()` | Play Services 16.1.0 | Zero camera permission UX friction; negligible APK size. |
| Deprecated 2-arg `BluetoothGattCallback.onCharacteristicChanged` | 3-arg API 33+ `onCharacteristicChanged(gatt, char, value)` + guarded legacy fallback | Android 13 (API 33) | Thread-safe byte slice delivery without mutable `characteristic.value` race conditions. |

## Assumptions Log

| # | Claim | Section | Risk if Wrong |
|---|-------|---------|---------------|
| A1 | `VagcanCarSession` (bound by Android Auto host) holds a valid Android 17 (`caiman_beta`) background-FGS exemption when starting `BleTelemetryService` with `FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE` while the phone screen is locked. | Architecture Patterns / Pitfall 5 | Low — mitigated by `BIND_AUTO_CREATE` binding + catching `ForegroundServiceStartNotAllowedException` gracefully without crashing; verified directly at the Phase 9 hardware checkpoint on Pixel 9 Pro. |
| A2 | Play Services Barcode UI module (`barcode_ui`) is already cached or downloads promptly on the Pixel 9 Pro when `GmsBarcodeScanning` starts. | Standard Stack / BLEAPP-01 | Low — mitigated by handling `MlKitException` cleanly with clear message + Manual URL / SAF File Picker fallbacks right beside the QR button. |

## Open Questions (RESOLVED)

1. **Where should the Rust mobile crate live and how does it avoid breaking `just check` / `just fw-ram`?**
   - **RESOLVED:** Workspace member `crates/mobile/vag-mobile-core` (following `AGENTS.md`'s mandatory `crates/<family>/<pkg>` naming). Uses `crate-type = ["cdylib", "rlib"]`, `vag-uds-client` with `default-features = false`, `uniffi = "0.29.5"`, and gates `[[bin]] name = "uniffi-bindgen"` behind `required-features = ["bindgen"]`. Exposing two tiny `pub fn` PDU parse wrappers in `vag-uds-client` adds **0 B** to ESP32-C3 static RAM (`just fw-ram` unchanged) and keeps `just fmt-check`, `just clippy`, `just test`, `just no-std`, and `just dead-code` green.
2. **Should compiled `.so` and generated Kotlin UniFFI bindings be committed or generated?**
   - **RESOLVED:** Gitignore both (`apps/android/app/src/main/jniLibs/` and `apps/android/app/src/generated/uniffi/`). Placing generated Kotlin in `src/generated/uniffi/kotlin` (registered as a `main` sourceDir in `app/build.gradle.kts`) survives `./gradlew clean`, and wiring `just aa-build: aa-rust` / `just aa-test: aa-rust` keeps builds 1-command reproducible with ~1 s incremental overhead.
3. **Which Android NDK, JNA, UniFFI, Compose BOM, and serialization versions are 100% compatible with Pixel 9 Android 17 + Kotlin `2.1.21` + AGP `8.13.2` + JDK 21?**
   - **RESOLVED:** `ndk;28.2.13676358` (16 KB ELF default), `cargo-ndk 4.1.2`, `uniffi 0.29.5`, `net.java.dev.jna:jna:5.18.1@aar` (16 KB fixed), `org.jetbrains.kotlin.plugin.compose:2.1.21`, `androidx.compose:compose-bom:2025.05.01`, `androidx.activity:activity-compose:1.10.1`, `androidx.lifecycle:lifecycle-*-compose:2.9.0`, `androidx.core:core-ktx:1.16.0`, `kotlinx-coroutines-android:1.10.2`, `kotlinx-serialization-json:1.8.1` (Kotlin 2.1 compatible — NOT `1.9.0+`), `play-services-code-scanner:16.1.0`.
4. **How should `vag-data-profile`'s `CarProfile` & `DashProfile` seed the shared phone + Android Auto page model?**
   - **RESOLVED:** Rust `LoadedProfile::dash_seed()` maps `CarProfile.dash` (pages, channels, alarms, stopwatch, strip, standstill) to a compact UniFFI record; Kotlin `DashboardConfigRepository` seeds `filesDir/dashboards/<vin>.json` on first import from `dash_seed` (or creates a clean data-driven starter page if `dash` is `None`) and persists all phone-side edits in the exact schema Phase 10's Android Auto renderer consumes.
5. **How should Android Auto and Phone UI share `BleTelemetryService` lifecycle cleanly?**
   - **RESOLVED:** Process-wide `IdleLeaseController` tracking `ClientSource.PHONE_UI` and `ClientSource.ANDROID_AUTO`. Either source starting acquires a lease and triggers BLE connect; when both leases drop, a 12-second grace timer runs before sending best-effort `Unsubscribe`, calling `gatt.disconnect()` + `gatt.close()`, removing the foreground notification, and calling `stopSelf()`. Explicit user Disconnect on phone tears down immediately.

## Environment Availability

| Dependency | Required By | Available | Version | Fallback |
|------------|------------|-----------|---------|----------|
| `rustc` / `cargo` | `vag-mobile-core` + workspace | ✓ | `1.100.0` [VERIFIED: local shell] | — |
| `rustup` target `aarch64-linux-android` | Android `arm64-v8a` `.so` | ✓ | Installed [VERIFIED: `rustup target list --installed`] | — |
| OpenJDK 21 (Temurin) | Gradle `8.13` / AGP `8.13.2` | ✓ | `21.0.12` [VERIFIED: `/usr/libexec/java_home -v 21`] | — |
| Android SDK + `build-tools;36.0.0` + `platforms;android-36` + `adb` | `just aa-build`, `just aa-install` | ✓ | `/opt/homebrew/share/android-commandlinetools` [VERIFIED: local shell] | — |
| Pixel 9 Pro (`caiman_beta`, `arm64-v8a`) via ADB | Hardware checkpoint | ✓ | Connected via wireless ADB [VERIFIED: `adb devices -l`] | USB ADB |
| Android NDK `ndk;28.2.13676358` | `cargo-ndk` linking | ✗ | Available in `sdkmanager --list` [VERIFIED] | Auto-installed by `just _aa-ndk` via `sdkmanager` |
| `cargo-ndk` CLI | `just aa-rust` | ✗ | `4.1.2` on crates.io [VERIFIED] | One-time `cargo install cargo-ndk --version 4.1.2 --locked` in Plan 1 |

**Missing dependencies with no fallback:** None (both `ndk;28.2.13676358` and `cargo-ndk 4.1.2` install cleanly via CLI in Wave 1 with zero Android Studio dependency).

## Validation Architecture

### Test Framework
| Property | Value |
|----------|-------|
| Rust Framework | `cargo test --workspace` + `just check` (9 CI recipes) |
| Android JVM Framework | JUnit `4.13.2` + `kotlinx-coroutines-test:1.10.2` via `./gradlew testDebugUnitTest` |
| Quick run commands | `cargo test -p vag-mobile-core` and `just aa-test` |
| Full suite commands | `just check` + `just aa-build` + `just aa-test` |

### Phase Requirements → Test Map
| Req ID | Behavior | Test Type | Automated Command | File Exists? |
|--------|----------|-----------|-------------------|--------------|
| BLEAPP-03 | Rust `vag-mobile-core`: link encode (`Hello`/`Request`/`Subscribe`/`Unsubscribe`), read-only allowlist refusal (`0x2E`/`0x14`/`0x10 02`), multi-frame coalesced BLE notification reassembly, `.vagprofile` SHA-256 + schema v1 decode, raw UDS `0x22` Linear/Enum/Anchor scaling, ODX `0x19 02` DTC decode (known + unknown raw) | unit (Rust) | `cargo test -p vag-mobile-core` | ❌ Wave 0 (new crate) |
| BLEAPP-03 | Cross-compile `arm64-v8a` `.so` + UniFFI Kotlin bindings + verify 16 KB ELF alignment (`align 2**14`) | smoke / build | `just aa-rust` + `llvm-objdump -p apps/android/app/src/main/jniLibs/arm64-v8a/libvag_mobile_core.so \| grep LOAD` | ❌ Wave 0 |
| BLEAPP-03 | Full Rust workspace CI green + 0 B ESP32-C3 static-RAM delta | integration / CI | `just check` | ✅ existing `justfile` |
| BLEAPP-01 | QR URL parser: valid RFC1918/loopback URL, rejects public IP/hostname/bad path/missing or duplicate `t=`/`sha256=`/non-hex; `DashboardConfig` JSON persistence & `dash_seed` conversion | unit (JVM) | `just aa-test` (`QrImportUrlTest`, `DashboardConfigTest`) | ❌ Wave 0 |
| BLEAPP-02 | `GattOperationQueue` serialization & timeout, `SubscriptionDiffEngine` page-switch unsub/sub + DID dedup + `MAX_SUBSCRIPTIONS` cap, `IdleLeaseController` refcount + 12 s grace timer fire/cancel | unit (JVM) | `just aa-test` (`GattOperationQueueTest`, `SubscriptionDiffEngineTest`, `IdleLeaseControllerTest`) | ❌ Wave 0 |
| BLEAPP-04 | Full Compose Material 3 companion app + UniFFI bindings + `play-services-code-scanner` compiles cleanly to debug APK with 0 errors | build | `just aa-build` | ✅ existing `justfile` |
| BLEAPP-01..04 | End-to-end Pixel 9 Pro + ESP32-C3 hardware checkpoint (QR import from laptop `vagcan export-profile --qr`, BLE connect MTU 247/251, quiet-OLED activation, live decoded values on phone, read-only faults, clean disconnect & OLED restore) | manual-only (hardware) | `just aa-install` + physical ESP32-C3 + Pixel 9 Pro | Hardware gate |

### Sampling Rate
- **Per task commit:** `cargo test -p vag-mobile-core` (for Rust tasks) / `just aa-test` (for Kotlin tasks)
- **Per wave merge:** `just check` + `just aa-build` + `just aa-test`
- **Phase gate:** Full `just check` + `just aa-build` + `just aa-test` green + Pixel 9 Pro + ESP32-C3 hardware checkpoint before `/gsd-verify-work`

### Wave 0 Gaps
- [ ] Install `cargo-ndk 4.1.2` and `ndk;28.2.13676358` (automated via `just _aa-ndk` / `just aa-rust`)
- [ ] Create `crates/mobile/vag-mobile-core` crate & Rust unit tests
- [ ] Add `QrImportUrlTest`, `DashboardConfigTest`, `GattOperationQueueTest`, `SubscriptionDiffEngineTest`, `IdleLeaseControllerTest` under `apps/android/app/src/test/java/dev/vagcan/dash/`

## Security Domain

### Applicable ASVS Categories
| ASVS Category | Applies | Standard Control |
|---------------|---------|-----------------|
| V2 Authentication | yes (LAN transfer token) | Per-run 128-bit CSPRNG `?t=<32-hex>` validated server-side in constant time (`serve.rs:84-93`); never logged in Android Logcat. |
| V3 Session Management | no | No user accounts or web sessions. |
| V4 Access Control | yes (UDS safety + Android components) | Defense-in-depth read-only UDS allowlist (`0x10`, `0x19`, `0x22`, `0x3E`, blocking `0x10 0x02`) in Rust `vag-mobile-core` AND ESP32 `Guard`; `BleTelemetryService` marked `android:exported="false"`. |
| V5 Input Validation | yes | Strict `QrImportUrl` parser (literal RFC1918/link-local/loopback IPv4 only, exact `/profile.vagprofile`, unique 32-hex `t` & 64-hex `sha256`, no HTTP redirects, 16 MiB compressed cap); Rust SHA-256 verification before gunzip + 64 MiB decompressed cap + `schema_version == 1`. |
| V6 Cryptography | yes (integrity) | Rust `sha2 0.10` constant-time hex comparison (`vag-data-profile/src/lib.rs:272-298`); never hand-roll hash/comparison in Kotlin. |

### Known Threat Patterns for Android + BLE + LAN Profile Import
| Pattern | STRIDE | Standard Mitigation |
|---------|--------|---------------------|
| Arbitrary/malicious QR URL triggering SSRF or cleartext external request | Tampering / Info Disclosure | `QrImportUrl.parse()` refuses non-literal-IPv4 hosts and non-private/loopback IPs; `HttpURLConnection.instanceFollowRedirects = false`. |
| Tampered `.vagprofile` or gzip bomb on LAN / file import | Tampering / DoS | 16 MiB compressed download cap in Kotlin + SHA-256 check BEFORE decompression + 64 MiB `MAX_DECOMPRESSED_BYTES` cap in Rust `decode_bundle`. |
| Rogue write/clear UDS frame sent over BLE from companion app | Tampering / Elevation | `vag-mobile-core::encode_request` calls `vag_uds_client::check_read_only` + rejects `0x10 0x02` + caps `<= 64 B`; ESP32 `Guard` enforces independently on-board; UI exposes zero write/clear controls. |
| Exported service hijacking by third-party app on device | Elevation of Privilege | `BleTelemetryService` sets `android:exported="false"`; `android:allowBackup="false"` keeps offline profiles out of cloud backup. |
| Secret transfer token (`?t=`) leaked in Android logs | Info Disclosure | Redact query parameters before any `Log.*` call or UI error message. |

## Sources

### Primary (HIGH confidence)
- Codebase files read verbatim: `crates/data/vag-data-profile/src/{lib,decode}.rs`, `crates/uds/vag-uds-transport/src/link.rs`, `crates/uds/vag-uds-client/src/{lib,dtc,pdu,guard,uds}.rs`, `crates/dash/vag-dash-ble/src/lib.rs`, `crates/dash/vag-dash-fw/src/bin/dash.rs`, `crates/cli/vag-cli-diag/src/export_profile/serve.rs`, `Cargo.toml`, `justfile`, `.github/workflows/ci.yml`, `apps/android/{build.gradle.kts,app/build.gradle.kts,app/src/main/AndroidManifest.xml}`
- crates.io API + `gsd-tools query package-legitimacy check`: `uniffi 0.29.5`, `cargo-ndk 4.1.2`
- Google Maven (`dl.google.com`) & Maven Central (`repo1.maven.org`) `.pom` / `.module` metadata: `compose-bom:2025.05.01`, `activity-compose:1.10.1`, `lifecycle-*-compose:2.9.0`, `core-ktx:1.16.0`, `play-services-code-scanner:16.1.0`, `jna:5.18.1@aar`, `kotlinx-coroutines-android:1.10.2`, `kotlinx-serialization-json:1.8.1`, Kotlin `2.1.21` plugins
- Local macOS toolchain probes: `rustc 1.100.0`, `rustup target list --installed`, Temurin JDK `21.0.12`, `sdkmanager --list` (`ndk;28.2.13676358`), `adb devices -l` (Pixel 9 Pro `caiman_beta`)

### Secondary (MEDIUM confidence)
- Mozilla UniFFI documentation & Rust 2024 release notes (`uniffi 0.29.2+` edition 2024 `#[unsafe(no_mangle)]`, proc-macro library mode, `uniffi.toml` `[bindings.kotlin]`)
- Android Developers documentation (NDK r28 16 KB page alignment, Android 14–16 `FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE` runtime prerequisites, `network_security_config`, ML Kit `play-services-code-scanner 16.1.0`)
- JNA GitHub issues #1618/#1647 (Android 16 KB page-size fix in JNA >= 5.17.0)

## Metadata

**Confidence breakdown:**
- Standard stack: HIGH — every Rust crate, Android NDK package, and Maven/Google Maven version verified directly against live registries and `.module` Kotlin metadata constraints.
- Architecture: HIGH — all wire formats, UDS constants, profile schemas, and firmware behaviors verified verbatim from source files in this worktree.
- Pitfalls: HIGH — all Android 14–17 BLE/FGS, 16 KB ELF/JNA, Kotlin 2.1.21 metadata, and Rust `just check` edge cases identified with concrete preventions.

**Research date:** 2026-12-31
**Valid until:** 2027-01-30 (30 days; toolchain & Gradle versions pinned in repo)
