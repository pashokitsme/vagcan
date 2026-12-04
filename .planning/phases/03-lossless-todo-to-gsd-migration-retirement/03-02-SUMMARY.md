---
phase: 03-lossless-todo-to-gsd-migration-retirement
plan: 02
subsystem: planning
tags: [gsd, migration, retirement, cleanup-skill, research-links, formatting]

# Dependency graph
requires:
  - phase: 03-lossless-todo-to-gsd-migration-retirement
    plan: 01
    provides: "Lossless extraction of all 17 todo/ files into .planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md, ARCHITECTURE.md, and research/.archive/README.md"
provides:
  - "Complete deletion of all 17 legacy todo/ files via git rm -r todo (D-02)"
  - "AGENTS.md and README.md pointing exclusively to .planning/ and research/.archive/ with zero todo/ or unprefixed root-archive references"
  - ".agents/skills/cleanup/SKILL.md aligned natively to .planning/ and research/.archive/, verified via research/tools/skill-commands.py target/debug/vagcan (D-03)"
  - "All 44 affected research/** files cleaned of todo/ and legacy root-archive references with research/dash/host formatted and research/dash/host/target/ kept absent"
affects:
  - 03-03-crates-comment-link-sweep
  - 04-safety-ci-hygiene
  - 05-docs-overhaul-and-demos

actuals:
  tokens: 81165
  tasks: 3
  commits: 3
plan_head_before: b2debe11eef54989e595226428de4a7ac6ec06aa
plan_head_after: 76e3ab8b37b49421b3af468967d748134d756602

tech-stack:
  added: []
  patterns:
    - "Clean link retirement: delete todo/ only after verifying .planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md exist, then sweep AGENTS.md, README.md, .agents/skills/cleanup/SKILL.md, and research/** with zero double-prefixes"
    - "Targeted formatting in non-workspace host crate: run cargo fmt / cargo fmt -- --check in research/dash/host without building research/dash/host/target/"

key-files:
  created: []
  modified:
    - AGENTS.md
    - README.md
    - .agents/skills/cleanup/SKILL.md
    - research/.archive/car/identifier-map.md
    - research/.archive/car/whole-car-survey.md
    - research/.archive/clb-crack/FINDINGS.md
    - research/.archive/clb-crack/INTEL.md
    - research/.archive/clb-crack/extract_uds.py
    - research/.archive/clb-crack/rod_crack/src/main.rs
    - research/.archive/clb-crack/rod_name_harvest.py
    - research/.archive/clb-crack/rod_struc_decode.py
    - research/.archive/clone-crypto.md
    - research/.archive/labels/codes-dat.md
    - research/.archive/labels/fault-naming-hop.md
    - research/.archive/labels/label-linkage.md
    - research/.archive/labels/mux.md
    - research/.archive/labels/odis-crib.md
    - research/.archive/labels/odis-format.md
    - research/.archive/labels/odis_crib.py
    - research/.archive/labels/rd-rod/alphabet.py
    - research/.archive/labels/rd-rod/codes.py
    - research/.archive/labels/rd-rod/rod.py
    - research/.archive/labels/rd-rod/solve.py
    - research/.archive/labels/rd-rod/unitjoin.py
    - research/.archive/labels/rd-rod/verify.py
    - research/.archive/labels/rod-labels.md
    - research/.archive/labels/scaling-audit.md
    - research/.archive/labels/tttext-codec.md
    - research/.archive/labels/tttext2-sweep/Cargo.toml
    - research/.archive/labels/tttext2-sweep/rodread.py
    - research/.archive/labels/tttext2-sweep/src/main.rs
    - research/.archive/labels/tttext2.md
    - research/.archive/layout-editor/README.md
    - research/.archive/vag-hex-framing.md
    - research/dash/README.md
    - research/dash/can-bring-up.md
    - research/dash/host/Cargo.toml
    - research/dash/host/src/bin/bleuds.rs
    - research/dash/usbflood.py
    - research/new-cars/code.md
    - research/new-cars/labels.md
    - research/new-cars/rod-mask-direct.md
    - research/new-cars/transport.md
    - research/odis-dtc/README.md
    - research/odis-dtc/reference-survey.py
    - research/tools/orphans.py
    - research/vcds-registry/README.md

key-decisions:
  - "Retired all 17 files in todo/ via git rm -r todo and updated AGENTS.md and README.md to point exclusively to .planning/ and research/.archive/ while keeping CLAUDE.md and GEMINI.md symlinks intact"
  - "Updated .agents/skills/cleanup/SKILL.md to route consolidation phases and historical rules natively to .planning/{ROADMAP,STATE,DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md and research/.archive/README.md without losing dated lessons or vehicle-safety red flags"
  - "Cleaned all .archive/research/, legacy .archive/tasks/, ../../.archive/, and todo/ references across all 44 affected research/** files while keeping research/dash/host/target/ absent"

patterns-established:
  - "Zero dead todo/ or unprefixed root-archive references across top-level docs, .agents/ skills, docs/, and research/**"

requirements-completed:
  - GSD-04

coverage:
  - id: T1
    description: "Delete todo/ via git rm -r todo and clean AGENTS.md and README.md"
    requirement: "GSD-04"
    verification:
      - kind: automated
        ref: "Task 1 python3 check (run twice including tracer gate): todo/ absent, 0 todo/ and 0 unprefixed .archive/ hits in AGENTS.md and README.md, canonical .planning/ anchors present, CLAUDE.md and GEMINI.md symlinks valid"
        status: pass
    human_judgment: false
  - id: T2
    description: "Align .agents/skills/cleanup/SKILL.md to .planning/ and research/.archive/ and verify skill-commands.py"
    requirement: "GSD-04"
    verification:
      - kind: automated
        ref: "Task 2 python3 check + research/tools/skill-commands.py target/debug/vagcan: 0 todo/ and 0 unprefixed .archive/ hits, all 5 canonical anchors present, all 15 skill CLI invocations passed exit 0"
        status: pass
    human_judgment: false
  - id: T3
    description: "Clean all todo/ and legacy root-archive references across 44 research/** files and format research/dash/host"
    requirement: "GSD-04"
    verification:
      - kind: automated
        ref: "Task 3 python3 check + py_compile + cargo fmt -- --check in research/dash/host: 0 todo/, 0 unprefixed .archive/, 0 relative ../.archive/, 0 research/research/.archive/ hits across research/**; research/dash/host formatted cleanly; research/dash/host/target/ absent"
        status: pass
    human_judgment: false

duration: 7min
completed: 2026-12-04
status: complete
---

# Phase 3 Plan 02: Retire `todo/` and Clean Docs, Skills, and `research/**` References Summary

**Deleted all 17 legacy `todo/` files (`git rm -r todo`), aligned `AGENTS.md`, `README.md`, and `.agents/skills/cleanup/SKILL.md` natively to `.planning/` and `research/.archive/` (verified against `target/debug/vagcan`), and eliminated every `todo/` and unprefixed root-archive reference across all 44 affected `research/**` files**

## Performance

- **Duration:** 7 min
- **Started:** 2026-12-04T17:14:24Z
- **Completed:** 2026-12-04T17:20:55Z
- **Tasks:** 3
- **Files modified:** 47 modified + 17 deleted (`todo/*`)

## Accomplishments

- Verified `.planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md` existed from Plan 03-01, deleted all 17 files in `todo/` via `git rm -r todo`, and cleaned `AGENTS.md` and `README.md` so all planning and archive pointers resolve cleanly to `.planning/` and `research/.archive/` while keeping `CLAUDE.md` and `GEMINI.md` symlinks intact and preserving centralized `AGNT-05` scope rules (Task 1 tracer).
- Updated `.agents/skills/cleanup/SKILL.md` to route Phase 1 status checks, Phase 2 ownership routing, Phase 4 `mwb.rs` pointer, historical rules (2026-09-10 through 2026-09-30), and cleanup deliverables natively to `.planning/` and `research/.archive/README.md`, preserving every dated rule and vehicle-safety red flag; confirmed `python3 research/tools/skill-commands.py target/debug/vagcan` exits 0 across all 15 commands (Task 2).
- Rewrote every `.archive/research/` prefix to `research/.archive/` across 38 research files, updated all legacy `.archive/tasks/` / `../../.archive/` / `.archive/README.md` references in `research/dash/README.md`, `research/new-cars/code.md`, `research/odis-dtc/README.md`, `research/odis-dtc/reference-survey.py`, and `research/vcds-registry/README.md`, and replaced all 14 `todo/` references across 9 research files with canonical `ARCHITECTURE.md` and `.planning/` pointers; verified all edited Python scripts compile cleanly and formatted `research/dash/host` cleanly without recreating `research/dash/host/target/` (Task 3).

## Task Commits

1. **Task 1: Delete `todo/` (`git rm -r todo`) and clean `AGENTS.md` and `README.md`** — `e6784481` (`docs(03-02): retire todo/ directory and update AGENTS.md and README.md`)
2. **Task 2: Align `.agents/skills/cleanup/SKILL.md` to `.planning/` and `research/.archive/` and verify `skill-commands.py`** — `bb316ef1` (`docs(03-02): align cleanup skill to .planning/ and research/.archive/`)
3. **Task 3: Clean all `todo/` and legacy root-archive references across `research/**`** — `76e3ab8b` (`docs(03-02): clean todo/ and legacy root-archive references across research/**`)

## Files Created/Modified

- **Deleted (intentional per D-02):** all 17 files under `todo/` (`todo/README.md`, `todo/dash/README.md`, `todo/dash/{04,06,13,14,15,17,18,19,20,21,22,23}*.md`, `todo/label-lookup/04-vcds-follow-ups.md`, `todo/measure/{01,02}*.md`).
- `AGENTS.md` — Removed legacy `todo/` migration notes and bare `.archive/` tree entries; listed canonical `.planning/` ledgers and `research/.archive/`.
- `README.md` — Pointed Roadmap Details link to `.planning/ROADMAP.md`.
- `.agents/skills/cleanup/SKILL.md` — Updated all 10 `todo/` references and 1 bare root-archive reference to native `.planning/` and `research/.archive/` paths; verified via `skill-commands.py`.
- `research/**` (44 files) — Cleaned all `.archive/research/`, legacy `.archive/tasks/`, `../../.archive/`, `.archive/README.md`, and `todo/` links across `research/.archive/**`, `research/dash/**`, `research/new-cars/**`, `research/odis-dtc/**`, `research/tools/orphans.py`, and `research/vcds-registry/README.md`; formatted `research/dash/host/src/bin/bleuds.rs`.

## Decisions Made

- Kept `AGENTS.md` Start-here docs pointing directly to `.planning/{ROADMAP,DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md` and wrote `research/.archive/` explicitly in the repository tree so zero bare `.archive/` tokens remain.
- Preserved every dated consolidation lesson and vehicle-safety red flag in `.agents/skills/cleanup/SKILL.md` while rewording historical status-drift examples to remove dead `todo/` links (T-03-04).
- Formatted `research/dash/host` using `cargo fmt` / `cargo fmt -- --check` only, avoiding `just host-check` so `research/dash/host/target/` remains absent (T-03-05).

## Deviations from Plan

None - plan executed exactly as written.

## Issues Encountered

None.

## User Setup Required

None - no external service configuration required.

## Known Stubs

None.

## Next Phase Readiness

- `todo/` is completely retired from git and disk, and zero `todo/` or unprefixed root-archive references remain across `AGENTS.md`, `ARCHITECTURE.md`, `README.md`, `.agents/`, `docs/`, and `research/**`.
- Ready for Plan `03-03` to sweep the remaining `todo/` and legacy archive references in `crates/**` Rust comments to finish `GSD-04` repository-wide.

---
*Phase: 03-lossless-todo-to-gsd-migration-retirement*
*Completed: 2026-12-04*

## Self-Check: PASSED
