# Requirements: vagcan

**Defined:** 2026-12-04
**Core Value:** Safe, read-only, data-driven VAG diagnostics and live telemetry that works on any VAG vehicle from user-supplied diagnostic data — never hardcoding car-specific data and never exposing write services.

## v1 Requirements

Requirements for the repository consolidation, GSD migration, vehicle-safety/CI hardening, and welcoming docs/demos milestone. Each maps to a roadmap phase.

### Repository & Archive Cleanup (`REPO`)

- [x] **REPO-01**: `.gitignore` protects `research/.archive/clb-crack/{bin/,ref/,samples/,decoded_*.txt}` (verified with `git check-ignore -v`) before any files move out of `.archive/`, preventing the 206 MB of ignored Ross-Tech binaries from leaking into git status
- [x] **REPO-02**: Root `.archive/` is eliminated: `.archive/research/` moves to `research/.archive/` (preserving history via `git mv`), committed XML artifacts (`</content></invoke>`) are removed from its `README.md`, and retired `.archive/specs/` and `.archive/tasks/` are deleted
- [x] **REPO-03**: `research/` is organized between active work and `research/.archive/` (retiring finished `research/dash/layout-editor/` and `research/dash/probes/` → `research/.archive/dash-probes/`), `Cargo.toml` `exclude` is updated for the moved path, and `research/tools/orphans.py` skips `.archive` directories
- [x] **REPO-04**: Allowlisted local clutter (`.superpowers/`, `.playwright-mcp/`, `.DS_Store`, `.venv/`, `__pycache__/`, regenerable `research/dash/host/target/`) is removed without running `git clean -X`, strictly preserving `research/dumps/` (~2.1 GB) and `research/captures/`

### Agent Consolidation & Git Hygiene (`AGNT`)

- [x] **AGNT-01**: Canonical `AGENTS.md` is rebuilt cleanly from tracked `CLAUDE.md` with zero `.Codex`/`Codex Fable` bulk-rename corruption and updated project structure/workflow rules pointing to `.planning/` and `research/.archive/`
- [x] **AGNT-02**: `CLAUDE.md` and `GEMINI.md` act as thin wrappers (`@./AGENTS.md` or verified symlinks) deferring to canonical `AGENTS.md`; `.agents/skills/` (`cleanup`, `use-vagcan`) is canonical with `.claude/skills -> ../.agents/skills`, `.claude/settings.json` (`PostToolUse` `rustfmt --edition 2024`) remains tracked and working, and `.gitignore` matches symlink/file rules cleanly (`!.claude/skills`, `.agents/*`, `!.agents/skills/`)
- [x] **AGNT-03**: `research/tools/skill-commands.py` scans `.agents/skills/*/SKILL.md` with a non-empty match assertion (failing loudly if 0 files match), and tracked `CLAUDE.md`/`.claude/` references across `justfile`, `.github/workflows/ci.yml`, `ram-budget.sh`, `ARCHITECTURE.md`, `docs/`, and `crates/` comments are updated to canonical paths
- [x] **AGNT-04**: Git metadata is cleaned in the main worktree: 3 prunable worktrees are pruned, 42 merged `worktree-agent-*` branches and verified squash-merged PR branches are deleted, the 2 genuinely unmerged branches (`feat/rod-shifted-poc`, `fix/vcds-file-ladder`) are inspected with the owner to decide keep vs archive/delete, and the 2 old stashes (`stash@{0}`, `stash@{1}`) are inspected (`git stash show -p`) and triaged
- [x] **AGNT-05**: Centralized scope boundary & refusal-clutter purge: proprietary vendor data / non-redistribution / out-of-scope reverse-engineering rules live in **one** concise section of canonical `AGENTS.md` (`## Scope & third-party data (MANDATORY)`), and all scattered refusal language, "clean-room interop", "legal / policy" caveats, "not proprietary data", "may not be redistributed", and "no reverse engineering" disclaimers are removed across `crates/**`, `setup.sh`, `.gitignore`, `research/vcds-registry/.gitignore`, `ARCHITECTURE.md`, `research/new-cars/`, and `research/.archive/` (preserving technical facts and passing all CLI/unit tests)

### Lossless `todo/` → GSD Migration (`GSD`)

- [x] **GSD-01**: All ~38–40 owner decisions from `todo/README.md` are migrated verbatim with dates and provenance into `.planning/DECISIONS.md`, and permanent dash invariants from `todo/dash/README.md` are folded into `ARCHITECTURE.md`
- [x] **GSD-02**: All ~25 unverified bench and real-car checkpoints across `todo/` (including `4db21f6`/`f58678c` verification, ESC `713` silence investigation, `adaptations`, freeze frames, `dash/04`, `06`, `15`, `17`, `18`, `19`, `20`, `22`, `23`, and `label-lookup/04` #11) are consolidated into `.planning/HARDWARE-CHECKPOINTS.md`
- [x] **GSD-03**: All unstarted features (`dash/21`, `dash/23`), parked items (`project::covering()`, BLE out of firmware build, `vag-runtime-*`), owner-decision bugs (`measure/01`, `measure/02`, `label-lookup/04`), and deferred `CONCERNS.md` initiatives are captured in `.planning/BACKLOG.md`; negative results ("Do not retry") and command-name history live in `research/.archive/README.md`, and shipped design records move to `research/.archive/`
- [x] **GSD-04**: `todo/` (all 17 files) is deleted completely and zero dead `todo/` or `.archive/` links remain anywhere in `AGENTS.md`, `ARCHITECTURE.md`, `README.md`, `.agents/skills/`, or `docs/`

### Vehicle-Safety Fixes & CI Hygiene (`SAFE`)

- [x] **SAFE-01**: Laptop moving-car check (`crates/cli/vag-cli-diag/src/safety.rs::road_speed_kmh`) reuses `vag_uds_client::guard::road_speed` with exact UDS PDU framing (closing J2 multi-byte `0xF40D` stationary false-positive), verified with unit tests (`&[]`, `&[0x00, 0x0A]`, `&[0]`, `&[30]`) and a 0 B ESP32-C3 static-RAM delta (`just fw-ram`)
- [x] **SAFE-02**: `units --identify <unit>` routes Mode-09 DIDs (`F802`, `F804`, `F80A`) in `crates/cli/vag-cli-diag/src/car.rs` through a second `scan::scan_dids` call sharing `&mut scan::Guard` + `guard.confirm` (preserving `stats.asked == 256` in `tests/e2e/demo/identify.md`), gates the `--while-driving` error hint strictly to `NotStationary::Moving(_)` (closing J3 without breaking pinned CLI/e2e tests), and fixes drifted witness documentation in `scan.rs` and `AGENTS.md`
- [x] **SAFE-03**: `research/measure/roles-sweep` is added to root `Cargo.toml` `[workspace].exclude`, an explicit `just research-check` recipe (`roles-sweep` + `odis-dtc/dump`, never globbing archived/ESP32 crates) is added to `justfile` (`just check` + `just fmt`) and `.github/workflows/ci.yml` (with Linux `libdbus-1-dev libudev-dev pkg-config`)
- [x] **SAFE-04**: High-leverage hygiene quick wins land cleanly: `crates/cli/vag-cli-core/src/datadir.rs::remove_stale_copies` skips live PIDs (with unit test), `just install` enforces `VAGCAN_DASH_WASM_REQUIRED=1` so `dev dash edit` never silently ships with an empty WASM payload, and `research/dash/bench.sh` ends with an interactive reflash prompt for `dash`/`slcan`; full `just check` (all recipes + `research-check` + `fw-ram`) and `skill-commands.py` pass green

### Documentation & Visual Demos (`DOCS`)

- [x] **DOCS-01**: `docs/development.md` documents contributor setup (Rust 2024, `just`, `wasm32-unknown-unknown`, `riscv32imc-unknown-none-elf`, `espflash`, `vhs`, `just check`, `just fw-ram`, `AGENTS.md`/`.agents/` workflow, and external `@opengsd/gsd-core` installation without vendoring)
- [x] **DOCS-02**: `docs/dash/hardware.md` consolidates supported adapters, BOM, 120 Ω terminator removal, OBD-II pinout, SSD1322 `R6→R5` 4SPI mod + GPIO8/20/21 wiring, rev v0.4 BLE caveat, and enclosure/CAD notes
- [x] **DOCS-03**: `docs/media-checklist.md` defines the exact hardware photo, OLED video, and UI screenshot capture list (resolutions, EXIF-stripping, `cwebp`/`ffmpeg` optimization commands, README slot map, and real-car demo swap-in procedure), and curated 256×64 OLED renderer previews are generated via `dashsim --preview` into `docs/assets/oled/`
- [x] **DOCS-04**: Reproducible Charm VHS `.tape` pipeline under `docs/demos/` (`common.tape`, 100% synthetic `car.toml` with gear/speed ramp for `measure` and looping waveforms for `watch`, `run-demos.sh` with PTY readiness + `EXIT` trap + non-`test-root` release build, and 5 tapes: `info`, `units`, `faults`, `watch`, `measure`) renders animated `.webp` demos into `docs/assets/demos/` via `img2webp`, wired to a `just demos` recipe with env override for real-car recordings
- [x] **DOCS-05**: `README.md` is overhauled in the owner's concise, plain style (no `USAGE.md`, no marketing fluff): Hero animated `.webp` demo above the fold, 30-second zero-hardware Quickstart (`vagcan dev sim`), Mermaid architecture diagram, scannable Features tables, OLED preview gallery + real-hardware photo slots, updated dated Roadmap synced with `.planning/`, and clean links to `docs/`

## v2 Requirements

Tracked in `.planning/BACKLOG.md` for future milestones; not in this milestone's roadmap.

### Physical Vehicle Verification & Real Media

- **HW-01**: Execute `.planning/HARDWARE-CHECKPOINTS.md` on reference car (ESC `713` silence investigation, `adaptations`, freeze frames, `dash/17` §4, `dash/19` items 4–6, `dash/20` fault count, `exch=` calibration)
- **HW-02**: Capture real-world hardware photos, OLED videos, and real-car VHS demos per `docs/media-checklist.md` and swap them into `README.md`

### Newer-Car Protocol & Multi-Project Support

- **PROTO-01**: 29-bit CAN IDs and 4-digit VCDS unit numbers across `vag-uds-*`, `vag-dash-*`, and `vag-cli-*`
- **PROTO-02**: Gateway `04A3` fallback and ESP32-C3 TWAI `ListenOnly` CAN FD boot probe
- **PROTO-03**: Automatic ODIS project selection (`project::covering()`) once a second ODIS project is available

### Firmware & Dash v2

- **FW-01**: Migrate `vag-dash-fw` to stable `esp-hal 1.x` / `esp-radio` and replace `ble_task` panic with graceful degradation
- **FW-02**: Implement stopwatch runs persisted in flash (`dash/21`), derived strip wattage (`dash/23`), and screen orientation (`dash/22` `turned`)
- **FW-03**: Split monolithic source files (`dash.rs`, `vag-cli-core/src/dash.rs`, `watch/mod.rs`) and add firmware unit tests; untangle `vag-dash-fw` build-dep on `btleplug`

### Diagnostics & Test Quality

- **DIAG-01**: Resolve owner-decision bugs (`measure/01` pedal at rest, `measure/02` cross-check tracks, `label-lookup/04` VCDS follow-ups + content-hashed `rod-keys.json`)
- **DIAG-02**: Replace 22 machine-dependent `need_rows!()` tests with synthetic in-repo fixtures and evaluate tracking `Cargo.lock`

## Out of Scope

| Feature | Reason |
|---------|--------|
| UDS write services (`0x2E`, `0x14`, `0x34`, `0x36`, `0x37`) | Permanent mandatory read-only safety boundary (`0x10`, `0x19`, `0x22`, `0x3E` allowlist only) |
| Vendoring `@opengsd/gsd-core` inside `.agents/` | Bloats repo with 100+ upstream framework files; documented as external install in `docs/development.md` |
| Deleting `research/dumps/` or `research/captures/` | Preserves ~2.1 GB of irreplaceable VCDS dumps and vehicle CAN/CSV captures |
| Hardcoding real-car DIDs, VINs, or Ross-Tech data in demo fixtures or Rust | Violates mandatory "No car-specific data in code" rule; VHS demos use 100% synthetic profiles |
| Resurrecting `USAGE.md` or auto-committing VHS renders in CI | `USAGE.md` was explicitly retired; CI binary auto-commits bloat git history |
| Blindly deleting orphan `pub` symbols or using `cargo check --all-targets` for dead code | `--all-targets` yields ~140 test-harness false positives; orphan removals stay explicit owner calls in `.planning/BACKLOG.md` |

## Traceability

Which phases cover which requirements. Populated during roadmap creation.

| Requirement | Phase | Status |
|-------------|-------|--------|
| REPO-01 | Phase 1 | Complete |
| REPO-02 | Phase 1 | Complete |
| REPO-03 | Phase 1 | Complete |
| REPO-04 | Phase 1 | Complete |
| AGNT-01 | Phase 2 | Complete |
| AGNT-02 | Phase 2 | Complete |
| AGNT-03 | Phase 2 | Complete |
| AGNT-04 | Phase 2 | Complete |
| AGNT-05 | Phase 2 | Complete |
| GSD-01 | Phase 3 | Complete |
| GSD-02 | Phase 3 | Complete |
| GSD-03 | Phase 3 | Complete |
| GSD-04 | Phase 3 | Complete |
| SAFE-01 | Phase 4 | Complete |
| SAFE-02 | Phase 4 | Complete |
| SAFE-03 | Phase 4 | Complete |
| SAFE-04 | Phase 4 | Complete |
| DOCS-01 | Phase 5 | Complete |
| DOCS-02 | Phase 5 | Complete |
| DOCS-03 | Phase 5 | Complete |
| DOCS-04 | Phase 5 | Complete |
| DOCS-05 | Phase 5 | Complete |

**Coverage:**
- v1 requirements: 22 total
- Mapped to phases: 22
- Unmapped: 0

---
*Requirements defined: 2026-12-04*
*Last updated: 2026-12-04 after roadmap creation*
