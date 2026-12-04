# Phase 4: Vehicle-Safety Fixes & CI Hygiene - Context

**Gathered:** 2026-12-04
**Status:** Ready for planning

<domain>
## Phase Boundary

Close both laptop-side vehicle-safety boundary gaps (`safety::road_speed_kmh` multi-byte J2 bug and `units --identify` unguarded Mode-09 DIDs `F802`/`F804`/`F80A`), gate `--while-driving` hints to `NotStationary::Moving(_)`, fix drifted witness docs, wire excluded host research crates (`roles-sweep`, `odis-dtc/dump`) into `just research-check` and CI, land targeted hygiene wins (`datadir.rs` live-PID check, `just install` WASM enforcement, `bench.sh` reflash prompt, pre-existing `tests/levels.rs:527` fix), and verify full `just check` + `just fw-ram` (0 B delta) + `skill-commands.py` green.

</domain>

<decisions>
## Implementation Decisions

### Vehicle-Safety Fixes (SAFE-01, SAFE-02)
- **D-01:** Unify laptop `crates/cli/vag-cli-diag/src/safety.rs::road_speed_kmh` with `vag_uds_client::guard::road_speed` using exact 4-byte UDS positive-response PDU framing (`[0x62, 0xF4, 0x0D, kmh]` — without adding SRAM to `vag-dash-fw`), add unit tests covering `&[]`, `&[0x00, 0x0A]` (multi-byte rejected as `None`), `&[0]`, and `&[30]`, and verify a **0 B** ESP32-C3 static-RAM delta via `just fw-ram` (before & after).
- **D-02:** Route Mode-09 DIDs (`F802`, `F804`, `F80A`) in `crates/cli/vag-cli-diag/src/car.rs` (`units --identify <unit>`) through a second `scan::scan_dids` call sharing `&mut scan::Guard` + `guard.confirm` so they sit inside the silence/anomaly guard while preserving `stats.asked == 256` in `tests/e2e/demo/identify.md`.
- **D-03:** Restrict the `--while-driving` error help hint strictly to `NotStationary::Moving(_)` (never suggesting `--while-driving` on `NotStationary::Unknown`), keeping the `--while-driving` CLI flag and pinned CLI/e2e tests (`crates/cli/vag-cli/src/main.rs`, `tests/e2e/moving/refused.md`) passing.
- **D-04:** Fix drifted witness documentation in `crates/cli/vag-cli-diag/src/scan.rs` and `AGENTS.md` to match the actual implementation accurately.

### Excluded Research Crates & CI Hygiene (SAFE-03)
- **D-05:** Add `"research/measure/roles-sweep"` to root `Cargo.toml` `[workspace].exclude`.
- **D-06:** Add an explicit `just research-check` recipe targeting ONLY `research/measure/roles-sweep` and `research/odis-dtc/dump` (fmt-check, clippy `-D warnings`, test — never globbing archived or ESP32 crates), add both to `just fmt` and `just check`, and add the corresponding CI job in `.github/workflows/ci.yml` (with Linux `libdbus-1-dev libudev-dev pkg-config` if needed by transitive deps).

### Hygiene Quick Wins & Green `just check` (SAFE-04)
- **D-07:** Update `crates/cli/vag-cli-core/src/datadir.rs::remove_stale_copies` to skip files owned by a live PID (covered by a unit test using the current process PID).
- **D-08:** Enforce `VAGCAN_DASH_WASM_REQUIRED=1` in `just install` so `vagcan dev dash edit` never silently ships with an empty embedded WASM payload.
- **D-09:** At the end of `research/dash/bench.sh`, when stdin is a TTY (`[ -t 0 ]`), prompt `Reflash now? [d]ash / [s]lcan / [N]o` (default `N`; `d`/`D` runs `just fw-flash dash`, `s`/`S` runs `just fw-flash slcan`); when non-interactive (no TTY), print the warning banner and exit without blocking.
- **D-10:** Fix the pre-existing stale assertion in `crates/cli/vag-cli-diag/tests/levels.rs:527` (from commit `e5715b14`, which updated `faults.rs` and e2e goldens to `note: no answer from 70E, listed by the gateway` without updating `levels.rs`), remove that item from `.planning/BACKLOG.md` once fixed, and verify the entire `just check` suite (all recipes including `research-check` and `fw-ram`) plus `python3 research/tools/skill-commands.py` passes 100% green.

### the agent's Discretion
- Exact helper design for checking live PIDs on Unix/macOS (`kill(pid, 0)` or `libc`/`std::process::Command` — keep zero new dependencies if possible or reuse an existing workspace dep) in `datadir.rs`.
- Exact wave split (e.g., Plan 04-01 for `SAFE-01` + `SAFE-02` vehicle-safety fixes + `levels.rs:527`, Plan 04-02 for `SAFE-03` + `SAFE-04` CI/justfile/hygiene + full `just check` & `fw-ram` delta verification).

</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Project & Planning
- `.planning/ROADMAP.md` — Phase 4 goal, requirements (`SAFE-01..04`), and 4 success criteria
- `.planning/REQUIREMENTS.md` — Detailed definitions of `SAFE-01` through `SAFE-04`
- `.planning/research/PITFALLS.md` — Pitfalls #5 (`guard::road_speed` 4-byte PDU vs stripped payload, Mode-09 second `scan_dids` preserving `stats.asked == 256`, `--while-driving` pinned CLI tests), #8 (`just research-check` explicit paths & CI Linux deps)
- `.planning/codebase/CONCERNS.md` — Safety J2/J3, `datadir.rs` PID check, `just install` WASM check, `bench.sh` reflash prompt
- `AGENTS.md` — Mandatory safety rules, formatting rules, `just check`, `just dead-code`, `just fw-ram`

### Source Files Modified in Phase 4
- `crates/cli/vag-cli-diag/src/safety.rs` & `crates/uds/vag-uds-client/src/guard.rs`
- `crates/cli/vag-cli-diag/src/car.rs` & `crates/cli/vag-cli-diag/src/scan.rs`
- `crates/cli/vag-cli-diag/tests/levels.rs` (line 527)
- `crates/cli/vag-cli-core/src/datadir.rs`
- `Cargo.toml`, `justfile`, `.github/workflows/ci.yml`
- `research/dash/bench.sh`
- `research/measure/roles-sweep/`, `research/odis-dtc/dump/`

</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Assets
- `vag_uds_client::guard::road_speed` already validates exact 4-byte `[0x62, 0xF4, 0x0D, kmh]` responses in `no_std`.
- `scan::scan_dids` already accepts `&mut scan::Guard` and checks `guard.confirm` on every read.
- `just fw-ram` (`crates/dash/vag-dash-fw/ram-budget.sh`) measures both BLE and no-BLE firmware builds and enforces static-RAM ceilings / stack floors.

### Established Patterns
- Never add UDS write services (allowlist strictly `0x10`, `0x19`, `0x22`, `0x3E`).
- `just dead-code` uses `--workspace` (never `--all-targets`).
- `rustfmt.toml` uses hard tabs (`tab_spaces = 2`, `max_width = 150`, edition 2024); `just fmt` formats workspace + `host` + `fw` (and after D-06, `roles-sweep` + `odis-dtc/dump` too).
- Every commit uses Conventional Commits with an impersonal subject and ends with `Assisted-By: Gemini 4 Neon <noreply@google.com>` (never `Co-Authored-By:`).

### Integration Points
- Running `just check` will build `research/dash/host/target/` via `host-check`, which Phase 5 immediately reuses for `dashsim --preview` OLED asset generation.
- `just e2e` builds `target/e2e/vagcan` which `python3 research/tools/skill-commands.py target/e2e/vagcan` validates cleanly.

</code_context>

<specifics>
## Specific Ideas

- Capture `just fw-ram` output **before** and **after** Phase 4 edits and record the exact 0 B static-RAM delta in the plan summary.
- Verify `tests/e2e/demo/identify.md` (`stats.asked == 256`) and `tests/e2e/moving/refused.md` stay green with zero regressions.
- Check whether `research/measure/roles-sweep` and `research/odis-dtc/dump` have any clippy warnings or formatting drift before wiring `just research-check` into `just check` and CI, and fix them cleanly if so.

</specifics>

<deferred>
## Deferred Ideas

None — discussion stayed within phase scope.

</deferred>

---

*Phase: 04-vehicle-safety-fixes-ci-hygiene*
*Context gathered: 2026-12-04*
