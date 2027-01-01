---
phase: "06"
slug: "android-auto-poc-pixel-9-sideload-gate"
status: draft
nyquist_compliant: false
wave_0_complete: false
created: "2026-12-31"
---

# Phase 06 — Validation Strategy

> Per-phase validation contract for feedback sampling during execution.

---

## Test Infrastructure

| Property | Value |
|----------|-------|
| **Framework** | JUnit `4.13.2` (Android JVM unit tests via `./gradlew testDebugUnitTest`) + existing Rust workspace suite (`just check`) |
| **Config file** | `apps/android/app/build.gradle.kts` (`testOptions { unitTests.isReturnDefaultValues = true }`) — created in Plan 06-01 Task 1 |
| **Quick run command** | `just aa-test` (or `JAVA_HOME="$(/usr/libexec/java_home -v 21)" ANDROID_HOME="/opt/homebrew/share/android-commandlinetools" bash -c 'cd apps/android && ./gradlew testDebugUnitTest'`) |
| **Full suite command** | `just aa-test && just aa-build && just check` |
| **Estimated runtime** | ~15 seconds (`aa-test` + `aa-build` incremental) / ~90 seconds (with full Rust `just check`) |

---

## Sampling Rate

- **After every task commit:** Run the task's `<automated>` verification command (`./gradlew testDebugUnitTest` / `just aa-test` + `assembleDebug`)
- **After every plan wave:** Run `just aa-test && just aa-build && just check`
- **Before `/gsd-verify-work`:** Full automated suite green AND mandatory DHU 2.0 + Pixel 9 real-vehicle hardware gate passed
- **Max feedback latency:** 90 seconds

---

## Per-Task Verification Map

| Task ID | Plan | Wave | Requirement | Threat Ref | Secure Behavior | Test Type | Automated Command | File Exists | Status |
|---------|------|------|-------------|------------|-----------------|-----------|-------------------|-------------|--------|
| 06-01-01 | 01 | 1 | AAPOC-01 | T-06-01, T-06-02, T-06-03, T-06-SC-01 | Gradle 8.13 zip SHA-256 verified before wrapper generation; `android:allowBackup="false"`; `.gitignore` excludes `local.properties`/keystores/build; merged manifest exposes required AA permissions/metadata and locked SDK targets | build + manifest inspection | `JAVA_HOME="$(/usr/libexec/java_home -v 21)" ANDROID_HOME="/opt/homebrew/share/android-commandlinetools" ANDROID_SDK_ROOT="/opt/homebrew/share/android-commandlinetools" bash -euo pipefail -c 'cd apps/android; ./gradlew assembleDebug; AAPT="/opt/homebrew/share/android-commandlinetools/build-tools/36.0.0/aapt2"; APK="app/build/outputs/apk/debug/app-debug.apk"; BADGING="$("$AAPT" dump badging "$APK")"; MANIFEST="$("$AAPT" dump xmltree --file AndroidManifest.xml "$APK")"; grep -q "name=.dev.vagcan.dash." <<<"$BADGING"; grep -q "application-label:.vagcan." <<<"$BADGING"; grep -q "sdkVersion:.29." <<<"$BADGING"; grep -q "targetSdkVersion:.35." <<<"$BADGING"; grep -q "androidx.car.app.ACCESS_SURFACE" <<<"$MANIFEST"; grep -q "androidx.car.app.NAVIGATION_TEMPLATES" <<<"$MANIFEST"; grep -q "androidx.car.app.category.NAVIGATION" <<<"$MANIFEST"; grep -q "com.google.android.gms.car.application" <<<"$MANIFEST"; grep -q "androidx.car.app.minCarApiLevel" <<<"$MANIFEST"'` | ❌ W1 | ⬜ pending |
| 06-01-02 | 01 | 1 | AAPOC-01 | T-06-01 | `PocNavigationScreen.buildPocTemplate()` satisfies AOSP non-empty `ActionStrip` invariant (negative control confirms omission throws); `FpsTracker` guards zero/non-increasing timestamps; `PocSurfaceRenderer` formats resolution/FPS cleanly | unit (JVM) | `JAVA_HOME="$(/usr/libexec/java_home -v 21)" ANDROID_HOME="/opt/homebrew/share/android-commandlinetools" ANDROID_SDK_ROOT="/opt/homebrew/share/android-commandlinetools" bash -euo pipefail -c 'cd apps/android; ./gradlew testDebugUnitTest assembleDebug'` | ❌ W1 | ⬜ pending |
| 06-02-01 | 02 | 2 | AAPOC-02 | T-06-04 | `justfile` `aa-*` recipes quote all paths under `set -euo pipefail`, strictly validate `aa-install` `mode` (`vending\|plain`), and leave Rust CI `just check` green | integration + regression | `just aa-test && just aa-build && just --list \| grep -q "aa-install" && just --list \| grep -q "aa-dhu" && just check` | ✅ Existing (`justfile`) | ⬜ pending |
| 06-02-02 | 02 | 2 | AAPOC-02 | T-06-05, T-06-SC-02 | Official `sdkmanager "extras;google;auto"` binary installed with scoped `xattr` unquarantine; Rosetta 2 invocation exits `< 126` with real DHU CLI usage flags | smoke (CLI binary) | `bash -euo pipefail -c 'SDK_ROOT="$(just _aa-sdk)"; DHU="$SDK_ROOT/extras/google/auto/desktop-head-unit"; test -x "$DHU"; rc=0; OUT="$("$DHU" --help 2>&1)" \|\| rc=$?; [ "$rc" -lt 126 ]; grep -qE "Usage:\|--config\|--adb\|--usb" <<<"$OUT"; test -f apps/android/app/build/outputs/apk/debug/app-debug.apk'` | ❌ W2 (SDK install) | ⬜ pending |
| 06-02-03 | 02 | 2 | AAPOC-02, AAPOC-03 | T-06-06 | Loopback-only `adb forward tcp:5277` during DHU session; read-only PoC APK sideloaded onto Pixel 9 verified in Customize Launcher, DHU 2.0, and real vehicle head unit | manual-only (hardware gate) | `just aa-install` + `just aa-dhu` + real vehicle projection (`checkpoint:human-verify`) | N/A (hardware) | ⬜ pending |

*Status: ⬜ pending · ✅ green · ❌ red · ⚠️ flaky*

---

## Wave 0 Requirements

Greenfield Android module bootstrapped in Plan `06-01` Task 1–2 (no pre-existing Android test harness in repo):

- [ ] `apps/android/` Gradle 8.13 project scaffold (`gradlew`, `gradle-wrapper.jar`, `settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts`) — created in Plan 06-01 Task 1
- [ ] `apps/android/app/src/test/java/dev/vagcan/dash/car/FpsTrackerTest.kt` — unit tests for rolling FPS window, non-increasing timestamp guard, reset, and `PocSurfaceRenderer` readout formatting (`AAPOC-01`) — created in Plan 06-01 Task 2
- [ ] `apps/android/app/src/test/java/dev/vagcan/dash/car/PocTemplateTest.kt` — unit tests for `PocNavigationScreen.buildPocTemplate()` and negative control for AOSP `NavigationTemplate` missing-`ActionStrip` `IllegalStateException` (`AAPOC-01`) — created in Plan 06-01 Task 2

---

## Manual-Only Verifications

| Behavior | Requirement | Why Manual | Test Instructions |
|----------|-------------|------------|-------------------|
| Live animated `SurfaceCallback` canvas, FPS (~60 fps, `HW`/`SW`), and resolution/DPI render cleanly in local macOS DHU 2.0 with zero crash on app switch / exit | AAPOC-02 | Requires interactive GUI DHU window + Pixel 9 Android Auto Head Unit Server over ADB | Enable Android Auto Developer Mode on Pixel 9 → Start Head Unit Server → run `just aa-dhu` on macOS → launch `vagcan` → verify smooth animation, FPS, `width × height` + DPI, app switching, and clean `adb logcat -d -s AndroidRuntime` |
| Sideloaded `dev.vagcan.dash` (`vagcan`) via `just aa-install` (`-i com.android.vending`, plus optional `plain` baseline) appears in Android Auto Customize Launcher and renders live graphics on the real vehicle head unit without Google Play Console | AAPOC-03 | Physical Pixel 9 (Android 15/16 `CAR.VALIDATOR`) + real VAG vehicle head unit hardware gate | Run `just aa-install`, confirm `installer=com.android.vending`, verify `vagcan` in Android Auto Customize Launcher, connect Pixel 9 to vehicle head unit, launch `vagcan`, record resolution/DPI/FPS/`HW` or `SW`, and capture `CAR.VALIDATOR` logcat if blocked |

---

## Validation Sign-Off

- [x] All automated tasks (`06-01-01`, `06-01-02`, `06-02-01`, `06-02-02`) have runnable `<automated>` verify commands
- [x] Sampling continuity: no 3 consecutive tasks without automated verify (4 automated tasks followed by 1 blocking end-of-phase hardware checkpoint)
- [x] Wave 0 / greenfield test files explicitly scoped into Plan 06-01 Tasks 1–2
- [x] No watch-mode flags in any verify command
- [x] Feedback latency <= 90s
- [ ] `nyquist_compliant: true` set in frontmatter (to be updated upon phase verification)

**Approval:** pending
