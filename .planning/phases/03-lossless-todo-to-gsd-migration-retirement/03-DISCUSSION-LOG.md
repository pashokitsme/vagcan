# Phase 3: Lossless `todo/` to GSD Migration & Retirement - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in CONTEXT.md — this log preserves the alternatives considered.

**Date:** 2026-12-04
**Phase:** 03-lossless-todo-to-gsd-migration-retirement
**Areas discussed:** Shipped `todo/dash/*` specs retention, `todo/` links in `crates/**`, `cleanup/SKILL.md` update

---

## Shipped `todo/dash/*` Design Specs (~2,400 lines)

| Option | Description | Selected |
|--------|-------------|----------|
| Move shipped specs into `research/.archive/dash-design/` | Keep full prose files alongside extracted checkpoints/backlog | |
| Extract only decisions, invariants, checkpoints, backlog & negative results into `.planning/` / `ARCHITECTURE.md` / `research/.archive/README.md` and delete the spec files | Avoids bloating `research/.archive/`; git history retains full original prose | ✓ |

**User's choice:** Extract live value into `.planning/` + `ARCHITECTURE.md` + `research/.archive/README.md` and delete the shipped spec files.

---

## `todo/` References in `crates/**` (~90 comments across 46 files)

| Option | Description | Selected |
|--------|-------------|----------|
| Update `todo/` links everywhere including `crates/**` and `research/**` | Zero dead `todo/` links repo-wide | ✓ |
| Update only docs and skills, leave `crates/**` comments as-is | Smaller diff in Rust files | |

**User's choice:** Update `todo/` links everywhere including `crates/**` and `research/**` so zero dead `todo/` paths remain outside `.planning/`.

---

## `.agents/skills/cleanup/SKILL.md`

| Option | Description | Selected |
|--------|-------------|----------|
| Update `cleanup/SKILL.md` natively to `.planning/` + `research/.archive/` | Preserves full cleanup checklist aligned to GSD | ✓ |
| Strip down to minimal wrapper around GSD | Drops legacy checklist steps | |

**User's choice:** Update `cleanup/SKILL.md` to operate against `.planning/` and `research/.archive/`.
