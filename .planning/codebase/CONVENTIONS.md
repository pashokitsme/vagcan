---
last_mapped_commit: 05e10a9e914c1b3917c04610cf9898a1de1ec149
last_mapped_at: 2026-12-04
---
# Coding Conventions

**Analysis Date:** 2026-12-04

## Naming Patterns

**Crates & Directories:**
- Name every crate directory identically to its package name, with the family prefix repeated inside the name: `crates/uds/vag-uds-client`, `crates/data/vag-data-labels`, `crates/dash/vag-dash-fw`, `crates/cli/vag-cli-core`.
- Place binaries inside a family directory when they serve only that family (`crates/dash/vag-dash-cfg` builds `dashcfg`, `crates/dash/vag-dash-fw` builds `dash`); binaries spanning multiple families carry no family prefix (`crates/cli/vag-cli` builds `vagcan`).
- Name binaries for what a person types (`vagcan`, `dashcfg`, `dash`), independent of the package name.

**Files & Modules:**
- Use `snake_case` for all Rust source files and module names (`crates/cli/vag-cli-core/src/unit_names.rs`, `crates/dash/vag-dash-core/src/bus_rate.rs`).
- Use `mod.rs` only for multi-file submodules (`crates/cli/vag-cli-core/src/bus/mod.rs`, `crates/cli/vag-cli-core/src/ui/mod.rs`); keep single-file modules flat (`crates/cli/vag-cli-core/src/marks.rs`).
- Split large test suites into sibling files declared with `#[cfg(test)] mod tests;` (`crates/cli/vag-cli-core/src/bus/tests.rs`, `crates/uds/vag-uds-client/src/schedule/lifecycle_tests.rs`).

**Functions & Methods:**
- Use `snake_case` for functions, methods, and free helpers.
- Name test functions as plain English behavioral sentences in `snake_case` describing the invariant or contract (e.g., `the_top_level_is_only_what_needs_a_car`, `notes_come_before_help_whatever_the_order_they_were_attached_in`, `write_service_is_forbidden_without_touching_transport`).
- Prefer short, domain-direct names (`facts`, `render`, `report`, `require_stationary`, `check_read_only`).

**Variables & Constants:**
- Use `snake_case` for locals and parameters, `SCREAMING_SNAKE_CASE` for `const` and `static` items (`READ_ONLY_ALLOWLIST`, `RESPONSE_TIMEOUT`, `QUIET_RUN`, `ROOT_ENV`).
- Use `UPPER_SNAKE_CASE` for environment variable constants (`VAGCAN_HOME`, `VAGCAN_DEVICE`, `VAGCAN_SOURCE`, `VAGCAN_PROJECT`, `VAGCAN_DASH_VIN`, `VAGCAN_DASH_NO_CAR`, `VAGCAN_DASH_WASM_REQUIRED`).

**Types & Traits:**
- Use `PascalCase` for structs, enums, traits, and type aliases (`UdsClient`, `UdsError`, `AsyncIsoTpTransport`, `UnitLink`, `NotStationary`, `Hinted`, `Advice`).
- Name user-facing CLI terminology plainly (`--unit`, never `--ecu`; `list of control units`, never `installation list`). Keep legacy flags as hidden aliases when preserving compatibility (`#[arg(long, alias = "ecu")]` in `crates/cli/vag-cli/src/main.rs`).

## Code Style

**Formatting:**
- Enforce `rustfmt` with `rustfmt.toml` at the repository root:
  - `newline_style = "Unix"`
  - `tab_spaces = 2`
  - `hard_tabs = true`
  - `max_width = 150`
- Run `just fmt` to format all three trees: workspace (`cargo fmt --all`), bench host crate (`research/dash/host`), and firmware (`crates/dash/vag-dash-fw`). Excluded crates are skipped by workspace `cargo fmt --all` and must be formatted explicitly.
- `.claude/settings.json` configures a `PostToolUse` hook on `Edit|Write` that runs `rustfmt --edition 2024 "$f"` on `.rs` files. Always pass `--edition 2024` when invoking bare `rustfmt`, since `rustfmt.toml` omits `edition`.

**Linting:**
- Enforce zero warnings under Clippy across all targets:
  - Workspace: `just clippy` (`cargo clippy --workspace --all-targets -- -D warnings`).
  - Bench host: `just host-check` (`cargo clippy --all-targets -- -D warnings` in `research/dash/host`).
  - Firmware (3 feature matrices): `just fw-check` runs `cargo clippy --release --bins -- -D warnings` with default features (BLE), `--no-default-features` (no BLE), and `--all-features` (includes `bench` and `ack`), with `VAGCAN_DASH_NO_CAR=1`.
- Keep `#[allow(...)]` rare and justified with a comment. The codebase uses `#[allow(async_fn_in_trait)]` on static-dispatch trait seams (`crates/uds/vag-uds-transport/src/traits.rs`, `crates/uds/vag-uds-can/src/backend.rs`, `crates/uds/vag-uds-can/src/link.rs`, `crates/cli/vag-cli-diag/src/adaptations.rs`) and a handful of `#[allow(clippy::too_many_arguments)]` / `#[allow(clippy::large_enum_variant)]`. Never add `#[allow(dead_code)]`.

**Dead-Code Check:**
- Run `just dead-code` (`RUSTFLAGS="--force-warn dead_code" cargo check --workspace`), never with `--all-targets`. `--force-warn` overrides `#[allow(dead_code)]`, and `--all-targets` falsely marks `fn main` and ~140 items as dead in test harness builds.
- Before deleting a reported symbol, verify whether it is a missing call site rather than dead code.

**Firmware RAM & Pixel Discipline:**
- Enforce static RAM ceilings and stack floors on ESP32-C3 via `crates/dash/vag-dash-fw/ram-budget.sh` (`just fw-ram`):
  - With BLE: `.data + .bss + .noinit <= 156,000 B`, `.stack >= 140,000 B`.
  - Without BLE: `.data + .bss + .noinit <= 145,000 B`, `.stack >= 168,000 B`.
- Report the static-RAM delta before/after any change touching `crates/dash/vag-dash-fw` or `no_std` crates it links (`vag-uds-*`, `vag-dash-render`, `vag-dash-core`). Flag growth over 1 KB in the PR.
- Store panel pixels as 1 bit per pixel, never `bool` (`crates/dash/vag-dash-core/src/panel.rs` and host tools).

## Import Organization

**Order:**
1. Standard library or `core`/`alloc` imports (`std::...`, `core::...`, `alloc::...`).
2. External crate imports (`anyhow::...`, `clap::...`, `tokio::...`).
3. Workspace sibling crate imports (`vag_cli_core::...`, `vag_uds_client::...`, `vag_uds_transport::...`).
4. Local crate/module imports (`crate::...`, `super::...`).

Use blank lines between groups. Import traits anonymously when only calling their methods (`use std::io::Write as _;`, `use vag_cli_core::report::Advice as _;`, `use anyhow::Context as _;`).

**`no_std` Imports:**
- In crates targeting both host and ESP32-C3 (`vag-uds-transport`, `vag-uds-client`, `vag-uds-can`), declare `#![cfg_attr(not(feature = "std"), no_std)]` and `extern crate alloc;` at the top of `src/lib.rs`, and import from `core::` and `alloc::` rather than `std::` (`core::time::Duration`, `alloc::vec::Vec`, `alloc::collections::BTreeMap`).
- In pure board logic (`crates/dash/vag-dash-core/src/lib.rs`), declare `#![no_std]` unconditionally with no `alloc` dependency.

**Path Aliases:**
- No custom path aliases; reference sibling crates by their Rust package identifier (`vag_cli_core`, `vag_uds_client`, `vag_data_labels`).

## Error Handling

**Layer Split:**
- **Protocol & library crates (`crates/uds/*`):** Define typed error enums with `thiserror` v2 (`default-features = false` in root `Cargo.toml`, turning on `thiserror/std` behind each crate's `std` feature). Example in `crates/uds/vag-uds-client/src/uds.rs`:
```rust
#[derive(thiserror::Error, Debug)]
pub enum UdsError {
	#[error("transport: {0}")]
	Transport(#[from] TransportError),
	#[error("negative response: sid=0x{sid:02X} nrc=0x{nrc:02X}")]
	NegativeResponse { sid: u8, nrc: u8 },
	#[error("malformed response: {0}")]
	Malformed(String),
	#[error("service 0x{0:02X} blocked by read-only allowlist")]
	Forbidden(u8),
}
```
- **CLI crates (`crates/cli/*`, `crates/dash/vag-dash-cfg`):** Return `anyhow::Result<T>` and attach structured user guidance via `vag_cli_core::report::Advice` (`.note(...)` and `.help(...)`), never prose paragraphs embedded in the error string.
```rust
use vag_cli_core::report::Advice as _;

return Err(
	anyhow::anyhow!("the car is moving ({kmh} km/h)")
		.note("adaptations are read only on a parked car")
		.help(format!("stop the car and run `vagcan adaptations {unit}` again")),
);
```
- **Cargo-style error rendering (`crates/cli/vag-cli-core/src/report.rs`):**
  - Lowercase single-line `error: <what failed>`.
  - Deduplicated `caused by:` chain (all causes shown at `-v`).
  - Blank line, then `note:` lines (always sorted before `help:`), then `help:` lines with copy-pasteable commands in backticks.
  - Exit code `1` (`ExitCode::FAILURE`), `130` on Ctrl-C (`interrupt::EXIT_CODE`), `0` on broken pipe (`verbosity::is_broken_pipe`).
  - Never `eprintln!` errors directly; write through `report::report()` (ignores write errors on full/closed stderr so exit code is never `101`).
- **Downcasting through `Hinted`:** Because `.help()` / `.note()` wraps `anyhow::Error` in `report::Hinted`, use `vag_cli_core::report::find::<T>(&err)` or `vag_cli_core::report::any::<T>(&err, &pred)` instead of `err.downcast_ref::<T>()` when checking typed errors (`NoLabelData`, `std::io::Error`).

## Logging & Command Output

**Framework:**
- **Host CLI (`crates/cli/*`, `crates/dash/vag-dash-cfg`):** Never use `println!`/`eprintln!` directly for command output or use `tracing`. Route all output through `vag_cli_core::verbosity` macros (`crates/cli/vag-cli-core/src/verbosity.rs`), which coordinate with `crate::progress` (clearing active spinners before writing) and support in-process capture during tests:
  - `out!(...)` / `outln!(...)` and `verbosity::Stdout` — command **data** on `stdout`.
  - `say!(...)` — level-0 status/notes/warnings on `stderr`.
  - `note!(...)` — `-v` (`NOTES = 1`) provenance, timings, skip/unnamed reasons on `stderr` (lazily formatted; zero cost at level 0).
  - `wire!(...)` — `-vv` (`WIRE = 2`) bus requests/answers and scheduler decisions on `stderr` (lazily formatted).
- **Firmware (`crates/dash/vag-dash-fw`):** Use the `log` crate (`esp-println` with `log-04`).

**Stream & Verbosity Invariants:**
- Keep data strictly on `stdout` and all notes, prompts, progress, and errors on `stderr`.
- Never let `-v` or `-vv` alter `stdout`. Verbosity levels must only add lines to `stderr` (verified by `vag_cli_core::verbosity::assert_split`).
- Colour output only when `stderr` is a TTY and `NO_COLOR` is unset or empty (`report::Colour::for_stderr()`).

**Standard CLI Output Shapes (`AGENTS.md` — mandatory):**
- **Grouped records (`rustc`-diagnostic style):** Heading line per unit/item, indented details beneath, wrapped text never truncated (`faults`, `adaptations`).
- **Tables (`vag_cli_core::table::Table`):** Only for genuinely tabular short columns fitting 80 columns (`units`, `setup --list`, `devices`); never put a wide free-text column in a table.
- **Lists (`gh pr list` style):** One-line summary, blank line, `CAPITALS` headers, short columns, status mark (`✓`/`✗`) as first column when rows can fail.
- **Cards (`gh pr view` style):** Subject line, metadata line of ` · `-joined facts, then titled sections with indented lines (`info`).
- **Multi-step commands (`git` style, on `stderr`):** Heading line naming the target, indented past-tense step lines, one `Ready:` result line, and an indented parenthesized hint (`  (use "vagcan faults" with the car connected)`).
- **Shortened paths:** Display paths under `$HOME` via `vag_cli_core::datadir::tilde()`.

**Centralized Glyphs (`crates/cli/vag-cli-core/src/marks.rs`):**
- Always use `marks::SEP` (`" · "`), `marks::facts(...)`, `marks::DOT`, `marks::OK` (`"✓"`), `marks::FAIL` (`"✗"`), `marks::STORED` (`"·"`), `marks::UNCONFIRMED` (`"○"`), and `marks::ELLIPSIS` (`'…'`).
- Never write literal `·`, `•`, `|`, or `/` as fact separators in CLI source files. `crates/cli/vag-cli-core/tests/source_guard.rs` (`no_literal_glyphs`) fails CI if a literal `·` or `•` (or unicode escape) appears in non-test source across `vag-cli-core`, `vag-cli-diag`, `vag-cli-measure`, `vag-cli`, or `vag-dash-cfg`.

## Comments

**When to Comment:**
- Lead every module with `//!` module-level documentation explaining *why* the module exists, its architectural invariants, and any hardware/protocol constraints.
- Document every `unsafe` block with an explicit `// SAFETY: ...` comment (e.g., `crates/cli/vag-cli/tests/ctrl_c.rs`).
- Cite the governing standard (ISO 15765-2, ISO 14229-1, SAE J1979) or recorded PR/date evidence beside every protocol constant, timeout, or non-obvious workaround.
- Write user-facing doc comments on `clap` structs/enums in plain, direct language — they are rendered directly into `--help` and verified by unit tests in `crates/cli/vag-cli/src/main.rs` (`the_help_speaks_plainly`, `setup_help_says_what_lands_where_and_what_to_keep`).
- In user-facing docs (`README.md`, `docs/`), stay short, plain, and unambiguous: tables for commands, one idea per bullet, fenced blocks for commands, no lecturing or hedging.

## Function Design

**Async & Static Dispatch:**
- Use native `async fn` in traits with static dispatch (`#[allow(async_fn_in_trait)]`); never use `async-trait` or `dyn` trait objects on transport/bus seams (`vag_uds_transport::AsyncIsoTpTransport`, `vag_uds_can::CanBackend`, `vag_uds_can::UnitLink`).
- Keep `vag-data-labels` and `vag-data-db` synchronous (CPU-bound, using `rayon` for parallel `.rod` key cracking and ODIS pool walks); use `tokio` for async bus I/O on host and `embassy` on firmware.
- **Single link owner:** `vag-cli-core/src/bus` (wrapping `vag_uds_client::schedule::Planner`) is the sole owner of the active CAN/board link. Pass cheap `Bus` handles; never introduce an `Arc<Mutex<Link>>` or open a second adapter alongside `Bus`.
- **Ownership-returning link guards:** Functions like `safety::require_stationary<B: UnitLink>(backend: B) -> Result<B, (B, NotStationary)>` (`crates/cli/vag-cli-diag/src/safety.rs`) take the link by value and return it on both `Ok` and `Err` so ownership stays linear with no shared mutable handle.
- Check arguments before resolving or opening hardware devices so typos fail immediately without triggering USB/BLE scans (`arguments_are_checked_before_the_device_is_resolved` in `crates/cli/vag-cli/src/main.rs`).

## Module Design

**Exports & Crates:**
- Keep `crates/cli/vag-cli` strictly as the CLI declaration and dispatch layer; put shared state/bus/UI in `vag-cli-core`, diagnostics in `vag-cli-diag`, and the stopwatch in `vag-cli-measure`.
- Keep `vag-cli-measure` dependent only on `vag-cli-core` (never `vag-cli-diag`).
- Keep pure board state machines in `crates/dash/vag-dash-core` (`no_std`, no `alloc`) so both `vag-dash-fw` and workspace host tests execute the exact same code.
- Exclude standalone crates (`crates/dash/vag-dash-fw`, `research/dash/host`) from the root workspace and give each an empty `[workspace]` table in its `Cargo.toml` so nested git worktrees do not confuse Cargo's workspace discovery.

**Independent Data Sources (`AGENTS.md` — mandatory):**
- Treat ODIS and VCDS as completely independent sources; use **one source per run** (`--source odis|vcds`, `VAGCAN_SOURCE`, or `[source] use` in `~/.vagcan/config.toml`; default ODIS when present, else VCDS).
- Never fill gaps in one source from the other. Show missing fields raw or as numbers.
- Route all label reads through `vag_cli_core::source::Run` (`source::run` / `extracted::open`). `crates/cli/vag-cli-core/tests/source_guard.rs` (`no_reader_picks_a_store_past_the_runs_one_source`, `no_reader_opens_a_store_by_itself`) enforces this statically at test time.

**No Car-Specific Data in Code (`AGENTS.md` — mandatory):**
- Never hardcode car-specific DIDs, scalings, unit names, part numbers, or coding bytes in Rust source. Load them from label caches or live reads.
- Keep all runtime data under `~/.vagcan/` (owned by `crates/cli/vag-cli-core/src/datadir.rs`, overridable via absolute `VAGCAN_HOME`). Never resolve default runtime paths relative to the current working directory.

## Safety Rules

- **Read-only UDS allowlist:** `READ_ONLY_ALLOWLIST = &[0x10, 0x19, 0x22, 0x3E]` in `crates/uds/vag-uds-client/src/pdu.rs`. Never add any write, coding, adaptation-write, fault-clearing, or flashing service.
- **Stationary check for invasive operations:** Guard every session change (`faults --extended`) and every sweep (`units --identify <unit>`, `sensors --unit <unit>` outside `0x7E0..=0x7E7`, `adaptations`) with `safety::require_stationary` (`crates/cli/vag-cli-diag/src/safety.rs`). Reading road speed (`0x22 F40D` on `0x7E0`) treats "no answer" as moving.
- **Sweep anomaly monitoring:** Feed sweep responses through `vag_cli_diag::anomaly::Monitor` (`crates/cli/vag-cli-diag/src/anomaly.rs`) — stop the whole run after `QUIET_RUN` (3) consecutive silences or if a unit stops answering an identifier it answered earlier in the run, and refuse sweeps over the dash board unless `--slcan` / `slcan` firmware makes it a plain adapter.
- **Untrusted radio enforcement:** Over BLE, the board enforces `vag_uds_client::guard::Guard` (`crates/uds/vag-uds-client/src/guard.rs`) independently — service allowlist, `10 02` refusal, speed-0 check before session changes, sliding-window rate cap (`RATE_LIMIT = 20` per `10s`), bus-time share cap (`25%`), walk detection (`WALK_RUN = 8`), and per-unit memory persistence across reconnects.
- **Transmitting bench firmware:** Gate every firmware image that transmits unprompted (`cantx`, `cantest`, `rxprobe`) behind `required-features = ["bench"]` in `crates/dash/vag-dash-fw/Cargo.toml`. Never leave a bench image on a board going into a car; follow `just bench` with `just fw-flash`.

## Commit & Workflow Conventions

- **Conventional Commits:** Use `feat:`, `fix:`, `refactor:`, `docs:`, `chore:` (with optional scope, e.g., `fix(faults):`, `fix(isotp):`).
- **Impersonal subjects & PR titles:** Name the change, never a person (no "owner's", "his", "the user's").
- **Mandatory trailers:** End every commit with `Assisted-By: <AI Model> <noreply@...>` (never `Co-Authored-By:`) and preserve the session trailer (`Codex-Session:` / `Claude-Session:`).
- **Explicit staging:** Stage files by explicit path (`git add <file>`); never run `git add -A`, `git add .`, or `git commit -a`.
- **Use `just` recipes everywhere:** CI (`.github/workflows/ci.yml`) exclusively invokes `just <recipe>`. Run `just check` before pushing (all 9 CI checks). When adding a new check, add a `justfile` recipe first and call it from CI.
- **PR/commit evidence:** Include the static-RAM delta when changing firmware or linked `no_std` crates, and include the golden diff when changing CLI output (`tests/e2e/`). Update `README.md`'s Roadmap (with the date) in the same commit whenever a roadmap item changes.

---

*Convention analysis: 2026-12-04*
