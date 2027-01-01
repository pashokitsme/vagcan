# Phase 10: Custom Android Auto Dashboard UI - Research

**Researched:** 2026-12-31
**Domain:** Android Auto (`androidx.car.app:app:1.7.0` `NavigationTemplate` + `SurfaceCallback`), Jetpack Compose hosted on `VirtualDisplay` + `Presentation`, Rust UniFFI (`vag-mobile-core`) extension, BLE `Priority::Timing` subscription switching, profile-driven alarm & stopwatch state machines
**Confidence:** HIGH

<user_constraints>
## User Constraints (from CONTEXT.md)

### Locked Decisions
### D-01: Rendering Architecture (Jetpack Compose on Android Auto `SurfaceCallback`)
- Render the Android Auto UI using **Kotlin + Jetpack Compose** hosted inside a `VirtualDisplay` + `Presentation` + `ComposeView` attached to `NavigationTemplate`'s `SurfaceCallback` (`onSurfaceAvailable`, `onVisibleAreaChanged`, `onStableAreaChanged`, `onSurfaceDestroyed`), with Compose `Canvas` inside gauge and chart cards for smooth 60 fps interpolated animation from 10–20 Hz BLE telemetry updates.
- Implement a clean, leak-free `CarComposeSurfaceHost` providing `LifecycleOwner`, `SavedStateRegistryOwner`, `ViewModelStoreOwner`, and `OnBackPressedDispatcherOwner` (or Compose `Recomposer` scoped to surface lifecycle), tearing down `ComposeView`, `Presentation`, and `VirtualDisplay` deterministically in `onSurfaceDestroyed` and updating layout bounds cleanly on `onVisibleAreaChanged` / `onStableAreaChanged` (including Coolwalk split-screen ↔ fullscreen resize).
- Zero Android Studio dependency; everything builds via Gradle CLI (`just aa-test`, `just aa-build`, `just aa-install`, `just aa-dhu`).

### D-02: Visual Style (VAG Virtual Cockpit Operate)
- Follow the **VAG Virtual Cockpit Operate** dark instrument aesthetic (consistent with `impeccable` `Operate` mode and Phase 9's `VagcanTheme`):
  - Deep `#0B0F14` canvas, `#131A22` surface cards, hairline `#263241` borders, `#F1F5F9` primary text, `#94A3B8` secondary labels.
  - Large tabular monospace (`fontFeatureSettings = "tnum"`) numerals so values never jitter horizontally at 20 Hz.
  - Single `#38BDF8` cyan primary accent; `#22C55E` connected/ok; `#F59E0B` warning and `#EF4444` alarm reserved strictly for alerts.
- Respect `visibleArea` / `stableArea` safe insets so `NavigationTemplate`'s `ActionStrip` overlay never clips cards, headers, or gauges on either `800×400` Coolwalk split-screen or fullscreen wide head units (`1280×720+`).
- Responsive card grid adapts cleanly between compact Coolwalk split-screen (e.g. 2 columns) and wide fullscreen (e.g. 3–4 columns), with `WidgetStyle.CHART` spanning full width when appropriate.

### D-03: ActionStrip Navigation & Dynamic BLE Subscription Switching (`AAUI-02`)
- Use a compact 4-button `ActionStrip` on `NavigationTemplate`:
  - **`◀` (Previous page)** / **`▶` (Next page)** (or cycling/switching pages while in Telemetry mode; in Stopwatch/Faults modes, cleanly return to Telemetry or trigger mode-specific safe actions like `Reset` / `Rescan` while staying within AA's 4-action `ActionStrip` limit).
  - **`0–100`** (Stopwatch mode toggle).
  - **`Faults`** (Read-only ECU DTCs mode toggle).
- Display the active page title, page index (`1 / N` dots or label), active VIN/profile indicator, and compact BLE connection + `Quiet OLED` pill in the Compose top header bar on the surface.
- Switching between pages and modes dynamically drives `BleTelemetryService` / `SubscriptionDiffEngine`:
  - Telemetry page active → subscribes ONLY to that page's `ChannelSlot` DIDs (unsubscribing previous page DIDs cleanly).
  - Stopwatch active → unsubscribes general telemetry page DIDs (or replaces active set) and subscribes to the profile's road-speed DID with `SubscriptionPriorityData.TIMING` at 20 Hz (`50 ms`), so the ESP32 flushes speed readings immediately with zero batching delay.
  - Faults active → keeps strictly read-only `0x19 02 08` sequential ECU scan (`ACTION_SCAN_FAULTS`) with zero fault-clearing or write actions anywhere.

### D-04: Profile-Driven Visual Alarms with Hysteresis (`AAUI-03`)
- Implement a pure-Kotlin, JVM-unit-tested `AlarmEvaluator` evaluating:
  - Profile `DashAlarm` rules from `LoadedProfile.dashSeed()` (both `Bounds` `min`/`max` with `at`/`off` hysteresis and `Drift` actual-vs-specified `%` with `off_percent`, `hold_ms`, `min_setpoint`), plus per-slot `ChannelSlot.alarmMinAt` / `alarmMaxAt` bounds configured in `DashboardConfig`.
- Note: Check whether `vag-mobile-core` `DashSeedData` already exposes `alarms` and `stopwatch` from `vag_data_profile::DashProfile` — if not yet exposed in UniFFI, expose them cleanly in `vag-mobile-core` (0 B ESP32-C3 `fw-ram` delta).
- Visual presentation when an alarm fires:
  - Pulsing `#EF4444` red border and value highlight on the offending tile.
  - Compact top alert banner on the AA surface naming the channel and current value.
  - Auto-switch to the alarm's target page if the firing alarm belongs to a different page (with hysteresis clearing cleanly once value drops past `off`).

### D-05: Stopwatch `0–100` Acceleration View (`AAUI-04`)
- Implement a pure-Kotlin, JVM-unit-tested `StopwatchEngine` driven strictly by ESP32 `at_ms` timestamps (never phone `System.currentTimeMillis()`) from a `Priority::Timing` speed subscription (`dash.stopwatch.speed` + `km_h_per_unit` + `marks`, e.g., `60`, `100`).
- Lifecycle: Standstill (`0 km/h` held) → `ARMED / READY` → launch detected (`speed > 0`) → `RUNNING` (large live elapsed seconds `tnum`, live speed, live split cards) → `FINISHED` (final `0–100` + splits + session best), with one-tap safe `Reset` / re-arm.
- If no profile is loaded or the active profile has no stopwatch speed channel configured, show a clear honest empty state (never hardcode a speed DID like `7E1:380B` or `F40D`!).

### D-06: Honest Telemetry Only (Zero Demo/Fake Feed)
- Do **NOT** add any synthetic demo/preview telemetry generator.
- On DHU without a connected ESP32-C3 (or whenever any ECU/channel has no answer or is disconnected), every numeric card, gauge, chart, and stopwatch readout displays honest `--` verbatim alongside a clean `Disconnected` status indicator — never invented numbers.

### Claude's Discretion
- Exact Compose `Canvas` geometry, stroke widths, sweep angles, tick density, and easing curves for 60 fps gauge/sparkline interpolation.
- Exact `ActionStrip` icon vectors (standard Material vector drawables rendered via `CarIcon.Builder(IconCompat.createWithResource(...))`) and button arrangement when inside Stopwatch/Faults sub-modes while honoring Android Auto's max-4-action `ActionStrip` rule.
- Exact spacing/typography breakpoints between Coolwalk split-screen (`800×400`) and wide fullscreen (`1280×720+`).

### Deferred Ideas (OUT OF SCOPE)
- Opt-in synthetic Demo/Preview telemetry feed on DHU (explicitly rejected by user; keep DHU 100% honest `--` when disconnected)
- Bidirectional `dashcfg` OLED settings control (`FUT-01`), trip CSV/JSONL recording export (`FUT-02`), automatic multi-car VIN profile switching (`FUT-03`)
</user_constraints>

## Project Constraints (from AGENTS.md / GEMINI.md)

Extracted from `AGENTS.md` (`[VERIFIED: AGENTS.md:1-100]`):

- **Worktree isolation:** Work strictly inside `/Users/pavel.smirnov/Source/repos/vcds-android-auto` on branch `feat/android-auto`.
- **Commit messages (MANDATORY):** Conventional Commits (`feat:`, `fix:`, `refactor:`, `docs:`, `chore:`), impersonal subject lines, `Assisted-By: <Model Name> <noreply@provider>` trailer (never `Co-Authored-By:`).
- **Commands (`just`, MANDATORY):** Use `just aa-rust`, `just aa-test`, `just aa-build`, `just aa-install`, `just aa-dhu`, `just fmt`, and `just check` (`fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `research-check`, `fw-check`, `fw-ram`, `dead-code`).
- **Firmware RAM budget:** Phase 10 must NOT touch `vag-dash-fw` or any `no_std` crate (`vag-uds-*`, `vag-dash-render`, `vag-dash-core`). Extending `crates/mobile/vag-mobile-core` incurs **0 B** ESP32-C3 static-RAM delta (`just fw-ram` unchanged).
- **Safety (MANDATORY):** Never add a UDS write service. Allowlist is strictly `0x22`, `0x19`, `0x10`, `0x3E` (no coding, adaptation writes, fault clearing, or flashing). Faults view is strictly read-only (`0x19 02 08` / `0x19 02 FF`) with zero clear/erase controls.
- **No car-specific data in code (MANDATORY):** Never hardcode DIDs (not even a fallback speed DID like `F40D` or `380B`), scalings, unit names, or part numbers in Kotlin or Rust. Everything resolves from the imported `.vagprofile`.
- **Rust formatting:** Hard tabs, `tab_spaces = 2`, `max_width = 150`, Rust edition 2024; run `just fmt` after editing `vag-mobile-core`.
- **Operate UI craft floor** (`[VERIFIED: ~/.agents/skills/impeccable/reference/craft-floor.md:9-49]`): Contrast ≥4.5:1 body / ≥3:1 large numerals; tabular numerals (`tnum`) for live metrics; single elevation model (`1dp` hairline borders, no soft shadow + border "ghost cards"); radii 12–14dp for cards; vector drawables (never emoji/Unicode arrows standing in for icons on ActionStrip); zero kickers/eyebrows above headings; honest `--` states.

<phase_requirements>
## Phase Requirements

| ID | Description | Research Support |
|----|-------------|------------------|
| AAUI-01 | Custom hardware-accelerated dashboard rendered on `NavigationTemplate` `SurfaceCallback` displays bespoke telemetry gauges and charts with smooth 60 fps interpolation on Pixel 9 from 10–20 Hz BLE updates, showing `--` when unanswered (never invented values). | `CarComposeSurfaceHost` (`VirtualDisplay` + `Presentation` + `ComposeView` with per-surface `LifecycleOwner`/`SavedStateRegistryOwner`/`ViewModelStoreOwner` attached to `decorView`), Compose `Canvas` 60 fps `Animatable`/`animateFloatAsState` interpolation over `VagcanColors`, `stableArea` safe insets, responsive Coolwalk `800×400` ↔ fullscreen `1280×720+` grid. |
| AAUI-02 | Driver can switch between multiple telemetry pages (e.g., Engine, Gearbox, Electrical/Temps) via minimal Android Auto action strip controls, triggering dynamic BLE subscription switching. | `CarDashboardScreen` (`NavigationTemplate` `ActionStrip` verified against `ACTIONS_CONSTRAINTS_NAVIGATION`: max 4 actions, max 4 custom titles, max 1 primary action) + `VagcanApp.desiredSubscriptions()` + `SubscriptionDiffEngine.diffDesired()` emitting minimal `Unsubscribe`-then-`Subscribe` frames. |
| AAUI-03 | Live visual alarms (thresholds and hysteresis from the imported profile) highlight out-of-range channels directly on the dashboard surface. | Extend `vag-mobile-core` `DashSeed` to export `drift_alarms` (currently dropped at `profile.rs:320`) alongside `bound_alarms`; pure-Kotlin `AlarmEvaluator` aligned verbatim with `vag-dash-render/src/alarm.rs` (`Bounds` + `Drift`, `HOLD_MS = 2_500`, `BLINK_MS = 400`, per-episode silence, priority-ordered auto-page switch); pulsing `#EF4444` border + top alert banner on AA surface. |
| AAUI-04 | Dedicated Stopwatch / acceleration run view (`0–100`, splits) uses a `Priority::Timing` speed subscription with ESP32 `at_ms` timestamps and displays run results on the AA surface. | Extend `vag-mobile-core` `DashSeed` to export `DashSeedStopwatch { speed_channel, km_h_per_unit, marks }` (`profile.rs:151` currently drops `km_h_per_unit` and `marks`); upgrade `SubscriptionDiffEngine` for `SubscriptionPriorityData.TIMING` + `MAX_TIMING_SUBSCRIPTIONS = 1`; add lossless `SharedFlow<ReadingEvent>` on `TelemetryStore` carrying ESP32 `boardAtMs`; pure-Kotlin `StopwatchEngine` aligned verbatim with `vag-dash-render/src/stopwatch.rs` (`ARMING_HOLD_MS = 1_000`, `START_FIT_MS = 400`, `MIN_FIT_SAMPLES = 3`, `SILENCE_MS = 1_300`, constant-jerk `√v` + 2-point bracket launch fit, linear crossing interpolation). |
| AAUI-05 | Read-only Faults view requests ECU DTCs (`0x19`) via guarded BLE requests and displays decoded fault descriptions from the imported profile (strictly read-only, no fault clearing). | Add `BleTelemetryService.triggerFaultScanFromBoundClient(includeAllStatus)` so Android Auto never hits `ForegroundServiceStartNotAllowedException` when phone is locked; render read-only `CarFaultsView` on the Compose AA surface showing grouped ECU fault cards, decoded ODX/VCDS descriptions (or raw 6-hex when unknown), status pills (`Active`/`Confirmed`), and zero write/clear controls. |
</phase_requirements>

## Summary

Phase 10 replaces the Phase 6 `PocSurfaceRenderer` / `PocNavigationScreen` with a full Jetpack Compose dashboard rendered directly onto Android Auto's `NavigationTemplate` `SurfaceCallback` via a `VirtualDisplay` + `Presentation` + `ComposeView` host. All required AndroidX libraries (`androidx.car.app:app:1.7.0`, Compose BOM `2025.05.01` / `compose-ui:1.8.2`, `lifecycle-runtime-compose:2.9.0`, `lifecycle-viewmodel-compose:2.9.0`, `activity-compose:1.10.1`, and transitive `savedstate-android:1.3.0`) are already present in `apps/android/app/build.gradle.kts` — **zero new external Gradle or Cargo dependencies are required**.

Deep codebase inspection revealed **five exact, concrete upstream gaps** that must be closed in Wave 1 before building the AA UI:
1. **`vag-mobile-core` `DashSeed` drops `Drift` alarms and `Stopwatch` metadata:** `crates/mobile/vag-mobile-core/src/profile.rs:320` explicitly discards `DashAlarmRule::Drift { .. } => None`, and line 151/328 exports only `stopwatch_speed_channel: Option<u16>`, dropping `DashStopwatch.km_h_per_unit` and `DashStopwatch.marks` (both of which are already serialized in `vag-data-profile`). Exposing `drift_alarms` and `stopwatch` in `vag-mobile-core` touches zero `no_std` crates (**0 B** ESP32-C3 `fw-ram` delta).
2. **`SubscriptionDiffEngine` ignores priority changes and `MAX_TIMING_SUBSCRIPTIONS`:** `SubscriptionDiffEngine.kt:102,114` hardcodes `SubscriptionPriorityData.NORMAL`, checks only `existing.periodMs == desiredPeriodMs` (ignoring `priority` transitions like `NORMAL` → `TIMING`), and does not enforce `guard::MAX_TIMING_SUBSCRIPTIONS = 1`.
3. **`TelemetryStore` `StateFlow` conflation loses 20 Hz stopwatch samples & `NoAnswer` timestamps:** `LiveReading` already stores `boardAtMs: Long`, but `StateFlow` is conflated and `clearReadingsForDid` discards `boardAtMs` on `NoAnswer`. Adding a lossless `SharedFlow<ReadingEvent>` (buffer 64, `DROP_OLDEST`) guarantees `StopwatchEngine` receives every 20 Hz ESP32 `at_ms` sample (required for the 3-sample `400 ms` launch fit) and detects `SILENCE_MS = 1_300 ms` aborts accurately.
4. **`BleTelemetryService` fault scans from Android Auto can hit background FGS restrictions:** `VagcanCarSession` already binds `BleTelemetryService`, but fault scans currently only enter via `startForegroundService(ACTION_SCAN_FAULTS)`. Adding `triggerFaultScanFromBoundClient(includeAllStatus: Boolean)` on `BleTelemetryService` eliminates `ForegroundServiceStartNotAllowedException` on Android 14–17 when Pixel 9 is locked.
5. **Exact parity with proven ESP32 firmware math:** `crates/dash/vag-dash-render/src/alarm.rs` and `stopwatch.rs` already contain battle-tested hysteresis, drift-hold, silence-abort, and constant-jerk `√v` launch reconstruction math. Porting these state machines verbatim into pure-Kotlin, clock-injected `AlarmEvaluator` and `StopwatchEngine` classes gives 100% deterministic JVM unit tests and identical behavior between OLED and Android Auto.

**Primary recommendation:** Split Phase 10 into 4 tightly-scoped plans: (1) Rust `vag-mobile-core` `DashSeed` extension + `SubscriptionDiffEngine` `Priority::Timing` + `TelemetryStore` lossless `ReadingEvent` stream + bound fault scan; (2) Pure-Kotlin `AlarmEvaluator` + `StopwatchEngine` + `CarDashboardController` with comprehensive JVM tests; (3) `CarComposeSurfaceHost` (`VirtualDisplay` + `Presentation` + `ComposeView`), `CarDashboardScreen` (4-action `ActionStrip` + vector `CarIcon`s), and Operate-mode AA Compose views (`TelemetryGrid`, `StopwatchView`, `FaultsView`); (4) Full automated checks (`just aa-rust`, `just aa-test`, `just aa-build`, `just check </dev/null`) + live macOS DHU 2.0 & Pixel 9 Pro / real-vehicle hardware checkpoint.

## Architectural Responsibility Map

| Capability | Primary Tier | Secondary Tier | Rationale |
|------------|-------------|----------------|-----------|
| UDS read-only framing, `Guard` limits, `.vagprofile` scaling & DTC decoding | Rust native core (`vag-mobile-core` via UniFFI) | ESP32-C3 board `Guard` (`vag-uds-client::guard`) | Single source of truth for wire frames, `0x10`/`0x19`/`0x22`/`0x3E` allowlist, scaling formulas, and ODX/VCDS DTC lookup; zero duplicated decoding in Kotlin. |
| BLE NUS connection, MTU 247, GATT queue, dynamic `Unsubscribe`/`Subscribe`, sequential `0x19 02` fault scan | Android `BleTelemetryService` (`ForegroundService` + bound service) | `VagcanApp` (`IdleLeaseController`, `desiredSubscriptions()`) | Owns the single `BluetoothGatt` instance across Phone companion UI and Android Auto; prevents `ForegroundServiceStartNotAllowedException` via bound calls from `VagcanCarSession`. |
| Live reading cache, 60-sample history, lossless ESP32 `at_ms` event stream | `TelemetryStore` (process singleton) | — | Decouples high-rate BLE IO thread from Compose UI frames while giving `StopwatchEngine` lossless 20 Hz ESP32 timestamps. |
| Alarm hysteresis/drift evaluation, `0–100` launch reconstruction, active AA mode/page coordination | `CarDashboardController` (`AlarmEvaluator`, `StopwatchEngine`) | `VagcanCarSession` (session-scoped lifetime) | Pure Kotlin with injected clock/ESP32 timestamps; survives Coolwalk `Surface` recreation without losing stopwatch runs or alarm state; 100% JVM-testable. |
| Android Auto template & input (`ActionStrip`, `SurfaceCallback` lifecycle) | `CarDashboardScreen` + `VagcanCarSession` (`androidx.car.app`) | `CarComposeSurfaceHost` | `NavigationTemplate` owns the 4-button `ActionStrip` and supplies the `SurfaceContainer`, `visibleArea`, and `stableArea`. |
| 60 fps custom gauges, sparklines, alarm visuals, stopwatch & faults presentation | `CarComposeSurfaceHost` (`VirtualDisplay` + `Presentation` + `ComposeView`) | Compose `Canvas` + `VagcanTheme` | Renders hardware-accelerated Compose UI onto AA's `Surface` at 60 fps driven by `Choreographer` (`AndroidUiFrameClock`), cleanly disposed on `onSurfaceDestroyed`. |

## Standard Stack

### Core
| Library | Version | Purpose | Why Standard |
|---------|---------|---------|--------------|
| `androidx.car.app:app` + `app-projected` | `1.7.0` `[VERIFIED: apps/android/app/build.gradle.kts:51-52]` | `CarAppService`, `Session`, `NavigationTemplate`, `ActionStrip`, `SurfaceCallback`, `CarIcon` | Official Jetpack Car App Library already verified on Pixel 9 + real vehicle in Phase 6. |
| `androidx.compose:compose-bom` (`ui`, `ui-graphics`, `material3`, `material-icons-extended`) | `2025.05.01` (`compose-ui:1.8.2`) `[VERIFIED: apps/android/app/build.gradle.kts:54-59]` | Hardware-accelerated Compose UI, `ComposeView`, `Canvas`, `Animatable`/`animateFloatAsState` | Matches Phase 9 `VagcanTheme`; locked decision `D-01`. |
| `androidx.lifecycle:lifecycle-runtime-compose` + `lifecycle-viewmodel-compose` | `2.9.0` `[VERIFIED: apps/android/app/build.gradle.kts:61-62]` | `LifecycleRegistry`, `ViewTreeLifecycleOwner`, `ViewModelStore`, `ViewTreeViewModelStoreOwner`, `collectAsStateWithLifecycle` | Required for hosting `ComposeView` inside `Presentation`; already on compile classpath. |
| `androidx.savedstate:savedstate-android` / `savedstate-ktx` | `1.3.0` (transitive via `activity-compose:1.10.1`) `[VERIFIED: gradlew :app:dependencies]` | `SavedStateRegistryController`, `SavedStateRegistryOwner`, `setViewTreeSavedStateRegistryOwner` | Required by `WindowRecomposer` / `DisposableSaveableStateRegistry` inside `Presentation`. |
| `androidx.activity:activity-compose` | `1.10.1` `[VERIFIED: apps/android/app/build.gradle.kts:60]` | `OnBackPressedDispatcherOwner`, `setViewTreeOnBackPressedDispatcherOwner` | Already on compile classpath; satisfies any Compose tree back-dispatcher lookup. |
| `vag-mobile-core` (Rust + UniFFI `0.29.5` + `cargo-ndk 4.1.2`) | workspace `0.5.0-dev` `[VERIFIED: crates/mobile/vag-mobile-core/src/lib.rs:1]` | `.vagprofile` loading, `DashSeed` export, link framing, scaling, DTC decoding | Single-source Rust core; zero `no_std` / `vag-dash-fw` impact. |

### Supporting
| Library | Version | Purpose | When to Use |
|---------|---------|---------|-------------|
| `kotlinx-coroutines-android` | `1.10.2` `[VERIFIED: apps/android/app/build.gradle.kts:64]` | `StateFlow`/`SharedFlow` collection in `CarDashboardController` and `CarComposeSurfaceHost` | Session-scoped telemetry & alarm/stopwatch pipelines. |
| `junit:junit` + `kotlinx-coroutines-test` | `4.13.2` / `1.10.2` `[VERIFIED: apps/android/app/build.gradle.kts:67-69]` | Fast JVM unit tests (`just aa-test`) | Testing `AlarmEvaluator`, `StopwatchEngine`, `SubscriptionDiffEngine`, `CarDashboardController`, `CarDashboardScreen` ActionStrip. |

### Alternatives Considered
| Instead of | Could Use | Tradeoff |
|------------|-----------|----------|
| `VirtualDisplay` + `Presentation` + `ComposeView` | Raw `android.graphics.Canvas` loop (like Phase 6 `PocSurfaceRenderer`) | Rejected by locked decision `D-01`; raw Canvas cannot reuse Compose layout, typography, `VagcanTheme`, or responsive grids without hand-writing a layout engine. |
| `NavigationTemplate` + `SurfaceCallback` | `PaneTemplate` / `GridTemplate` / `ListTemplate` | Templates cannot draw custom 60 fps gauges, sparklines, pulsing alarm borders, or live stopwatch telemetry; locked to `NavigationTemplate` (`AAUI-01`). |

**Installation:**
No new external Cargo or Gradle dependencies are required for Phase 10. All required AndroidX artifacts (`androidx.car.app:1.7.0`, `compose-bom:2025.05.01`, `lifecycle:2.9.0`, `savedstate:1.3.0`, `activity:1.10.1`) are already resolved in `apps/android/app/build.gradle.kts`.

## Package Legitimacy Audit

No new external packages are installed in Phase 10 (all dependencies were audited and installed in Phases 6–9).

## Architecture Patterns

### System Architecture Diagram

```
┌──────────────────┐   BLE NUS TX (244 B MTU, ride-along batched)   ┌─────────────────────────┐
│  ESP32-C3 Board  │ ─────────────────────────────────────────────► │  BleTelemetryService    │
│  (vag-dash-fw)   │ ◄───────────────────────────────────────────── │  (connectedDevice FGS   │
│  Guard + Planner │   Unsubscribe / Subscribe / 0x19 02 Request    │   + LocalBinder)        │
└──────────────────┘                                                └───────────┬─────────────┘
                                                                                │
                                                           Rust UniFFI (vag-mobile-core):
                                                           BleLinkReassembler + LoadedProfile
                                                                                │
                                                                                ▼
                                                                    ┌─────────────────────────┐
                                                                    │     TelemetryStore      │
                                                                    │ • state: StateFlow      │
                                                                    │ • events: SharedFlow    │
                                                                    │   (lossless at_ms)      │
                                                                    └───────────┬─────────────┘
                                                                                │
                  ┌─────────────────────────────────────────────────────────────┴─────────────────────────┐
                  │                                                                                       │
                  ▼                                                                                       ▼
┌──────────────────────────────────────────┐                                       ┌─────────────────────────────────────────┐
│      CarDashboardController              │                                       │      VagcanApp.desiredSubscriptions()   │
│  (owned by VagcanCarSession, survives    │──── mode/page/stopwatch override ────►│  • Telemetry: active page slots         │
│   Coolwalk Surface recreation)           │                                       │    + drift specified + bg alarms (1Hz)  │
│  • mode: Telemetry | Stopwatch | Faults  │                                       │    + optional strip volts (1Hz)         │
│  • AlarmEvaluator (Bounds + Drift)       │                                       │  • Stopwatch: ONLY speed DID @ 20 Hz    │
│  • StopwatchEngine (ESP32 at_ms)         │                                       │    Priority::Timing                     │
│  • uiState: StateFlow<CarDashboardState> │                                       │  • SubscriptionDiffEngine.diffDesired() │
└──────────────┬───────────────────────────┘                                       └─────────────────────────────────────────┘
               │
       ┌───────┴───────────────────────────┐
       ▼                                   ▼
┌──────────────────────────────┐  ┌────────────────────────────────────────────┐
│  CarDashboardScreen          │  │  CarComposeSurfaceHost (SurfaceCallback)   │
│  (NavigationTemplate)        │  │  • DisplayManager.createVirtualDisplay()   │
│  • 4-action ActionStrip      │  │  • Presentation(carContext, display,       │
│  • invalidate() on mode/page │  │      R.style.Theme_Vagcan)                 │
│  • calls controller + bound  │  │  • Per-surface Lifecycle/SavedState/VM     │
│    triggerFaultScan()        │  │    owners attached to window.decorView     │
└──────────────────────────────┘  │  • ComposeView + 60 fps Canvas gauges/     │
                                  │    sparklines + stableArea safe insets     │
                                  └────────────────────────────────────────────┘
```

### Verified Codebase Gaps & Exact Locations

Every gap below was verified directly by reading the source-of-truth files in this session:

1. **`crates/mobile/vag-mobile-core/src/profile.rs`** (`[VERIFIED: crates/mobile/vag-mobile-core/src/profile.rs:135-152,308-329]`):
   - Verbatim existing `DashSeed`:
     ```rust
     pub struct DashSeed {
     	pub channels: Vec<DashSeedChannel>,
     	pub pages: Vec<DashSeedPage>,
     	pub bound_alarms: Vec<DashSeedBoundAlarm>,
     	pub strip_volts_channel: Option<u16>,
     	pub stopwatch_speed_channel: Option<u16>,
     }
     ```
   - Verbatim line 320: `DashAlarmRule::Drift { .. } => None,` — Drift alarms from `vag_data_profile::DashProfile.alarms` (`[VERIFIED: crates/data/vag-data-profile/src/lib.rs:217-223]`: `Drift { specified: u16, percent: f64, off_percent: f64, hold_ms: u64, min_setpoint: f64 }`) are silently dropped.
   - Verbatim line 328: `stopwatch_speed_channel: dash.stopwatch.as_ref().map(|s| s.speed),` — `DashStopwatch.km_h_per_unit: f64` and `DashStopwatch.marks: Vec<u16>` (`[VERIFIED: crates/data/vag-data-profile/src/lib.rs:237-241]`) are dropped.
   - **Required extension:** Add `DashSeedDriftAlarm` (`channel_index: u16`, `specified_channel_index: u16`, `page_index: u16`, `percent: f64`, `off_percent: f64`, `hold_ms: u64`, `min_setpoint: f64`) and `DashSeedStopwatch` (`speed_channel: u16`, `km_h_per_unit: f64`, `marks: Vec<u16>`) to `DashSeed`, mirror them in `MobileCoreBridge.kt` and `NativeMobileCore.kt`, and regenerate bindings with `just aa-rust`. Keep `stopwatch_speed_channel` (or update the 2 existing callers in `NativeMobileCore.kt` and `DashboardConfigTest.kt`).

2. **`apps/android/app/src/main/java/dev/vagcan/dash/ble/SubscriptionDiffEngine.kt`** (`[VERIFIED: apps/android/app/src/main/java/dev/vagcan/dash/ble/SubscriptionDiffEngine.kt:52-132]`):
   - Verbatim lines 100-115:
     ```kotlin
     for ((key, desiredPeriodMs) in desiredByKey) {
         val existing = activeByKey[key]
         if (existing != null && existing.periodMs == desiredPeriodMs) {
             continue
         }
         ...
         val sub = ActiveSub(
             subId = subId,
             periodMs = desiredPeriodMs,
             priority = SubscriptionPriorityData.NORMAL,
         )
     ```
   - **Required extension:**
     - Add `val maxTimingSubscriptions: Int = DEFAULT_MAX_TIMING_SUBSCRIPTIONS` (where `DEFAULT_MAX_TIMING_SUBSCRIPTIONS = 1`, matching `vag_uds_client::guard::MAX_TIMING_SUBSCRIPTIONS = 1` `[VERIFIED: crates/uds/vag-uds-client/src/guard.rs:139]`, wired from `limits.maxTimingSubscriptions` in `BleTelemetryService.kt:144-148`).
     - Add `data class DesiredSubscription(val key: DidKey, val periodMs: Int, val priority: SubscriptionPriorityData = SubscriptionPriorityData.NORMAL)` and `fun diffDesired(desired: List<DesiredSubscription>): SubscriptionDiff` (with `diff(desiredSlots: List<ChannelSlot>)` delegating to `diffDesired`).
     - Compare `existing.periodMs == target.periodMs && existing.priority == target.priority` so transitioning the same speed DID between `NORMAL` and `TIMING` always unsubscribes the old `subId` first and subscribes a fresh `subId` with the new priority.
     - Enforce `maxTimingSubscriptions`: if more than `maxTimingSubscriptions` distinct `TIMING` keys are requested, downgrade excess requests to `NORMAL` (or drop) so the board never returns `Refusal::TimingChannelHeld`.
     - **Wire ordering invariant:** `BleTelemetryService.applyActiveSubscriptions()` already sends `diff.toUnsubscribe` before `diff.toSubscribe` (`[VERIFIED: BleTelemetryService.kt:856-884]`), which guarantees switching between a `NORMAL` page and a `TIMING` stopwatch never temporarily exceeds `MAX_SUBSCRIPTIONS = 32` or `MAX_TIMING_SUBSCRIPTIONS = 1`.

3. **`apps/android/app/src/main/java/dev/vagcan/dash/ble/TelemetryStore.kt` & `BleTelemetryService.kt`**:
   - `[VERIFIED: TelemetryStore.kt:48-56]`: `LiveReading` already carries `val boardAtMs: Long`.
   - `[VERIFIED: BleTelemetryService.kt:1126-1142]`: `LinkPieceData.Reading` delivers `piece.atMs` on both `Pdu` and `NoAnswer`/`Refused`/`BusError`, but `clearReadingsForDid(key.requestId, key.did)` drops `piece.atMs` and `TelemetryStore.state` is a conflated `StateFlow`.
   - **Required extension:**
     - Add `sealed interface TelemetryReadingEvent`:
       - `data class Decoded(val requestId: Int, val did: Int, val boardAtMs: Long, val readings: List<DecodedReadingData>)`
       - `data class Unavailable(val requestId: Int, val did: Int, val boardAtMs: Long)`
     - Expose `val readingEvents: SharedFlow<TelemetryReadingEvent>` on `TelemetryStore` backed by `MutableSharedFlow(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)`, emitting via `tryEmit` inside `recordDecodedReadings` and `clearReadingsForDid(requestId, did, boardAtMs)`.
     - Add `fun triggerFaultScanFromBoundClient(includeAllStatus: Boolean = false)` on `BleTelemetryService` (`[VERIFIED: BleTelemetryService.kt:225-241,896-903]`): calls `tryPromoteToForegroundSilently()` and `triggerFaultScan(includeAllStatus)` directly over the local binder so Android Auto never crashes with `ForegroundServiceStartNotAllowedException` when the phone is locked.

4. **`apps/android/app/src/main/java/dev/vagcan/dash/VagcanApp.kt`** (`[VERIFIED: VagcanApp.kt:87,148-153]`):
   - Currently `activePageSlots()` returns only `_dashboardConfig.value?.activePage()?.slots.orEmpty()`.
   - **Required extension:** Track an optional `stopwatchTimingOverride: DesiredSubscription?` (protected cleanly / `MutableStateFlow`), plus helper `desiredSubscriptions(): List<DesiredSubscription>`:
     - If `stopwatchTimingOverride != null`: return `listOf(stopwatchTimingOverride)` (unsubscribing all normal page slots so 100% CAN budget + Phase 7 `Urgency::Immediate` goes to `Priority::Timing` road speed at 20 Hz / `50 ms`).
     - Else: collect active page `ChannelSlot`s (`NORMAL`, `periodMs = 1000 / cadenceHz`), PLUS any `Drift` alarm `specified` channel targeting the active page (at the page's fastest cadence or channel `hz`), PLUS background alarm channels (`Bounds` and `Drift` `channel` + `specified` from `activeProfile.dashSeed()`) at `1000 ms` (`1 Hz`, `NORMAL`) so cross-page alarms (`AAUI-03` / `D-04`) evaluate live while piggybacking in Phase 7 ride-along batches, PLUS optional `stripVoltsChannel` at `1000 ms` (`1 Hz`, `NORMAL`) when `activePage.showVoltsStrip` is true. Active page slots are added first so they always take precedence within `MAX_SUBSCRIPTIONS = 32`.
     - Expose `setStopwatchTimingChannel(channel: DashSeedChannelData?)` (triggers `ACTION_APPLY_SUBSCRIPTIONS` / bound `triggerApplySubscriptions()`) and `cycleActivePage(delta: Int)` / `selectPageByIndex(index: Int)` so both Phone companion UI and Android Auto stay synchronized on `activePageId`.
     - Clear `stopwatchTimingOverride` when `onProfileChanged` fires OR when `VagcanCarSession.onStop` / `onDestroy` runs.

5. **`apps/android/app/src/main/java/dev/vagcan/dash/car/*`**:
   - Replace `PocSurfaceRenderer.kt` and `PocNavigationScreen.kt` with:
     - `CarComposeSurfaceHost.kt` (`SurfaceCallback` hosting `VirtualDisplay` + `Presentation` + `ComposeView`)
     - `CarDashboardScreen.kt` (`NavigationTemplate` + 4-action `ActionStrip` + `CarIcon` vector drawables)
     - `CarDashboardController.kt` (session-scoped coordinator wiring `TelemetryStore`, `DashboardConfig`, `AlarmEvaluator`, `StopwatchEngine`, and `VagcanApp` / bound `BleTelemetryService`)
     - `AlarmEvaluator.kt` (pure Kotlin, JVM-tested, parity with `vag-dash-render/src/alarm.rs`)
     - `StopwatchEngine.kt` (pure Kotlin, JVM-tested, parity with `vag-dash-render/src/stopwatch.rs`)
     - `ui/CarDashboardUi.kt` + `ui/CarGaugesAndCharts.kt` + `ui/CarStopwatchView.kt` + `ui/CarFaultsView.kt` (Compose Operate-mode AA UI)
   - Update `VagcanCarSession.kt` to wire `CarDashboardController`, `CarComposeSurfaceHost`, `CarDashboardScreen`, and pass bound `BleTelemetryService` callbacks cleanly.
   - Update `VagcanCarAppService.kt` `createHostValidator()`: allow all hosts in debug builds (`FLAG_DEBUGGABLE`, zero DHU/sideload friction) and pin `androidx.car.app.R.array.hosts_allowlist_sample` in release builds (`[VERIFIED: app-1.7.0.aar res/values/values.xml]`).

### Recommended Project Structure

```
crates/mobile/vag-mobile-core/src/
└── profile.rs                   # Extend DashSeed with drift_alarms + stopwatch (0 B fw-ram delta)

apps/android/app/src/main/
├── res/drawable/
│   ├── ic_car_prev.xml          # 24dp vector chevron-left (CarIcon)
│   ├── ic_car_next.xml          # 24dp vector chevron-right (CarIcon)
│   ├── ic_car_timer.xml         # 24dp vector stopwatch (CarIcon)
│   ├── ic_car_faults.xml        # 24dp vector warning/diagnostics (CarIcon)
│   ├── ic_car_dashboard.xml     # 24dp vector gauges/back to telemetry (CarIcon)
│   └── ic_car_refresh.xml       # 24dp vector reset/rescan (CarIcon)
└── java/dev/vagcan/dash/
    ├── core/
    │   ├── MobileCoreBridge.kt  # Add DashSeedDriftAlarmData, DashSeedStopwatchData
    │   └── NativeMobileCore.kt  # Map new UniFFI structs
    ├── ble/
    │   ├── SubscriptionDiffEngine.kt # DesiredSubscription + Priority::Timing + maxTimingSubscriptions
    │   ├── TelemetryStore.kt         # Add lossless readingEvents SharedFlow
    │   └── BleTelemetryService.kt    # Use app.desiredSubscriptions() + triggerFaultScanFromBoundClient()
    └── car/
        ├── VagcanCarAppService.kt
        ├── VagcanCarSession.kt
        ├── CarComposeSurfaceHost.kt  # VirtualDisplay + Presentation + ComposeView + SurfaceLifecycleOwner
        ├── CarDashboardScreen.kt     # NavigationTemplate + 4-button ActionStrip
        ├── CarDashboardController.kt # Mode/page/alarm/stopwatch state machine + BLE subscription driver
        ├── AlarmEvaluator.kt         # Pure Kotlin hysteresis Bounds + Drift evaluator
        ├── StopwatchEngine.kt        # Pure Kotlin ESP32 at_ms 0-100 engine
        └── ui/
            ├── CarDashboardRoot.kt   # Safe-inset wrapper, header bar, alarm banner, mode router
            ├── CarTelemetryGrid.kt   # Responsive 2-col Coolwalk / 3-4-col wide cards + 60fps Canvas gauges/charts
            ├── CarStopwatchView.kt   # Armed/Running/Done/Aborted/Empty 0-100 view
            └── CarFaultsView.kt      # Strictly read-only ECU DTC cards + scan progress
```

### Pattern 1: `CarComposeSurfaceHost` (`VirtualDisplay` + `Presentation` + `ComposeView`)

**What:** Hosts Jetpack Compose directly on Android Auto's `SurfaceCallback` using a private `VirtualDisplay` and themed `Presentation`, with a dedicated per-surface `SurfaceLifecycleOwner` attached to `presentation.window!!.decorView` before `show()`.
**When to use:** `VagcanCarSession.onCreate` registers `CarComposeSurfaceHost` via `AppManager.setSurfaceCallback(...)`.

**Key verified mechanics:**
- **Main-thread enforcement:** `DisplayManager.createVirtualDisplay`, `Presentation.show()`, `Presentation.dismiss()`, and `ComposeView` creation MUST execute on the main looper (`Handler(Looper.getMainLooper())` guard if ever invoked off-main; `androidx.car.app` delivers `SurfaceCallback` on main).
- **Private presentation flags:** Use `DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION` (`8 | 2 = 10` `[VERIFIED: android-36/android.jar DisplayManager]`). Never pass `VIRTUAL_DISPLAY_FLAG_PUBLIC`. Internally `Presentation(carContext, display, R.style.Theme_Vagcan)` builds a display-metrics-scoped context via `createPresentationContext` (`[CITED: AOSP Presentation.java]`) and assigns `TYPE_PRIVATE_PRESENTATION` — zero `SYSTEM_ALERT_WINDOW` permission required and zero `Activity` window token needed.
- **Sanitize DPI:** `val safeDpi = surfaceContainer.dpi.takeIf { it > 0 } ?: carContext.resources.displayMetrics.densityDpi.coerceAtLeast(160)` — prevents `IllegalArgumentException: densityDpi must be greater than 0`.
- **Attach ALL 4 ViewTree owners to `window.decorView` AND `composeView` BEFORE `show()`:**
  - `decorView.setViewTreeLifecycleOwner(owner)` (`androidx.lifecycle.setViewTreeLifecycleOwner`)
  - `decorView.setViewTreeSavedStateRegistryOwner(owner)` (`androidx.savedstate.setViewTreeSavedStateRegistryOwner`)
  - `decorView.setViewTreeViewModelStoreOwner(owner)` (`androidx.lifecycle.setViewTreeViewModelStoreOwner`)
  - `decorView.setViewTreeOnBackPressedDispatcherOwner(owner)` (`androidx.activity.setViewTreeOnBackPressedDispatcherOwner`)
  - Call `savedStateRegistryController.performAttach()` and `performRestore(null)` **before** moving `LifecycleRegistry` to `ON_CREATE` → `ON_START` → `ON_RESUME`.
  - Set `composeView.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)`.
- **Edge-to-edge full surface window:** On `presentation.window`, call `setBackgroundDrawable(ColorDrawable(0xFF0B0F14.toInt()))` and `setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)` so the `Presentation` Dialog never adds default margins or dim behind the canvas.
- **60 fps frame clock:** Because `Presentation` is a real Android `Window` backed by `VirtualDisplay` → `SurfaceFlinger`, Compose's `WindowRecomposer` automatically attaches `AndroidUiFrameClock` driven by `Choreographer` — `animateFloatAsState`, `Animatable`, `rememberInfiniteTransition`, and `withFrameNanos` tick smoothly at 60 fps with zero manual render thread!
- **Deterministic teardown (`onSurfaceDestroyed` & `onSurfaceAvailable` resize):**
  1. Move `SurfaceLifecycleOwner` through `ON_PAUSE` → `ON_STOP` → `ON_DESTROY` and call `viewModelStore.clear()` (disposes Compose composition and cancels all coroutines/animations cleanly).
  2. `runCatching { presentation.dismiss() }` (BEFORE releasing `VirtualDisplay` so SurfaceFlinger detaches cleanly).
  3. `runCatching { virtualDisplay.release() }`.
  4. Do **NOT** call `surfaceContainer.surface.release()` on the host-owned `Surface` after detaching `VirtualDisplay` — Android Auto host owns that `Surface` and releasing it twice can cause `BufferQueue abandoned` errors in `CarAppService`.
- **Safe insets without layout jump:** Store `surfaceWidth`, `surfaceHeight`, `surfaceDpi`, `visibleArea`, and `stableArea` in a `MutableStateFlow<SurfaceViewport>`. Compute `safeRect = stableArea?.takeIf { !it.isEmpty } ?: visibleArea?.takeIf { !it.isEmpty } ?: Rect(0, 0, w, h)` clamped to `0..w, 0..h`, and apply its left/top/right/bottom pixel deltas as `PaddingValues` inside Compose (`with(LocalDensity.current)`). Because `stableArea` remains constant while the `ActionStrip` auto-hides/reappears every ~10 s, cards never reflow or jump, while the `#0B0F14` background fills 100% of the surface edge-to-edge.

### Pattern 2: `NavigationTemplate` 4-Button `ActionStrip` (`androidx.car.app:app:1.7.0`)

**Verified bytecode constraints** (`[VERIFIED: app-1.7.0.aar ActionsConstraints.ACTIONS_CONSTRAINTS_NAVIGATION]`):
- `mMaxActions = 4`
- `mMaxCustomTitles = 4`
- `mMaxPrimaryActions = 1`
- `mTitleTextConstraints = CarTextConstraints.TEXT_AND_ICON`
- `mOnClickListenerAllowed = true`
- `mRestrictBackgroundColorToPrimaryAction = true`
- **Important UX constraint:** Even though `app:1.7.0` allows up to 4 custom titles in `NavigationTemplate`, on `800×400` Coolwalk split-screen a strip with 4 wide text buttons crowds the screen and shrinks `stableArea`. Use **compact `CarIcon` vector drawables (`24dp` Material vectors tinted white/cyan via `CarColor`)** for icon buttons and short labels (`0–100`, `Faults`, `Reset`, `Scan`) where clarity matters!

**Recommended 4-button `ActionStrip` mapping per mode (always ≤ 4 actions, ≤ 1 primary action):**

| Active Mode | Button 1 | Button 2 | Button 3 | Button 4 |
|-------------|----------|----------|----------|----------|
| **Telemetry** (multi-page) | `◀` (`ic_car_prev`, icon-only; previous page; enabled when `pages.size > 1`) | `▶` (`ic_car_next`, icon-only; next page; enabled when `pages.size > 1`) | `0–100` (`ic_car_timer`, switches to Stopwatch) | `Faults` (`ic_car_faults`, switches to Faults) |
| **Telemetry** (when alarm firing) | `Dismiss` (`FLAG_PRIMARY`, silences active alarm episode per `AlarmEvaluator.dismiss()`) | `▶` (`ic_car_next`) | `0–100` (`ic_car_timer`) | `Faults` (`ic_car_faults`) |
| **Stopwatch** | `Dash` (`ic_car_dashboard`, returns to Telemetry) | `Reset` (`ic_car_refresh`, resets & re-arms stopwatch) | `0–100` (`ic_car_timer`, `FLAG_PRIMARY`, active indicator / tap returns to Telemetry) | `Faults` (`ic_car_faults`, switches to Faults) |
| **Faults** | `Dash` (`ic_car_dashboard`, returns to Telemetry) | `Scan` (`ic_car_refresh`, triggers read-only `0x19 02 08` rescan; disabled while scanning) | `0–100` (`ic_car_timer`, switches to Stopwatch) | `Faults` (`ic_car_faults`, `FLAG_PRIMARY`, active indicator) |

- Every `Action.Builder().setOnClickListener { ... }` updates `CarDashboardController` and calls `screen.invalidate()` so Android Auto immediately refreshes the `ActionStrip` (e.g., showing `Dismiss` when an alarm fires or toggling `FLAG_PRIMARY` on the active mode).
- Note on `Action.Builder`: Every action MUST have an icon and/or title (`NavigationTemplate` rejects empty actions), and `setBackgroundColor` MUST only be set on the single `Action.FLAG_PRIMARY` action (or omitted to let AA style it cleanly).
- **Zero write actions:** Faults mode exposes ONLY read-only `Scan` (`0x19 02 08`) — never clear/erase.

### Pattern 3: `AlarmEvaluator` (Parity with `vag-dash-render/src/alarm.rs`)

**Verified firmware rules** (`[VERIFIED: crates/dash/vag-dash-render/src/alarm.rs:66,83,200-243,509-578,609-649]`):
- Constants:
  - `HOLD_MS = 2_500L` (how long an alarm stays visibly highlighted/held after value returns past `off`)
  - `BLINK_MS = 400L` (half-period for pulsing border/highlight while `Firing`)
- Rule types:
  - `Bounds(maxAt, maxOff, minAt, minOff)`:
    - `holdMs = 0L`
    - `trips(v) = (maxAt != null && v >= maxAt) || (minAt != null && v <= minAt)`
    - `goesOff(v) = (maxOff == null || v <= maxOff) && (minOff == null || v >= minOff)`
    - Note for user-configured `ChannelSlot` bounds where `alarmMaxOff == null` (only `alarmMaxAt` set): default `effectiveMaxOff = alarmMaxOff ?: alarmMaxAt` (and `effectiveMinOff = alarmMinOff ?: alarmMinAt`) so hysteresis still works cleanly even if user didn't enter an explicit `off` bound.
  - `Drift(specifiedKey, percent, offPercent, holdMs, minSetpoint)`:
    - Requires BOTH `actual` and `specified` finite readings; if either is `null` or `abs(specified) < minSetpoint || specified == 0.0`, evidence is `null` (no reading).
    - `driftPct = abs(actual - specified) / abs(specified) * 100.0`
    - `trips(driftPct) = driftPct >= percent`
    - `goesOff(driftPct) = driftPct <= offPercent`
- Per-rule episode state machine (`step`):
  - `Clear` → if `out`: `Firing(nowMs)` (if `holdMs == 0`) else `Rising(nowMs)`
  - `Rising(sinceMs)` → if `out && nowMs - sinceMs >= holdMs`: `Firing(nowMs)`; else if `out`: stay `Rising(sinceMs)`; else: `Clear` (gaps/transients reset rise timer!)
  - `Firing(blinkFromMs)` → if `out`: stay `Firing`; else if `off`: `Holding(untilMs = nowMs + HOLD_MS)`; else: stay `Firing` (value inside bound but not yet past `off`, or channel went silent — alarm stays firing!)
  - `Holding(untilMs)` → if `out`: `Firing(nowMs)` (same episode continues without re-earning `holdMs`); else if `nowMs >= untilMs`: `Clear`; else: stay `Holding`
  - `Silenced` → if `off`: `Clear` (re-arms only when value actually returns past `off`); else: stay `Silenced`
- Priority & Auto-switch:
  - Rules are evaluated in deterministic priority order (profile `DashSeed` rules first, then any additional user-configured `ChannelSlot` bounds not already covered).
  - First rule in `Firing` or `Holding` is the **leading alarm**; if its `targetPageId` differs from the user's current page (and user is in Telemetry mode), `CarDashboardController` auto-switches the displayed page to `targetPageId` and returns to the user's previously chosen page once all alarms clear or are dismissed (`dismiss()` silences all currently showing episodes on the displayed page).

### Pattern 4: `StopwatchEngine` (Parity with `vag-dash-render/src/stopwatch.rs`)

**Verified firmware rules** (`[VERIFIED: crates/dash/vag-dash-render/src/stopwatch.rs:43-99,215-489,496-581]`):
- Constants:
  - `ARMING_HOLD_MS = 1_000L` (zero speed must hold 1.0 s before arming)
  - `START_FIT_MS = 400L` (launch reconstruction window from first moving sample)
  - `MIN_FIT_SAMPLES = 3` (minimum moving samples inside `400 ms` for valid launch fit)
  - `SILENCE_MS = 1_300L` (longest unanswered gap before aborting `Running` or disarming `Armed`)
- Inputs: **Strictly ESP32 `at_ms: Long` timestamps** (`boardAtMs`) from `TelemetryStore.readingEvents`, NEVER `System.currentTimeMillis()`.
  - Speed conversion: `kmh = rawChannelValue * kmHPerUnit` (`kmHPerUnit <= 0.0 || !isFinite()` → `StopwatchPhase.NOT_MEASURED`).
  - Standstill predicate (`[VERIFIED: crates/dash/vag-dash-render/src/plan.rs:83-85]`): `standing = (rawChannelValue == 0.0)`.
- Phases:
  - `UNCONFIGURED` (no profile or profile has no `DashSeedStopwatch`)
  - `NOT_MEASURED` (`kmHPerUnit <= 0.0`)
  - `IDLE` (waiting for 1.0 s continuous standstill)
  - `ARMED` (standstill held ≥ 1000 ms; next sample with `rawValue > 0.0` launches!)
  - `RUNNING` (accumulates `Fit` sums `(n, st, sy, stt, sty)` over `0..=400 ms` with `y = sqrt(kmh)`; interpolates each mark crossing linearly `t0 + (t - t0) * (target - before) / (kmh - before)`; finishes when highest mark is crossed; aborts if car returns to standstill or silence exceeds `1300 ms`)
  - `FINISHED` / `ABORTED` (displays final mark times `crossedAt - launch` when `>= 0.0`, tracks session best per highest mark, auto-rearms on next 1.0 s standstill or manual `Reset` button).
- Launch reconstruction (`Fit.launch()`):
  - Two-point line through `(t1, v1)` and `(t2, v2)`: `line = if (v2 > v1 && t2 > t1) min(t1 - v1 * (t2 - t1) / (v2 - v1), t1) else t1`
  - Constant-jerk least squares of `√v` on `t` (when `n >= 3`, `sxx > 0`, `gradient > 0`): `quadratic = min(xBar - yBar / gradient, t1)`
  - Bracket midpoint: `launch = 0.5 * (min(quadratic, line) + max(quadratic, line))` (always `<= 0.0` relative to first moving sample).
- **ESP32 reboot / wrap guard:** If `boardAtMs < previousAtMs` (e.g., ESP32 rebooted during session), automatically reset active run/arming state cleanly instead of computing negative durations.

### Pattern 5: 60 fps Interpolated Operate-Mode Compose UI (`AAUI-01`)

- **Gauge & bar interpolation at 60 fps:**
  - Inside each `CarGaugeCard`, animate the normalized needle/arc fraction with `animateFloatAsState(targetValue = targetFraction, animationSpec = tween(durationMillis = (1000 / slot.cadenceHz).coerceIn(50, 350), easing = LinearOutSlowInEasing))`.
  - When BLE delivers 20 Hz updates (`50 ms`), `tween(50)` interpolates every frame at 60 fps (`16.7 ms` per Choreographer tick) with zero overshoot and zero lag; at 5 Hz (`200 ms`), `tween(180)` glides smoothly across ~11 frames per reading; at 1 Hz (`1000 ms`), `tween(300)` glides crisply without feeling sluggish.
  - When `reading == null` (disconnected or `NoAnswer`), snap immediately to `0f` sweep and render `--` verbatim (`D-06`).
- **Tabular numerals (`tnum`):** Reuse `VagcanColors` and `VagcanType` from `dev.vagcan.dash.ui.theme.Theme.kt` (`[VERIFIED: apps/android/app/src/main/java/dev/vagcan/dash/ui/theme/Theme.kt:16-94]`), adding AA-scaled tabular styles (`36–48.sp` for hero stopwatch / primary gauges so they are instantly readable at arm's length on a dashboard screen).
- **Responsive breakpoints (Coolwalk `800×400` ↔ Fullscreen `1280×720+`):**
  - Measure `safeWidthDp` and `safeHeightDp` inside `BoxWithConstraints` (after applying `stableArea` insets).
  - Compact Coolwalk (`safeWidthDp < 640.dp || safeHeightDp < 360.dp`):
    - Compact `36.dp` top header bar (page title, `1/N`, compact BLE dot + status).
    - 2-column grid for `NUMERIC`/`GAUGE` tiles; full-width `CHART` card (or 1-column if only 1 chart slot on page).
  - Wide Fullscreen (`safeWidthDp >= 640.dp && safeHeightDp >= 360.dp`):
    - `44.dp` header bar (page title, page dots, VIN suffix, BLE + MTU + `Quiet OLED` pill).
    - 3-column grid for ≤ 6 slots (or 4-column for ≥ 7 slots / `safeWidthDp >= 900.dp`), filling available height evenly so all page tiles fit on-screen **without scrolling** (driving safety — AA `NavigationTemplate` surface is non-scrollable!).
- **CRITICAL: Non-scrollable surface design!** On `NavigationTemplate`, touch gestures on the surface are optionally forwarded via `SurfaceCallback.onScroll`/`onClick`, NOT automatically dispatched into `Presentation`'s `ComposeView`! Therefore:
  - Every Telemetry page grid, Stopwatch screen, and Faults screen MUST lay out its primary content cleanly **without requiring touch scrolling inside the `ComposeView`**, and ALL user interaction MUST work via the `NavigationTemplate` `ActionStrip` buttons (`◀`, `▶`, `0–100`, `Faults`, `Reset`, `Scan`, `Dismiss`)!
  - For Faults when many ECUs exist: show summary counts + prioritize ECUs with active/confirmed faults first, displaying compact 2-column fault cards on wide screens (or cycling fault pages via `◀`/`▶` in Faults mode if results exceed one screen!). That guarantees 100% rotary-controller AND touchscreen operability on every head unit!

### Anti-Patterns to Avoid
- **Never attach `ViewTreeLifecycleOwner` only to `ComposeView`:** Compose's `WindowRecomposer` resolves `findViewTreeLifecycleOwner()` from `window.decorView`. Always set all ViewTree owners on `presentation.window!!.decorView` AND `composeView`.
- **Never use `System.currentTimeMillis()` in `StopwatchEngine`:** Phone BLE jitter (15–45 ms connection interval + notification batching) corrupts `0–100` launch reconstruction. Always use ESP32 `boardAtMs`.
- **Never rely on `ComposeView` touch/click handlers on AA `SurfaceCallback`:** Android Auto does not forward standard touch events to a `VirtualDisplay` `Presentation`. Drive all interaction through `NavigationTemplate`'s `ActionStrip` (and optional `SurfaceCallback.onClick` only as a bonus, never the sole trigger).
- **Never hardcode fallback DIDs (e.g., `0xF40D` or `0x380B`) or fake preview data:** Violates `AGENTS.md` ("No car-specific data in code") and `D-06` ("Honest Telemetry Only").
- **Never start `BleTelemetryService` via `startForegroundService()` from `VagcanCarSession` when already bound:** Use bound methods (`requestConnectFromBoundClient`, `triggerApplySubscriptions`, `triggerFaultScanFromBoundClient`) to avoid Android 14–17 `ForegroundServiceStartNotAllowedException`.
- **Never keep a `Presentation` open across `onSurfaceDestroyed`:** Always destroy `SurfaceLifecycleOwner` → `presentation.dismiss()` → `virtualDisplay.release()` immediately inside `onSurfaceDestroyed`.

## Don't Hand-Roll

| Problem | Don't Build | Use Instead | Why |
|---------|-------------|-------------|-----|
| Alarm hysteresis, drift hold, silence, blink math | Ad-hoc `if (v > max)` checks | Port `vag-dash-render/src/alarm.rs` verbatim into `AlarmEvaluator` | Already solves flicker on threshold hover, turbo spool transient false positives (`hold_ms`), `min_setpoint` division-by-zero noise, and per-episode dismissal. |
| `0–100` launch detection & mark timing | `t_end - t_start` on first `v > 0` sample | Port `vag-dash-render/src/stopwatch.rs` verbatim into `StopwatchEngine` | Accounts for speed sensor wake-up delay via constant-jerk `√v` + 2-point bracket midpoint and interpolates crossings between 50 ms samples. |
| Frame pacing & 60 fps canvas loop | Custom `Thread` + `LockSupport.parkNanos` + `lockHardwareCanvas` | `Presentation` + `ComposeView` (`Choreographer` / `AndroidUiFrameClock` + `animateFloatAsState`) | Eliminates manual thread/surface synchronization bugs and gives full Compose layout + GPU acceleration for free. |
| UDS/link framing, scaling, DTC lookup | Kotlin bit-twiddling or JSON parsing | Rust `vag-mobile-core` UniFFI (`LoadedProfile`, `BleLinkReassembler`) | Single source of truth shared with laptop CLI; preserves read-only `Guard` checks in Rust. |
| Android Auto ActionStrip icon bitmaps | Canvas-drawn `Bitmap` icons | Standard Android Vector Drawables (`res/drawable/ic_car_*.xml`) via `CarIcon.Builder(IconCompat.createWithResource(...))` | Scales crisply across all head-unit DPIs and respects AA host dark/light tinting automatically. |

**Key insight:** Both the firmware math (`alarm.rs`, `stopwatch.rs`) and the BLE/Rust transport (`BleTelemetryService`, `vag-mobile-core`) already exist and are battle-tested in this repo. Phase 10's job is to bridge them cleanly onto `VirtualDisplay` + `Presentation` + `ComposeView` without duplicating protocol logic or inventing ad-hoc math.

## Common Pitfalls

### Pitfall 1: `IllegalStateException: ViewTreeLifecycleOwner not found` on `ComposeView` inside `Presentation`
**What goes wrong:** `presentation.show()` crashes immediately when `ComposeView` attaches to the window because `Presentation` extends `android.app.Dialog` (not `ComponentDialog`), so `decorView` has no `ViewTreeLifecycleOwner` or `ViewTreeSavedStateRegistryOwner`.
**Why it happens:** `WindowRecomposer_androidKt.createLifecycleAwareWindowRecomposer` calls `view.rootView.findViewTreeLifecycleOwner()` on `onAttachedToWindow`.
**How to avoid:** Create `SurfaceLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner, OnBackPressedDispatcherOwner`, call `savedStateRegistryController.performAttach()` + `performRestore(null)`, attach all four `setViewTree*Owner` helpers to **`presentation.window!!.decorView`** AND `composeView`, move lifecycle to `RESUMED`, THEN call `presentation.show()`.
**Warning signs:** Crash on DHU immediately upon launching `vagcan` in Android Auto.

### Pitfall 2: `IllegalArgumentException: densityDpi must be greater than 0` or `BadTokenException` on `VirtualDisplay` / `Presentation`
**What goes wrong:** `createVirtualDisplay` throws if `surfaceContainer.dpi <= 0`, or `Presentation.show()` fails if `VIRTUAL_DISPLAY_FLAG_PUBLIC` is passed or if `Surface` was destroyed concurrently during Coolwalk resize.
**Why it happens:** Some head units / DHU configs report `dpi = 0` transiently, and Android 14–16 strictly enforces private display flags and valid display tokens.
**How to avoid:** Use `VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or VIRTUAL_DISPLAY_FLAG_PRESENTATION`, sanitize `dpi = surfaceContainer.dpi.takeIf { it > 0 } ?: carContext.resources.displayMetrics.densityDpi.coerceAtLeast(160)`, run strictly on main thread, and guard `show()`/`dismiss()` with safe lifecycle checks + `try/catch` for `WindowManager.BadTokenException` / `IllegalArgumentException`.
**Warning signs:** Black surface or crash when toggling Coolwalk split-screen ↔ fullscreen on DHU.

### Pitfall 3: `ForegroundServiceStartNotAllowedException` when Android Auto triggers Faults Scan with Phone Locked
**What goes wrong:** Driver taps `Faults` → `Scan` on Android Auto while Pixel 9 is locked in pocket; `VagcanApp.startBleAction(ACTION_SCAN_FAULTS)` calls `startForegroundService()` and Android 14–17 throws `ForegroundServiceStartNotAllowedException`.
**Why it happens:** Even though `BleTelemetryService` is already bound to `VagcanCarSession`, invoking `startForegroundService` from a non-Activity background context is blocked on API 31–36.
**How to avoid:** Add `BleTelemetryService.triggerFaultScanFromBoundClient(includeAllStatus: Boolean)` (matching existing `requestConnectFromBoundClient` and `triggerApplySubscriptions`) and invoke it through `VagcanCarSession`'s bound `bleService` reference, falling back to `startBleAction` only if not bound.
**Warning signs:** Faults view shows `"Foreground BLE service blocked in background"` on real car test.

### Pitfall 4: `StateFlow` Conflation Drops 20 Hz `Stopwatch` Samples or Misses `NoAnswer` Silence
**What goes wrong:** `StopwatchEngine` fails to accumulate `MIN_FIT_SAMPLES = 3` within `START_FIT_MS = 400 ms` (so `launch` stays `null` and run displays `--`) or fails to abort when the speed ECU goes silent (`SILENCE_MS = 1_300 ms`).
**Why it happens:** Collecting `TelemetryStore.state` (`StateFlow`) conflates rapid 50 ms updates and doesn't convey `NoAnswer` timestamps.
**How to avoid:** Add `TelemetryStore.readingEvents: SharedFlow<TelemetryReadingEvent>` (`extraBufferCapacity = 64`, `DROP_OLDEST`) carrying every `Decoded(requestId, did, boardAtMs, readings)` and `Unavailable(requestId, did, boardAtMs)`, and collect it in `CarDashboardController` (also run a periodic `250 ms` silence tick on the last-seen `boardAtMs` or wall-clock delta only for silence detection when zero BLE frames arrive at all!).
**Warning signs:** Speed gauge updates, but `0–100` shows `ABORT` or `--` even on a clean 20 Hz launch.

### Pitfall 5: `SubscriptionDiffEngine` Fails to Switch Same DID Between `NORMAL` and `TIMING`
**What goes wrong:** If the vehicle's road-speed DID is already subscribed on Telemetry Page 1 (`NORMAL`, 5 Hz) and the user switches to Stopwatch (`TIMING`, 20 Hz) — or if the user leaves Stopwatch back to Telemetry Page 1 (`NORMAL`, 20 Hz) — `SubscriptionDiffEngine` keeps the old `NORMAL` (or `TIMING`) subscription because it only compared `periodMs`! Worse, requesting a second `TIMING` subscription hits `Refusal::TimingChannelHeld` (`MAX_TIMING_SUBSCRIPTIONS = 1`).
**Why it happens:** Current `SubscriptionDiffEngine.kt:102` checks `existing.periodMs == desiredPeriodMs` only and hardcodes `SubscriptionPriorityData.NORMAL`.
**How to avoid:** Compare both `periodMs` AND `priority`, enforce `maxTimingSubscriptions = 1`, and always emit `toUnsubscribe` before `toSubscribe`.
**Warning signs:** ESP32 batches speed frames instead of flushing immediately, or logs `Refused("timing channel held")`.

### Pitfall 6: `visibleArea` Auto-Hide Layout Jump Every 10 Seconds
**What goes wrong:** Dashboard cards resize and jump every 10 seconds as Android Auto's `NavigationTemplate` `ActionStrip` fades out and back in.
**Why it happens:** `onVisibleAreaChanged` expands when the strip hides and shrinks when the strip reappears, whereas `onStableAreaChanged` stays constant.
**How to avoid:** Compute layout safe padding from `stableArea` (falling back to `visibleArea` only if `stableArea` is null/empty), while painting `#0B0F14` across the full `VirtualDisplay` surface.
**Warning signs:** Visible layout reflow on DHU after 10 s of inactivity.

### Pitfall 7: Relying on Touch Scrolling Inside `ComposeView` on `NavigationTemplate`
**What goes wrong:** Cards below the fold or long fault lists are unreachable on Android Auto because touch drag events on `NavigationTemplate` do not dispatch into a `Presentation`'s `ComposeView`.
**Why it happens:** Android Auto intercepts surface touch events and routes them only to `SurfaceCallback.onScroll`/`onClick`, not to `VirtualDisplay` input channels.
**How to avoid:** Design all Telemetry pages and Stopwatch view to fit 100% within `stableArea` without scrolling; for Faults, show active/confirmed fault summary + paginate fault cards cleanly via `ActionStrip` (or compact multi-column grid + next/prev page action when faults overflow one viewport).
**Warning signs:** Cut-off bottom cards in Coolwalk `800×400` split-screen.

## Code Examples

### 1. Rust `vag-mobile-core` `DashSeed` Extension (`crates/mobile/vag-mobile-core/src/profile.rs`)

```rust
// Source: crates/data/vag-data-profile/src/lib.rs:217-241 & crates/mobile/vag-mobile-core/src/profile.rs:134-152
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DashSeedDriftAlarm {
	pub channel_index: u16,
	pub specified_channel_index: u16,
	pub page_index: u16,
	pub percent: f64,
	pub off_percent: f64,
	pub hold_ms: u64,
	pub min_setpoint: f64,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DashSeedStopwatch {
	pub speed_channel: u16,
	pub km_h_per_unit: f64,
	pub marks: Vec<u16>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DashSeed {
	pub channels: Vec<DashSeedChannel>,
	pub pages: Vec<DashSeedPage>,
	pub bound_alarms: Vec<DashSeedBoundAlarm>,
	pub drift_alarms: Vec<DashSeedDriftAlarm>,
	pub strip_volts_channel: Option<u16>,
	pub stopwatch_speed_channel: Option<u16>,
	pub stopwatch: Option<DashSeedStopwatch>,
}
```

### 2. Per-Surface `SurfaceLifecycleOwner` + `Presentation` Host (`CarComposeSurfaceHost.kt`)

```kotlin
// Source: verified against android-36/android.jar + lifecycle-runtime-android:2.9.0 + savedstate-android:1.3.0 + activity:1.10.1
private class SurfaceLifecycleOwner :
    LifecycleOwner,
    SavedStateRegistryOwner,
    ViewModelStoreOwner,
    OnBackPressedDispatcherOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val viewModelStore: ViewModelStore = ViewModelStore()
    override val onBackPressedDispatcher: OnBackPressedDispatcher = OnBackPressedDispatcher()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    fun start() {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun destroy() {
        if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        viewModelStore.clear()
    }
}

// Inside onSurfaceAvailable(surfaceContainer: SurfaceContainer) on Main Looper:
val surface = surfaceContainer.surface ?: return
val width = surfaceContainer.width
val height = surfaceContainer.height
if (width <= 0 || height <= 0) return
val safeDpi = surfaceContainer.dpi.takeIf { it > 0 }
    ?: carContext.resources.displayMetrics.densityDpi.coerceAtLeast(160)

val displayManager = carContext.getSystemService(DisplayManager::class.java) ?: return
val vd = displayManager.createVirtualDisplay(
    "vagcan-aa-compose",
    width,
    height,
    safeDpi,
    surface,
    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION,
) ?: return

val owner = SurfaceLifecycleOwner().apply { start() }
val pres = Presentation(carContext, vd.display, R.style.Theme_Vagcan).apply {
    window?.apply {
        setBackgroundDrawable(ColorDrawable(0xFF0B0F14.toInt()))
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        decorView.setViewTreeLifecycleOwner(owner)
        decorView.setViewTreeSavedStateRegistryOwner(owner)
        decorView.setViewTreeViewModelStoreOwner(owner)
        decorView.setViewTreeOnBackPressedDispatcherOwner(owner)
    }
    val composeView = ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        setViewTreeViewModelStoreOwner(owner)
        setViewTreeOnBackPressedDispatcherOwner(owner)
        setContent {
            VagcanTheme {
                content(viewportState)
            }
        }
    }
    setContentView(composeView)
}
pres.show()
```

### 3. `NavigationTemplate` 4-Button `ActionStrip` (`CarDashboardScreen.kt`)

```kotlin
// Source: verified against androidx.car.app:app:1.7.0 ACTIONS_CONSTRAINTS_NAVIGATION
fun buildActionStrip(
    carContext: CarContext,
    mode: CarDashboardMode,
    pageCount: Int,
    hasActiveAlarm: Boolean,
    faultScanning: Boolean,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onDismissAlarm: () -> Unit,
    onToggleStopwatch: () -> Unit,
    onResetStopwatch: () -> Unit,
    onToggleFaults: () -> Unit,
    onScanFaults: () -> Unit,
    onReturnToTelemetry: () -> Unit,
): ActionStrip {
    fun icon(@DrawableRes id: Int): CarIcon =
        CarIcon.Builder(IconCompat.createWithResource(carContext, id)).build()

    val builder = ActionStrip.Builder()
    when (mode) {
        CarDashboardMode.TELEMETRY -> {
            if (hasActiveAlarm) {
                builder.addAction(
                    Action.Builder()
                        .setTitle("Dismiss")
                        .setFlags(Action.FLAG_PRIMARY)
                        .setOnClickListener(onDismissAlarm)
                        .build(),
                )
            } else {
                builder.addAction(
                    Action.Builder()
                        .setIcon(icon(R.drawable.ic_car_prev))
                        .setEnabled(pageCount > 1)
                        .setOnClickListener(onPrevPage)
                        .build(),
                )
            }
            builder.addAction(
                Action.Builder()
                    .setIcon(icon(R.drawable.ic_car_next))
                    .setEnabled(pageCount > 1)
                    .setOnClickListener(onNextPage)
                    .build(),
            )
            builder.addAction(
                Action.Builder()
                    .setTitle("0–100")
                    .setIcon(icon(R.drawable.ic_car_timer))
                    .setOnClickListener(onToggleStopwatch)
                    .build(),
            )
            builder.addAction(
                Action.Builder()
                    .setTitle("Faults")
                    .setIcon(icon(R.drawable.ic_car_faults))
                    .setOnClickListener(onToggleFaults)
                    .build(),
            )
        }
        // STOPWATCH & FAULTS modes similarly emit <= 4 actions with <= 1 FLAG_PRIMARY
        ...
    }
    return builder.build()
}
```

## State of the Art

| Old Approach | Current Approach | When Changed | Impact |
|--------------|------------------|--------------|--------|
| `aauto-sdk` / `CarActivity` / VAG EXLAP (`aauto-vex-vag`) | `androidx.car.app:app:1.7.0` `NavigationTemplate` + `SurfaceCallback` | Android 14–16 | Official supported path; sideloading validated on Pixel 9 + real car in Phase 6. |
| Raw `Surface.lockHardwareCanvas()` thread loop (Phase 6 PoC) | `VirtualDisplay` + `Presentation` + `ComposeView` (Phase 10) | Phase 10 (`D-01`) | Full Jetpack Compose declarative UI, responsive layout, `VagcanTheme` reuse, 60 fps `Choreographer`-driven Canvas animation. |
| Single-threshold alarm highlight (Phase 9 phone `isAlarmTriggered`) | Full hysteresis `Bounds` + `Drift` state machine (`AlarmEvaluator`) | Phase 10 (`AAUI-03`) | Matches ESP32 firmware `alarm.rs` semantics: `at`/`off` hysteresis, `2500 ms` hold, `400 ms` blink, `hold_ms` drift filter, per-episode dismissal, cross-page auto-switch. |

## Assumptions Log

| # | Claim | Section | Risk if Wrong |
|---|-------|---------|---------------|
| A1 | `Presentation(carContext, virtualDisplay.display, R.style.Theme_Vagcan)` renders hardware-accelerated Compose at 60 fps on Pixel 9 Pro (Android 15/16) and macOS DHU 2.0 without needing `Context.createDisplayContext(display)` externally. | Pattern 1 | If Pixel 9 Pro Android 16 rejects `Presentation(carContext, display, theme)` with `BadTokenException` or theme/window issues, wrap with `ContextThemeWrapper(carContext.createDisplayContext(vd.display), R.style.Theme_Vagcan)` — validated immediately at the live DHU 2.0 + Pixel 9 Pro checkpoint. |
| A2 | `stableArea` on Coolwalk split-screen (`800×400`) leaves enough vertical/horizontal area (`>= 640×300 px` or similar) for a 2-column grid + `36.dp` header bar. | Pattern 5 | If `stableArea` insets on a particular head unit are unusually large, compact density scaling (`safeHeightDp < 280.dp` mode) prevents clipping; verified directly on DHU 2.0 in both `800×400` and `1280×720` configs. |

## Environment Availability

| Dependency | Required By | Available | Version | Fallback |
|------------|------------|-----------|---------|----------|
| OpenJDK 21 (`just _aa-java`) | Gradle 8.13 Android build & tests | ✓ | `21.0.12` (Temurin) | — |
| Android SDK (`just _aa-sdk`) | APK compile (`compileSdk 36`) | ✓ | `/opt/homebrew/share/android-commandlinetools` | — |
| Android NDK (`just _aa-ndk`) | `just aa-rust` (`arm64-v8a`, 16 KB ELF) | ✓ | `28.2.13676358` | — |
| `cargo-ndk` | `just aa-rust` | ✓ | `4.1.2` | — |
| Android Auto DHU 2.0 (`just aa-dhu`) | Live macOS AA verification | ✓ | Installed (`extras/google/auto/desktop-head-unit`) | — |
| `adb` | `just aa-install` & DHU port forward | ✓ | Installed (`platform-tools/adb`) | — |

**Missing dependencies with no fallback:** None.
**Missing dependencies with fallback:** None.

## Validation Architecture

### Test Framework
| Property | Value |
|----------|-------|
| Rust unit/workspace tests | `cargo test` via `just check` (Rust edition 2024) |
| Android JVM unit tests | JUnit `4.13.2` + `kotlinx-coroutines-test 1.10.2` via `just aa-test` (`./gradlew testDebugUnitTest`) |
| Config file | `apps/android/app/build.gradle.kts` (`unitTests.isReturnDefaultValues = true`) |
| Quick run command | `just aa-test` (or `(cd apps/android && JAVA_HOME=$(just _aa-java) ANDROID_HOME=$(just _aa-sdk) ./gradlew testDebugUnitTest)`) |
| Full suite command | `just aa-rust && just aa-test && just aa-build && just check </dev/null` |

### Phase Requirements → Test Map
| Req ID | Behavior | Test Type | Automated Command | File Exists? |
|--------|----------|-----------|-------------------|-------------|
| AAUI-01 | `CarComposeSurfaceHost` safe-rect inset calculation (Coolwalk `800×400` & fullscreen `1280×720`, `stableArea` vs `visibleArea`, zero-DPI fallback) + honest `--` formatting | unit (JVM) | `just aa-test` (`CarViewportTest`, `FpsTrackerTest`) | ❌ Wave 0 |
| AAUI-02 | `NavigationTemplate` 4-action `ActionStrip` constraints (`<= 4` actions, `<= 1` `FLAG_PRIMARY`, zero write actions) + `CarDashboardController` page cycling & mode switching + `SubscriptionDiffEngine` minimal `Unsubscribe`-then-`Subscribe` diff | unit (JVM) | `just aa-test` (`CarDashboardTemplateTest`, `CarDashboardStateTest`, `SubscriptionDiffEngineTest`) | ⚠️ Partial (`SubscriptionDiffEngineTest.kt` exists; new car tests Wave 0) |
| AAUI-03 | Rust `DashSeed` exports `drift_alarms` + `bound_alarms`; Kotlin `AlarmEvaluator` evaluates `Bounds` hysteresis (`at`/`off`), `Drift` (`%`, `off_percent`, `hold_ms`, `min_setpoint`), `2500 ms` hold, `400 ms` blink, per-episode dismissal, priority-ordered cross-page auto-switch | unit (Rust + JVM) | `cargo test -p vag-mobile-core` + `just aa-test` (`AlarmEvaluatorTest`) | ⚠️ Partial (`vag-mobile-core` tests exist; `AlarmEvaluatorTest` Wave 0) |
| AAUI-04 | Rust `DashSeed` exports `DashSeedStopwatch` (`speed_channel`, `km_h_per_unit`, `marks`); `SubscriptionDiffEngine` switches to single `Priority::Timing` (20 Hz) and enforces `MAX_TIMING_SUBSCRIPTIONS = 1`; `StopwatchEngine` arms after `1000 ms` standstill, reconstructs launch via `√v` + 2-point bracket midpoint (`>= 3` samples in `400 ms`), interpolates crossings, aborts on `1300 ms` silence or standstill, resets on ESP32 `at_ms` wrap/reboot, handles unconfigured/unmeasured cleanly | unit (Rust + JVM) | `cargo test -p vag-mobile-core` + `just aa-test` (`StopwatchEngineTest`, `SubscriptionDiffEngineTest`, `TelemetryStoreTest`) | ❌ Wave 0 |
| AAUI-05 | Read-only Faults mode exposes zero write/clear controls, triggers `0x19 02 08` via bound client (`triggerFaultScanFromBoundClient`), formats decoded ODX/VCDS faults & honest raw 6-hex fallback | unit (JVM) + manual DHU/car | `just aa-test` (`CarDashboardTemplateTest`, `CarDashboardStateTest`) + live DHU 2.0 + Pixel 9 Pro / real car | ❌ Wave 0 |

### Sampling Rate
- **Per task commit:** `cargo test -p vag-mobile-core` (for Rust changes) and `just aa-test` (for Kotlin changes)
- **Per wave merge:** `just aa-rust && just aa-test && just aa-build`
- **Phase gate:** Full `just check </dev/null` (including `fw-ram` = 0 B delta) + `just aa-install` + live macOS DHU 2.0 (`just aa-dhu`) + Pixel 9 Pro / real vehicle hardware checkpoint before `/gsd-verify-work`

### Wave 0 Gaps
- [ ] `crates/mobile/vag-mobile-core/src/profile.rs` unit test assertions for `drift_alarms` and `stopwatch` (`km_h_per_unit`, `marks`)
- [ ] `apps/android/app/src/test/java/dev/vagcan/dash/ble/SubscriptionDiffEngineTest.kt` — add `Priority::Timing` transition (`NORMAL` ↔ `TIMING`), `maxTimingSubscriptions = 1` enforcement, and Stopwatch-override round-trip tests
- [ ] `apps/android/app/src/test/java/dev/vagcan/dash/ble/TelemetryStoreTest.kt` — verify lossless `readingEvents` emission (`Decoded` + `Unavailable` carrying ESP32 `boardAtMs`)
- [ ] `apps/android/app/src/test/java/dev/vagcan/dash/car/AlarmEvaluatorTest.kt` — covers `AAUI-03` (`Bounds` hysteresis, `Drift` `hold_ms`/`min_setpoint`, `2500 ms` hold, `400 ms` blink, silence/re-arm, cross-page priority takeover)
- [ ] `apps/android/app/src/test/java/dev/vagcan/dash/car/StopwatchEngineTest.kt` — covers `AAUI-04` (standstill arming, constant-jerk `√v` + line bracket launch fit, interpolated marks, `1300 ms` silence abort, standstill abort, `at_ms` wrap/reboot reset, session best, unconfigured/unmeasured states)
- [ ] `apps/android/app/src/test/java/dev/vagcan/dash/car/CarDashboardStateTest.kt` & `CarDashboardTemplateTest.kt` — covers `AAUI-01`, `AAUI-02`, `AAUI-05` (`ActionStrip` 4-action compliance in all modes, page cycling, Stopwatch subscription override enter/exit, fault scan dispatch, safe-inset computation)

### Live DHU 2.0 & Hardware Verification Checklist
1. **macOS DHU 2.0 + Pixel 9 Pro (`just aa-install` + `just aa-dhu`):**
   - Launch `vagcan` in Android Auto on DHU with imported VCDS/ODIS profile loaded on Pixel 9 Pro (no ESP32 connected).
   - Verify Compose dashboard renders cleanly on `VirtualDisplay` + `Presentation` with zero crashes (`adb logcat -d | grep -i vagcan` clean of `BadTokenException` / `ViewTreeLifecycleOwner`).
   - Verify all profile pages cycle via `◀` / `▶` `ActionStrip` buttons, displaying honest `--` on every card/gauge/chart + `Disconnected` pill.
   - Verify `0–100` mode renders Stopwatch UI cleanly (or honest empty state if profile lacks stopwatch) and `Faults` mode renders read-only Faults UI with zero clear/erase buttons.
   - Verify Coolwalk split-screen (`800×400`) ↔ fullscreen (`1280×720+`) resize produces zero clipping under `ActionStrip`, zero overlapping text, and zero state loss.
2. **Real Vehicle Checkpoint (Pixel 9 Pro + ESP32-C3 + Car):**
   - Connect Pixel 9 Pro to vehicle head unit; verify automatic BLE connection (MTU 247, `Quiet OLED` pill active), smooth 60 fps gauge/chart updates at 10–20 Hz, dynamic BLE subscription switching across pages, live alarm highlight/banner, `0–100` `Priority::Timing` stopwatch run, read-only `0x19` fault scan, and clean BLE disconnect + ESP32 OLED recovery on AA exit.

## Security Domain

### Applicable ASVS Categories

| ASVS Category | Applies | Standard Control |
|---------------|---------|-----------------|
| V2 Authentication | no | No user accounts or server auth; local personal diagnostic app. |
| V3 Session Management | yes | `IdleLeaseController` releases BLE session cleanly when `VagcanCarSession` stops/destroys; ESP32 board resumes advertising & normal OLED. |
| V4 Access Control | yes | `VagcanCarAppService.createHostValidator()` pins Google Android Auto / AAOS host certificates (`hosts_allowlist_sample`) in release builds (`ALLOW_ALL_HOSTS_VALIDATOR` only when `FLAG_DEBUGGABLE`). `BleTelemetryService` stays `android:exported="false"`. |
| V5 Input Validation | yes | Rust `vag-mobile-core` validates all `.vagprofile` bundles (SHA-256, gzip size cap 64 MiB, schema v1), UDS allowlist (`0x10`/`0x19`/`0x22`/`0x3E`), 11-bit CAN IDs, and `MIN_PERIOD_MS = 20`. Kotlin `SubscriptionDiffEngine` enforces `MAX_SUBSCRIPTIONS = 32` and `MAX_TIMING_SUBSCRIPTIONS = 1`. |
| V6 Cryptography | no | SHA-256 bundle integrity already handled in `vag-data-profile` (Phase 8). |

### Known Threat Patterns for Android Auto + BLE UDS Stack

| Pattern | STRIDE | Standard Mitigation |
|---------|--------|---------------------|
| Unauthorized third-party app binding exported `VagcanCarAppService` to trigger BLE connections or ECU scans | Elevation of Privilege | Pin `HostValidator` to `androidx.car.app.R.array.hosts_allowlist_sample` on non-debuggable builds; keep `BleTelemetryService` `exported="false"`. |
| Accidental UDS write / DTC clear exposed on AA UI | Tampering | Strictly read-only Faults UI (`0x19 02 08` only); Rust `encode_request` + ESP32 board `Guard` both enforce read-only allowlist (`0x10`/`0x19`/`0x22`/`0x3E`) and forbid `0x14` ClearDiagnosticInformation. |
| Malformed/NaN telemetry or ESP32 `at_ms` wrap crashing AA surface during driving | Denial of Service | Finite-number guards (`isFinite()`) in `AlarmEvaluator`, `StopwatchEngine`, and Canvas gauges; `at_ms < previousAtMs` auto-reset; `try/catch` around `Presentation` window teardown. |
| Exceeding ESP32 `MAX_TIMING_SUBSCRIPTIONS = 1` or `MAX_SUBSCRIPTIONS = 32` | Denial of Service | `SubscriptionDiffEngine` enforces both caps and always transmits `Unsubscribe` before `Subscribe`. |

## Recommended Plan Breakdown

1. **Plan 10-01 (Rust Core & BLE Engine Upgrades):**
   - Extend `vag-mobile-core` `DashSeed` with `drift_alarms: Vec<DashSeedDriftAlarm>` and `stopwatch: Option<DashSeedStopwatch>` (`km_h_per_unit`, `marks`), update `MobileCoreBridge.kt` / `NativeMobileCore.kt`, run `just aa-rust`, verify Rust unit tests + 0 B `fw-ram` delta.
   - Upgrade `SubscriptionDiffEngine` with `DesiredSubscription`, `SubscriptionPriorityData.TIMING` diffing, and `maxTimingSubscriptions = 1` cap + unit tests.
   - Add lossless `TelemetryStore.readingEvents` (`SharedFlow<TelemetryReadingEvent>` carrying ESP32 `boardAtMs` on decoded & unavailable readings), `VagcanApp.desiredSubscriptions()` + stopwatch timing override + page cycling, and `BleTelemetryService.triggerFaultScanFromBoundClient()`.
2. **Plan 10-02 (Pure-Kotlin Domain Engines & Controller):**
   - Implement `AlarmEvaluator` (parity with `vag-dash-render/src/alarm.rs`: `Bounds` + `Drift`, hysteresis, hold, blink, silence, priority takeover) + `AlarmEvaluatorTest`.
   - Implement `StopwatchEngine` (parity with `vag-dash-render/src/stopwatch.rs`: ESP32 `at_ms`, standstill arm, constant-jerk `√v` + 2-point bracket launch fit, interpolated marks, silence abort, session best, reboot guard) + `StopwatchEngineTest`.
   - Implement `CarDashboardController` (mode/page state, alarm auto-switch, stopwatch `Priority::Timing` wiring, fault scan dispatch, safe-viewport model) + `CarDashboardStateTest`.
3. **Plan 10-03 (Compose AA Surface Host, ActionStrip & Operate-Mode Views):**
   - Add Material vector drawables (`res/drawable/ic_car_*.xml`) and implement `CarDashboardScreen` (4-action `NavigationTemplate` `ActionStrip`) + `CarDashboardTemplateTest`.
   - Implement `CarComposeSurfaceHost` (`VirtualDisplay` + `Presentation` + `ComposeView` + `SurfaceLifecycleOwner` + `stableArea` safe insets) and wire `VagcanCarSession` + `VagcanCarAppService` (`HostValidator`), retiring `PocNavigationScreen` / `PocSurfaceRenderer`.
   - Build Operate-mode AA Compose UI (`CarDashboardRoot`, `CarTelemetryGrid` with 60 fps interpolated `Canvas` arc gauges & sparklines, `CarStopwatchView`, `CarFaultsView`) honoring Coolwalk `800×400` ↔ fullscreen `1280×720+` and honest `--` readouts.
4. **Plan 10-04 (Full Verification, DHU 2.0 & Real-Vehicle Checkpoint):**
   - Run `just fmt`, `just aa-rust`, `just aa-test`, `just aa-build`, and `just check </dev/null` (confirming 0 B `fw-ram` delta).
   - Install on Pixel 9 Pro (`just aa-install`) and verify live on macOS DHU 2.0 (`just aa-dhu`) across all pages, modes, alarms/empty states, and Coolwalk/fullscreen resizing.
   - Real-vehicle hardware checkpoint (Pixel 9 Pro + ESP32-C3 + vehicle head unit).

## Sources

### Primary (HIGH confidence)
- In-repo source-of-truth files read verbatim this session:
  - `crates/data/vag-data-profile/src/lib.rs` (lines 143–255: `DashProfile`, `DashAlarmRule`, `DashStopwatch`, `DashStandstill`)
  - `crates/mobile/vag-mobile-core/src/lib.rs` & `crates/mobile/vag-mobile-core/src/profile.rs` (lines 101–331: `DashSeed`, `LoadedProfile`)
  - `crates/uds/vag-uds-client/src/guard.rs` (lines 85–155: `MAX_REQUEST_BYTES`, `MAX_SUBSCRIPTIONS`, `MIN_PERIOD_MS`, `MAX_TIMING_SUBSCRIPTIONS`)
  - `crates/dash/vag-dash-core/src/ble_batch.rs` (lines 1–55: `reading_urgency`, `Urgency::Immediate` on `Priority::Timing`)
  - `crates/dash/vag-dash-render/src/alarm.rs` (lines 1–650: `HOLD_MS`, `BLINK_MS`, `Rule::Bounds`, `Rule::Drift`, `Episode` state machine)
  - `crates/dash/vag-dash-render/src/stopwatch.rs` (lines 1–593: `ARMING_HOLD_MS`, `START_FIT_MS`, `MIN_FIT_SAMPLES`, `SILENCE_MS`, `Fit` launch bracket, linear crossing interpolation)
  - `crates/dash/vag-dash-render/src/plan.rs` (lines 83–95: `stands_at`)
  - `apps/android/app/build.gradle.kts` & `apps/android/app/src/main/AndroidManifest.xml`
  - `apps/android/app/src/main/java/dev/vagcan/dash/{VagcanApp.kt,core/MobileCoreBridge.kt,core/NativeMobileCore.kt,data/DashboardConfig.kt,data/DashboardConfigRepository.kt,ble/BleTelemetryService.kt,ble/SubscriptionDiffEngine.kt,ble/TelemetryStore.kt,ble/BleConstants.kt,car/VagcanCarAppService.kt,car/VagcanCarSession.kt,car/PocNavigationScreen.kt,car/PocSurfaceRenderer.kt,ui/theme/Theme.kt,ui/LiveReadingsTab.kt,ui/FaultsTab.kt}`
- Local SDK & AAR bytecode verification (`javap` / `jar` / `unzip` this session):
  - `androidx.car.app:app:1.7.0` (`app-1.7.0.aar`: `NavigationTemplate$Builder.setActionStrip`, `ActionsConstraints.ACTIONS_CONSTRAINTS_NAVIGATION`, `res/values/values.xml` `hosts_allowlist_sample`)
  - `android-36/android.jar` (`android.app.Presentation`, `android.hardware.display.DisplayManager` `VIRTUAL_DISPLAY_FLAG_*`)
  - `androidx.savedstate:savedstate-android:1.3.0`, `androidx.lifecycle:lifecycle-runtime-android:2.9.0`, `androidx.lifecycle:lifecycle-viewmodel-android:2.9.0`, `androidx.activity:activity:1.10.1`

### Secondary (MEDIUM confidence)
- Official Android Developers documentation (via `search_web`): Android for Cars `NavigationTemplate` `ActionStrip` guidelines, `SurfaceCallback` `onVisibleAreaChanged`/`onStableAreaChanged` auto-hide behavior, and `VirtualDisplay` + `Presentation` + `ComposeView` `ViewTreeLifecycleOwner`/`ViewTreeSavedStateRegistryOwner` requirements on Android 14–16.

## Metadata

**Confidence breakdown:**
- Standard stack: HIGH — every dependency verified directly in `build.gradle.kts` and cached AndroidX AARs (`0` new packages required).
- Architecture: HIGH — all upstream Rust/Kotlin gaps and proven firmware alarm/stopwatch math inspected verbatim in-repo.
- Pitfalls: HIGH — bytecode-verified `ActionsConstraints`, `DisplayManager` flags, `ViewTree*Owner` classes, `StateFlow` conflation, and Android 14–17 bound-service FGS behavior; minor live `Presentation` rendering nuance on Pixel 9 Pro / DHU 2.0 tracked in Assumptions Log (A1–A2).

**Research date:** 2026-12-31
**Valid until:** 2027-01-30 (30 days; stack versions pinned in `build.gradle.kts` and workspace `Cargo.toml`)
