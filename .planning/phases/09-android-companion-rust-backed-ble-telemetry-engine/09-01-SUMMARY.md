---
phase: 09-android-companion-rust-backed-ble-telemetry-engine
plan: 01
subsystem: mobile-core
tags: [rust, uniffi, android-ndk, cargo-ndk, jna, compose, uds, ble, vagprofile]
status: complete
requires:
  - phase: 06-android-auto-project-setup-and-projection-proof-of-concept
    provides: "apps/android Gradle 8.13 / AGP 8.13.2 / Kotlin 2.1.21 / JDK 21 scaffold"
  - phase: 07-esp32-c3-ble-ride-along-telemetry-transport
    provides: "vag_uds_transport::link framed protocol & coalesced BLE reading batches"
  - phase: 08-per-car-profile-export-and-qr-lan-transfer
    provides: "vag-data-profile pure-Rust CarProfile schema v1, gzip-JSON + SHA-256 codec, scaling, DTC lookup"
provides:
  - "vag-uds-client pure no_std parse_rdbi_pdu and parse_dtc_by_status_mask_pdu exports (0 B fw-ram delta)"
  - "crates/mobile/vag-mobile-core UniFFI 0.29.5 cdylib+rlib workspace crate (link framing, read-only guard, BleLinkReassembler, LoadedProfile)"
  - "Reproducible just _aa-ndk (ndk;28.2.13676358) and just aa-rust (cargo-ndk 4.1.2 + uniffi-bindgen) build pipeline"
  - "16 KB ELF-aligned arm64-v8a libvag_mobile_core.so + Kotlin UniFFI bindings packaged uncompressed with JNA 5.18.1@aar and Compose BOM 2025.05.01"
affects: [09-02, 09-03, 10-android-auto-dashboard]
tech-stack:
  added:
    - "uniffi 0.29.5 (proc-macro scaffolding + bindgen-gated CLI)"
    - "cargo-ndk 4.1.2 + Android NDK r28 (ndk;28.2.13676358)"
    - "net.java.dev.jna:jna:5.18.1@aar (16 KB page-size aligned)"
    - "Kotlin 2.1.21 Compose + Serialization plugins, Compose BOM 2025.05.01, kotlinx-serialization-json 1.8.1, kotlinx-coroutines-android 1.10.2, play-services-code-scanner 16.1.0"
  patterns:
    - "Opaque UniFFI Arc objects (LoadedProfile, BleLinkReassembler) with poisoned-mutex recovery and zero duplicated wire parsing in Kotlin"
    - "Generated Android native artifacts (jniLibs/, generated/uniffi/) gitignored and regenerated deterministically by just aa-rust"
key-files:
  created:
    - crates/mobile/vag-mobile-core/Cargo.toml
    - crates/mobile/vag-mobile-core/uniffi.toml
    - crates/mobile/vag-mobile-core/src/lib.rs
    - crates/mobile/vag-mobile-core/src/profile.rs
    - crates/mobile/vag-mobile-core/src/bin/uniffi_bindgen.rs
  modified:
    - Cargo.toml
    - crates/uds/vag-uds-client/src/pdu.rs
    - crates/uds/vag-uds-client/src/lib.rs
    - justfile
    - .gitignore
    - apps/android/build.gradle.kts
    - apps/android/app/build.gradle.kts
key-decisions:
  - "Exposed pure no_std parse_rdbi_pdu and parse_dtc_by_status_mask_pdu in vag-uds-client with zero statics (verified 0 B ESP32-C3 static-RAM delta)"
  - "Placed vag-mobile-core inside the Rust workspace with vag-uds-client default-features = false and bindgen-gated uniffi-bindgen so macOS host tests and just check stay green without dragging vag-data-labels/rayon into Android .so"
  - "Passed --no-format to uniffi-bindgen generate and redirected sdkmanager install output to stderr in _aa-ndk so just aa-rust runs cleanly with zero ktlint warnings or captured-path pollution"
patterns-established:
  - "just aa-build and just aa-test depend on just aa-rust, guaranteeing 16 KB-aligned libvag_mobile_core.so and fresh dev.vagcan.mobile Kotlin bindings before Gradle tasks execute"
requirements-completed: [BLEAPP-03]
duration: 13m 26s
completed: 2026-12-31
actuals:
  tokens: 12845
  tasks: 2
  commits: 2
  plan_head_before: 1fed1070d6cdf4fc302f18db68ef92a0190be9af
  plan_head_after: 7037a3a0b1eff827b39a57efa5fa26f092e8f471
---

# Phase 9 Plan 01: Shared Rust Mobile Core & Android NDK/UniFFI Pipeline Summary

**Shared UniFFI `0.29.5` Rust mobile core (`vag-mobile-core`) wrapping pure `no_std` UDS PDU helpers, read-only `link` framing/reassembly, and `.vagprofile` decoding, compiled to a 16 KB ELF-aligned `arm64-v8a` `.so` with Kotlin bindings and Compose/JNA Gradle packaging**

## Performance

- **Duration:** 13m 26s (`2026-12-31T14:42:13Z` → `2026-12-31T14:55:39Z`)
- **Tasks:** 2/2 completed
- **Files created/modified:** 12 files (5 created, 7 modified)

## Accomplishments

- Exposed thin pure `no_std` `parse_rdbi_pdu` and `parse_dtc_by_status_mask_pdu` helpers in `vag-uds-client` with full positive/negative/NRC-`0x78`/truncation unit tests and verified exact **0 B** ESP32-C3 static-RAM delta across both firmware builds (`dash, ble`: `138352 B` static / `157676 B` stack; `dash, no-ble`: `128804 B` static / `189112 B` stack).
- Created workspace member `crates/mobile/vag-mobile-core` (`crate-type = ["cdylib", "rlib"]`, `uniffi = "0.29.5"`, `vag-uds-client` `default-features = false`, `bindgen`-gated `uniffi-bindgen`) exporting read-only allowlist-guarded `link` encoders (`encode_hello`, `encode_request`, `encode_subscribe`, `encode_unsubscribe`, `encode_read_dtc_pdu`), `guard_limits`, stateful `BleLinkReassembler` (coalesced multi-frame BLE notifications, split chunks, `HelloReply` `plan_id`, `BROKEN_FRAME` resync, `reset`), and immutable `LoadedProfile` (SHA-256 + `schema_version = 1` + bounded gunzip, unit/channel catalog queries, `dash_seed` with resolved `response_id`, multi-field Linear/Enum/Anchor + `dash.toml` fallback `decode_reading_pdu`, and ODX/VCDS `decode_dtc_pdu` returning raw hex for unknown codes).
- Added `_aa-ndk` (auto-provisioning `ndk;28.2.13676358` under JDK 21) and `aa-rust` (auto-provisioning `cargo-ndk 4.1.2`, compiling `arm64-v8a` `libvag_mobile_core.so`, and generating Kotlin bindings under `apps/android/app/src/generated/uniffi/kotlin/dev/vagcan/mobile/`), gitignored generated artifacts, wired `aa-build`/`aa-test` to depend on `aa-rust`, and configured Gradle with Kotlin `2.1.21` Compose/Serialization plugins, Compose BOM `2025.05.01`, `net.java.dev.jna:jna:5.18.1@aar`, `kotlinx-serialization-json:1.8.1`, `kotlinx-coroutines-android:1.10.2`, `play-services-code-scanner:16.1.0`, and `useLegacyPackaging = false`.

## Task Commits

1. **Task 1 (tracer):** `6ee4e798` — `feat(09-01): add vag-mobile-core UniFFI crate and pure UDS PDU helpers`
2. **Task 2:** `7037a3a0` — `build(09-01): wire Android NDK r28 cargo-ndk, UniFFI bindings, and Compose/JNA Gradle config`

## Verification Evidence

- `cargo test -p vag-uds-client`: **281 passed** (4 suites)
- `cargo test -p vag-mobile-core`: **5 passed** (2 suites)
- `just check </dev/null`: **PASSED** (all 9 CI jobs: `fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `research-check`, `fw-check`, `fw-ram`, `dead-code`)
- `just fw-ram </dev/null` delta: **0 B** (`dash, ble`: `138352 B` → `138352 B`, stack `157676 B`; `dash, no-ble`: `128804 B` → `128804 B`, stack `189112 B`)
- `just aa-rust && just aa-test && just aa-build`: **BUILD SUCCESSFUL**
- `llvm-objdump -p apps/android/app/src/main/jniLibs/arm64-v8a/libvag_mobile_core.so`: all 4 `LOAD` segments aligned at `align 2**14` (16 KB)
- `unzip -v apps/android/app/build/outputs/apk/debug/app-debug.apk`: packages `lib/arm64-v8a/libvag_mobile_core.so` (`1281096 B`, `Stored`) and `lib/arm64-v8a/libjnidispatch.so` (`176520 B`, `Stored`) uncompressed
- Generated Kotlin binding verified at `apps/android/app/src/generated/uniffi/kotlin/dev/vagcan/mobile/vag_mobile_core.kt`

## Decisions Made

- Used `UnitAddress::from_request(ch.unit)` as a clean standard-protocol fallback if a `DashChannel`'s `unit` is absent from `profile.units` when mapping `DashSeedChannel.response_id`.
- Passed `--no-format` to `uniffi-bindgen generate` so `just aa-rust` stays warning-free without requiring `ktlint`, and redirected `sdkmanager` stdout to stderr inside `_aa-ndk` so `ndk_home="$(just _aa-ndk)"` captures only the resolved NDK directory.

## Deviations from Plan

None - plan executed as written (only minor build-hygiene refinements: `--no-format` on `uniffi-bindgen` and stderr redirection on `sdkmanager` inside `_aa-ndk`).

## Known Stubs

None.

## Next Phase Readiness

- Wave 2 plans (`09-02` BLE NUS ForegroundService + Profile Import/Storage + `DashboardConfig`) and Wave 3 (`09-03` Compose companion UI) can now call `dev.vagcan.mobile.*` UniFFI bindings directly with verified 16 KB `arm64-v8a` packaging and `just aa-test` / `just aa-build`.

## Self-Check: PASSED
