---
phase: 02-multi-runtime-agent-consolidation-git-hygiene
plan: 03
subsystem: infra
tags: [git, worktrees, branches, stashes, vcds-registry, hygiene]

# Dependency graph
requires:
  - phase: 02-multi-runtime-agent-consolidation-git-hygiene
    provides: "Canonical AGENTS.md, symlinks, aligned skill-commands.py (02-01), and repo-wide AGNT-05 disclaimer purge (02-02)"
provides:
  - "Main worktree with zero prunable worktrees (3 dead .worktrees/{flash,rod-shifted,vcds-ladder} entries pruned)"
  - "Cherry-picked §6c VCDS file-selection ladder and list-assembly documentation in research/vcds-registry/README.md with post-Phase-1 research/.archive/ path and clean AGNT-05 wording"
  - "Clean local branch list containing strictly master (42 merged worktree-agent-* branches, 19 squash-merged PR branches, fix/vcds-file-ladder, and feat/rod-shifted-poc deleted locally; origin untouched)"
  - "Empty git stash list (obsolete stash@{0} and stash@{1} dropped)"
affects:
  - 03-todo-to-gsd-migration
  - 04-safety-ci-hygiene

actuals:
  tokens: 1751
  tasks: 3
  commits: 1
plan_head_before: 9ec87c368e4e112c6d7a43a1e8d0fbe4c132d62d
plan_head_after: 2f04dc05d37389ac1aae78ac129d041bf62416e3

tech-stack:
  added: []
  patterns:
    - "Strict git-hygiene order: prune prunable worktrees before branch deletion, cherry-pick unmerged research before deleting source branch, delete merged branches with -d and verified squash-merged/owner-dispositioned branches from an explicit named list"

key-files:
  created: []
  modified:
    - research/vcds-registry/README.md

key-decisions:
  - "Preserved 2e50a331 (§6c VCDS file-selection ladder and list-assembly research) onto master with updated research/.archive/clb-crack/ path and without the trailing scratchpad disclaimer per AGNT-05 before removing fix/vcds-file-ladder"
  - "Retained deferred-items.md tracking for the pre-existing out-of-scope failure in crates/cli/vag-cli-diag/tests/levels.rs:527 (from commit e5715b14) observed during workspace test verification"

patterns-established:
  - "Single local branch (master), single main worktree, and empty stash list with all remote origin branches preserved"

requirements-completed:
  - AGNT-04

coverage:
  - id: D1
    description: "All 3 prunable worktrees pruned and commit 2e50a331 (§6c) cherry-picked cleanly onto master with updated research/.archive/clb-crack/ path and Assisted-By trailer"
    requirement: "AGNT-04"
    verification:
      - kind: integration
        ref: "Task 1 python3 check: git worktree list == 1 entry (no prunable), ### 6c. present with research/.archive/clb-crack/bin/VCDS-arm64-unpacked.exe, Assisted-By trailer verified"
        status: pass
    human_judgment: false
  - id: D2
    description: "All 42 merged worktree-agent-* branches, 19 squash-merged PR branches, fix/vcds-file-ladder, and feat/rod-shifted-poc deleted locally leaving strictly master (origin untouched)"
    requirement: "AGNT-04"
    verification:
      - kind: integration
        ref: "Task 2 python3 check: git branch --format='%(refname:short)' == ['master']; 39 remote tracking refs on origin untouched"
        status: pass
    human_judgment: false
  - id: D3
    description: "Both obsolete stashes (85dd13d, 86353af) dropped and Phase 2 end-to-end checks verified"
    requirement: "AGNT-04"
    verification:
      - kind: integration
        ref: "Task 3 python3 check (0 stashes, 1 worktree, master only, clean status, symlinks, skill-commands.py exit 0) + just fmt-check (pass) + cargo test --workspace --no-fail-fast (58/59 suites pass; 1 pre-existing failure in levels.rs:527 logged in deferred-items.md)"
        status: pass
    human_judgment: false

duration: 2min
completed: 2026-12-04
status: complete
---

# Phase 2 Plan 03: Git Worktree, Branch & Stash Hygiene Summary

**Pruned all 3 dead worktrees, cherry-picked `2e50a331` (`§6c` VCDS file-selection ladder and list-assembly research) onto `master` with canonical archive paths, deleted all 63 stale local branches leaving only `master`, and dropped both obsolete stashes**

## Performance

- **Duration:** 2 min
- **Started:** 2026-12-04T16:03:49Z
- **Completed:** 2026-12-04T16:05:59Z
- **Tasks:** 3
- **Files modified:** 1

## Accomplishments

- Pruned the 3 prunable worktree entries (`.worktrees/flash`, `.worktrees/rod-shifted`, `.worktrees/vcds-ladder`) via `git worktree prune -v` and cherry-picked `2e50a331` (`fix/vcds-file-ladder`) onto `master` in `research/vcds-registry/README.md`, updating the archive path to `research/.archive/clb-crack/bin/VCDS-arm64-unpacked.exe`, trimming the trailing scratchpad disclaimer per `AGNT-05`, and noting `fix/vcds-file-ladder` as historical branch context (Task 1 tracer).
- Deleted all 42 merged `worktree-agent-*` branches with `git branch -d` and the explicit 21-branch list (19 verified squash-merged PR branches + `fix/vcds-file-ladder` + `feat/rod-shifted-poc`) with `git branch -D`, leaving strictly `master` locally while leaving all 39 remote tracking refs on `origin` untouched (Task 2).
- Dropped both obsolete stashes (`stash@{0}` `85dd13d` and `stash@{1}` `86353af`) explicitly via `git stash drop stash@{0}` twice and ran the full Phase 2 end-to-end verification gate (`git stash list`, `git worktree list`, `git branch`, `git status --short`, symlinks, `skill-commands.py`, `just fmt-check`, and `cargo test --workspace --no-fail-fast`) (Task 3).

## Task Commits

1. **Task 1: Prune the 3 prunable worktrees and cherry-pick `2e50a331` (`fix/vcds-file-ladder`) onto `master`** — `2f04dc05` (`docs(research): record how VCDS picks a unit file and assembles its lists`)
2. **Task 2: Delete all 42 merged `worktree-agent-*` branches, 19 squash-merged PR branches, `fix/vcds-file-ladder`, and `feat/rod-shifted-poc`** — local git ref cleanup only (no file changes)
3. **Task 3: Drop obsolete `stash@{0}` and `stash@{1}` and run final Phase 2 end-to-end verification** — local git stash cleanup and verification only (no file changes)

## Files Created/Modified

- `research/vcds-registry/README.md` — Added `§6c. How VCDS assembles a unit's lists — engines and GV_ included (2026-10-25)` cherry-picked from `2e50a331`, updated `research/.archive/clb-crack/bin/VCDS-arm64-unpacked.exe`, removed the trailing scratchpad disclaimer sentence, and noted `fix/vcds-file-ladder` as historical context.

## Decisions Made

- Cherry-picked `2e50a331` with `--no-commit` so its `§6c` documentation landed on `master` aligned with Phase 1 archive paths and Phase 2 `AGNT-05` policy before deleting `fix/vcds-file-ladder`.
- Kept the pre-existing out-of-scope test failure in `crates/cli/vag-cli-diag/tests/levels.rs:527` deferred in `deferred-items.md` rather than altering test code during git hygiene cleanup.

## Deviations from Plan

None - plan executed exactly as written.

## Issues Encountered

- **Pre-existing unrelated test failure (`crates/cli/vag-cli-diag/tests/levels.rs:527`):** During `cargo test --workspace --no-fail-fast`, 58 of 59 test suites passed and `just fmt-check` + all Phase 2 checks (`skill-commands.py`, symlinks, git worktrees/branches/stashes/status) passed; the single failure is the pre-existing regression in `every_car_command_keeps_data_on_stdout_and_the_rest_on_stderr_at_every_level` (introduced by commit `e5715b14` on 2026-10-29), already documented in `.planning/phases/02-multi-runtime-agent-consolidation-git-hygiene/deferred-items.md` for Phase 4 resolution.

## User Setup Required

None - no external service configuration required.

## Known Stubs

None.

## Next Phase Readiness

- Phase 2 (`AGNT-01` through `AGNT-05`) is complete: canonical `AGENTS.md` + `.agents/skills/` with symlinks, aligned references and `skill-commands.py`, centralized scope policy with zero scattered disclaimers, and clean git metadata (`1` worktree, `master` only, `0` stashes).
- Ready for Phase 2 verification and Phase 3 (`todo/` to GSD migration).

---
*Phase: 02-multi-runtime-agent-consolidation-git-hygiene*
*Completed: 2026-12-04*

## Self-Check: PASSED
