# Phase 9: Android Companion & Rust-Backed BLE Telemetry Engine - Context

**Gathered:** 2026-12-31
**Status:** Ready for planning

<domain>
## Phase Boundary

Build the shared Rust mobile core (`cargo-ndk` `arm64-v8a` + UniFFI wrapping `vag-uds-transport::link`, `vag-uds-client`, and `vag-data-profile`), the Pixel 9 `ForegroundService (connectedDevice)` BLE NUS telemetry engine, offline QR/file/URL `.vagprofile` import, and the Kotlin + Jetpack Compose companion phone UI (with page/channel editor, live readings, and read-only faults) inside `apps/android/` — 100% Gradle CLI / `just`-driven with zero Android Studio dependency.

</domain>

<decisions>
## Implementation Decisions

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

### Agent's Discretion
- Exact Rust mobile bridge crate path (e.g. `crates/mobile/vag-mobile-core` or `apps/android/rust-core`, either in workspace or excluded from default `cargo test --workspace` if cdylib/uniffi flags conflict with host tests — prefer clean host-testable workspace crate so `cargo test` tests the UniFFI API directly on macOS!).
- Exact UniFFI version (`0.28` / `0.29`, proc-macro mode vs UDL — proc-macro mode avoids separate `.udl` drift!) and Kotlin JNA binding generation flow via `just aa-rust`.
- Exact Android NDK version (`ndk;27.x` LTS via `sdkmanager`) and Kotlin/Compose BOM versions compatible with AGP `8.13.2` + Kotlin `2.1.21` + JDK 21.

</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Project & Milestone Specs
- `.planning/PROJECT.md` — v0.5 milestone goal and permanent `vagcan` invariants
- `.planning/REQUIREMENTS.md` — `BLEAPP-01`, `BLEAPP-02`, `BLEAPP-03`, `BLEAPP-04` and downstream `AAUI-01..05`
- `.planning/ROADMAP.md` — Phase 9 goal, success criteria, and Pixel 9 + ESP32-C3 hardware checkpoint
- `AGENTS.md` — Mandatory safety rules, commit conventions (`Assisted-By:`), `just` recipes, formatting (`rustfmt.toml`)

### Upstream Phase 6, 7 & 8 Artifacts
- `apps/android/` — Existing Phase 6 Gradle 8.13 / AGP 8.13.2 / Kotlin 2.1.21 / `androidx.car.app:1.7.0` project (`dev.vagcan.dash`, `minSdk 29`, `compileSdk 36`, `targetSdk 35`)
- `crates/data/vag-data-profile/src/lib.rs` & `decode.rs` — Phase 8 pure-Rust `CarProfile` schema, gzip-JSON codec, SHA-256 verification, measurement scaling, and DTC lookup
- `crates/uds/vag-uds-transport/src/link.rs` — Framed UDS binary protocol (`Hello`, `Request`, `Answer`, `Subscribe`, `Unsubscribe`, `Reading`, `Reassembler`)
- `crates/uds/vag-uds-client/src/dtc.rs` & `guard.rs` — UDS DTC parsing and board-side radio guard caps (`MAX_SUBSCRIPTIONS = 32`, `MIN_PERIOD_MS = 20`, `MAX_REQUEST_BYTES = 64`)
- `crates/dash/vag-dash-ble/src/lib.rs` — Reference laptop BLE NUS client (`NUS_SERVICE`, `NUS_RX`, `NUS_TX`, `BOARD_NAME = "vagcan-dash"`, `WRITE_CHUNK = 180`)
- `crates/cli/vag-cli-diag/src/export_profile/serve.rs` — Exact QR URL contract (`/profile.vagprofile?t=<32-hex>&sha256=<64-hex>`)
- `justfile` — Existing `aa-build`, `aa-test`, `aa-install`, `aa-dhu` recipes

</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Assets
- `crates/data/vag-data-profile`: Already pure-Rust, C-free (`serde`, `serde_json`, `flate2` `rust_backend`, `sha2 0.10`), ready to embed directly in Android `arm64-v8a` via `cargo-ndk`!
- `crates/uds/vag-uds-transport`: Already `no_std` + `alloc` pure Rust (`link::encode`, `link::Reassembler`, `link::Message`), zero platform deps!
- `crates/uds/vag-uds-client`: Already `no_std` + `alloc` pure Rust (`dtc` parsing, `READ_ONLY_ALLOWLIST`), zero platform deps!
- `rustup` already has `aarch64-linux-android` installed on this Mac; `justfile` already has `_aa-java` (JDK 21) and `_aa-sdk` (`/opt/homebrew/share/android-commandlinetools`).

### Established Patterns
- Phase 6 established Gradle 8.13 + AGP 8.13.2 + Kotlin 2.1.21 + JDK 21 + `dev.vagcan.dash` (`minSdk 29`, `compileSdk 36`, `targetSdk 35`) with 0-warning headless CLI builds via `just aa-build` / `just aa-test`.
- Phase 7 established automatic quiet-OLED on `>= 1` BLE `Subscribe` and ride-along batching returning multiple concatenated `vag_uds_transport::link` frames in one `<= 244 B` BLE notification.
- Phase 8 established exact QR URL `/profile.vagprofile?t=<32-hex>&sha256=<64-hex>` serving gzip-JSON `.vagprofile` verified by SHA-256.

### Integration Points
- New Rust UniFFI bridge crate → `.so` (`apps/android/app/src/main/jniLibs/arm64-v8a/libvag_mobile_core.so`) + generated Kotlin bindings (`apps/android/app/src/main/java/...`) via `just aa-rust`.
- `apps/android/app/build.gradle.kts`: Add Jetpack Compose (Kotlin 2.1 Compose Compiler plugin), Material 3, Coroutines, `play-services-code-scanner`, JNA (`net.java.dev.jna:jna:...@aar`), and unit tests.
- `apps/android/app/src/main/AndroidManifest.xml`: Add `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS`, `INTERNET`, `networkSecurityConfig`, and `BleTelemetryService`.

</code_context>

<specifics>
## Specific Ideas

- User confirmed: **100% Kotlin + Jetpack Compose, zero Android Studio dependency**, and **Rust shared core via `cargo-ndk` + UniFFI** right away (no duplicated protocol/formula decoder in Kotlin).
- Shared page/channel model created in Phase 9 feeds directly into Phase 10's Compose-on-`VirtualDisplay` Android Auto dashboard.

</specifics>

<deferred>
## Deferred Ideas

- Android Auto custom dashboard rendering (gauges, charts, alarms, stopwatch, faults on `SurfaceCallback`) — Phase 10 (`AAUI-01..05`).
- Bidirectional `dashcfg` OLED settings editor from phone — Future (`FUT-01`).
- Trip CSV/JSONL recording export from phone — Future (`FUT-02`).

### Reviewed Todos (not folded)
- `2026-12-05-replace-synthetic-sim-demos-with-real-car-captures-and-fill.md` — v0.4 README documentation media todo; unrelated to Phase 9.

</deferred>

---

*Phase: 09-android-companion-rust-backed-ble-telemetry-engine*
*Context gathered: 2026-12-31*
