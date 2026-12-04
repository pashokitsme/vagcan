---
phase: 03-lossless-todo-to-gsd-migration-retirement
plan: 03
subsystem: planning
tags: [gsd, comments, link-retirement, rustfmt, verification]

# Dependency graph
requires:
  - phase: 03-lossless-todo-to-gsd-migration-retirement
    plan: 02
    provides: "Deletion of todo/ and retirement of todo/ and unprefixed root-archive references across docs, skills, and research/**"
provides:
  - "Zero todo/ and zero unprefixed root-archive comment references across all 80 affected Rust files in crates/**"
  - "Repository-wide zero-hit verification outside .planning/** for todo/, unprefixed root .archive/, and double-prefixed research/research/.archive/ (GSD-04, D-02)"
  - "Clean rustfmt verification across workspace, crates/dash/vag-dash-fw, and research/dash/host with research/dash/host/target/ kept absent"
  - "Full green verification across cargo check --workspace, just no-std, just fw-check, unit tests, just e2e, and skill-commands.py"
affects:
  - 04-safety-ci-hygiene
  - 05-docs-overhaul-and-demos

status: complete
actuals:
  tokens: 30319
  tasks: 3
  commits: 2
plan_head_before: ede77fbf9096496abcf46b742502747158091478
plan_head_after: bb11a99832659e507727cb51e9566ecd2d7eef74

tech-stack:
  added: []
  patterns:
    - "Comment-only link retirement: programmatically assert every modified diff line is a comment (// or SQL --) before staging so production logic and no_std/safety invariants remain untouched"
    - "Multi-tree formatting verification: run just fmt-check at workspace root plus cargo fmt -- --check in excluded crates/dash/vag-dash-fw and research/dash/host without building research/dash/host/target/"

key-files:
  created: []
  modified:
    - crates/cli/vag-cli-core/src/analyse.rs
    - crates/cli/vag-cli-core/src/bus/mod.rs
    - crates/cli/vag-cli-core/src/bus/remote.rs
    - crates/cli/vag-cli-core/src/dash.rs
    - crates/cli/vag-cli-core/src/dash/bus_time.rs
    - crates/cli/vag-cli-core/src/datadir.rs
    - crates/cli/vag-cli-core/src/device.rs
    - crates/cli/vag-cli-core/src/extracted.rs
    - crates/cli/vag-cli-core/src/project.rs
    - crates/cli/vag-cli-core/src/registry.rs
    - crates/cli/vag-cli-core/tests/generated_plan.rs
    - crates/cli/vag-cli-diag/src/dashreplay/columns.rs
    - crates/cli/vag-cli-diag/src/dashreplay/engine.rs
    - crates/cli/vag-cli-diag/src/dashreplay/mod.rs
    - crates/cli/vag-cli-diag/src/discover.rs
    - crates/cli/vag-cli-diag/src/faultnames.rs
    - crates/cli/vag-cli-diag/src/faults.rs
    - crates/cli/vag-cli-diag/src/setup/mod.rs
    - crates/cli/vag-cli-diag/src/setup/source.rs
    - crates/cli/vag-cli-diag/src/sniff.rs
    - crates/cli/vag-cli-diag/src/watch/history.rs
    - crates/cli/vag-cli-measure/src/lib.rs
    - crates/cli/vag-cli-measure/src/types.rs
    - crates/cli/vag-cli/src/main.rs
    - crates/dash/vag-dash-cfg/src/main.rs
    - crates/dash/vag-dash-core/src/bus_rate.rs
    - crates/dash/vag-dash-core/src/exchange.rs
    - crates/dash/vag-dash-core/src/faults.rs
    - crates/dash/vag-dash-core/src/input.rs
    - crates/dash/vag-dash-core/src/saving.rs
    - crates/dash/vag-dash-core/src/schema.rs
    - crates/dash/vag-dash-core/tests/exchange_waits.rs
    - crates/dash/vag-dash-core/tests/fault_count.rs
    - crates/dash/vag-dash-fw/src/bin/dash.rs
    - crates/dash/vag-dash-fw/src/bin/oledtest.rs
    - crates/dash/vag-dash-fw/src/health.rs
    - crates/dash/vag-dash-fw/src/plan.rs
    - crates/dash/vag-dash-fw/src/slcan.rs
    - crates/dash/vag-dash-fw/src/ui.rs
    - crates/dash/vag-dash-render/examples/panel.rs
    - crates/dash/vag-dash-render/src/alarm.rs
    - crates/dash/vag-dash-render/src/control.rs
    - crates/dash/vag-dash-render/src/frame.rs
    - crates/dash/vag-dash-render/src/lib.rs
    - crates/dash/vag-dash-render/src/pages.rs
    - crates/dash/vag-dash-render/src/plan.rs
    - crates/dash/vag-dash-render/src/render.rs
    - crates/dash/vag-dash-render/src/screen.rs
    - crates/dash/vag-dash-render/src/stalk.rs
    - crates/dash/vag-dash-render/src/stopwatch.rs
    - crates/data/vag-data-db/src/lib.rs
    - crates/data/vag-data-labels/src/catalog.rs
    - crates/data/vag-data-labels/src/codes.rs
    - crates/data/vag-data-labels/src/dtc.rs
    - crates/data/vag-data-labels/src/glyphs.rs
    - crates/data/vag-data-labels/src/label_files.rs
    - crates/data/vag-data-labels/src/measure.rs
    - crates/data/vag-data-labels/src/mwb.rs
    - crates/data/vag-data-labels/src/odis/compu.rs
    - crates/data/vag-data-labels/src/odis/mod.rs
    - crates/data/vag-data-labels/src/odis/pool.rs
    - crates/data/vag-data-labels/src/odis/strings.rs
    - crates/data/vag-data-labels/src/registry.rs
    - crates/data/vag-data-labels/src/rod/crack.rs
    - crates/data/vag-data-labels/src/rod/mod.rs
    - crates/data/vag-data-labels/src/tttext.rs
    - crates/uds/vag-uds-can/src/isotp.rs
    - crates/uds/vag-uds-can/src/sniff.rs
    - crates/uds/vag-uds-capture/src/record.rs
    - crates/uds/vag-uds-client/src/address.rs
    - crates/uds/vag-uds-client/src/console.rs
    - crates/uds/vag-uds-client/src/faultcount.rs
    - crates/uds/vag-uds-client/src/gateway.rs
    - crates/uds/vag-uds-client/src/guard.rs
    - crates/uds/vag-uds-client/src/remote.rs
    - crates/uds/vag-uds-client/src/remote/tests.rs
    - crates/uds/vag-uds-client/src/schedule/lifecycle_tests.rs
    - crates/uds/vag-uds-client/src/schedule/mod.rs
    - crates/uds/vag-uds-client/src/schedule/split.rs
    - crates/uds/vag-uds-client/src/schedule/tests.rs

key-decisions:
  - "Retired all 110 todo/ and 82 unprefixed root-archive comment references across all 80 affected Rust files under crates/** strictly via comment/docstring edits (zero code logic changes), pointing to ARCHITECTURE.md, docs/dash/dash-toml.md, research/dash/can-bring-up.md, research/.archive/, .planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md, or plain-English invariants"
  - "Verified zero remaining todo/, unprefixed .archive/, or double-prefixed research/research/.archive/ hits across the entire git-tracked tree outside .planning/**, along with D-04 compliance, all three rustfmt checks, cargo check --workspace, just no-std, just fw-check, 2,573 unit tests, just e2e, and skill-commands.py"

patterns-established:
  - "Repository outside .planning/** is 100% free of dead todo/ and unprefixed root .archive/ links across docs, skills, research, and Rust source comments"

requirements-completed:
  - GSD-04

coverage:
  - id: T1
    description: "Clean all todo/ and legacy root-archive comments in crates/cli/** and crates/uds/** (38 files)"
    requirement: "GSD-04"
    verification:
      - kind: automated
        ref: "Task 1 python3 check + diff comment-only assertion + cargo check -p vag-cli -p vag-uds-client: 0 todo/, 0 unprefixed .archive/, 0 double-prefixed hits; compiles cleanly"
        status: pass
    human_judgment: false
  - id: T2
    description: "Clean all todo/ and legacy root-archive comments in crates/dash/** and crates/data/** (42 files) and format workspace + crates/dash/vag-dash-fw"
    requirement: "GSD-04"
    verification:
      - kind: automated
        ref: "Task 2 python3 check + diff comment-only assertion + just fmt-check + crates/dash/vag-dash-fw cargo fmt -- --check: 0 todo/, 0 unprefixed .archive/, 0 double-prefixed hits; rustfmt clean"
        status: pass
    human_judgment: false
  - id: T3
    description: "Run full Phase 3 repository-wide link, D-04, formatting, no_std, fw-check, unit test, e2e, and skill-commands.py verification"
    requirement: "GSD-04"
    verification:
      - kind: automated
        ref: "Binary-safe full-repo scan (0 hits), D-04 check (pass), 3x rustfmt checks (pass, host target absent), cargo check --workspace (0 errors), just no-std (pass), just fw-check (pass), cargo test --workspace --exclude vag-cli-diag (2106 passed, 3 ignored), cargo test -p vag-cli-diag --lib (467 passed, 2 ignored), just e2e (pass), skill-commands.py (15/15 commands pass)"
        status: pass
    human_judgment: false

# Metrics
duration: 9min
completed: 2026-12-04
---

# Phase 3 Plan 3: `crates/**` Rust Comment Link Sweep & Full Phase 3 Verification Summary

**Eliminated all 192 legacy `todo/` and unprefixed root-archive comment references across all 80 affected Rust files in `crates/**` with strictly comment-only edits, passing full repo-wide zero-hit, D-04, rustfmt, `no_std`, firmware clippy, unit test, e2e, and `skill-commands.py` verification**

## Performance

- **Duration:** 9 min
- **Started:** 2026-12-04T17:24:31Z
- **Completed:** 2026-12-04T17:33:50Z
- **Tasks:** 3 (1 tracer + 2 auto)
- **Files modified:** 80

## Accomplishments

- **Task 1 (`ce0625d7`):** Cleaned all 38 affected Rust files in `crates/cli/**` (24 files) and `crates/uds/**` (14 files). Replaced all `.archive/research/...` comments with `research/.archive/...` and mapped every retired `todo/` and `.archive/tasks/done/` comment to `ARCHITECTURE.md`, `docs/dash/dash-toml.md`, `.planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md`, or concise plain-English statements of the invariant. Verified comment-only diff, ran `cargo fmt --all`, and confirmed `cargo check -p vag-cli -p vag-uds-client` compiled cleanly.
- **Task 2 (`bb11a998`):** Cleaned all 42 affected Rust files in `crates/dash/**` (26 files, including excluded firmware crate `crates/dash/vag-dash-fw`) and `crates/data/**` (16 files, including all 13 `.archive/research/` references in `crates/data/vag-data-labels/src/rod/mod.rs` and the SQL comment inside `crates/data/vag-data-db/src/lib.rs`). Formatted both the workspace (`cargo fmt --all`) and `crates/dash/vag-dash-fw` (`cargo fmt`) and confirmed zero remaining hits and clean formatting.
- **Task 3 (read-only verification):** Ran the full Phase 3 verification suite:
  - Binary-safe Python scan + `git grep` outside `.planning/**`: **0** `todo/` hits, **0** unprefixed `.archive/` hits, **0** `research/research/.archive/` double-prefix hits; `todo/` absent on disk and in `git ls-files`.
  - D-04 compliance check across `.planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md`, `ARCHITECTURE.md`, `research/.archive/README.md`, `README.md`, and `.agents/skills/cleanup/SKILL.md`: **PASS**.
  - Formatting checks: `just fmt-check`, `crates/dash/vag-dash-fw` `cargo fmt -- --check`, and `research/dash/host` `cargo fmt -- --check` all **PASS**, with `research/dash/host/target/` remaining absent.
  - Builds & checks: `cargo check --workspace` (0 errors across 12 crates), `just no-std` (all `riscv32imc-unknown-none-elf` targets), and `just fw-check` (default, `--no-default-features`, `--all-features` release clippy `-D warnings`) all **PASS**.
  - Tests & skills: `cargo test --workspace --exclude vag-cli-diag` (**2,106 passed, 3 ignored** across 50 suites), `cargo test -p vag-cli-diag --lib` (**467 passed, 2 ignored**), `just e2e` (**PASS**, full `trycmd` suite), and `python3 research/tools/skill-commands.py target/debug/vagcan` (**PASS**, all 15 commands).

## Task Commits

Each task was committed atomically:

1. **Task 1: Clean all `todo/` and legacy root-archive comments in `crates/cli/**` and `crates/uds/**`** — `ce0625d7` (`docs(03-03)`)
2. **Task 2: Clean all `todo/` and legacy root-archive comments in `crates/dash/**` and `crates/data/**`** — `bb11a998` (`docs(03-03)`)
3. **Task 3: Full Phase 3 repository-wide link, D-04, formatting, `no_std`, `fw-check`, unit test, e2e, and `skill-commands.py` verification** — read-only verification pass (all checks green; no files modified)

## Files Created/Modified

- `crates/cli/**` (24 files) & `crates/uds/**` (14 files): Comment/docstring-only updates replacing all `.archive/research/`, `.archive/tasks/done/`, and `todo/` pointers with canonical destinations (`ce0625d7`).
- `crates/dash/**` (26 files, including `vag-dash-fw`) & `crates/data/**` (16 files): Comment/docstring-only updates (plus one SQL `--` comment inside `crates/data/vag-data-db/src/lib.rs`) replacing all `.archive/research/`, `.archive/{tasks,specs}/`, and `todo/` pointers with canonical destinations (`bb11a998`).

## Decisions Made

- Kept every edit strictly limited to comment and docstring lines (enforced programmatically on the unified diff before committing) so zero executable statements, `no_std` bounds, or safety checks were altered.
- Replaced `crates/uds/vag-uds-client/src/schedule/split.rs` `todo/README.md` multi-identifier citations with concise plain-English statements of the reference-car behavior rather than pointing to an unrelated section.

## Deviations from Plan

None - plan executed exactly as written. (Note: `crates/cli/vag-cli-diag/tests/levels.rs:527` remains the pre-existing failure deferred to Phase 4, so `vag-cli-diag` was verified via `--lib` + `just e2e` exactly as specified in Plan 03-03.)

## Issues Encountered

None.

## Known Stubs

None — strictly comment/docstring edits.

## Next Phase Readiness

- Phase 3 (`03-01`, `03-02`, `03-03`) is complete: `GSD-01` through `GSD-04` are all satisfied, `todo/` is retired with zero broken links across the entire repository outside `.planning/**`, and all builds/tests/formatting pass.
- Ready for Phase 4 (Vehicle-Safety Fixes & CI Hygiene).

## Self-Check: PASSED

- Verified all 80 modified files exist on disk and match Plan 03-03's `files_modified` list 1-for-1.
- Verified commits `ce0625d7` and `bb11a998` are ancestors of `HEAD` (`plan_head_before=ede77fbf9096496abcf46b742502747158091478`, `plan_head_after=bb11a99832659e507727cb51e9566ecd2d7eef74`, `commits=2`).
- Verified zero untracked files and zero file deletions across both commits.
