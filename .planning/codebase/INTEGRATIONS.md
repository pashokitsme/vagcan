---
last_mapped_commit: 05e10a9e914c1b3917c04610cf9898a1de1ec149
last_mapped_at: 2026-12-04
---
# External Integrations

**Analysis Date:** 2026-12-04

## APIs & External Services

**Optional VCDS Archive Download (GitHub Raw / Git LFS):**
- GitHub raw file hosting (`https://github.com/pashokitsme/vagcan/raw/master/vendor/vcds-en.zip`) - Optional fallback offered interactively by `vagcan setup` when the user has neither an ODIS project nor a local VCDS installation (`crates/cli/vag-cli-diag/src/setup/vendor.rs`)
  - Client: Shells out to system `curl` (`--fail --location --progress-bar`, plus `HEAD` for `Content-Length` verification) and `unzip` — deliberately adds no Rust HTTP or zip crate to the dependency tree
  - Verification: Checks `Content-Length` and ZIP magic bytes (`PK\x03\x04`) into a `.zip.part` staging file before unpacking into `~/.vagcan/vendor/vcds-en/`
  - Auth: None (public repository precondition; no token is embedded or accepted)

**Localhost Dash Layout Editor Server (`vagcan dev dash edit`):**
- Local HTTP/1.1 server bound exclusively to `127.0.0.1:0` using `tokio::net::TcpListener` (`crates/cli/vag-cli-diag/src/dash/edit.rs`)
  - Serves `index.html` (`crates/cli/vag-cli-diag/src/dash/editor.html`), `dash.wasm` (compiled from `crates/dash/vag-dash-wasm`), `channels.json`, and live `layout.json` from `~/.vagcan/dash/<VIN>/editor/`
  - Write endpoint: `POST /save` validates `Host`, `Origin`, a per-run 128-bit CSPRNG token (`getrandom` passed via URL fragment `/#t=<token>`), and an FNV-1a file fingerprint before compiling the dash plan and atomically replacing `dash.toml`
  - Strict CSP; zero external network requests or CDNs in either `editor.html` or `crates/cli/vag-cli-measure/src/view.html`

**Desktop OS Integration:**
- Native folder picker: `rfd` `0.17` (`crates/cli/vag-cli-diag/Cargo.toml`) — AppKit on macOS, XDG Desktop Portal (`xdg-portal`) on Linux
- Browser / file opener: Shells out to `open` (macOS), `xdg-open` (Linux), or `explorer` (Windows) in `crates/cli/vag-cli-core/src/desktop.rs`

**Cloud / SaaS / Telemetry APIs:**
- None. All vehicle diagnostics, label parsing, and dash rendering run 100% locally offline.

## Hardware Transports & Device Integrations

**1. USB-CAN via LAWICEL `slcan` (Primary Cable Adapter):**
- Implementation: `crates/uds/vag-uds-can/src/slcan.rs` (`SlcanBackend`) + `crates/uds/vag-uds-can/src/isotp.rs` (`IsoTpCan`)
- Serial layer: `tokio-serial` `5.4` at `115_200` baud (`ADAPTER_BAUD` in `crates/cli/vag-cli-core/src/device.rs`), `500 kbps` VAG diagnostic CAN (`SlcanBitrate::Rate500k`), `Normal` or listen-only `Silent` (`M1`) mode
- USB device discovery (`list_adapters` in `crates/uds/vag-uds-can/src/slcan.rs`): Filters to USB serial ports only (skips `/dev/tty.*` on macOS in favor of `/dev/cu.*` and skips Bluetooth serial ports), ranks known CANable VID:PIDs (`16d0:117e`, `16d0:117f`, `ad50:60c4`) first, and detects Espressif USB-Serial-JTAG (`303a:1001`, `BOARD_USB`)
- Protocol stack: Classic 11-bit/29-bit CAN frames → ISO 15765-2 ISO-TP (single/multi-frame segmentation, flow control, STmin) → read-only UDS (`0x22`, `0x19`, `0x10`, `0x3E`) over two live VAG addressing schemes (`0x7E0..0x7E7` at `+8`; VW block at `+0x6A`)

**2. Dash Board over USB-Serial-JTAG (Dual-Mode Cable Link):**
- Hardware: ESP32-C3 built-in USB-Serial-JTAG (`VID 0x303a, PID 0x1001`), register-level SOF/FIFO checks in `crates/dash/vag-dash-fw/src/usb.rs`
- Probing (`crates/cli/vag-cli-core/src/device.rs`, `crates/uds/vag-uds-can/src/slcan.rs`): Sends framed binary `Hello` (`0x00 0x07 0x00 0x00`) first; a `HelloReply` identifies the `dash` image and its 16-hex-char `plan_id`
- Mode 1 (Framed UDS Link): Multiplexes `vag_uds_transport::link` binary messages (`0x00` marker + type + LE length: `Request`, `Answer`, `Subscribe`, `Unsubscribe`, `Reading`, `Hello`, `HelloReply`) alongside `dashsim` `FRAME`/`BTN` lines and queued log lines; requests share the board's `Planner` under `Guard::cable` while the OLED keeps updating
- Mode 2 (`--slcan` / Standalone `slcan` Image): Passing `--slcan` switches the `dash` image temporarily into a plain LAWICEL slcan bridge (`crates/dash/vag-dash-fw/src/slcan.rs`), exiting on `C\r` or USB SOF timeout; alternatively the dedicated `slcan` binary (`crates/dash/vag-dash-fw/src/bin/slcan.rs`) runs as a pure adapter

**3. Dash Board over Bluetooth Low Energy (BLE GATT / NUS):**
- Laptop client: `crates/dash/vag-dash-ble/src/lib.rs` using `btleplug` `0.11` (CoreBluetooth on macOS, BlueZ over D-Bus on Linux, WinRT on Windows)
- Board peripheral: `crates/dash/vag-dash-fw/src/bin/dash.rs` using `esp-wifi` `0.15.0` + `bt-hci` `0.3.2` + `trouble-host` `0.2.4` (single central connection, GATT MTU storage `UART_MTU = 244`, client write chunks `WRITE_CHUNK = 180`)
- Advertising & Profiles: Advertises as `vagcan-dash` from boot (no pairing/bonding); exposes Device Information Service (`0x180A`) and Nordic UART Service (`NUS_SERVICE = 6e400001-b5a3-f393-e0a9-e50e24dcca9e`, `RX = ...0002`, `TX = ...0003`)
- Multiplexed over NUS: Plain-text `dashcfg` commands (`crates/dash/vag-dash-cfg`) and NUL-prefixed binary `vag_uds_transport::link` UDS frames (`vagcan --ble`)
- Board-side radio guard: Untrusted BLE link enforces the UDS allowlist, moving-car refusal, subscription caps (`MAX_SUBSCRIPTIONS`), and sweep limits inside `vag_uds_client::guard`

**4. On-Board ESP32-C3 Peripherals (`crates/dash/vag-dash-fw`):**
- CAN Bus: ESP32-C3 TWAI peripheral (`TwaiBackend` in `crates/dash/vag-dash-fw/src/can.rs`) wired to an external `SN65HVD230` transceiver at 500 kbps with dynamic `SingleStandardFilter` acceptance filtering and bus-off recovery
- Display: 3.12″ 256×64 monochrome `SSD1322` OLED driven over 4-wire write-only SPI at 4 MHz (`crates/dash/vag-dash-core/src/ssd1322.rs`), 1-bpp framebuffer (`vag-dash-core::panel`) widened to 4-bpp per dirty row
- Physical Inputs: Optional GPIO buttons on GPIO 3, 4, 5 (`[[button]]`) and CAN-read cruise-control stalk (`[stalk]`)
- Safety / Power: RTC watchdog (`Rwdt`) fed from an Embassy task (`crates/dash/vag-dash-fw/src/health.rs`) and reset-reason inspection (`SysBrownOut`, etc.)

**5. Virtual Car (PTY Serial Emulation):**
- Implementation: `crates/uds/vag-uds-sim` (`openpty` / `termios` / `poll` via `libc` `0.2`)
- Presents a real POSIX pseudo-terminal speaking LAWICEL slcan so `vagcan --device <pty>` / `VAGCAN_DEVICE=<pty>` exercises the full serial, ISO-TP, UDS, and scheduler stack without hardware (`vagcan dev sim` and `just e2e`)

**6. WebAssembly Renderer Bridge (`vag-dash-wasm`):**
- Implementation: `crates/dash/vag-dash-wasm/src/lib.rs`, built by `crates/cli/vag-cli-diag/build.rs`
- C ABI exports (`input(len) -> *mut u8`, `render() -> u32`, `output() -> *const u8`): Browser JS passes page JSON into linear memory and reads back a 2,048-byte (`256×64 / 8`) 1-bpp bitmap drawn by the exact same `vag-dash-render` code running on the ESP32-C3

## Data Storage

**Databases (SQLite):**
- Engine: Embedded SQLite 3 via `rusqlite` `0.31` (`bundled` feature) in `crates/data/vag-data-db/src/lib.rs` (schema version `6`, tracked in `PRAGMA user_version`)
- Instances under `~/.vagcan/` (`crates/cli/vag-cli-core/src/datadir.rs`):
  - Per-platform ODIS project cache: `~/.vagcan/data/<project_id>/cache.sqlite`
  - Machine-wide VCDS store cache: `~/.vagcan/vcds/cache.sqlite`
- Schema tables: `source` (provenance, canonical dir, ISO 639-2 language, version, timestamps), `label_file`, `measurement`, `redirect`, `adaptation`, `long_coding`, `fault`, `reading`, `reading_level`, `adaptation_channel`, `adaptation_level`, `registry_row`, `registry_level`, `unit_name`
- Isolation rule: One source per run (`vag_cli_core::source::run_source`) — a run reads either the ODIS project cache OR the VCDS store cache, never both mixed

**Local Diagnostic Data Sources (Read-Only External Inputs Parsed by `vagcan setup`):**
- **VW ODIS-Service Extracted Project** (`crates/data/vag-data-labels/src/odis/`):
  - Detected by presence of `AStringData.data.gz` + `<PoolID>.key`
  - Reads unencrypted Peter Graf PBL B+Tree index files (`*.key`), zlib-compressed object pools (`*.db` via `miniz_oxide`), string pools (`AStringData.data.gz`), and `PRNR-INFO.xml`
  - Refuses write-service object types permanently (`loaders::REFUSED`)
- **Ross-Tech VCDS Installation** (`crates/data/vag-data-labels/src/`):
  - Detected by presence of `UDS_EV/` directory
  - Parses plain `.lbl`, TEA-CBC encrypted `.clb`, and TEA-CBC + zlib + base-14 `.rod` containers (`UDS_EV/*.rod`, `TTTEXT.ROD`, `RD.rod`, `RM.rod`, `RA.rod`, `RG.rod`, `RS.rod`, `RF.rod`, `RX.rod`, `MUX.rod`, `UNIT.ROD`, `TTDOP.rod`, `ReDir.rod`, `chassis.clb`) plus `Codes.dat` / `Code-RUS.dat`
  - Copies raw `.rod` + fault text files flat into `~/.vagcan/rod/` so car commands run without the original VCDS installation directory; caches parsed text/IDs/keys in `~/.vagcan/vcds/` (`names.json`, `odx-ids.json`, `rod-keys.json`, `registry.json`)

**Local Filesystem State (`~/.vagcan/`):**
- `~/.vagcan/config.toml` - User settings, active project, language, watch favourites/charts (`toml_edit`)
- `~/.vagcan/names.csv` - User channel-name glossary
- `~/.vagcan/data/<project_id>/measurements/` - Vehicle-proven `(DID, raw_form, factor, offset)` JSON catalogs per part number (`vag-data-labels::catalog`)
- `~/.vagcan/cars/<VIN>/` - Per-car records: `units.json` (discovered ECUs & identities), `car.json` (vehicle mass/tyre/road-load), `measures/*.json` (acceleration sessions)
- `~/.vagcan/dash/<VIN>/` - `dash.toml`, generated `plan.json` & `plan.rs`, and `editor/` web assets
- Atomic writes via staging temp file + `rename` (`datadir::replace_file`, `replace_through_links`, `copy_file`)

**Embedded On-Chip Flash Storage (ESP32-C3):**
- Partition: 32 KB `config` partition in `crates/dash/vag-dash-fw/partitions.csv` located dynamically at runtime from the ESP-IDF partition table (`esp-bootloader-esp-idf` + `esp-storage`)
- Settings store (`crates/dash/vag-dash-fw/src/store.rs`): Two power-fail-safe 4 KB sectors with generation counter, magic `VDSH`, `postcard` payload, and `CRC_32_ISO_HDLC`
- Crash persistence (`crates/dash/vag-dash-fw/src/health.rs`): Third sector in `config` stores the last panic message/metadata with NOR-flash 1→0 acknowledgement word

**Caching:**
- SQLite caches (`cache.sqlite`) and JSON sidecars (`names.json`, `names-odis.json`, `rod-keys.json`, `channels.json`); no external cache daemon (Redis/Memcached)

## Authentication & Identity

**Auth Provider:**
- Not applicable (local CLI + embedded hardware tool with no user accounts or cloud auth)

**Device & Local Security Boundaries:**
- Local editor CSRF/origin defense: Per-run 128-bit random token (`getrandom`) in URL fragment + strict `Host`/`Origin` validation + `127.0.0.1` loopback binding (`crates/cli/vag-cli-diag/src/dash/edit.rs`)
- BLE link safety: Unpaired/open GATT peripheral (`vagcan-dash`), compensated by strict on-board UDS read-only allowlist (`0x22`, `0x19`, `0x10`, `0x3E`), stationary-car verification, and rate/subscription guards (`vag_uds_client::guard`)
- Vehicle safety: Client-enforced UDS read-only allowlist across all transports; sweeps require a cable adapter and stationary car (`require_stationary`)

## Monitoring & Observability

**Error Tracking:**
- Host: Structured `rustc`-style diagnostics (`error:`, `note:`, `help:`) rendered on stderr via `crates/cli/vag-cli-core/src/report.rs`; no external error-reporting SaaS
- Firmware: Custom `#[panic_handler]` in `crates/dash/vag-dash-fw/src/health.rs` persists panics to flash `config` partition and prints `esp-backtrace` stack frames over USB-Serial-JTAG; `esp-backtrace` retains the CPU exception handler

**Logs & Diagnostics:**
- Host: `-v` (provenance, timings, skipped/unnamed diagnostics) and `-vv` (raw bus requests/responses) printed to stderr while keeping stdout machine-readable
- Bus capture & replay: `vagcan dev sniff --out` writes JSONL captures (`vag-uds-capture`); `vagcan watch --out` writes CSV drive recordings replayable via `vagcan dev recording dash`
- Firmware: Non-blocking `log` `0.4.27` queue logger (`crates/dash/vag-dash-fw/src/usb.rs`, level set at compile time via `ESP_LOG`, default `"warn"`) interleaved safely between USB `FRAME` packets by a single `usb_writer_task`

## CI/CD & Deployment

**Hosting & Distribution:**
- Source hosted on GitHub (`pashokitsme/vagcan`) with Git LFS for vendored VCDS zip archives
- Host CLI installed locally from source via `just install` (`cargo install --force --path crates/cli/vag-cli`)
- Firmware flashed directly to ESP32-C3 over USB via `just fw-flash` (`espflash flash --chip esp32c3 --partition-table partitions.csv`)

**CI Pipeline:**
- GitHub Actions (`.github/workflows/ci.yml`), triggered on push and pull requests to `master`, running on `ubuntu-latest` with `GIT_LFS_SKIP_SMUDGE=1`, `dtolnay/rust-toolchain@stable`, `Swatinem/rust-cache@v2`, and `extractions/setup-just@v2`
- Eight jobs mirroring `just check`:
  1. `fmt` → `just fmt-check`
  2. `clippy` → `just clippy` (installs `libdbus-1-dev pkg-config`)
  3. `test` → `just test` (adds `wasm32-unknown-unknown`, enforces `VAGCAN_DASH_WASM_REQUIRED=1`)
  4. `e2e` → `just e2e` (installs `libdbus-1-dev libudev-dev pkg-config`, runs `trycmd` against `vag-uds-sim`)
  5. `no-std` → `just no-std` (checks `vag-uds-transport`, `vag-uds-client`, `vag-uds-can`, `vag-dash-core` for `riscv32imc-unknown-none-elf`)
  6. `firmware` → `just fw-check` + `just fw-ram` (`VAGCAN_DASH_NO_CAR=1`, `rust-src`, `llvm-tools`, enforces static RAM ceiling and `.stack` floor)
  7. `bench-host` → `just host-check` (`research/dash/host`)
  8. `dead-code` → `just dead-code` (`RUSTFLAGS="--force-warn dead_code" cargo check --workspace`, fails on warnings inside `crates/`)

## Environment Configuration

**Required env vars:**
- None required for ordinary CLI execution (`HOME` used to locate `~/.vagcan`)
- Firmware build requires either `VAGCAN_DASH_VIN` (when 0 or >1 cars exist under `~/.vagcan/dash/`) or `VAGCAN_DASH_NO_CAR=1` (CI/compile-check only)

**Optional runtime/build env vars:**
- `VAGCAN_HOME`, `VAGCAN_PROJECT`, `VAGCAN_SOURCE`, `VAGCAN_DEVICE`, `VAGCAN_COLUMNS`, `VAGCAN_DASH_VIN`, `VAGCAN_DASH_NO_CAR`, `VAGCAN_DASH_WASM_REQUIRED`, `VAGCAN_E2E_BIN`, `VAGCAN_ROD_KEYS`, `ESP_PORT`, `ESP_LOG`, `CARGO_TARGET_DIR`

**Secrets location:**
- None. No API keys, OAuth credentials, or `.env` files exist in the repository or runtime. Proprietary VCDS/ODIS diagnostic files and per-car data live strictly outside the checkout in `~/.vagcan/` (and gitignored `vendor/vcds-*/` locally for developers).

## Webhooks & Callbacks

**Incoming:**
- None (except loopback `POST /save` on `127.0.0.1` while `vagcan dev dash edit` is running)

**Outgoing:**
- None

---

*Integration audit: 2026-12-04*
