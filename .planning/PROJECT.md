# vagcan

## What This Is

`vagcan` is a read-only command-line diagnostic suite, ESP32-C3 OLED dashboard, and Android Auto telemetry companion for VW, Audi, Škoda, and SEAT vehicles, written in Rust and Kotlin. It communicates over standard slcan USB-CAN adapters (e.g. MKS CANable V2.0 Pro) or the repository's own ESP32-C3 dash board over USB or BLE, decoding live measurements, fault codes, freeze frames, and adaptation channels offline from either a VW ODIS-Service project or a Ross-Tech VCDS installation.

## Core Value

Safe, read-only, data-driven VAG diagnostics and live telemetry that works on any VAG vehicle from user-supplied diagnostic data — never hardcoding car-specific data and never exposing write services.

## Current State

- **Latest shipped milestone:** **v0.5 — Android Auto Telemetry & ESP32 BLE Bridge** (shipped 2026-12-31 on `feat/android-auto`, Phases 6–10, 14/14 plans, 18/18 requirements).
- **Pending real-car hardware verification:** Flash updated `vag-dash-fw` (`just fw-flash`) to the ESP32-C3 and execute the live in-car drive checkpoint in [`.planning/HARDWARE-CHECKPOINTS.md`](HARDWARE-CHECKPOINTS.md).

## Next Milestone Goals

Candidate scope for v0.6 (see also [`.planning/BACKLOG.md`](BACKLOG.md)):
- Expand the Android companion Pages editor (alarm thresholds, setpoints, page reorder, chart limits) and add bidirectional `dashcfg` settings control (`FUT-01`).
- Trip CSV/JSONL telemetry recording export & sharing directly from Pixel 9 (`FUT-02`).
- Automatic multi-car profile selection from live `F187`/VIN identity (`FUT-03`).
- Replace synthetic SIM demos with real-car captures and fill `README.md` media slots.

## Requirements

### Validated

- ✓ Read-only UDS/ISO-TP transport and single-owner bus scheduler (`vag-uds-transport`, `vag-uds-can`, `vag-uds-client`, `vag-cli-core::bus`) — existing
- ✓ Independent ODIS-Service and VCDS label/scaling/fault parsers with SQLite caching (`vag-data-labels`, `vag-data-db`, `vagcan setup`, single-source-per-run `source::Run`) — existing
- ✓ Car diagnostic CLI commands (`info`, `units`, `adaptations`, `faults` with freeze frames, `sensors`, `watch`, `measure`, `devices`, `setup`) with cargo/rustc/gh-style output — existing
- ✓ Virtual car simulator on Unix PTY (`vag-uds-sim`, `vagcan dev sim`) and golden `trycmd` e2e test suite (`just e2e`, `tests/e2e/`) — existing
- ✓ ESP32-C3 + SSD1322 256×64 OLED dash firmware (`vag-dash-fw`, `vag-dash-core`, `vag-dash-render`) with values/chart/stopwatch pages, alarms, cruise-stalk/button input, fault count badge, USB/BLE UDS forwarding with board-side `Guard`, and `--slcan` adapter mode — existing
- ✓ Browser-based dash layout editor backed by embedded WebAssembly renderer (`vagcan dev dash edit`, `vag-dash-wasm`) and BLE configurator (`dashcfg`, `vag-dash-ble`) — existing
- ✓ Repository archive consolidation, canonical `AGENTS.md`/`.agents/skills/` symlinks, lossless `todo/` → `.planning/` migration, laptop road-speed/Mode-09 safety unification, `just research-check`, VHS `.webp` demo pipeline, and `README.md`/`docs/` overhaul — v0.4 (Phases 1–5)
- ✓ Sideloaded Android Auto (`androidx.car.app` `NAVIGATION` + `SurfaceCallback`) projection on Pixel 9 Pro and macOS DHU 2.0 via `just aa-*` recipes without Google Play Console — v0.5 (Phase 6)
- ✓ Rate-aware ride-along BLE batching (`vag-dash-core::ble_batch`) and automatic `BLE HOST` quiet-OLED mode in `vag-dash-fw` (`+184 B` BLE / `+24 B` no-BLE static RAM, strict `Guard` invariants preserved) — v0.5 (Phase 7)
- ✓ Offline single-source per-car profile bundle (`crates/data/vag-data-profile`, `vagcan export-profile`) with atomic file export, ODIS/VCDS/two-source `trycmd` e2e coverage, and tokenized LAN HTTP + dark-native framed side-by-side QR v3 (`/p/<VIN>?t=<6-hex>` + `X-Vagcan-Sha256`) — v0.5 (Phase 8)
- ✓ Shared Rust Android core (`crates/mobile/vag-mobile-core`, UniFFI `0.29.5`, `arm64-v8a` 16 KB ELF aligned), `BleTelemetryService` (`connectedDevice`, MTU 247, single-write coalesced subscription updates), QR/SAF profile import, and 4-tab Jetpack Compose dark Operate-mode phone companion with Pages editor — v0.5 (Phase 9)
- ✓ Bespoke 60 fps Android Auto Virtual Cockpit dashboard (`CarComposeSurfaceHost` on `VirtualDisplay` + `Presentation` + `ComposeView`) with centered telemetry tiles, `SPEC · DRIFT`, profile-driven bounds/drift `AlarmEvaluator`, `Priority::Timing` `0–100` `StopwatchEngine`, and read-only `CarFaultsView` verified on DHU 2.0 (fullscreen & Coolwalk) and Pixel 9 Pro — v0.5 (Phase 10)

### Active

No active milestone — run `/gsd-new-milestone` to define v0.6 requirements.

See [`.planning/BACKLOG.md`](BACKLOG.md) and [`.planning/HARDWARE-CHECKPOINTS.md`](HARDWARE-CHECKPOINTS.md) for parked items and pending hardware checks.

### Out of Scope

- Any UDS write services (coding, adaptation writes, clearing DTCs, flashing) — strict read-only allowlist (`0x10`, `0x19`, `0x22`, `0x3E`) is mandatory and permanent
- Hardcoding vehicle-specific DIDs, scalings, unit names, or part numbers in Rust or Kotlin code — all vehicle data must live under `~/.vagcan/` or arrive via `.vagprofile`
- Google Play Store publication / Play Console distribution — personal/enthusiast sideloading (`adb install -i com.android.vending`) verified directly
- Raw `slcan` bridge over BLE — guarded `Subscribe` + ride-along batching protects the bus and halves BLE overhead
- Mixing ODIS and VCDS sources inside one run or profile — single-source-per-run invariant is permanent
- Installing/vendoring `@opengsd/gsd-core` inside `.agents/` — keep GSD external and documented in `docs/development.md`
- Deleting `research/dumps/`, `research/captures/`, `research/logs/`, or `research/vcds-data/` — local research data preserved on disk
- Resurrecting `USAGE.md` or running `just demos` in CI

## Context

- **Repository structure:** 18 workspace crates (`crates/{uds,data,dash,cli,mobile}/`), 4 excluded Rust crates (`crates/dash/vag-dash-fw`, `research/dash/host`, `research/measure/roles-sweep`, `research/odis-dtc/dump`), Android Gradle/Kotlin app (`apps/android/`), and archived research under `research/.archive/`.
- **Codebase map:** `.planning/codebase/` (`STACK.md`, `INTEGRATIONS.md`, `ARCHITECTURE.md`, `STRUCTURE.md`, `CONVENTIONS.md`, `TESTING.md`, `CONCERNS.md`).
- **Planning & tracking:** `.planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG,MILESTONES,RETROSPECTIVE}.md` and `.planning/milestones/{v0.4,v0.5}-*`.
- **Working environment:** macOS Apple Silicon (M4), Rust Edition 2024, `just`, Android NDK r28 + Gradle 8.13 + DHU 2.0, Charm VHS `0.12.1` + `img2webp`.

## Constraints

- **Safety (Mandatory):** Never add write UDS services; keep allowlist strictly `0x10`, `0x19`, `0x22`, `0x3E`; guard every sweep with stationary checks, `anomaly::Monitor`, and cable-only enforcement; keep transmitting bench firmware behind `--features bench`.
- **No car-specific data in code (Mandatory):** Everything read at runtime comes from `~/.vagcan/` or imported `.vagprofile`, never relative checkout paths or hardcoded vehicle tables.
- **Independent diagnostic sources (Mandatory):** ODIS and VCDS are independent sources — one source per run, never mixed, tested independently.
- **CLI Output & Formatting (Mandatory):** Follow `rustc`/`cargo`/`git`/`gh` output shapes using `vag_cli_core::marks`; format with `rustfmt` (`hard_tabs = true`, `tab_spaces = 2`, `max_width = 150`, edition 2024); pass all recipes of `just check` before pushing.
- **Firmware RAM Budget:** Any change touching `vag-dash-fw` or linked `no_std` crates must report static-RAM delta via `just fw-ram` (`ram-budget.sh`); growth > 1 KB requires justification.
- **Git & Commits:** Conventional Commits with impersonal subjects and `Assisted-By:` trailer (never `Co-Authored-By:`).

## Key Decisions

| Decision | Rationale | Outcome |
|----------|-----------|---------|
| Eliminate root `.archive/`; move `.archive/research/` → `research/.archive/` and delete `.archive/specs/` + `.archive/tasks/` | Keeps archived research next to active research while removing redundant root clutter; full history remains in git | ✓ Good |
| Migrate `todo/` into `.planning/` (GSD) and delete `todo/` completely without bulk-copying shipped specs | Single source of truth for roadmap, open tasks, decisions, and hardware verification checkpoints with zero dead links | ✓ Good |
| Consolidate on `AGENTS.md` + `.agents/skills/` with relative symlinks for `CLAUDE.md`, `GEMINI.md`, and `.claude/skills` | Fixes `.Codex` corruption and guarantees single-file truth across runtimes | ✓ Good |
| Centralize third-party/proprietary scope boundary exclusively in `AGENTS.md` and purge scattered disclaimers repo-wide (`AGNT-05`) | Keeps code, comments, and research notes purely technical across 87 cleaned files | ✓ Good |
| Use Charm VHS + `vag-uds-sim` → `img2webp` animated `.webp` demos on 100% synthetic fixtures (`just demos`) with env overrides | Reproducible, crisp 1.91 MB visual showcase today with drop-in real-car swap path | ✓ Good |
| Unify laptop `road_speed_kmh` with `guard::road_speed`, guard Mode-09 DIDs via second `scan_dids`, and add `just research-check` to CI | Closed both laptop safety gaps with 0 B ESP32-C3 static-RAM delta and brought all `just check` recipes green | ✓ Good |
| Gate Android Auto work behind Phase 6 sideload PoC (`androidx.car.app` `NAVIGATION` + `SurfaceCallback`, `adb install -i com.android.vending`) | Retired Pixel 9 / AA 18.2 Play-Store-free projection risk before building BLE & UI | ✓ Good |
| Use rate-aware ride-along BLE batching (`ble_batch::Batcher`) + automatic `BLE HOST` quiet-OLED mode instead of raw `slcan` over BLE | Zero added latency on 20 Hz channels, 100% CAN budget for AA host, `+184 B` SRAM, strict `Guard` preserved | ✓ Good |
| Share Rust `vag-uds-transport::link`, `vag-uds-client`, and `vag-data-profile` with Android via `crates/mobile/vag-mobile-core` (UniFFI + NDK r28 16 KB ELF) | Eliminates duplicated UDS/scaling/DTC decoding logic in Kotlin with 0 B firmware RAM delta | ✓ Good |
| Render Jetpack Compose onto Android Auto `SurfaceCallback` via `VirtualDisplay` + `Presentation` + `ComposeView` with two-line non-overlapping header | Delivers 60 fps hardware-accelerated gauges/charts/alarms/stopwatch/faults across fullscreen and Coolwalk split-screen | ✓ Good |
| Shorten LAN QR transfer path to `/p/<VIN>?t=<6-hex>` with `X-Vagcan-Sha256` header and dark-native framed side-by-side terminal QR v3 (`29×29`) | Cuts QR size ~23% while keeping `/profile/<VIN>` accepted for compatibility and `NO_COLOR`/80-col compliance | ✓ Good |

---
*Last updated: 2026-12-31 after archiving v0.5 milestone (Android Auto Telemetry & ESP32 BLE Bridge)*
