# Phase 10: Custom Android Auto Dashboard UI - Context

**Gathered:** 2026-12-31
**Status:** Ready for research & planning

<domain>
## Phase Boundary

Deliver the full hardware-accelerated custom VAG telemetry dashboard on Android Auto (`AAUI-01..05`), replacing the Phase 6 PoC ring renderer inside `dev.vagcan.dash` (`apps/android/`). Renders live 60 fps interpolated gauges, numeric cards, sparkline charts, profile-driven visual alarms with hysteresis, a `Priority::Timing` `0–100` stopwatch using ESP32 `at_ms` timestamps, and strictly read-only ECU faults (`0x19`) directly onto `NavigationTemplate`'s `SurfaceCallback` — driven 100% by the imported `.vagprofile` and shared `DashboardConfig` from Phase 9, with zero hardcoded vehicle data, zero fake/demo telemetry values, and zero UDS write services.

Work strictly inside the isolated git worktree `/Users/pavel.smirnov/Source/repos/vcds-android-auto` on branch `feat/android-auto`.

</domain>

<decisions>
## Implementation Decisions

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

</decisions>

<specifics>
## Specific Ideas

- **Immediate live DHU verification:** After building Phase 10, install via `just aa-install` onto Pixel 9 Pro and run `just aa-dhu` on macOS to verify the real rendered Compose dashboard live on DHU (showing the imported VCDS profile's 6 pages, channels, honest `--` cards, ActionStrip switching between Pages / `0–100` / Faults, and zero crashes or clipping in Coolwalk split-screen & fullscreen).
- **Check `vag-mobile-core` UniFFI coverage:** Inspect `crates/mobile/vag-mobile-core/src/lib.rs` during research to verify whether `DashSeedData` already exports `DashProfile.alarms`, `DashProfile.stopwatch`, `DashProfile.standstill`, and `DashProfile.strip`, and extend UniFFI cleanly if any fields are missing (keeping `vag-dash-fw` untouched, 0 B `fw-ram` delta).

</specifics>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing:**

### Project Governance & Safety
- `AGENTS.md` — Mandatory commit format (`Assisted-By:`), `just` commands, read-only UDS safety (`0x10`/`0x19`/`0x22`/`0x3E`), zero car-specific data in code, `fw-ram` budget rules
- `.planning/ROADMAP.md` — Phase 10 goal and `AAUI-01..05` success criteria
- `.planning/REQUIREMENTS.md` — `AAUI-01..05` requirements and Out of Scope constraints

### Upstream Phase 6, 8 & 9 Foundations
- `apps/android/app/src/main/java/dev/vagcan/dash/car/VagcanCarAppService.kt` — Phase 6 `CarAppService` (`NAVIGATION`)
- `apps/android/app/src/main/java/dev/vagcan/dash/car/VagcanCarSession.kt` — Phase 6/9 `Session` with `ANDROID_AUTO` lease hook
- `apps/android/app/src/main/java/dev/vagcan/dash/car/PocNavigationScreen.kt` — Phase 6 `NavigationTemplate` + `SurfaceCallback` + `ActionStrip`
- `apps/android/app/src/main/java/dev/vagcan/dash/car/PocSurfaceRenderer.kt` — Phase 6 hardware-canvas PoC renderer (to be replaced by Compose `VirtualDisplay` + `Presentation` host)
- `apps/android/app/src/main/java/dev/vagcan/dash/VagcanApp.kt` — Shared app singletons (`telemetryStore`, `dashboardConfig`, `activeProfile`, `bleService`)
- `apps/android/app/src/main/java/dev/vagcan/dash/ble/BleTelemetryService.kt` — Active subscription & read-only `0x19` fault scan service
- `apps/android/app/src/main/java/dev/vagcan/dash/ble/TelemetryStore.kt` — Live `StateFlow<TelemetryState>` with `readings`, `history`, `faultScan`, `connectionState`
- `apps/android/app/src/main/java/dev/vagcan/dash/ble/SubscriptionDiffEngine.kt` — Dynamic subscription diffing (needs support for `Priority::Timing` override in Stopwatch mode)
- `apps/android/app/src/main/java/dev/vagcan/dash/data/DashboardConfig.kt` — Shared persisted pages/slots (`WidgetStyle.NUMERIC/GAUGE/CHART`, `cadenceHz`, `alarmMinAt/alarmMaxAt`)
- `apps/android/app/src/main/java/dev/vagcan/dash/ui/theme/Theme.kt` — Shared dark Operate-mode `VagcanColors` / `VagcanType`
- `crates/mobile/vag-mobile-core/src/lib.rs` — UniFFI bridge (`DashSeedData`, `LoadedProfile`, `SubscriptionPriorityData`)
- `crates/data/vag-data-profile/src/lib.rs` — `DashProfile` (`alarms`, `stopwatch`, `standstill`, `strip`)

### UI Craft Skill
- `/Users/pavel.smirnov/.agents/skills/impeccable/SKILL.md` and `/Users/pavel.smirnov/.agents/skills/impeccable/reference/craft-floor.md` — Operate-mode dark instrument design craft rules

</canonical_refs>

<deferred>
## Deferred Ideas

- Opt-in synthetic Demo/Preview telemetry feed on DHU (explicitly rejected by user; keep DHU 100% honest `--` when disconnected)
- Bidirectional `dashcfg` OLED settings control (`FUT-01`), trip CSV/JSONL recording export (`FUT-02`), automatic multi-car VIN profile switching (`FUT-03`)

</deferred>

---

*Phase: 10-custom-android-auto-dashboard-ui*
*Context gathered: 2026-12-31*
