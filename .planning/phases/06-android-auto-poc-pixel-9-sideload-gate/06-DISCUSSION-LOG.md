# Phase 6: Android Auto PoC & Pixel 9 Sideload Gate - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in CONTEXT.md — this log preserves the alternatives considered.

**Date:** 2026-12-31
**Phase:** 06-android-auto-poc-pixel-9-sideload-gate
**Areas discussed:** Rendering stack, PoC screen content, Build/DHU/install recipes, APK identity

---

## Rendering Stack (`SurfaceCallback`)

| Option | Description | Selected |
|--------|-------------|----------|
| Direct hardware `Canvas` (`Surface.lockHardwareCanvas`) | Minimal dependencies, fast build, validates sideloading + 60 fps `SurfaceCallback` first; Compose/`VirtualDisplay` deferred to Phases 9–10 | ✓ |
| `VirtualDisplay` + `Presentation` + Jetpack Compose | Heavier setup, tests final UI stack upfront | |
| Agent's discretion | — | |

**User's choice:** Direct hardware `Canvas` (`Surface.lockHardwareCanvas`) in PoC.

---

## PoC Screen Content

| Option | Description | Selected |
|--------|-------------|----------|
| Animation + FPS + resolution/DPI/safeArea + 2 Action Strip buttons + tap coordinates | Richer PoC diagnostics | |
| Minimal test screen — smooth animation, FPS, and screen resolution only | Strict minimum to validate projection and 60 fps rendering | ✓ |
| Agent's discretion | — | |

**User's choice:** Minimal test screen — smooth animation, live FPS counter, and screen resolution only.

---

## Build, DHU & Install Automation (`justfile`)

| Option | Description | Selected |
|--------|-------------|----------|
| Full `just` recipes (`aa-build`, `aa-dhu` with `sdkmanager` DHU setup, `aa-install` with `-i com.android.vending` and `plain` mode, auto JDK 21) | Reproducible one-command build, DHU, and Pixel 9 install | ✓ |
| `aa-build` and `aa-install` only (no DHU) | Skip DHU on macOS | |
| Agent's discretion | — | |

**User's choice:** Full set of `just` recipes including DHU installation and JDK 21 auto-selection.

---

## APK Identity & SDK Targets

| Option | Description | Selected |
|--------|-------------|----------|
| `dev.vagcan.dash`, label `"vagcan"`, `minSdk 29`, `compileSdk 36` | Stable identity across all v0.5 phases matching local SDK | ✓ |
| Agent's discretion | — | |

**User's choice:** `applicationId = dev.vagcan.dash`, launcher label `"vagcan"`, `minSdk 29`, `compileSdk 36`.

---

## Agent's Discretion

- Exact Gradle / AGP / Kotlin / `androidx.car.app` versions compatible with JDK 21 and `compileSdk 36`.
- Minimal companion launcher Activity and `.gitignore` rules for `apps/android/`.
- Visual styling of the minimal animated canvas.

## Deferred Ideas

- Jetpack Compose / `VirtualDisplay` rendering pipeline — Phases 9–10.
- Action Strip buttons and touch/scroll interaction testing — Phases 9–10.
- Pending v0.4 README real-car media todo — unrelated to Phase 6.
