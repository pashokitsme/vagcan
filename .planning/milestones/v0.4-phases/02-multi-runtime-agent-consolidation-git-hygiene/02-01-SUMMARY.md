---
phase: 02-multi-runtime-agent-consolidation-git-hygiene
plan: 01
subsystem: infra
tags: [agents, symlinks, gitignore, skills, documentation, tooling]

# Dependency graph
requires:
  - phase: 01-repository-archive-selective-clutter-cleanup
    provides: "Consolidated research/.archive/ layout and retired root .archive/"
provides:
  - "Canonical AGENTS.md rebuilt cleanly from tracked CLAUDE.md with centralized Scope & third-party data section"
  - "Tracked relative symlinks CLAUDE.md -> AGENTS.md, GEMINI.md -> AGENTS.md, and .claude/skills -> ../.agents/skills"
  - "Canonical .agents/skills/ (cleanup, use-vagcan + vagcan-dir.md) with preserved .claude/settings.json hook"
  - "Updated .gitignore tracking !.claude/skills (no trailing slash), .agents/*, and !.agents/skills/"
  - "research/tools/skill-commands.py scanning .agents/skills/*/SKILL.md with non-empty match assertion"
  - "Zero stale CLAUDE.md references across build, CI, docs, research, tests, and crates outside .planning/ and todo/"
affects:
  - 02-02-refusal-clutter-purge
  - 02-03-git-hygiene
  - 03-todo-to-gsd-migration
  - 05-documentation-overhaul

actuals:
  tokens: 43742
  tasks: 3
  commits: 3
plan_head_before: 8eba04cdd7224541d603e6f40f9847426d749b62
plan_head_after: 3fd3d76e9b893f1fad0291e7bd08659728e0d286

tech-stack:
  added: []
  patterns:
    - "Canonical AGENTS.md with relative symlinks for Claude and Gemini runtimes"
    - "Canonical .agents/skills/ with relative .claude/skills -> ../.agents/skills symlink and trailing-slash-free !.claude/skills gitignore rule"
    - "Non-empty glob assertion in research/tools/skill-commands.py"

key-files:
  created:
    - AGENTS.md
  modified:
    - CLAUDE.md
    - GEMINI.md
    - .agents/skills/cleanup/SKILL.md
    - .agents/skills/use-vagcan/SKILL.md
    - .agents/skills/use-vagcan/vagcan-dir.md
    - .claude/skills
    - .gitignore
    - research/tools/skill-commands.py
    - justfile
    - .github/workflows/ci.yml
    - crates/dash/vag-dash-fw/ram-budget.sh
    - ARCHITECTURE.md
    - docs/virtual-car.md
    - tests/e2e/demo/streams.toml

key-decisions:
  - "Rebuilt AGENTS.md strictly from tracked CLAUDE.md and moved tracked .claude/skills/* via git mv, discarding untracked .Codex-corrupted files"
  - "Centralized third-party proprietary data and out-of-scope binary reverse-engineering rules in AGENTS.md ## Scope & third-party data (MANDATORY)"
  - "Used trailing-slash-free !.claude/skills in .gitignore so git tracks the symlink while keeping .claude/settings.json tracked and .agents/* scratch state ignored"

patterns-established:
  - "Multi-runtime instruction canonicalization: AGENTS.md as sole source of truth, CLAUDE.md and GEMINI.md as relative symlinks"
  - "Skill path verification: skill-commands.py fails non-zero when .agents/skills/*/SKILL.md matches 0 files"

requirements-completed:
  - AGNT-01
  - AGNT-02
  - AGNT-03

coverage:
  - id: D1
    description: "Canonical AGENTS.md rebuilt cleanly from tracked CLAUDE.md with centralized Scope & third-party data section, .planning/ and research/.archive/ paths, accurate .claude/settings.json hook note, and zero bulk-rename corruption"
    requirement: "AGNT-01"
    verification:
      - kind: other
        ref: "Task 1 python3 verification asserting regular file, zero .Codex/Codex Fable/Codex-Session tokens, Scope section, .claude/settings.json, research/.archive/, .planning/, and zero CLAUDE.md self-references"
        status: pass
    human_judgment: false
  - id: D2
    description: "Relative symlinks CLAUDE.md -> AGENTS.md, GEMINI.md -> AGENTS.md, and .claude/skills -> ../.agents/skills with canonical .agents/skills/, preserved .claude/settings.json, and updated .gitignore rules"
    requirement: "AGNT-02"
    verification:
      - kind: other
        ref: "Task 2 python3 verification + git check-ignore -q + git ls-files .claude/settings.json .claude/skills AGENTS.md CLAUDE.md GEMINI.md .agents/skills/"
        status: pass
    human_judgment: false
  - id: D3
    description: "research/tools/skill-commands.py scans .agents/skills/*/SKILL.md with non-empty assertion and passes against target/debug/vagcan; zero stale CLAUDE.md references remain outside .planning/ and todo/; formatting and source_guard pass"
    requirement: "AGNT-03"
    verification:
      - kind: integration
        ref: "python3 research/tools/skill-commands.py target/debug/vagcan (exit 0) + empty-dir invocation (exit 1)"
        status: pass
      - kind: unit
        ref: "cargo test -p vag-cli-core --test source_guard (4 passed)"
        status: pass
      - kind: other
        ref: "just fmt-check + non-workspace cargo fmt -- --check + git grep 'CLAUDE\\.md' -- ':!.planning/**' ':!todo/**' (0 hits)"
        status: pass
    human_judgment: false

duration: 8min
completed: 2026-12-04
status: complete
---

# Phase 2 Plan 01: Canonical Agent Instructions, Skills & Reference Alignment Summary

**Canonical `AGENTS.md` and `.agents/skills/` rebuilt from tracked clean sources with relative Claude/Gemini symlinks, non-empty `skill-commands.py` assertion, and repo-wide reference alignment**

## Performance

- **Duration:** 8 min
- **Started:** 2026-12-04T15:40:26Z
- **Completed:** 2026-12-04T15:48:00Z
- **Tasks:** 3
- **Files modified:** 50

## Accomplishments

- Discarded untracked `.Codex`-corrupted `AGENTS.md` and rebuilt canonical `AGENTS.md` cleanly from tracked `CLAUDE.md`, adding the centralized `## Scope & third-party data (MANDATORY)` policy, updating paths to `.planning/` and `research/.archive/`, preserving accurate `.claude/settings.json` hook docs, and symlinking both `CLAUDE.md` and `GEMINI.md` to `AGENTS.md`.
- Discarded untracked corrupted `.agents/skills/`, moved tracked skills (`cleanup/SKILL.md`, `use-vagcan/SKILL.md`, `use-vagcan/vagcan-dir.md`) via `git mv`, replaced `.claude/skills` with `../.agents/skills`, kept `.claude/settings.json` tracked, updated skill internal paths, and updated `.gitignore` with `!.claude/skills` (no trailing slash), `.agents/*`, and `!.agents/skills/`.
- Updated `research/tools/skill-commands.py` to scan `.agents/skills/*/SKILL.md` with an explicit non-empty match assertion (exiting 1 if 0 files match), verified it passes against `target/debug/vagcan` and fails in an empty temp directory, and replaced all 74 remaining `CLAUDE.md` references across 41 tracked files outside `.planning/` and `todo/` with `AGENTS.md`.

## Task Commits

Each task was committed atomically on `master` (main worktree):

1. **Task 1: Rebuild canonical `AGENTS.md` cleanly from tracked `CLAUDE.md` and symlink `CLAUDE.md` and `GEMINI.md` to it** — `6e77faaf` (`chore(02-01): rebuild canonical AGENTS.md and symlink CLAUDE.md and GEMINI.md`)
2. **Task 2: Rebuild canonical `.agents/skills/` from tracked `.claude/skills/`, symlink `.claude/skills`, and update `.gitignore`** — `dfd1eb9e` (`chore(02-01): move canonical skills to .agents/skills and symlink .claude/skills`)
3. **Task 3: Update `research/tools/skill-commands.py` with non-empty assertion, sweep tracked `CLAUDE.md` references, verify, and commit Plan 02-01** — `3fd3d76e` (`chore(02-01): align skill-commands.py and repo references to AGENTS.md`)

## Files Created/Modified

- `AGENTS.md` — Canonical multi-runtime instructions rebuilt from tracked `CLAUDE.md` with `## Scope & third-party data (MANDATORY)`, `.planning/`, and `research/.archive/` paths.
- `CLAUDE.md`, `GEMINI.md` — Relative symlinks pointing to `AGENTS.md`.
- `.agents/skills/cleanup/SKILL.md`, `.agents/skills/use-vagcan/SKILL.md`, `.agents/skills/use-vagcan/vagcan-dir.md` — Canonical skill files moved via `git mv` with updated `AGENTS.md`, `.agents/skills/`, and `research/.archive/` paths.
- `.claude/skills` — Relative symlink pointing to `../.agents/skills`.
- `.gitignore` — Updated `!.claude/skills` (no trailing slash), `.agents/*`, `!.agents/skills/`, and `AGENTS.md` comments while keeping `.claude/settings.json` tracked.
- `research/tools/skill-commands.py` — Scans `.agents/skills/*/SKILL.md` and exits 1 with an error on stderr when 0 files match.
- Build, CI, docs, tests, research, and 25 crate files (41 files total) — Updated 74 `CLAUDE.md` references to `AGENTS.md` while preserving `.claude/settings.json` hook notes and unrelated `window.claude` test strings.

## Decisions Made

None - followed plan as specified.

## Deviations from Plan

None - plan executed exactly as written.

## Issues Encountered

None.

## User Setup Required

None - no external service configuration required.

## Known Stubs

None.

## Next Phase Readiness

- Canonical `AGENTS.md` (with `## Scope & third-party data (MANDATORY)`) and `.agents/skills/` are in place and verified.
- Ready for Plan `02-02` (repo-wide refusal/proprietary clutter purge for `AGNT-05`) and Plan `02-03` (git worktree, branch, and stash cleanup for `AGNT-04`).

---
*Phase: 02-multi-runtime-agent-consolidation-git-hygiene*
*Completed: 2026-12-04*

## Self-Check: PASSED
