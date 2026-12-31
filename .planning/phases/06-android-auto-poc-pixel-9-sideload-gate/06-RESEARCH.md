# Phase 6: Android Auto PoC & Pixel 9 Sideload Gate - Research

**Researched:** 2026-12-31
**Domain:** Android Auto Car App Library (`androidx.car.app` — `NAVIGATION` + `SurfaceCallback`), Gradle/Kotlin Android build on macOS arm64, Desktop Head Unit (DHU 2.0), Pixel 9 sideloading
**Confidence:** HIGH (build stack, `androidx.car.app` APIs, manifest/template invariants, local macOS toolchain verified directly; real-car Android 15/16 `CAR.VALIDATOR` sideload acceptance is the explicit hardware gate of this phase)

<user_constraints>
## User Constraints (from CONTEXT.md)

### Locked Decisions
- **D-01 (Rendering Stack):** Use direct hardware `Canvas` rendering (`Surface.lockHardwareCanvas()`, with safe `Surface.lockCanvas()` fallback if hardware canvas is unavailable) for the Phase 6 PoC — minimal dependencies and fast builds to validate sideloading and 60 fps `SurfaceCallback` first; Jetpack Compose / `VirtualDisplay` rendering is deferred to Phases 9–10.
- **D-02 (PoC Screen Content):** Keep the Android Auto test surface strictly minimal — smooth continuous animation, live FPS counter, and reported head-unit screen resolution (`width × height`, DPI if exposed by `SurfaceContainer`). No Action Strip buttons or touch-logging UI in Phase 6. *(See Critical API Note in Common Pitfalls #1: `NavigationTemplate.Builder.build()` strictly requires a non-empty `ActionStrip` at runtime — a single minimal no-op action is mandatory to avoid an `IllegalStateException` crash.)*
- **D-03 (Build, DHU & Install Automation in `justfile`):** Provide a full set of `just` recipes for the Android PoC:
  - `just aa-build`: builds the debug APK under `apps/android/`, automatically selecting `OpenJDK 21` (`/usr/libexec/java_home -v 21`) instead of system default JDK 26, and resolving Android SDK root (defaulting to `/opt/homebrew/share/android-commandlinetools` or `$ANDROID_HOME`/`$ANDROID_SDK_ROOT`).
  - `just aa-dhu`: ensures Android Auto Desktop Head Unit (`extras;google;auto`) is installed via `sdkmanager` if absent, sets up `adb forward tcp:5277 tcp:5277`, and launches DHU on macOS for local verification.
  - `just aa-install`: installs the built APK onto the connected Pixel 9 via `adb install -i com.android.vending -r` by default, with a `plain` mode/flag for standard `adb install -r` so both sideloading paths can be tested cleanly.
- **D-04 (APK Identity & SDK Targets):** Lock APK identity for Phase 6 and all downstream milestones — **Reversibility:** costly — changing `applicationId` later breaks sideloaded upgrades and creates duplicate launcher entries on Pixel 9:
  - `applicationId`: `dev.vagcan.dash`
  - Android Auto launcher label: `vagcan`
  - `minSdk`: `29` (Android 10)
  - `compileSdk`: `36` (already installed locally under `/opt/homebrew/share/android-commandlinetools/platforms/android-36`)
  - `targetSdk`: `35` or `36` (compatible with Android 15/16 on Pixel 9)

### the agent's Discretion
- Exact Gradle / AGP / Kotlin / `androidx.car.app` versions compatible with JDK 21 and `compileSdk 36` (e.g., Gradle 8.11–8.13 + AGP 8.7–8.9 + Kotlin 2.0–2.1 + `androidx.car.app:app:1.4.0` or latest stable 1.7.x).
- Minimal companion phone launcher `Activity` (so the app can be opened on Pixel 9 if needed to confirm install/version/instructions) and clean `.gitignore` entries for `apps/android/` Gradle build outputs (`build/`, `.gradle/`, `local.properties`).
- Visual styling of the minimal PoC canvas (clean dark background, crisp animated element, readable FPS and resolution readout).

### Deferred Ideas (OUT OF SCOPE)
- Jetpack Compose / `VirtualDisplay` + `Presentation` rendering pipeline on `SurfaceCallback` — deferred to Phases 9–10.
- Action Strip buttons, page switching, BLE connection, and profile import — deferred to Phases 9–10.
- Touch/scroll input handling on `SurfaceCallback` — deferred to Phase 10 if needed.

</user_constraints>

<phase_requirements>
## Phase Requirements

| ID | Description | Research Support |
|----|-------------|------------------|
| AAPOC-01 | Minimal Gradle/Kotlin project under `apps/android/` implements `androidx.car.app.CarAppService` (`NAVIGATION` category) with `NavigationTemplate` + `SurfaceCallback` (`ACCESS_SURFACE`) rendering live test graphics (animated canvas / FPS counter). | Verified Gradle 8.13 + AGP 8.13.2 + Kotlin 2.1.21 + `androidx.car.app:app:1.7.0` + `app-projected:1.7.0` stack; verified manifest, `automotive_app_desc.xml`, mandatory non-empty `ActionStrip` invariant in `NavigationTemplate.Builder.build()`, and thread-safe `lockHardwareCanvas()`/`lockCanvas()` `SurfaceRenderer` loop. |
| AAPOC-02 | Developer can build and verify the PoC locally on macOS against Android Auto Desktop Head Unit (DHU) via a documented `just` recipe. | Verified local JDK 21 (`/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home`), Android SDK (`/opt/homebrew/share/android-commandlinetools` with `android-36`, `build-tools/36.0.0`, `adb` 35.0.2), Rosetta 2 (`x86_64`), and `sdkmanager` package `"extras;google;auto"` (DHU 2.0) + Gatekeeper quarantine handling (`xattr -dr com.apple.quarantine`) + `adb forward tcp:5277 tcp:5277`. |
| AAPOC-03 | PoC installs onto Pixel 9 (Android 15/16) via local `adb install` / `adb install -i com.android.vending` without Google Play Console and is verified visible and rendering in Android Auto on the real vehicle (mandatory hardware gate before full UI work). | Verified `adb install -r -i com.android.vending` + `adb shell pm list packages -i dev.vagcan.dash` verification + `pm install` fallback, Android Auto Developer Mode / Unknown Sources checklist, and `adb logcat` `CAR.VALIDATOR` diagnostic commands for the hardware checkpoint. |

</phase_requirements>

## Project Constraints (from GEMINI.md / AGENTS.md)

- **Commits:** Conventional Commits (`feat:`, `fix:`, `chore:`, `docs:`), impersonal subjects (never "owner's", "the user's"), ending with `Assisted-By: <Model Name> <noreply@provider>` — never `Co-Authored-By:`. `[VERIFIED: AGENTS.md:3-11]`
- **`just` recipes:** Use `justfile` recipes (`set shell := ["bash", "-euo", "pipefail", "-c"]`) so local workflows stay canonical. `just check` (all 9 Rust workspace/firmware/research checks) must remain green and completely unaffected by `apps/android/`. `[VERIFIED: AGENTS.md:13-21, justfile:14, justfile:186]`
- **Safety:** Strictly read-only project (no UDS write services ever; Phase 6 has zero vehicle-bus or BLE code). `[VERIFIED: AGENTS.md:44-58]`
- **No car-specific data in code:** Never hardcode vehicle names, DIDs, scalings, or part numbers anywhere in `apps/android/`. `[VERIFIED: AGENTS.md:60-64]`
- **Scope & third-party data:** Never commit proprietary vendor files; commit `apps/android/gradle/wrapper/gradle-wrapper.jar` (Apache 2.0 official Gradle wrapper) while ignoring all Gradle build outputs and `local.properties`. `[VERIFIED: AGENTS.md:66-69]`
- **Hardware checkpoints:** Stop for verification at the real-car Pixel 9 + head-unit hardware checkpoint before advancing to Phases 7–10. `[VERIFIED: AGENTS.md:100, ROADMAP.md:46]`

## Summary

Phase 6 is a focused, low-bloat engineering gate designed to retire the single biggest risk of Milestone v0.5: confirming that a locally sideloaded `androidx.car.app` `NAVIGATION` app (`dev.vagcan.dash`) appears in Android Auto on Pixel 9 (Android 15/16) and projects smooth custom graphics onto the real vehicle head unit without Google Play Console. Everything in the Android project should be minimal, fast to compile, and structurally clean so Phases 9–10 can build directly on the locked `dev.vagcan.dash` identity without breaking sideloaded upgrades.

Directly inspecting the published AOSP source JAR (`androidx.car.app:app:1.7.0-sources.jar`) uncovered a critical runtime trap that would otherwise crash on launch: `NavigationTemplate.Builder.build()` strictly throws `IllegalStateException("Action strip for this template must be set")` when `setActionStrip(...)` is omitted, and `ActionStrip.Builder.build()` throws `IllegalStateException("Action strip must contain at least one action")` when empty. Meanwhile, putting `Action.APP_ICON` inside `NavigationTemplate`'s `ActionStrip` can fail Android Auto host validation. The PoC therefore must attach a minimal single-item `ActionStrip` containing one non-functional custom `Action` (e.g., `Action.Builder().setTitle("vagcan").setOnClickListener { }.build()`), which Android Auto automatically fades out after ~10 seconds of inactivity while leaving the full `SurfaceCallback` canvas completely unobstructed.

On the local macOS Apple Silicon host, OpenJDK `21.0.12`, Android SDK `platforms/android-36`, `build-tools/36.0.0`, `adb` `35.0.2`, `sdkmanager` `22.0`, and Rosetta 2 (`x86_64`) are already installed, while `gradle` (global) and `extras;google;auto` (DHU 2.0) are not yet installed. Using **Gradle 8.13 + AGP 8.13.2 + Kotlin 2.1.21 + `androidx.car.app:app:1.7.0` + `androidx.car.app:app-projected:1.7.0`** with `compileSdk = 36`, `targetSdk = 35`, `minSdk = 29` provides native `compileSdk 36` support, zero AGP 9 breaking DSL churn, and fast incremental builds under JDK 21.

**Primary recommendation:** Build a minimal single-module Gradle project (`apps/android/app`) on AGP `8.13.2` / Gradle `8.13` / Kotlin `2.1.21` / `androidx.car.app` `1.7.0`, drive `Surface.lockHardwareCanvas()` (with first-frame fallback to `lockCanvas(null)`) from a synchronized dedicated render thread joined before `surface.release()`, include a minimal 1-action `ActionStrip` to satisfy `NavigationTemplate.Builder`, and automate build, DHU 2.0, and Pixel 9 `adb install` (`vending` + `plain`) via `just aa-build`, `just aa-dhu`, and `just aa-install`.

## Architectural Responsibility Map

| Capability | Primary Tier | Secondary Tier | Rationale |
|------------|-------------|----------------|-----------|
| Android Auto host binding, session/screen lifecycle, `NavigationTemplate` declaration | Android App (`CarAppService` / `Session` / `Screen` on Main Looper) | Android Auto Host (Pixel 9 projection service) | `androidx.car.app` requires all `CarAppService`, `Screen.onGetTemplate()`, and `SurfaceCallback` notifications to arrive on `Looper.getMainLooper()`. |
| 60 fps custom animation, FPS measurement, resolution/DPI overlay rendering | Android App (`SurfaceRenderer` dedicated render thread) | Android HWUI / GPU (`Surface.lockHardwareCanvas()`) | Keeping canvas locking, drawing, and `unlockCanvasAndPost()` off the main thread prevents ANRs and host binder stalls while cleanly handling `onSurfaceDestroyed`. |
| Phone-side install verification & sideload checklist | Android App (`MainActivity`, plain `android.app.Activity`) | — | Allows confirming `dev.vagcan.dash` installation and version directly on Pixel 9 without adding AppCompat/Compose dependencies in Phase 6. |
| Build, JDK 21 selection, DHU 2.0 provisioning & Pixel 9 ADB sideloading | Host Developer Tooling (`justfile` on macOS) | Android SDK (`sdkmanager`, `adb`, `desktop-head-unit`) | Isolates macOS JDK 26 vs JDK 21 selection, SDK root lookup, macOS Gatekeeper quarantine cleanup, and `adb install -i com.android.vending` flags behind repeatable `just` recipes. |

## Standard Stack

### Core
| Library / Tool | Version | Purpose | Why Standard |
|----------------|---------|---------|--------------|
| Gradle Wrapper | `8.13` | Reproducible Android build runner (`apps/android/gradlew`) | Minimum & default Gradle version for AGP 8.13.x; runs natively on JDK 21; verified SHA-256 on `services.gradle.org`. `[VERIFIED: services.gradle.org]` `[CITED: developer.android.com]` |
| Android Gradle Plugin (`com.android.application`) | `8.13.2` | Android APK build, manifest merge, resource packaging | Final stable AGP 8.x patch; officially supports `compileSdk = 36` + Build Tools `36.0.0`; avoids AGP 9.0 breaking built-in Kotlin / DSL changes before Phase 9 `cargo-ndk`. `[VERIFIED: dl.google.com maven-metadata.xml]` `[CITED: developer.android.com]` |
| Kotlin Gradle Plugin (`org.jetbrains.kotlin.android`) | `2.1.21` | Kotlin compiler (`jvmTarget = 21`) | Verified on Maven Central; explicitly within AGP 8.13's supported Kotlin 2.0–2.3 window and matches CONTEXT.md guidance. `[VERIFIED: repo1.maven.org]` `[CITED: kotlinlang.org]` |
| `androidx.car.app:app` | `1.7.0` | Core `CarAppService`, `Session`, `Screen`, `NavigationTemplate`, `SurfaceCallback`, `HostValidator` | Stable release published with Gradle 8.11.1 (`minCompileSdk=34`, `minAndroidGradlePluginVersion=1.0.0`); includes 1.7.0 security fixes without `1.8.0`'s Gradle 9.5 metadata. `[VERIFIED: dl.google.com app-1.7.0.pom & aar-metadata.properties]` |
| `androidx.car.app:app-projected` | `1.7.0` | Android Auto projected-display metadata (`CarAppMetadataHolderService` / `ProjectedCarHardwareManager`) | Atomic-group companion artifact to `androidx.car.app:app:1.7.0` for Android Auto mobile apps. `[VERIFIED: dl.google.com app-projected-1.7.0.aar]` |
| OpenJDK (Temurin) | `21.0.12` | Gradle JVM runtime & `sourceCompatibility`/`targetCompatibility` | Already installed at `/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home`; avoids system default JDK 26.0.2 incompatibility with Gradle 8.13. `[VERIFIED: local /usr/libexec/java_home -V]` |
| Android Auto DHU (`extras;google;auto`) | `2.0` | Local macOS Android Auto head unit emulator | Official Google SDK package verified in local `sdkmanager --list`. `[VERIFIED: local sdkmanager --list]` |

### Supporting
| Library | Version | Purpose | When to Use |
|---------|---------|---------|-------------|
| `junit:junit` | `4.13.2` | JVM unit tests for pure-Kotlin FPS tracker, frame math, and template builders | `testImplementation` in `app/build.gradle.kts` (`./gradlew testDebugUnitTest`). `[VERIFIED: repo1.maven.org]` |
| `androidx.car.app:app-testing` | `1.7.0` | `TestCarContext` / `ScreenController` / `SessionController` for testing `Screen` & `NavigationTemplate` | Optional `testImplementation` paired with Robolectric if testing `Screen.onGetTemplate()` on JVM; pure JUnit 4 already validates `NavigationTemplate.Builder` and pure renderer logic cleanly with zero Robolectric download overhead. `[VERIFIED: dl.google.com app-testing/maven-metadata.xml]` |

### Alternatives Considered
| Instead of | Could Use | Tradeoff |
|------------|-----------|----------|
| AGP `8.13.2` + Gradle `8.13` | AGP `9.5.3` + Gradle `9.9.4` | AGP 9.x removes `org.jetbrains.kotlin.android` in favor of built-in Kotlin and changes `targetSdk`/library-consumer defaults; unnecessary churn for a minimal PoC and higher friction for Phase 9 `cargo-ndk`/UniFFI Gradle plugins. |
| `androidx.car.app:1.7.0` | `androidx.car.app:1.8.0` | `1.8.0` only adds Car API Level 8 templated media (`MediaPlaybackTemplate`) and `SectionedItemTemplate`, neither used here, and was published with Gradle `9.5.0-rc-1`. `1.7.0` provides identical `NavigationTemplate` + `SurfaceCallback` support. |
| Plain `android.app.Activity` for phone launcher | `androidx.appcompat` + Material / Compose | Adds dozens of transitive AARs and slower builds for a 10-line diagnostic status screen; Phase 9 introduces the full companion UI. |
| `targetSdk = 35` | `targetSdk = 36` | Both are allowed by D-04 (`35 or 36`); `targetSdk = 35` (Android 15) works identically on Pixel 9 Android 15 and 16 while avoiding Android 16 edge-to-edge / large-screen enforcement changes on the trivial launcher activity. |

**Gradle Wrapper Bootstrap (no global `gradle` installed on host):**
Global `gradle` is not installed on this macOS host (`which gradle` → not found). During Phase 6 setup, bootstrap the canonical wrapper once via `/tmp` and commit `apps/android/gradlew`, `apps/android/gradlew.bat`, `apps/android/gradle/wrapper/gradle-wrapper.jar`, and `apps/android/gradle/wrapper/gradle-wrapper.properties`:

```bash
mkdir -p /tmp/gradle-bootstrap
curl -fsSL -o /tmp/gradle-bootstrap/gradle-8.13-bin.zip \
  https://services.gradle.org/distributions/gradle-8.13-bin.zip
echo "20f1b1176237254a6fc204d8434196fa11a4cfb387567519c61556e8710aed78  /tmp/gradle-bootstrap/gradle-8.13-bin.zip" | shasum -a 256 -c -
unzip -q /tmp/gradle-bootstrap/gradle-8.13-bin.zip -d /tmp/gradle-bootstrap
(cd apps/android && JAVA_HOME="$(/usr/libexec/java_home -v 21)" \
  /tmp/gradle-bootstrap/gradle-8.13/bin/gradle wrapper --gradle-version 8.13 --distribution-type bin)
rm -rf /tmp/gradle-bootstrap
```

**Version Verification (verified 2026-12-31 directly from registries):**
- `com.android.tools.build:gradle`: `8.13.2` (`dl.google.com/dl/android/maven2/com/android/tools/build/gradle/maven-metadata.xml`, lastUpdated `20261228140916`) `[VERIFIED: dl.google.com]`
- `org.jetbrains.kotlin:kotlin-gradle-plugin`: `2.1.21` (HTTP 200 on `repo1.maven.org`) `[VERIFIED: repo1.maven.org]`
- `androidx.car.app:app`, `app-projected`, `app-testing`: `1.7.0` (`dl.google.com`, `minCompileSdk=34`, `minAndroidGradlePluginVersion=1.0.0`) `[VERIFIED: dl.google.com]`
- `junit:junit`: `4.13.2` (HTTP 200 on `repo1.maven.org`) `[VERIFIED: repo1.maven.org]`
- Gradle `8.13`: `https://services.gradle.org/distributions/gradle-8.13-bin.zip`, SHA-256 `20f1b1176237254a6fc204d8434196fa11a4cfb387567519c61556e8710aed78` `[VERIFIED: services.gradle.org]`

## Package Legitimacy Audit

Phase 6 installs zero npm, PyPI, or Cargo packages (`just check` Rust workspace is untouched). All dependencies are official Google / JetBrains / Gradle / JUnit artifacts resolved strictly from `google()` (`dl.google.com`) and `mavenCentral()` (`repo1.maven.org`):

| Package | Registry | Publisher / Source | Verdict | Disposition |
|---------|----------|--------------------|---------|-------------|
| `com.android.tools.build:gradle:8.13.2` | Google Maven (`dl.google.com`) | Google / AOSP Android Tools | `[OK]` | Approved |
| `org.jetbrains.kotlin:kotlin-gradle-plugin:2.1.21` | Maven Central (`repo1.maven.org`) | JetBrains | `[OK]` | Approved |
| `androidx.car.app:app:1.7.0` | Google Maven (`dl.google.com`) | Google / AndroidX Jetpack | `[OK]` | Approved |
| `androidx.car.app:app-projected:1.7.0` | Google Maven (`dl.google.com`) | Google / AndroidX Jetpack | `[OK]` | Approved |
| `androidx.car.app:app-testing:1.7.0` | Google Maven (`dl.google.com`) | Google / AndroidX Jetpack | `[OK]` | Approved (optional test dep) |
| `junit:junit:4.13.2` | Maven Central (`repo1.maven.org`) | JUnit Team | `[OK]` | Approved (test dep) |
| `extras;google;auto` (`2.0`) | Android SDK Manager (`sdkmanager`) | Google Android Auto DHU | `[OK]` | Approved (local dev tool) |

**Packages removed due to `[SLOP]` verdict:** none
**Packages flagged as suspicious `[SUS]`:** none

## Architecture Patterns

### System Architecture Diagram

```
+-------------------------------------------------------------------------+
| macOS Host (justfile)                                                   |
|  just aa-build   ──▶ JDK 21 + ./gradlew assembleDebug ──▶ app-debug.apk |
|  just aa-install ──▶ adb install -r -i com.android.vending app-debug.apk|
|  just aa-dhu     ──▶ adb forward tcp:5277 tcp:5277 ──▶ desktop-head-unit|
+-----------------------------------+-------------------------------------+
                                    | USB / Wireless ADB (or real car USB/Wireless AA)
                                    v
+-------------------------------------------------------------------------+
| Pixel 9 (Android 15/16) — Android Auto Host                             |
|  1. Discovers dev.vagcan.dash via automotive_app_desc (<uses template>) |
|     + intent-filter (CarAppService + category.NAVIGATION)               |
|  2. Runs CAR.VALIDATOR (installer + Unknown Sources + certificate check)|
|  3. Binds VagcanCarAppService ──▶ createHostValidator() ──▶ Session     |
+------------------+----------------------------------+-------------------+
                   | Main Looper (Binder IPC)         | Surface (BufferQueue -> H.264 encoder)
                   v                                  v
+-------------------------------------+   +-------------------------------+
| VagcanCarSession & PocScreen        |   | SurfaceRenderer (Bg Thread)   |
|  - Registers SurfaceCallback ONCE   |   |  - onSurfaceAvailable:        |
|    via AppManager (Session lifecycle)|  |      store SurfaceContainer,  |
|  - onGetTemplate():                 |   |      spawn render thread      |
|      NavigationTemplate + minimal   |   |  - 60 fps loop (synchronized):|
|      1-item no-op ActionStrip       |   |      lockHardwareCanvas()     |
|                                     |   |      (1st-frame fallback to   |
|                                     |   |       lockCanvas(null))       |
|                                     |   |      draw dark bg + smooth    |
|                                     |   |      orbit/sweep + live FPS + |
|                                     |   |      WxH @ DPI + HW/SW mode   |
|                                     |   |      unlockCanvasAndPost()    |
|                                     |   |  - onSurfaceDestroyed:        |
|                                     |   |      stop + join thread,      |
|                                     |   |      THEN surface.release()   |
+-------------------------------------+   +-------------------------------+
                                                      |
                                                      v
                                          +-------------------------------+
                                          | Head Unit Display / DHU 2.0   |
                                          | (Projected video stream)      |
                                          +-------------------------------+
```

### Recommended Project Structure

```
apps/android/
├── gradlew
├── gradlew.bat
├── gradle/
│   └── wrapper/
│       ├── gradle-wrapper.jar
│       └── gradle-wrapper.properties
├── gradle.properties
├── settings.gradle.kts
├── build.gradle.kts
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── java/dev/vagcan/dash/
        │   │   ├── MainActivity.kt              # Minimal phone status activity (no AppCompat)
        │   │   └── car/
        │   │       ├── VagcanCarAppService.kt   # CarAppService + ALLOW_ALL_HOSTS_VALIDATOR
        │   │       ├── VagcanCarSession.kt      # Session + Lifecycle-bound SurfaceRenderer registration
        │   │       ├── PocNavigationScreen.kt   # NavigationTemplate + mandatory minimal ActionStrip
        │   │       ├── SurfaceRenderer.kt       # SurfaceCallback + thread-safe lockHardwareCanvas loop
        │   │       └── FpsTracker.kt            # Pure-Kotlin rolling-window FPS & frame-time calculator
        │   └── res/
        │       ├── drawable/
        │       │   ├── ic_launcher_background.xml
        │       │   └── ic_launcher_foreground.xml
        │       ├── mipmap-anydpi-v26/
        │       │   └── ic_launcher.xml
        │       ├── values/
        │       │   └── strings.xml              # app_name = "vagcan"
        │       └── xml/
        │           └── automotive_app_desc.xml  # <automotiveApp><uses name="template" /></automotiveApp>
        └── test/
            └── java/dev/vagcan/dash/car/
                ├── FpsTrackerTest.kt            # Pure JVM unit tests for rolling FPS & edge cases
                └── PocTemplateTest.kt           # Unit test verifying NavigationTemplate builds cleanly
```

### Pattern 1: CarAppService + Session + Lifecycle-Scoped SurfaceCallback Registration
**What:** Register `SurfaceCallback` once when the `Session` is created (observing `session.lifecycle` with `DefaultLifecycleObserver`) and clear it via `setSurfaceCallback(null)` in `onDestroy`, rather than re-registering inside `Screen.onGetTemplate()`. Override `onCreateSession()` (zero-arg) — `CarAppService.onCreateSession(SessionInfo)` delegates to `onCreateSession()` by default, ensuring compatibility across Car API levels 1 through 8. `[VERIFIED: dl.google.com app-1.7.0-sources.jar CarAppService.java & AppManager.java]`
**When to use:** Always for `NavigationTemplate` + `SurfaceCallback` apps; also cleanly prepares for Phase 10 multi-page `Screen` invalidations where `onGetTemplate()` runs frequently without tearing down the `Surface`.

### Pattern 2: Thread-Safe `lockHardwareCanvas()` Loop with Clean Teardown & First-Frame Fallback
**What:** Drive 60 fps rendering on a dedicated background `Thread` (not `Looper.getMainLooper()`) paced with `System.nanoTime()` (~16.67 ms target). Synchronize every `Surface` access on a private `surfaceLock` ONLY during lock/draw/post (never across `Thread.sleep` / `LockSupport.parkNanos`). On `onSurfaceDestroyed`, signal `running = false`, interrupt and `join(500)` the render thread, and ONLY THEN release the `Surface` under `surfaceLock`.
**When to use:** Any continuous animated `SurfaceCallback` renderer on Android Auto.
**Critical BufferQueue Rule:** A `Surface` supports only ONE producer API per lifetime. Try `surface.lockHardwareCanvas()` on the first frame; if it fails with `UnsupportedOperationException`, `IllegalStateException`, or `Surface.OutOfResourcesException` while `surface.isValid`, switch `useHardwareCanvas = false` and fall back to `surface.lockCanvas(null)` for that `Surface`. Once `lockHardwareCanvas()` has succeeded on a `Surface`, NEVER call `lockCanvas(null)` on that same `Surface` instance. `[CITED: developer.android.com/reference/android/view/Surface]`

### Pattern 3: `justfile` Android Auto Recipes (`aa-build`, `aa-dhu`, `aa-install`)
**What:** Keep Android workflows in a dedicated `# ---- Android Auto (apps/android) ----` section of the root `justfile` using private helpers (`_aa-java`, `_aa-sdk`, `_aa-adb`) so JDK 21 and Android SDK root resolution are defined in one place and never affect `just check`.
**When to use:** All Phase 6+ Android build, emulator, and Pixel 9 install tasks.

### Anti-Patterns to Avoid
- **Omitting `setActionStrip(...)` on `NavigationTemplate.Builder`:** Crashes immediately at runtime with `IllegalStateException("Action strip for this template must be set")`. `[VERIFIED: dl.google.com app-1.7.0-sources.jar NavigationTemplate.java]`
- **Passing `Action.APP_ICON` inside `NavigationTemplate`'s `ActionStrip`:** `APP_ICON` is a header action and triggers host validation errors inside `NavigationTemplate`'s `ActionStrip`. Use a single minimal custom `Action.Builder().setTitle("vagcan").setOnClickListener { }.build()`. `[CITED: developer.android.com]`
- **Calling `surface.release()` in `onSurfaceDestroyed` before stopping/joining the render thread:** Causes fatal `SIGABRT` / `IllegalStateException` in native `libgui` when the render thread finishes its in-flight frame.
- **Holding `surfaceLock` across frame-pacing sleep:** Deadlocks or stalls the main thread inside `onSurfaceDestroyed` / `onVisibleAreaChanged`, triggering an Android Auto host timeout.
- **Rendering inside `onGetTemplate()` or on `Looper.getMainLooper()` in a tight loop:** Blocks Android Auto's binder thread and freezes template updates.
- **Relying on system default `JAVA_HOME`:** On this macOS host, system default is OpenJDK `26.0.2`, which breaks Gradle `8.13`. Always resolve JDK 21 via `/usr/libexec/java_home -v 21` (with `VAGCAN_AA_JAVA_HOME` override).
- **Omitting `apps/android/gradle/wrapper/gradle-wrapper.jar` in git:** Breaks `./gradlew` on clean checkouts because `gradle` is not globally installed.

## Don't Hand-Roll

| Problem | Don't Build | Use Instead | Why |
|---------|-------------|-------------|-----|
| Android Auto IPC / binder protocol | Custom AIDL or legacy `aauto-sdk` / `CarActivity` | `androidx.car.app:app:1.7.0` + `app-projected:1.7.0` | Official Jetpack Car App Library; legacy `aauto-sdk` is broken on Android 14–16. |
| Gradle installation & version pinning | Requiring global `brew install gradle` | Committed Gradle Wrapper (`apps/android/gradlew` + `gradle-wrapper.jar`) | Pins exact Gradle `8.13` with zero host setup beyond JDK 21. |
| Head-unit display simulation | Custom emulator or phone-only guessing | Official DHU 2.0 (`sdkmanager "extras;google;auto"`) | Exercises real Android Auto host binder protocol, `NavigationTemplate` validation, `SurfaceCallback` encoder pipeline, and `visibleArea`/`stableArea` insets. |
| Adaptive icon boilerplate | Hand-encoded PNG mipmaps at 5 densities | Vector XML adaptive icon (`res/mipmap-anydpi-v26/ic_launcher.xml` + vector drawables) | `minSdk = 29` is above API 26, so adaptive vector icons work natively on 100% of supported devices with zero binary PNGs. |

**Key insight:** Android Auto's host performs strict template and manifest validation at bind time. Even a tiny PoC must satisfy every host contract (`automotive_app_desc.xml`, `minCarApiLevel`, `ACCESS_SURFACE`, `NAVIGATION_TEMPLATES`, non-empty `ActionStrip`, valid launcher icon) or Android Auto will silently hide or immediately crash the app.

## Common Pitfalls

### Pitfall 1: `NavigationTemplate.Builder.build()` Crashes Without a Non-Empty `ActionStrip`
**What goes wrong:** Following D-02 literally ("No Action Strip buttons") and calling `NavigationTemplate.Builder().build()` without `.setActionStrip(...)` compiles cleanly, then crashes the moment Android Auto binds the app.
**Why it happens:** Verified directly in `androidx.car.app:app:1.7.0-sources.jar`:
- `NavigationTemplate.java`: `if (mActionStrip == null) { throw new IllegalStateException("Action strip for this template must be set"); }`
- `ActionStrip.java`: `if (mActions.isEmpty()) { throw new IllegalStateException("Action strip must contain at least one action"); }`
**How to avoid:** Provide a minimal 1-item `ActionStrip` with a single no-op custom `Action` (`Action.Builder().setTitle("vagcan").setOnClickListener { }.build()`). Do NOT use `Action.APP_ICON` inside `ActionStrip`. Android Auto automatically hides the `NavigationTemplate` action strip after ~10 seconds of inactivity, keeping the canvas visually uncluttered.
**Warning signs:** `IllegalStateException: Action strip for this template must be set` or `Action strip must contain at least one action` in `adb logcat`.

### Pitfall 2: System Default JDK 26.0.2 Breaks Gradle 8.13
**What goes wrong:** Running `./gradlew assembleDebug` directly from a shell fails with `Unsupported class file major version 70` or Groovy/Kotlin daemon errors.
**Why it happens:** `/usr/libexec/java_home` defaults to `OpenJDK 26.0.2` on this host, while Gradle `8.13` supports up to JDK 21 (24 max in 8.14). `[VERIFIED: local /usr/libexec/java_home -V]`
**How to avoid:** `just aa-build` (and `aa-test`) explicitly sets `JAVA_HOME="${VAGCAN_AA_JAVA_HOME:-$(/usr/libexec/java_home -v 21)}"` before invoking `./gradlew`. Do NOT hardcode a machine-specific `/Library/Java/...` path into committed `gradle.properties`.
**Warning signs:** `Unsupported class file major version` or `Could not determine java version` during Gradle startup.

### Pitfall 3: `Surface` Teardown Race & HWUI/CPU Producer Mixing
**What goes wrong:** App crashes with `IllegalStateException: Surface has already been released` or native `SIGABRT` (`BufferQueue has been abandoned` / `already connected`) when exiting Android Auto, switching apps, or resizing the Coolwalk split-screen pane.
**Why it happens:** `onSurfaceDestroyed` runs on the main thread while the background render thread is mid-frame, OR a fallback path calls `lockCanvas(null)` after `lockHardwareCanvas()` already connected HWUI to that `Surface`.
**How to avoid:**
1. In `onSurfaceDestroyed`, set `running = false`, interrupt the render thread, call `renderThread.join(500)` **outside** `surfaceLock` (so the render thread can finish its current synchronized frame cleanly), and only then acquire `surfaceLock` to call `surface.release()` and null out references.
2. Only fall back from `lockHardwareCanvas()` to `lockCanvas(null)` if `lockHardwareCanvas()` has **never** succeeded on that `Surface` instance and `surface.isValid` is still `true`.
3. Wrap `lockHardwareCanvas()`/`lockCanvas()` and `unlockCanvasAndPost()` in `try/catch (IllegalArgumentException | IllegalStateException)` so sudden host disconnects exit cleanly.
4. Always paint the entire canvas (`canvas.drawColor(...)`) every frame — car display surface buffers are not preserved between frames.
**Warning signs:** Crash when disconnecting DHU, switching from `vagcan` to Google Maps, or toggling split-screen.

### Pitfall 4: macOS Gatekeeper Quarantine & Missing Head Unit Server on DHU 2.0
**What goes wrong:** `./desktop-head-unit` exits immediately with `Killed: 9` or `cannot be opened because the developer cannot be verified`, OR launches and immediately prints `Connection refused` on port `5277`.
**Why it happens:**
1. `sdkmanager "extras;google;auto"` downloads an unsigned/quarantined x86_64 macOS binary (`desktop-head-unit`) without execute bit set.
2. DHU connects over `adb forward tcp:5277 tcp:5277` to Android Auto's **Head Unit Server** running on the phone — if the user hasn't tapped *Start head unit server* in Android Auto Developer Settings, port 5277 refuses connections.
**How to avoid:** `just aa-dhu` automatically runs `chmod +x` and `xattr -dr com.apple.quarantine` on `$ANDROID_HOME/extras/google/auto`, verifies `adb get-state == device`, sets `adb forward tcp:5277 tcp:5277`, prints a clear reminder to start the Head Unit Server on the phone, and launches `desktop-head-unit`. (Rosetta 2 is already verified present on this Apple Silicon Mac.)
**Warning signs:** `Killed: 9`, `Permission denied`, or `Unable to connect to localhost:5277`.

### Pitfall 5: Missing Manifest Entries Silently Hide the App in Android Auto
**What goes wrong:** APK installs cleanly on Pixel 9 and `MainActivity` opens, yet `vagcan` never appears in the Android Auto launcher (on DHU or in the car).
**Why it happens:** Missing any one of:
- `<meta-data android:name="com.google.android.gms.car.application" android:resource="@xml/automotive_app_desc" />`
- `res/xml/automotive_app_desc.xml` containing `<automotiveApp><uses name="template" /></automotiveApp>`
- `<meta-data android:name="androidx.car.app.minCarApiLevel" android:value="1" />`
- `<uses-permission android:name="androidx.car.app.ACCESS_SURFACE" />` and `<uses-permission android:name="androidx.car.app.NAVIGATION_TEMPLATES" />`
- `android:exported="true"` on the `CarAppService` with both `<action android:name="androidx.car.app.CarAppService" />` and `<category android:name="androidx.car.app.category.NAVIGATION" />`
- `HostValidator.ALLOW_ALL_HOSTS_VALIDATOR` (or proper host allowlist) in `createHostValidator()`
**How to avoid:** Include all 6 items verbatim and verify with `adb logcat -s CAR.VALIDATOR CarAppService AndroidRuntime`.

### Pitfall 6: Android 15/16 Sideloading (`CAR.VALIDATOR`) & `adb install -i` Argument Ordering
**What goes wrong:**
1. Putting `-i com.android.vending` *after* the APK path causes `adb install` to fail with `unknown option`.
2. Even with `adb install -r -i com.android.vending <apk>` and Android Auto Developer Settings → **Unknown sources** enabled, newer Android Auto versions on Android 15/16 may apply stricter `CAR.VALIDATOR` checks to `NAVIGATION` category apps not downloaded from Google Play.
**How to avoid:**
1. In `just aa-install`, place all flags (`-r -i com.android.vending`) **before** the APK path, verify the recorded installer via `adb shell pm list packages -i dev.vagcan.dash` (`installer=com.android.vending`), and keep a `plain` mode (`just aa-install plain` → `adb install -r`) plus fallback to `adb push` + `adb shell pm install -r -i com.android.vending` if host `adb` ever rejects `-i`.
2. Document exact Pixel 9 Developer Settings steps (Settings → Connected devices → Connection preferences → Android Auto → tap Version 10x → `⋮` → Developer settings → Application mode = Developer + Unknown sources = ON) and `adb logcat | grep -iE 'CAR\.VALIDATOR|dev\.vagcan\.dash'` diagnostics so the Phase 6 hardware checkpoint produces definitive ground-truth evidence on Pixel 9 + the real head unit.

## Code Examples

Verified patterns directly matching `androidx.car.app:app:1.7.0` (`dl.google.com` AOSP source JAR):

### `apps/android/app/src/main/res/xml/automotive_app_desc.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<automotiveApp>
    <uses name="template" />
</automotiveApp>
```

### `apps/android/app/src/main/AndroidManifest.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="androidx.car.app.ACCESS_SURFACE" />
    <uses-permission android:name="androidx.car.app.NAVIGATION_TEMPLATES" />

    <application
        android:allowBackup="false"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:supportsRtl="true">

        <meta-data
            android:name="com.google.android.gms.car.application"
            android:resource="@xml/automotive_app_desc" />

        <meta-data
            android:name="androidx.car.app.minCarApiLevel"
            android:value="1" />

        <activity
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

        <service
            android:name=".car.VagcanCarAppService"
            android:exported="true"
            android:icon="@mipmap/ic_launcher"
            android:label="@string/app_name">
            <intent-filter>
                <action android:name="androidx.car.app.CarAppService" />
                <category android:name="androidx.car.app.category.NAVIGATION" />
            </intent-filter>
        </service>
    </application>
</manifest>
```

### `VagcanCarAppService.kt`, `VagcanCarSession.kt`, `PocNavigationScreen.kt`
```kotlin
// Source: Verified against androidx.car.app:app:1.7.0-sources.jar
package dev.vagcan.dash.car

import android.content.Intent
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

class VagcanCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator {
        // PoC / sideload gate: accept DHU and Android Auto hosts without Play allowlist friction.
        // Phase 9/10 can tighten to ALLOW_HOSTS_VALIDATOR if desired.
        return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
    }

    override fun onCreateSession(): Session = VagcanCarSession()
}

class VagcanCarSession : Session() {
    private var renderer: SurfaceRenderer? = null

    override fun onCreateScreen(intent: Intent): Screen {
        val surfaceRenderer = SurfaceRenderer()
        renderer = surfaceRenderer
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                carContext.getCarService(AppManager::class.java)
                    .setSurfaceCallback(surfaceRenderer)
            }

            override fun onDestroy(owner: LifecycleOwner) {
                carContext.getCarService(AppManager::class.java)
                    .setSurfaceCallback(null)
                surfaceRenderer.release()
                renderer = null
            }
        })
        return PocNavigationScreen(carContext)
    }
}

class PocNavigationScreen(carContext: CarContext) : Screen(carContext) {
    override fun onGetTemplate(): Template = buildPocTemplate()

    companion object {
        fun buildPocTemplate(): NavigationTemplate {
            // NavigationTemplate.Builder.build() throws IllegalStateException if actionStrip is null,
            // and ActionStrip.Builder.build() throws IllegalStateException if empty.
            val minimalStrip = ActionStrip.Builder()
                .addAction(
                    Action.Builder()
                        .setTitle("vagcan")
                        .setOnClickListener { /* PoC no-op; auto-hides after ~10s */ }
                        .build()
                )
                .build()

            return NavigationTemplate.Builder()
                .setActionStrip(minimalStrip)
                .build()
        }
    }
}
```

### `SurfaceRenderer.kt` (Synchronized 60 fps Hardware Canvas Loop with Safe Fallback)
```kotlin
package dev.vagcan.dash.car

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.Surface
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import java.util.concurrent.locks.LockSupport
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class SurfaceRenderer : SurfaceCallback {
    private val surfaceLock = Any()
    private var surface: Surface? = null
    private var width: Int = 0
    private var height: Int = 0
    private var dpi: Int = 0
    private var visibleArea: Rect? = null
    private var stableArea: Rect? = null

    private var useHardwareCanvas: Boolean = true
    private var hwCanvasEverSucceeded: Boolean = false

    @Volatile
    private var running: Boolean = false
    private var renderThread: Thread? = null

    private val fpsTracker = FpsTracker()

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        stopRenderThread()
        synchronized(surfaceLock) {
            surface?.release()
            surface = surfaceContainer.surface
            width = surfaceContainer.width
            height = surfaceContainer.height
            dpi = surfaceContainer.dpi
            visibleArea = null
            stableArea = null
            useHardwareCanvas = true
            hwCanvasEverSucceeded = false
            fpsTracker.reset()
        }
        if (surfaceContainer.surface != null && surfaceContainer.width > 0 && surfaceContainer.height > 0) {
            startRenderThread()
        }
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        synchronized(surfaceLock) {
            this.visibleArea = Rect(visibleArea)
        }
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        synchronized(surfaceLock) {
            this.stableArea = Rect(stableArea)
        }
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        release()
    }

    fun release() {
        stopRenderThread()
        synchronized(surfaceLock) {
            surface?.release()
            surface = null
            width = 0
            height = 0
            dpi = 0
            visibleArea = null
            stableArea = null
        }
    }

    private fun startRenderThread() {
        running = true
        val startNs = System.nanoTime()
        renderThread = Thread({
            val framePeriodNs = 16_666_667L // 60 fps target
            while (running) {
                val frameStartNs = System.nanoTime()
                val ok = drawFrame(frameStartNs, startNs)
                if (!ok) break
                val elapsedNs = System.nanoTime() - frameStartNs
                val sleepNs = framePeriodNs - elapsedNs
                if (sleepNs > 0L && running) {
                    LockSupport.parkNanos(sleepNs)
                }
            }
        }, "vagcan-aa-render").apply {
            isDaemon = true
            start()
        }
    }

    private fun stopRenderThread() {
        running = false
        val thread = renderThread
        renderThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            thread.interrupt()
            try {
                thread.join(500L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun drawFrame(nowNs: Long, startNs: Long): Boolean {
        synchronized(surfaceLock) {
            val s = surface ?: return false
            if (!s.isValid) return false

            var canvas: Canvas? = null
            try {
                canvas = lockBestCanvas(s) ?: return false
                val fps = fpsTracker.onFrame(nowNs)
                val elapsedSec = (nowNs - startNs) / 1_000_000_000f
                val safeRect = stableArea?.takeIf { !it.isEmpty }
                    ?: visibleArea?.takeIf { !it.isEmpty }
                    ?: Rect(0, 0, canvas.width, canvas.height)
                val mode = if (useHardwareCanvas) "HW" else "SW"
                renderPocScene(canvas, safeRect, width, height, dpi, fps, elapsedSec, mode)
            } catch (_: IllegalArgumentException) {
                return false
            } catch (_: IllegalStateException) {
                return false
            } finally {
                if (canvas != null) {
                    try {
                        s.unlockCanvasAndPost(canvas)
                    } catch (_: IllegalArgumentException) {
                        // Surface torn down concurrently by host
                    } catch (_: IllegalStateException) {
                        // Surface torn down concurrently by host
                    }
                }
            }
            return true
        }
    }

    private fun lockBestCanvas(s: Surface): Canvas? {
        if (useHardwareCanvas) {
            try {
                val c = s.lockHardwareCanvas()
                hwCanvasEverSucceeded = true
                return c
            } catch (_: UnsupportedOperationException) {
                if (hwCanvasEverSucceeded || !s.isValid) return null
                useHardwareCanvas = false
            } catch (_: IllegalStateException) {
                if (hwCanvasEverSucceeded || !s.isValid) return null
                useHardwareCanvas = false
            } catch (_: Surface.OutOfResourcesException) {
                if (hwCanvasEverSucceeded || !s.isValid) return null
                useHardwareCanvas = false
            }
        }
        return if (s.isValid) s.lockCanvas(null) else null
    }
}
```

### `justfile` Recipes Pattern (matches repo `bash -euo pipefail` style)
```just
# ---- Android Auto (apps/android) ------------------------------------------------------------

aa_dir := "apps/android"
aa_apk := "apps/android/app/build/outputs/apk/debug/app-debug.apk"
aa_pkg := "dev.vagcan.dash"

# resolve JDK 21 (default system JDK on macOS may be 26+, which Gradle 8.13 does not support)
_aa-java:
    #!/usr/bin/env bash
    set -euo pipefail
    if [ -n "${VAGCAN_AA_JAVA_HOME:-}" ]; then echo "$VAGCAN_AA_JAVA_HOME"; exit 0; fi
    if [ -x /usr/libexec/java_home ]; then
        /usr/libexec/java_home -v 21
    elif [ -n "${JAVA_HOME:-}" ]; then
        echo "$JAVA_HOME"
    else
        echo "OpenJDK 21 not found. Install Temurin 21 or set VAGCAN_AA_JAVA_HOME." >&2
        exit 1
    fi

# resolve Android SDK root
_aa-sdk:
    #!/usr/bin/env bash
    set -euo pipefail
    for candidate in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" /opt/homebrew/share/android-commandlinetools "$HOME/Library/Android/sdk"; do
        if [ -n "$candidate" ] && [ -d "$candidate/platforms" ]; then
            echo "$candidate"
            exit 0
        fi
    done
    echo "Android SDK not found. Set ANDROID_HOME or install android-commandlinetools." >&2
    exit 1

# build the Android Auto debug APK (selects OpenJDK 21 automatically)
aa-build:
    #!/usr/bin/env bash
    set -euo pipefail
    java_home="$(just _aa-java)"
    sdk_root="$(just _aa-sdk)"
    (cd "{{aa_dir}}" && JAVA_HOME="$java_home" ANDROID_HOME="$sdk_root" ANDROID_SDK_ROOT="$sdk_root" ./gradlew assembleDebug)
    echo "Built: {{aa_apk}}"

# run Android JVM unit tests
aa-test:
    #!/usr/bin/env bash
    set -euo pipefail
    java_home="$(just _aa-java)"
    sdk_root="$(just _aa-sdk)"
    (cd "{{aa_dir}}" && JAVA_HOME="$java_home" ANDROID_HOME="$sdk_root" ANDROID_SDK_ROOT="$sdk_root" ./gradlew testDebugUnitTest)

# install the debug APK on a connected phone (`just aa-install` uses -i com.android.vending; `just aa-install plain` uses plain adb install -r)
aa-install mode="vending": aa-build
    #!/usr/bin/env bash
    set -euo pipefail
    sdk_root="$(just _aa-sdk)"
    adb_bin="${sdk_root}/platform-tools/adb"
    [ -x "$adb_bin" ] || adb_bin="$(command -v adb)"
    case "{{mode}}" in
        vending)
            if ! "$adb_bin" install -r -i com.android.vending "{{aa_apk}}"; then
                echo "direct adb install -i failed; falling back to pm install via /data/local/tmp" >&2
                "$adb_bin" push "{{aa_apk}}" /data/local/tmp/vagcan-debug.apk
                "$adb_bin" shell pm install -r -i com.android.vending /data/local/tmp/vagcan-debug.apk
                "$adb_bin" shell rm -f /data/local/tmp/vagcan-debug.apk
            fi
            ;;
        plain)
            "$adb_bin" install -r "{{aa_apk}}"
            ;;
        *)
            echo "error: unknown install mode '{{mode}}' (expected 'vending' or 'plain')" >&2
            exit 1
            ;;
    esac
    "$adb_bin" shell pm list packages -i "{{aa_pkg}}"

# ensure DHU 2.0 (extras;google;auto) is installed, forward tcp:5277, and launch Desktop Head Unit
aa-dhu *args:
    #!/usr/bin/env bash
    set -euo pipefail
    java_home="$(just _aa-java)"
    sdk_root="$(just _aa-sdk)"
    adb_bin="${sdk_root}/platform-tools/adb"
    [ -x "$adb_bin" ] || adb_bin="$(command -v adb)"
    dhu_dir="${sdk_root}/extras/google/auto"
    dhu_bin="${dhu_dir}/desktop-head-unit"
    if [ ! -e "$dhu_bin" ]; then
        echo "Installing Android Auto Desktop Head Unit (extras;google;auto)..." >&2
        JAVA_HOME="$java_home" sdkmanager --sdk_root="$sdk_root" "extras;google;auto"
    fi
    chmod +x "$dhu_bin"
    if [ "$(uname -s)" = "Darwin" ]; then
        xattr -dr com.apple.quarantine "$dhu_dir" 2>/dev/null || true
    fi
    "$adb_bin" forward tcp:5277 tcp:5277
    echo "DHU forwarding tcp:5277 -> phone. Ensure Android Auto Developer Settings -> 'Start head unit server' is active." >&2
    exec "$dhu_bin" {{args}}
```

## State of the Art

| Old Approach | Current Approach | When Changed | Impact |
|--------------|------------------|--------------|--------|
| Legacy `aauto-sdk` / `CarActivity` | Jetpack Car App Library (`androidx.car.app:app` + `app-projected`) | 2021–2024 (legacy broken on Android 14+) | Only supported API for Android Auto on Pixel 9 (Android 15/16). |
| `MapTemplate` / `PlaceListNavigationTemplate` | `NavigationTemplate` (full-bleed surface) or `MapWithContentTemplate` (API 7+) | `androidx.car.app` 1.7.0 | `NavigationTemplate` remains the primary non-deprecated full-bleed surface template (Car API Level 1+). |
| CPU-only `Surface.lockCanvas()` | `Surface.lockHardwareCanvas()` with first-frame CPU fallback | API 23+ (our `minSdk` is 29) | GPU-accelerated 60 fps 2D Canvas drawing directly into Android Auto's H.264 projection `Surface`. |
| `sdkmanager` CLI | `android sdk` (Android CLI) / `sdkmanager` 22.0 | Android cmdline-tools 22.0 | `sdkmanager` still works (prints deprecation notice); both install `"extras;google;auto"`. |

**Deprecated/outdated:**
- `aauto-sdk` / `CarActivity`: broken on Android 14–16, explicitly out of scope.
- `MapTemplate` / `RoutePreviewNavigationTemplate`: deprecated in `androidx.car.app:1.7.0`; `NavigationTemplate` is current and works from Car API Level 1.

## Assumptions Log

| # | Claim | Section | Risk if Wrong |
|---|-------|---------|---------------|
| A1 | Pixel 9 (Android 15/16) Android Auto `CAR.VALIDATOR` will show and launch a locally sideloaded `NAVIGATION` `CarAppService` (`dev.vagcan.dash`) on the real vehicle head unit when installed via `adb install -r -i com.android.vending` (or plain `adb install -r`) with Android Auto Developer Mode + Unknown Sources enabled. | Summary, Pitfall 6 | **This is the explicit hardware gate of Phase 6 (`AAPOC-03`).** If `CAR.VALIDATOR` blocks sideloaded `NAVIGATION` apps on Android 15/16 despite `-i com.android.vending` + Unknown Sources, the hardware checkpoint surfaces it immediately before Phases 7–10 begin (options then: Play Console Internal Testing track or alternative sideloading mechanism). |
| A2 | DHU 2.0 (`extras;google;auto`) runs cleanly under Rosetta 2 on macOS `Darwin 24.6.0 (arm64)` without missing `libusb` / OpenGL dylibs after `xattr -dr com.apple.quarantine`. | Environment Availability, Pitfall 4 | Medium — Rosetta 2 is verified installed (`x86_64`), and `extras;google;auto` 2.0 is verified available in `sdkmanager --list`, but DHU has not yet been downloaded/launched on this specific macOS 15.6 host. Testing `just aa-dhu` during Phase 6 execution verifies it directly. |
| A3 | `NavigationTemplate` with a 1-item custom `ActionStrip` auto-hides the strip after ~10 seconds on current Android Auto / DHU 2.0, leaving the full animated canvas visible. | Pitfall 1, Code Examples | Low — worst case, a small unobtrusive `vagcan` pill remains in the corner while the rest of the canvas animates at 60 fps. |

## Open Questions (RESOLVED)

1. **Pixel 9 Android 15/16 `CAR.VALIDATOR` behavior for sideloaded `NAVIGATION` apps (Hardware Gate `AAPOC-03`) — RESOLVED**
   - **Resolution:** Empirically gated by Plan `06-02` Task 3 (`checkpoint:human-verify`, blocking) on Pixel 9 + the real vehicle head unit, testing `just aa-install` (`-i com.android.vending` with `pm install` fallback) and optional `just aa-install plain`, verifying Customize Launcher + DHU 2.0 + real car projection, and capturing `adb logcat -d | grep -iE 'CAR\.VALIDATOR|dev\.vagcan\.dash|VagcanCar|CarAppService|AndroidRuntime'` if blocked before any Phase 7–10 work starts.

2. **DHU 2.0 license prompt on first `sdkmanager "extras;google;auto"` run — RESOLVED**
   - **Resolution:** Standardized across both `just aa-dhu` (Plan `06-02` Task 1) and macOS DHU provisioning (Plan `06-02` Task 2) using the SIGPIPE-safe pattern `{ yes || true; } | JAVA_HOME="$java_home" "$sdkmanager_bin" --sdk_root="$sdk_root" "extras;google;auto"` followed by `test -e "$dhu_bin"`, so license prompts succeed cleanly under `set -euo pipefail` in both interactive and non-interactive shells.

## Environment Availability

Probed directly on this macOS Apple Silicon host (`Darwin 24.6.0 arm64`) on 2026-12-31:

| Dependency | Required By | Available | Version | Fallback |
|------------|------------|-----------|---------|----------|
| OpenJDK 21 (`/usr/libexec/java_home -v 21`) | Gradle 8.13 + AGP 8.13.2 (`just aa-build`) | ✓ | `21.0.12 (arm64)` at `/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home` | — |
| Android SDK `platforms/android-36` | `compileSdk = 36` | ✓ | API 36 at `/opt/homebrew/share/android-commandlinetools/platforms/android-36` | — |
| Android SDK `build-tools/36.0.0` | APK packaging (`aapt2`/`d8`/`apksigner`) | ✓ | `36.0.0` | — |
| `adb` (`platform-tools`) | `just aa-install`, `just aa-dhu` | ✓ | `1.0.41` / `35.0.2-12147458` | — |
| `sdkmanager` | Installing `extras;google;auto` | ✓ | `22.0` at `/opt/homebrew/bin/sdkmanager` | — |
| Rosetta 2 (`arch -x86_64`) | Running x86_64 DHU 2.0 binary on arm64 | ✓ | `x86_64` verified via `arch -x86_64 uname -m` | — |
| Global `gradle` CLI | Generating initial `gradlew` wrapper once | ✗ | — | Download official `gradle-8.13-bin.zip` (SHA-256 verified) to `/tmp` to run `gradle wrapper`, then delete `/tmp` copy; commit `gradlew` + `gradle-wrapper.jar` |
| DHU 2.0 (`extras;google;auto`) | `just aa-dhu` (`AAPOC-02`) | ✗ | `2.0` available in `sdkmanager --list` | Auto-installed on first `just aa-dhu` run via `sdkmanager "extras;google;auto"` |
| Pixel 9 + Real Vehicle Head Unit | Hardware checkpoint (`AAPOC-03`) | Manual | Owner hardware | Human verification checkpoint at end of Phase 6 |

**Missing dependencies with no fallback:**
- None (both global `gradle` and `extras;google;auto` have clean automated fallbacks; Pixel 9 + real car is the planned end-of-phase hardware checkpoint).

**Missing dependencies with fallback:**
- Global `gradle` → one-time `/tmp` Gradle 8.13 bootstrap to generate committed `apps/android/gradlew`.
- `extras;google;auto` → installed automatically by `just aa-dhu` via `sdkmanager`.

## Validation Architecture

### Test Framework
| Property | Value |
|----------|-------|
| Framework | JUnit `4.13.2` (Android JVM unit tests via Gradle `testDebugUnitTest`) + existing Rust workspace suite (`just check`) |
| Config file | `apps/android/app/build.gradle.kts` (`testImplementation("junit:junit:4.13.2")`) — created in Wave 1 |
| Quick run command | `just aa-test` (`JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew testDebugUnitTest`) |
| Full suite command | `just aa-build && just aa-test && just check` |

### Phase Requirements → Test Map
| Req ID | Behavior | Test Type | Automated Command | File Exists? |
|--------|----------|-----------|-------------------|-------------|
| AAPOC-01 | `FpsTracker` computes accurate rolling FPS & handles reset/zero-dt; `PocNavigationScreen.buildPocTemplate()` produces a valid `NavigationTemplate` with non-empty `ActionStrip` (does not throw `IllegalStateException`) | unit (JVM) | `just aa-test` | ❌ Wave 1 (new project) |
| AAPOC-01 | Debug APK builds cleanly with `compileSdk 36`, `minSdk 29`, `applicationId dev.vagcan.dash`, manifest permissions/metadata merged (`ACCESS_SURFACE`, `NAVIGATION_TEMPLATES`, `minCarApiLevel`, `automotive_app_desc`) | build + manifest inspection | `just aa-build` + `aapt2 dump badging` / `apkanalyzer` check on `app-debug.apk` | ❌ Wave 1 |
| AAPOC-01 | Rust workspace CI checks stay 100% green and unaffected by `apps/android/` | regression | `just check` | ✅ Existing |
| AAPOC-02 | `just aa-dhu` installs DHU 2.0, clears macOS quarantine, forwards `tcp:5277`, and launches DHU showing live animated canvas + FPS + resolution | manual-only (GUI + physical phone Head Unit Server) | `just aa-dhu` (interactive verification) | ❌ Wave 2 |
| AAPOC-03 | `just aa-install` (`vending` and `plain`) installs onto Pixel 9 (`installer=com.android.vending` verified via `pm list packages -i dev.vagcan.dash`) and renders smoothly in Android Auto on real vehicle head unit | hardware checkpoint (manual-only: Pixel 9 + real vehicle) | `just aa-install` + real car verification | ❌ Wave 2 |

### Sampling Rate
- **Per task commit:** `just aa-test` (and `just aa-build` on build/manifest changes)
- **Per wave merge:** `just aa-build && just aa-test && just check`
- **Phase gate:** Full automated suite green (`just aa-build && just aa-test && just check`) + DHU verification (`AAPOC-02`) + Pixel 9 real-vehicle hardware checkpoint (`AAPOC-03`) before Phase 7

### Wave 0 Gaps
- [ ] `apps/android/` Gradle project scaffold (`gradlew`, `settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts`) — greenfield directory for Phase 6
- [ ] `apps/android/app/src/test/java/dev/vagcan/dash/car/FpsTrackerTest.kt` — covers pure-Kotlin FPS window calculation
- [ ] `apps/android/app/src/test/java/dev/vagcan/dash/car/PocTemplateTest.kt` — covers `NavigationTemplate` construction & mandatory `ActionStrip` invariant (`AAPOC-01`)

## Security Domain

### Applicable ASVS Categories

| ASVS Category | Applies | Standard Control |
|---------------|---------|------------------|
| V2 Authentication | no | No user accounts, login, or network auth in Phase 6 PoC |
| V3 Session Management | no | No web/token sessions (Android Auto `Session` is local Binder IPC managed by OS) |
| V4 Access Control | yes | `CarAppService` MUST be `android:exported="true"` for Android Auto to bind; `createHostValidator()` controls which packages may bind. `HostValidator.ALLOW_ALL_HOSTS_VALIDATOR` is intentional for the Phase 6 PoC / DHU / sideload gate (renders only synthetic animation, zero PII, zero BLE/CAN access); Phases 9–10 should evaluate tightening to `HostValidator.Builder` allowlisting Google Android Auto + DHU signatures. |
| V5 Input Validation | minimal | `SurfaceContainer` dimensions (`width > 0 && height > 0 && surface != null`) and `visibleArea`/`stableArea` rects validated before drawing; zero network/BLE/user input in Phase 6. |
| V6 Cryptography | no | Standard Android debug keystore signing via AGP (`assembleDebug`); Gradle wrapper bootstrap verifies official SHA-256 checksum. |

### Known Threat Patterns for Android Auto (`CarAppService`)

| Pattern | STRIDE | Standard Mitigation |
|---------|--------|---------------------|
| Unauthorized local app binding to exported `CarAppService` | Elevation of Privilege / Spoofing | Acceptable in Phase 6 PoC (zero sensitive data or hardware access); `MainActivity` exposes no sensitive actions; `android:allowBackup="false"` set in manifest; document tightening `HostValidator` before Phase 9 BLE/profile integration. |
| Compromised Gradle wrapper binary | Tampering | Verify `gradle-8.13-bin.zip` against official `services.gradle.org` SHA-256 before generating `gradle-wrapper.jar`; never download unverified wrapper JARs from third-party repos. |
| Unintended commit of local SDK paths or keystores | Information Disclosure | Ignore `apps/android/local.properties`, `*.jks`, `*.keystore`, and `apps/android/build/` in root `.gitignore`. |

## Sources

### Primary (HIGH confidence)
- `dl.google.com/dl/android/maven2/androidx/car/app/app/1.7.0/app-1.7.0-sources.jar` — Verified verbatim `NavigationTemplate.java` (`mActionStrip == null` → `IllegalStateException`), `ActionStrip.java` (`mActions.isEmpty()` → `IllegalStateException`), `ActionsConstraints.java`, `AppManager.java` (`setSurfaceCallback`), `AppInfo.java` (`androidx.car.app.minCarApiLevel`), `HostValidator.java` (`ALLOW_ALL_HOSTS_VALIDATOR`), `CarAppService.java`, `SurfaceCallback.java`, `SurfaceContainer.java`.
- `dl.google.com/dl/android/maven2/androidx/car/app/app/1.7.0/app-1.7.0.aar` & `app-projected-1.7.0.aar` — Verified `aar-metadata.properties` (`minCompileSdk=34`, `minAndroidGradlePluginVersion=1.0.0`) and merged manifests.
- `dl.google.com/dl/android/maven2/com/android/tools/build/gradle/maven-metadata.xml` — Verified AGP `8.13.2` availability.
- `repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-gradle-plugin/2.1.21/` & `junit/junit/4.13.2/` — Verified Maven Central artifact availability.
- `services.gradle.org/distributions/gradle-8.13-bin.zip.sha256` — Verified Gradle `8.13` checksum (`20f1b1176237254a6fc204d8434196fa11a4cfb387567519c61556e8710aed78`).
- Local macOS host probe (`/usr/libexec/java_home -V`, `sdkmanager --list`, `adb --version`, `adb --help`, `arch -x86_64 uname -m`) — Verified OpenJDK `21.0.12`, `platforms/android-36`, `build-tools/36.0.0`, `adb 35.0.2`, `extras;google;auto 2.0`, Rosetta 2.
- In-repo files: `AGENTS.md`, `justfile`, `.gitignore`, `Cargo.toml`, `.github/workflows/ci.yml`, `.planning/phases/06-android-auto-poc-pixel-9-sideload-gate/06-CONTEXT.md`, `.planning/REQUIREMENTS.md`, `.planning/ROADMAP.md`.

### Secondary (MEDIUM confidence)
- Android Developers documentation (`developer.android.com`) via web search — AGP 8.13 / Gradle 8.13 / JDK 21 / `compileSdk 36` compatibility matrix, `NavigationTemplate` & `SurfaceCallback` guides, DHU 2.0 setup & `adb forward tcp:5277 tcp:5277`, `android/car-samples` `SurfaceRenderer` pattern.

### Tertiary (LOW confidence)
- Community reports on Android 15/16 Android Auto `CAR.VALIDATOR` behavior with `adb install -i com.android.vending` and `Unknown sources` for sideloaded `NAVIGATION` apps — explicitly logged in Assumptions Log (A1) to be empirically resolved by the Phase 6 Pixel 9 + real vehicle hardware gate.

## Metadata

**Confidence breakdown:**
- Standard stack: HIGH — every Gradle, AGP, Kotlin, `androidx.car.app`, and JUnit version verified directly against `dl.google.com`, `repo1.maven.org`, and `services.gradle.org`.
- Architecture & API invariants: HIGH — `NavigationTemplate`, `ActionStrip`, `SurfaceCallback`, `SurfaceContainer`, `AppManager`, `CarAppService`, and `AppInfo` verified directly from AOSP `app-1.7.0-sources.jar`.
- Local toolchain & DHU: HIGH for Java 21 / Android SDK / `adb` / `sdkmanager` / Rosetta 2 (locally probed); MEDIUM for first-time DHU 2.0 launch under macOS 15.6 until executed in Phase 6.
- Pixel 9 real-vehicle sideloading: LOW/ASSUMED by design — retiring this exact risk is the purpose of Phase 6's hardware gate.

**Research date:** 2026-12-31
**Valid until:** 2027-01-30 (30 days; Android Auto host policy on Pixel 9 is verified empirically at Phase 6 gate)
