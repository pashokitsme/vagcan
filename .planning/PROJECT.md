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

### Active

- [ ] Eliminate root `.archive/`: move `.archive/research/` into `research/.archive/`, fix broken archive artifacts, and delete retired `.archive/specs/` and `.archive/tasks/` (preserving active history/decisions in GSD `.planning/`)
- [ ] Audit and clean `research/` and stray local clutter: separate active research from `research/.archive/`, remove stale `.superpowers/`, `.playwright-mcp/`, build caches (`target/`, `.venv/`, `.DS_Store`), while preserving `research/dumps/` and `research/captures/`
- [ ] Migrate and retire `todo/`: audit all 17 files under `todo/`, transfer open tasks, hardware verification checkpoints, owner decisions, and parked items into GSD (`.planning/`), and remove `todo/` completely so GSD is the single source of truth
- [ ] Consolidate agent instructions and clean git state: make `AGENTS.md` + `.agents/` canonical (fixing broken `.Codex` bulk-rename artifacts), make `CLAUDE.md`/`GEMINI.md` thin wrappers/symlinks, update repo references, document GSD installation in dev-setup docs (without vendoring GSD in `.agents/`), prune stale worktrees and merged/agent branches, and triage the 2 old stashes
- [ ] Fix critical safety, CI, and codebase-hygiene gaps surfaced by the audit: unify laptop `safety::road_speed_kmh` with `vag_uds_client::guard::road_speed` (J2 multi-byte bug), move `units --identify` Mode-09 DIDs (`F802`, `F804`, `F80A`) under `scan::Guard`, fix drifted witness docs, register `research/measure/roles-sweep` in `Cargo.toml` exclude + add research check recipe, and resolve high-priority `CONCERNS.md` items
- [ ] Overhaul `README.md` and `docs/` with visual demos: make `README.md` welcoming and current, add a clear developer setup guide (including GSD), design media placement and a capture checklist for hardware photos/OLED video/UI screenshots, and author reproducible Charm VHS `.tape` terminal demos (`watch`, `faults`, `units`, `info`, `measure`) running on `vag-uds-sim` with a clean path to swap in real-car captures

### Out of Scope

- Any UDS write services (coding, adaptation writes, clearing DTCs, flashing) — strict read-only allowlist (`0x10`, `0x19`, `0x22`, `0x3E`) is mandatory and permanent
- Hardcoding vehicle-specific DIDs, scalings, unit names, or part numbers in Rust code — all vehicle data must live under `~/.vagcan/`
- Installing/vendoring `@opengsd/gsd-core` inside `.agents/` — keep GSD external and document installation in dev-setup docs instead
- Deleting `research/dumps/` (~2.1 GB) or `research/captures/` — valuable local RE data explicitly preserved
- Major new vehicle-protocol/firmware rewrites (29-bit CAN addressing overhaul, `esp-hal` 1.x / `esp-radio` migration, flash stopwatch run storage, strip wattage calculation) — captured in GSD backlog/future milestones rather than mixed into this repository cleanup, safety-fix, and documentation milestone

## Context

- **Repository history:** Developed extensively with Claude prior to this GSD onboarding. The codebase consists of 16 workspace crates (`crates/{uds,data,dash,cli}/`) plus 2 primary excluded crates (`crates/dash/vag-dash-fw`, `research/dash/host`) and several offline research crates.
- **Codebase map:** Full brownfield analysis lives in `.planning/codebase/` (`STACK.md`, `INTEGRATIONS.md`, `ARCHITECTURE.md`, `STRUCTURE.md`, `CONVENTIONS.md`, `TESTING.md`, `CONCERNS.md`), mapped on 2026-12-04 at commit `05e10a9e`.
- **Reference hardware:** Škoda Octavia III FL (2017, MQB, 1.8 TFSI, DQ200, VIN `XW8AD4NE9JH008917`), MKS CANable V2.0 Pro, ESP32-C3 SuperMini + SN65HVD230 + 3.12" 256×64 SSD1322 OLED.
- **Working environment:** macOS Apple Silicon (M4), Rust Edition 2024, `just` task runner. All work in this session runs in the main git worktree (no separate worktree branches unless explicitly requested).

## Constraints

- **Safety (Mandatory):** Never add write UDS services; keep allowlist strictly `0x10`, `0x19`, `0x22`, `0x3E`; guard every sweep with stationary checks, `anomaly::Monitor`, and cable-only enforcement; keep transmitting bench firmware behind `--features bench`.
- **No car-specific data in code (Mandatory):** Everything read at runtime comes from `~/.vagcan/`, never relative checkout paths or hardcoded vehicle tables.
- **Independent diagnostic sources (Mandatory):** ODIS and VCDS are independent sources — one source per run, never mixed, tested independently.
- **CLI Output & Formatting (Mandatory):** Follow `rustc`/`cargo`/`git`/`gh` output shapes using `vag_cli_core::marks`; format with `rustfmt` (`hard_tabs = true`, `tab_spaces = 2`, `max_width = 150`, edition 2024); pass `just check` (including excluded crates `vag-dash-fw`, `research/dash/host`, and `just fw-ram`) before pushing.
- **Firmware RAM Budget:** Any change touching `vag-dash-fw` or linked `no_std` crates must report static-RAM delta via `just fw-ram` (`ram-budget.sh`); growth > 1 KB requires justification.
- **Git & Commits:** Conventional Commits with impersonal subjects and `Assisted-By:` trailer (never `Co-Authored-By:`). Work directly in the main worktree.

## Key Decisions

| Decision | Rationale | Outcome |
|----------|-----------|---------|
| Eliminate root `.archive/`; move `.archive/research/` → `research/.archive/` and delete `.archive/specs/` + `.archive/tasks/` | Keeps archived RE evidence next to active research while removing redundant root clutter; full history remains in git | — Pending |
| Migrate `todo/` into `.planning/` (GSD) and delete `todo/` completely | Single source of truth for roadmap, open tasks, decisions, and hardware verification checkpoints | — Pending |
| Consolidate on `AGENTS.md` + `.agents/` as canonical agent instructions (with `CLAUDE.md`/`GEMINI.md` as thin wrappers/symlinks) | Fixes broken `Claude → Codex` auto-replace artifacts and eliminates 123-ref drift across runtimes | — Pending |
| Document GSD setup in dev-setup docs rather than installing GSD into `.agents/` | Avoids vendoring ~100+ upstream framework files while keeping contributor onboarding clear | — Pending |
| Preserve `research/dumps/` and `research/captures/`, clean only build caches & stale `.superpowers/`/`.playwright-mcp/` | Reclaims clutter safely without losing irreplaceable RE dumps or vehicle captures | — Pending |
| Use Charm VHS (`.tape` → GIF/MP4) against `vag-uds-sim` for initial CLI demos, with easy swap to real-car data | Reproducible, crisp terminal demos immediately without waiting for car access; ready to upgrade with real captures | — Pending |
| Include critical safety & CI fixes from `CONCERNS.md` in this milestone | Closes real safety gaps (`safety.rs` multi-byte speed decode, unguarded `F802`/`F804`/`F80A`) alongside the cleanup | — Pending |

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
*Last updated: 2026-12-04 after initialization*
