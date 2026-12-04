---
phase: 04-vehicle-safety-fixes-ci-hygiene
verified: 2026-12-04T18:47:00Z
status: passed
score: 12/12 must-haves verified
covered_files:
  - .github/workflows/ci.yml
  - .planning/phases/04-vehicle-safety-fixes-ci-hygiene/04-01-PLAN.md
  - .planning/phases/04-vehicle-safety-fixes-ci-hygiene/04-01-SUMMARY.md
  - .planning/phases/04-vehicle-safety-fixes-ci-hygiene/04-02-PLAN.md
  - .planning/phases/04-vehicle-safety-fixes-ci-hygiene/04-02-SUMMARY.md
  - AGENTS.md
  - Cargo.toml
  - crates/cli/vag-cli-core/Cargo.toml
  - crates/cli/vag-cli-core/src/datadir.rs
  - crates/cli/vag-cli-diag/src/car.rs
  - crates/cli/vag-cli-diag/src/safety.rs
  - crates/cli/vag-cli-diag/src/scan.rs
  - crates/cli/vag-cli-diag/tests/levels.rs
  - justfile
  - research/dash/bench.sh
covered_digest: "v4:sha256:594a6a4a8da39deb31610dab4e98665bb863e21f5ed5d6c0053476258c110d37"
behavior_unverified: 0
overrides_applied: 0
---

# Phase 4: Vehicle-Safety Fixes & CI Hygiene Verification Report

**Phase Goal:** Both laptop vehicle-safety boundary leaks are closed without regressing firmware static RAM or pinned CLI contracts, active excluded host research crates are gated in `just` and CI, and the full verification suite passes green.
**Verified:** 2026-12-04T18:47:00Z
**Status:** passed
**Re-verification:** No — initial verification

## Goal Achievement

### Observable Truths

All 4 ROADMAP Success Criteria and all 12 PLAN `must_haves.truths` (across `04-01-PLAN.md` and `04-02-PLAN.md`) were independently verified against the codebase and live command execution:

| # | Truth | Status | Evidence |
| --- | --- | --- | --- |
| 1 | Laptop moving-car detection (`safety::road_speed_kmh`) reuses `vag_uds_client::guard::road_speed` with exact 4-byte UDS PDU `[0x62, 0xF4, 0x0D, kmh]` framing, rejecting `&[]` and `&[0x00, 0x0A]` as `None` (`NotStationary::Unknown`) while accepting `&[0]` as `Some(0)` and `&[30]` as `Some(30)` (SAFE-01, D-01) | ✓ VERIFIED | Inspected `crates/cli/vag-cli-diag/src/safety.rs:18-41`: `ENGINE_REQUEST`, `ENGINE_RESPONSE`, and `SPEED_DID` derive from `vag_uds_client::guard`; `road_speed_kmh` builds `[0x62, SPEED_REQUEST[1], SPEED_REQUEST[2], ...data]` and delegates to `vag_uds_client::guard::road_speed(&pdu)` (`guard.rs:297-302`). Live `cargo test -p vag-cli-diag --lib safety` passed (5 passed, including `only_an_exact_one_byte_payload_counts_as_a_road_speed` and `the_guard_runs_over_any_link_and_hands_it_back`). |
| 2 | ESP32-C3 firmware static-RAM delta across `just fw-ram` (BLE and no-BLE builds) is strictly 0 B and `crates/uds/vag-uds-client/src/guard.rs` is untouched (SAFE-01, D-01) | ✓ VERIFIED | `git diff 73dea267..HEAD -- crates/uds/` is empty (0 bytes changed). Live `just fw-ram` measured `dash, ble` static `137832 B` (`.data 7708`, `.bss 130124`, `.noinit 0`, `.stack 167356 B`) and `dash, no-ble` static `128780 B` (`.data 1980`, `.bss 126800`, `.noinit 0`, `.stack 189136 B`) — strictly 0 B delta vs pre-edit baseline (`137832 B` / `128780 B`). |
| 3 | `units --identify <unit>` routes OBD-II Mode-09 DIDs (`F802`, `F804`, `F80A`) through a second `scan::scan_dids` call sharing `&mut scan::Guard` plus `guard.confirm`, halting with a STOPPED notice on silence or witness failure while preserving `stats.asked == 256` in `tests/e2e/demo/identify.md` (SAFE-02, D-02) | ✓ VERIFIED | Inspected `crates/cli/vag-cli-diag/src/car.rs:641-709`: first `scan::scan_dids` runs strictly on `F100-F1FF` (`stats.asked == 256`); second `scan::scan_dids` runs over `vag_data_labels::obd::VEHICLE_INFO` (`F802`, `F804`, `F80A`) sharing `&mut guard`, followed by `guard.confirm(&mut uds).await` and `monitor.halted()` check bailing with `"the read was stopped"`. Live `cargo test -p vag-cli-diag --lib car` passed (29 passed, including `identification_halts_when_unit_goes_silent_on_mode_09_reads` and `identification_halts_when_final_confirm_witness_fails`), `cargo test -p vag-cli-diag --lib scan` passed (8 passed), and live `just e2e` passed all 5 cases of `tests/e2e/demo/identify.md` with empty `git diff 73dea267..HEAD -- tests/e2e/`. |
| 4 | The `--while-driving` error help hint in `units --identify <unit>` is emitted strictly on `NotStationary::Moving(_)` and never on `NotStationary::Unknown`, keeping the CLI flag and `tests/e2e/moving/refused.md` passing (SAFE-02, D-03) | ✓ VERIFIED | Inspected `crates/cli/vag-cli-diag/src/car.rs:590-603`: `.help("to read it while driving anyway, add \`--while-driving\`")` is guarded by `if matches!(why, safety::NotStationary::Moving(_))`. Live `cargo test -p vag-cli-diag --lib car` verified `identification_offers_while_driving_when_car_is_moving` and `identification_omits_while_driving_when_speed_is_unknown`; `cargo test -p vag-cli -- every_sweep_is_refused_on_a_moving_car` passed (1 passed); live `just e2e` passed both cases of `tests/e2e/moving/refused.md`. |
| 5 | Witness documentation in `crates/cli/vag-cli-diag/src/scan.rs` and `AGENTS.md` accurately reflects `0xF187` witness probing/re-reading and guarded Mode-09 reads in `units --identify <unit>` (SAFE-02, D-04) | ✓ VERIFIED | Inspected `crates/cli/vag-cli-diag/src/scan.rs:21-27` and `AGENTS.md:130-134`: both accurately document `0xF187` witness probing/re-reading, `Guard::confirm`, and guarded Mode-09 reads (`F802`, `F804`, `F80A`), with zero leftover stale "Two gaps in that command today" wording. |
| 6 | Pre-existing stale assertion at `crates/cli/vag-cli-diag/tests/levels.rs:527` expects `note: no answer from 70E, listed by the gateway` and the resolved entry is removed from `.planning/BACKLOG.md` (SAFE-04, D-10) | ✓ VERIFIED | Inspected `crates/cli/vag-cli-diag/tests/levels.rs:525-531` and `.planning/BACKLOG.md`: stale assertion updated and resolved `Pre-Existing Test Failure` subsection removed. Live `cargo test -p vag-cli-diag --test levels` passed (1 passed). |
| 7 | `research/measure/roles-sweep` is excluded in root `Cargo.toml` `[workspace].exclude` (SAFE-03, D-05) | ✓ VERIFIED | Inspected `Cargo.toml:71-77`: `"research/measure/roles-sweep"` is explicitly listed in `[workspace].exclude` beside `"research/odis-dtc/dump"`. |
| 8 | `just research-check` checks ONLY `research/measure/roles-sweep` and `research/odis-dtc/dump` (fmt-check, clippy `-D warnings`, test — never globbing archived or ESP32 crates), both are wired into `just fmt` and `just check`, and `.github/workflows/ci.yml` runs a `research` job with `libdbus-1-dev libudev-dev pkg-config` (SAFE-03, D-06) | ✓ VERIFIED | Inspected `justfile:18-19,110-115,164-170,184` and `.github/workflows/ci.yml:191-212`: explicit `roles_sweep` and `odis_dtc_dump` variables (no globbing), wired into `fmt`, `research-check`, and `check`; CI `research` job installs `libdbus-1-dev libudev-dev pkg-config` and invokes `just research-check`. Live `just research-check` exited 0. |
| 9 | `just install` enforces `VAGCAN_DASH_WASM_REQUIRED=1` so `vagcan dev dash edit` never silently ships with an empty WASM payload (SAFE-04, D-08) | ✓ VERIFIED | Inspected `justfile:84-85`: `install *args:` runs `VAGCAN_DASH_WASM_REQUIRED=1 cargo install --force --path crates/cli/vag-cli {{args}}`. |
| 10 | `crates/cli/vag-cli-core/src/datadir.rs::remove_stale_copies` skips staging files owned by a live PID, handling `pid == 0`, `pid_t` overflow, and `EPERM`, covered by unit tests (SAFE-04, D-07) | ✓ VERIFIED | Inspected `crates/cli/vag-cli-core/Cargo.toml:52-54` (`libc = "0.2"` under `[target.'cfg(unix)'.dependencies]`) and `crates/cli/vag-cli-core/src/datadir.rs:409-456` (`stale_copy_pid` + `pid_is_alive` guarding `pid == 0`, `libc::pid_t::try_from`, `libc::kill(raw, 0)`, and `EPERM`). Live `cargo test -p vag-cli-core --lib datadir` passed (20 passed, including `a_live_process_staging_file_is_not_removed`). |
| 11 | `research/dash/bench.sh` passes `bash -n` and prompts `Reflash now? [d]ash / [s]lcan / [N]o` (default `N`) when stdin is a TTY (`[ -t 0 ]`), executing `just fw-flash dash`/`slcan` on `d`/`s` and exiting non-blocking when non-interactive (SAFE-04, D-09) | ✓ VERIFIED | Inspected `research/dash/bench.sh:81-89`: gated by `if [ -t 0 ]; then`, prompts `Reflash now? [d]ash / [s]lcan / [N]o: `, dispatches `d|D` to `ESP_PORT="$ESP" just fw-flash dash` and `s|S` to `ESP_PORT="$ESP" just fw-flash slcan`, default no-op. Live `bash -n research/dash/bench.sh` exited 0. |
| 12 | Workspace verification suite (`fmt-check`, `clippy`, `no-std`, `dead-code`, `research-check`, `e2e`, `fw-ram`), `skill-commands.py`, read-only UDS allowlist (`0x10`, `0x19`, `0x22`, `0x3E`), and commit/worktree hygiene all pass green (SAFE-01..04) | ✓ VERIFIED | Live runs of `just fmt-check`, `just clippy`, `just no-std`, `just dead-code`, `just research-check`, `just e2e`, `just fw-ram`, and `python3 research/tools/skill-commands.py target/e2e/vagcan` (15 commands verified) all exited 0. `READ_ONLY_ALLOWLIST` in `crates/uds/vag-uds-client/src/pdu.rs:16` remains strictly `&[0x10, 0x19, 0x22, 0x3E]`. All 7 Phase 4 commits use impersonal Conventional Commits with `Assisted-By: Gemini 4 Neon <noreply@google.com>` and 0 `Co-Authored-By:` lines; `git status --short` is clean. |

**Score:** 12/12 truths verified (0 present, behavior-unverified)

### Required Artifacts

All 10 declared `must_haves.artifacts` across `04-01-PLAN.md` (5) and `04-02-PLAN.md` (5) passed `gsd-tools query verify.artifacts` (10/10 `passed: true`, 0 issues), plus supporting files verified directly:

| Artifact | Expected | Status | Details |
| --- | --- | --- | --- |
| `crates/cli/vag-cli-diag/src/safety.rs` | Unified road-speed decoder calling `vag_uds_client::guard::road_speed` + 4 payload tests | ✓ VERIFIED | Reconstructs 4-byte `[0x62, 0xF4, 0x0D, ...data]` PDU and delegates to `guard::road_speed`; 5 unit tests pass |
| `crates/uds/vag-uds-client/src/guard.rs` | Untouched (`0 B` firmware SRAM delta) with `road_speed` + `READ_ONLY_ALLOWLIST` intact | ✓ VERIFIED | Zero git diff in Phase 4 (`crates/uds/` untouched) |
| `crates/cli/vag-cli-diag/src/car.rs` | Guarded Mode-09 `scan::scan_dids` + `guard.confirm` + `Moving(_)`-gated `--while-driving` hint | ✓ VERIFIED | Second `scan::scan_dids` shares `&mut guard` + `guard.confirm`; 29 unit tests pass |
| `crates/cli/vag-cli-diag/src/scan.rs` | Updated module docs matching `0xF187` witness + guarded Mode-09 reads | ✓ VERIFIED | Lines 21–27 accurately describe `units --identify <unit>` witness and Mode-09 guarding; 8 unit tests pass |
| `AGENTS.md` | Updated Safety and excluded-crate sections (`0xF187`, `F802`, `research-check`) | ✓ VERIFIED | Lines 25, 81–88, 130–134 aligned with code and `justfile` |
| `crates/cli/vag-cli-diag/tests/levels.rs` | Line 527 expects `note: no answer from 70E, listed by the gateway` | ✓ VERIFIED | Updated lines 525–531; integration test passes |
| `Cargo.toml` | `"research/measure/roles-sweep"` in `[workspace].exclude` | ✓ VERIFIED | Line 75 beside `"research/odis-dtc/dump"` |
| `justfile` | Explicit `research-check`, updated `fmt`/`check`, `VAGCAN_DASH_WASM_REQUIRED=1` in `install` | ✓ VERIFIED | Lines 18–19, 84–85, 110–115, 164–170, 184 |
| `.github/workflows/ci.yml` | `research` job with `libdbus-1-dev libudev-dev pkg-config` calling `just research-check` | ✓ VERIFIED | Lines 191–212; adheres to just-first CI rule |
| `crates/cli/vag-cli-core/Cargo.toml` | Target-gated `libc = "0.2"` under `[target.'cfg(unix)'.dependencies]` | ✓ VERIFIED | Lines 52–54; reuses existing workspace dep |
| `crates/cli/vag-cli-core/src/datadir.rs` | `stale_copy_pid` + `pid_is_alive` (`pid == 0`, `pid_t` overflow, `EPERM`) + live-PID tests | ✓ VERIFIED | Lines 409–456, 788–855; 20 unit tests pass |
| `research/dash/bench.sh` | TTY-guarded `[d]ash / [s]lcan / [N]o` reflash prompt passing `bash -n` | ✓ VERIFIED | Lines 10–13, 81–89; `bash -n` passes |

### Key Link Verification

All 7 declared `must_haves.key_links` across `04-01-PLAN.md` (3) and `04-02-PLAN.md` (4) passed `gsd-tools query verify.key-links` (7/7 `verified: true`):

| From | To | Via | Status | Details |
| --- | --- | --- | --- | --- |
| `crates/cli/vag-cli-diag/src/safety.rs` | `crates/uds/vag-uds-client/src/guard.rs` | `road_speed_kmh` reconstructs `[0x62, 0xF4, 0x0D, ...data]` and calls `vag_uds_client::guard::road_speed` | ✓ WIRED | Lines 18, 22–27, 36–40 |
| `crates/cli/vag-cli-diag/src/car.rs` | `crates/cli/vag-cli-diag/src/scan.rs` | `identification` runs second `scan::scan_dids` over `VEHICLE_INFO` sharing `&mut guard` + `guard.confirm(&mut uds)` | ✓ WIRED | Lines 679–705 |
| `crates/cli/vag-cli-diag/src/car.rs` | `crates/cli/vag-cli-diag/src/safety.rs` | `identification` matches `safety::NotStationary::Moving(_)` before appending `--while-driving` help | ✓ WIRED | Lines 591–601 |
| `.github/workflows/ci.yml` | `justfile` | CI `research` job invokes `just research-check` | ✓ WIRED | `ci.yml:212` → `justfile:164` |
| `justfile` | `research/measure/roles-sweep/Cargo.toml` | `research-check` and `fmt` target `roles_sweep` explicitly | ✓ WIRED | `justfile:18,114,165-167` |
| `justfile` | `research/odis-dtc/dump/Cargo.toml` | `research-check` and `fmt` target `odis_dtc_dump` explicitly | ✓ WIRED | `justfile:19,115,168-170` |
| `crates/cli/vag-cli-core/src/datadir.rs` | `crates/cli/vag-cli-core/Cargo.toml` | Unix `pid_is_alive` calls `libc::kill(raw, 0)` | ✓ WIRED | `datadir.rs:444-450`, `Cargo.toml:52-54` |

### Data-Flow Trace (Level 4)

| Artifact | Data Variable | Source | Produces Real Data | Status |
| --- | --- | --- | --- | --- |
| `crates/cli/vag-cli-diag/src/safety.rs` | `pdu` / `speed` | Live UDS `0x22 F40D` response via `uds.read_data_by_identifier(SPEED_DID)` → `guard::road_speed(&pdu)` | Yes — exact 4-byte PDU validation | ✓ FLOWING |
| `crates/cli/vag-cli-diag/src/car.rs` | `info` / `guard.monitor.halted()` | Live UDS `0x22` reads of `F802`/`F804`/`F80A` via `scan::scan_dids(..., &mut guard)` → `guard.confirm(&mut uds)` | Yes — real ECU hits decoded; silence/witness failure halts before render | ✓ FLOWING |
| `crates/cli/vag-cli-core/src/datadir.rs` | `pid` / `pid_is_alive(pid)` | Directory entry filename `.<name>.<pid>.copying` → `libc::kill(raw, 0)` OS liveness probe | Yes — OS kernel process table check (`0` / `EPERM` vs `ESRCH`) | ✓ FLOWING |

### Behavioral Spot-Checks

Every check below was executed live in the verifier's own process:

| Behavior | Command | Result | Status |
| --- | --- | --- | --- |
| `SAFE-01` road-speed PDU unit tests | `cargo test -p vag-cli-diag --lib safety` | 5 passed, 0 failed | ✓ PASS |
| `SAFE-02` `units --identify` Mode-09 & hint tests | `cargo test -p vag-cli-diag --lib car` | 29 passed, 0 failed | ✓ PASS |
| `SAFE-02` sweep guard tests | `cargo test -p vag-cli-diag --lib scan` | 8 passed, 0 failed | ✓ PASS |
| `SAFE-04` `levels.rs:527` integration test | `cargo test -p vag-cli-diag --test levels` | 1 passed, 0 failed | ✓ PASS |
| `SAFE-04` `datadir` live-PID unit tests | `cargo test -p vag-cli-core --lib datadir` | 20 passed, 0 failed | ✓ PASS |
| Source glyph guard | `cargo test -p vag-cli-core --test source_guard` | 4 passed, 0 failed | ✓ PASS |
| Moving-car CLI contract test | `cargo test -p vag-cli -- every_sweep_is_refused_on_a_moving_car` | 1 passed, 0 failed | ✓ PASS |
| `bench.sh` shell syntax | `bash -n research/dash/bench.sh` | exit 0 | ✓ PASS |
| Workspace formatting | `just fmt-check` | exit 0 | ✓ PASS |
| Workspace clippy | `just clippy` | exit 0 | ✓ PASS |
| Embedded `no_std` target check | `just no-std` | exit 0 | ✓ PASS |
| Workspace dead-code check | `just dead-code` | exit 0 | ✓ PASS |
| `SAFE-03` excluded research crates check | `just research-check` | exit 0 (`roles-sweep` + `odis-dtc/dump` fmt, clippy, test) | ✓ PASS |
| End-to-end virtual-car suite | `just e2e` | exit 0 (all suites including `identify.md` 5/5 and `moving/refused.md` 2/2) | ✓ PASS |
| Skill command validation | `python3 research/tools/skill-commands.py target/e2e/vagcan` | exit 0 (15 commands verified) | ✓ PASS |
| `SAFE-01` ESP32-C3 static-RAM budget | `just fw-ram` | `dash, ble`: `137832 B` static / `167356 B` stack; `dash, no-ble`: `128780 B` static / `189136 B` stack (**0 B delta**) | ✓ PASS |

### ESP32-C3 Static-RAM Verification (`just fw-ram`)

| Build | Section | Pre-Phase-4 Baseline (B) | Live Verified (B) | Delta (B) | Budget Margin |
| --- | --- | ---: | ---: | ---: | --- |
| `dash, ble` | Static (`.data` + `.bss` + `.noinit`) | 137,832 | 137,832 | 0 | 18,168 B under 156,000 B ceiling |
| `dash, ble` | `.stack` | 167,356 | 167,356 | 0 | 27,356 B above 140,000 B floor |
| `dash, no-ble` | Static (`.data` + `.bss` + `.noinit`) | 128,780 | 128,780 | 0 | 16,220 B under 145,000 B ceiling |
| `dash, no-ble` | `.stack` | 189,136 | 189,136 | 0 | 21,136 B above 168,000 B floor |

### Requirements Coverage

| Requirement | Source Plan | Description | Status | Evidence |
| --- | --- | --- | --- | --- |
| `SAFE-01` | `04-01-PLAN.md` | Unify `safety::road_speed_kmh` with `guard::road_speed` (exact 4-byte PDU, 4 payload unit tests, 0 B `fw-ram` delta) | ✓ SATISFIED | Truths #1, #2; `safety.rs` unit tests + live `just fw-ram` |
| `SAFE-02` | `04-01-PLAN.md` | Guard Mode-09 DIDs (`F802`, `F804`, `F80A`) via second `scan_dids` + `guard.confirm` (`stats.asked == 256`), `Moving(_)`-only `--while-driving` hint, aligned witness docs | ✓ SATISFIED | Truths #3, #4, #5; `car`/`scan` unit tests + `just e2e` |
| `SAFE-03` | `04-02-PLAN.md` | Exclude `research/measure/roles-sweep` in `Cargo.toml`; explicit `just research-check` in `just fmt`/`just check` and CI `research` job with Linux deps | ✓ SATISFIED | Truths #7, #8; `Cargo.toml`, `justfile`, `ci.yml`, live `just research-check` |
| `SAFE-04` | `04-01-PLAN.md`, `04-02-PLAN.md` | `datadir::remove_stale_copies` live-PID check, `VAGCAN_DASH_WASM_REQUIRED=1` in `just install`, `bench.sh` TTY reflash prompt, `levels.rs:527` fix, full CI checks + `skill-commands.py` | ✓ SATISFIED | Truths #6, #9, #10, #11, #12; `datadir`/`levels` tests, `bash -n`, CI recipes, `skill-commands.py` |

Orphaned requirements mapped to Phase 4 in `.planning/REQUIREMENTS.md`: None (4/4 claimed and verified).

### Anti-Patterns Found

| File | Line | Pattern | Severity | Impact |
| --- | --- | --- | --- | --- |
| *(none)* | — | Debt-marker scan (`TBD\|FIXME\|XXX`), UDS write-service audit, `Co-Authored-By:` check, and `git status` all returned 0 findings | — | None |

### Human Verification Required

None — all observable truths, behavioral invariants, firmware RAM budgets, and CLI/e2e contracts were verified programmatically.

### Gaps Summary

None — all 12 must-have truths across `SAFE-01`, `SAFE-02`, `SAFE-03`, and `SAFE-04` passed live verification with 0 gaps and 0 regressions. Phase 4 goal achieved.

---

_Verified: 2026-12-04T18:47:00Z_
_Verifier: the agent (gsd-verifier)_
