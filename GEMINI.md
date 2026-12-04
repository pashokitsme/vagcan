<!-- GSD:project-start source:PROJECT.md -->

## Project

**vagcan**

`vagcan` is a read-only command-line diagnostic suite and ESP32-C3 OLED dashboard for VW, Audi, Škoda, and SEAT vehicles, written in Rust. It communicates over standard slcan USB-CAN adapters (e.g. MKS CANable V2.0 Pro) or the repository's own ESP32-C3 dash board over USB or BLE, decoding live measurements, fault codes, freeze frames, and adaptation channels offline from either a VW ODIS-Service project or a Ross-Tech VCDS installation.

**Core Value:** Safe, read-only, data-driven VAG diagnostics and live telemetry that works on any VAG vehicle from user-supplied diagnostic data — never hardcoding car-specific data and never exposing write services.

### Constraints

- **Safety (Mandatory):** Never add write UDS services; keep allowlist strictly `0x10`, `0x19`, `0x22`, `0x3E`; guard every sweep with stationary checks, `anomaly::Monitor`, and cable-only enforcement; keep transmitting bench firmware behind `--features bench`.
- **No car-specific data in code (Mandatory):** Everything read at runtime comes from `~/.vagcan/`, never relative checkout paths or hardcoded vehicle tables.
- **Independent diagnostic sources (Mandatory):** ODIS and VCDS are independent sources — one source per run, never mixed, tested independently.
- **CLI Output & Formatting (Mandatory):** Follow `rustc`/`cargo`/`git`/`gh` output shapes using `vag_cli_core::marks`; format with `rustfmt` (`hard_tabs = true`, `tab_spaces = 2`, `max_width = 150`, edition 2024); pass `just check` (including excluded crates `vag-dash-fw`, `research/dash/host`, and `just fw-ram`) before pushing.
- **Firmware RAM Budget:** Any change touching `vag-dash-fw` or linked `no_std` crates must report static-RAM delta via `just fw-ram` (`ram-budget.sh`); growth > 1 KB requires justification.
- **Git & Commits:** Conventional Commits with impersonal subjects and `Assisted-By:` trailer (never `Co-Authored-By:`). Work directly in the main worktree.

<!-- GSD:project-end -->

<!-- GSD:stack-start source:codebase/STACK.md -->

## Technology Stack

## Languages

- Rust (Edition 2024, MSRV `1.85` for the host workspace in `Cargo.toml`, MSRV `1.86` for ESP32-C3 firmware in `crates/dash/vag-dash-fw/Cargo.toml`) - All production libraries, CLI binaries (`vagcan`, `dashcfg`), WebAssembly renderer (`vag-dash-wasm`), embedded `no_std` firmware (`dash`, `slcan`, `rxwatch`, `oledtest`, plus `bench`-gated tools), and host bench rigs (`research/dash/host`)
- HTML / CSS / Vanilla JavaScript (ES6+, zero external frameworks or CDNs) - Self-contained local browser UIs embedded via `include_str!`:
- Bash - Build/check orchestration (`justfile`), firmware RAM budget gate (`crates/dash/vag-dash-fw/ram-budget.sh`), hardware CAN bench script (`research/dash/bench.sh`), local vendor unpacking (`setup.sh`)
- Python 3 - Unshipped reverse-engineering and maintenance scripts under `research/` (`research/tools/orphans.py`, `research/tools/sigint.py`, `research/tools/skill-commands.py`, `research/vcds-registry/scripts/*.py`, `research/tuning/frfscope/frfscope.py`, `research/dash/usbflood.py`)

## Runtime

- Native compiled Rust binaries on macOS (primary development target: Apple Silicon M4) and Linux (`ubuntu-latest` in CI); Windows supported in cross-platform crates (`btleplug`, `rfd`, `dirs`)
- Async runtime: `tokio` `1` (workspace-pinned with `default-features = false`, per-crate feature selection: `rt-multi-thread`, `macros`, `signal`, `io-std`, `io-util`, `sync`, `time`, `net`)
- Data parallelism: `rayon` `1.12` (`.rod` key search, ODIS pool/variant walks, and VCDS registry reads)
- MCU: ESP32-C3 (`riscv32imc-unknown-none-elf`), `no_std` + `alloc` (`esp-alloc` `0.8.0`)
- Async executor: `embassy-executor` `0.7.0` (`task-arena-size-20480`) + `embassy-time` `0.4.0` + `esp-hal-embassy` `0.9.0`
- Board toolchain pinned in `crates/dash/vag-dash-fw/rust-toolchain.toml` (`channel = "stable"`, `components = ["rust-src"]`, `targets = ["riscv32imc-unknown-none-elf"]`) with `build-std = ["alloc", "core"]` in `crates/dash/vag-dash-fw/.cargo/config.toml`
- `wasm32-unknown-unknown` (`crates/dash/vag-dash-wasm`, `crate-type = ["cdylib", "rlib"]`)
- Compiled automatically by `crates/cli/vag-cli-diag/build.rs` using `[profile.dash-wasm]` (`opt-level = "s"`, `lto = true`, `strip = true`) and embedded via `include_bytes!` into `vagcan`
- Cargo (resolver `"2"` in `Cargo.toml`)
- Lockfile: `Cargo.lock` is gitignored (`.gitignore` line 2); local lockfiles exist beside `Cargo.toml`, `crates/dash/vag-dash-fw/Cargo.toml`, and `research/dash/host/Cargo.toml` when built, but are not committed

## Frameworks

- `clap` `4` (`derive` feature) - Command-line parsing for `vagcan` (`crates/cli/vag-cli`), `dashcfg` (`crates/dash/vag-dash-cfg`), and shared `DeviceArg` (`crates/cli/vag-cli-core/src/device.rs`)
- `ratatui` `0.29` + `crossterm` `0.28` - Live TUI dashboards (`vagcan watch`, `vagcan measure`, `vagcan dev recording dash`, interactive menus, and `research/dash/host/src/bin/dashsim.rs`)
- `rfd` `0.17` (`default-features = false`, `features = ["xdg-portal"]`) - Native OS folder chooser in `vagcan setup` (`crates/cli/vag-cli-diag/Cargo.toml`; uses AppKit on macOS and XDG Desktop Portal on Linux without requiring GTK3/Wayland build libs)
- `esp-hal` `=1.0.0-rc.0` (`esp32c3`, `log-04`, `unstable`) - Bare-metal ESP32-C3 HAL (TWAI CAN, SPI, USB-Serial-JTAG, GPIO, RTC watchdog)
- `esp-wifi` `0.15.0` (`ble`, `builtin-scheduler`, `esp-alloc`, `esp32c3`) + `trouble-host` `0.2.4` (`gatt`, `peripheral`, `central`, `scan`, `derive`, `default-packet-pool-mtu-255`) + `bt-hci` `0.3.2` - BLE GATT peripheral stack on ESP32-C3
- `embedded-graphics` `0.8` + `u8g2-fonts` `0.8` + `eg-seven-segment` `0.2` - Shared `no_std` 256×64 monochrome OLED renderer (`crates/dash/vag-dash-render`) used identically across ESP32-C3 firmware, WASM editor, terminal replay, and PNG previews
- `embedded-hal` `1`, `embedded-hal-async` `1`, `embedded-can` `0.4.1`, `embedded-io` / `embedded-io-async` `0.6.1`, `embedded-storage` `0.3.1` - Hardware abstraction traits keeping `vag-dash-core` and `vag-uds-*` testable on host
- Built-in Rust unit/integration test harness (`cargo test --workspace`)
- `trycmd` `0.15` - Golden end-to-end CLI tests in `crates/cli/vag-cli/tests/e2e.rs` running the real `vagcan` binary against the virtual car (`vag-uds-sim`)
- `criterion` `0.5` - Benchmarks (e.g., `crates/data/vag-data-labels/benches/lookup.rs`)
- `embedded-graphics-simulator` `0.8` (`default-features = false`) - Headless PNG rendering tests for `vag-dash-render`
- `tempfile` `3` - Isolated filesystem test fixtures
- `just` (`justfile`) - Canonical task runner for all local commands and CI jobs (`just check`, `just fw-build`, `just fw-flash`, `just e2e`, `just fw-ram`, `just dead-code`, `just no-std`)
- `rustfmt` (`rustfmt.toml`) - Enforced formatting: Unix newlines, hard tabs (`hard_tabs = true`), `tab_spaces = 2`, `max_width = 150`
- `clippy` - Enforced with `-D warnings` across workspace, `research/dash/host`, and three firmware feature matrices
- `espflash` (tested with `4.1.0`, installed via `cargo install espflash --locked`) - Flashing, partition table programming, serial console monitoring, and board info
- `llvm-tools` (`llvm-size`, `llvm-nm`) - Static RAM and `.stack` budget enforcement in `crates/dash/vag-dash-fw/ram-budget.sh`
- Git LFS (`.gitattributes`) - Tracks vendored Ross-Tech archives under `vendor/*.zip` and `driver/**` (skipped in CI via `GIT_LFS_SKIP_SMUDGE=1`)

## Key Dependencies

- `crates/uds/vag-uds-transport` (`no_std` + `alloc` without `std` feature) - Transport trait seam (`AsyncIsoTpTransport`) and host↔board framed binary link codec (`link::Pipe`, `Reassembler`)
- `crates/uds/vag-uds-can` (`no_std` core; `std` + `slcan` features for host) - Async ISO-TP segmentation/flow control (`isotp.rs`), `CanBackend` trait, LAWICEL slcan codec/serial backend, listen-only sniffer
- `crates/uds/vag-uds-client` (`no_std` core; `std` feature adds `read.rs` + `address.rs`) - Read-only UDS client with enforced allowlist (`0x22`, `0x19`, `0x10`, `0x3E`), bus scheduler (`schedule::Planner`), radio/cable safety guard (`guard::Guard`), DTC & gateway parsing
- `crates/uds/vag-uds-sim` - Pseudo-terminal (`openpty`/`termios`/`poll` via `libc` `0.2`) virtual car speaking slcan for `vagcan dev sim` and `just e2e`
- `crates/data/vag-data-labels` - Pure-Rust parsers for `.lbl`, TEA-CBC `.clb`/`.rod` (`tea.rs`, `rod/`), `TTTEXT.ROD`, `Codes.dat`, VCDS registries (`RM.rod`, `RA.rod`, `RF.rod`, etc.), and ODIS PBL B+Tree + zlib pools (`odis/`)
- `crates/data/vag-data-db` - SQLite cache layer (only workspace crate depending on `rusqlite` in production code)
- `crates/dash/vag-dash-core` (`no_std`) - Shared board state machine, 1-bpp framebuffer, SSD1322 SPI driver, flash settings schema, fault-count orchestrator, input queue
- `rusqlite` `0.31` (`features = ["bundled"]`) - Embedded SQLite 3 compiled from bundled C source (`crates/data/vag-data-db/Cargo.toml`)
- `btleplug` `0.11` + `uuid` `1` + `futures` `0.3` - Cross-platform BLE client (CoreBluetooth on macOS, BlueZ/D-Bus on Linux, WinRT on Windows) in `crates/dash/vag-dash-ble`
- `tokio-serial` `5.4` (and `serialport` `4` in `research/dash/host`) - USB serial port discovery (VID/PID) and async serial I/O for slcan and dash USB links
- `miniz_oxide` `0.7` - Pure-Rust zlib/deflate inflation for `.rod` sections and ODIS `.db`/`AStringData.data.gz` pools (`crates/data/vag-data-labels/Cargo.toml`)
- `serde` `1` (`derive`), `serde_json` `1`, `toml` `1`, `toml_edit` `0.25` - Serialization and comment-preserving TOML editing for `~/.vagcan/config.toml` and `~/.vagcan/dash/<VIN>/dash.toml`
- `postcard` `1` + `crc` `3` + `heapless` `0.8.0` - Compact `no_std` binary serialization and CRC-32 (`CRC_32_ISO_HDLC`) for ESP32-C3 flash config/panic records (`crates/dash/vag-dash-core`, `crates/dash/vag-dash-fw`)
- `esp-storage` `0.7.0` + `esp-bootloader-esp-idf` `0.2.0` - Runtime ESP-IDF partition table lookup and NOR flash read/write (`crates/dash/vag-dash-fw/src/store.rs`, `health.rs`)
- `thiserror` `2` (`default-features = false` in workspace, `std` enabled per-crate) and `anyhow` `1` - Structured library errors vs. CLI error chains
- `chrono` `0.4` (`default-features = false`, `features = ["clock", "std"]`) - Local and RFC 3339 UTC timestamps
- `dirs` `6` - Home directory lookup for `~/.vagcan`
- `getrandom` `0.4` - OS CSPRNG for 128-bit save token in `vagcan dev dash edit` (`crates/cli/vag-cli-diag/src/dash/edit.rs`)
- `png` `0.17` - Headless frame PNG export in `research/dash/host` (`dashsim --preview`)

## Configuration

- Root workspace manifest: `Cargo.toml` (16 workspace members across `uds/`, `data/`, `dash/`, `cli/`)
- Excluded standalone crates (each carries an empty `[workspace]` table and MUST be built from its own directory):
- `~/.vagcan/config.toml` (`crates/cli/vag-cli-core/src/config.rs`) - Format-preserving TOML via `toml_edit`: `project`, `language` (`en`/`ru`), `hz`, `show_key`, `[source] use` (`odis`/`vcds`), `[faults] language`, `[favourites]`, `[charted]`
- `~/.vagcan/dash/<VIN>/dash.toml` (`docs/dash/dash-toml.md`) - Declarative per-car dash layout, channels, alarms, pages, stalk/buttons, stopwatch; compiled into a Rust `static` by `crates/dash/vag-dash-fw/build.rs`
- `~/.vagcan/names.csv` - User-editable channel name glossary
- No `.env` files are present or read by the application
- `VAGCAN_HOME` - Overrides `~/.vagcan` root (must be absolute; `crates/cli/vag-cli-core/src/datadir.rs`)
- `VAGCAN_PROJECT` - Overrides active ODIS project ID (`crates/cli/vag-cli-core/src/project.rs`)
- `VAGCAN_SOURCE` - Overrides run source (`odis` or `vcds`; `crates/cli/vag-cli-core/src/source.rs`)
- `VAGCAN_DEVICE` - Overrides default serial adapter path (must be a character device; `crates/cli/vag-cli-core/src/device.rs`)
- `VAGCAN_COLUMNS` - Overrides terminal table width (`crates/cli/vag-cli-core/src/table.rs`)
- `VAGCAN_DASH_VIN` - Selects car VIN for firmware plan generation in `crates/dash/vag-dash-fw/build.rs`
- `VAGCAN_DASH_NO_CAR` - Set to `1` in CI to compile firmware with an empty plan (`crates/dash/vag-dash-fw/build.rs`)
- `VAGCAN_DASH_WASM_REQUIRED` - Set to `1` in `just test` / CI so missing `wasm32-unknown-unknown` fails the build (`crates/cli/vag-cli-diag/build.rs`)
- `VAGCAN_E2E_BIN` - Path to installed-style `vagcan` binary used by `just e2e` (`crates/cli/vag-cli/tests/e2e.rs`)
- `VAGCAN_ROD_KEYS` - Optional path override for `.rod` key cache in `crates/data/vag-data-labels/src/registry.rs`
- `ESP_PORT` - Explicit ESP32-C3 serial port override for `just fw-flash` / `fw-run` / `fw-monitor` / `fw-info`
- `ESP_LOG` - Compile-time firmware log level (`"warn"` in `crates/dash/vag-dash-fw/.cargo/config.toml`)
- `rustfmt.toml` - Formatting rules (`hard_tabs = true`, `tab_spaces = 2`, `max_width = 150`, `newline_style = "Unix"`)
- `.claude/settings.json` - Tracked `PostToolUse` hook running `rustfmt --edition 2024` on edited `.rs` files
- `crates/dash/vag-dash-fw/partitions.csv` - Custom 4 MB flash partition table (`nvs`, `phy_init`, 3 MB `factory`, 32 KB `config` for settings + panic log)
- `crates/dash/vag-dash-fw/ram-budget.sh` - Static RAM ceilings (`156,000 B` BLE / `145,000 B` no-BLE) and `.stack` floors (`140,000 B` BLE / `168,000 B` no-BLE)

## Platform Requirements

- Rust stable toolchain (`>= 1.86` for firmware, `>= 1.85` for workspace) with components `rustfmt`, `clippy`, `rust-src`, `llvm-tools`
- Targets: host triple, `wasm32-unknown-unknown` (for `dev dash edit` renderer), `riscv32imc-unknown-none-elf` (for `no-std` check and ESP32-C3 firmware)
- Tools: `just`, `espflash` (for flashing/monitoring hardware), `curl` + `unzip` (optional VCDS archive download in `vagcan setup`), `git-lfs` (optional for `setup.sh` unpacking `vendor/*.zip`)
- Linux system libraries (required by `btleplug` and `tokio-serial`/`serialport`): `libdbus-1-dev`, `libudev-dev`, `pkg-config` (`.github/workflows/ci.yml`)
- macOS permissions: Bluetooth permission granted to the terminal host app (`System Settings → Privacy & Security → Bluetooth`) for `--ble` / `dashcfg`
- Host CLI: Installed via `just install` (`cargo install --force --path crates/cli/vag-cli`) to `~/.cargo/bin/vagcan`; runs independently of any git checkout
- Supported CAN hardware:

<!-- GSD:stack-end -->

<!-- GSD:conventions-start source:CONVENTIONS.md -->

## Conventions

## Naming Patterns

- Name every crate directory identically to its package name, with the family prefix repeated inside the name: `crates/uds/vag-uds-client`, `crates/data/vag-data-labels`, `crates/dash/vag-dash-fw`, `crates/cli/vag-cli-core`.
- Place binaries inside a family directory when they serve only that family (`crates/dash/vag-dash-cfg` builds `dashcfg`, `crates/dash/vag-dash-fw` builds `dash`); binaries spanning multiple families carry no family prefix (`crates/cli/vag-cli` builds `vagcan`).
- Name binaries for what a person types (`vagcan`, `dashcfg`, `dash`), independent of the package name.
- Use `snake_case` for all Rust source files and module names (`crates/cli/vag-cli-core/src/unit_names.rs`, `crates/dash/vag-dash-core/src/bus_rate.rs`).
- Use `mod.rs` only for multi-file submodules (`crates/cli/vag-cli-core/src/bus/mod.rs`, `crates/cli/vag-cli-core/src/ui/mod.rs`); keep single-file modules flat (`crates/cli/vag-cli-core/src/marks.rs`).
- Split large test suites into sibling files declared with `#[cfg(test)] mod tests;` (`crates/cli/vag-cli-core/src/bus/tests.rs`, `crates/uds/vag-uds-client/src/schedule/lifecycle_tests.rs`).
- Use `snake_case` for functions, methods, and free helpers.
- Name test functions as plain English behavioral sentences in `snake_case` describing the invariant or contract (e.g., `the_top_level_is_only_what_needs_a_car`, `notes_come_before_help_whatever_the_order_they_were_attached_in`, `write_service_is_forbidden_without_touching_transport`).
- Prefer short, domain-direct names (`facts`, `render`, `report`, `require_stationary`, `check_read_only`).
- Use `snake_case` for locals and parameters, `SCREAMING_SNAKE_CASE` for `const` and `static` items (`READ_ONLY_ALLOWLIST`, `RESPONSE_TIMEOUT`, `QUIET_RUN`, `ROOT_ENV`).
- Use `UPPER_SNAKE_CASE` for environment variable constants (`VAGCAN_HOME`, `VAGCAN_DEVICE`, `VAGCAN_SOURCE`, `VAGCAN_PROJECT`, `VAGCAN_DASH_VIN`, `VAGCAN_DASH_NO_CAR`, `VAGCAN_DASH_WASM_REQUIRED`).
- Use `PascalCase` for structs, enums, traits, and type aliases (`UdsClient`, `UdsError`, `AsyncIsoTpTransport`, `UnitLink`, `NotStationary`, `Hinted`, `Advice`).
- Name user-facing CLI terminology plainly (`--unit`, never `--ecu`; `list of control units`, never `installation list`). Keep legacy flags as hidden aliases when preserving compatibility (`#[arg(long, alias = "ecu")]` in `crates/cli/vag-cli/src/main.rs`).

## Code Style

- Enforce `rustfmt` with `rustfmt.toml` at the repository root:
- Run `just fmt` to format all three trees: workspace (`cargo fmt --all`), bench host crate (`research/dash/host`), and firmware (`crates/dash/vag-dash-fw`). Excluded crates are skipped by workspace `cargo fmt --all` and must be formatted explicitly.
- `.claude/settings.json` configures a `PostToolUse` hook on `Edit|Write` that runs `rustfmt --edition 2024 "$f"` on `.rs` files. Always pass `--edition 2024` when invoking bare `rustfmt`, since `rustfmt.toml` omits `edition`.
- Enforce zero warnings under Clippy across all targets:
- Keep `#[allow(...)]` rare and justified with a comment. The codebase uses `#[allow(async_fn_in_trait)]` on static-dispatch trait seams (`crates/uds/vag-uds-transport/src/traits.rs`, `crates/uds/vag-uds-can/src/backend.rs`, `crates/uds/vag-uds-can/src/link.rs`, `crates/cli/vag-cli-diag/src/adaptations.rs`) and a handful of `#[allow(clippy::too_many_arguments)]` / `#[allow(clippy::large_enum_variant)]`. Never add `#[allow(dead_code)]`.
- Run `just dead-code` (`RUSTFLAGS="--force-warn dead_code" cargo check --workspace`), never with `--all-targets`. `--force-warn` overrides `#[allow(dead_code)]`, and `--all-targets` falsely marks `fn main` and ~140 items as dead in test harness builds.
- Before deleting a reported symbol, verify whether it is a missing call site rather than dead code.
- Enforce static RAM ceilings and stack floors on ESP32-C3 via `crates/dash/vag-dash-fw/ram-budget.sh` (`just fw-ram`):
- Report the static-RAM delta before/after any change touching `crates/dash/vag-dash-fw` or `no_std` crates it links (`vag-uds-*`, `vag-dash-render`, `vag-dash-core`). Flag growth over 1 KB in the PR.
- Store panel pixels as 1 bit per pixel, never `bool` (`crates/dash/vag-dash-core/src/panel.rs` and host tools).

## Import Organization

- In crates targeting both host and ESP32-C3 (`vag-uds-transport`, `vag-uds-client`, `vag-uds-can`), declare `#![cfg_attr(not(feature = "std"), no_std)]` and `extern crate alloc;` at the top of `src/lib.rs`, and import from `core::` and `alloc::` rather than `std::` (`core::time::Duration`, `alloc::vec::Vec`, `alloc::collections::BTreeMap`).
- In pure board logic (`crates/dash/vag-dash-core/src/lib.rs`), declare `#![no_std]` unconditionally with no `alloc` dependency.
- No custom path aliases; reference sibling crates by their Rust package identifier (`vag_cli_core`, `vag_uds_client`, `vag_data_labels`).

## Error Handling

- **Protocol & library crates (`crates/uds/*`):** Define typed error enums with `thiserror` v2 (`default-features = false` in root `Cargo.toml`, turning on `thiserror/std` behind each crate's `std` feature). Example in `crates/uds/vag-uds-client/src/uds.rs`:

#[derive(thiserror::Error, Debug)]
- **CLI crates (`crates/cli/*`, `crates/dash/vag-dash-cfg`):** Return `anyhow::Result<T>` and attach structured user guidance via `vag_cli_core::report::Advice` (`.note(...)` and `.help(...)`), never prose paragraphs embedded in the error string.
- **Cargo-style error rendering (`crates/cli/vag-cli-core/src/report.rs`):**
- **Downcasting through `Hinted`:** Because `.help()` / `.note()` wraps `anyhow::Error` in `report::Hinted`, use `vag_cli_core::report::find::<T>(&err)` or `vag_cli_core::report::any::<T>(&err, &pred)` instead of `err.downcast_ref::<T>()` when checking typed errors (`NoLabelData`, `std::io::Error`).

## Logging & Command Output

- **Host CLI (`crates/cli/*`, `crates/dash/vag-dash-cfg`):** Never use `println!`/`eprintln!` directly for command output or use `tracing`. Route all output through `vag_cli_core::verbosity` macros (`crates/cli/vag-cli-core/src/verbosity.rs`), which coordinate with `crate::progress` (clearing active spinners before writing) and support in-process capture during tests:
- **Firmware (`crates/dash/vag-dash-fw`):** Use the `log` crate (`esp-println` with `log-04`).
- Keep data strictly on `stdout` and all notes, prompts, progress, and errors on `stderr`.
- Never let `-v` or `-vv` alter `stdout`. Verbosity levels must only add lines to `stderr` (verified by `vag_cli_core::verbosity::assert_split`).
- Colour output only when `stderr` is a TTY and `NO_COLOR` is unset or empty (`report::Colour::for_stderr()`).
- **Grouped records (`rustc`-diagnostic style):** Heading line per unit/item, indented details beneath, wrapped text never truncated (`faults`, `adaptations`).
- **Tables (`vag_cli_core::table::Table`):** Only for genuinely tabular short columns fitting 80 columns (`units`, `setup --list`, `devices`); never put a wide free-text column in a table.
- **Lists (`gh pr list` style):** One-line summary, blank line, `CAPITALS` headers, short columns, status mark (`✓`/`✗`) as first column when rows can fail.
- **Cards (`gh pr view` style):** Subject line, metadata line of ` · `-joined facts, then titled sections with indented lines (`info`).
- **Multi-step commands (`git` style, on `stderr`):** Heading line naming the target, indented past-tense step lines, one `Ready:` result line, and an indented parenthesized hint (`  (use "vagcan faults" with the car connected)`).
- **Shortened paths:** Display paths under `$HOME` via `vag_cli_core::datadir::tilde()`.
- Always use `marks::SEP` (`" · "`), `marks::facts(...)`, `marks::DOT`, `marks::OK` (`"✓"`), `marks::FAIL` (`"✗"`), `marks::STORED` (`"·"`), `marks::UNCONFIRMED` (`"○"`), and `marks::ELLIPSIS` (`'…'`).
- Never write literal `·`, `•`, `|`, or `/` as fact separators in CLI source files. `crates/cli/vag-cli-core/tests/source_guard.rs` (`no_literal_glyphs`) fails CI if a literal `·` or `•` (or unicode escape) appears in non-test source across `vag-cli-core`, `vag-cli-diag`, `vag-cli-measure`, `vag-cli`, or `vag-dash-cfg`.

## Comments

- Lead every module with `//!` module-level documentation explaining *why* the module exists, its architectural invariants, and any hardware/protocol constraints.
- Document every `unsafe` block with an explicit `// SAFETY: ...` comment (e.g., `crates/cli/vag-cli/tests/ctrl_c.rs`).
- Cite the governing standard (ISO 15765-2, ISO 14229-1, SAE J1979) or recorded PR/date evidence beside every protocol constant, timeout, or non-obvious workaround.
- Write user-facing doc comments on `clap` structs/enums in plain, direct language — they are rendered directly into `--help` and verified by unit tests in `crates/cli/vag-cli/src/main.rs` (`the_help_speaks_plainly`, `setup_help_says_what_lands_where_and_what_to_keep`).
- In user-facing docs (`README.md`, `docs/`), stay short, plain, and unambiguous: tables for commands, one idea per bullet, fenced blocks for commands, no lecturing or hedging.

## Function Design

- Use native `async fn` in traits with static dispatch (`#[allow(async_fn_in_trait)]`); never use `async-trait` or `dyn` trait objects on transport/bus seams (`vag_uds_transport::AsyncIsoTpTransport`, `vag_uds_can::CanBackend`, `vag_uds_can::UnitLink`).
- Keep `vag-data-labels` and `vag-data-db` synchronous (CPU-bound, using `rayon` for parallel `.rod` key cracking and ODIS pool walks); use `tokio` for async bus I/O on host and `embassy` on firmware.
- **Single link owner:** `vag-cli-core/src/bus` (wrapping `vag_uds_client::schedule::Planner`) is the sole owner of the active CAN/board link. Pass cheap `Bus` handles; never introduce an `Arc<Mutex<Link>>` or open a second adapter alongside `Bus`.
- **Ownership-returning link guards:** Functions like `safety::require_stationary<B: UnitLink>(backend: B) -> Result<B, (B, NotStationary)>` (`crates/cli/vag-cli-diag/src/safety.rs`) take the link by value and return it on both `Ok` and `Err` so ownership stays linear with no shared mutable handle.
- Check arguments before resolving or opening hardware devices so typos fail immediately without triggering USB/BLE scans (`arguments_are_checked_before_the_device_is_resolved` in `crates/cli/vag-cli/src/main.rs`).

## Module Design

- Keep `crates/cli/vag-cli` strictly as the CLI declaration and dispatch layer; put shared state/bus/UI in `vag-cli-core`, diagnostics in `vag-cli-diag`, and the stopwatch in `vag-cli-measure`.
- Keep `vag-cli-measure` dependent only on `vag-cli-core` (never `vag-cli-diag`).
- Keep pure board state machines in `crates/dash/vag-dash-core` (`no_std`, no `alloc`) so both `vag-dash-fw` and workspace host tests execute the exact same code.
- Exclude standalone crates (`crates/dash/vag-dash-fw`, `research/dash/host`) from the root workspace and give each an empty `[workspace]` table in its `Cargo.toml` so nested git worktrees do not confuse Cargo's workspace discovery.
- Treat ODIS and VCDS as completely independent sources; use **one source per run** (`--source odis|vcds`, `VAGCAN_SOURCE`, or `[source] use` in `~/.vagcan/config.toml`; default ODIS when present, else VCDS).
- Never fill gaps in one source from the other. Show missing fields raw or as numbers.
- Route all label reads through `vag_cli_core::source::Run` (`source::run` / `extracted::open`). `crates/cli/vag-cli-core/tests/source_guard.rs` (`no_reader_picks_a_store_past_the_runs_one_source`, `no_reader_opens_a_store_by_itself`) enforces this statically at test time.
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

<!-- GSD:conventions-end -->

<!-- GSD:architecture-start source:ARCHITECTURE.md -->

## Architecture

## System Overview

```text

```

## Component Responsibilities

| Component | Responsibility | File |
|-----------|----------------|------|
| `vag-cli` (`vagcan`) | Thin command surface: clap tree, global flag scoping, SIGINT orchestration, label-data rescue retry, and subcommand dispatch | `crates/cli/vag-cli/src/main.rs` |
| `vag-cli-core` | Shared CLI substrate: `Bus` actor, single-source `source::Run`, store resolution (`project`), `~/.vagcan/` layout (`datadir`), `dash.toml` plan generator, cargo-style `report`, terminal UI widgets, verbosity, and Ctrl-C handling | `crates/cli/vag-cli-core/src/lib.rs` |
| `vag-cli-diag` | Diagnostic commands (`info`, `units`, `faults`, `adaptations`, `sensors`, `watch`), `setup` pipeline, browser layout editor (`dev dash edit` + embedded WASM), dash replay (`dev recording dash`), safety/anomaly guards, and `dev vcds`/`dev sim` | `crates/cli/vag-cli-diag/src/lib.rs` |
| `vag-cli-measure` | Acceleration stopwatch library (`vagcan measure`), compiled behind optional `measure` feature; depends on `vag-cli-core` alone (never `vag-cli-diag`) | `crates/cli/vag-cli-measure/src/lib.rs` |
| `vag-uds-transport` | `no_std` + `alloc` transport seam (`RawCanTransport`, `IsoTpTransport`, `AsyncIsoTpTransport`), framed board link codec (`link`), and scripted test mocks | `crates/uds/vag-uds-transport/src/lib.rs` |
| `vag-uds-can` | `no_std` ISO-TP segmentation (`IsoTpCan`), `CanBackend` and `UnitLink` seams, hardware acceptance filter tracking (`FilterFollower`), plus `std`-only LAWICEL slcan serial driver, USB board probing, and listen-only ISO-TP sniffer | `crates/uds/vag-uds-can/src/lib.rs` |
| `vag-uds-client` | `no_std` UDS client (`UdsClient`, `AsyncUdsClient`), read-only service allowlist (`pdu::check_read_only`), `schedule::Planner`, BLE/USB `Guard`, remote session (`remote`), USB console mode router (`console`), DTC/gateway/fault-count decoders, plus `std`-only catalog-backed reading (`read`) and unit-number table (`address`) | `crates/uds/vag-uds-client/src/lib.rs` |
| `vag-uds-capture` | Record/replay transport decorator over JSONL captures for hardware-free unit and integration tests | `crates/uds/vag-uds-capture/src/lib.rs` |
| `vag-uds-sim` | Virtual car on a Unix PTY speaking slcan over its own independent ISO-TP state machine; drives `vagcan dev sim` and `tests/e2e/` trycmd suites | `crates/uds/vag-uds-sim/src/lib.rs` |
| `vag-data-labels` | Pure-Rust parsers and decoders for VCDS (`.lbl`, `.clb` TEA-CBC, `.rod` TEA-CBC + zlib, `TTTEXT`, `RD.rod`, `RM.rod`/`RA.rod`/`RF.rod` registries, `Codes.dat`), VW ODIS pools/variants/compu/DTCs, OBD-II PIDs, and proven measurement catalogs | `crates/data/vag-data-labels/src/lib.rs` |
| `vag-data-db` | Sole `rusqlite` owner: SQLite cache (`cache.sqlite`) storing parsed label files, `source` provenance rows, ODIS/VCDS `reading`, `reading_level`, `fault`, `registry_row`, `unit_name`, and `adaptation_channel` tables | `crates/data/vag-data-db/src/lib.rs` |
| `vag-dash-render` | `no_std` allocation-free 256×64 OLED renderer on any `embedded-graphics` `DrawTarget`, plus pure state machines for alarms, screens, pages, buttons, cruise stalk, and stopwatch | `crates/dash/vag-dash-render/src/lib.rs` |
| `vag-dash-core` | `no_std` allocation-free board decision logic tested in the workspace and shared with `vag-cli-diag`'s `dashreplay`: value store, frame composer, 1-bit `Framebuffer`, `Ssd1322` SPI driver, flash settings schema/saver, fault-count shell, exchange wait policy, input queue, bus rate meter, and part-check state machine | `crates/dash/vag-dash-core/src/lib.rs` |
| `vag-dash-wasm` | Thin `cdylib` wrapping `vag-dash-render::draw_page` for `wasm32-unknown-unknown`, compiled by `vag-cli-diag/build.rs` and served by `vagcan dev dash edit` | `crates/dash/vag-dash-wasm/src/lib.rs` |
| `vag-dash-ble` | Laptop BLE client (`btleplug`): scan, pick board by NUS UUID or name (`vagcan-dash`), and open a Nordic UART Service (`NUS`) byte pipe implementing `vag_uds_transport::link::Pipe` | `crates/dash/vag-dash-ble/src/lib.rs` |
| `vag-dash-cfg` (`dashcfg`) | Interactive CLI configuring dash brightness, active page, and flash persistence over BLE NUS text commands | `crates/dash/vag-dash-cfg/src/main.rs` |
| `vag-dash-fw` (`dash` + utilities) | Excluded `no_std` ESP32-C3 (`riscv32imc-unknown-none-elf`) Embassy firmware: TWAI CAN scheduler, SSD1322 OLED rendering, BLE GATT (DIS + NUS) + USB framed UDS link, slcan adapter fallback mode, flash settings/panic storage, and build-time plan baking | `crates/dash/vag-dash-fw/src/bin/dash.rs` |

## Pattern Overview

- **Pure state machines tested on the host, executed on both laptop and MCU:** Scheduling (`vag_uds_client::schedule::Planner`), radio/cable safety guards (`vag_uds_client::guard::Guard`), remote sessions (`vag_uds_client::remote::Session`), USB mode routing (`vag_uds_client::console::Console`), screen/alarm/stalk/stopwatch logic (`vag-dash-render`), and board frame/value/flash/fault-count logic (`vag-dash-core`) take monotonic millisecond timestamps and perform zero I/O. Both the Tokio host and the Embassy ESP32-C3 firmware drive the exact same types.
- **Single-owner bus actor (`Bus` / `can_task`):** Only one task owns the CAN/link hardware at a time. All consumers (live TUI, stopwatch, diagnostics, BLE host, USB host, background fault counter) submit subscriptions or raw exchanges to one `Planner` instance, ensuring at most one UDS exchange is in flight on the wire.
- **Strict single-source isolation (`source::Run`):** An ODIS project (`~/.vagcan/data/<id>/`) and a VCDS installation (`~/.vagcan/vcds/`) are independent diagnostic sources and are never mixed during a run. A compile-and-test guard (`crates/cli/vag-cli-core/tests/source_guard.rs`) enforces that readers accept a `source::Run` rather than opening stores directly.
- **Data-driven, never car-hardcoded:** Scaling formulas, identifier lists, fault text, and unit names live strictly in `~/.vagcan/` (derived from user-supplied ODIS/VCDS installations or proven on-car measurements), never in Rust source. Only ISO 15765-4 legislated powertrain addresses (`01 -> 0x7E0`, `02 -> 0x7E1`) and SAE J1979/ISO 14229 protocol constants are built into code.
- **Read-only by construction + layered active-safety guards:** The UDS allowlist (`0x10`, `0x19`, `0x22`, `0x3E`) is enforced inside `vag-uds-client/src/pdu.rs` on every encoded or forwarded PDU; the board enforces an independent `Guard` over BLE and USB; sweeps enforce stationary checks (`safety::require_stationary`) and runtime silence/regression detection (`anomaly::Monitor`).

## Layers

- Purpose: Provide hardware-agnostic CAN, ISO-TP, UDS, scheduling, guarding, capture/replay, and PTY simulation.
- Location: `crates/uds/` (`vag-uds-transport`, `vag-uds-can`, `vag-uds-client`, `vag-uds-capture`, `vag-uds-sim`).
- Contains: `no_std` core traits and state machines (`RawCanTransport`, `AsyncIsoTpTransport`, `CanBackend`, `UnitLink`, `IsoTpCan`, `Planner`, `Guard`, `Session`, `Console`, `check_read_only`), plus `std` slcan serial/board drivers and PTY virtual car.
- Depends on: `vag-uds-transport` depends on nothing internal; `vag-uds-can`, `vag-uds-client`, and `vag-uds-capture` depend on `vag-uds-transport`; `vag-uds-sim` depends on `vag-uds-can`/`vag-uds-client`/`vag-uds-transport`. Single cross-family edge: `vag-uds-client` optionally depends on `vag-data-labels` under feature `std` for `crates/uds/vag-uds-client/src/read.rs` only.
- Used by: `vag-cli-core`, `vag-cli-diag`, `vag-cli-measure`, `vag-cli`, `vag-dash-fw`, `vag-dash-ble`, and `research/dash/host`.
- Purpose: Parse third-party VW ODIS and Ross-Tech VCDS files and cache normalized metadata in SQLite.
- Location: `crates/data/` (`vag-data-labels`, `vag-data-db`).
- Contains: Pure-Rust decryptors/parsers (`.lbl`, `.clb`, `.rod`, `TTTEXT`, `RD.rod`, `RM.rod`/`RA.rod`/`RF.rod`, `Codes.dat`, ODIS binary pools/compu/DTC loaders) and `rusqlite` schema/queries.
- Depends on: `vag-data-labels` depends on nothing internal; `vag-data-db` depends on `vag-data-labels`.
- Used by: `vag-cli-core`, `vag-cli-diag`, `vag-cli-measure`, `vag-cli`, and `vag-uds-client` (`std` feature only).
- Purpose: Implement the OLED dash renderer, board decision state machines, WebAssembly preview, BLE transport, BLE configurator, and ESP32-C3 firmware.
- Location: `crates/dash/` (`vag-dash-render`, `vag-dash-core`, `vag-dash-wasm`, `vag-dash-ble`, `vag-dash-cfg`, `vag-dash-fw`).
- Contains: `no_std` pixel drawing and state machines (`vag-dash-render`, `vag-dash-core`), WASM binding (`vag-dash-wasm`), laptop `btleplug` NUS pipe (`vag-dash-ble`), `dashcfg` binary, and Embassy firmware (`vag-dash-fw`).
- Depends on: `vag-dash-render` depends on nothing internal; `vag-dash-core` and `vag-dash-wasm` depend on `vag-dash-render`; `vag-dash-ble` depends on `vag-uds-transport`; `vag-dash-cfg` depends on `vag-dash-ble`; `vag-dash-fw` links `vag-dash-core`, `vag-dash-render`, and `no_std` `vag-uds-{transport,can,client}`, and uses `vag-cli-core` strictly as a host `[build-dependencies]` plan compiler.
- Used by: `vag-cli-core` (`vag-dash-ble`, `vag-dash-render`), `vag-cli-diag` (`vag-dash-core`, `vag-dash-render`, plus `vag-dash-wasm` via `build.rs`), and `research/dash/host`.
- Purpose: Enforce strict separation between shared runtime plumbing, diagnostics, stopwatch, and CLI dispatch.
- Location: `crates/cli/` (`vag-cli-core`, `vag-cli-diag`, `vag-cli-measure`, `vag-cli`).
- Contains:
- Depends on: `vag-cli-diag` → `vag-cli-core`; `vag-cli-measure` → `vag-cli-core` (never `vag-cli-diag`); `vag-cli` → `vag-cli-core` + `vag-cli-diag` + optional `vag-cli-measure`.
- Used by: End users via `vagcan`; `vag-dash-fw/build.rs` uses `vag-cli-core` at compile time.

## Data Flow

### Primary Request Path (Laptop CLI → Car via Local Cable or Dash Board)

### Secondary Flow: Firmware Plan Compilation & On-Board Execution

### Secondary Flow: `vagcan setup` Data Ingestion

- **Host persistent state:** Strictly outside the repository under `~/.vagcan/` (overridable via absolute `VAGCAN_HOME`; automatically redirected to a per-PID temp dir in `test-root` test builds). Schema defined in `crates/cli/vag-cli-core/src/datadir.rs:23-61`.
- **Host in-memory runtime state:** Single-owner Tokio `Bus` task holding `Planner`, plus process-scoped configuration statics (listed under Architectural Constraints).
- **Board persistent state:** Two custom ESP32-C3 flash partitions defined in `crates/dash/vag-dash-fw/partitions.csv`: `config` (CRC-checked `postcard` settings + stopwatch run record keyed by `PLAN_ID`) and panic storage (`crates/dash/vag-dash-fw/src/health.rs`).
- **Board runtime state:** Static Embassy sync primitives (`VALUES`, `PANEL_PICTURE`, `MODE`, `FAULTS`, `BUS_RATE`, `INBOX`/`OUTBOX`, `USB_OUT`) in `crates/dash/vag-dash-fw/src/bin/dash.rs`.

## Key Abstractions

- Purpose: Decouple UDS protocol clients and the scheduler from underlying CAN hardware, serial slcan adapters, captures, mocks, and remote board pipes.
- Examples: `crates/uds/vag-uds-transport/src/traits.rs`, `crates/uds/vag-uds-can/src/link.rs`, `crates/cli/vag-cli-core/src/bus/channel.rs`.
- Pattern: Async trait seams using `MaybeSend` so host builds require `Send` while `no_std` Embassy single-core builds do not.
- Purpose: Own all polling cadence, multi-DID `0x22` batching, single-only fallback learning, priority classes (`Timing`, `Foreground`, `Background`, `Remote`), starvation bounds, and silent/busy unit backoff.
- Examples: `crates/uds/vag-uds-client/src/schedule/planner.rs`, `crates/uds/vag-uds-client/src/schedule/split.rs`.
- Pattern: Pure sans-I/O state machine (`due(now_ms) -> Next`, `answered(token, answer, now_ms) -> Vec<Delivery>`) driven identically by Tokio (`crates/cli/vag-cli-core/src/bus/task.rs`) and Embassy (`crates/dash/vag-dash-fw/src/bin/dash.rs`).
- Purpose: Enforce read-only allowlist, session restrictions (`10 02` denied; non-default sessions require verified 0 km/h road speed), rate caps, anti-sweep walk detection, and subscription/memory bounds on the board itself.
- Examples: `crates/uds/vag-uds-client/src/guard.rs`, `crates/uds/vag-uds-client/src/remote.rs`.
- Pattern: Profiled sans-I/O policy object (`Guard::new()` for BLE radio with persistent memory across disconnects; `Guard::cable()` for USB cable).
- Purpose: Enforce the single-source-per-run invariant across all diagnostic readers, dash builders, and editors.
- Examples: `crates/cli/vag-cli-core/src/source.rs`, `crates/cli/vag-cli-core/src/extracted.rs`, `crates/cli/vag-cli-core/src/project.rs`.
- Pattern: Capability token — `Run` exposes only one store path and source kind, preventing cross-source fallback.
- Purpose: Share identical 256×64 panel layout, alarm takeover, page navigation, and pixel rendering across the ESP32-C3 OLED, `vagcan dev recording dash` terminal replay, `dashsim` preview, and `vagcan dev dash edit` browser WASM preview.
- Examples: `crates/dash/vag-dash-render/src/frame.rs`, `crates/dash/vag-dash-render/src/screen.rs`, `crates/dash/vag-dash-render/src/render.rs`, `crates/dash/vag-dash-wasm/src/lib.rs`, `crates/cli/vag-cli-diag/src/dashreplay/engine.rs`.
- Pattern: Target-agnostic `embedded-graphics` `DrawTarget<Color = BinaryColor>` rendering over a value-object `Frame`.

## Entry Points

- Location: `crates/cli/vag-cli/src/main.rs:662` (`async fn main() -> ExitCode`)
- Triggers: Direct shell invocation (`vagcan <subcommand>` or bare `vagcan` for environment overview).
- Responsibilities: Parse args, set global verbosity/project/source, install SIGINT thread, check requested source availability, dispatch to `vag-cli-diag` or `vag-cli-measure`, offer one-time `setup` rescue on `NoLabelData`, wait for `bus::closed`, and render errors via `report`.
- Location: `crates/dash/vag-dash-cfg/src/main.rs`
- Triggers: Direct shell invocation (`dashcfg [board-name]`, must run from a Bluetooth-entitled terminal on macOS).
- Responsibilities: Scan for `vagcan-dash` via `vag-dash-ble`, connect to NUS, parse pushed `state ...` lines, and forward interactive settings commands (`set brightness`, `set page`, `save`, `load`, `defaults`, `erase`).
- Location: `crates/dash/vag-dash-fw/src/bin/dash.rs` (`#[esp_hal_embassy::main]`)
- Triggers: ESP32-C3 power-on / reset.
- Responsibilities: Initialize clocks, heap, flash panic/config storage, TWAI CAN, SPI SSD1322 OLED, optional BLE stack (`ble` feature), USB Serial/JTAG, and spawn `can_task`, `panel_task`, `control_task`, `usb_writer_task`, USB console reader, and BLE server tasks.
- Location: `crates/dash/vag-dash-fw/src/bin/{slcan,rxwatch,oledtest,cantest,cantx,rxprobe}.rs`
- Triggers: Flashed via `just fw-flash <bin>` (`cantest`, `cantx`, `rxprobe` gated behind `--features bench` because they transmit unprompted).
- Responsibilities: Standalone LAWICEL slcan adapter (`slcan`), listen-only bus frame counter (`rxwatch`), OLED hardware bring-up test pattern (`oledtest`), and bench-only CAN transmitters.
- Location: `research/dash/host/src/bin/{dashsim,bleecho,bleadv,bleuds,benchecu}.rs`
- Triggers: `just dashsim` or `just host <bin> ...`.
- Responsibilities: Terminal mirror + virtual buttons for USB-connected dash (`dashsim`), BLE diagnostics (`bleecho`, `bleadv`, `bleuds`), and CANable bench ECU responder (`benchecu`, refuses without `--bench` or on car traffic).
- Location: `crates/cli/vag-cli-diag/src/dash/edit.rs:74` (`pub async fn run(vin: &str)`)
- Triggers: `vagcan dev dash edit <VIN>`.
- Responsibilities: Serve embedded `editor.html`, embedded `dash.wasm` (compiled from `crates/dash/vag-dash-wasm`), `channels.json`, and `layout.json` on `127.0.0.1`; validate and atomically save `dash.toml` + `plan.json` + `plan.rs` on authenticated `POST /save`.

## Architectural Constraints

- **Threading & async runtimes:**
- **Global state:**
- **Circular imports:** None. Cargo enforces a strict DAG across all 16 workspace crates and excluded crates; `vag-cli-measure` has no dependency on `vag-cli-diag`, and `vag-uds-client` drops its sole cross-family edge (`vag-data-labels`) when compiled `no_std`.
- **`no_std` boundary & excluded crates:** `vag-uds-transport`, `vag-uds-can`, `vag-uds-client`, `vag-dash-render`, and `vag-dash-core` must compile with `--no-default-features --target riscv32imc-unknown-none-elf` (`just no-std`). `crates/dash/vag-dash-fw` and `research/dash/host` are excluded from the root workspace and carry empty `[workspace]` tables so Cargo builds work inside git worktrees; both must be built from their own directories.
- **Test-build data isolation:** Dev-dependencies enable `vag-cli-core/test-root`, which redirects `datadir::vagcan_dir()` to a temporary per-PID directory so tests never mutate `~/.vagcan/`.

## Anti-Patterns

### Mixing ODIS and VCDS Data in One Run

### Bypassing `Bus` or Emitting Unallowlisted / Unguarded UDS Requests

### Hardcoding Car-Specific Data or Relative Checkout Paths

### Letting `vag-cli-measure` Depend on `vag-cli-diag` or Putting Board Logic Only in `vag-dash-fw`

### Hardcoding Output Separators or Running `dead_code` with `--all-targets`

## Error Handling

- **Structured CLI diagnostics (`crates/cli/vag-cli-core/src/report.rs`):** Errors render as `error:` → `caused by:` (deduplicated at level 0, full chain at `-v`) → blank line → `note:` and `help:` lines. Typed errors wrapped inside `Hinted` are matched via `report::find::<T>(&err)` rather than raw `downcast_ref`.
- **Typed rescue flow (`crates/cli/vag-cli/src/main.rs:750-769`):** Missing label data raises `vag_cli_core::missing::NoLabelData`; `dispatch_or_offer` intercepts it centrally via `rescue::worth_offering`, prompts once to run `setup`, and replays the cloned `Command` on confirmation.
- **Graceful pipe and signal exits (`crates/cli/vag-cli/src/main.rs:673-684`):** Broken stdout pipes (`verbosity::is_broken_pipe`) exit `0`; SIGINT (`interrupt::is_interrupted`) exits `130`.
- **Firmware panic persistence (`crates/dash/vag-dash-fw/src/health.rs`):** Custom `#[panic_handler]` writes the panic location/message into a dedicated flash partition before halting, while retaining `esp-backtrace` for hardware exceptions and serial backtraces.

## Cross-Cutting Concerns

- **Host:** Strict stdout/stderr separation enforced by `crates/cli/vag-cli-core/src/verbosity.rs` (`out!` for data on stdout; `say!`, `note!` at `-v`, `wire!` at `-vv` on stderr). All stderr writes serialize through `vag_cli_core::progress`'s terminal lock so spinners and log lines never interleave.
- **Firmware:** Single `usb_writer_task` owns USB Serial/JTAG TX (`crates/dash/vag-dash-fw/src/usb.rs` + `dash.rs`), serializing `log` lines, `FRAME` lines, and framed UDS link packets so logs never corrupt binary frames.
- CLI argument syntax and unit identifiers are validated before resolving or opening any hardware device (`crates/cli/vag-cli/src/main.rs:1675`, tested by `arguments_are_checked_before_the_device_is_resolved`).
- Project names and VIN directory names are sanitized to single path components (`project::folder_name`, `datadir::car_folder`) to prevent path traversal.
- Browser editor (`crates/cli/vag-cli-diag/src/dash/edit.rs` & `save.rs`) validates `Host`, `Origin`, 128-bit fragment-passed CSRF token (`/#t=<token>`), 1 MiB body limit, strict JSON schema (`deny_unknown_fields`), FNV-1a file fingerprint concurrency check, and full `dash::resolve` dry-run before atomic file replacement.
- No user accounts or remote auth; local security boundaries are:

<!-- GSD:architecture-end -->

<!-- GSD:skills-start source:skills/ -->

## Project Skills

| Skill | Description | Path |
|-------|-------------|------|
| cleanup | Use when this project needs a consolidation pass — a context window is about to reset, the docs no longer match the code, research files have piled up, dead command paths are suspected, or the next goals have gone unclear. | `.agents/skills/cleanup/SKILL.md` |
| use-vagcan | Use when asked to read something off the car with vagcan — fault codes, live measurements, which control units it has, what a unit exposes — when a command that touches the vehicle needs choosing, or when a question about a unit, a data identifier, a fault code, an adaptation or a scaling in ODIS or VCDS can be answered from the files under ~/.vagcan without the car. | `.agents/skills/use-vagcan/SKILL.md` |
<!-- GSD:skills-end -->

<!-- GSD:workflow-start source:GSD defaults -->

## GSD Workflow Enforcement

Before using Edit, Write, or other file-changing tools, start work through a GSD command so planning artifacts and execution context stay in sync.

Use these entry points:
- `/gsd-fast` for a trivial task inline, with no subagents and no PLAN.md
- `/gsd-quick` for small fixes, doc updates, and ad-hoc tasks
- `/gsd-debug` for investigation and bug fixing
- `/gsd-execute-phase` for planned phase work

Do not make direct repo edits outside a GSD workflow unless the user explicitly asks to bypass it.
<!-- GSD:workflow-end -->

<!-- GSD:profile-start -->

## Developer Profile

> Profile not yet configured. Run `/gsd-profile-user` to generate your developer profile.
> This section is managed by `generate-claude-profile` -- do not edit manually.
<!-- GSD:profile-end -->
