# Phase 2: Multi-Runtime Agent Consolidation & Git Hygiene - Context

**Gathered:** 2026-12-04
**Status:** Ready for planning

<domain>
## Phase Boundary

Consolidate all agent instructions and skills onto canonical `AGENTS.md` + `.agents/skills/` with symlinks for Claude and Gemini runtimes, centralize third-party/proprietary data & out-of-scope reverse-engineering boundaries into a single `AGENTS.md` section while purging scattered refusal/clean-room/proprietary disclaimers repo-wide (`AGNT-05`), align `skill-commands.py` and tracked references to canonical paths, and clean stale git worktrees, branches, and stashes in the main worktree.

</domain>

<decisions>
## Implementation Decisions

### Canonical Agent Instructions & Symlinks (AGNT-01, AGNT-02)
- **D-01:** Rebuild canonical `AGENTS.md` cleanly from tracked `CLAUDE.md` (discarding the untracked `.Codex`/`Codex Fable`-corrupted `AGENTS.md`), updating paths to `.planning/` and `research/.archive/`, and adding one centralized `## Scope & third-party data (MANDATORY)` section.
- **D-02:** Replace both `CLAUDE.md` and `GEMINI.md` with relative symlinks (`CLAUDE.md -> AGENTS.md`, `GEMINI.md -> AGENTS.md`) so every runtime reads one identical canonical file with zero drift.
- **D-03:** Rebuild canonical `.agents/skills/` cleanly from tracked `.claude/skills/` (`cleanup`, `use-vagcan`, discarding the untracked `.Codex`-corrupted copies in `.agents/skills/`), replace `.claude/skills` with a relative symlink `.claude/skills -> ../.agents/skills`, keep `.claude/settings.json` tracked (`PostToolUse` `rustfmt --edition 2024`), and update `.gitignore` (`!.claude/skills` with NO trailing slash, `.agents/*`, `!.agents/skills/`).

### Skill Verification & Reference Alignment (AGNT-03)
- **D-04:** Keep `research/tools/skill-commands.py`, update it to scan `.agents/skills/*/SKILL.md` with an explicit non-empty match assertion (exiting non-zero if 0 files match), and verify it passes against a built `vagcan` binary.
- **D-05:** Update stale `CLAUDE.md`/`.claude/` references across `justfile`, `.github/workflows/ci.yml`, `crates/dash/vag-dash-fw/ram-budget.sh`, `ARCHITECTURE.md`, `docs/`, `.agents/skills/`, and `crates/` comments (preserving accurate references to `.claude/settings.json` where specifically describing Claude Code's hook).

### Git Worktrees, Branches & Stashes (AGNT-04)
- **D-06:** Prune all 3 prunable worktrees (`.worktrees/flash`, `.worktrees/rod-shifted`, `.worktrees/vcds-ladder`) via `git worktree prune` before deleting branches.
- **D-07:** Delete all merged `worktree-agent-*` branches and verified squash-merged PR branches.
- **D-08:** Cherry-pick `2e50a331` (`fix/vcds-file-ladder`, +82 lines of `§6c` documentation in `research/vcds-registry/README.md`) onto `master` and delete `fix/vcds-file-ladder`.
- **D-09:** Delete `feat/rod-shifted-poc` (its research writeup is already merged on `master`).
- **D-10:** Drop both obsolete stashes (`stash@{0}` and `stash@{1}`).

### Centralized Scope Boundary & Refusal-Clutter Purge (AGNT-05)
- **D-11:** Consolidate all proprietary-data / non-redistribution / out-of-scope reverse-engineering rules into **one** concise section in canonical `AGENTS.md` (`## Scope & third-party data (MANDATORY)`): third-party proprietary files and binaries (VCDS / ODIS) are never committed or redistributed, reverse engineering third-party binaries is out of scope, and runtime diagnostic data lives locally under `~/.vagcan/`.
- **D-12:** Remove scattered refusal language, "clean-room interop", "legal / policy" caveats, "no proprietary data / not proprietary data" fixture annotations, and "may not be redistributed / no reverse engineering / disassembling VCDS" disclaimers across:
  - `.gitignore` and `research/vcds-registry/.gitignore` (keep ignore patterns; make comments purely descriptive without redistribution lecturing)
  - `setup.sh`
  - `ARCHITECTURE.md`
  - `crates/**` comments, docstrings, READMEs (`crates/data/vag-data-labels/README.md`, `crates/data/vag-data-labels/src/{clb,label_files,mwb,obd,odis/mod,rod/mod}.rs`, `crates/data/vag-data-labels/benches/lookup.rs`, `crates/data/vag-data-db/src/lib.rs`, `crates/cli/vag-cli-core/src/{datadir,missing}.rs`, `crates/cli/vag-cli-diag/src/setup/mod.rs`, `crates/cli/vag-cli/src/{main,overview}.rs`, `crates/dash/vag-dash-fw/build.rs`) — verifying every unit/CLI/e2e test stays green (check any test asserting on `overview.rs` wording before rewording!)
  - `research/new-cars/{rod-mask-direct.md,labels.md,transport.md}` (remove `### Caveat — legal / policy`, legal/circumvention/disassembly hedging while keeping technical facts)
  - `research/.archive/` (clean refusal blocks like `vcds-rus-crack.md` `Decision: do NOT implement... circumvention... out of scope`, `vag-hex-framing.md` "Clean-room interop only", and `clb-crack/*.py` "Clean-room interop / No server, no circumvention / out of scope" headers while keeping factual technical findings).

### the agent's Discretion
- Exact concise phrasing of `AGENTS.md` `## Scope & third-party data (MANDATORY)` and replacement technical comments in `crates/` and `.gitignore`.
- Exact wave split across plans (e.g., Plan 02-01 for `AGENTS.md`/symlinks/skills/`skill-commands.py` + ref updates, Plan 02-02 for `AGNT-05` refusal/proprietary clutter purge, Plan 02-03 for git worktree/branch/stash cleanup).

</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Project & Planning
- `.planning/ROADMAP.md` — Phase 2 goal, requirements (`AGNT-01..05`), and 5 success criteria
- `.planning/REQUIREMENTS.md` — Detailed definitions of `AGNT-01` through `AGNT-05`
- `.planning/research/ARCHITECTURE.md` — Agent config consolidation layout and `.gitignore` symlink rules
- `.planning/research/PITFALLS.md` — Pitfalls #2 (`.Codex` corrupted untracked `AGENTS.md`/`.agents/`), #3 (`!.claude/skills` trailing-slash symlink bug & `skill-commands.py` empty-glob silent pass), #4 (branch deletion / squash-merge verification / prunable worktrees)

### Key Repository Files
- `CLAUDE.md` — Tracked authoritative source to rebuild canonical `AGENTS.md` from
- `.claude/skills/` — Tracked authoritative skills (`cleanup/`, `use-vagcan/`) to rebuild `.agents/skills/` from
- `.claude/settings.json` — Must remain tracked (`PostToolUse` `rustfmt --edition 2024`)
- `.gitignore` — Lines 6–38 (`.claude/*`, `!.claude/skills`, `.agents/*`, `!.agents/skills/`, plus cleaning proprietary comments)
- `research/tools/skill-commands.py` — Skill CLI verifier to update for `.agents/skills/*/SKILL.md`

</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Assets
- Tracked `CLAUDE.md` and `.claude/skills/` are uncorrupted in git `HEAD`; untracked `AGENTS.md` and `.agents/` have bulk `Claude -> Codex` corruption and must be overwritten from tracked sources.
- `just fmt-check`, `cargo test --workspace`, and `just e2e` validate any Rust comment/string changes in `crates/` (especially `crates/cli/vag-cli/src/overview.rs` and `main.rs`).

### Established Patterns
- `.gitignore` must use `!.claude/skills` (NO trailing slash) for a symlink so git tracks the symlink itself, alongside `.agents/*` and `!.agents/skills/`.
- Every commit uses Conventional Commits with an impersonal subject and ends with `Assisted-By: Gemini 4 Neon <noreply@google.com>` (never `Co-Authored-By:`).
- `research/tools/skill-commands.py` runs against a non-test `vagcan` binary (`cargo build -p vag-cli` → `target/debug/vagcan`).

### Integration Points
- Phase 3 will delete `todo/` and update any remaining `todo/` mentions in `AGENTS.md` / `.agents/skills/`; Phase 2 should already point `AGENTS.md` project layout/workflow to `.planning/` and `research/.archive/` without breaking anything Phase 3 migrates.

</code_context>

<specifics>
## Specific Ideas

- When cleaning `crates/cli/vag-cli/src/overview.rs` line 558 and `crates/cli/vag-cli/src/main.rs` line 430, check all tests (`cargo test -p vag-cli` and `just e2e`) to verify no golden snapshot breaks or update any affected prose test intentionally.
- Verify `git branch` after cleanup leaves only `master`, `git worktree list` shows only the main worktree, and `git stash list` is empty.
- Verify `python3 research/tools/skill-commands.py target/debug/vagcan` exits 0 and prints the resolved commands.
- After `AGNT-05` cleanup, run a repo-wide `rg` check confirming zero stray `clean-room`, `Caveat — legal / policy`, `do NOT implement or reconstruct the loader`, `not proprietary data`, `no proprietary data`, or scattered `may not be redistributed` lines remain outside canonical `AGENTS.md`.

</specifics>

<deferred>
## Deferred Ideas

None — discussion stayed within phase scope.

</deferred>

---

*Phase: 02-multi-runtime-agent-consolidation-git-hygiene*
*Context gathered: 2026-12-04*
