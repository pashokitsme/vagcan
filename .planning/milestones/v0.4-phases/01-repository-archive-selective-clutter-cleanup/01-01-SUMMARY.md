---
phase: 01-repository-archive-selective-clutter-cleanup
plan: 01
subsystem: infra
tags: [git, gitignore, archive, research, cleanup]

# Dependency graph
requires: []
provides:
  - "Pre-move and post-move `.gitignore` protection for `research/.archive/clb-crack/{bin/,ref/,samples/,decoded_*.txt}`"
  - "Consolidated `research/.archive/` tree containing moved historical research (`car/`, `clb-crack/`, `labels/`, `clone-crypto.md`, `vag-hex-framing.md`, `vcds-rus-crack.md`) with preserved git history"
  - "Cleaned `research/.archive/README.md` without retired `specs/`/`tasks/` sections or stray XML tags, with all 34 relative links verified"
  - "Elimination of root `.archive/` directory, retired `.archive/specs/` and `.archive/tasks/`, and ~189 MB `.archive/research/clb-crack/.venv/`"
affects:
  - 01-02
  - 02-agent-tooling-consolidation
  - 03-todo-migration

# Actuals (#2632)
actuals:
  tokens: 105418
  tasks: 3
  commits: 2
plan_head_before: 38874908cbce80d7167b03043f8bac3f6456ce76
plan_head_after: 1082452aaf6f8f3d3867839a16d4244efd3f267d

# Tech tracking
tech-stack:
  added: []
  patterns:
    - "Pre-move `.gitignore` tracer gate verified via `git check-ignore -v` before relocating ignored proprietary artifacts"

key-files:
  created: []
  modified:
    - .gitignore
    - research/.archive/README.md

key-decisions:
  - "Committed `.gitignore` destination protection rules in a dedicated pre-move commit (`f1308acd`) before relocating `.archive/research/` so proprietary Ross-Tech artifacts never appeared untracked in git history or working tree"
  - "Consolidated `.archive/research/` and `.archive/README.md` into `research/.archive/` via `git mv`, deleted retired `.archive/specs/` and `.archive/tasks/` via `git rm -r`, and dropped obsolete `.archive/research/clb-crack/*` ignore rules in one atomic commit (`1082452a`)"

patterns-established:
  - "Protect destination paths in `.gitignore` and prove with `git check-ignore -v` before moving directories containing ignored proprietary files"

requirements-completed:
  - REPO-01
  - REPO-02

coverage:
  - id: D1
    description: "`.gitignore` protects `research/.archive/clb-crack/{bin/,ref/,samples/,decoded_*.txt}` verified by `git check-ignore -v` before and after migration with zero proprietary files exposed to `git status`"
    requirement: "REPO-01"
    verification:
      - kind: other
        ref: "git check-ignore -v research/.archive/clb-crack/{bin/foo,ref/foo,samples/foo,decoded_test.txt} && git status --short"
        status: pass
    human_judgment: false
  - id: D2
    description: "Root `.archive/` eliminated, `.archive/research/` migrated with history into `research/.archive/`, retired `specs/`/`tasks/` and `.venv/` removed, and `research/.archive/README.md` cleaned with all 34 relative links verified"
    requirement: "REPO-02"
    verification:
      - kind: other
        ref: "01-01-PLAN Task 2 & Task 3 Python verification scripts (assert !exists .archive, 8 decoded files intact, 34 links verified, clean git status)"
        status: pass
    human_judgment: false

# Metrics
duration: 3min
completed: 2026-12-04
status: complete
---

# Phase 1 Plan 01: Archive Consolidation & Proprietary Ignore Protection Summary

**Protected proprietary Ross-Tech `clb-crack` artifacts in `.gitignore` before migrating `.archive/research/` into `research/.archive/`, retiring `.archive/specs/`, `.archive/tasks/`, and `.venv/`, and eliminating root `.archive/`.**

## Performance

- **Duration:** 3 min (201 s)
- **Started:** 2026-12-04T15:10:33Z
- **Completed:** 2026-12-04T15:13:54Z
- **Tasks:** 3
- **Files modified:** 146 (git renames/deletions + `.gitignore` and `research/.archive/README.md`)

## Accomplishments

- Added destination ignore rules (`research/.archive/clb-crack/{bin/,ref/,samples/,decoded_*.txt}`) to `.gitignore` and verified all 4 paths match via `git check-ignore -v` prior to any file move (tracer gate).
- Deleted ~189 MB `.archive/research/clb-crack/.venv/`, migrated `.archive/research/` and `.archive/README.md` into `research/.archive/` via `git mv` (preserving both tracked git history and ignored local `bin/`, `ref/`, `samples/`, and 8 `decoded_*.txt` artifacts on disk), deleted retired `.archive/specs/` and `.archive/tasks/` via `git rm -r`, eliminated root `.archive/`, and removed the 4 obsolete `.archive/research/clb-crack/*` lines from `.gitignore`.
- Rewrote `research/.archive/README.md` for its new path: removed retired `specs/` and `tasks/` sections, stripped trailing `</content></invoke>` XML tags, preserved `## Do not retry`, and updated all 34 relative markdown links (all verified resolving to existing paths on disk).
- Kept untracked `AGENTS.md` and `.agents/` untouched for Phase 2 and left `research/{dumps,captures,logs,vcds-data}/` completely undisturbed.

## Task Commits

1. **Task 1 (Tracer): Add destination `research/.archive/clb-crack/*` ignore rules to `.gitignore`** — `f1308acd` (`chore(01-01): protect research/.archive/clb-crack paths in .gitignore`)
2. **Task 2 & Task 3: Migrate `.archive/research/`, retire `specs/` and `tasks/`, clean `research/.archive/README.md`, and remove obsolete ignore rules** — `1082452a` (`chore(archive): consolidate archived research into research/.archive`)

## Verification Results

- **Task 1 `<verify>` & Tracer Gate:** `git check-ignore -v` matched all 4 destination paths (`bin/foo`, `ref/foo`, `samples/foo`, `decoded_test.txt`) before any move.
- **Task 2 `<verify>`:** Passed (`OK: archive migrated and protected`) — root `.archive/` absent, `.venv` absent, `bin/`, `ref/`, `samples/`, and all 8 `decoded_*.txt` intact on disk under `research/.archive/clb-crack/`, zero proprietary files visible in `git status --short`, zero legacy `.archive/research/clb-crack/` rules left in `.gitignore`.
- **Task 3 `<verify>` & Overall Verification:** Passed (`OK: 34 links verified, git status clean`) — zero stray XML tags, `## Do not retry` preserved, retired `specs/`/`tasks/` headings removed, all 34 relative links resolve on disk, `git log -1 --format=%B` uses impersonal Conventional Commit with `Assisted-By: Gemini 4 Neon <noreply@google.com>`, and `git status --short` shows only `?? .agents/` and `?? AGENTS.md`.
- **Preserved local data:** `research/dumps/`, `research/captures/`, `research/logs/`, and `research/vcds-data/` confirmed untouched.

## Files Created/Modified

- `.gitignore` — Replaced `.archive/research/clb-crack/{bin/,ref/,samples/,decoded_*.txt}` rules with `research/.archive/clb-crack/{bin/,ref/,samples/,decoded_*.txt}` (added pre-move in `f1308acd`, legacy rules removed post-move in `1082452a`).
- `research/.archive/README.md` — Moved from `.archive/README.md`, dropped retired `specs/`/`tasks/` sections, stripped stray `</content></invoke>` tags, preserved `## Do not retry`, and updated all 34 relative links.
- `research/.archive/{car,clb-crack,labels}/` & `research/.archive/{clone-crypto,vag-hex-framing,vcds-rus-crack}.md` — Moved from `.archive/research/` preserving git history.
- `.archive/{specs,tasks}/` — Removed from git via `git rm -r` (retained in git history).

## Decisions Made

None beyond plan specification — followed D-03, D-04, D-07, REPO-01, and REPO-02 as written.

## Deviations from Plan

None - plan executed exactly as written. (Note: `git mv .archive/research research/.archive` atomically renamed the directory on disk, relocating ignored `bin/`, `ref/`, `samples/`, 8 `decoded_*.txt` files, and the two ignored `Cargo.lock` files together with tracked files while `.gitignore` protected them throughout.)

## Issues Encountered

None.

## User Setup Required

None - no external service configuration required.

## Next Phase Readiness

- `research/.archive/` is ready for Plan `01-02` (moving `research/dash/layout-editor/` and `research/dash/probes/` -> `research/.archive/dash-probes/`, updating `Cargo.toml` and `research/tools/orphans.py`, and selective clutter cleanup).
- Untracked `AGENTS.md` and `.agents/` remain untouched for Phase 2.

## Self-Check: PASSED

- All key files verified on disk: `.gitignore`, `research/.archive/README.md`, `research/.archive/clb-crack/FINDINGS.md`, `research/.archive/labels/rod-labels.md`, `research/.archive/car/identifier-map.md`, `01-01-SUMMARY.md`.
- All task commits verified as ancestors of `HEAD`: `f1308acd`, `1082452a`.

---
*Phase: 01-repository-archive-selective-clutter-cleanup*
*Completed: 2026-12-04*
