# Roadmap: vagcan

## Overview

This milestone consolidates the `vagcan` repository around a clean archive layout, a single multi-runtime agent configuration, GSD as the sole planning store, hardened vehicle-safety and CI boundaries, and welcoming documentation backed by reproducible terminal demos. The five phases execute in strict dependency order so `.gitignore` protects proprietary files before archive moves, canonical paths and GSD tracking exist before code edits, and CLI output plus `just` recipes stabilize before recording VHS demos and rewriting `README.md`.

## Phases

**Phase Numbering:**
- Integer phases (1, 2, 3): Planned milestone work
- Decimal phases (2.1, 2.2): Urgent insertions (marked with INSERTED)

Decimal phases appear between their surrounding integers in numeric order.

- [x] **Phase 1: Repository Archive & Selective Clutter Cleanup** - Protect ignored Ross-Tech files, move archived research into `research/.archive/`, retire root `.archive/`, and strip allowlisted local clutter
- [x] **Phase 2: Multi-Runtime Agent Consolidation & Git Hygiene** - Establish canonical `AGENTS.md` + `.agents/skills/` with thin wrappers, align repo references and `skill-commands.py`, and prune stale git metadata safely
- [x] **Phase 3: Lossless `todo/` to GSD Migration & Retirement** - Migrate all 17 `todo/` files into `.planning/`, `ARCHITECTURE.md`, and `research/.archive/`, then delete `todo/` with zero broken links
- [x] **Phase 4: Vehicle-Safety Fixes & CI Hygiene** - Close the `road_speed_kmh` multi-byte and `units --identify` Mode-09 safety gaps, wire excluded research crates into `just research-check` and CI, and land high-leverage hygiene fixes
- [x] **Phase 5: Documentation Overhaul & Visual Demo Pipeline** - Author contributor/hardware/media docs, generate `dashsim --preview` OLED visuals and Charm VHS animated `.webp` demos on synthetic fixtures, and overhaul `README.md`

## Phase Details

### Phase 1: Repository Archive & Selective Clutter Cleanup
**Goal**: Root `.archive/` is eliminated with archived research safely consolidated under `research/.archive/`, and allowlisted local clutter is removed without exposing proprietary Ross-Tech files or touching preserved research dumps and captures.
**Depends on**: Nothing (first phase)
**Requirements**: REPO-01, REPO-02, REPO-03, REPO-04
**Success Criteria** (what must be TRUE):
  1. `git check-ignore -v` confirms `research/.archive/clb-crack/{bin/,ref/,samples/,decoded_*.txt}` are ignored before and after the move, and `git status` shows zero untracked or staged Ross-Tech binary files.
  2. Root `.archive/` no longer exists, tracked research history survives under `research/.archive/` (with committed XML artifacts removed from `research/.archive/README.md`), and retired `.archive/specs/` and `.archive/tasks/` are deleted.
  3. Finished `research/dash/layout-editor/` and `research/dash/probes/` live under `research/.archive/` (as `dash-probes/`), root `Cargo.toml` `[workspace].exclude` is updated for the moved path, and `research/tools/orphans.py` skips `.archive` directories.
  4. Allowlisted local clutter (`.superpowers/`, `.playwright-mcp/`, `.DS_Store`, `.venv/`, `__pycache__/`, `research/dash/host/target/`) is removed without running `git clean -X`, while `research/dumps/` and `research/captures/` remain intact on disk.
**Plans**: 2/2 plans executed

Plans:
- [x] 01-01-PLAN.md — Protect `research/.archive/clb-crack/*` in `.gitignore`, migrate `.archive/research/` and cleaned `README.md` into `research/.archive/`, and delete retired `.archive/{specs,tasks}` and `.venv/`
- [x] 01-02-PLAN.md — Retire `research/dash/{layout-editor,probes}` into `research/.archive/`, update `Cargo.toml` and `research/tools/orphans.py`, and remove allowlisted local clutter while preserving dumps/captures

### Phase 2: Multi-Runtime Agent Consolidation & Git Hygiene
**Goal**: `AGENTS.md` and `.agents/skills/` serve as the single uncorrupted agent configuration across runtimes, tracked references and skill verification align to them, and stale git metadata is cleaned in the main worktree without losing unmerged work.
**Depends on**: Phase 1
**Requirements**: AGNT-01, AGNT-02, AGNT-03, AGNT-04, AGNT-05
**Success Criteria** (what must be TRUE):
  1. Canonical `AGENTS.md` is rebuilt cleanly from tracked `CLAUDE.md` with zero `.Codex` or `Codex Fable` bulk-rename artifacts, accurate repository/workflow rules pointing to `.planning/` and `research/.archive/`, and a single centralized `## Scope & third-party data (MANDATORY)` rule.
  2. `CLAUDE.md` and `GEMINI.md` defer to `AGENTS.md` as thin wrappers or verified symlinks, `.claude/skills` resolves to `.agents/skills/`, `.claude/settings.json` remains tracked with its `rustfmt --edition 2024` hook working, and `.gitignore` cleanly enforces `!.claude/skills`, `.agents/*`, and `!.agents/skills/`.
  3. `python3 research/tools/skill-commands.py` scans `.agents/skills/*/SKILL.md` with a non-empty match assertion (failing loudly if 0 files match) and passes against `vagcan`, and stale `CLAUDE.md`/`.claude/` references across `justfile`, CI, `ram-budget.sh`, `ARCHITECTURE.md`, `docs/`, and `crates/` comments are updated.
  4. `git worktree list` reports zero prunable worktrees, the 42 merged `worktree-agent-*` branches and verified squash-merged PR branches are deleted, and both unmerged branches (`feat/rod-shifted-poc`, `fix/vcds-file-ladder`) and old stashes (`stash@{0}`, `stash@{1}`) have explicit owner-verified dispositions.
  5. Scattered refusal language, "clean-room interop", "legal / policy" caveats, "no proprietary data" fixture notes, and "may not be redistributed" / "no reverse engineering" disclaimers are removed across `crates/**`, `setup.sh`, `.gitignore`, `ARCHITECTURE.md`, `research/new-cars/`, and `research/.archive/`, with all tests passing and scope boundaries centralized exclusively in `AGENTS.md`.
**Plans**: 3/3 plans executed

Plans:
- [x] 02-01-PLAN.md — Rebuild canonical `AGENTS.md` and `.agents/skills/` with `CLAUDE.md`/`GEMINI.md`/`.claude/skills` symlinks, `.gitignore` rules, `skill-commands.py` assertion, and tracked reference alignment
- [x] 02-02-PLAN.md — Purge scattered refusal, interop, legal/policy, proprietary-fixture, and redistribution disclaimers repo-wide (`AGNT-05`) while keeping centralized policy in `AGENTS.md` and all tests passing
- [x] 02-03-PLAN.md — Prune 3 prunable worktrees, cherry-pick `2e50a331` (`fix/vcds-file-ladder`) onto `master`, delete all 63 stale local branches leaving only `master`, and drop obsolete stashes

### Phase 3: Lossless `todo/` to GSD Migration & Retirement
**Goal**: Every owner decision, unverified hardware checkpoint, open task, and historical design record from `todo/` resides in its canonical `.planning/`, `ARCHITECTURE.md`, or `research/.archive/` destination, and `todo/` is completely deleted with zero dead links.
**Depends on**: Phase 2
**Requirements**: GSD-01, GSD-02, GSD-03, GSD-04
**Success Criteria** (what must be TRUE):
  1. `.planning/DECISIONS.md` preserves all ~38–40 dated owner decisions from `todo/README.md` verbatim with provenance, and permanent dash invariants from `todo/dash/README.md` are folded into `ARCHITECTURE.md`.
  2. `.planning/HARDWARE-CHECKPOINTS.md` consolidates all ~25 unverified bench and real-car checkpoints (including `4db21f6`/`f58678c` verification, ESC `713` silence investigation, `adaptations`, freeze frames, `dash/04`–`23`, and `label-lookup/04` #11).
  3. `.planning/BACKLOG.md` captures all unstarted features (`dash/21`, `dash/23`), parked items (`project::covering()`, BLE out of firmware build, `vag-runtime-*`), owner-decision bugs (`measure/01`, `measure/02`, `label-lookup/04`), and deferred `CONCERNS.md` initiatives, while negative results, command-name history, and shipped design records reside in `research/.archive/`.
  4. `todo/` (all 17 files) is deleted completely and a repository-wide grep finds zero dead `todo/` or root `.archive/` links in `AGENTS.md`, `ARCHITECTURE.md`, `README.md`, `.agents/skills/`, or `docs/`.
**Plans**: 3/3 plans executed

Plans:
- [x] 03-01-PLAN.md — Losslessly extract owner decisions, permanent dash invariants, hardware checkpoints, backlog, and negative results/command history from all 17 `todo/` files into `.planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md`, `ARCHITECTURE.md`, and `research/.archive/README.md`
- [x] 03-02-PLAN.md — Delete all 17 `todo/` files (`git rm -r todo`), update `AGENTS.md`, `README.md`, and `.agents/skills/cleanup/SKILL.md` (with `skill-commands.py` check), and clean all `todo/` and root-archive links across `research/**`
- [x] 03-03-PLAN.md — Clean all `todo/` and root-archive comment references across all 80 affected Rust files in `crates/**` and pass full repository-wide link, D-04, formatting, `no_std`, test, and `skill-commands.py` verification

### Phase 4: Vehicle-Safety Fixes & CI Hygiene
**Goal**: Both laptop vehicle-safety boundary leaks are closed without regressing firmware static RAM or pinned CLI contracts, active excluded host research crates are gated in `just` and CI, and the full verification suite passes green.
**Depends on**: Phase 3
**Requirements**: SAFE-01, SAFE-02, SAFE-03, SAFE-04
**Success Criteria** (what must be TRUE):
  1. Laptop moving-car detection (`safety::road_speed_kmh`) reuses `vag_uds_client::guard::road_speed` with exact UDS PDU framing — passing unit tests for `&[]`, `&[0x00, 0x0A]`, `&[0]`, and `&[30]` — with a verified 0 B ESP32-C3 static-RAM delta via `just fw-ram`.
  2. `units --identify <unit>` routes Mode-09 DIDs (`F802`, `F804`, `F80A`) through a second `scan::scan_dids` sharing `&mut scan::Guard` + `guard.confirm` while preserving `stats.asked == 256` in `tests/e2e/demo/identify.md`, gates the `--while-driving` error hint strictly to `NotStationary::Moving(_)`, and fixes drifted witness documentation in `scan.rs` and `AGENTS.md`.
  3. `research/measure/roles-sweep` is excluded in root `Cargo.toml`, and `just research-check` checks `roles-sweep` and `odis-dtc/dump` (without globbing archived or ESP32 crates) in both `just check`/`just fmt` and `.github/workflows/ci.yml` with Linux `libdbus-1-dev libudev-dev pkg-config`.
  4. `datadir::remove_stale_copies` skips live PIDs (covered by a unit test), `just install` enforces `VAGCAN_DASH_WASM_REQUIRED=1`, `research/dash/bench.sh` ends with an interactive reflash prompt for `dash`/`slcan`, and full `just check` (including `research-check` and `fw-ram`) plus `skill-commands.py` pass green.
**Plans**: 2/2 plans executed

Plans:
- [x] 04-01-PLAN.md — Unify laptop `safety::road_speed_kmh` with `guard::road_speed` (0 B firmware RAM delta), guard `units --identify` Mode-09 DIDs (`F802`/`F804`/`F80A`) + `--while-driving` hint gating + witness docs, and fix `tests/levels.rs:527`
- [x] 04-02-PLAN.md — Exclude `roles-sweep` and wire `just research-check` into `just fmt`/`just check`/CI, add `datadir::remove_stale_copies` live-PID check, enforce `VAGCAN_DASH_WASM_REQUIRED=1` in `just install`, add `bench.sh` reflash prompt, and verify full `just check` + `fw-ram` + `skill-commands.py`

### Phase 5: Documentation Overhaul & Visual Demo Pipeline
**Goal**: Contributors and owners have concise, accurate setup and hardware documentation, reproducible animated terminal demos and OLED previews generated from synthetic fixtures, and an overhauled `README.md` ready for real-car media swap-ins.
**Depends on**: Phase 4
**Requirements**: DOCS-01, DOCS-02, DOCS-03, DOCS-04, DOCS-05
**Success Criteria** (what must be TRUE):
  1. `docs/development.md` gives contributors complete setup instructions (Rust 2024, `just`, `wasm32-unknown-unknown`, `riscv32imc-unknown-none-elf`, `espflash`, `vhs`, `just check`, `just fw-ram`, `AGENTS.md`/`.agents/` workflow, and external `@opengsd/gsd-core` installation without vendoring).
  2. `docs/dash/hardware.md` consolidates supported CAN adapters, BOM, 120 Ω terminator removal, OBD-II pinout, SSD1322 `R6→R5` 4SPI mod and GPIO8/20/21 wiring, rev v0.4 BLE caveat, and enclosure/CAD pointers into a single reference.
  3. `docs/media-checklist.md` defines the complete hardware photo, OLED video, and browser-editor screenshot capture checklist (resolutions, EXIF-stripping, `cwebp`/`ffmpeg` commands, README slot map, and real-car swap-in workflow), and curated 256×64 OLED previews from `dashsim --preview` exist in `docs/assets/oled/`.
  4. Running `just demos` executes the `docs/demos/` Charm VHS + `vag-uds-sim` pipeline against a 100% synthetic `car.toml` (with `EXIT` trap cleanup, non-`test-root` release binary, and zero real VIN or Ross-Tech data) to render animated `.webp` demos (`info`, `units`, `faults`, `watch`, `measure`) into `docs/assets/demos/` via `img2webp`, supporting an env override for real-car recordings.
  5. `README.md` is overhauled in the owner's concise, plain style (no `USAGE.md`) featuring an above-the-fold animated `.webp` hero demo, a 30-second zero-hardware `vagcan dev sim` quickstart, a Mermaid architecture diagram, scannable Features tables, OLED preview gallery and hardware photo slots, an updated dated Roadmap synced with `.planning/`, and working links to `docs/`.
**Plans**: 3/3 plans executed

Plans:
- [x] 05-01-PLAN.md — Generate curated 4× OLED previews via `dashsim --preview` into `docs/assets/oled/` and author `docs/media-checklist.md`, `docs/development.md` (with external `@opengsd/gsd-core` setup), and `docs/dash/hardware.md`
- [x] 05-02-PLAN.md — Install Charm VHS (`brew install vhs`), build the 100% synthetic `docs/demos/` pipeline (`car.toml`, `mkfixture.py`, `common.tape`, 5 tapes, `run-demos.sh`) + local-only `just demos`, and render all 5 animated `.webp` demos into `docs/assets/demos/`
- [x] 05-03-PLAN.md — Overhaul `README.md` (hero `watch.webp`, 30s `vagcan dev sim` quickstart, Mermaid diagram, Features demos, OLED gallery + media slots, dated Roadmap synced `2026-12-04`, `docs/` links), audit all links/images/AGNT-05 boundaries, and pass `just check` + `skill-commands.py`

## Progress

**Execution Order:**
Phases execute in numeric order: 1 → 2 → 3 → 4 → 5

| Phase | Plans Complete | Status | Completed |
|-------|----------------|--------|-----------|
| 1. Repository Archive & Selective Clutter Cleanup | 2/2 | Complete | 2026-12-04 |
| 2. Multi-Runtime Agent Consolidation & Git Hygiene | 3/3 | Complete | 2026-12-04 |
| 3. Lossless `todo/` to GSD Migration & Retirement | 3/3 | Complete | 2026-12-04 |
| 4. Vehicle-Safety Fixes & CI Hygiene | 2/2 | Complete | 2026-12-04 |
| 5. Documentation Overhaul & Visual Demo Pipeline | 3/3 | Complete | 2026-12-04 |
