---
phase: 06-android-auto-poc-pixel-9-sideload-gate
plan: 01
subsystem: android-auto
tags: [android-auto, androidx-car-app, gradle, kotlin, surface-callback, navigation-template, junit]

# Dependency graph
requires: []
provides:
  - Standalone `apps/android/` Gradle 8.13 + AGP 8.13.2 + Kotlin 2.1.21 Android Auto PoC project (`dev.vagcan.dash`, label `vagcan`, SDK 29/35/36)
  - `VagcanCarAppService` (`NAVIGATION` category) + `VagcanCarSession` + `PocNavigationScreen` (`NavigationTemplate` with minimal 1-item no-op `ActionStrip`)
  - Synchronized 60 fps `PocSurfaceRenderer` (`Surface.lockHardwareCanvas()` with first-frame-only `lockCanvas(null)` fallback and join-before-release teardown) + pure-Kotlin `FpsTracker`
  - JVM unit test suite (`FpsTrackerTest` and `PocTemplateTest`) passing under `./gradlew testDebugUnitTest`
  - `.gitignore` rules for `apps/android/` Gradle build outputs and keystores while keeping `gradle-wrapper.jar` tracked
affects:
  - 06-02 (justfile aa-* recipes, DHU 2.0 provisioning, Pixel 9 + real-vehicle sideload gate)
  - 09-android-companion-and-rust-backed-ble-telemetry-engine
  - 10-custom-android-auto-dashboard-ui

# Actuals (#2632, #3968)
actuals:
  tokens: 11790
  tasks: 2
  commits: 2
plan_head_before: a125923225619da1a8306cf4b475e313ca6b46c4
plan_head_after: 66a9e0077b5567735919dc90842ccb300cb78562

# Tech tracking
tech-stack:
  added:
    - Gradle 8.13 wrapper (`apps/android/gradlew`, `gradle-wrapper.jar`)
    - Android Gradle Plugin 8.13.2
    - Kotlin Gradle Plugin 2.1.21 (JVM target 21)
    - androidx.car.app:app 1.7.0
    - androidx.car.app:app-projected 1.7.0
    - junit:junit 4.13.2
  patterns:
    - Session-scoped `DefaultLifecycleObserver` registering/clearing `SurfaceCallback` once via `AppManager`
    - Dedicated 60 fps daemon render thread with monitor held only during lock/draw/post (never across `LockSupport.parkNanos`) and thread-join-before-`surface.release()` teardown
    - First-frame-only `lockHardwareCanvas()` to `lockCanvas(null)` fallback preventing HWUI/CPU BufferQueue producer mixing
    - Pure-Kotlin companion formatters + `FpsTracker` decoupled from Android framework for fast JVM unit testing

key-files:
  created:
    - apps/android/gradlew
    - apps/android/gradlew.bat
    - apps/android/gradle/wrapper/gradle-wrapper.jar
    - apps/android/gradle/wrapper/gradle-wrapper.properties
    - apps/android/gradle.properties
    - apps/android/settings.gradle.kts
    - apps/android/build.gradle.kts
    - apps/android/app/build.gradle.kts
    - apps/android/app/src/main/AndroidManifest.xml
    - apps/android/app/src/main/res/xml/automotive_app_desc.xml
    - apps/android/app/src/main/res/values/strings.xml
    - apps/android/app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml
    - apps/android/app/src/main/res/drawable/ic_launcher_background.xml
    - apps/android/app/src/main/res/drawable/ic_launcher_foreground.xml
    - apps/android/app/src/main/java/dev/vagcan/dash/MainActivity.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/VagcanCarAppService.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/VagcanCarSession.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/PocNavigationScreen.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/FpsTracker.kt
    - apps/android/app/src/main/java/dev/vagcan/dash/car/PocSurfaceRenderer.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/car/FpsTrackerTest.kt
    - apps/android/app/src/test/java/dev/vagcan/dash/car/PocTemplateTest.kt
  modified:
    - .gitignore

key-decisions:
  - "Locked applicationId dev.vagcan.dash, label vagcan, minSdk 29, compileSdk 36, targetSdk 35, and versionName 0.5.0-poc per D-04."
  - "Used compile-time ARGB integer constant for PocSurfaceRenderer background color so companion formatters have zero android.graphics.Color static-init side effects on JVM unit tests."
  - "Attached a single no-op custom Action ('vagcan', never Action.APP_ICON) to NavigationTemplate ActionStrip to satisfy AOSP NavigationTemplate.Builder.build() while honoring D-02's clutter-free surface."

patterns-established:
  - "Android Auto host builds under OpenJDK 21 (/usr/libexec/java_home -v 21) with Android SDK 36; gradle.properties stays free of machine-specific paths."
  - "No car-specific data, no Compose/AppCompat/BLE dependencies, and no UDS write services in apps/android/."

requirements-completed:
  - AAPOC-01

coverage:
  - id: D1
    description: "Standalone apps/android/ Gradle 8.13 project compiles app-debug.apk (dev.vagcan.dash, label vagcan, minSdk 29, compileSdk 36, targetSdk 35) with verified CarAppService NAVIGATION manifest and automotive_app_desc.xml"
    requirement: "AAPOC-01"
    verification:
      - kind: integration
        ref: "cd apps/android && ./gradlew assembleDebug + aapt2 dump badging/xmltree assertions on app-debug.apk"
        status: pass
    human_judgment: false
  - id: D2
    description: "PocNavigationScreen builds a valid NavigationTemplate with mandatory 1-item no-op ActionStrip and negative control verifies omitting ActionStrip throws IllegalStateException"
    requirement: "AAPOC-01"
    verification:
      - kind: unit
        ref: "apps/android/app/src/test/java/dev/vagcan/dash/car/PocTemplateTest.kt"
        status: pass
    human_judgment: false
  - id: D3
    description: "FpsTracker rolling-window cadence/reset/monotonic guards and PocSurfaceRenderer resolution/FPS readout formatting verified on JVM; hardware-canvas SurfaceCallback loop wired to VagcanCarSession lifecycle"
    requirement: "AAPOC-01"
    verification:
      - kind: unit
        ref: "apps/android/app/src/test/java/dev/vagcan/dash/car/FpsTrackerTest.kt"
        status: pass
    human_judgment: false

# Metrics
duration: 6min
completed: 2026-12-31
status: complete
---

# Phase 6 Plan 01: Android Auto PoC Scaffold & SurfaceRenderer Summary

**Standalone `apps/android/` Gradle 8.13 + Kotlin 2.1.21 Android Auto `NAVIGATION` `CarAppService` (`dev.vagcan.dash`) with synchronized 60 fps hardware-canvas `PocSurfaceRenderer`, rolling `FpsTracker`, and 10 passing JVM unit tests**

## Performance

- **Duration:** 6 min
- **Started:** 2026-12-31T12:12:55Z
- **Completed:** 2026-12-31T12:18:35Z
- **Tasks:** 2
- **Files modified:** 23 (22 created, 1 modified)

## Accomplishments
- Bootstrapped and SHA-256 verified the official Gradle 8.13 wrapper under `apps/android/` and configured AGP 8.13.2 + Kotlin 2.1.21 + `androidx.car.app:app:1.7.0` + `app-projected:1.7.0` targeting `compileSdk = 36`, `targetSdk = 35`, `minSdk = 29`, `applicationId = dev.vagcan.dash`, label `vagcan`.
- Packaged and verified `app-debug.apk` with `aapt2 dump badging` and `aapt2 dump xmltree`, confirming `ACCESS_SURFACE`, `NAVIGATION_TEMPLATES`, `category.NAVIGATION`, `com.google.android.gms.car.application` (`@xml/automotive_app_desc` with `<uses name="template" />`), `minCarApiLevel=1`, `allowBackup=false`, and adaptive vector launcher icon.
- Implemented `FpsTracker` (pure-Kotlin rolling 1 s window with monotonic timestamp protection) and `PocSurfaceRenderer` (dedicated daemon thread at 60 fps with `lockHardwareCanvas()` + first-frame-only `lockCanvas(null)` fallback, safe `stableArea`/`visibleArea` inset handling, and thread-join-before-`surface.release()` teardown), bound once in `VagcanCarSession` via `DefaultLifecycleObserver`.
- Verified 10/10 JVM unit tests (`FpsTrackerTest` + `PocTemplateTest`, including the AOSP missing-`ActionStrip` `IllegalStateException` negative control) via `./gradlew testDebugUnitTest --rerun-tasks`.

## Task Commits

Each task was committed atomically:

1. **Task 1: Bootstrap apps/android Gradle project, manifest, and CarAppService end-to-end APK tracer** - `b9b8d96e` (feat)
2. **Task 2: Implement PocSurfaceRenderer, FpsTracker, session SurfaceCallback wiring, and JVM unit tests** - `66a9e007` (feat)

## Files Created/Modified
- `.gitignore` - Added `# Android Auto app (apps/android)` ignore rules for `.gradle/`, `build/`, `local.properties`, `.idea/`, `*.jks`, and `*.keystore` while keeping `gradle-wrapper.jar` tracked.
- `apps/android/gradlew`, `apps/android/gradlew.bat`, `apps/android/gradle/wrapper/gradle-wrapper.jar`, `apps/android/gradle/wrapper/gradle-wrapper.properties` - Verified Gradle 8.13 wrapper.
- `apps/android/gradle.properties`, `apps/android/settings.gradle.kts`, `apps/android/build.gradle.kts`, `apps/android/app/build.gradle.kts` - Gradle module config (AGP 8.13.2, Kotlin 2.1.21, JDK 21, `androidx.car.app` 1.7.0, JUnit 4.13.2).
- `apps/android/app/src/main/AndroidManifest.xml`, `apps/android/app/src/main/res/xml/automotive_app_desc.xml`, `apps/android/app/src/main/res/values/strings.xml`, `apps/android/app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`, `apps/android/app/src/main/res/drawable/ic_launcher_*.xml` - Manifest permissions, metadata, `VagcanCarAppService` declaration, and vector adaptive icon.
- `apps/android/app/src/main/java/dev/vagcan/dash/MainActivity.kt` - Plain `android.app.Activity` status and Android Auto Developer Mode checklist screen.
- `apps/android/app/src/main/java/dev/vagcan/dash/car/VagcanCarAppService.kt` - `CarAppService` entry point with Phase 6 PoC-scoped `ALLOW_ALL_HOSTS_VALIDATOR`.
- `apps/android/app/src/main/java/dev/vagcan/dash/car/VagcanCarSession.kt` - Session wiring `PocSurfaceRenderer` via `DefaultLifecycleObserver` on `AppManager`.
- `apps/android/app/src/main/java/dev/vagcan/dash/car/PocNavigationScreen.kt` - `NavigationTemplate` builder with mandatory 1-item no-op `ActionStrip`.
- `apps/android/app/src/main/java/dev/vagcan/dash/car/FpsTracker.kt` - Pure-Kotlin rolling-window FPS tracker.
- `apps/android/app/src/main/java/dev/vagcan/dash/car/PocSurfaceRenderer.kt` - Hardware-canvas `SurfaceCallback` animated renderer and pure companion readout formatters.
- `apps/android/app/src/test/java/dev/vagcan/dash/car/FpsTrackerTest.kt` - 8 JVM unit tests for `FpsTracker` and `PocSurfaceRenderer` readout formatting.
- `apps/android/app/src/test/java/dev/vagcan/dash/car/PocTemplateTest.kt` - 2 JVM unit tests for `PocNavigationScreen.buildPocTemplate()` and AOSP `ActionStrip` invariant.

## Decisions Made
- Locked `applicationId = dev.vagcan.dash`, label `vagcan`, `minSdk = 29`, `compileSdk = 36`, `targetSdk = 35`, and `versionName = 0.5.0-poc` per D-04.
- Used a compile-time `Int` constant (`0xFF0B0F14.toInt()`) for `PocSurfaceRenderer.BG_COLOR` so companion helpers execute on the JVM without invoking `android.graphics.Color.parseColor` during static initialization.

## Deviations from Plan

None - plan executed as written.

## Issues Encountered
- **Gradle 8.13 bootstrap sequence:** Running `gradle wrapper` in an empty directory failed because Gradle 8.13 requires `settings.gradle.kts` to exist first; creating the Gradle build files first resolved it cleanly.
- **Bootstrap Gradle daemon classpath cleanup:** After removing `/tmp/gradle-bootstrap`, `./gradlew assembleDebug` initially reconnected to the background daemon started from `/tmp/gradle-bootstrap`; running `./gradlew --stop` restarted a clean daemon from the wrapper distribution cache and built cleanly.
- **`aapt2` badging field casing:** Build-Tools 36.0.0 `aapt2 dump badging` outputs `minSdkVersion:'29'` (capital `S`) rather than legacy `aapt`'s `sdkVersion:'29'`. All badging and XML tree fields (`dev.vagcan.dash`, `vagcan`, `minSdkVersion:'29'`, `targetSdkVersion:'35'`, `ACCESS_SURFACE`, `NAVIGATION_TEMPLATES`, `category.NAVIGATION`, `com.google.android.gms.car.application`, `automotiveApp`/`template`, `minCarApiLevel=1`, `allowBackup=false`) were verified directly against `app-debug.apk`.

## User Setup Required

None - no external service configuration required.

## Next Phase Readiness
- `AAPOC-01` is complete and unit-tested (`app-debug.apk` builds in ~1 s incrementally under OpenJDK 21 + Android SDK 36).
- Ready for Plan `06-02` to add `justfile` `aa-*` recipes, provision DHU 2.0, and execute the Pixel 9 + real-vehicle sideload hardware gate (`AAPOC-02`, `AAPOC-03`).

## Self-Check: PASSED

- Verified all 23 created/modified files exist on disk (`apps/android/**`, `.gitignore`, and `06-01-SUMMARY.md`).
- Verified task commits `b9b8d96e` and `66a9e007` are ancestors of `HEAD`.

---
*Phase: 06-android-auto-poc-pixel-9-sideload-gate*
*Completed: 2026-12-31*
