---
phase: 09-android-companion-rust-backed-ble-telemetry-engine
plan: 02
subsystem: android-data-bridge
tags: [kotlin, uniffi, android, qr-import, vagprofile, serialization, ble-subscriptions, junit]
status: complete
requires:
  - phase: 09-android-companion-rust-backed-ble-telemetry-engine
    plan: 01
    provides: "dev.vagcan.mobile UniFFI 0.29.5 Kotlin bindings and arm64-v8a libvag_mobile_core.so"
provides:
  - "MobileCoreBridge interfaces and NativeMobileCore delegating 100% of link framing, BleLinkReassembler, .vagprofile loading, scaling, and DTC decoding to Rust"
  - "network_security_config.xml + strict RFC1918/link-local/loopback QrImportUrl parser with token redaction and bounded 16 MiB ProfileImporter"
  - "Atomic offline ProfileRepository under filesDir/profiles/ with strict VIN validation and Rust SHA-256/schema v1 verification before disk write"
  - "Versioned shared @Serializable DashboardConfig + atomic per-VIN DashboardConfigRepository seeded from DashSeed or proven linear profile channels"
  - "Pure-Kotlin SubscriptionDiffEngine deduplicating multi-slot DIDs to fastest cadence with MAX_SUBSCRIPTIONS=32 and MIN_PERIOD_MS=20 caps"
affects: [09-03, 09-04, 10-android-auto-dashboard]
tech-stack:
  added: []
  patterns:
    - "Interface-decoupled MobileCoreBridge enabling deterministic JVM unit tests without JNA native loading"
    - "App-layer LAN IPv4 / exact-path / unique-query validation paired with no-redirect 16 MiB bounded HttpURLConnection and redactedUrl error hygiene"
    - "Atomic temp-file + fsync + Files.move persistence for profiles/, index.json, and dashboards/<vin>.json"
key-files:
  created:
    - apps/android/app/src/main/res/xml/network_security_config.xml
    - apps/android/app/src/main/java/dev/vagcan/dash/core/MobileCoreBridge.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/core/NativeMobileCore.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/data/QrImportUrl.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/data/ProfileImporter.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/data/ProfileRepository.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/data/DashboardConfig.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/data/DashboardConfigRepository.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/ble/SubscriptionDiffEngine.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/data/QrImportUrlTest.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/data/DashboardConfigTest.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/ble/SubscriptionDiffEngineTest.kt
  modified: []
key-decisions:
  - "Formatted UniFFI MobileCoreException variants into descriptive Kotlin messages inside NativeMobileCore so empty-message Rust unit variants (e.g., ProgrammingSessionForbidden) remain actionable in logs and UI"
  - "Implemented strict IPv4 octet, explicit port, and query parsing on URI.rawAuthority/rawPath/rawQuery in QrImportUrl without Android Uri stubs so JVM unit tests run natively and octal/duplicate/redirect bypasses are rejected"
  - "Emitted Unsubscribe for the previous subId followed by Subscribe with a fresh subId when a DID's requested cadence changes in SubscriptionDiffEngine so board subscription counts never transiently exceed MAX_SUBSCRIPTIONS"
patterns-established:
  - "All profile and dashboard persistence validates VIN against ^[A-Za-z0-9_-]{1,32}$ (rejecting '..') and writes via ProfileRepository.writeAtomically"
  - "All LAN import errors and ParsedImportUrl.toString() surface only redactedUrl, never raw query strings or ?t= transfer tokens"
requirements-completed: [BLEAPP-01, BLEAPP-03, BLEAPP-04]
duration: 5m 14s
completed: 2026-12-31
actuals:
  tokens: 24766
  tasks: 2
  commits: 2
  plan_head_before: 6801eda1efffed69a9b0c081b18620dc44ff24de
  plan_head_after: 2c5e196cd04d34d71bb6f30f4c4ddb4fc5f6e0a6
---

# Phase 9 Plan 02: UniFFI Bridge, LAN/SAF Profile Repository, Shared DashboardConfig & SubscriptionDiffEngine Summary

**Kotlin-to-Rust UniFFI bridge (`MobileCoreBridge`/`NativeMobileCore`), LAN/SAF `.vagprofile` importer and atomic offline `ProfileRepository`, shared `@Serializable DashboardConfig` + `DashboardConfigRepository`, and `SubscriptionDiffEngine` with 21 passing JVM unit tests and clean APK build**

## Performance

- **Duration:** 5m 14s (`2026-12-31T14:57:16Z` → `2026-12-31T15:02:30Z`)
- **Tasks:** 2/2 completed
- **Files created/modified:** 12 files created, 0 modified

## Accomplishments

- Created `MobileCoreBridge` interfaces/domain models and `NativeMobileCore` delegating 100% of link encoding (`encodeHello`, `encodeRequest`, `encodeSubscribe`, `encodeUnsubscribe`, `encodeReadDtcPdu`, `guardLimits`), `BleLinkReassembler`, and `LoadedProfile` (`fromBundleBytes`, catalog queries, `dashSeed`, `decodeReadingPdu`, `decodeDtcPdu`) directly to generated `dev.vagcan.mobile.*` UniFFI bindings with zero duplicated protocol or scaling logic in Kotlin.
- Added `network_security_config.xml`, strict LAN IPv4 `QrImportUrl` validator (allowing only RFC1918, link-local, and loopback IPv4 + explicit port + exact `/profile.vagprofile` + unique 32-hex `t` and 64-hex `sha256`, redacting query params in `redactedUrl` and `toString()`), bounded 16 MiB `ProfileImporter` (`instanceFollowRedirects = false`, `X-Vagcan-Sha256` cross-check, SAF `InputStream` reader), and atomic offline `ProfileRepository` verifying bundles in Rust before persisting under `filesDir/profiles/`.
- Built the shared versioned `@Serializable DashboardConfig` model (`DashboardPage`, `ChannelSlot`, `WidgetStyle`) and `DashboardConfigRepository` persisting per-VIN JSON atomically under `filesDir/dashboards/<vin>.json` and seeding data-driven pages from `DashSeed` (preserving `responseId`, snapped `20`/`5`/`1` Hz cadences, chart bounds, and bound alarms) or up to 4 proven linear channels from the first unit with zero hardcoded car data.
- Built `SubscriptionDiffEngine` deduplicating multi-slot DIDs to the fastest requested cadence, enforcing `MAX_SUBSCRIPTIONS = 32` and `MIN_PERIOD_MS = 20`, emitting minimal `Unsubscribe` / `Subscribe` diffs on page switch or cadence change, and exposing `lookupBySubId` and `clear()` for clean disconnect teardown.

## Task Commits

1. **Task 1:** `80a997c2` — `feat(09-02): add UniFFI mobile bridge, LAN/SAF profile importer, and offline repository`
2. **Task 2:** `2c5e196c` — `feat(09-02): add shared DashboardConfig repository and SubscriptionDiffEngine`

## Verification Evidence

- `just aa-test`: **BUILD SUCCESSFUL** — 5 test suites, **21 tests passed, 0 failed, 0 skipped**:
  - `QrImportUrlTest` (4 tests)
  - `DashboardConfigTest` (4 tests)
  - `SubscriptionDiffEngineTest` (3 tests)
  - `FpsTrackerTest` (8 tests)
  - `PocTemplateTest` (2 tests)
- `just aa-build`: **BUILD SUCCESSFUL** — compiled all Kotlin sources cleanly against generated `dev.vagcan.mobile.*` UniFFI bindings and packaged `apps/android/app/build/outputs/apk/debug/app-debug.apk`.

## Decisions Made

- Mapped UniFFI `MobileCoreException` variants to descriptive Kotlin error messages inside `NativeMobileCore` while validating uint8/uint16 argument bounds prior to FFI conversion.
- Parsed `URI.rawAuthority`, `rawPath`, and `rawQuery` directly in `QrImportUrl` without Android `Uri` stubs so JVM unit tests run natively and leading-zero octets, bad ports, duplicate query keys, userinfo, and fragments are uniformly rejected without leaking `?t=`.
- Modeled cadence changes in `SubscriptionDiffEngine` as `Unsubscribe(oldSubId)` + `Subscribe(newSubId)` so `toUnsubscribe` executes before `toSubscribe` and board live subscription counts never transiently exceed `MAX_SUBSCRIPTIONS`.

## Deviations from Plan

None - plan executed exactly as written.

## Known Stubs

None.

## Threat Flags

None (all security mitigations `T-09-04`, `T-09-05`, and `T-09-SC-02` implemented and unit-tested).

## Next Phase Readiness

- Plan `09-03` (`BleTelemetryService`, `GattOperationQueue`, `IdleLeaseController`, `TelemetryStore`, `VagcanApp`, `AndroidManifest.xml`, and `VagcanCarSession` hooks) can now consume `MobileCoreBridge`/`NativeMobileCore`, `ProfileRepository`, `DashboardConfigRepository`, and `SubscriptionDiffEngine` directly.

## Self-Check: PASSED
