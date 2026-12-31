# vagcan

## What This Is

`vagcan` is a read-only command-line diagnostic suite and ESP32-C3 OLED dashboard for VW, Audi, Škoda, and SEAT vehicles, written in Rust. It communicates over standard slcan USB-CAN adapters (e.g. MKS CANable V2.0 Pro) or the repository's own ESP32-C3 dash board over USB or BLE, decoding live measurements, fault codes, freeze frames, and adaptation channels offline from either a VW ODIS-Service project or a Ross-Tech VCDS installation.

## Core Value

Safe, read-only, data-driven VAG diagnostics and live telemetry that works on any VAG vehicle from user-supplied diagnostic data — never hardcoding car-specific data and never exposing write services.

## Requirements

### Validated

- ✓ Read-only UDS/ISO-TP transport and single-owner bus scheduler (`vag-uds-transport`, `vag-uds-can`, `vag-uds-client`, `vag-cli-core::bus`) — existing
- ✓ Independent ODIS-Service and VCDS label/scaling/fault parsers with SQLite caching (`vag-data-labels`, `vag-data-db`, `vagcan setup`, single-source-per-run `source::Run`) — existing
- ✓ Car diagnostic CLI commands (`info`, `units`, `adaptations`, `faults` with freeze frames, `sensors`, `watch`, `measure`, `devices`, `setup`) with cargo/rustc/gh-style output — existing
- ✓ Virtual car simulator on Unix PTY (`vag-uds-sim`, `vagcan dev sim`) and golden `trycmd` e2e test suite (`just e2e`, `tests/e2e/`) — existing
- ✓ ESP32-C3 + SSD1322 256×64 OLED dash firmware (`vag-dash-fw`, `vag-dash-core`, `vag-dash-render`) with values/chart/stopwatch pages, alarms, cruise-stalk/button input, fault count badge, USB/BLE UDS forwarding with board-side `Guard`, and `--slcan` adapter mode — existing
- ✓ Browser-based dash layout editor backed by embedded WebAssembly renderer (`vagcan dev dash edit`, `vag-dash-wasm`) and BLE configurator (`dashcfg`, `vag-dash-ble`) — existing
- ✓ Root `.archive/` eliminated, archived research consolidated under `research/.archive/` with `.gitignore` protection, `research/dash/{layout-editor,probes}` archived, `orphans.py` skips `.archive`, and ~2.3 GB of allowlisted local clutter removed while preserving `research/{dumps,captures,logs,vcds-data}/` — v0.4 (Phase 1)
- ✓ Canonical `AGENTS.md` + `.agents/skills/` established with `CLAUDE.md`/`GEMINI.md` and `.claude/skills` symlinks, `skill-commands.py` non-empty check, centralized `## Scope & third-party data (MANDATORY)` policy with scattered disclaimers purged across 87 files, and git worktrees/branches/stashes cleaned to `master` — v0.4 (Phase 2)
- ✓ All 17 `todo/` files migrated losslessly into `.planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md`, `ARCHITECTURE.md`, and `research/.archive/README.md`, with `todo/` deleted and zero dead `todo/` or legacy root `.archive/` links repo-wide — v0.4 (Phase 3)
- ✓ Laptop `safety::road_speed_kmh` unified with `vag_uds_client::guard::road_speed` (0 B ESP32-C3 static-RAM delta), `units --identify` Mode-09 DIDs (`F802`/`F804`/`F80A`) guarded via `scan::scan_dids`, `--while-driving` hint restricted to `NotStationary::Moving(_)`, `just research-check` wired in `justfile` & CI, live-PID `datadir.rs` check, `just install` WASM enforcement, `bench.sh` TTY reflash prompt, and full `just check` green — v0.4 (Phase 4)
- ✓ Complete documentation suite (`docs/development.md`, `docs/dash/hardware.md`, `docs/media-checklist.md`), 6 OLED preview PNGs (`docs/assets/oled/`), reproducible Charm VHS + `vag-uds-sim` → `img2webp` demo pipeline (`docs/demos/`, `just demos`, 5 animated `.webp` demos in `docs/assets/demos/`), and overhauled `README.md` — v0.4 (Phase 5)

## Current Milestone: v0.5 Android Auto Telemetry & ESP32 BLE Bridge

**Goal:** Deliver live VAG telemetry, diagnostics, and custom graphics on Android Auto (Pixel 9) over ESP32-C3 BLE, driven by exported per-car profiles without Play Store distribution, hardcoded vehicle data, or UDS write services.

**Target features:**
- Android Auto sideload & graphics PoC (`apps/android/`): minimal `androidx.car.app` (`NAVIGATION` + `SurfaceCallback`) verified via DHU and on Pixel 9 + real vehicle (`adb install` / `-i com.android.vending`, no Play Console)
- ESP32-C3 BLE telemetry transport (`vag-dash-fw`): rate-aware ride-along batching in `notifier` (fastest active cadence triggers immediate flush; slower readings piggyback up to `UART_MTU` with fallback deadline) and "host owns bus / quiet OLED" mode with automatic restore on disconnect, preserving `Guard` and `just fw-ram` budgets
- Per-car profile export & LAN QR transfer (`vagcan export-profile`): self-contained per-VIN bundle (units, resolved DIDs/scalings, ODX-scoped DTC dictionary, optional layouts) exported to file or served over one-shot LAN HTTP with CSPRNG token and terminal QR code
- Pixel 9 companion & BLE engine (`apps/android/`): `ForegroundService (connectedDevice)`, BLE NUS (`MTU 247`, `CONNECTION_PRIORITY_HIGH`), QR profile import, `vag_uds_transport::link` framing + scaling/DTC decoding, and dynamic per-screen subscriptions
- Custom Android Auto dashboard UI (`apps/android/`): bespoke hardware-accelerated graphics rendered on `SurfaceCallback` (gauges, charts, alarms, stopwatch/0–100, faults) with smooth 60 fps interpolation on Pixel 9 from 10–20 Hz BLE updates

### Active

- [ ] Verify `androidx.car.app` (`NAVIGATION` + `SurfaceCallback`) sideloading and custom rendering on Pixel 9 + real head unit without Play Console
- [ ] Implement rate-aware ride-along BLE batching and "quiet OLED / host-owned bus" mode in `vag-dash-fw` within `just fw-ram` limits
- [ ] Implement `vagcan export-profile <VIN>` with file output and one-shot LAN HTTP + terminal QR transfer (single-source ODIS or VCDS)
- [ ] Build Pixel 9 Android companion BLE engine (`ForegroundService`, NUS MTU 247, profile import, dynamic subscriptions, UDS/DTC decoding) inside `apps/android/`
- [ ] Build bespoke custom-rendered Android Auto telemetry dashboard UI on `SurfaceCallback` (gauges, charts, alarms, stopwatch, faults)

See also [`.planning/BACKLOG.md`](BACKLOG.md) and [`.planning/HARDWARE-CHECKPOINTS.md`](HARDWARE-CHECKPOINTS.md) for parked and deferred non-AA items.

### Out of Scope

- Any UDS write services (coding, adaptation writes, clearing DTCs, flashing) — strict read-only allowlist (`0x10`, `0x19`, `0x22`, `0x3E`) is mandatory and permanent
- Hardcoding vehicle-specific DIDs, scalings, unit names, or part numbers in Rust code — all vehicle data must live under `~/.vagcan/`
- Installing/vendoring `@opengsd/gsd-core` inside `.agents/` — keep GSD external and documented in `docs/development.md`
- Deleting `research/dumps/`, `research/captures/`, `research/logs/`, or `research/vcds-data/` — local research data preserved on disk
- Resurrecting `USAGE.md` or running `just demos` in CI

## Context

- **Repository structure:** 16 workspace crates (`crates/{uds,data,dash,cli}/`) plus 4 excluded crates (`crates/dash/vag-dash-fw`, `research/dash/host`, `research/measure/roles-sweep`, `research/odis-dtc/dump`) and archived research under `research/.archive/`.
- **Codebase map:** `.planning/codebase/` (`STACK.md`, `INTEGRATIONS.md`, `ARCHITECTURE.md`, `STRUCTURE.md`, `CONVENTIONS.md`, `TESTING.md`, `CONCERNS.md`), mapped 2026-12-04.
- **Planning & tracking:** `.planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG,MILESTONES,RETROSPECTIVE}.md` and `.planning/milestones/v0.4-*`.
- **Working environment:** macOS Apple Silicon (M4), Rust Edition 2024, `just`, Charm VHS `0.12.1` + `img2webp`.

## Constraints

- **Safety (Mandatory):** Never add write UDS services; keep allowlist strictly `0x10`, `0x19`, `0x22`, `0x3E`; guard every sweep with stationary checks, `anomaly::Monitor`, and cable-only enforcement; keep transmitting bench firmware behind `--features bench`.
- **No car-specific data in code (Mandatory):** Everything read at runtime comes from `~/.vagcan/`, never relative checkout paths or hardcoded vehicle tables.
- **Independent diagnostic sources (Mandatory):** ODIS and VCDS are independent sources — one source per run, never mixed, tested independently.
- **CLI Output & Formatting (Mandatory):** Follow `rustc`/`cargo`/`git`/`gh` output shapes using `vag_cli_core::marks`; format with `rustfmt` (`hard_tabs = true`, `tab_spaces = 2`, `max_width = 150`, edition 2024); pass all 10 recipes of `just check` before pushing.
- **Firmware RAM Budget:** Any change touching `vag-dash-fw` or linked `no_std` crates must report static-RAM delta via `just fw-ram` (`ram-budget.sh`); growth > 1 KB requires justification.
- **Git & Commits:** Conventional Commits with impersonal subjects and `Assisted-By:` trailer (never `Co-Authored-By:`). Work directly in the main worktree.

## Key Decisions

| Decision | Rationale | Outcome |
|----------|-----------|---------|
| Eliminate root `.archive/`; move `.archive/research/` → `research/.archive/` and delete `.archive/specs/` + `.archive/tasks/` | Keeps archived research next to active research while removing redundant root clutter; full history remains in git | ✓ Good |
| Migrate `todo/` into `.planning/` (GSD) and delete `todo/` completely without bulk-copying shipped specs | Single source of truth for roadmap, open tasks, decisions, and hardware verification checkpoints with zero dead links | ✓ Good |
| Consolidate on `AGENTS.md` + `.agents/skills/` with relative symlinks for `CLAUDE.md`, `GEMINI.md`, and `.claude/skills` | Fixes `.Codex` corruption and guarantees single-file truth across runtimes | ✓ Good |
| Centralize third-party/proprietary scope boundary exclusively in `AGENTS.md` and purge scattered disclaimers repo-wide (`AGNT-05`) | Keeps code, comments, and research notes purely technical across 87 cleaned files | ✓ Good |
| Document `@opengsd/gsd-core` externally in `docs/development.md` rather than vendoring in `.agents/` | Avoids vendoring upstream framework files while giving clear onboarding steps | ✓ Good |
| Preserve `research/{dumps,captures,logs,vcds-data}/`, remove only allowlisted clutter without `git clean -X` | Reclaimed ~2.3 GB safely without touching local data corpora | ✓ Good |
| Use Charm VHS + `vag-uds-sim` → `img2webp` animated `.webp` demos on 100% synthetic fixtures (`just demos`) with env overrides | Reproducible, crisp 1.91 MB visual showcase today with drop-in real-car swap path | ✓ Good |
| Unify laptop `road_speed_kmh` with `guard::road_speed`, guard Mode-09 DIDs via second `scan_dids`, and add `just research-check` to CI | Closed both laptop safety gaps with 0 B ESP32-C3 static-RAM delta and brought all 10 `just check` recipes green | ✓ Good |

## Evolution

This document evolves at phase transitions and milestone boundaries.

**After each phase transition** (via `/gsd-transition`):
1. Requirements invalidated? → Move to Out of Scope with reason
2. Requirements validated? → Move to Validated with phase reference
3. New requirements emerged? → Add to Active
4. Decisions to log? → Add to Key Decisions
5. "What This Is" still accurate? → Update if drifted

**After each milestone** (via `/gsd-complete-milestone`):
1. Full review of all sections
2. Core Value check — still the right priority?
3. Audit Out of Scope — reasons still valid?
4. Update Context with current state

---
*Last updated: 2026-12-31 after starting v0.5 milestone (Android Auto Telemetry & ESP32 BLE Bridge)*
