---
phase: 01-repository-archive-selective-clutter-cleanup
plan: 02
subsystem: infra
tags: [git, cargo, research, archive, cleanup, orphans]

# Dependency graph
requires:
  - phase: 01-repository-archive-selective-clutter-cleanup
    provides: "Consolidated `research/.archive/` directory and `.gitignore` protection from Plan 01-01"
provides:
  - "Archived `research/.archive/layout-editor/` and `research/.archive/dash-probes/` with preserved git history while keeping active `research/odis-dtc/`, `research/vcds-registry/`, and `research/dash/` files in place"
  - "Updated root `Cargo.toml` `[workspace].exclude` pointing to `research/.archive/dash-probes`"
  - "`research/tools/orphans.py` pruning both `target` and `.archive` directories in `rs_files()`"
  - "Updated `research/.archive/README.md` indexing `layout-editor/` and `dash-probes/` with all 37 relative links verified"
  - "Explicit-path removal of ~2.3 GB allowlisted local clutter while preserving `research/dumps/`, `research/captures/`, `research/logs/`, and `research/vcds-data/` intact"
affects:
  - 02-agent-tooling-consolidation
  - 03-todo-migration
  - 04-safety-hardening-ci

# Actuals (#2632)
actuals:
  tokens: 1393
  tasks: 3
  commits: 1
plan_head_before: 7c0cdcfa7879b453f0811374a18b1d56437e50f7
plan_head_after: fb375dedb6c0e85ba03c4510e968ec9f358b1b84

# Tech tracking
tech-stack:
  added: []
  patterns:
    - "Directory-walker exclusion of `.archive` alongside `target` in `research/tools/orphans.py`"
    - "Explicit allowlist path deletion for regenerable local clutter without `git clean -X`"

key-files:
  created: []
  modified:
    - Cargo.toml
    - research/tools/orphans.py
    - research/.archive/README.md

key-decisions:
  - "Kept `research/odis-dtc/`, `research/vcds-registry/`, and active `research/dash/` files (`README.md`, `alarm-thresholds.md`, `bench.sh`, `ble-controller-hang.md`, `ble-controller-hang.fix.diff`, `can-bring-up.md`, `usbflood.py`, `host/`) untouched in place, archiving only `layout-editor/` and `dash-probes/`"
  - "Removed ~2.3 GB of allowlisted local clutter strictly by explicit paths (never `git clean -X`) and validated workspace health with `just fmt-check` and `cargo metadata` without running `just host-check` so `research/dash/host/target/` stays absent"

patterns-established:
  - "Update root `Cargo.toml` `[workspace].exclude` in the same commit as relocating excluded research crates"
  - "Record and verify exact entry counts of preserved local research directories before and after any local clutter deletion"

requirements-completed:
  - REPO-03
  - REPO-04

coverage:
  - id: D1
    description: "`research/dash/layout-editor/` and `research/dash/probes/` archived to `research/.archive/{layout-editor,dash-probes}/`, active `research/` directories preserved in place, `Cargo.toml` `[workspace].exclude` updated, `research/.archive/README.md` updated, and `research/tools/orphans.py` skips `.archive`"
    requirement: "REPO-03"
    verification:
      - kind: other
        ref: "01-02-PLAN Task 1 & Task 2 verification scripts (`cargo metadata`, 37 relative links verified, synthetic `orphans.py` `.archive` skip test, clean `git status`)"
        status: pass
    human_judgment: false
  - id: D2
    description: "Allowlisted local clutter (`.superpowers/`, `.playwright-mcp/`, `.DS_Store`, `research/.DS_Store`, `research/dumps/.DS_Store`, `.venv/`, `__pycache__/`, `research/dash/host/target/`) removed strictly by explicit paths while preserving `research/dumps/` (38), `research/captures/` (6), `research/logs/` (6), `research/vcds-data/` (2), and `research/.archive/clb-crack/` artifacts"
    requirement: "REPO-04"
    verification:
      - kind: other
        ref: "01-02-PLAN Task 3 Python verification script + `just fmt-check` + `cargo metadata --no-deps --format-version 1`"
        status: pass
    human_judgment: false

# Metrics
duration: 3min
completed: 2026-12-04
status: complete
---

# Phase 1 Plan 02: Archive Dash Subdirs, Tooling Exclusion & Clutter Cleanup Summary

**Archived `research/dash/layout-editor/` and `research/dash/probes/` into `research/.archive/{layout-editor,dash-probes}/`, updated root `Cargo.toml` and `research/tools/orphans.py` to exclude `.archive`, and removed ~2.3 GB of allowlisted local clutter while preserving all local research data intact.**

## Performance

- **Duration:** 3 min (167 s)
- **Started:** 2026-12-04T15:16:34Z
- **Completed:** 2026-12-04T15:19:21Z
- **Tasks:** 3
- **Files modified:** 14 (11 git renames + `Cargo.toml`, `research/.archive/README.md`, `research/tools/orphans.py`)

## Accomplishments

- Moved `research/dash/layout-editor/` → `research/.archive/layout-editor/` and `research/dash/probes/` → `research/.archive/dash-probes/` with 100% git rename history while leaving `research/odis-dtc/`, `research/vcds-registry/`, and active `research/dash/` files (`README.md`, `alarm-thresholds.md`, `bench.sh`, `ble-controller-hang.md`, `ble-controller-hang.fix.diff`, `can-bring-up.md`, `usbflood.py`, `host/`) untouched in place.
- Updated root `Cargo.toml` `[workspace].exclude` from `"research/dash/probes"` to `"research/.archive/dash-probes"` and verified `cargo metadata --no-deps --format-version 1`.
- Documented `layout-editor/` and `dash-probes/` in `research/.archive/README.md` with all 37 relative links verified on disk.
- Updated `rs_files()` in `research/tools/orphans.py` to prune both `"target"` and `".archive"` from `dirnames` during `os.walk`, verified with a synthetic fixture confirming live symbols are reported and `.archive/` symbols are excluded.
- Removed ~2.3 GB of allowlisted local clutter strictly by explicit paths (`.superpowers/` 488K, `.playwright-mcp/` 152K, `.DS_Store`, `research/.DS_Store`, `research/dumps/.DS_Store`, `research/tuning/frfscope/__pycache__/` 32K, `research/vcds-registry/scripts/__pycache__/` 20K, `research/dash/host/target/` 2.3G; root `.venv/` already absent) without running `git clean -X`.
- Verified preserved research data remains completely intact: `research/dumps/` (38 entries after `.DS_Store` removal), `research/captures/` (6 entries), `research/logs/` (6 entries), `research/vcds-data/` (2 entries), and `research/.archive/clb-crack/` (`bin/` 5, `ref/` 1, `samples/` 3, `decoded_*.txt` 8 files).

## Task Commits

1. **Task 1 & Task 2: Archive dash `layout-editor/` and `probes/`, update `Cargo.toml` & `research/.archive/README.md`, and skip `.archive` in `orphans.py`** — `fb375ded` (`chore(research): archive dash probes and layout-editor, skip .archive in orphans.py`)
2. **Task 3: Remove allowlisted local clutter by explicit paths** — local gitignored/untracked cleanup only (no git commit required; `git status --short` unchanged)

## Verification Results

- **Task 1 `<verify>`:** Passed — `research/dash/{layout-editor,probes}` absent, `research/.archive/{layout-editor/README.md,dash-probes/Cargo.toml}` present, `research/odis-dtc/`, `research/vcds-registry/`, and active `research/dash/` files intact, `Cargo.toml` excludes `"research/.archive/dash-probes"`, `cargo metadata --no-deps --format-version 1` succeeded, and all 37 relative links in `research/.archive/README.md` resolve.
- **Task 2 `<verify>`:** Passed (`OK: orphans.py skips .archive and git status clean`) — synthetic `orphans.py` test reported `live_sentinel_fn` and excluded `archived_sentinel_fn`, `.archive` check present in `orphans.py`, commit `fb375ded` verified with `Assisted-By: Gemini 4 Neon <noreply@google.com>`.
- **Task 3 `<verify>`:** Passed (`OK: clutter removed, preserved data intact, git status clean`) — all 9 allowlisted clutter paths absent, exact post-cleanup counts confirmed (`research/dumps`: 38, `research/captures`: 6, `research/logs`: 6, `research/vcds-data`: 2, `clb-crack/{bin,ref,samples}`: 5/1/3, `decoded_*.txt`: 8), `just fmt-check` and `cargo metadata` passed, `research/dash/host/target/` stayed deleted, and `git status --short` shows only untouched `?? .agents/` and `?? AGENTS.md`.
- **Overall Verification:** Confirmed `.archive/` absent, `git check-ignore -v` matches all 4 `research/.archive/clb-crack/*` rules, `git log -2` confirms impersonal Conventional Commit subjects and `Assisted-By: Gemini 4 Neon <noreply@google.com>` trailers with zero `Co-Authored-By:` lines.

## Files Created/Modified

- `Cargo.toml` — Updated `[workspace].exclude` entry from `"research/dash/probes"` to `"research/.archive/dash-probes"`.
- `research/.archive/README.md` — Added `layout-editor/` and `dash-probes/` sections with verified relative links (`layout-editor/README.md`, `dash-probes/Cargo.toml`).
- `research/.archive/layout-editor/` — Moved from `research/dash/layout-editor/` preserving git history.
- `research/.archive/dash-probes/` — Moved from `research/dash/probes/` preserving git history.
- `research/tools/orphans.py` — Pruned `".archive"` alongside `"target"` in `rs_files()`.

## Decisions Made

None beyond plan specification — followed D-01, D-02, D-05, D-06, REPO-03, and REPO-04 as written.

## Deviations from Plan

None - plan executed exactly as written.

## Issues Encountered

None.

## User Setup Required

None - no external service configuration required.

## Next Phase Readiness

- Phase 1 (`REPO-01`..`REPO-04`) is complete: root `.archive/` is gone, archived research is consolidated under `research/.archive/` with `.gitignore` and `orphans.py` protection, `Cargo.toml` is updated, and ~2.3 GB of local clutter has been safely removed without disturbing preserved research data.
- Untracked `AGENTS.md` and `.agents/` remain untouched and ready for Phase 2 (`02-agent-tooling-consolidation`).

## Self-Check: PASSED

- All key files verified on disk: `Cargo.toml`, `research/tools/orphans.py`, `research/.archive/README.md`, `research/.archive/layout-editor/README.md`, `research/.archive/dash-probes/Cargo.toml`, `01-02-SUMMARY.md`.
- Task commit verified as ancestor of `HEAD`: `fb375ded`.

---
*Phase: 01-repository-archive-selective-clutter-cleanup*
*Completed: 2026-12-04*
