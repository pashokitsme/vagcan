# Phase 6: Android Auto PoC & Pixel 9 Sideload Gate - Context

**Gathered:** 2026-12-31
**Status:** Ready for planning

<domain>
## Phase Boundary

Deliver a minimal standalone Gradle/Kotlin Android Auto PoC under `apps/android/` implementing `androidx.car.app.CarAppService` (`NAVIGATION` category) with `NavigationTemplate` and `SurfaceCallback` (`ACCESS_SURFACE`), build/DHU/install recipes in `justfile`, and verify sideloaded launch and live custom rendering on Pixel 9 + real vehicle head unit without Google Play Console.

</domain>

<decisions>
## Implementation Decisions

### Rendering Stack
- **D-01:** Use direct hardware `Canvas` rendering (`Surface.lockHardwareCanvas()`, with safe `Surface.lockCanvas()` fallback if hardware canvas is unavailable) for the Phase 6 PoC — minimal dependencies and fast builds to validate sideloading and 60 fps `SurfaceCallback` first; Jetpack Compose / `VirtualDisplay` rendering is deferred to Phases 9–10.

### PoC Screen Content
- **D-02:** Keep the Android Auto test surface strictly minimal — smooth continuous animation, live FPS counter, and reported head-unit screen resolution (`width × height`, DPI if exposed by `SurfaceContainer`). No Action Strip buttons or touch-logging UI in Phase 6.

### Build, DHU & Install Automation (`justfile`)
- **D-03:** Provide a full set of `just` recipes for the Android PoC:
  - `just aa-build`: builds the debug APK under `apps/android/`, automatically selecting `OpenJDK 21` (`/usr/libexec/java_home -v 21`) instead of system default JDK 26, and resolving Android SDK root (defaulting to `/opt/homebrew/share/android-commandlinetools` or `$ANDROID_HOME`/`$ANDROID_SDK_ROOT`).
  - `just aa-dhu`: ensures Android Auto Desktop Head Unit (`extras;google;auto`) is installed via `sdkmanager` if absent, sets up `adb forward tcp:5277 tcp:5277`, and launches DHU on macOS for local verification.
  - `just aa-install`: installs the built APK onto the connected Pixel 9 via `adb install -i com.android.vending -r` by default, with a `plain` mode/flag for standard `adb install -r` so both sideloading paths can be tested cleanly.

### APK Identity & SDK Targets
- **D-04:** Lock APK identity for Phase 6 and all downstream milestones — **Reversibility:** costly — changing `applicationId` later breaks sideloaded upgrades and creates duplicate launcher entries on Pixel 9:
  - `applicationId`: `dev.vagcan.dash`
  - Android Auto launcher label: `vagcan`
  - `minSdk`: `29` (Android 10)
  - `compileSdk`: `36` (already installed locally under `/opt/homebrew/share/android-commandlinetools/platforms/android-36`)
  - `targetSdk`: `35` or `36` (compatible with Android 15/16 on Pixel 9)

### Agent's Discretion
- Exact Gradle / AGP / Kotlin / `androidx.car.app` versions compatible with JDK 21 and `compileSdk 36` (e.g., Gradle 8.11–8.13 + AGP 8.7–8.9 + Kotlin 2.0–2.1 + `androidx.car.app:app:1.4.0` or latest stable 1.7.x).
- Minimal companion phone launcher `Activity` (so the app can be opened on Pixel 9 if needed to confirm install/version/instructions) and clean `.gitignore` entries for `apps/android/` Gradle build outputs (`build/`, `.gradle/`, `local.properties`).
- Visual styling of the minimal PoC canvas (clean dark background, crisp animated element, readable FPS and resolution readout).

</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Project & Milestone Specs
- `.planning/PROJECT.md` — v0.5 milestone goal, constraints, and non-negotiable `vagcan` invariants
- `.planning/REQUIREMENTS.md` — `AAPOC-01`, `AAPOC-02`, `AAPOC-03` and explicit Out of Scope exclusions
- `.planning/ROADMAP.md` — Phase 6 goal, success criteria, and Pixel 9 + real vehicle hardware checkpoint
- `AGENTS.md` — Mandatory commit conventions (`Assisted-By:`), `just` recipe conventions, and workspace rules

### Build & Workspace Integration
- `justfile` — Existing recipe style (`set shell := ["bash", "-euo", "pipefail", "-c"]`, grouped sections, helper recipes)
- `.gitignore` — Root ignore rules to extend for Android/Gradle build artifacts without breaking Rust/LFS ignores

</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Assets
- `justfile`: Established top-level command runner for all local build/check/device workflows; new `aa-*` recipes belong in a dedicated section here.

### Established Patterns
- Local macOS environment already has `OpenJDK 21.0.12` (`/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home`) alongside default `OpenJDK 26.0.2`, plus Android Commandline Tools at `/opt/homebrew/share/android-commandlinetools` (`android-26`, `android-34`, `android-36`, `build-tools` `26.0.3`/`34.0.0`/`36.0.0`, `adb`, `sdkmanager`).
- `just check` runs Rust workspace checks and must remain completely unaffected and green after adding `apps/android/` (Gradle project sits outside `Cargo.toml` workspace).

### Integration Points
- `apps/android/` (new directory): Self-contained Gradle project with Gradle wrapper (`gradlew`).
- `justfile`: New `aa-build`, `aa-install`, `aa-dhu` recipes.

</code_context>

<specifics>
## Specific Ideas

- Pixel 9 is available locally (advertises Wireless Debugging via mDNS on LAN, or USB cable) for direct `adb` install and real-vehicle verification at the end of Phase 6.
- PoC exists specifically to retire the Google Play / sideloading risk before Phase 7–10 work begins.

</specifics>

<deferred>
## Deferred Ideas

- Jetpack Compose / `VirtualDisplay` + `Presentation` rendering pipeline on `SurfaceCallback` — deferred to Phases 9–10.
- Action Strip buttons, page switching, BLE connection, and profile import — deferred to Phases 9–10.
- Touch/scroll input handling on `SurfaceCallback` — deferred to Phase 10 if needed.

### Reviewed Todos (not folded)
- `2026-12-05-replace-synthetic-sim-demos-with-real-car-captures-and-fill.md` — v0.4 README documentation media todo; unrelated to Phase 6 Android Auto PoC.

</deferred>

---

*Phase: 06-android-auto-poc-pixel-9-sideload-gate*
*Context gathered: 2026-12-31*
