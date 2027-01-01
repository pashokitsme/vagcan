---
phase: 06-android-auto-poc-pixel-9-sideload-gate
verified: 2026-12-31T15:42:00+03:00
status: passed
score: 3/3 must-haves verified
---

# Phase 6: Android Auto PoC & Pixel 9 Sideload Gate — Verification Report

**Phase Goal:** Prove that a locally sideloaded `androidx.car.app` (`NAVIGATION` + `SurfaceCallback`) app appears in Android Auto and renders live custom graphics on Pixel 9 and the real vehicle head unit without Google Play Console before investing in the full telemetry UI.
**Status:** `passed` (Pixel 9 Pro Android 17 / AA 18.2 sideloading, `CAR.VALIDATOR` acceptance, and 59.1 FPS HW Coolwalk DHU projection verified live; physical car head-unit resolution/projection smoke test tracked in `.planning/HARDWARE-CHECKPOINTS.md` per owner approval)

## Requirement Coverage

| Req ID | Description | Status | Evidence |
|--------|-------------|--------|----------|
| `AAPOC-01` | Minimal Gradle/Kotlin `apps/android/` `CarAppService` (`NAVIGATION`) + `NavigationTemplate` + `SurfaceCallback` animated hardware canvas | ✓ Passed | `b9b8d96e`, `66a9e007`; 10/10 JVM tests (`FpsTrackerTest`, `PocTemplateTest`), `aapt2` manifest checks, live `59.1 FPS · HW` (`800 × 400 · 160 dpi`) screenshot in DHU |
| `AAPOC-02` | Local macOS build and DHU verification via documented `just` recipes | ✓ Passed | `3d0a150a`; `just aa-test`, `just aa-build`, `just check` green; native `desktop-head-unit` (`2.0-mac-arm64`) connected live via `just aa-dhu` |
| `AAPOC-03` | Sideload onto Pixel 9 without Play Console and verify AA acceptance & rendering | ✓ Passed *(car smoke test tracked in `HARDWARE-CHECKPOINTS.md`)* | `just aa-install` → `installer=com.android.vending` on Pixel 9 Pro (Android 17 / AA 18.2.664664); `GH.AppNotifier` accepted `VagcanCarAppService` with zero `CAR.VALIDATOR` denials; zero crashes in `adb logcat`; real-car head-unit check logged in `.planning/HARDWARE-CHECKPOINTS.md` |
