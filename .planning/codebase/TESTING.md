---
last_mapped_commit: 05e10a9e914c1b3917c04610cf9898a1de1ec149
last_mapped_at: 2026-12-04
---
# Testing Patterns

**Analysis Date:** 2026-12-04

## Test Framework

**Runner:**
- Built-in Rust test harness (`cargo test`, Rust edition 2024, MSRV 1.85), orchestrated via `justfile` recipes so local runs match `.github/workflows/ci.yml` 1:1.
- Async test runtime: `tokio` (`#[tokio::test]` and `#[tokio::test(start_paused = true)]`).
- CLI E2E snapshot/golden runner: `trycmd` `0.15` (`crates/cli/vag-cli/tests/e2e.rs`), driving real compiled `vagcan` binaries against the in-process virtual car (`crates/uds/vag-uds-sim`).
- Microbenchmarks: `criterion` `0.5` (`crates/data/vag-data-labels/benches/lookup.rs`).

**Assertion Library:**
- Standard `assert!`, `assert_eq!`, `assert_ne!`, `matches!`, and `std::panic::catch_unwind`.
- Custom output stream invariant helper: `vag_cli_core::verbosity::assert_split` (`crates/cli/vag-cli-core/src/verbosity.rs`).

**Run Commands:**
```bash
just check                    # Full CI gate: all 9 recipes in sequence
just test                     # Workspace unit + integration tests + wasm renderer build check
just e2e                      # Virtual-car trycmd golden suite (tests/e2e/)
just e2e trycmd=faults        # Run a subset of e2e cases by name filter
just e2e-bless                # Rewrite trycmd goldens (TRYCMD=overwrite); review diff after
just no-std                   # Verify no_std builds for riscv32imc-unknown-none-elf
just host-check               # fmt, clippy, and tests in excluded research/dash/host
just fw-check                 # fmt + clippy (BLE, no-BLE, all-features) in crates/dash/vag-dash-fw
just fw-ram                   # ESP32-C3 static RAM ceiling & stack floor check
just fmt-check                # Workspace rustfmt check
just clippy                   # Workspace clippy (--all-targets -- -D warnings)
just dead-code                # Dead-code check (--workspace only, --force-warn dead_code)
cargo bench -p vag-data-labels --bench lookup   # Label lookup Criterion benchmarks
```

**Important `e2e` Invocation Rule:**
- Always run E2E tests through `just e2e`, never bare `cargo test`. The `e2e` target is marked `test = false` in `crates/cli/vag-cli/Cargo.toml` because `cargo test` builds `vagcan` with `vag-cli-core/test-root` enabled (which prints a startup notice to stderr). `just e2e` builds the real `vagcan` binary, copies it to `$target/e2e/vagcan`, and passes `VAGCAN_E2E_BIN` to `cargo test -p vag-cli --test e2e`.

## Test File Organization

**Location:**
- **Unit tests:** Co-located in `#[cfg(test)] mod tests { ... }` at the bottom of implementation files, or extracted to sibling files when large (`crates/cli/vag-cli-core/src/bus/tests.rs`, `crates/uds/vag-uds-client/src/schedule/tests.rs`, `crates/uds/vag-uds-client/src/schedule/lifecycle_tests.rs`, `crates/uds/vag-uds-client/src/remote/tests.rs`).
- **Integration & invariant tests:** Under `tests/*.rs` inside each crate (`crates/cli/vag-cli-core/tests/`, `crates/cli/vag-cli-diag/tests/`, `crates/cli/vag-cli-measure/tests/`, `crates/cli/vag-cli/tests/`, `crates/dash/vag-dash-core/tests/`, `crates/dash/vag-dash-cfg/tests/`, `crates/uds/vag-uds-can/tests/`, `crates/uds/vag-uds-client/tests/`).
- **E2E golden sessions:** Under root `tests/e2e/<car>/`, executed by `crates/cli/vag-cli/tests/e2e.rs`.
- **Excluded bench-host crate tests:** Inside `research/dash/host/src/` (checked by `just host-check`).
- **Board logic tests:** Pure firmware logic lives in `crates/dash/vag-dash-core` (`no_std`) with 9 integration test files in `crates/dash/vag-dash-core/tests/` so board behavior runs natively on the host.

**Naming:**
- Integration test files name the subsystem or invariant tested (`source_guard.rs`, `no_real_home.rs`, `ctrl_c.rs`, `stderr_closed.rs`, `one_source.rs`, `sensors_guard.rs`, `exchange_waits.rs`, `stopwatch_silence.rs`).
- E2E directories name the virtual car scenario (`demo`, `flaky`, `moving`, `two-sources`, `vcds-only`), each containing a `car.toml` profile plus `*.md` literate console cases or `*.toml` + `*.stdout` + `*.stderr` split-stream cases.

**Structure:**
```text
crates/
├── uds/
│   ├── vag-uds-transport/src/mock.rs      # ScriptedCan & MockAsyncTransport (test-util)
│   ├── vag-uds-capture/src/replay.rs      # ReplayCan for CAN capture replay
│   ├── vag-uds-sim/src/                   # Virtual car on a pseudo-terminal
│   ├── vag-uds-can/tests/                 # isotp_over_slcan.rs, unit_link.rs
│   └── vag-uds-client/tests/              # async_uds.rs, e2e_replay.rs
├── dash/
│   ├── vag-dash-core/tests/               # 9 host-executed tests of board logic
│   └── vag-dash-cfg/tests/help.rs
├── cli/
│   ├── vag-cli-core/tests/                # source_guard.rs, bus_shutdown.rs, generated_plan.rs, fixtures/
│   ├── vag-cli-diag/tests/                # levels.rs, one_source.rs, sensors_guard.rs, bus_on_ctrl_c.rs, ...
│   ├── vag-cli-measure/tests/verbosity.rs
│   └── vag-cli/tests/                     # e2e.rs, ctrl_c.rs, no_real_home.rs, stderr_closed.rs
└── data/
    └── vag-data-labels/benches/lookup.rs  # Criterion benchmark
tests/e2e/
├── demo/        # car.toml, faults.md, identify.md, watch.md, measure.md, streams.{toml,stdout,stderr}, ...
├── flaky/       # car.toml, misbehaving.md, stopped.md (anomaly monitor & silent units)
├── moving/      # car.toml, adaptations.md, refused.md (moving-car safety refusals)
├── two-sources/ # car.toml, list.md, one-source.md, units.md (ODIS + VCDS independence)
└── vcds-only/   # car.toml, faults.md, source.md, stats.md, units.md (VCDS-only path)
```

Total test footprint: ~2,575 `#[test]` / `#[tokio::test]` cases across `crates/` and `research/dash/host/`, plus 5 virtual-car E2E suites (~25 trycmd case files).

## Test Structure

**Suite Organization:**
Use small local builder closures and descriptive sentence-style test names (`crates/cli/vag-cli-core/src/report.rs`):
```rust
#[cfg(test)]
mod tests {
	use super::{Advice as _, Colour, Hint, find, hints, render};
	use anyhow::{Context as _, anyhow};

	#[test]
	fn notes_come_before_help_whatever_the_order_they_were_attached_in() {
		let err = anyhow!("the car is moving (42 km/h)")
			.help("stop the car and run `vagcan adaptations 713` again")
			.note("adaptations are read only on a parked car");
		assert_eq!(
			render(&err, 0, Colour::Never),
			"error: the car is moving (42 km/h)\n\
			 \n\
			 note: adaptations are read only on a parked car\n\
			 help: stop the car and run `vagcan adaptations 713` again\n"
		);
	}
}
```

**Patterns:**
- **Dedicated single-process test binaries for process-global state:** Tests that mutate process-wide `HOME`/`VAGCAN_HOME`, verbosity level, or run `Capture::start_all` live in their own integration test file (`crates/cli/vag-cli-diag/tests/levels.rs`, `crates/cli/vag-cli-diag/tests/watch_records_units.rs`) or re-exec themselves as child processes (`crates/cli/vag-cli-diag/tests/one_source.rs`) so they never race with parallel test threads (`std::env::set_var` is avoided in multi-threaded processes).
- **Compile-time & source-scanning invariant guards:**
  - `crates/cli/vag-cli-core/tests/source_guard.rs` scans non-test `src/` lines across all 5 CLI crates to forbid literal `·`/`•` separators and direct store openings bypassing `source::Run`.
  - `crates/cli/vag-cli-core/tests/generated_plan.rs` has `#![deny(warnings)]` and `include!`s a checked-in generated firmware plan (`fixtures/lever_plan.rs`) so `dash::to_rust` output is compile-checked even though CI builds `vag-dash-fw` with an empty plan.
  - `crates/cli/vag-cli/src/main.rs` holds CLI grammar/safety/wording invariants (`the_top_level_is_only_what_needs_a_car`, `the_global_flags_are_shown_only_where_they_mean_something`, `what_the_board_refuses_is_refused_here_before_anything_is_opened`).

## Mocking

**Framework:** Hand-written deterministic trait fakes — no `mockall` or macro-based mocking crates.

**Shared Test Utilities (behind `test-util` / `test-root` Cargo features):**
- `vag-uds-transport` (`features = ["test-util"]`, `crates/uds/vag-uds-transport/src/mock.rs`):
  - `ScriptedCan` — implements `RawCanTransport`; asserts exact sent `CanFrame`s via `ScriptStep::ExpectSend` and yields `ScriptStep::Reply`.
  - `MockAsyncTransport` — implements `AsyncIsoTpTransport`; asserts ordered `(expected_req_pdu, canned_resp_pdu)` pairs and exposes `.sent()` and `.is_exhausted()`.
- `vag-uds-capture` (`crates/uds/vag-uds-capture/src/replay.rs`):
  - `ReplayCan` — implements `RawCanTransport` over recorded `CaptureRecord` sequences (used in `crates/uds/vag-uds-client/tests/e2e_replay.rs`).
- `vag-cli-core` (`features = ["test-util"]`):
  - `verbosity::Capture` & `verbosity::assert_split` — intercepts stdout/stderr writes in-process and restores state via `Drop`.
  - Scripted menu answer harness for `diag` setup tests.
- `vag-cli-core` (`features = ["test-root"]`):
  - Enabled in every CLI crate's `[dev-dependencies]` so test builds redirect `datadir::vagcan_dir()` to `/tmp/vagcan-test-roots/<pid>/.vagcan` instead of `$HOME/.vagcan`.

**Patterns:**
Scripted async UDS transport (`crates/uds/vag-uds-client/tests/async_uds.rs`):
```rust
#[tokio::test]
async fn rdbi_reads_vin_from_scripted_mock() {
	let vin = b"WVWZZZ1KZAW000001";
	let mut resp = vec![0x62, 0xF1, 0x90];
	resp.extend_from_slice(vin);
	let mock = MockAsyncTransport::new(vec![(vec![0x22, 0xF1, 0x90], resp)]);

	let mut uds = AsyncUdsClient::new(mock);
	let data = uds.read_data_by_identifier(0xF190).await.unwrap();

	assert_eq!(data, vin);
	assert!(uds.transport().is_exhausted());
}
```

In-memory multi-unit `UnitLink` fake (`crates/cli/vag-cli-diag/tests/levels.rs` and `crates/cli/vag-cli-core/src/bus/tests.rs`):
```rust
impl vag_uds_can::UnitLink for Car {
	type Channel = CarChannel;
	fn to_unit(self, request: CanId, _response: CanId) -> CarChannel { /* ... */ }
	fn release(channel: CarChannel) -> Car { channel.car }
}
```
Use local structs implementing `AsyncIsoTpTransport` (e.g., `MultiReplyMock` in `crates/uds/vag-uds-client/tests/async_uds.rs`) when testing multi-response sequences like NRC `0x78` `responsePending`.

**What to Mock:**
- Hardware boundaries: CAN frames (`ScriptedCan`, `ReplayCan`), ISO-TP PDU transports (`MockAsyncTransport`, `UnitLink` fakes), USB port listings and board probe closures (`device::resolve_cable_for_with` in `crates/cli/vag-cli/src/main.rs`), terminal prompts/menus.

**What NOT to Mock:**
- Protocol codecs, UDS allowlist (`pdu::check_read_only`), ISO-TP segmentation/reassembly, SQLite cache (`vag-data-db` — use real SQLite in a `tempfile::tempdir()`), CLI argument parsing (`Cli::try_parse_from`), error formatting (`report::render`), and the full binary + slcan wire path in E2E tests (`vag-uds-sim` over a real PTY).

## Fixtures and Factories

**Synthetic Data Rule:**
- Never ship proprietary VCDS/ODIS archives or real car data in tests. Git LFS (`vendor/*.zip`) is disabled in CI (`GIT_LFS_SKIP_SMUDGE: "1"`, `lfs: false`). All test units, VINs (`SIMVIN00000000001`, `TESTVIN0000000001`), part numbers (`SIM906000A`), ODX names (`EV_SimEngine`), channels, and fault texts are synthetic.

**Test Data Factories:**
- Build temporary SQLite caches and directory layouts programmatically inside `tempfile::tempdir()` using `vag_data_db::put_readings`, `put_faults`, `put_unit_names`, `put_all_adaptations`, `build_db`, etc. (see `home()`, `two_sources_home()`, `vcds_home()` in `crates/cli/vag-cli/tests/e2e.rs` and `home()` in `crates/cli/vag-cli-diag/tests/one_source.rs`).
- Define virtual car profiles in TOML (`tests/e2e/<car>/car.toml`, documented in `docs/virtual-car.md`), supporting static DIDs, time-varying `series`, `nrc` refusals, `pending` (`0x78`) delays, `silent` / `quiet_after` units, faults with extended/snapshot records, and gateway `installed` bitmaps.
- Pin deterministic timestamps (`UPDATE source SET parsed_at = '2026-10-21T00:00:00.000Z'`) and environment (`TZ=UTC`, `LANG=C`, `NO_COLOR=1`) in E2E tests, and substitute volatile values with trycmd variables (`[PORT]`, `[HOME]`, `[VERSION]`) or `[..]`.

**Home Directory Isolation:**
- `crates/cli/vag-cli/tests/no_real_home.rs` plants a canary v1 SQLite cache under a temp `HOME/.vagcan`, runs car-free commands with `VAGCAN_HOME` unset, and asserts zero bytes changed under `HOME` — proving `test-root` protects real user caches from in-place schema upgrades during `cargo test`.

## Coverage

**Requirements:**
- No line-coverage percentage tool or threshold is enforced in CI.
- Quality gates are enforced instead through 9 blocking CI jobs (`.github/workflows/ci.yml`): `fmt`, `clippy`, `test` (with `VAGCAN_DASH_WASM_REQUIRED=1` verifying `wasm32-unknown-unknown` renderer compilation), `e2e`, `no-std` (`riscv32imc-unknown-none-elf`), `firmware` (`fw-check` + `fw-ram`), `bench-host`, and `dead-code`.
- Independent source coverage is mandatory: test ODIS-only, VCDS-only, and two-source setups separately (`tests/e2e/demo/`, `tests/e2e/vcds-only/`, `tests/e2e/two-sources/`, and `crates/cli/vag-cli-diag/tests/one_source.rs`).

## Test Types

**Unit Tests:**
- Fast, hardware-free tests inside each crate's `src/` covering parsers (`.rod`/`.clb`/`.lbl`/ODX/TTTEXT), scalings, ISO-TP framing, UDS PDU encoding/allowlist, BLE guard state machine (`crates/uds/vag-uds-client/src/guard.rs` — 63 tests), dash plan generation (`crates/cli/vag-cli-core/src/dash.rs` — 106 tests), renderer, stopwatch derivation, and CLI flag/help contracts.

**Integration Tests:**
- Cross-module host tests under `crates/*/tests/`:
  - Full UDS + ISO-TP + `ReplayCan` stack (`crates/uds/vag-uds-client/tests/e2e_replay.rs`, `crates/uds/vag-uds-can/tests/isotp_over_slcan.rs`).
  - Verbosity & stdout/stderr split checks across commands (`crates/cli/vag-cli-diag/tests/levels.rs`, `crates/cli/vag-cli-diag/tests/setup_levels.rs`, `crates/cli/vag-cli-measure/tests/verbosity.rs`).
  - Source isolation & safety guards (`crates/cli/vag-cli-diag/tests/one_source.rs`, `crates/cli/vag-cli-diag/tests/sensors_guard.rs`, `crates/cli/vag-cli-core/tests/source_guard.rs`).
  - Process/PTY signal and pipe handling (`crates/cli/vag-cli/tests/ctrl_c.rs`, `crates/cli/vag-cli/tests/stderr_closed.rs`, `crates/cli/vag-cli-diag/tests/bus_on_ctrl_c.rs`).
  - Pure board logic verified on host (`crates/dash/vag-dash-core/tests/*.rs`).

**E2E Tests (`trycmd` + `vag-uds-sim`):**
- `crates/cli/vag-cli/tests/e2e.rs` discovers every directory under `tests/e2e/` containing `car.toml`, starts `vag_uds_sim::Sim` on a pseudo-terminal, copies a template `~/.vagcan` into a fresh `tempfile::tempdir()`, sets `VAGCAN_DEVICE=<pty>` and `VAGCAN_HOME=<temp>`, and runs every `*.md` and `*.toml` case file against the real `vagcan` binary.
- Use `*.md` cases with ```` ```console ```` blocks for combined session goldens (`tests/e2e/demo/faults.md`) and `*.toml` + `*.stdout` + `*.stderr` triplets when asserting stdout/stderr separation (`tests/e2e/demo/streams.toml`).
- Update expected output after intentional CLI output changes with `just e2e-bless` and inspect the git diff before committing.

**Cross-Target & Excluded Crate Verification:**
- `just no-std`: `cargo check --target riscv32imc-unknown-none-elf` on `vag-uds-transport`, `vag-uds-client`, `vag-uds-can` (`--no-default-features`) and `vag-dash-core`.
- `just fw-check` & `just fw-ram`: lint and RAM-budget `crates/dash/vag-dash-fw` with `VAGCAN_DASH_NO_CAR=1` (builds an empty plan, never flashed).
- `just host-check`: fmt, clippy, and unit tests in `research/dash/host`.

**Benchmarks:**
- `crates/data/vag-data-labels/benches/lookup.rs` measures hot and cold `LabelDb` redirect resolution and build latency over a synthetic 2,900-file / 43k-measurement corpus using `criterion`.

## Common Patterns

**Async & Paused-Clock Testing:**
- Use `#[tokio::test]` for async I/O tests; use `#[tokio::test(start_paused = true)]` when testing deterministic timeouts, ISO-TP `N_Cr` deadlines, or stopwatch timing (`crates/uds/vag-uds-can/src/isotp.rs`, `crates/cli/vag-cli-measure/src/lib.rs`).
- Use real time on a multi-threaded runtime when testing blocking-pool tasks where a paused clock would advance under the task (`crates/cli/vag-cli-core/src/bus/tests.rs`).

**Error Testing:**
- Assert typed protocol errors with `matches!` and include debug output in the failure message:
```rust
let err = uds.request(0x2E, &[0xF1, 0x90, 0x01]).await.unwrap_err();
assert!(matches!(err, UdsError::Forbidden(0x2E)), "got {err:?}");
```
- Assert CLI user-facing errors and hints via `vag_cli_core::report::render(&err, level, Colour::Never)` (`crates/cli/vag-cli-core/src/report.rs`).

**Stream-Split Testing:**
- Run a command at verbosity levels 0, 1, and 2 inside `Capture::start(level)` and pass the slice to `assert_split`:
```rust
let runs: Vec<Captured> = (0..=2).map(|level| {
	let capture = Capture::start(level);
	// run command
	capture.finish()
}).collect();
assert_split("faults", &runs);
```

**Child-Process Environment Isolation (`crates/cli/vag-cli-diag/tests/one_source.rs`):**
- When an integration test must vary `VAGCAN_HOME` or `VAGCAN_SOURCE` across scenarios without mutating global env vars in a multi-threaded process, spawn `std::env::current_exe()` with `--exact --nocapture --test-threads=1` and a sentinel env var (`VAGCAN_ONE_SOURCE_CHILD`).

**PTY / Ctrl-C Testing (`crates/cli/vag-cli/tests/ctrl_c.rs`):**
- Open a real PTY with `libc::openpty` (serialized behind a static `Mutex` until `FD_CLOEXEC` is set), attach the child to a new session via `pre_exec` (`setsid` + `TIOCSCTTY`), send byte `0x03`, and assert exit code `130` within `1s`.

---

*Testing analysis: 2026-12-04*
