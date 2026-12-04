---
last_mapped_commit: 05e10a9e914c1b3917c04610cf9898a1de1ec149
last_mapped_at: 2026-12-04
---
# Technology Stack

**Analysis Date:** 2026-12-04

## Languages

**Primary:**
- Rust (Edition 2024, MSRV `1.85` for the host workspace in `Cargo.toml`, MSRV `1.86` for ESP32-C3 firmware in `crates/dash/vag-dash-fw/Cargo.toml`) - All production libraries, CLI binaries (`vagcan`, `dashcfg`), WebAssembly renderer (`vag-dash-wasm`), embedded `no_std` firmware (`dash`, `slcan`, `rxwatch`, `oledtest`, plus `bench`-gated tools), and host bench rigs (`research/dash/host`)

**Secondary:**
- HTML / CSS / Vanilla JavaScript (ES6+, zero external frameworks or CDNs) - Self-contained local browser UIs embedded via `include_str!`:
  - `crates/cli/vag-cli-diag/src/dash/editor.html` (interactive dash page layout editor backed by `vag-dash-wasm`)
  - `crates/cli/vag-cli-measure/src/view.html` (offline acceleration session chart report)
- Bash - Build/check orchestration (`justfile`), firmware RAM budget gate (`crates/dash/vag-dash-fw/ram-budget.sh`), hardware CAN bench script (`research/dash/bench.sh`), local vendor unpacking (`setup.sh`)
- Python 3 - Unshipped reverse-engineering and maintenance scripts under `research/` (`research/tools/orphans.py`, `research/tools/sigint.py`, `research/tools/skill-commands.py`, `research/vcds-registry/scripts/*.py`, `research/tuning/frfscope/frfscope.py`, `research/dash/usbflood.py`)

## Runtime

**Host Environment:**
- Native compiled Rust binaries on macOS (primary development target: Apple Silicon M4) and Linux (`ubuntu-latest` in CI); Windows supported in cross-platform crates (`btleplug`, `rfd`, `dirs`)
- Async runtime: `tokio` `1` (workspace-pinned with `default-features = false`, per-crate feature selection: `rt-multi-thread`, `macros`, `signal`, `io-std`, `io-util`, `sync`, `time`, `net`)
- Data parallelism: `rayon` `1.12` (`.rod` key search, ODIS pool/variant walks, and VCDS registry reads)

**Embedded Target (Dash Hardware):**
- MCU: ESP32-C3 (`riscv32imc-unknown-none-elf`), `no_std` + `alloc` (`esp-alloc` `0.8.0`)
- Async executor: `embassy-executor` `0.7.0` (`task-arena-size-20480`) + `embassy-time` `0.4.0` + `esp-hal-embassy` `0.9.0`
- Board toolchain pinned in `crates/dash/vag-dash-fw/rust-toolchain.toml` (`channel = "stable"`, `components = ["rust-src"]`, `targets = ["riscv32imc-unknown-none-elf"]`) with `build-std = ["alloc", "core"]` in `crates/dash/vag-dash-fw/.cargo/config.toml`

**Browser / WebAssembly Target:**
- `wasm32-unknown-unknown` (`crates/dash/vag-dash-wasm`, `crate-type = ["cdylib", "rlib"]`)
- Compiled automatically by `crates/cli/vag-cli-diag/build.rs` using `[profile.dash-wasm]` (`opt-level = "s"`, `lto = true`, `strip = true`) and embedded via `include_bytes!` into `vagcan`

**Package Manager:**
- Cargo (resolver `"2"` in `Cargo.toml`)
- Lockfile: `Cargo.lock` is gitignored (`.gitignore` line 2); local lockfiles exist beside `Cargo.toml`, `crates/dash/vag-dash-fw/Cargo.toml`, and `research/dash/host/Cargo.toml` when built, but are not committed

## Frameworks

**CLI & Terminal UI:**
- `clap` `4` (`derive` feature) - Command-line parsing for `vagcan` (`crates/cli/vag-cli`), `dashcfg` (`crates/dash/vag-dash-cfg`), and shared `DeviceArg` (`crates/cli/vag-cli-core/src/device.rs`)
- `ratatui` `0.29` + `crossterm` `0.28` - Live TUI dashboards (`vagcan watch`, `vagcan measure`, `vagcan dev recording dash`, interactive menus, and `research/dash/host/src/bin/dashsim.rs`)
- `rfd` `0.17` (`default-features = false`, `features = ["xdg-portal"]`) - Native OS folder chooser in `vagcan setup` (`crates/cli/vag-cli-diag/Cargo.toml`; uses AppKit on macOS and XDG Desktop Portal on Linux without requiring GTK3/Wayland build libs)

**Embedded & Graphics:**
- `esp-hal` `=1.0.0-rc.0` (`esp32c3`, `log-04`, `unstable`) - Bare-metal ESP32-C3 HAL (TWAI CAN, SPI, USB-Serial-JTAG, GPIO, RTC watchdog)
- `esp-wifi` `0.15.0` (`ble`, `builtin-scheduler`, `esp-alloc`, `esp32c3`) + `trouble-host` `0.2.4` (`gatt`, `peripheral`, `central`, `scan`, `derive`, `default-packet-pool-mtu-255`) + `bt-hci` `0.3.2` - BLE GATT peripheral stack on ESP32-C3
- `embedded-graphics` `0.8` + `u8g2-fonts` `0.8` + `eg-seven-segment` `0.2` - Shared `no_std` 256×64 monochrome OLED renderer (`crates/dash/vag-dash-render`) used identically across ESP32-C3 firmware, WASM editor, terminal replay, and PNG previews
- `embedded-hal` `1`, `embedded-hal-async` `1`, `embedded-can` `0.4.1`, `embedded-io` / `embedded-io-async` `0.6.1`, `embedded-storage` `0.3.1` - Hardware abstraction traits keeping `vag-dash-core` and `vag-uds-*` testable on host

**Testing & Benchmarking:**
- Built-in Rust unit/integration test harness (`cargo test --workspace`)
- `trycmd` `0.15` - Golden end-to-end CLI tests in `crates/cli/vag-cli/tests/e2e.rs` running the real `vagcan` binary against the virtual car (`vag-uds-sim`)
- `criterion` `0.5` - Benchmarks (e.g., `crates/data/vag-data-labels/benches/lookup.rs`)
- `embedded-graphics-simulator` `0.8` (`default-features = false`) - Headless PNG rendering tests for `vag-dash-render`
- `tempfile` `3` - Isolated filesystem test fixtures

**Build / Dev Tooling:**
- `just` (`justfile`) - Canonical task runner for all local commands and CI jobs (`just check`, `just fw-build`, `just fw-flash`, `just e2e`, `just fw-ram`, `just dead-code`, `just no-std`)
- `rustfmt` (`rustfmt.toml`) - Enforced formatting: Unix newlines, hard tabs (`hard_tabs = true`), `tab_spaces = 2`, `max_width = 150`
- `clippy` - Enforced with `-D warnings` across workspace, `research/dash/host`, and three firmware feature matrices
- `espflash` (tested with `4.1.0`, installed via `cargo install espflash --locked`) - Flashing, partition table programming, serial console monitoring, and board info
- `llvm-tools` (`llvm-size`, `llvm-nm`) - Static RAM and `.stack` budget enforcement in `crates/dash/vag-dash-fw/ram-budget.sh`
- Git LFS (`.gitattributes`) - Tracks vendored Ross-Tech archives under `vendor/*.zip` and `driver/**` (skipped in CI via `GIT_LFS_SKIP_SMUDGE=1`)

## Key Dependencies

**Critical Workspace & Protocol Crates (Internal):**
- `crates/uds/vag-uds-transport` (`no_std` + `alloc` without `std` feature) - Transport trait seam (`AsyncIsoTpTransport`) and host↔board framed binary link codec (`link::Pipe`, `Reassembler`)
- `crates/uds/vag-uds-can` (`no_std` core; `std` + `slcan` features for host) - Async ISO-TP segmentation/flow control (`isotp.rs`), `CanBackend` trait, LAWICEL slcan codec/serial backend, listen-only sniffer
- `crates/uds/vag-uds-client` (`no_std` core; `std` feature adds `read.rs` + `address.rs`) - Read-only UDS client with enforced allowlist (`0x22`, `0x19`, `0x10`, `0x3E`), bus scheduler (`schedule::Planner`), radio/cable safety guard (`guard::Guard`), DTC & gateway parsing
- `crates/uds/vag-uds-sim` - Pseudo-terminal (`openpty`/`termios`/`poll` via `libc` `0.2`) virtual car speaking slcan for `vagcan dev sim` and `just e2e`
- `crates/data/vag-data-labels` - Pure-Rust parsers for `.lbl`, TEA-CBC `.clb`/`.rod` (`tea.rs`, `rod/`), `TTTEXT.ROD`, `Codes.dat`, VCDS registries (`RM.rod`, `RA.rod`, `RF.rod`, etc.), and ODIS PBL B+Tree + zlib pools (`odis/`)
- `crates/data/vag-data-db` - SQLite cache layer (only workspace crate depending on `rusqlite` in production code)
- `crates/dash/vag-dash-core` (`no_std`) - Shared board state machine, 1-bpp framebuffer, SSD1322 SPI driver, flash settings schema, fault-count orchestrator, input queue

**Critical Third-Party Libraries:**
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

**Workspace & Crate Structure:**
- Root workspace manifest: `Cargo.toml` (16 workspace members across `uds/`, `data/`, `dash/`, `cli/`)
- Excluded standalone crates (each carries an empty `[workspace]` table and MUST be built from its own directory):
  - `crates/dash/vag-dash-fw` (ESP32-C3 firmware; pinned `.cargo/config.toml`, `rust-toolchain.toml`, `partitions.csv`)
  - `research/dash/host` (bench host tools: `dashsim`, `bleecho`, `bleuds`, `benchecu`)
  - `research/dash/probes` (ESP32-C3 Wi-Fi/BLE recon probes)
  - `research/odis-dtc/dump` and `research/measure/roles-sweep` (manual offline ODIS inspection tools)

**User & Runtime Configuration (outside checkout, under `~/.vagcan/`):**
- `~/.vagcan/config.toml` (`crates/cli/vag-cli-core/src/config.rs`) - Format-preserving TOML via `toml_edit`: `project`, `language` (`en`/`ru`), `hz`, `show_key`, `[source] use` (`odis`/`vcds`), `[faults] language`, `[favourites]`, `[charted]`
- `~/.vagcan/dash/<VIN>/dash.toml` (`docs/dash/dash-toml.md`) - Declarative per-car dash layout, channels, alarms, pages, stalk/buttons, stopwatch; compiled into a Rust `static` by `crates/dash/vag-dash-fw/build.rs`
- `~/.vagcan/names.csv` - User-editable channel name glossary
- No `.env` files are present or read by the application

**Key Environment Variables:**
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

**Build & Formatting Config Files:**
- `rustfmt.toml` - Formatting rules (`hard_tabs = true`, `tab_spaces = 2`, `max_width = 150`, `newline_style = "Unix"`)
- `.claude/settings.json` - Tracked `PostToolUse` hook running `rustfmt --edition 2024` on edited `.rs` files
- `crates/dash/vag-dash-fw/partitions.csv` - Custom 4 MB flash partition table (`nvs`, `phy_init`, 3 MB `factory`, 32 KB `config` for settings + panic log)
- `crates/dash/vag-dash-fw/ram-budget.sh` - Static RAM ceilings (`156,000 B` BLE / `145,000 B` no-BLE) and `.stack` floors (`140,000 B` BLE / `168,000 B` no-BLE)

## Platform Requirements

**Development:**
- Rust stable toolchain (`>= 1.86` for firmware, `>= 1.85` for workspace) with components `rustfmt`, `clippy`, `rust-src`, `llvm-tools`
- Targets: host triple, `wasm32-unknown-unknown` (for `dev dash edit` renderer), `riscv32imc-unknown-none-elf` (for `no-std` check and ESP32-C3 firmware)
- Tools: `just`, `espflash` (for flashing/monitoring hardware), `curl` + `unzip` (optional VCDS archive download in `vagcan setup`), `git-lfs` (optional for `setup.sh` unpacking `vendor/*.zip`)
- Linux system libraries (required by `btleplug` and `tokio-serial`/`serialport`): `libdbus-1-dev`, `libudev-dev`, `pkg-config` (`.github/workflows/ci.yml`)
- macOS permissions: Bluetooth permission granted to the terminal host app (`System Settings → Privacy & Security → Bluetooth`) for `--ble` / `dashcfg`

**Production / Hardware Deployment:**
- Host CLI: Installed via `just install` (`cargo install --force --path crates/cli/vag-cli`) to `~/.cargo/bin/vagcan`; runs independently of any git checkout
- Supported CAN hardware:
  - USB-CAN adapter speaking LAWICEL slcan at 115,200 baud / 500 kbps CAN (tested: `MKS CANable V2.0 Pro`, 120 Ω jumper removed)
  - Custom dash board: ESP32-C3 SuperMini (rev `v1.1` for working BLE; rev `v0.4` supported via `--no-default-features`) + `SN65HVD230` CAN transceiver + 3.12″ 256×64 `SSD1322` OLED over 4-wire SPI, powered from OBD-II pin 1 (ignition-switched +12 V)

---

*Stack analysis: 2026-12-04*
