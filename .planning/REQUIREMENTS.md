# Requirements: vagcan

**Defined:** 2026-12-31
**Core Value:** Safe, read-only, data-driven VAG diagnostics and live telemetry that works on any VAG vehicle from user-supplied diagnostic data — never hardcoding car-specific data and never exposing write services.

## v0.5 Requirements

Requirements for Milestone v0.5 (*Android Auto Telemetry & ESP32 BLE Bridge*). Each maps to a roadmap phase.

### Android Auto PoC & Sideload Verification

- [x] **AAPOC-01**: Minimal Gradle/Kotlin project under `apps/android/` implements `androidx.car.app.CarAppService` (`NAVIGATION` category) with `NavigationTemplate` + `SurfaceCallback` (`ACCESS_SURFACE`) rendering live test graphics (animated canvas / FPS counter).
- [x] **AAPOC-02**: Developer can build and verify the PoC locally on macOS against Android Auto Desktop Head Unit (DHU) via a documented `just` recipe.
- [x] **AAPOC-03**: PoC installs onto Pixel 9 (Android 15/16) via local `adb install` / `adb install -i com.android.vending` without Google Play Console and is verified visible and rendering in Android Auto on the real vehicle (mandatory hardware gate before full UI work).

### ESP32-C3 BLE Transport & Quiet OLED

- [x] **FWBLE-01**: `vag-dash-fw` `notifier` implements rate-aware ride-along batching for `Reading` frames: readings at the fastest active subscription cadence (plus `Priority::Timing`, one-shot `Answer`, and `dashcfg` text) flush immediately with zero added delay, while slower readings buffer and piggyback in the same notification up to `UART_MTU` (244 B) with a bounded fallback deadline if the fastest ECU goes silent — zero wire-format breaking changes to `vag_uds_transport::link`.
- [x] **FWBLE-02**: `vag-dash-fw` supports a host-owned bus ("quiet OLED") session mode triggered over BLE where OLED page polling pauses and the OLED displays an AA/host status screen (yielding 100% CAN budget to the connected host), automatically restoring normal OLED pages on disconnect or session end.
- [x] **FWBLE-03**: All radio `Guard` safety invariants remain enforced (`0x10`/`0x19`/`0x22`/`0x3E` read-only allowlist, road-speed check for session changes, subscription/sweep/walk limits, no raw `slcan` over BLE) and `just fw-ram` stays within budget with static-RAM delta documented.

### Per-Car Profile Export & LAN QR Transfer

- [x] **PROF-01**: `vagcan export-profile <VIN>` compiles a versioned, self-contained, single-source (ODIS or VCDS, never mixed) car profile bundle from `~/.vagcan/` containing vehicle metadata, identified ECU inventory (`units.json` with CAN IDs / `F187` / `F19E`), resolved measurement channels & scaling formulas, ODX-scoped DTC fault dictionary, and optional `dash.toml` pages/alarms.
- [x] **PROF-02**: `vagcan export-profile <VIN> -o <path>` writes the profile bundle atomically to disk with integrity digest and schema version (verified by unit and `trycmd` e2e tests on synthetic fixtures).
- [x] **PROF-03**: `vagcan export-profile <VIN> --qr` serves the profile bundle over a one-shot LAN HTTP server bound to the local network with a per-run 128-bit CSPRNG token, renders the download URL as a UTF-8 QR code directly in the terminal, and shuts down automatically after successful transfer (or timeout/Ctrl-C).

### Android Companion & Rust-Backed BLE Telemetry Engine

- [x] **BLEAPP-01**: Android app imports a car profile via built-in QR scanner (LAN HTTP download with schema/checksum validation) or local file picker and stores it offline on Pixel 9 with zero car-specific data hardcoded in app code.
- [x] **BLEAPP-02**: `ForegroundService` (`connectedDevice`) manages the ESP32-C3 BLE NUS link (`6e400001-...`), executing the Pixel initialization sequence (`connectGatt(TRANSPORT_LE)` → `discoverServices` → `requestMtu(247)` → `CONNECTION_PRIORITY_HIGH` → CCCD notify), `Hello`/`HelloReply` handshake, auto-reconnect, and clean disconnect when Android Auto exits so the board resumes advertising.
- [x] **BLEAPP-03**: Shared Rust core crate compiled for Android (`arm64-v8a`) via `cargo-ndk` + UniFFI wraps `vag-uds-transport::link` framing/reassembly (handling multi-frame coalesced BLE notifications), `vag-uds-client` UDS/DTC helpers, and profile-driven scaling/DTC decoding — exposed to Kotlin with dynamic per-screen subscriptions (20/5/1 Hz) and clean unsubscribe on screen switch.
- [x] **BLEAPP-04**: Companion phone UI displays BLE/profile status, lets the user import/switch profiles, configure pages/channels, and inspect live readings and fault codes on the phone when not projected.

### Custom Android Auto Dashboard UI

- [x] **AAUI-01**: Custom hardware-accelerated dashboard rendered on `NavigationTemplate` `SurfaceCallback` displays bespoke telemetry gauges and charts with smooth 60 fps interpolation on Pixel 9 from 10–20 Hz BLE updates, showing `--` when unanswered (never invented values).
- [x] **AAUI-02**: Driver can switch between multiple telemetry pages (e.g., Engine, Gearbox, Electrical/Temps) via minimal Android Auto action strip controls, triggering dynamic BLE subscription switching.
- [x] **AAUI-03**: Live visual alarms (thresholds and hysteresis from the imported profile) highlight out-of-range channels directly on the dashboard surface.
- [x] **AAUI-04**: Dedicated Stopwatch / acceleration run view (`0–100`, splits) uses a `Priority::Timing` speed subscription with ESP32 `at_ms` timestamps and displays run results on the AA surface.
- [x] **AAUI-05**: Read-only Faults view requests ECU DTCs (`0x19`) via guarded BLE requests and displays decoded fault descriptions from the imported profile (strictly read-only, no fault clearing).

## v0.6+ Future Requirements

Deferred to future milestones. Tracked but not in the current v0.5 roadmap.

### Companion & Telemetry Enhancements

- **FUT-01**: Bidirectional `dashcfg` settings control from the Android companion UI (OLED brightness, page selection, flash save).
- **FUT-02**: Trip CSV/JSONL telemetry recording export and sharing directly from Pixel 9.
- **FUT-03**: Automatic profile selection when multiple car profiles are stored on the phone, matched against live `F187`/VIN identity.

## Out of Scope

Explicitly excluded from v0.5 to protect safety invariants and avoid unnecessary friction.

| Feature | Reason |
|---------|--------|
| Google Play Store publication / Play Console distribution | Personal/enthusiast deployment on Pixel 9; sideloading validated directly via PoC without Play review bureaucracy |
| Any UDS write services (coding, adaptation writes, DTC clearing, flashing) | Permanent read-only safety invariant (`0x10`/`0x19`/`0x22`/`0x3E` allowlist only) |
| Raw `slcan` bridge over BLE | Exposes arbitrary CAN TX over unpaired radio and doubles BLE latency; guarded `Subscribe` + ride-along batching replaces it cleanly |
| Hardcoded vehicle DIDs, scalings, unit names, or part numbers in Kotlin/Rust | Permanent data-driven invariant; all vehicle definitions arrive via `vagcan export-profile` |
| Legacy `aauto-sdk` / `CarActivity` or VAG EXLAP (`aauto-vex-vag`) | Obsolete/broken on Android 14–16 and limited to select MIB2 firmwares; replaced by official `CarAppService` + ESP32 BLE |
| Mixing ODIS and VCDS sources inside one profile | Permanent single-source-per-run invariant |

## Traceability

Which phases cover which requirements. Updated during roadmap creation.

| Requirement | Phase | Status |
|-------------|-------|--------|
| AAPOC-01 | Phase 6 | Complete |
| AAPOC-02 | Phase 6 | Complete |
| AAPOC-03 | Phase 6 | Complete |
| FWBLE-01 | Phase 7 | Complete |
| FWBLE-02 | Phase 7 | Complete |
| FWBLE-03 | Phase 7 | Complete |
| PROF-01 | Phase 8 | Complete |
| PROF-02 | Phase 8 | Complete |
| PROF-03 | Phase 8 | Complete |
| BLEAPP-01 | Phase 9 | Complete |
| BLEAPP-02 | Phase 9 | Complete |
| BLEAPP-03 | Phase 9 | Complete |
| BLEAPP-04 | Phase 9 | Complete |
| AAUI-01 | Phase 10 | Complete |
| AAUI-02 | Phase 10 | Complete |
| AAUI-03 | Phase 10 | Complete |
| AAUI-04 | Phase 10 | Complete |
| AAUI-05 | Phase 10 | Complete |

**Coverage:**
- v0.5 requirements: 18 total
- Mapped to phases: 18
- Unmapped: 0

---
*Requirements defined: 2026-12-31*
*Last updated: 2026-12-31 after v0.5 roadmap creation (Phases 6–10)*
