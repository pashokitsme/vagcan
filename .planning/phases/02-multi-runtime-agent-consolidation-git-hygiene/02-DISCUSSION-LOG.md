# Phase 2: Multi-Runtime Agent Consolidation & Git Hygiene - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in CONTEXT.md — this log preserves the alternatives considered.

**Date:** 2026-12-04
**Phase:** 02-multi-runtime-agent-consolidation-git-hygiene
**Areas discussed:** `skill-commands.py`, `CLAUDE.md`/`GEMINI.md` linking, Unmerged branches, Old stashes, Scope boundary & refusal-clutter purge (`AGNT-05`)

---

## `research/tools/skill-commands.py`

| Option | Description | Selected |
|--------|-------------|----------|
| Keep and update to `.agents/skills/*/SKILL.md` with non-empty match assertion | Guards skills against CLI drift | ✓ |
| Delete `skill-commands.py` | Remove script and references | |

**User's choice:** Keep and update with non-empty match assertion.

---

## `CLAUDE.md` and `GEMINI.md` Linking

| Option | Description | Selected |
|--------|-------------|----------|
| `CLAUDE.md -> AGENTS.md` symlink, `GEMINI.md` thin wrapper | Keep GSD blocks in `GEMINI.md` | |
| Symlinks for both (`CLAUDE.md -> AGENTS.md`, `GEMINI.md -> AGENTS.md`) | Single canonical file with zero drift | ✓ |
| Thin wrappers with `@./AGENTS.md` for both | Avoid symlinks | |

**User's choice:** Symlinks for both (`CLAUDE.md -> AGENTS.md` and `GEMINI.md -> AGENTS.md`).

---

## Unmerged Branches (`feat/rod-shifted-poc`, `fix/vcds-file-ladder`)

| Option | Description | Selected |
|--------|-------------|----------|
| Cherry-pick `2e50a331` (`fix/vcds-file-ladder`) onto `master` and delete both branches | Preserves §6c docs; drops already-documented PoC branch | ✓ |
| Cherry-pick `fix/vcds-file-ladder`, keep `feat/rod-shifted-poc` | Preserve PoC branch | |
| Keep both branches | Only prune merged branches | |
| Delete both branches | Drop §6c doc commit too | |

**User's choice:** Cherry-pick `2e50a331` (`fix/vcds-file-ladder`) onto `master` and delete both `fix/vcds-file-ladder` and `feat/rod-shifted-poc`.

---

## Old Stashes (`stash@{0}`, `stash@{1}`)

| Option | Description | Selected |
|--------|-------------|----------|
| Drop both `stash@{0}` and `stash@{1}` | Both are obsolete pre-restructure diffs | ✓ |
| Keep `stash@{0}`, drop `stash@{1}` | Preserve README diff | |
| Keep both | Leave stashes intact | |

**User's choice:** Drop both stashes.

---

## Centralized Scope Boundary & Refusal-Clutter Purge (`AGNT-05`)

| Option | Description | Selected |
|--------|-------------|----------|
| Clean refusal/clean-room/legal/proprietary boilerplate everywhere including `research/.archive/` (preserving factual findings), centralize rule in `AGENTS.md` | One scope section in `AGENTS.md`, clean repo everywhere | ✓ |
| Delete old crack/refusal archive files entirely | Remove `vcds-rus-crack.md`, `clone-crypto.md` | |
| Clean only active code/docs, skip `research/.archive/` | Leave archived notes untouched | |

**User's choice:** Clean everywhere including `research/.archive/` while preserving technical facts; centralize scope boundary in `AGENTS.md`.
