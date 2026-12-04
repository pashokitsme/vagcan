---
gsd_state_version: "1.0"
milestone: v0.4
current_phase: 5
current_phase_name: Documentation Overhaul & Visual Demo Pipeline
status: complete
stopped_at: Completed 05-03-PLAN.md
last_updated: "2026-12-04T19:49:00.000Z"
last_activity: 2026-12-04
last_activity_desc: Completed Plan 05-03 (DOCS-05; README.md overhauled with visuals, quickstart, Mermaid, OLED gallery, media slots, synced Roadmap; AGENTS.md & media-checklist aligned; full just check + skill-commands.py green)
state_head: f9f6a4b25f0669137a6a2875d4ddc7fac1d61f1b
progress:
  total_phases: 5
  completed_phases: 5
  total_plans: 13
  completed_plans: 13
---

# Project State

## Project Reference

See: .planning/PROJECT.md (updated 2026-12-04)

**Core value:** Safe, read-only, data-driven VAG diagnostics and live telemetry that works on any VAG vehicle from user-supplied diagnostic data — never hardcoding car-specific data and never exposing write services.
**Current focus:** Phase 5 — Documentation Overhaul & Visual Demo Pipeline (Complete — all 13 plans finished)

## Current Position

Phase: 5 of 5 (Documentation Overhaul & Visual Demo Pipeline)
Plan: 3 of 3 complete in current phase
Status: Complete — Phase 5 complete (`README.md` overhauled, links/AGNT-05 audited, full `just check` + `skill-commands.py` green)
Last activity: 2026-12-04 — Completed Plan 05-03 (DOCS-05; README.md overhaul, AGENTS.md/media-checklist alignment, full verification green)

Progress: [██████████] 100%

## Performance Metrics

**Velocity:**
- Total plans completed: 13
- Average duration: 8.8 min
- Total execution time: 1.9 hours

**By Phase:**

| Phase | Plans | Total | Avg/Plan |
|-------|-------|-------|----------|
| 01 | 2/2 | 6 min | 3 min |
| 02 | 3/3 | 21 min | 7 min |
| 03 | 3/3 | 24 min | 8.0 min |
| 04 | 2/2 | 25 min | 12.5 min |
| 05 | 3/3 | 39 min | 13.0 min |

**Recent Trend:**
- Last 5 plans: 11min, 14min, 3min, 19min, 17min
- Trend: steady

*Updated after each plan completion*
**Per-Plan Metrics:**

| Plan | Duration | Tasks | Files |
|------|----------|-------|-------|
| Phase 01 P01 | 3min | 3 tasks | 146 files |
| Phase 01 P02 | 3min | 3 tasks | 14 files |
| Phase 02 P01 | 8min | 3 tasks | 50 files |
| Phase 02 P02 | 11min | 3 tasks | 36 files |
| Phase 02 P03 | 2min | 3 tasks | 1 files |
| Phase 03 P01 | 8min | 3 tasks | 5 files |
| Phase 03 P02 | 7min | 3 tasks | 64 files |
| Phase 03 P03 | 9min | 3 tasks | 80 files |
| Phase 04 P01 | 11min | 3 tasks | 6 files |
| Phase 04 P02 | 14min | 3 tasks | 8 files |
| Phase 05 P01 | 3min | 3 tasks | 9 files |
| Phase 05 P02 | 19min | 3 tasks | 15 files |
| Phase 05 P03 | 17min | 3 tasks | 3 files |

## Accumulated Context

### Decisions

Decisions are logged in PROJECT.md Key Decisions table and `.planning/DECISIONS.md`.
Recent decisions affecting current work:

- [Init]: Eliminate root `.archive/` by moving `.archive/research/` → `research/.archive/` and deleting retired `.archive/specs/` + `.archive/tasks/`; update `.gitignore` before any move.
- [Init]: Consolidate on canonical `AGENTS.md` + `.agents/skills/` with thin `CLAUDE.md`/`GEMINI.md` wrappers; document `@opengsd/gsd-core` externally in `docs/development.md` (never vendored).
- [Init]: Migrate all 17 `todo/` files losslessly into `.planning/` (`DECISIONS.md`, `HARDWARE-CHECKPOINTS.md`, `BACKLOG.md`) and `research/.archive/`, then delete `todo/`.
- [Init]: Close laptop `safety::road_speed_kmh` (J2) and `units --identify` Mode-09 guard gaps with 0 B ESP32-C3 static-RAM delta, and add `just research-check` to CI.
- [Init]: Record reproducible Charm VHS `.tape` → animated `.webp` demos on synthetic `vag-uds-sim` fixtures with env override for real-car swap-in.
- [Phase 01]: Protected research/.archive/clb-crack/* in .gitignore before consolidating .archive/research/ and deleting retired specs/, tasks/, and .venv/
- [Phase 01]: Archived research/dash/{layout-editor,probes} into research/.archive/, updated Cargo.toml and orphans.py, and removed ~2.3 GB of allowlisted local clutter by explicit paths
- [Phase 02]: Rebuilt canonical AGENTS.md from tracked CLAUDE.md with centralized Scope & third-party data section; symlinked CLAUDE.md, GEMINI.md, and .claude/skills -> ../.agents/skills
- [Phase 02]: Purged scattered policy/redistribution/interop disclaimers across 36 files (AGNT-05) while keeping centralized scope rule exclusively in AGENTS.md; logged pre-existing levels.rs:527 failure to deferred-items.md
- [Phase 02]: Pruned 3 dead worktrees, cherry-picked 2e50a331 (§6c) onto master with updated research/.archive/ path, deleted 63 stale local branches leaving only master, and dropped both obsolete stashes
- [Phase 03]: Extracted all 40 verbatim owner decisions + 14 task-embedded decisions into .planning/DECISIONS.md, folded permanent dash invariants into ARCHITECTURE.md, consolidated 36 hardware checkpoints into .planning/HARDWARE-CHECKPOINTS.md, captured backlog into .planning/BACKLOG.md, and merged negative results + command history into research/.archive/README.md (leaving todo/ intact for Plan 03-02)
- [Phase 03]: Retired all 17 todo/ files via git rm -r todo and aligned AGENTS.md, README.md, .agents/skills/cleanup/SKILL.md, and all 44 research/** files to .planning/ and research/.archive/ while keeping research/dash/host/target/ absent
- [Phase 03]: Cleaned all 192 todo/ and legacy root-archive comment references across 80 Rust files in crates/** strictly via comment-only edits and passed full repo-wide zero-hit, D-04, rustfmt, no_std, fw-check, unit test, e2e, and skill-commands.py verification
- [Phase 04]: Unified laptop `safety::road_speed_kmh` with `vag_uds_client::guard::road_speed` (exact 4-byte PDU framing, 0 B ESP32-C3 static-RAM delta), routed `units --identify` Mode-09 DIDs (`F802`/`F804`/`F80A`) through a second `scan::scan_dids` sharing `&mut guard` + `guard.confirm` while keeping `stats.asked == 256`, gated `--while-driving` hint strictly to `NotStationary::Moving(_)`, aligned witness docs in `scan.rs` and `AGENTS.md`, and repaired `tests/levels.rs:527`
- [Phase 04]: Excluded `research/measure/roles-sweep` in root `Cargo.toml`, wired explicit `just research-check` (`roles-sweep` + `odis-dtc/dump`) into `just fmt`, `just check`, and `.github/workflows/ci.yml` (`research` job), enforced `VAGCAN_DASH_WASM_REQUIRED=1` in `just install`, added `libc::kill(pid, 0)` live-PID skipping in `datadir::remove_stale_copies`, added TTY-guarded `[d]ash / [s]lcan / [N]o` reflash prompt in `research/dash/bench.sh`, and verified all 10 `just check` recipes (0 B `fw-ram` delta) + `skill-commands.py` 100% green
- [Phase 05]: Rendered 6 curated 1032x264 OLED previews via `just dashsim --preview` into `docs/assets/oled/` and authored `docs/media-checklist.md`, `docs/development.md` (with external `npx -y @opengsd/gsd-core@latest` install), and `docs/dash/hardware.md` (DOCS-01, DOCS-02, DOCS-03)
- [Phase 05]: Installed Charm VHS 0.12.1 (`ttyd 1.7.7`), built 100% synthetic `docs/demos/` pipeline (`car.toml`, schema v6 `mkfixture.py`, `common.tape`, 5 tapes, `run-demos.sh` using VHS composited MP4 -> `ffmpeg` -> `img2webp -q 75 -m 4`), wired local-only `just demos`, and rendered all 5 verified animated `.webp` demos into `docs/assets/demos/` (1.91 MB total; DOCS-04)
- [Phase 05]: Overhauled `README.md` with hero `watch.webp`, 30s `vagcan dev sim` quickstart, Mermaid `flowchart LR` architecture overview, inline + `<details>` CLI demos, 6-image OLED gallery, 5 `MEDIA SLOT` anchors, dated `2026-12-04` Roadmap, and full `docs/` links; aligned `AGENTS.md` and `docs/media-checklist.md`; verified 0 broken links/policy/VIN leaks and all 10 `just check` recipes + `skill-commands.py` 100% green (DOCS-05)

### Pending Todos

None yet.

### Blockers/Concerns

None.

## Deferred Items

Items acknowledged and deferred at milestone close, most recent first:

| Category | Item | Status | Deferred At | Milestone |
|----------|------|--------|-------------|-----------|
| *(none)* | | | | |

## Session Continuity

Last session: 2026-12-04T19:49:00.000Z
Stopped at: Completed 05-03-PLAN.md
Resume file: None
