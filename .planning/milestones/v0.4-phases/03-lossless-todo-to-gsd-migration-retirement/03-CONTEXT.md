# Phase 3: Lossless `todo/` to GSD Migration & Retirement - Context

**Gathered:** 2026-12-04
**Status:** Ready for planning

<domain>
## Phase Boundary

Extract every dated owner decision, permanent dash invariant, unverified hardware checkpoint, open feature/bug/parked item, negative result, and command-name history record from all 17 files in `todo/` (3,051 lines) into canonical `.planning/` files (`DECISIONS.md`, `HARDWARE-CHECKPOINTS.md`, `BACKLOG.md`), `ARCHITECTURE.md`, and `research/.archive/README.md`, then delete `todo/` completely and eliminate every dead `todo/` and root `.archive/` link across the entire repository (docs, skills, research, and `crates/**` comments).

</domain>

<decisions>
## Implementation Decisions

### Shipped Design Specs vs Extracted Knowledge (GSD-01, GSD-02, GSD-03)
- **D-01:** Do **NOT** copy the ~2,400 lines of shipped `todo/dash/{04,06,13,14,15,17,18,19,20,22}` spec files into `research/.archive/`. Extract all live value into canonical destinations and delete all 17 `todo/` files (git history preserves the full original spec prose):
  - All ~38–40 dated owner decisions from `todo/README.md` → `.planning/DECISIONS.md` (verbatim with dates and provenance).
  - All permanent dash invariants from `todo/dash/README.md` (and any enduring architectural invariants from `todo/dash/*`, e.g., one-bus-three-clients arbitration, alarm hysteresis/persistence, stalk button grammar, fault-count shell) → `ARCHITECTURE.md`.
  - All ~25 unverified bench and real-car checkpoints across `todo/` (`4db21f6`/`f58678c` verification, ESC `713` silence investigation, `adaptations`, freeze frames, `dash/04`, `06`, `15`, `17`, `18`, `19`, `20`, `22`, `23`, `label-lookup/04` #11) → `.planning/HARDWARE-CHECKPOINTS.md`.
  - All unstarted features (`dash/21`, `dash/23`), parked items (`project::covering()`, BLE out of firmware build, `vag-runtime-*`), owner-decision bugs (`measure/01`, `measure/02`, `label-lookup/04`), and deferred `CONCERNS.md` initiatives → `.planning/BACKLOG.md`.
  - Negative results ("Do not retry") and command-name history from `todo/README.md` → `research/.archive/README.md`.

### Complete Link Retirement Including `crates/**` Comments (GSD-04)
- **D-02:** Update ALL `todo/` (and any remaining root `.archive/`) references across the **entire repository** — not only `AGENTS.md`, `ARCHITECTURE.md`, `README.md`, `.agents/skills/`, and `docs/`, but also all ~90 comments across 46 Rust files in `crates/**` and all remaining `research/**` files — so `git grep 'todo/' -- ':!.planning/**'` returns **0**.
  - Replace code comments referencing `todo/dash/14 §3` / `todo/dash/19` / etc. with accurate pointers to `ARCHITECTURE.md`, `.planning/DECISIONS.md`, `.planning/HARDWARE-CHECKPOINTS.md`, `.planning/BACKLOG.md`, or concise plain-English statements of the invariant itself (never leaving dead `todo/` paths).
  - Run `just fmt-check` (workspace + `crates/dash/vag-dash-fw` + `research/dash/host`) and `cargo test --workspace` (plus `just e2e`) after updating Rust comments.

### Skill Alignment (`cleanup/SKILL.md`)
- **D-03:** Update `.agents/skills/cleanup/SKILL.md` (all 10 `todo/` references and any `.archive/tasks/` references) so the cleanup skill operates natively against `.planning/` (`ROADMAP.md`, `STATE.md`, `DECISIONS.md`, `HARDWARE-CHECKPOINTS.md`, `BACKLOG.md`) and `research/.archive/`.

### AGNT-05 Compliance Carry-Forward
- **D-04:** Ensure none of the newly created `.planning/` files or migrated sections in `ARCHITECTURE.md` / `research/.archive/README.md` re-introduce scattered policy/refusal/RE boilerplate outside `AGENTS.md`.

### the agent's Discretion
- Exact grouping and formatting of `.planning/DECISIONS.md`, `.planning/HARDWARE-CHECKPOINTS.md`, and `.planning/BACKLOG.md` (clean markdown tables / checklists with dates, source provenance, and status).
- Exact wave split across plans (e.g., Plan 03-01 to read all 17 `todo/` files and write `.planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md` + update `ARCHITECTURE.md` and `research/.archive/README.md`; Plan 03-02 to delete `todo/` and sweep all `todo/` & root `.archive/` links across docs, skills, `research/`, and `crates/**`).

</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Project & Planning
- `.planning/ROADMAP.md` — Phase 3 goal, requirements (`GSD-01..04`), and 4 success criteria
- `.planning/REQUIREMENTS.md` — Detailed definitions of `GSD-01` through `GSD-04`
- `.planning/codebase/CONCERNS.md` — Deferred initiatives to include in `.planning/BACKLOG.md`
- `.planning/research/ARCHITECTURE.md` — Migration mapping from `todo/` to `.planning/` & `ARCHITECTURE.md`

### Source Files to Migrate (all 17 files in `todo/`)
- `todo/README.md` (349 lines) — Owner decisions, negative results, command-name history, parked items
- `todo/dash/README.md` (74 lines) — Permanent dash invariants
- `todo/dash/{04-alarms,06-car-and-bench,13-screens,14-one-bus-three-clients,15-enclosure,17-bench-ble-usb,18-setpoints-and-drift,19-stalk-and-stopwatch,20-fault-count,21-runs-in-flash,22-oled,23-power-consumption}.md`
- `todo/label-lookup/04-vcds-follow-ups.md`
- `todo/measure/{01-pedal-at-rest,02-cross-check-tracks}.md`

### Destination & Reference Files
- `ARCHITECTURE.md` — Receives permanent dash invariants from `todo/dash/README.md` (and `todo/` ref updates)
- `research/.archive/README.md` — Receives negative results and command-name history from `todo/README.md`
- `.agents/skills/cleanup/SKILL.md` — Updated from `todo/` workflow to `.planning/` workflow
- `AGENTS.md`, `README.md`, `research/**`, `crates/**` — All `todo/` and root `.archive/` references cleaned

</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Assets
- `research/.archive/README.md` already has a `## Do not retry` section — negative results from `todo/README.md` merge cleanly into it without duplication.
- `ARCHITECTURE.md` already has a dash architecture section where permanent invariants from `todo/dash/README.md` belong naturally.

### Established Patterns
- Every commit uses Conventional Commits with an impersonal subject and ends with `Assisted-By: Gemini 4 Neon <noreply@google.com>` (never `Co-Authored-By:`).
- `crates/dash/vag-dash-fw` and `research/dash/host` are excluded from the workspace — any Rust comment edits inside them MUST be formatted with `cargo fmt` inside their own directories and verified with `cargo fmt -- --check` (alongside root `just fmt-check`).
- Remember `crates/cli/vag-cli-diag/tests/levels.rs:527` has a pre-existing failure from `e5715b14` (tracked for Phase 4); test touched crates cleanly (`cargo test --workspace --no-fail-fast` or per-crate + `just e2e` + `just fw-check`).

### Integration Points
- Phase 4 will reference `.planning/BACKLOG.md` / `.planning/HARDWARE-CHECKPOINTS.md` where needed and fix `levels.rs:527` along with the vehicle-safety gaps.
- Phase 5 will update `README.md` fully, referencing `.planning/ROADMAP.md` (with zero `todo/` mentions left anywhere).

</code_context>

<specifics>
## Specific Ideas

- Verify ZERO `todo/` hits outside `.planning/`: `git grep 'todo/' -- ':!.planning/**'` == 0.
- Verify ZERO root `.archive/` hits outside `.planning/` (i.e. `.archive/` not preceded by `research/`): check across `AGENTS.md`, `ARCHITECTURE.md`, `README.md`, `.agents/skills/`, `docs/`, `research/`, and `crates/`.
- Verify `python3 research/tools/skill-commands.py target/debug/vagcan` still passes after updating `.agents/skills/cleanup/SKILL.md`.
- Verify `just fmt-check`, `cargo fmt -- --check` in `crates/dash/vag-dash-fw` and `research/dash/host`, and `just fw-check` pass after editing comments in `crates/dash/vag-dash-fw/`.

</specifics>

<deferred>
## Deferred Ideas

None — discussion stayed within phase scope.

</deferred>

---

*Phase: 03-lossless-todo-to-gsd-migration-retirement*
*Context gathered: 2026-12-04*
