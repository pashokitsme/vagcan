---
phase: 03-lossless-todo-to-gsd-migration-retirement
verified: 2026-12-04T17:39:52Z
status: passed
score: 6/6 must-haves verified
covered_files:
  - .agents/skills/cleanup/SKILL.md
  - .planning/BACKLOG.md
  - .planning/DECISIONS.md
  - .planning/HARDWARE-CHECKPOINTS.md
  - .planning/phases/03-lossless-todo-to-gsd-migration-retirement/03-01-PLAN.md
  - .planning/phases/03-lossless-todo-to-gsd-migration-retirement/03-01-SUMMARY.md
  - .planning/phases/03-lossless-todo-to-gsd-migration-retirement/03-02-PLAN.md
  - .planning/phases/03-lossless-todo-to-gsd-migration-retirement/03-02-SUMMARY.md
  - .planning/phases/03-lossless-todo-to-gsd-migration-retirement/03-03-PLAN.md
  - .planning/phases/03-lossless-todo-to-gsd-migration-retirement/03-03-SUMMARY.md
  - AGENTS.md
  - ARCHITECTURE.md
  - README.md
  - crates/cli/vag-cli-core/src/dash.rs
  - crates/dash/vag-dash-fw/src/bin/dash.rs
  - crates/data/vag-data-labels/src/rod/mod.rs
  - research/.archive/README.md
  - research/vcds-registry/README.md
covered_digest: "v4:sha256:fdcd3d0f5771b9e74a24f2be22d0084fb73548dcb71ba55f6d1c942fc0f6ca28"
behavior_unverified: 0
overrides_applied: 0
---

# Phase 3: Lossless `todo/` to GSD Migration & Retirement Verification Report

**Phase Goal:** Every owner decision, unverified hardware checkpoint, open task, and historical design record from `todo/` resides in its canonical `.planning/`, `ARCHITECTURE.md`, or `research/.archive/` destination, and `todo/` is completely deleted with zero dead links.
**Verified:** 2026-12-04T17:39:52Z
**Status:** passed
**Re-verification:** No — initial verification

## Goal Achievement

### Observable Truths

| # | Truth | Status | Evidence |
| --- | --- | --- | --- |
| 1 | `.planning/DECISIONS.md` preserves all dated owner decisions from `todo/README.md` verbatim with provenance (plus dated dash decisions), and permanent dash invariants from `todo/dash/README.md` are folded into `ARCHITECTURE.md` (GSD-01) | ✓ VERIFIED | Automated comparison against pre-Phase-3 `git show c6788c03:todo/README.md` confirmed 40/40 original owner decision rows preserved verbatim (0 missing, including superseded 2026-09-28 row) plus 14 additional dated decisions from retired `todo/dash/*` and prose (54 total rows). `ARCHITECTURE.md` (`## The dash`, lines 600–790) contains all 5 permanent rules from `todo/dash/README.md` ("Rules that stay") and enduring architectural invariants (`Planner`, `Budget::timing_yields_to_floor`, 2.5 s alarm hold + `BLINK_MS`, dual-witness OFF-only stalk gate + `STALE_CLOSE_MS`, 64-unit / VW-block fault count, schema 3 `plan_id`, SSD1322 `B3 F1`). |
| 2 | `.planning/HARDWARE-CHECKPOINTS.md` consolidates all ≥25 unverified bench and real-car checkpoints (including `4db21f6`/`f58678c` verification, ESC `713` silence investigation, `adaptations`, freeze frames, `dash/04`–`23`, and `label-lookup/04` #11) (GSD-02) | ✓ VERIFIED | `.planning/HARDWARE-CHECKPOINTS.md` contains 36 `- [ ]` verification checkboxes across bench (6) and reference-car (30) sections plus the flashed hardware baseline (`4db21f6`, `f58678c`, pending `76d4b42d0af5a787`, OLED wiring `365c21e`). All required checkpoints (`4db21f6`, `f58678c`, ESC `713` silence, `adaptations`, freeze frames, `dash/04`, `06`, `15`, `17`, `18`, `19`, `20`, `22`, `23`, reverse-gear discrepancy, `label-lookup/04` #11 `22D2`) verified present. |
| 3 | `.planning/BACKLOG.md` captures `dash/21`, `dash/23`, parked items (`project::covering()`, BLE out of firmware build, `vag-runtime-*`), owner-decision bugs (`measure/01`, `measure/02`, `label-lookup/04`), and deferred `CONCERNS.md` initiatives; `research/.archive/README.md` holds negative results (`## Do not retry`) and command-name history; zero shipped `todo/dash/*` spec files were copied into `research/.archive/` (GSD-03, D-01) | ✓ VERIFIED | `.planning/BACKLOG.md` verified to contain all unstarted features (`dash/21`, `dash/23`, `dash/22`, `dash/13`), owner-decision bugs (`measure/01`, `measure/02`, `label-lookup/04` open items), parked designs (`project::covering()`, BLE stack out of firmware build, `vag-runtime-*`, `TTTEXT2.ROD`, per-car unit pairing cache), deferred `CONCERNS.md` initiatives (`29-bit`, `04A3`, `ListenOnly`, `esp-hal 1.x`, `need_rows!()`), and Phase 4 traceability table. `research/.archive/README.md` contains merged `## Do not retry` entries (HEX clone, shifted `.rod` with PR #40 correction, overturned `RM.rod`, OBD-II Mode 01, `MUX.rod`, `RD.rod`) and `## Command names in older documents`. `git ls-files research/.archive/` confirmed 0 shipped `todo/dash/*` spec files copied (D-01). |
| 4 | `todo/` (all 17 files) is deleted completely and a binary-safe repository-wide scan outside `.planning/**` finds 0 `todo/` hits, 0 unprefixed root `.archive/` hits (`(?<!research/)\.archive/`), 0 `../.archive/` hits, and 0 `research/research/.archive/` hits (GSD-04, D-02) | ✓ VERIFIED | Confirmed all 17 pre-Phase-3 files at `c6788c03:todo/` are absent on disk (`os.path.exists("todo") == False`) and absent from `git ls-files todo/` (`[]`). Binary-safe Python scan across all tracked non-binary files outside `.planning/**` (including `AGENTS.md`, `ARCHITECTURE.md`, `README.md`, `.agents/skills/`, `docs/`, `research/**`, and all 80 updated Rust files in `crates/**`) returned strictly 0 `todo/` hits, 0 `(?<!research/)\.archive/` hits, 0 `../.archive/` hits, and 0 `research/research/.archive/` hits. |
| 5 | `.agents/skills/cleanup/SKILL.md` aligns natively to `.planning/` & `research/.archive/` and `python3 research/tools/skill-commands.py target/debug/vagcan` exits 0 (D-03) | ✓ VERIFIED | Inspected `.agents/skills/cleanup/SKILL.md` (430 lines): all consolidation phases, routing table, historical rules, and deliverables target `.planning/{ROADMAP,STATE,DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md` and `research/.archive/` with 0 `todo/` or bare `.archive/` references. `CLAUDE.md`, `GEMINI.md`, and `.claude/skills` symlinks remain intact. `python3 research/tools/skill-commands.py target/debug/vagcan` exited 0 across all 15 CLI invocations. |
| 6 | Zero scattered AGNT-05 policy disclaimers in Phase 3 docs (D-04), all three rustfmt checks pass with `research/dash/host/target/` absent, Plan 03-03 edits are strictly comment-only with clean workspace build, and all Phase 3 commits follow impersonal Conventional Commits with `Assisted-By: Gemini 4 Neon <noreply@google.com>` and zero `Co-Authored-By:` | ✓ VERIFIED | D-04 regex scan across all 7 Phase 3 docs returned 0 hits. `just fmt-check`, `(cd crates/dash/vag-dash-fw && cargo fmt -- --check)`, and `(cd research/dash/host && cargo fmt -- --check)` exited 0 with `test ! -e research/dash/host/target` passing. Diff inspection of `ede77fbf..bb11a998 -- crates/` confirmed 0 non-comment lines changed; `cargo check --workspace` exited 0 (0 errors). Git audit of all 11 commits in `c6788c03..HEAD` confirmed 11/11 Conventional Commits, 0 personal subjects, 11/11 `Assisted-By: Gemini 4 Neon <noreply@google.com>`, and 0 `Co-Authored-By:`. |

**Score:** 6/6 truths verified (0 present, behavior-unverified)

### Required Artifacts

All 12 declared `must_haves.artifacts` across `03-01-PLAN.md` (5), `03-02-PLAN.md` (4), and `03-03-PLAN.md` (3) passed `gsd-tools query verify.artifacts` (12/12 `passed: true`, 0 issues).

| Artifact | Expected | Status | Details |
| --- | --- | --- | --- |
| `.planning/DECISIONS.md` | Verbatim ledger of dated owner decisions migrated from `todo/README.md` and `todo/dash/*` | ✓ VERIFIED | 71 lines; 40 verbatim `todo/README.md` rows + 14 dated task-record decisions (54 total); contains `## Decisions (owner)` |
| `.planning/HARDWARE-CHECKPOINTS.md` | Consolidated bench and real-vehicle verification checklist across all 17 `todo/` files | ✓ VERIFIED | 91 lines; hardware baseline + 36 `- [ ]` checkboxes covering bench, `4db21f6`/`f58678c`, ESC `713`, `adaptations`, freeze frames, `dash/04`–`23`, and `22D2` |
| `.planning/BACKLOG.md` | Unstarted features, parked designs, owner-decision bugs, and deferred `CONCERNS.md` initiatives | ✓ VERIFIED | 120 lines; covers `dash/21`, `dash/23`, `dash/22`, `dash/13`, `measure/01`, `measure/02`, `label-lookup/04`, parked designs, deferred `CONCERNS.md`, and Phase 4 traceability |
| `ARCHITECTURE.md` | Updated system architecture with permanent dash invariants and canonical `.planning/` + `research/.archive/` links | ✓ VERIFIED | 830 lines; contains all 5 permanent dash rules (`No invented data`, etc.), enduring dash invariants, and 0 legacy `todo/` or unprefixed `.archive/` links |
| `research/.archive/README.md` | Archived research index with merged negative results and command-name history table | ✓ VERIFIED | 190 lines; contains merged `## Do not retry` and `## Command names in older documents`; 0 shipped `todo/dash/*` specs copied |
| `AGENTS.md` | Canonical agent instructions pointing to `.planning/` and `research/.archive/` | ✓ VERIFIED | `verify.artifacts` passed; contains `.planning/DECISIONS.md`; 0 `todo/` or unprefixed `.archive/` hits; `CLAUDE.md`/`GEMINI.md` symlinks valid |
| `README.md` | Top-level README pointing Roadmap Details to `.planning/ROADMAP.md` | ✓ VERIFIED | `verify.artifacts` passed; contains `.planning/ROADMAP.md`; 0 `todo/` or unprefixed `.archive/` hits |
| `.agents/skills/cleanup/SKILL.md` | Cleanup skill aligned to `.planning/` and `research/.archive/` | ✓ VERIFIED | 430 lines; verified against `target/debug/vagcan` via `skill-commands.py` (15/15 commands) |
| `research/vcds-registry/README.md` | Active VCDS registry research with updated `research/.archive/` paths | ✓ VERIFIED | `verify.artifacts` passed; contains `research/.archive/labels/`; 0 legacy links across all 44 updated `research/**` files |
| `crates/cli/vag-cli-core/src/dash.rs` | Dash plan generator with comment pointers updated to `ARCHITECTURE.md` and `.planning/` | ✓ VERIFIED | `verify.artifacts` passed; comment-only edits; rustfmt-clean |
| `crates/dash/vag-dash-fw/src/bin/dash.rs` | Firmware main binary with comment pointers updated and rustfmt-clean | ✓ VERIFIED | `verify.artifacts` passed; comment-only edits; `crates/dash/vag-dash-fw` `cargo fmt -- --check` passed |
| `crates/data/vag-data-labels/src/rod/mod.rs` | ROD decoder with all 13 legacy `.archive/research/` comments updated to `research/.archive/` | ✓ VERIFIED | `verify.artifacts` passed; comment-only edits; rustfmt-clean |

### Key Link Verification

All 8 declared `must_haves.key_links` across `03-01-PLAN.md` (3), `03-02-PLAN.md` (3), and `03-03-PLAN.md` (2) passed `gsd-tools query verify.key-links` (8/8 `verified: true`).

| From | To | Via | Status | Details |
| --- | --- | --- | --- | --- |
| `ARCHITECTURE.md` | `.planning/ROADMAP.md` | Start-here pointer replacing legacy `todo/README.md` link | ✓ WIRED | Pattern `\.planning/ROADMAP\.md` found in `ARCHITECTURE.md` |
| `ARCHITECTURE.md` | `research/.archive/labels/` | Updated label-format writeup references | ✓ WIRED | Pattern `research/\.archive/labels/` found in `ARCHITECTURE.md` |
| `research/.archive/README.md` | `.planning/ROADMAP.md` | Authoritative live map link replacing `../../todo/README.md` | ✓ WIRED | Pattern `\.planning/ROADMAP\.md` found in `research/.archive/README.md` |
| `README.md` | `.planning/ROADMAP.md` | Roadmap Details link replacing deleted `todo/README.md` | ✓ WIRED | Pattern `\.planning/ROADMAP\.md` found in `README.md` |
| `.agents/skills/cleanup/SKILL.md` | `.planning/ROADMAP.md` | Phase 1/2/6 consolidation workflow targeting `.planning/` files | ✓ WIRED | Pattern `\.planning/ROADMAP\.md` found in `.agents/skills/cleanup/SKILL.md` |
| `research/tools/skill-commands.py` | `.agents/skills/cleanup/SKILL.md` | CLI command and flag verification against built `vagcan` binary | ✓ WIRED | `skill-commands.py target/debug/vagcan` exited 0 (15/15 commands) |
| `crates/dash/vag-dash-fw/src/bin/dash.rs` | `ARCHITECTURE.md` | Comment pointers replacing dead `todo/dash/*` and `.archive/tasks/*` paths | ✓ WIRED | Pattern `ARCHITECTURE\.md` found in `crates/dash/vag-dash-fw/src/bin/dash.rs` |
| `crates/data/vag-data-labels/src/rod/mod.rs` | `research/.archive/labels/tttext2.md` | Updated comment references replacing `.archive/research/labels/` | ✓ WIRED | Pattern found in `crates/data/vag-data-labels/src/rod/mod.rs` |

### Data-Flow Trace (Level 4)

Not applicable — Phase 3 is a documentation, planning-store, skill, and comment-only migration phase with zero runtime logic or dynamic UI rendering changes (confirmed 0 non-comment lines changed across `crates/**` in `ede77fbf..bb11a998`).

### Behavioral Spot-Checks

| Behavior | Command | Result | Status |
| --- | --- | --- | --- |
| Lossless decision extraction, `todo/` deletion, zero-hit link scan, D-01 & D-04 compliance | Python audit comparing `c6788c03:todo/` against live tree | 40/40 original decisions + 14 dash decisions, 36 HW checkboxes, 0 `todo/` hits, 0 unprefixed `.archive/` hits, 0 double-prefixed hits, 0 D-04 hits, 0 shipped `todo/dash/*` in `research/.archive/` | ✓ PASS |
| Workspace, firmware, and bench-host rustfmt + absent `research/dash/host/target/` | `just fmt-check && (cd crates/dash/vag-dash-fw && cargo fmt -- --check) && (cd research/dash/host && cargo fmt -- --check) && test ! -e research/dash/host/target` | Exit 0 (`ALL_FMT_AND_NO_HOST_TARGET_OK`) | ✓ PASS |
| Skill CLI commands after `cleanup/SKILL.md` alignment | `python3 research/tools/skill-commands.py target/debug/vagcan` | Exit 0 (15/15 commands verified) | ✓ PASS |
| Workspace compilation after comment-only sweep | `cargo check --workspace` | Exit 0 (`0 errors, 1 warnings`) | ✓ PASS |
| Commit hygiene & comment-only diff audit | Python audit of `c6788c03..HEAD` (11 commits) and `ede77fbf..bb11a998 -- crates/` | 11/11 impersonal Conventional Commits, 11/11 `Assisted-By: Gemini 4 Neon <noreply@google.com>`, 0 `Co-Authored-By:`, 0 non-comment lines modified in `crates/` | ✓ PASS |

### Probe Execution

Not applicable — no Phase 3 `scripts/*/tests/probe-*.sh` probes declared.

### Requirements Coverage

| Requirement | Source Plan | Description | Status | Evidence |
| --- | --- | --- | --- | --- |
| `GSD-01` | `03-01-PLAN.md` | Verbatim owner decisions migrated to `.planning/DECISIONS.md`; permanent dash invariants folded into `ARCHITECTURE.md` | ✓ SATISFIED | 40/40 `todo/README.md` decision rows + 14 dated dash decisions in `.planning/DECISIONS.md`; all 5 permanent rules and enduring dash invariants in `ARCHITECTURE.md` |
| `GSD-02` | `03-01-PLAN.md` | All ~25 unverified bench and real-car checkpoints consolidated into `.planning/HARDWARE-CHECKPOINTS.md` | ✓ SATISFIED | 36 checkboxes + hardware baseline (`4db21f6`, `f58678c`, ESC `713`, `adaptations`, freeze frames, `dash/04`–`23`, `label-lookup/04` #11) in `.planning/HARDWARE-CHECKPOINTS.md` |
| `GSD-03` | `03-01-PLAN.md` | Unstarted features, parked items, owner-decision bugs, and deferred `CONCERNS.md` initiatives in `.planning/BACKLOG.md`; negative results & command history in `research/.archive/README.md` (D-01: no bulk spec copy) | ✓ SATISFIED | All required entries present in `.planning/BACKLOG.md` and `research/.archive/README.md`; 0 shipped `todo/dash/*` files copied into `research/.archive/` |
| `GSD-04` | `03-02-PLAN.md`, `03-03-PLAN.md` | Complete deletion of `todo/` (all 17 files) and zero dead `todo/` or unprefixed root `.archive/` links across docs, skills, `research/**`, and `crates/**` | ✓ SATISFIED | `todo/` absent on disk & git; binary-safe repo scan outside `.planning/**` returned 0 `todo/`, 0 `(?<!research/)\.archive/`, 0 `../.archive/`, 0 `research/research/.archive/`; `skill-commands.py` exited 0 |

Orphaned requirements: None (`GSD-01..04` all declared in plans and verified).

### Anti-Patterns Found

None. Zero `TBD`, `FIXME`, or `XXX` debt markers were added across `c6788c03..HEAD` outside `.planning/phases/**`, zero scattered AGNT-05 policy disclaimers were introduced (D-04), zero `todo/dash/*` specs were bulk-copied into `research/.archive/` (D-01), and zero executable statements were altered in `crates/**`.

### Human Verification Required

None. All 6 phase must-haves were verified programmatically against git history and the live workspace, and zero `<human-check>` blocks exist in Phase 3 plans. (Physical bench and vehicle checks consolidated into `.planning/HARDWARE-CHECKPOINTS.md` are tracked as v2 requirement `HW-01`, outside Phase 3's migration goal.)

### Gaps Summary

No gaps found. Phase 3 (`03-lossless-todo-to-gsd-migration-retirement`) achieved its goal cleanly and is ready for Phase 4 (`Vehicle-Safety Fixes & CI Hygiene`).

---

_Verified: 2026-12-04T17:39:52Z_
_Verifier: the agent (gsd-verifier)_
