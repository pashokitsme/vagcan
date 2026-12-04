---
last_mapped_commit: 05e10a9e914c1b3917c04610cf9898a1de1ec149
last_mapped_at: 2026-12-04
---
<!-- refreshed: 2026-12-04 -->
# Architecture

**Analysis Date:** 2026-12-04

## System Overview

```text
┌───────────────────────────────────────────────────────────────────────────────┐
│                            Entry Points / Products                            │
├─────────────────────────┬──────────────────────────┬──────────────────────────┤
│      `vagcan` CLI       │     `dashcfg` CLI        │    ESP32-C3 Firmware     │
│  `crates/cli/vag-cli`   │ `crates/dash/vag-dash-   │ `crates/dash/vag-dash-   │
│                         │  cfg` (BLE NUS settings) │  fw` (excluded, no_std)  │
└───────────┬─────────────┴────────────┬─────────────┴────────────┬─────────────┘
            │                          │                          │
            ▼                          │                          │
┌──────────────────────────────────────┤                          │
│         CLI Feature Layer            │                          │
├──────────────────┬───────────────────┤                          │
│  `vag-cli-diag`  │ `vag-cli-measure` │                          │
│  (diagnostics,   │ (stopwatch, dep.  │                          │
│  setup, editor)  │  on `core` alone) │                          │
└────────┬─────────┴─────────┬─────────┘                          │
         │                   │                                    │
         ▼                   ▼                                    │
┌──────────────────────────────────────┐                          │
│            `vag-cli-core`            │                          │
│  (`Bus` scheduler shell, `source::   │  (build-dep for plan     │
│   Run`, `project`, `datadir`, TUI)   │   generation via         │
└───────┬───────────────┬──────────────┘   `build.rs`)            │
        │               │                                         │
        ▼               ▼                                         ▼
┌────────────────┐ ┌────────────────────┐ ┌─────────────────────────────────────┐
│   Data Layer   │ │  UDS Protocol &    │ │            Dash Core                │
│                │ │  Transport Layer   │ │                                     │
│ `vag-data-db`  │ │ `vag-uds-client`   │ │ `vag-dash-core` (no_std logic)      │
│ (SQLite cache) │ │ (allowlist,        │ │ `vag-dash-render` (no_std pixels)   │
│       │        │ │  `Planner`,        │ │ `vag-dash-wasm` (WASM renderer)     │
│       ▼        │ │  `Guard`, `remote`)│ │ `vag-dash-ble` (laptop btleplug)    │
│ `vag-data-     │ │ `vag-uds-can`      │ │                                     │
│  labels`       │ │ (ISO-TP, slcan)    │ │                                     │
│ (.rod/.clb/    │ │ `vag-uds-transport`│ │                                     │
│  .lbl, ODIS)   │ │ `vag-uds-capture`  │ │                                     │
│                │ │ `vag-uds-sim`      │ │                                     │
└───────┬────────┘ └─────────┬──────────┘ └──────────────────┬──────────────────┘
        │                    │                               │
        ▼                    ▼                               ▼
┌────────────────┐ ┌────────────────────┐ ┌─────────────────────────────────────┐
│ `~/.vagcan/`   │ │ Physical / Virtual │ │ ESP32-C3 Peripherals                │
│ `data/<proj>/` │ │ CAN Bus            │ │ TWAI CAN · SSD1322 OLED (SPI) ·     │
│ `vcds/`, `rod/`│ │ (slcan USB-CAN,    │ │ BLE NUS (trouble-host) · USB JTAG · │
│ `cars/<VIN>/`  │ │  dash USB/BLE, or  │ │ Flash (`config` + panic partitions) │
│ `dash/<VIN>/`  │ │  PTY virtual car)  │ │                                     │
└────────────────┘ └────────────────────┘ └─────────────────────────────────────┘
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

**Overall:** Hexagonal / Pure-Core-with-Shells architecture spanning two runtimes (host Tokio `std` and embedded ESP32-C3 Embassy `no_std`), organized into three flat domain families (`uds/`, `data/`, `dash/`) plus a four-layer CLI (`cli/`).

**Key Characteristics:**
- **Pure state machines tested on the host, executed on both laptop and MCU:** Scheduling (`vag_uds_client::schedule::Planner`), radio/cable safety guards (`vag_uds_client::guard::Guard`), remote sessions (`vag_uds_client::remote::Session`), USB mode routing (`vag_uds_client::console::Console`), screen/alarm/stalk/stopwatch logic (`vag-dash-render`), and board frame/value/flash/fault-count logic (`vag-dash-core`) take monotonic millisecond timestamps and perform zero I/O. Both the Tokio host and the Embassy ESP32-C3 firmware drive the exact same types.
- **Single-owner bus actor (`Bus` / `can_task`):** Only one task owns the CAN/link hardware at a time. All consumers (live TUI, stopwatch, diagnostics, BLE host, USB host, background fault counter) submit subscriptions or raw exchanges to one `Planner` instance, ensuring at most one UDS exchange is in flight on the wire.
- **Strict single-source isolation (`source::Run`):** An ODIS project (`~/.vagcan/data/<id>/`) and a VCDS installation (`~/.vagcan/vcds/`) are independent diagnostic sources and are never mixed during a run. A compile-and-test guard (`crates/cli/vag-cli-core/tests/source_guard.rs`) enforces that readers accept a `source::Run` rather than opening stores directly.
- **Data-driven, never car-hardcoded:** Scaling formulas, identifier lists, fault text, and unit names live strictly in `~/.vagcan/` (derived from user-supplied ODIS/VCDS installations or proven on-car measurements), never in Rust source. Only ISO 15765-4 legislated powertrain addresses (`01 -> 0x7E0`, `02 -> 0x7E1`) and SAE J1979/ISO 14229 protocol constants are built into code.
- **Read-only by construction + layered active-safety guards:** The UDS allowlist (`0x10`, `0x19`, `0x22`, `0x3E`) is enforced inside `vag-uds-client/src/pdu.rs` on every encoded or forwarded PDU; the board enforces an independent `Guard` over BLE and USB; sweeps enforce stationary checks (`safety::require_stationary`) and runtime silence/regression detection (`anomaly::Monitor`).

## Layers

**Transport & Protocol Layer (`crates/uds/`):**
- Purpose: Provide hardware-agnostic CAN, ISO-TP, UDS, scheduling, guarding, capture/replay, and PTY simulation.
- Location: `crates/uds/` (`vag-uds-transport`, `vag-uds-can`, `vag-uds-client`, `vag-uds-capture`, `vag-uds-sim`).
- Contains: `no_std` core traits and state machines (`RawCanTransport`, `AsyncIsoTpTransport`, `CanBackend`, `UnitLink`, `IsoTpCan`, `Planner`, `Guard`, `Session`, `Console`, `check_read_only`), plus `std` slcan serial/board drivers and PTY virtual car.
- Depends on: `vag-uds-transport` depends on nothing internal; `vag-uds-can`, `vag-uds-client`, and `vag-uds-capture` depend on `vag-uds-transport`; `vag-uds-sim` depends on `vag-uds-can`/`vag-uds-client`/`vag-uds-transport`. Single cross-family edge: `vag-uds-client` optionally depends on `vag-data-labels` under feature `std` for `crates/uds/vag-uds-client/src/read.rs` only.
- Used by: `vag-cli-core`, `vag-cli-diag`, `vag-cli-measure`, `vag-cli`, `vag-dash-fw`, `vag-dash-ble`, and `research/dash/host`.

**Diagnostic Data Layer (`crates/data/`):**
- Purpose: Parse third-party VW ODIS and Ross-Tech VCDS files and cache normalized metadata in SQLite.
- Location: `crates/data/` (`vag-data-labels`, `vag-data-db`).
- Contains: Pure-Rust decryptors/parsers (`.lbl`, `.clb`, `.rod`, `TTTEXT`, `RD.rod`, `RM.rod`/`RA.rod`/`RF.rod`, `Codes.dat`, ODIS binary pools/compu/DTC loaders) and `rusqlite` schema/queries.
- Depends on: `vag-data-labels` depends on nothing internal; `vag-data-db` depends on `vag-data-labels`.
- Used by: `vag-cli-core`, `vag-cli-diag`, `vag-cli-measure`, `vag-cli`, and `vag-uds-client` (`std` feature only).

**Dash Rendering, Logic & Device Layer (`crates/dash/`):**
- Purpose: Implement the OLED dash renderer, board decision state machines, WebAssembly preview, BLE transport, BLE configurator, and ESP32-C3 firmware.
- Location: `crates/dash/` (`vag-dash-render`, `vag-dash-core`, `vag-dash-wasm`, `vag-dash-ble`, `vag-dash-cfg`, `vag-dash-fw`).
- Contains: `no_std` pixel drawing and state machines (`vag-dash-render`, `vag-dash-core`), WASM binding (`vag-dash-wasm`), laptop `btleplug` NUS pipe (`vag-dash-ble`), `dashcfg` binary, and Embassy firmware (`vag-dash-fw`).
- Depends on: `vag-dash-render` depends on nothing internal; `vag-dash-core` and `vag-dash-wasm` depend on `vag-dash-render`; `vag-dash-ble` depends on `vag-uds-transport`; `vag-dash-cfg` depends on `vag-dash-ble`; `vag-dash-fw` links `vag-dash-core`, `vag-dash-render`, and `no_std` `vag-uds-{transport,can,client}`, and uses `vag-cli-core` strictly as a host `[build-dependencies]` plan compiler.
- Used by: `vag-cli-core` (`vag-dash-ble`, `vag-dash-render`), `vag-cli-diag` (`vag-dash-core`, `vag-dash-render`, plus `vag-dash-wasm` via `build.rs`), and `research/dash/host`.

**CLI Substrate & Feature Layer (`crates/cli/`):**
- Purpose: Enforce strict separation between shared runtime plumbing, diagnostics, stopwatch, and CLI dispatch.
- Location: `crates/cli/` (`vag-cli-core`, `vag-cli-diag`, `vag-cli-measure`, `vag-cli`).
- Contains:
  - `vag-cli-core`: `Bus` task/handles, `source::Run`, `project::Stores`, `datadir`, `extracted`, `registry`, `dash` plan builder, `device` resolution, `report`, `ui`, `interrupt`, `verbosity`.
  - `vag-cli-diag`: Diagnostic commands, `setup` importers, browser dash editor, dash recording replay, `safety`/`anomaly` sweep guards, `vcds` workshop tools.
  - `vag-cli-measure`: Acceleration stopwatch (`args`, `carfile`, `channels`, `coastdown`, `derive`, `power`, `session`, `ui`, `view`).
  - `vag-cli`: Clap definitions (`Cli`, `Command`, `Dev`), scoped global flags, `overview` (bare `vagcan`), and `dispatch`.
- Depends on: `vag-cli-diag` → `vag-cli-core`; `vag-cli-measure` → `vag-cli-core` (never `vag-cli-diag`); `vag-cli` → `vag-cli-core` + `vag-cli-diag` + optional `vag-cli-measure`.
- Used by: End users via `vagcan`; `vag-dash-fw/build.rs` uses `vag-cli-core` at compile time.

## Data Flow

### Primary Request Path (Laptop CLI → Car via Local Cable or Dash Board)

1. `vagcan` parses CLI flags, configures process verbosity (`verbosity::set`), project (`project::select`), and source (`source::select`), and installs the dedicated OS-thread SIGINT handler (`crates/cli/vag-cli/src/main.rs:692-732`).
2. `dispatch` validates that any explicitly requested source (`--source`, `VAGCAN_SOURCE`, or `config.toml`) is installed (`vag_cli_core::source::check`) before probing hardware (`crates/cli/vag-cli/src/main.rs:797-801`).
3. The command opens its data view (`source::run` / `extracted::open`), ensuring unit numbering is installed into `vag_uds_client::address` for the run's single source (`crates/cli/vag-cli-core/src/unit_names.rs`), and resolves the link target via `vag_cli_core::device`:
   - Plain slcan adapter (USB serial or `vag-uds-sim` PTY) or `--slcan` on the dash USB cable → `Bus::start` spawns a blocking-pool thread running `bus::task::run` (`crates/cli/vag-cli-core/src/bus/task.rs:71`), which owns the `UnitLink` and drives `vag_uds_client::schedule::Planner`.
   - Dash board over USB (detected via framed `Hello` probe before any slcan byte) or BLE NUS (`vag-dash-ble`) → `Bus::start_remote` spawns `bus::remote` (`crates/cli/vag-cli-core/src/bus/remote.rs`), which tunnels `vag_uds_transport::link::Message` frames (`Subscribe`, `Unsubscribe`, `Request`) to the board's own planner and `Guard`.
4. Consumers call `Bus::subscribe`, `Bus::read_once`, or `Bus::exchange` (or wrap `Bus` in `BusChannel` to satisfy `UnitLink` for `AsyncUdsClient`).
5. On a local cable, `Planner::due` batches due `0x22` identifiers for one unit (up to 8 per request, falling back to single-DID reads on NRC `0x13`/`0x14` or unsplittable replies), verifies `pdu::check_read_only`, and sends one ISO-TP PDU at a time via `IsoTpCan` over `SlcanBackend`. Late/mismatched replies are discarded via `vag_uds_client::schedule::answers`; `0x7F xx 0x78` extends waits up to `PENDING_WAIT` (`5 s`, max `30` pendings).
6. Raw bytes return stamped with monotonic `At { ms, secs }`, are decoded against proven rows (`~/.vagcan/data/<proj>/measurements/`) first and then the run's single source (`cache.sqlite` + source-specific names), and render to stdout (data) while provenance/progress/errors go to stderr.
7. Before Tokio drops its runtime, `vag_cli_core::bus::closed` joins all bus blocking-pool tasks cleanly (`crates/cli/vag-cli/src/main.rs:672`).

### Secondary Flow: Firmware Plan Compilation & On-Board Execution

1. `vagcan dev dash build <VIN>` or `vagcan dev dash edit <VIN>` (or `crates/dash/vag-dash-fw/build.rs:54` during `cargo build` of `vag-dash-fw`) invokes `vag_cli_core::dash::build_for_car`.
2. The builder reads `~/.vagcan/dash/<VIN>/dash.toml`, `~/.vagcan/cars/<VIN>/units.json`, and the single run source (`VAGCAN_SOURCE` or `config.toml`), resolves every channel's CAN ID, DID, bit layout, linear/enum scaling, and alarms, computes `PLAN_ID` (hash of generated code), and writes `plan.json` + `plan.rs` under `~/.vagcan/dash/<VIN>/`. `build.rs` copies `plan.rs` into `OUT_DIR` for `include!` inside `crates/dash/vag-dash-fw/src/plan.rs`.
3. On ESP32-C3 boot (`crates/dash/vag-dash-fw/src/bin/dash.rs`), Embassy tasks coordinate via static `Signal`/`Channel`/`Mutex` primitives:
   - `can_task` owns the TWAI peripheral (`TwaiBackend` + `IsoTpCan` + `FilterFollower`) and one `Planner`. It verifies each planned unit's `F187` part number via `vag_dash_core::unit_check::UnitCheck`, polls visible/alarm/stalk/stopwatch channels, runs the one-time background fault-count walk (`vag_dash_core::faults`), and serves BLE (`Guard::new`) and USB (`Guard::cable`) `vag_uds_client::remote::Session` requests.
   - Receiving an slcan line on USB while idle switches `MODE` to adapter mode, handing TWAI pins to `vag_dash_fw::slcan` while suspending planner transmissions.
   - Input tasks (GPIO buttons, cruise stalk via `vag_dash_render::stalk`, USB `BTN` from `dashsim`) enqueue `Command`s into `vag_dash_core::input::CommandQueue`; `control_task` applies them to `Screen::command` and triggers debounced flash saves (`vag_dash_core::saving::Saving`).
   - `panel_task` reads `VALUES`, composes a `Frame` via `vag_dash_core::frames`, renders 1-bit pixels into `Framebuffer` via `vag_dash_render::draw_page`, pushes dirty rows to `Ssd1322` over SPI, and mirrors `FRAME` lines to `usb_writer_task`.

### Secondary Flow: `vagcan setup` Data Ingestion

1. `crates/cli/vag-cli-diag/src/setup/mod.rs` inspects the input folder without opening files: `UDS_EV/` selects the VCDS branch; `AStringData.data.gz` + `*.key` selects the ODIS branch.
2. **ODIS branch:** Fans out per-variant parsing over `rayon` (`vag-data-labels::odis`), writes `fault`, `reading`, `reading_level`, `registry_row` (freeze-frame muxes), `unit_name`, and `adaptation_channel` rows into `~/.vagcan/data/<project>/cache.sqlite` keyed by a `source` row, and merges text pools into `names-odis.json`.
3. **VCDS branch (5 steps):** Copies raw `.rod`/fault text into `~/.vagcan/rod/`; parses `.lbl`/`.clb` into `~/.vagcan/vcds/cache.sqlite`; decodes `TTTEXT.ROD` into `names.json` + `odx-ids.json`; caches `RD.rod`/`MUX.rod` keys in `rod-keys.json` (deriving keys from file stems via `name_product` with rayon fallback); resolves `RM.rod`/`RA.rod`/`RF.rod`/`RG.rod`/`RS.rod`/`RX.rod` for every car's recorded `units.json` into `~/.vagcan/vcds/cache.sqlite` and tracks per-unit outcomes in `registry.json`.

**State Management:**
- **Host persistent state:** Strictly outside the repository under `~/.vagcan/` (overridable via absolute `VAGCAN_HOME`; automatically redirected to a per-PID temp dir in `test-root` test builds). Schema defined in `crates/cli/vag-cli-core/src/datadir.rs:23-61`.
- **Host in-memory runtime state:** Single-owner Tokio `Bus` task holding `Planner`, plus process-scoped configuration statics (listed under Architectural Constraints).
- **Board persistent state:** Two custom ESP32-C3 flash partitions defined in `crates/dash/vag-dash-fw/partitions.csv`: `config` (CRC-checked `postcard` settings + stopwatch run record keyed by `PLAN_ID`) and panic storage (`crates/dash/vag-dash-fw/src/health.rs`).
- **Board runtime state:** Static Embassy sync primitives (`VALUES`, `PANEL_PICTURE`, `MODE`, `FAULTS`, `BUS_RATE`, `INBOX`/`OUTBOX`, `USB_OUT`) in `crates/dash/vag-dash-fw/src/bin/dash.rs`.

## Key Abstractions

**`AsyncIsoTpTransport` & `UnitLink`:**
- Purpose: Decouple UDS protocol clients and the scheduler from underlying CAN hardware, serial slcan adapters, captures, mocks, and remote board pipes.
- Examples: `crates/uds/vag-uds-transport/src/traits.rs`, `crates/uds/vag-uds-can/src/link.rs`, `crates/cli/vag-cli-core/src/bus/channel.rs`.
- Pattern: Async trait seams using `MaybeSend` so host builds require `Send` while `no_std` Embassy single-core builds do not.

**`Planner` (Clockless Bus Scheduler):**
- Purpose: Own all polling cadence, multi-DID `0x22` batching, single-only fallback learning, priority classes (`Timing`, `Foreground`, `Background`, `Remote`), starvation bounds, and silent/busy unit backoff.
- Examples: `crates/uds/vag-uds-client/src/schedule/planner.rs`, `crates/uds/vag-uds-client/src/schedule/split.rs`.
- Pattern: Pure sans-I/O state machine (`due(now_ms) -> Next`, `answered(token, answer, now_ms) -> Vec<Delivery>`) driven identically by Tokio (`crates/cli/vag-cli-core/src/bus/task.rs`) and Embassy (`crates/dash/vag-dash-fw/src/bin/dash.rs`).

**`Guard` & `Session` (Board Untrusted-Host Enforcement):**
- Purpose: Enforce read-only allowlist, session restrictions (`10 02` denied; non-default sessions require verified 0 km/h road speed), rate caps, anti-sweep walk detection, and subscription/memory bounds on the board itself.
- Examples: `crates/uds/vag-uds-client/src/guard.rs`, `crates/uds/vag-uds-client/src/remote.rs`.
- Pattern: Profiled sans-I/O policy object (`Guard::new()` for BLE radio with persistent memory across disconnects; `Guard::cable()` for USB cable).

**`source::Run` & `Extracted`:**
- Purpose: Enforce the single-source-per-run invariant across all diagnostic readers, dash builders, and editors.
- Examples: `crates/cli/vag-cli-core/src/source.rs`, `crates/cli/vag-cli-core/src/extracted.rs`, `crates/cli/vag-cli-core/src/project.rs`.
- Pattern: Capability token — `Run` exposes only one store path and source kind, preventing cross-source fallback.

**`Frame` / `Screen` / `draw_page`:**
- Purpose: Share identical 256×64 panel layout, alarm takeover, page navigation, and pixel rendering across the ESP32-C3 OLED, `vagcan dev recording dash` terminal replay, `dashsim` preview, and `vagcan dev dash edit` browser WASM preview.
- Examples: `crates/dash/vag-dash-render/src/frame.rs`, `crates/dash/vag-dash-render/src/screen.rs`, `crates/dash/vag-dash-render/src/render.rs`, `crates/dash/vag-dash-wasm/src/lib.rs`, `crates/cli/vag-cli-diag/src/dashreplay/engine.rs`.
- Pattern: Target-agnostic `embedded-graphics` `DrawTarget<Color = BinaryColor>` rendering over a value-object `Frame`.

## Entry Points

**`vagcan` CLI binary:**
- Location: `crates/cli/vag-cli/src/main.rs:662` (`async fn main() -> ExitCode`)
- Triggers: Direct shell invocation (`vagcan <subcommand>` or bare `vagcan` for environment overview).
- Responsibilities: Parse args, set global verbosity/project/source, install SIGINT thread, check requested source availability, dispatch to `vag-cli-diag` or `vag-cli-measure`, offer one-time `setup` rescue on `NoLabelData`, wait for `bus::closed`, and render errors via `report`.

**`dashcfg` CLI binary:**
- Location: `crates/dash/vag-dash-cfg/src/main.rs`
- Triggers: Direct shell invocation (`dashcfg [board-name]`, must run from a Bluetooth-entitled terminal on macOS).
- Responsibilities: Scan for `vagcan-dash` via `vag-dash-ble`, connect to NUS, parse pushed `state ...` lines, and forward interactive settings commands (`set brightness`, `set page`, `save`, `load`, `defaults`, `erase`).

**`dash` ESP32-C3 firmware binary:**
- Location: `crates/dash/vag-dash-fw/src/bin/dash.rs` (`#[esp_hal_embassy::main]`)
- Triggers: ESP32-C3 power-on / reset.
- Responsibilities: Initialize clocks, heap, flash panic/config storage, TWAI CAN, SPI SSD1322 OLED, optional BLE stack (`ble` feature), USB Serial/JTAG, and spawn `can_task`, `panel_task`, `control_task`, `usb_writer_task`, USB console reader, and BLE server tasks.

**Auxiliary firmware binaries:**
- Location: `crates/dash/vag-dash-fw/src/bin/{slcan,rxwatch,oledtest,cantest,cantx,rxprobe}.rs`
- Triggers: Flashed via `just fw-flash <bin>` (`cantest`, `cantx`, `rxprobe` gated behind `--features bench` because they transmit unprompted).
- Responsibilities: Standalone LAWICEL slcan adapter (`slcan`), listen-only bus frame counter (`rxwatch`), OLED hardware bring-up test pattern (`oledtest`), and bench-only CAN transmitters.

**Bench host binaries (non-workspace):**
- Location: `research/dash/host/src/bin/{dashsim,bleecho,bleadv,bleuds,benchecu}.rs`
- Triggers: `just dashsim` or `just host <bin> ...`.
- Responsibilities: Terminal mirror + virtual buttons for USB-connected dash (`dashsim`), BLE diagnostics (`bleecho`, `bleadv`, `bleuds`), and CANable bench ECU responder (`benchecu`, refuses without `--bench` or on car traffic).

**Browser layout editor HTTP server:**
- Location: `crates/cli/vag-cli-diag/src/dash/edit.rs:74` (`pub async fn run(vin: &str)`)
- Triggers: `vagcan dev dash edit <VIN>`.
- Responsibilities: Serve embedded `editor.html`, embedded `dash.wasm` (compiled from `crates/dash/vag-dash-wasm`), `channels.json`, and `layout.json` on `127.0.0.1`; validate and atomically save `dash.toml` + `plan.json` + `plan.rs` on authenticated `POST /save`.

## Architectural Constraints

- **Threading & async runtimes:**
  - Host (`vagcan`): Multi-threaded Tokio runtime (`#[tokio::main]`). Each local `Bus` task runs on Tokio's blocking pool via `Handle::block_on` (`crates/cli/vag-cli-core/src/bus/mod.rs:28-34`) because generic `async fn` trait futures on `UnitLink` cannot be proven `Send` for `tokio::spawn`.
  - Host SIGINT: Runs on a dedicated OS thread with its own single-thread Tokio runtime (`crates/cli/vag-cli-core/src/interrupt.rs:14-31`) so blocking CPU/I/O operations (SQLite builds, rayon pools, prompts) never prevent Ctrl-C termination; process exits via `std::process::exit(130)` after a 300 ms link-close grace period.
  - Host CPU parallelism: `rayon` work-stealing pool used exclusively for `.rod` key searches, per-unit registry reads, and ODIS variant ingestion (`crates/data/vag-data-labels`, `crates/cli/vag-cli-core/src/registry.rs`, `crates/cli/vag-cli-diag/src/setup/`).
  - Host OS dialog: `rfd` folder picker in `setup` runs on the main thread (never spawned) for macOS AppKit safety (`crates/cli/vag-cli/src/main.rs:803-804`).
  - Firmware (`vag-dash-fw`): Single-core RISC-V (`riscv32imc-unknown-none-elf`) cooperative Embassy executor (`embassy-executor` with 20 KB task arena); static RAM is strictly budgeted and gated in CI by `crates/dash/vag-dash-fw/ram-budget.sh` (`just fw-ram`).
- **Global state:**
  - Host process singletons:
    - `vag_cli_core::project::SELECTED: OnceLock<String>` (`crates/cli/vag-cli-core/src/project.rs:69`)
    - `vag_cli_core::source::SELECTED: OnceLock<Source>` (`crates/cli/vag-cli-core/src/source.rs:134`)
    - `vag_cli_core::verbosity::{LEVEL, HELD, SINK, STDOUT_GONE, DATA_ON_STDERR, KEPT, ONE_CAPTURE}` (`crates/cli/vag-cli-core/src/verbosity.rs:46-319`)
    - `vag_cli_core::interrupt::{REQUESTED, ENDING, POLICY, INSTALLING, GONE}` (`crates/cli/vag-cli-core/src/interrupt.rs:71-85`)
    - `vag_cli_core::bus::TASKS: Mutex<Vec<JoinHandle<()>>>` (`crates/cli/vag-cli-core/src/bus/mod.rs:231`)
    - `vag_cli_core::registry::READING: AtomicBool` (`crates/cli/vag-cli-core/src/registry.rs:1287`)
    - `vag_cli_core::datadir::test_root::ROOT: OnceLock<PathBuf>` (`crates/cli/vag-cli-core/src/datadir.rs:155`, test builds only)
    - `vag_uds_client::address::INSTALLED: RwLock<Vec<UnitNumber>>` (`crates/uds/vag-uds-client/src/address.rs:139`, `std` feature only)
  - Firmware static channels/mutexes: All inter-task state in `crates/dash/vag-dash-fw/src/bin/dash.rs` (`VALUES`, `PANEL_PICTURE`, `MODE`, `FAULTS`, `BUS_RATE`, `INBOX`, `OUTBOX`, `USB_OUT`, `SLCAN_IN`, etc.), `crates/dash/vag-dash-fw/src/usb.rs` (`LINES`), and `crates/dash/vag-dash-fw/src/health.rs` (`PANIC_BASE`, `PANICKING`).
- **Circular imports:** None. Cargo enforces a strict DAG across all 16 workspace crates and excluded crates; `vag-cli-measure` has no dependency on `vag-cli-diag`, and `vag-uds-client` drops its sole cross-family edge (`vag-data-labels`) when compiled `no_std`.
- **`no_std` boundary & excluded crates:** `vag-uds-transport`, `vag-uds-can`, `vag-uds-client`, `vag-dash-render`, and `vag-dash-core` must compile with `--no-default-features --target riscv32imc-unknown-none-elf` (`just no-std`). `crates/dash/vag-dash-fw` and `research/dash/host` are excluded from the root workspace and carry empty `[workspace]` tables so Cargo builds work inside git worktrees; both must be built from their own directories.
- **Test-build data isolation:** Dev-dependencies enable `vag-cli-core/test-root`, which redirects `datadir::vagcan_dir()` to a temporary per-PID directory so tests never mutate `~/.vagcan/`.

## Anti-Patterns

### Mixing ODIS and VCDS Data in One Run

**What happens:** Calling `project::vcds()`, `project::current()`, `cache_of()`, or `open_from()` directly from a command or reader to fill missing fields from the other diagnostic source.
**Why it's wrong:** Violates source independence — a user running with `--source odis` or `--source vcds` gets silently blended scalings, fault text, or unit names from the other store.
**Do this instead:** Accept a `vag_cli_core::source::Run` (from `source::run()`) or open channels via `vag_cli_core::extracted::open`. This rule is enforced automatically by `crates/cli/vag-cli-core/tests/source_guard.rs` (`no_reader_picks_a_store_past_the_runs_one_source` and `no_reader_opens_a_store_by_itself`).

### Bypassing `Bus` or Emitting Unallowlisted / Unguarded UDS Requests

**What happens:** Opening a serial adapter directly from a command (other than `dev sniff`), sending a write/clear/control service, or sweeping identifiers without road-speed and anomaly checks.
**Why it's wrong:** Competing tasks corrupt ISO-TP framing; write services violate the read-only guarantee; sweeping a moving car or continuing after a unit goes silent can destabilize driver-assistance ECUs.
**Do this instead:** Route all car communication through `vag_cli_core::bus::Bus` (`crates/cli/vag-cli-core/src/bus/mod.rs`), rely on `vag_uds_client::pdu::check_read_only` (`0x10`, `0x19`, `0x22`, `0x3E`), and guard any multi-identifier read with `vag_cli_diag::safety::require_stationary`, `vag_cli_diag::anomaly::Monitor`, and cable-only enforcement (`device::NotThroughTheBoard`).

### Hardcoding Car-Specific Data or Relative Checkout Paths

**What happens:** Embedding vehicle-specific CAN IDs (outside ISO `0x7E0`/`0x7E1`), DIDs, scalings, part numbers, or relative paths like `catalogs/...` in Rust code.
**Why it's wrong:** Produces silent nonsense on other VAG platforms and breaks completely when `vagcan` runs outside the git checkout after `cargo install`.
**Do this instead:** Resolve all vehicle data from `~/.vagcan/` via `vag_cli_core::datadir` and `vag_cli_core::extracted` using the car's reported `F187`/`F19E`/`F1A2`.

### Letting `vag-cli-measure` Depend on `vag-cli-diag` or Putting Board Logic Only in `vag-dash-fw`

**What happens:** Moving shared logic into `vag-cli-diag` instead of `vag-cli-core`, or writing stateful display/bus/flash logic directly inside `crates/dash/vag-dash-fw/src/bin/dash.rs`.
**Why it's wrong:** Breaks the optional `measure` feature boundary (`--no-default-features` on `vag-cli`), and leaves firmware logic unreachable by `cargo test --workspace` on the host.
**Do this instead:** Put shared CLI infrastructure in `crates/cli/vag-cli-core/src/` and pure `no_std` board state machines in `crates/dash/vag-dash-core/src/` or `crates/dash/vag-dash-render/src/`.

### Hardcoding Output Separators or Running `dead_code` with `--all-targets`

**What happens:** Embedding literal `·` / `•` glyphs in CLI formatting code, or checking dead code with `--all-targets`.
**Why it's wrong:** Literal glyphs drift across commands (caught by `crates/cli/vag-cli-core/tests/source_guard.rs:159`, `no_literal_glyphs`); `--all-targets` builds binaries as test harnesses where `fn main` appears unreachable and produces ~140 false positives.
**Do this instead:** Use `vag_cli_core::marks::{SEP, DOT, facts}` for output formatting and run `just dead-code` (`RUSTFLAGS="--force-warn dead_code" cargo check --workspace`).

## Error Handling

**Strategy:** Typed library errors (`thiserror` with `no_std` support in `uds/` crates, custom `Error` enum in `vag-data-db`), bridged into `anyhow::Error` at the CLI boundary with structured, cargo-style diagnostic hints (`Hinted` wrapper via `Advice::note` / `Advice::help`).

**Patterns:**
- **Structured CLI diagnostics (`crates/cli/vag-cli-core/src/report.rs`):** Errors render as `error:` → `caused by:` (deduplicated at level 0, full chain at `-v`) → blank line → `note:` and `help:` lines. Typed errors wrapped inside `Hinted` are matched via `report::find::<T>(&err)` rather than raw `downcast_ref`.
- **Typed rescue flow (`crates/cli/vag-cli/src/main.rs:750-769`):** Missing label data raises `vag_cli_core::missing::NoLabelData`; `dispatch_or_offer` intercepts it centrally via `rescue::worth_offering`, prompts once to run `setup`, and replays the cloned `Command` on confirmation.
- **Graceful pipe and signal exits (`crates/cli/vag-cli/src/main.rs:673-684`):** Broken stdout pipes (`verbosity::is_broken_pipe`) exit `0`; SIGINT (`interrupt::is_interrupted`) exits `130`.
- **Firmware panic persistence (`crates/dash/vag-dash-fw/src/health.rs`):** Custom `#[panic_handler]` writes the panic location/message into a dedicated flash partition before halting, while retaining `esp-backtrace` for hardware exceptions and serial backtraces.

## Cross-Cutting Concerns

**Logging & Output Separation:**
- **Host:** Strict stdout/stderr separation enforced by `crates/cli/vag-cli-core/src/verbosity.rs` (`out!` for data on stdout; `say!`, `note!` at `-v`, `wire!` at `-vv` on stderr). All stderr writes serialize through `vag_cli_core::progress`'s terminal lock so spinners and log lines never interleave.
- **Firmware:** Single `usb_writer_task` owns USB Serial/JTAG TX (`crates/dash/vag-dash-fw/src/usb.rs` + `dash.rs`), serializing `log` lines, `FRAME` lines, and framed UDS link packets so logs never corrupt binary frames.

**Validation:**
- CLI argument syntax and unit identifiers are validated before resolving or opening any hardware device (`crates/cli/vag-cli/src/main.rs:1675`, tested by `arguments_are_checked_before_the_device_is_resolved`).
- Project names and VIN directory names are sanitized to single path components (`project::folder_name`, `datadir::car_folder`) to prevent path traversal.
- Browser editor (`crates/cli/vag-cli-diag/src/dash/edit.rs` & `save.rs`) validates `Host`, `Origin`, 128-bit fragment-passed CSRF token (`/#t=<token>`), 1 MiB body limit, strict JSON schema (`deny_unknown_fields`), FNV-1a file fingerprint concurrency check, and full `dash::resolve` dry-run before atomic file replacement.

**Authentication & Safety:**
- No user accounts or remote auth; local security boundaries are:
  - **BLE radio (unauthenticated, always advertising):** Enforced by `vag_uds_client::guard::Guard::new()` on the ESP32-C3 (read-only allowlist, no `10 02`, verified `0 km/h` before non-default sessions, rate window cap, anti-sweep walk lock persisting across reconnects, bounded memory).
  - **USB cable to dash:** Enforced by `Guard::cable()` (allowlist, no `10 02`, road-speed gate, bounded memory, no rate/sweep throttle).
  - **Local HTTP editor (`127.0.0.1`):** Protected against cross-origin and local-process writes via `Host`/`Origin` checks, `OPTIONS` refusal, CSP, and URL-fragment bearer token.

---

*Architecture analysis: 2026-12-04*
