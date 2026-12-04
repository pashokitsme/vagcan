---
phase: 02-multi-runtime-agent-consolidation-git-hygiene
plan: 02
subsystem: docs
tags: [agents, policy, gitignore, cli-help, research, cleanup]

# Dependency graph
requires:
  - phase: 02-multi-runtime-agent-consolidation-git-hygiene
    provides: "Canonical AGENTS.md containing centralized ## Scope & third-party data (MANDATORY)"
provides:
  - "Zero scattered refusal, clean-room interop, legal/policy caveat, proprietary-fixture, or redistribution disclaimers across tracked config, scripts, docs, crates, and research files outside AGENTS.md"
  - "Purely descriptive ignore comments in .gitignore and research/vcds-registry/.gitignore with all ignore patterns preserved verbatim"
  - "Concise factual CLI help/overview strings in vag-cli passing all unit and e2e checks"
  - "Technical research records in research/new-cars/ and research/.archive/ preserved with offsets, findings, and protocol bytes intact"
affects:
  - 02-03-git-hygiene
  - 03-todo-to-gsd-migration
  - 05-documentation-overhaul

actuals:
  tokens: 9142
  tasks: 3
  commits: 3
plan_head_before: c4a163b6d9b21b5e54585e7d773821345a4d2cac
plan_head_after: 91764529257af43905825398e8c2be425b593e81

tech-stack:
  added: []
  patterns:
    - "Single centralized third-party/proprietary policy in AGENTS.md (## Scope & third-party data (MANDATORY)); code, comments, scripts, and research records stay purely technical"

key-files:
  created:
    - .planning/phases/02-multi-runtime-agent-consolidation-git-hygiene/deferred-items.md
  modified:
    - .gitignore
    - research/vcds-registry/.gitignore
    - setup.sh
    - ARCHITECTURE.md
    - crates/cli/vag-cli/src/overview.rs
    - crates/cli/vag-cli/src/main.rs
    - crates/data/vag-data-labels/README.md
    - crates/data/vag-data-labels/benches/lookup.rs
    - crates/data/vag-data-labels/src/clb.rs
    - crates/data/vag-data-labels/src/label_files.rs
    - crates/data/vag-data-labels/src/mwb.rs
    - crates/data/vag-data-labels/src/obd.rs
    - crates/data/vag-data-labels/src/odis/mod.rs
    - crates/data/vag-data-labels/src/rod/mod.rs
    - crates/data/vag-data-db/src/lib.rs
    - crates/cli/vag-cli-core/src/datadir.rs
    - crates/cli/vag-cli-core/src/missing.rs
    - crates/cli/vag-cli-diag/src/setup/mod.rs
    - crates/dash/vag-dash-fw/build.rs
    - research/new-cars/rod-mask-direct.md
    - research/new-cars/labels.md
    - research/new-cars/transport.md
    - research/.archive/vcds-rus-crack.md
    - research/.archive/vag-hex-framing.md
    - research/.archive/car/whole-car-survey.md
    - research/.archive/labels/fault-naming-hop.md
    - research/.archive/labels/rod-labels.md
    - research/.archive/labels/scaling-audit.md
    - research/.archive/labels/scaling-audit/audit.py
    - research/.archive/clb-crack/aes_ks_scan.py
    - research/.archive/clb-crack/crack_session_key.py
    - research/.archive/clb-crack/disfn.py
    - research/.archive/clb-crack/epoch_map.py
    - research/.archive/clb-crack/extract_rsa_key.py
    - research/.archive/clb-crack/link_cipher.py
    - research/.archive/clb-crack/xref.py

key-decisions:
  - "Logged pre-existing unrelated failure in crates/cli/vag-cli-diag/tests/levels.rs:527 (from commit e5715b14) to deferred-items.md instead of modifying out-of-scope test code"

patterns-established:
  - "Descriptive-only ignore comments and factual technical comments across crates and research records without repetitive policy lecturing"

requirements-completed:
  - AGNT-05

coverage:
  - id: D1
    description: "Top-level .gitignore, research/vcds-registry/.gitignore, setup.sh, ARCHITECTURE.md, and vag-cli overview.rs/main.rs cleaned with all ignore patterns and CLI help/overview tests preserved"
    requirement: "AGNT-05"
    verification:
      - kind: unit
        ref: "cargo test -p vag-cli (62 passed across 4 suites) + just fmt-check + Task 1 python3 regex check (0 hits)"
        status: pass
    human_judgment: false
  - id: D2
    description: "All 13 crate files (vag-data-labels, vag-data-db, vag-cli-core, vag-cli-diag, vag-dash-fw/build.rs) cleaned of scattered disclaimers with formatting and workspace unit tests verified"
    requirement: "AGNT-05"
    verification:
      - kind: unit
        ref: "Task 2 python3 regex check across crates/ (0 hits) + just fmt-check + crates/dash/vag-dash-fw cargo fmt --check + cargo test -p vag-cli-core --test source_guard (4 passed) + cargo test --workspace --no-fail-fast (58/59 suites green; 1 pre-existing failure in levels.rs:527 logged in deferred-items.md)"
        status: pass
    human_judgment: false
  - id: D3
    description: "All 17 research/new-cars/ and research/.archive/ files cleaned while preserving factual technical findings, offsets, and protocol ASCII bytes; repo-wide regex sweep, formatting, and trycmd e2e suite pass"
    requirement: "AGNT-05"
    verification:
      - kind: integration
        ref: "Task 3 repo-wide python3 regex check (0 hits outside AGENTS.md/.planning/todo) + just fmt-check + research/dash/host & vag-dash-fw fmt-check + just e2e (all trycmd scenarios passed)"
        status: pass
    human_judgment: false

duration: 11min
completed: 2026-12-04
status: complete
---

# Phase 2 Plan 02: Centralized Scope Boundary & Refusal-Clutter Purge Summary

**Purged all scattered refusal, clean-room interop, legal/policy caveat, proprietary-fixture, and redistribution disclaimers across 36 tracked config, doc, crate, and research files while preserving every ignore rule, factual technical finding, and CLI/e2e test contract**

## Performance

- **Duration:** 11 min
- **Started:** 2026-12-04T15:50:00Z
- **Completed:** 2026-12-04T16:00:33Z
- **Tasks:** 3
- **Files modified:** 36

## Accomplishments

- Cleaned `.gitignore`, `research/vcds-registry/.gitignore`, `setup.sh`, `ARCHITECTURE.md`, and `crates/cli/vag-cli/src/{overview,main}.rs` (Task 1 tracer), preserving every ignore pattern verbatim and keeping all 62 `vag-cli` unit tests (`overview::tests`, `setup_help_says_what_lands_where_and_what_to_keep`, `the_help_speaks_plainly`) green.
- Cleaned all 13 remaining crate files across `vag-data-labels`, `vag-data-db`, `vag-cli-core`, `vag-cli-diag`, and `crates/dash/vag-dash-fw/build.rs` (Task 2), updating the stale `.archive/research/labels/odis-crib.md` reference in `vag-data-labels/src/odis/mod.rs` to `research/.archive/labels/odis-crib.md` and verifying formatting across workspace, `vag-dash-fw`, and `research/dash/host`.
- Cleaned all 17 active and archived research documents and Python analysis scripts across `research/new-cars/` and `research/.archive/` (Task 3), keeping all offsets, protocol findings, and negative results intact while confirming zero stray `AGNT-05` disclaimers remain anywhere outside canonical `AGENTS.md`, `.planning/`, and `todo/`, and verifying the full `just e2e` suite and `source_guard` pass completely.

## Task Commits

Each task was committed atomically on `master` (main worktree):

1. **Task 1: Clean top-level config, `setup.sh`, `ARCHITECTURE.md`, and `vag-cli` user-facing help/overview strings and prove CLI tests stay green** — `8e88fb52` (`chore(02-02): clean top-level config, docs, and vag-cli help text`)
2. **Task 2: Clean remaining `crates/**` comments, docstrings, READMEs, and `vag-dash-fw/build.rs`** — `77ce8135` (`chore(02-02): remove scattered policy and fixture disclaimers from crates`)
3. **Task 3: Clean `research/new-cars/` and `research/.archive/`, run full repo verification (`rg`, `fmt-check`, `test`, `e2e`), and commit Plan 02-02** — `91764529` (`chore(02-02): centralize scope policy in AGENTS.md and remove scattered research disclaimers`)

## Files Created/Modified

- `.gitignore`, `research/vcds-registry/.gitignore` — Rewrote scattered redistribution comments to concise descriptive labels without altering any ignore pattern.
- `setup.sh`, `ARCHITECTURE.md` — Replaced ownership/redistribution and disassembly disclaimers with concise factual notes on LFS archive unpacking, base-14 encoding, and `~/.vagcan/` runtime storage.
- `crates/cli/vag-cli/src/{overview,main}.rs` — Rewrote `setup_advice`, `Command::Setup`, and `Command::Sensors` prose cleanly while keeping every CLI help/overview assertion green.
- `crates/data/vag-data-labels/{README.md,benches/lookup.rs,src/{clb,label_files,mwb,obd,odis/mod,rod/mod}.rs}`, `crates/data/vag-data-db/src/lib.rs` — Tightened cipher README, synthetic benchmark/fixture docstrings, SAE J1979 comment, and ODIS layout doc comment (updating `odis-crib.md` path to `research/.archive/`).
- `crates/cli/vag-cli-core/src/{datadir,missing}.rs`, `crates/cli/vag-cli-diag/src/setup/mod.rs`, `crates/dash/vag-dash-fw/build.rs` — Replaced repetitive redistribution lecturing with concise runtime `~/.vagcan/` layout notes.
- `research/new-cars/{rod-mask-direct,labels,transport}.md` — Removed trailing `Caveat — legal / policy` subsection, legal/redistribution phrasing, and circumvention hedges while keeping all technical facts intact.
- `research/.archive/{vcds-rus-crack,vag-hex-framing,car/whole-car-survey,labels/fault-naming-hop,labels/rod-labels,labels/scaling-audit}.md`, `research/.archive/labels/scaling-audit/audit.py`, `research/.archive/clb-crack/{aes_ks_scan,crack_session_key,disfn,epoch_map,extract_rsa_key,link_cipher,xref}.py` — Removed loader refusal blocks, clean-room interop labels, and `SCOPE-BOUNDARY.md` boilerplate while preserving all technical offsets, protocol bytes, and findings.
- `.planning/phases/02-multi-runtime-agent-consolidation-git-hygiene/deferred-items.md` — Logged the pre-existing out-of-scope test failure in `crates/cli/vag-cli-diag/tests/levels.rs:527`.

## Decisions Made

- Deferred the pre-existing test failure in `crates/cli/vag-cli-diag/tests/levels.rs:527` to `deferred-items.md` rather than modifying out-of-scope test code.

## Deviations from Plan

None - plan executed as written for all 36 target files.

## Issues Encountered

- **Pre-existing unrelated test failure (`crates/cli/vag-cli-diag/tests/levels.rs:527`):** During `cargo test --workspace --no-fail-fast`, 58 of 59 test suites (~2,590 tests) passed and `just e2e` passed 100%, with 1 pre-existing failure in `every_car_command_keeps_data_on_stdout_and_the_rest_on_stderr_at_every_level`. Git history confirms this was introduced 5 weeks prior by commit `e5715b14` (`fix(faults): a unit that answers nothing is one line after the walk, not three timeouts`, 2026-10-29), which updated `faults.rs` and `tests/e2e/` goldens to `note: no answer from 70E, listed by the gateway` without updating `levels.rs:527`. Logged to `deferred-items.md` per scope boundary rules.

## User Setup Required

None - no external service configuration required.

## Known Stubs

None.

## Next Phase Readiness

- `AGNT-05` is complete with policy centralized exclusively in `AGENTS.md` (`## Scope & third-party data (MANDATORY)`) and zero stray disclaimers across tracked files.
- Ready for Plan `02-03` (git worktree, branch, and stash hygiene for `AGNT-04`).

---
*Phase: 02-multi-runtime-agent-consolidation-git-hygiene*
*Completed: 2026-12-04*

## Self-Check: PASSED
