---
phase: 04-vehicle-safety-fixes-ci-hygiene
plan: 01
subsystem: safety
tags: [uds, road-speed, sweep-guard, mode-09, esp32-c3, sram-budget, tdd]

requires:
  - phase: 03-lossless-todo-to-gsd-migration-retirement
    provides: Canonical AGENTS.md, .planning/BACKLOG.md, and clean workspace baseline
provides:
  - Unified laptop road-speed decoder in `safety::road_speed_kmh` delegating to `vag_uds_client::guard::road_speed` with exact 4-byte PDU framing and 0 B ESP32-C3 static-RAM delta
  - Guarded OBD-II Mode-09 (`F802`, `F804`, `F80A`) reads via second `scan::scan_dids` sharing `&mut scan::Guard` + `guard.confirm` while preserving `stats.asked == 256`
  - `NotStationary::Moving(_)`-only `--while-driving` error advice gating in `units --identify <unit>`
  - Accurate witness documentation in `crates/cli/vag-cli-diag/src/scan.rs` and `AGENTS.md`
  - Updated `crates/cli/vag-cli-diag/tests/levels.rs:527` assertion and `.planning/BACKLOG.md` cleanup
affects: [04-02-PLAN, vehicle-safety, cli-diag, e2e]

actuals:
  tokens: 4244
  tasks: 3
  commits: 3
  plan_head_before: 73dea267df85ec951d4e983e154b6860b3dbfd8b
  plan_head_after: 4dfc8bd73bff8ca62a2affe3df41427599206b88

tech-stack:
  added: []
  patterns:
    - "Single-source road-speed decoding: laptop `safety::road_speed_kmh` reconstructs `[0x62, 0xF4, 0x0D, ...data]` and delegates to `vag_uds_client::guard::road_speed`"
    - "Two-phase guarded sweep: `units --identify <unit>` keeps `F100-F1FF` stats isolated (`stats.asked == 256`) while sharing `&mut scan::Guard` across a second `scan::scan_dids` over Mode-09 DIDs and finishing with `guard.confirm`"

key-files:
  created: []
  modified:
    - crates/cli/vag-cli-diag/src/safety.rs
    - crates/cli/vag-cli-diag/src/car.rs
    - crates/cli/vag-cli-diag/src/scan.rs
    - AGENTS.md
    - crates/cli/vag-cli-diag/tests/levels.rs
    - .planning/BACKLOG.md

key-decisions:
  - "Reconstructed the exact `[0x62, 0xF4, 0x0D, ...data]` positive-response PDU in `safety::road_speed_kmh` and delegated directly to `vag_uds_client::guard::road_speed` without modifying `crates/uds/vag-uds-client`, guaranteeing a strict 0 B ESP32-C3 static-RAM delta"
  - "Ran OBD-II Mode-09 DIDs (`F802`, `F804`, `F80A`) as a second `scan::scan_dids` call sharing `&mut guard` followed by `guard.confirm(&mut uds)`, preserving `stats.asked == 256` for `tests/e2e/demo/identify.md`"
  - "Gated the `--while-driving` error hint strictly to `NotStationary::Moving(_)` while keeping the CLI flag and `tests/e2e/moving/refused.md` unchanged"

patterns-established:
  - "Strict J1979 1-byte `0xF40D` speed validation shared between board and laptop without duplicating parsing logic"
  - "All post-identification DID reads inside `units --identify <unit>` run under `scan::Guard` and end with `Guard::confirm`"

requirements-completed: [SAFE-01, SAFE-02]

coverage:
  - id: D1
    description: "Unify laptop `safety::road_speed_kmh` with `vag_uds_client::guard::road_speed` (rejecting `&[]` and `&[0x00, 0x0A]`, accepting `&[0]` and `&[30]`) with 0 B ESP32-C3 static-RAM delta"
    requirement: SAFE-01
    verification:
      - kind: unit
        ref: "cargo test -p vag-cli-diag --lib safety (5 passed)"
        status: pass
      - kind: other
        ref: "just no-std && just fw-ram (0 B delta across ble and no-ble)"
        status: pass
    human_judgment: false
  - id: D2
    description: "Guard Mode-09 DIDs (`F802`, `F804`, `F80A`) in `units --identify <unit>` via second `scan::scan_dids` sharing `&mut scan::Guard` + `guard.confirm`, restrict `--while-driving` hint to `NotStationary::Moving(_)`, and align witness docs in `scan.rs` and `AGENTS.md`"
    requirement: SAFE-02
    verification:
      - kind: unit
        ref: "cargo test -p vag-cli-diag --lib car && cargo test -p vag-cli-diag --lib scan && cargo test -p vag-cli-core --test source_guard"
        status: pass
      - kind: e2e
        ref: "cargo test -p vag-cli -- every_sweep_is_refused_on_a_moving_car && just e2e"
        status: pass
    human_judgment: false
  - id: D3
    description: "Fix pre-existing stale `tests/levels.rs:527` assertion and remove resolved entry from `.planning/BACKLOG.md`"
    requirement: SAFE-04
    verification:
      - kind: integration
        ref: "VAGCAN_DASH_WASM_REQUIRED=1 cargo test -p vag-cli-diag (472 lib + 3 integration suites passed, including levels.rs)"
        status: pass
    human_judgment: false

duration: 11min
completed: 2026-12-04
status: complete
---

# Phase 4 Plan 01: Laptop Vehicle-Safety Fixes & `levels.rs` Repair Summary

**Unified laptop `0xF40D` road-speed decoding with `vag_uds_client::guard::road_speed` (0 B firmware SRAM delta), brought `units --identify` Mode-09 reads under `scan::Guard` + `guard.confirm` with `Moving(_)`-only `--while-driving` advice, aligned witness docs, and repaired `tests/levels.rs:527`.**

## Performance

- **Duration:** 11 min
- **Started:** 2026-12-04T18:09:35Z
- **Completed:** 2026-12-04T18:20:32Z
- **Tasks:** 3
- **Files modified:** 6

## Accomplishments

- **Closed `SAFE-01` (J2 multi-byte `0xF40D` stationary false-positive):** Derived `ENGINE_REQUEST`, `ENGINE_RESPONSE`, and `SPEED_DID` in `crates/cli/vag-cli-diag/src/safety.rs` from `vag_uds_client::guard` constants, reconstructed the exact `[0x62, 0xF4, 0x0D, ...data]` positive-response PDU inside `road_speed_kmh`, and delegated decoding to `vag_uds_client::guard::road_speed`. Added unit tests verifying `&[]` and `&[0x00, 0x0A]` return `None` / `NotStationary::Unknown`, while `&[0]` returns `Some(0)` / `Ok` and `&[30]` returns `Some(30)` / `NotStationary::Moving(30)`.
- **Closed `SAFE-02` (`units --identify` Mode-09 guard, `--while-driving` advice gating, and witness docs):**
  - Routed OBD-II Mode-09 DIDs (`F802`, `F804`, `F80A`) in `crates/cli/vag-cli-diag/src/car.rs::identification` through a second `scan::scan_dids` call sharing `&mut guard`, followed by `guard.confirm(&mut uds)` and halt checking before rendering output, while keeping the first sweep's `stats.asked == 256` intact for `tests/e2e/demo/identify.md`.
  - Restricted the `--while-driving` error hint strictly to `safety::NotStationary::Moving(_)` (omitted on `NotStationary::Unknown`), keeping the `--while-driving` CLI flag and `tests/e2e/moving/refused.md` green.
  - Added 4 TDD unit tests in `car::tests` covering `Moving` vs `Unknown` advice rendering, Mode-09 silence halting, and final `guard.confirm` witness failure halting.
  - Updated drifted witness documentation in `crates/cli/vag-cli-diag/src/scan.rs` and `AGENTS.md` (with `GEMINI.md` symlinked to `AGENTS.md`).
- **Completed `SAFE-04` part 1 (`tests/levels.rs:527`):** Updated the stale `faults[0].stderr` assertion in `crates/cli/vag-cli-diag/tests/levels.rs` to match commit `e5715b14` (`note: no answer from 70E, listed by the gateway`) and removed the resolved `Pre-Existing Test Failure` subsection from `.planning/BACKLOG.md`.
- **Preserved read-only UDS safety boundary:** `crates/uds/` had zero diff; UDS allowlist remains strictly `{0x10, 0x19, 0x22, 0x3E}` and `tests/e2e/` had zero diff.

## ESP32-C3 Firmware Static-RAM Budget (`just fw-ram`)

Measured before Task 1 edits and re-verified after Task 3 commit (`crates/dash/vag-dash-fw/ram-budget.sh`):

| Build | Section / Metric | Before (B) | After (B) | Delta (B) | Limit / Margin |
|-------|------------------|-----------:|----------:|----------:|----------------|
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

Each task was committed atomically:

1. **Task 1 (tracer): Unify `safety::road_speed_kmh` with `vag_uds_client::guard::road_speed`** - `a4cf5315` (`fix(04-01)`)
2. **Task 2 (TDD): Guard Mode-09 reads, gate `--while-driving` hint, and fix witness docs** - `93e37e9b` (`fix(04-01)`)
3. **Task 3: Align `tests/levels.rs:527` and remove resolved BACKLOG entry** - `4dfc8bd7` (`test(04-01)`)

## Files Created/Modified

- `crates/cli/vag-cli-diag/src/safety.rs` - Derived speed constants from `vag_uds_client::guard`, delegated `road_speed_kmh` decoding to `guard::road_speed` via 4-byte PDU reconstruction, and added payload length unit tests.
- `crates/cli/vag-cli-diag/src/car.rs` - Gated `--while-driving` help to `NotStationary::Moving(_)`, routed Mode-09 DIDs through a second `scan::scan_dids` sharing `&mut guard` + `guard.confirm`, and added 4 TDD unit tests.
- `crates/cli/vag-cli-diag/src/scan.rs` - Updated module doc comment to reflect `0xF187` witness probing/re-reading and guarded Mode-09 reads in `units --identify <unit>`.
- `AGENTS.md` - Replaced outdated "Two gaps in that command today" wording in `## Safety (MANDATORY)` with current witness and guarded Mode-09 behavior.
- `crates/cli/vag-cli-diag/tests/levels.rs` - Updated line 527 assertion to expect `note: no answer from 70E, listed by the gateway`.
- `.planning/BACKLOG.md` - Removed resolved `Pre-Existing Test Failure` subsection for `levels.rs:527`.

## Decisions Made

None - followed plan as specified.

## Deviations from Plan

None - plan executed exactly as written.

## Issues Encountered

- Running `cargo clippy -p vag-cli-diag --all-targets -- -D warnings` on Task 2 flagged `clippy::drop_non_drop` on an explicit `drop(guard);` before `monitor.halted()`; removed the redundant call so NLL releases the borrow cleanly.
- Running `VAGCAN_DASH_WASM_REQUIRED=1 cargo test -p vag-cli-diag` attached to an 80-column PTY tripped a pre-existing, out-of-scope width-sensitive test (`setup::sources::tests::the_listing_is_a_table_with_the_path_last_and_the_stale_row_marked`) when macOS `/var/folders/...` tmpdir paths wrap at 80 columns. Non-TTY execution (matching CI / `just test` piping) passed all 472 unit tests and all 3 integration suites (`bus_on_ctrl_c`, `dev_vcds_split`, `levels`) cleanly.

## User Setup Required

None - no external service configuration required.

## Next Phase Readiness

- `SAFE-01`, `SAFE-02`, and `SAFE-04` part 1 (`levels.rs:527`) are complete and verified (`vag-cli-diag`, `vag-cli`, `source_guard`, `just e2e`, `just no-std`, `just fw-ram`, `just dead-code`, `just fmt-check`, and clippy all green).
- Ready to execute Plan `04-02` (`SAFE-03` excluded research crate CI checks and remaining `SAFE-04` hygiene wins + full `just check`).

## Self-Check: PASSED

- Verified modified files exist on disk (`safety.rs`, `car.rs`, `scan.rs`, `AGENTS.md`, `levels.rs`, `BACKLOG.md`, `04-01-SUMMARY.md`).
- Verified all 3 task commits (`a4cf5315`, `93e37e9b`, `4dfc8bd7`) are ancestors of `HEAD`.

---
*Phase: 04-vehicle-safety-fixes-ci-hygiene*
*Completed: 2026-12-04*
