---
phase: 04-vehicle-safety-fixes-ci-hygiene
plan: 02
subsystem: infra
tags: [ci, justfile, research-crates, wasm, datadir, pid-liveness, bench-safety, esp32-c3, sram-budget, tdd]

requires:
  - phase: 04-vehicle-safety-fixes-ci-hygiene
    provides: Plan 04-01 vehicle-safety fixes (`SAFE-01`, `SAFE-02`), `levels.rs:527` repair, and pre-edit `just fw-ram` baseline (`137,832 B` BLE / `128,780 B` no-BLE)
provides:
  - Root `Cargo.toml` exclusion of `research/measure/roles-sweep` and explicit `just research-check` covering `research/measure/roles-sweep` and `research/odis-dtc/dump` wired into `just fmt`, `just check`, and `.github/workflows/ci.yml` (`research` job)
  - `VAGCAN_DASH_WASM_REQUIRED=1` enforcement in `just install`
  - Live-PID skipping in `crates/cli/vag-cli-core/src/datadir.rs::remove_stale_copies` (`stale_copy_pid` + `pid_is_alive` guarding `pid == 0`, `pid_t` overflow, and `EPERM`) with TDD unit tests
  - TTY-guarded `[d]ash / [s]lcan / [N]o` (default `N`) interactive reflash prompt at the end of `research/dash/bench.sh`
  - Verified 100% green full `just check` (all 10 CI recipes, strictly 0 B ESP32-C3 static-RAM delta) and `python3 research/tools/skill-commands.py target/e2e/vagcan`
affects: [05-documentation-overhaul-visual-demo-pipeline, ci, justfile, cli-core, bench]

actuals:
  tokens: 4297
  tasks: 3
  commits: 2
  plan_head_before: ab14da966ca7ca00651f691314683078c64081e9
  plan_head_after: 49e097ca376d8f66c4fc7530597731339d8c5861

tech-stack:
  added: []
  patterns:
    - "Explicit excluded-crate CI gating: `just research-check` enumerates `research/measure/roles-sweep` and `research/odis-dtc/dump` by path (never globbing `research/**`) and CI invokes `just research-check` only"
    - "Safe Unix PID liveness probing: `datadir::pid_is_alive` rejects `pid == 0` and `libc::pid_t` overflow before `libc::kill(raw, 0)` and treats `EPERM` as alive"
    - "Non-blocking bench safety prompt: `research/dash/bench.sh` gates its `[d]ash / [s]lcan / [N]o` prompt on `[ -t 0 ]` so piped/non-interactive runs never block"

key-files:
  created: []
  modified:
    - Cargo.toml
    - justfile
    - .github/workflows/ci.yml
    - AGENTS.md
    - crates/cli/vag-cli-core/Cargo.toml
    - crates/cli/vag-cli-core/src/datadir.rs
    - research/dash/bench.sh
    - .planning/BACKLOG.md

key-decisions:
  - "Scoped `libc = \"0.2\"` under `[target.'cfg(unix)'.dependencies]` in `vag-cli-core/Cargo.toml` (already in the workspace dependency graph via `vag-uds-can`), adding zero new external crates"
  - "Guarded `libc::kill(raw, 0)` against `pid == 0` and `pid_t` overflow and updated `datadir::tests` dead-PID fixtures away from PID `7` to `99999991`/`99999992`/`99999993` to avoid colliding with live kernel threads on Linux CI"
  - "Gated `research/dash/bench.sh`'s interactive `[d]ash / [s]lcan / [N]o` reflash prompt on `[ -t 0 ]` with exact `ESP_PORT=\"$ESP\" just fw-flash <image>` dispatch"

patterns-established:
  - "All active excluded host crates (`research/dash/host`, `research/measure/roles-sweep`, `research/odis-dtc/dump`) are formatted by `just fmt`, verified by `just check`, and gated in CI via `just` recipes"
  - "Concurrent `vagcan setup` staging copies (`.<name>.<pid>.copying`) are preserved whenever their owner PID is still alive"

requirements-completed: [SAFE-03, SAFE-04]

coverage:
  - id: D5_D6_D8
    description: "Exclude `research/measure/roles-sweep` in root `Cargo.toml`, wire explicit `just research-check` (`roles-sweep` + `odis-dtc/dump`) into `just fmt`, `just check`, and CI `research` job, and enforce `VAGCAN_DASH_WASM_REQUIRED=1` in `just install`"
    requirement: SAFE-03
    verification:
      - kind: other
        ref: "just --list && just research-check && Python AST/manifest assertions on Cargo.toml, justfile, ci.yml"
        status: pass
    human_judgment: false
  - id: D7_D9
    description: "Skip live-PID staging files in `datadir::remove_stale_copies` (with TDD tests for live PID, dead PIDs, `pid == 0`, and `u32::MAX`) and add TTY-guarded `[d]ash / [s]lcan / [N]o` reflash prompt to `research/dash/bench.sh`"
    requirement: SAFE-04
    verification:
      - kind: unit
        ref: "cargo test -p vag-cli-core datadir (20 passed) && cargo test -p vag-cli-core --test source_guard (4 passed) && cargo clippy -p vag-cli-core --all-targets -- -D warnings"
        status: pass
      - kind: other
        ref: "bash -n research/dash/bench.sh && prompt contract assertions"
        status: pass
    human_judgment: false
  - id: D10
    description: "Run `just fmt`, full 10-recipe `just check` (including `research-check` and `fw-ram` 0 B delta vs 04-01 baseline), and `python3 research/tools/skill-commands.py target/e2e/vagcan`"
    requirement: SAFE-04
    verification:
      - kind: e2e
        ref: "just check (fmt-check, clippy, test, e2e, no-std, host-check, research-check, fw-check, fw-ram 0 B delta, dead-code) — all green"
        status: pass
      - kind: other
        ref: "python3 research/tools/skill-commands.py target/e2e/vagcan (15 commands verified, exit 0)"
        status: pass
    human_judgment: false

duration: 14min
completed: 2026-12-04
status: complete
---

# Phase 4 Plan 02: Research Crate CI Gating, Hygiene Quick Wins & Full `just check` Verification Summary

**Excluded `research/measure/roles-sweep` and wired explicit `just research-check` (`roles-sweep` + `odis-dtc/dump`) into `just fmt`, `just check`, and CI; enforced `VAGCAN_DASH_WASM_REQUIRED=1` in `just install`; added live-PID skipping to `datadir::remove_stale_copies` and a TTY-guarded reflash prompt to `research/dash/bench.sh`; and verified all 10 `just check` recipes (0 B ESP32-C3 static-RAM delta) plus `skill-commands.py` 100% green.**

## Performance

- **Duration:** 14 min
- **Started:** 2026-12-04T18:23:40Z
- **Completed:** 2026-12-04T18:37:48Z
- **Tasks:** 3
- **Files modified:** 8

## Accomplishments

- **Closed `SAFE-03` (Excluded host research crates in `Cargo.toml`, `just`, and CI):**
  - Added `"research/measure/roles-sweep"` to root `Cargo.toml` `[workspace].exclude` beside `"research/odis-dtc/dump"`.
  - Added explicit `roles_sweep` and `odis_dtc_dump` variables and `just research-check` (fmt-check, clippy `--all-targets -- -D warnings`, and `cargo test` on both crates — never globbing `research/**`) to `justfile`, wired both into `just fmt` and `just check`, and aligned `AGENTS.md` (with `GEMINI.md` symlinked to `AGENTS.md`).
  - Added the `research` job to `.github/workflows/ci.yml` installing `libdbus-1-dev libudev-dev pkg-config`, caching both research workspaces via `Swatinem/rust-cache@v2`, and running `just research-check` (honoring the just-first CI rule).
- **Closed `SAFE-04` (Hygiene quick wins & full green verification):**
  - Enforced `VAGCAN_DASH_WASM_REQUIRED=1` in `just install` so `vagcan dev dash edit` never silently ships with an empty embedded WASM payload.
  - Added target-gated `libc = "0.2"` under `[target.'cfg(unix)'.dependencies]` in `crates/cli/vag-cli-core/Cargo.toml` and replaced `is_stale_copy` in `crates/cli/vag-cli-core/src/datadir.rs` with `stale_copy_pid` + `pid_is_alive` (`pid == 0` guard, `libc::pid_t::try_from` overflow guard, `libc::kill(raw, 0)` treating `rc == 0` and `EPERM` as alive, conservative non-Unix fallback). Updated dead-PID fixtures from `7`/`35611` to `99999991`/`99999992`/`99999993` and added `a_live_process_staging_file_is_not_removed` via TDD (RED observed before implementation, GREEN after).
  - Added a TTY-guarded (`[ -t 0 ]`) `Reflash now? [d]ash / [s]lcan / [N]o: ` prompt (default `N`) at the end of `research/dash/bench.sh` invoking `ESP_PORT="$ESP" just fw-flash dash` or `slcan` on `d`/`s` while exiting non-blocking on piped/non-interactive runs.
  - Updated `.planning/BACKLOG.md` to mark `label-lookup/04` item `#9` completed in Phase 4 (`SAFE-04`).
- **Verified full CI-equivalent suite green:**
  - All 10 recipes of `just check` (`fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `host-check`, `research-check`, `fw-check`, `fw-ram`, `dead-code`) passed with exit code `0`.
  - `python3 research/tools/skill-commands.py target/e2e/vagcan` validated all 15 skill commands across `.agents/skills/*/SKILL.md` and exited `0`.
  - `git diff tests/e2e/` is empty and `research/dash/host/target/` is built and ready for Phase 5 `dashsim --preview`.

## ESP32-C3 Firmware Static-RAM Budget (`just fw-ram`)

Compared against the pre-edit Phase 4 baseline captured in Plan `04-01` (`crates/dash/vag-dash-fw/ram-budget.sh`):

| Build | Section / Metric | Baseline (04-01) (B) | Final (04-02) (B) | Delta (B) | Limit / Margin |
|-------|------------------|---------------------:|------------------:|----------:|----------------|
| `dash, ble` | `.data` | 7,708 | 7,708 | 0 | — |
| `dash, ble` | `.bss` | 130,124 | 130,124 | 0 | — |
| `dash, ble` | `.noinit` | 0 | 0 | 0 | — |
| `dash, ble` | **Static total (`.data`+`.bss`+`.noinit`)** | **137,832** | **137,832** | **0** | ceiling 156,000 B (18,168 B left) |
| `dash, ble` | `iram` | 15,318 | 15,318 | 0 | — |
| `dash, ble` | `.stack` | 167,356 | 167,356 | 0 | floor 140,000 B (27,356 B to spare) |
| `dash, no-ble` | `.data` | 1,980 | 1,980 | 0 | — |
| `dash, no-ble` | `.bss` | 126,800 | 126,800 | 0 | — |
| `dash, no-ble` | `.noinit` | 0 | 0 | 0 | — |
| `dash, no-ble` | **Static total (`.data`+`.bss`+`.noinit`)** | **128,780** | **128,780** | **0** | ceiling 145,000 B (16,220 B left) |
| `dash, no-ble` | `iram` | 2,590 | 2,590 | 0 | — |
| `dash, no-ble` | `.stack` | 189,136 | 189,136 | 0 | floor 168,000 B (21,136 B to spare) |

**Result:** Strictly **0 B** static-RAM and stack delta across both BLE and no-BLE ESP32-C3 builds.

## Task Commits

Each code-modifying task was committed atomically (Task 3 was verification-only with zero file edits):

1. **Task 1: Exclude `roles-sweep`, wire `just research-check`, `just fmt`, `just check`, `just install`, and CI `research` job** - `4b1df4ca` (`chore(04-02)`)
2. **Task 2 (TDD): Add live-PID skipping to `datadir::remove_stale_copies` and interactive reflash prompt to `bench.sh`** - `49e097ca` (`fix(04-02)`)
3. **Task 3: Full `just fmt`, `just check` (all 10 recipes + `fw-ram` 0 B delta), and `skill-commands.py` verification** - verification only (no additional files changed)

## Files Created/Modified

- `Cargo.toml` - Added `"research/measure/roles-sweep"` to `[workspace].exclude`.
- `justfile` - Added explicit `roles_sweep` / `odis_dtc_dump` variables, `research-check` recipe, wired both crates into `fmt` and `check`, and added `VAGCAN_DASH_WASM_REQUIRED=1` to `install`.
- `.github/workflows/ci.yml` - Added `research` job running `just research-check` with `libdbus-1-dev libudev-dev pkg-config` and `Swatinem/rust-cache@v2`.
- `AGENTS.md` - Updated `just check` recipe list and excluded-crates guidance to include `just research-check` for `roles-sweep` and `odis-dtc/dump`.
- `crates/cli/vag-cli-core/Cargo.toml` - Added `[target.'cfg(unix)'.dependencies]` with `libc = "0.2"`.
- `crates/cli/vag-cli-core/src/datadir.rs` - Replaced `is_stale_copy` with `stale_copy_pid` + `pid_is_alive`, updated `remove_stale_copies` to skip live PIDs, replaced dead-PID fixtures with `99999991`–`99999993`, and added `a_live_process_staging_file_is_not_removed`.
- `research/dash/bench.sh` - Updated header comment and added TTY-guarded `[d]ash / [s]lcan / [N]o` reflash prompt at script end.
- `.planning/BACKLOG.md` - Marked `label-lookup/04` item `#9` completed in Phase 4 (`SAFE-04`).

## Decisions Made

None - followed plan as specified.

## Deviations from Plan

None - plan executed exactly as written.

## Issues Encountered

- The first `just check` run hit host disk exhaustion (`ld: write() failed, errno=28` / `No space left on device`, with only 150 MiB free on `/System/Volumes/Data` due to ~13 GB of stale cargo artifacts in `target/debug/` and `crates/dash/vag-dash-fw/target/ram-budget`). Pruning gitignored build caches (`target/debug/incremental`, `target/debug/build/vag-*`, `crates/dash/vag-dash-fw/target/ram-budget`) freed 14 GiB and allowed the build to complete cleanly.
- Piping `just check 2>&1 | cat` without closing stdin left `stdin` attached to a TTY while `stderr` was a pipe, triggering `vag-cli-measure`'s intentional `interview_refusal(stdin_is_terminal=true, stderr_is_terminal=false)` in `tests::measure_setup_takes_the_adapter_named_before_it`. Running with `</dev/null 2>&1 | cat` (matching non-interactive CI) passed all tests and all 10 `just check` recipes cleanly.

## User Setup Required

None - no external service configuration required.

## Next Phase Readiness

- Phase 4 (`SAFE-01`, `SAFE-02`, `SAFE-03`, `SAFE-04`) is 100% complete with a full green `just check` pass, verified 0 B ESP32-C3 static-RAM delta, and `research/dash/host/target/` built for Phase 5 `dashsim --preview`.
- Ready to begin Phase 5 (Documentation Overhaul & Visual Demo Pipeline).

## Self-Check: PASSED

- Verified all 8 modified files exist on disk (`Cargo.toml`, `justfile`, `.github/workflows/ci.yml`, `AGENTS.md`, `crates/cli/vag-cli-core/Cargo.toml`, `crates/cli/vag-cli-core/src/datadir.rs`, `research/dash/bench.sh`, `.planning/BACKLOG.md`) and `04-02-SUMMARY.md` exists.
- Verified both task commits (`4b1df4ca`, `49e097ca`) are ancestors of `HEAD`.

---
*Phase: 04-vehicle-safety-fixes-ci-hygiene*
*Completed: 2026-12-04*
