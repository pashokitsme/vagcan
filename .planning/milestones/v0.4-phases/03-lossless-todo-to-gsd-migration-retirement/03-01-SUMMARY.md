---
phase: 03-lossless-todo-to-gsd-migration-retirement
plan: 01
subsystem: planning
tags: [gsd, migration, decisions, hardware-checkpoints, backlog, architecture, archive]

# Dependency graph
requires:
  - phase: 02-multi-runtime-agent-consolidation-git-hygiene
    provides: "Canonical AGENTS.md, centralized scope boundary (AGNT-05), and clean main worktree"
provides:
  - ".planning/DECISIONS.md preserving all 40 dated owner decisions from todo/README.md verbatim plus 14 dated decisions from todo/dash/*"
  - "ARCHITECTURE.md incorporating all five permanent dash invariants from todo/dash/README.md and enduring architectural invariants from todo/dash/*, with zero todo/ or unprefixed root-archive links"
  - ".planning/HARDWARE-CHECKPOINTS.md consolidating the hardware baseline and 36 unverified bench and reference-car checkpoints across all 17 todo/ files"
  - ".planning/BACKLOG.md capturing all unstarted dash features (dash/21, dash/23, dash/22, dash/13), owner-decision bugs (measure/01, measure/02, label-lookup/04), parked designs, and deferred CONCERNS.md initiatives"
  - "research/.archive/README.md updated with merged negative results ('Do not retry'), historical command-name mapping table, and canonical .planning/ links"
affects:
  - 03-02-todo-deletion-and-doc-link-sweep
  - 03-03-crates-comment-link-sweep
  - 04-safety-ci-hygiene
  - 05-docs-overhaul-and-demos

actuals:
  tokens: 17532
  tasks: 3
  commits: 3
plan_head_before: c6788c0356860c1ad36ca0f29ea9bfdf675d44ec
plan_head_after: 8b12e6ea72c413c187506f87e6920fe5aa986d32

tech-stack:
  added: []
  patterns:
    - "Lossless extraction before deletion: extract all live knowledge from all 17 todo/ files into canonical .planning/ ledgers, ARCHITECTURE.md, and research/.archive/README.md while leaving todo/ untouched for Plan 03-02"
    - "No bulk copy of shipped todo/dash/* spec prose into research/.archive/ (D-01); git history preserves original task prose while canonical destinations hold active invariants and open checkpoints"

key-files:
  created:
    - .planning/DECISIONS.md
    - .planning/HARDWARE-CHECKPOINTS.md
    - .planning/BACKLOG.md
  modified:
    - ARCHITECTURE.md
    - research/.archive/README.md

key-decisions:
  - "Extracted all 40 verbatim owner decision rows from todo/README.md plus 14 embedded dated decisions from todo/dash/* into .planning/DECISIONS.md with active/superseded status and provenance"
  - "Folded the five permanent dash rules from todo/dash/README.md and enduring architectural invariants from todo/dash/{04,14,18,19,20,21,22} directly into ARCHITECTURE.md ## The dash while keeping the repository layout and links strictly on research/.archive/ and .planning/"
  - "Consolidated 36 bench and vehicle checkpoints into .planning/HARDWARE-CHECKPOINTS.md and structured .planning/BACKLOG.md to cross-reference Phase 4 SAFE-01..04 items alongside v2 backlog items"
  - "Merged all missing negative results and the older-command mapping table into research/.archive/README.md without duplicating existing HEX-clone or RM.rod entries and without copying shipped todo/dash/* files (D-01)"

patterns-established:
  - "Canonical planning split: .planning/DECISIONS.md (owner rulings), .planning/HARDWARE-CHECKPOINTS.md (bench/car verification), .planning/BACKLOG.md (unstarted/parked/deferred work), ARCHITECTURE.md (permanent invariants), research/.archive/README.md (negative results and command history)"

requirements-completed:
  - GSD-01
  - GSD-02
  - GSD-03

coverage:
  - id: T1
    description: "Verbatim owner decisions in .planning/DECISIONS.md and permanent dash invariants + link cleanup in ARCHITECTURE.md"
    requirement: "GSD-01"
    verification:
      - kind: automated
        ref: "Task 1 python3 check: all 13 decision anchors in .planning/DECISIONS.md (54 total table rows), all 6 invariant/link anchors in ARCHITECTURE.md, 0 todo/ refs, 0 unprefixed .archive/ refs, 0 D-04 violations"
        status: pass
    human_judgment: false
  - id: T2
    description: "Consolidated hardware checkpoints in .planning/HARDWARE-CHECKPOINTS.md and unstarted/parked/deferred backlog in .planning/BACKLOG.md"
    requirement: "GSD-02"
    verification:
      - kind: automated
        ref: "Task 2 python3 check: 36 checkboxes (>=25) and all 23 checkpoint anchors in .planning/HARDWARE-CHECKPOINTS.md, all 17 backlog anchors in .planning/BACKLOG.md, 0 D-04 violations"
        status: pass
    human_judgment: false
  - id: T3
    description: "Merged negative results and command-name history in research/.archive/README.md with zero stale links and D-01/D-04 compliance"
    requirement: "GSD-03"
    verification:
      - kind: automated
        ref: "Task 3 python3 check: 0 todo/ refs, 0 unprefixed .archive/ refs, all 10 negative-result/command-history anchors present, 0 D-04 violations, all 17 todo/ files untouched"
        status: pass
    human_judgment: false

duration: 8min
completed: 2026-12-04
status: complete
---

# Phase 3 Plan 01: Lossless `todo/` Knowledge Extraction Summary

**Extracted all dated owner decisions, permanent dash invariants, 36 hardware checkpoints, unstarted/parked/deferred backlog items, negative results, and command-name history from all 17 `todo/` files into `.planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md`, `ARCHITECTURE.md`, and `research/.archive/README.md` with zero `todo/` files deleted yet**

## Performance

- **Duration:** 8 min
- **Started:** 2026-12-04T17:03:29Z
- **Completed:** 2026-12-04T17:11:47Z
- **Tasks:** 3
- **Files modified:** 5 (3 created, 2 modified)

## Accomplishments

- Read all 17 files under `todo/` completely (`todo/README.md`, `todo/dash/README.md`, `todo/dash/{04,06,13,14,15,17,18,19,20,21,22,23}`, `todo/label-lookup/04`, `todo/measure/{01,02}`) alongside `.planning/codebase/CONCERNS.md`, `ARCHITECTURE.md`, and `research/.archive/README.md`.
- Created `.planning/DECISIONS.md` preserving all 40 dated owner decision rows from `todo/README.md` verbatim (including active rulings and the superseded 2026-09-28 row pointing to its 2026-10-21 replacement) plus 14 additional dated owner and review decisions from retired `todo/dash/*` and `todo/README.md` prose, and folded all five permanent dash rules plus enduring architectural invariants into `ARCHITECTURE.md` while eliminating all 9 dead legacy `.archive/research/` and `todo/` links (Task 1 tracer).
- Created `.planning/HARDWARE-CHECKPOINTS.md` capturing the current flashed hardware baseline (`4db21f6` / plan `30adc85bd61fec27` vs pending `76d4b42d0af5a787`, OLED wiring `365c21e`, rev v1.1 USB enumeration note) and 36 bench and vehicle verification checkboxes across all 17 `todo/` files, and created `.planning/BACKLOG.md` capturing all unstarted dash features (`dash/21`, `dash/23`, `dash/22`, `dash/13`), owner-decision bugs (`measure/01`, `measure/02`, `label-lookup/04`), parked items (`project::covering()`, BLE out of firmware build, `vag-runtime-*`, `TTTEXT2.ROD`, per-car unit pairing cache), deferred `CONCERNS.md` initiatives, and a Phase 4 cross-reference table (Task 2).
- Updated `research/.archive/README.md` to merge the shifted `.rod` text-table analysis (with 2026-10-20 PR #40 correction), OBD-II Mode 01, `MUX.rod`, and `RD.rod` negative results into `## Do not retry` without duplicating existing HEX-clone or overturned `RM.rod` entries, appended `## Command names in older documents` (aligned to `.agents/skills/`), and replaced dead `todo/README.md` and bare root-archive references with `.planning/ROADMAP.md`, `DECISIONS.md`, and `BACKLOG.md` without copying shipped `todo/dash/*` prose per D-01 (Task 3).

## Task Commits

1. **Task 1: Create `.planning/DECISIONS.md` and fold permanent dash invariants into `ARCHITECTURE.md`** — `a31c7cec` (`docs(03-01): extract owner decisions and permanent dash invariants`)
2. **Task 2: Create `.planning/HARDWARE-CHECKPOINTS.md` and `.planning/BACKLOG.md`** — `bed91450` (`docs(03-01): consolidate hardware checkpoints and project backlog`)
3. **Task 3: Merge negative results and command-name history from `todo/README.md` into `research/.archive/README.md`** — `8b12e6ea` (`docs(03-01): merge negative results and command-name history into research/.archive/README.md`)

## Files Created/Modified

- `.planning/DECISIONS.md` — Verbatim ledger of all 40 owner decisions from `todo/README.md` plus 14 dated owner/review calls from retired `todo/dash/*` records.
- `.planning/HARDWARE-CHECKPOINTS.md` — Hardware baseline and 36 bench/vehicle verification checkboxes covering every unverified check across all 17 `todo/` files.
- `.planning/BACKLOG.md` — Unstarted features, owner-decision bugs, parked designs, deferred `CONCERNS.md` initiatives, and Phase 4 traceability references.
- `ARCHITECTURE.md` — Folded all five permanent dash rules (`todo/dash/README.md`) and enduring dash invariants (`todo/dash/{04,14,18,19,20,21,22}`) into `## The dash`; replaced all 5 `.archive/research/labels/` links and all `todo/` / root-archive pointers in `## The repository`.
- `research/.archive/README.md` — Merged all remaining negative results into `## Do not retry`, added `## Command names in older documents`, and replaced stale `todo/README.md` / root-archive wording with `.planning/` pointers.

## Decisions Made

- Preserved all 40 `todo/README.md` decision rows verbatim (updating only `CLAUDE.md` self-references to `AGENTS.md`) and separated embedded dated decisions from `todo/dash/*` into a dedicated provenance table in `.planning/DECISIONS.md`.
- Kept `todo/` completely intact (all 17 files untouched) during Plan 03-01 so Plan 03-02 deletes `todo/` only after lossless extraction is committed and verified.
- Maintained strict `AGNT-05` / D-04 compliance across all 5 files with zero scattered proprietary/redistribution/RE disclaimers outside `AGENTS.md`.

## Deviations from Plan

None - plan executed exactly as written.

## Issues Encountered

None.

## User Setup Required

None - no external service configuration required.

## Known Stubs

None.

## Next Phase Readiness

- `GSD-01`, `GSD-02`, and `GSD-03` are satisfied and verified on disk; all 17 `todo/` files remain intact on disk ready for `git rm -r todo` and repository-wide link cleanup in Plan 03-02 (`GSD-04`) and Rust comment cleanup in Plan 03-03.

---
*Phase: 03-lossless-todo-to-gsd-migration-retirement*
*Completed: 2026-12-04*

## Self-Check: PASSED
