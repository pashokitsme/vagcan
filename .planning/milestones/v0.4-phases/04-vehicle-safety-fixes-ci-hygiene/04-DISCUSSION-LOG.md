# Phase 4: Vehicle-Safety Fixes & CI Hygiene - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in CONTEXT.md — this log preserves the alternatives considered.

**Date:** 2026-12-04
**Phase:** 04-vehicle-safety-fixes-ci-hygiene
**Areas discussed:** Pre-existing `tests/levels.rs:527` failure, `research/dash/bench.sh` reflash prompt UX

---

## Pre-existing Failure in `crates/cli/vag-cli-diag/tests/levels.rs:527`

| Option | Description | Selected |
|--------|-------------|----------|
| Fix stale assertion in `levels.rs:527` to match `e5715b14` output format | Enables 100% green `just check` | ✓ |
| Leave `levels.rs:527` in backlog | Would keep `just test` / `just check` failing | |

**User's choice:** Fix `levels.rs:527` in Phase 4 so `just check` passes 100% green.

---

## Interactive Reflash Prompt in `research/dash/bench.sh`

| Option | Description | Selected |
|--------|-------------|----------|
| `[d]ash / [s]lcan / [N]o` (default `N`, non-blocking without TTY) | Supports both safe car images without accidental flashing | ✓ |
| `Reflash 'dash' now? [y/N]` (default `N`, non-blocking without TTY) | Single-image prompt | |

**User's choice:** `[d]ash / [s]lcan / [N]o` with default `N` and TTY guard.
