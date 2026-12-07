---
last_mapped_commit: 05e10a9e914c1b3917c04610cf9898a1de1ec149
last_mapped_at: 2026-12-04
---
# Codebase Structure

**Analysis Date:** 2026-12-04

## Directory Layout

```text
vcds/
├── Cargo.toml                         # Root workspace manifest (16 member crates, 4 excluded)
├── Cargo.lock                         # Locked workspace dependencies (gitignored)
├── justfile                           # Canonical build, flash, bench, and CI check recipes
├── rustfmt.toml                       # Formatting rules (hard tabs, tab_spaces=2, max_width=150)
├── setup.sh                           # Environment bootstrap helper
├── README.md                          # User-facing features, roadmap, hardware, install, usage
├── ARCHITECTURE.md                    # Design rationale and historical decisions
├── AGENTS.md / CLAUDE.md              # Project engineering, safety, and workflow rules
├── crates/                            # All shipped Rust crates (3 families + 4-layer CLI)
│   ├── uds/                           # Talking to a car: CAN, ISO-TP, UDS, capture, virtual car
│   │   ├── vag-uds-transport/         # Transport traits, framed link codec, test mocks (no_std)
│   │   ├── vag-uds-can/               # ISO-TP, CanBackend/UnitLink, slcan driver, sniffer (no_std core)
│   │   ├── vag-uds-client/            # UDS client, allowlist, Planner, Guard, DTC/gateway (no_std core)
│   │   ├── vag-uds-capture/           # JSONL capture/replay transport wrapper
│   │   └── vag-uds-sim/               # Virtual car over Unix PTY speaking slcan
│   ├── data/                          # Diagnostic file parsers and SQLite cache
│   │   ├── vag-data-labels/           # Pure-Rust .lbl/.clb/.rod/TTTEXT/Codes.dat/ODIS/OBD parsers
│   │   └── vag-data-db/               # Sole rusqlite owner: cache.sqlite schema and queries
│   ├── dash/                          # OLED dash device: shared core, WASM, BLE, CLI, firmware
│   │   ├── vag-dash-render/           # 256×64 embedded-graphics renderer + screen/alarm/stalk/stopwatch (no_std)
│   │   ├── vag-dash-core/             # Pure board logic: values, frames, framebuffer, SSD1322, flash, faults (no_std)
│   │   ├── vag-dash-wasm/             # cdylib WASM wrapper around vag-dash-render for browser editor
│   │   ├── vag-dash-ble/              # Laptop btleplug BLE scanner + NUS pipe
│   │   ├── vag-dash-cfg/              # Binary `dashcfg`: BLE dash settings CLI
│   │   └── vag-dash-fw/               # EXCLUDED: ESP32-C3 Embassy firmware (`dash`, `slcan`, bench bins)
│   └── cli/                           # Product CLI in 4 strict layers
│       ├── vag-cli-core/              # Shared substrate: Bus, source::Run, project, datadir, dash builder, UI
│       ├── vag-cli-diag/              # Diagnostic commands, setup, browser editor, dash replay, sweep guards
│       ├── vag-cli-measure/           # Acceleration stopwatch library (depends on vag-cli-core alone)
│       └── vag-cli/                   # Binary `vagcan`: clap command tree, overview, dispatcher, e2e harness
├── tests/
│   └── e2e/                           # Trycmd literate e2e suites against vag-uds-sim virtual cars
│       ├── demo/                      # Normal ODIS car + commands, streams, workshop, sim
│       ├── flaky/                     # Misbehaving / silent ECU anomaly halts
│       ├── moving/                    # Moving-car sweep refusals
│       ├── two-sources/               # ODIS + VCDS isolation and `--source` switching
│       └── vcds-only/                 # VCDS-only operation without any ODIS project
├── docs/                              # User reference documentation
│   ├── dash/dash-toml.md              # `dash.toml` configuration reference
│   ├── odis-project-mapping.md        # VW ODIS project ID -> vehicle coverage table
│   └── virtual-car.md                 # `vag-uds-sim` TOML profile format reference
├── todo/                              # Active roadmap and open task files by subsystem
│   ├── README.md                      # Detailed status and roadmap backing README.md
│   ├── dash/                          # Open dash firmware/hardware tasks
│   ├── label-lookup/                  # Open VCDS follow-ups
│   └── measure/                       # Open stopwatch tasks
├── research/                          # Active RE notes, non-shipped bench tools, probes, captures
│   ├── dash/                          # Hardware bring-up, `bench.sh`, alarm notes
│   │   ├── host/                      # EXCLUDED crate `vag-dash-host`: dashsim, ble*, benchecu
│   │   ├── probes/                    # EXCLUDED ESP32-C3 bring-up probes (wifi-*, ble-scan)
│   │   └── layout-editor/             # Historical layout editor notes
│   ├── odis-dtc/                      # ODIS DTC/freeze-frame RE notes + EXCLUDED `dump` crate
│   ├── vcds-registry/                 # RM.rod registry RE notes and scripts (`scratch/` gitignored)
│   ├── new-cars/                      # Investigation of newer VAG platform blockers
│   ├── measure/roles-sweep/           # Manual ODIS role-coverage sweep tooling
│   ├── tuning/                        # Stage-1 FRF notes and read-only `frfscope/`
│   ├── tools/                         # Dev helper scripts (`orphans.py`, `sigint.py`, `skill-commands.py`)
│   ├── captures/                      # Selected CSV/text captures (`.pcapng` gitignored)
│   ├── dumps/                         # Local vehicle/VCDS dumps (gitignored)
│   ├── logs/                          # Local VCDS/drive logs (gitignored)
│   └── vcds-data/                     # Local symlinks to proprietary VCDS installs (gitignored)
├── .archive/                          # Retired research, superseded specs, finished tasks (read-only evidence)
│   ├── README.md                      # Index of archived findings and negative results
│   ├── research/                      # Shipped RE (`labels/`, `car/`, `clb-crack/`) + dead HEX-clone notes
│   ├── specs/                         # Superseded design specs
│   └── tasks/                         # Finished task files (`done/`) and `roadmap-history.md`
├── .github/workflows/ci.yml           # CI pipeline calling `just <recipe>` exclusively
├── .agents/skills/                    # Tracked project agent skills (`cleanup`, `use-vagcan`)
├── .claude/                           # Tracked `settings.json` (auto-rustfmt hook) and `skills/`
├── .planning/codebase/                # Codebase architecture and structure maps
└── vendor/                            # LFS-tracked VCDS archives (`*.zip`); unpacked `vcds-*/` gitignored
```

## Directory Purposes

**`crates/uds/`:**
- Purpose: Everything required to communicate over CAN/ISO-TP/UDS, schedule and guard exchanges, capture/replay bus traffic, and simulate VAG control units.
- Contains: Five workspace crates (`vag-uds-transport`, `vag-uds-can`, `vag-uds-client`, `vag-uds-capture`, `vag-uds-sim`), with `no_std` support in the three core crates (`transport`, `can`, `client`).
- Key files: `crates/uds/vag-uds-transport/src/traits.rs`, `crates/uds/vag-uds-can/src/isotp.rs`, `crates/uds/vag-uds-can/src/slcan.rs`, `crates/uds/vag-uds-client/src/pdu.rs`, `crates/uds/vag-uds-client/src/schedule/planner.rs`, `crates/uds/vag-uds-client/src/guard.rs`, `crates/uds/vag-uds-sim/src/lib.rs`.

**`crates/data/`:**
- Purpose: Decode proprietary VW ODIS and Ross-Tech VCDS diagnostic files into typed Rust records and cache them in SQLite.
- Contains: `vag-data-labels` (pure-Rust parsers, TEA/zlib/Fisher-Yates decryptors, ODIS loaders, catalog schema) and `vag-data-db` (SQLite schema, migrations, and query API).
- Key files: `crates/data/vag-data-labels/src/rod/mod.rs`, `crates/data/vag-data-labels/src/registry.rs`, `crates/data/vag-data-labels/src/odis/mod.rs`, `crates/data/vag-data-labels/src/catalog.rs`, `crates/data/vag-data-db/src/lib.rs`.

**`crates/dash/`:**
- Purpose: House all laptop-side and board-side code for the ESP32-C3 + SSD1322 OLED dash device.
- Contains: Five workspace crates (`vag-dash-render`, `vag-dash-core`, `vag-dash-wasm`, `vag-dash-ble`, `vag-dash-cfg`) plus the excluded firmware crate `vag-dash-fw`.
- Key files: `crates/dash/vag-dash-render/src/render.rs`, `crates/dash/vag-dash-render/src/screen.rs`, `crates/dash/vag-dash-core/src/frames.rs`, `crates/dash/vag-dash-core/src/ssd1322.rs`, `crates/dash/vag-dash-wasm/src/lib.rs`, `crates/dash/vag-dash-ble/src/lib.rs`, `crates/dash/vag-dash-cfg/src/main.rs`, `crates/dash/vag-dash-fw/src/bin/dash.rs`, `crates/dash/vag-dash-fw/build.rs`, `crates/dash/vag-dash-fw/ram-budget.sh`.

**`crates/cli/`:**
- Purpose: Implement the `vagcan` CLI in four dependency-enforced layers (`core`, `diag`, `measure`, `vag-cli`).
- Contains: Shared runtime services in `vag-cli-core`, diagnostic and offline workshop modules in `vag-cli-diag`, standalone stopwatch library in `vag-cli-measure`, and the thin binary wrapper in `vag-cli`.
- Key files: `crates/cli/vag-cli/src/main.rs`, `crates/cli/vag-cli/src/overview.rs`, `crates/cli/vag-cli-core/src/bus/mod.rs`, `crates/cli/vag-cli-core/src/source.rs`, `crates/cli/vag-cli-core/src/datadir.rs`, `crates/cli/vag-cli-core/src/dash.rs`, `crates/cli/vag-cli-diag/src/setup/mod.rs`, `crates/cli/vag-cli-diag/src/dash/edit.rs`, `crates/cli/vag-cli-measure/src/lib.rs`.

**`tests/e2e/`:**
- Purpose: End-to-end CLI verification running the real compiled `vagcan` binary against synthetic `vag-uds-sim` virtual cars and synthetic ODIS/VCDS caches via `trycmd`.
- Contains: Five scenario folders (`demo/`, `flaky/`, `moving/`, `two-sources/`, `vcds-only/`), each with a `car.toml` profile and `.md`/`.toml` command transcripts.
- Key files: `crates/cli/vag-cli/tests/e2e.rs` (runner), `tests/e2e/demo/car.toml`, `tests/e2e/two-sources/one-source.md`, `tests/e2e/moving/refused.md`.

**`research/`:**
- Purpose: Active reverse-engineering documentation, hardware bench utilities, and one-off audit scripts not linked into shipped binaries.
- Contains: Excluded bench host crate (`research/dash/host`), ESP32-C3 bring-up probes (`research/dash/probes`), ODIS/VCDS RE notes, tuning research, and Python dev tools (`research/tools/`).
- Key files: `research/dash/bench.sh`, `research/dash/can-bring-up.md`, `research/dash/host/src/bin/dashsim.rs`, `research/dash/host/src/bin/benchecu.rs`, `research/vcds-registry/README.md`, `research/odis-dtc/freeze-frames.md`.

**`docs/`, `todo/`, and `.archive/`:**
- Purpose: Separate user reference (`docs/`), active project tracking (`todo/`), and immutable historical evidence (`.archive/`).
- Contains: Markdown reference docs, open subsystem task files, and retired RE/specs/tasks.
- Key files: `docs/dash/dash-toml.md`, `docs/virtual-car.md`, `docs/odis-project-mapping.md`, `todo/README.md`, `.archive/README.md`.

## Key File Locations

**Entry Points:**
- `crates/cli/vag-cli/src/main.rs`: `vagcan` CLI binary entry point, clap tree, global flag scoping, SIGINT handling, and dispatch.
- `crates/dash/vag-dash-cfg/src/main.rs`: `dashcfg` BLE configuration CLI entry point.
- `crates/dash/vag-dash-fw/src/bin/dash.rs`: Main ESP32-C3 OLED dash firmware entry point.
- `crates/dash/vag-dash-fw/src/bin/slcan.rs`: Standalone ESP32-C3 USB slcan adapter firmware.
- `crates/dash/vag-dash-fw/src/bin/{rxwatch,oledtest,cantest,cantx,rxprobe}.rs`: Diagnostic/bring-up/bench firmware images (`cantest`, `cantx`, `rxprobe` require `--features bench`).
- `research/dash/host/src/bin/{dashsim,bleecho,bleadv,bleuds,benchecu}.rs`: Laptop bench-rig binaries.

**Configuration:**
- `Cargo.toml`: Workspace membership, exclusion rules, shared dependencies, and `[profile.dash-wasm]`.
- `justfile`: Single source of truth for local dev and CI commands (`just check`, `just fw-flash`, `just e2e`, `just dead-code`, `just fw-ram`).
- `rustfmt.toml`: Hard-tab formatting configuration (`tab_spaces = 2`, `max_width = 150`, Unix newlines).
- `crates/dash/vag-dash-fw/.cargo/config.toml`: Target triple (`riscv32imc-unknown-none-elf`), `build-std = ["alloc", "core"]`, frame pointers, and `espflash` runner with `partitions.csv`.
- `crates/dash/vag-dash-fw/partitions.csv`: Custom ESP32-C3 flash partition table (app, `config`, panic storage).
- `.github/workflows/ci.yml`: CI jobs invoking `just` recipes.
- `.claude/settings.json`: Tracked `PostToolUse` auto-rustfmt hook (`--edition 2024`).

**Core Logic:**
- `crates/uds/vag-uds-client/src/pdu.rs`: Read-only UDS service allowlist (`0x10`, `0x19`, `0x22`, `0x3E`).
- `crates/uds/vag-uds-client/src/schedule/planner.rs`: Single-flight, multi-DID batching bus scheduler.
- `crates/uds/vag-uds-client/src/guard.rs`: Radio (`Guard::new`) and cable (`Guard::cable`) security/rate/anti-sweep guard.
- `crates/cli/vag-cli-core/src/bus/mod.rs` & `crates/cli/vag-cli-core/src/bus/task.rs`: Host `Bus` handle and single-owner blocking-pool actor.
- `crates/cli/vag-cli-core/src/source.rs` & `crates/cli/vag-cli-core/src/extracted.rs`: Single-source selection (`source::Run`) and channel resolution.
- `crates/cli/vag-cli-core/src/datadir.rs` & `crates/cli/vag-cli-core/src/project.rs`: `~/.vagcan/` layout, test-root isolation, ODIS project and VCDS store management.
- `crates/cli/vag-cli-core/src/dash.rs`: `dash.toml` -> `plan.json` / `plan.rs` compiler (used by `dev dash build`, `dev dash edit`, and `vag-dash-fw/build.rs`).
- `crates/cli/vag-cli-diag/src/safety.rs` & `crates/cli/vag-cli-diag/src/anomaly.rs`: Stationary check and runtime sweep anomaly monitor.
- `crates/cli/vag-cli-diag/build.rs`: Compiles and embeds `crates/dash/vag-dash-wasm` as `dash.wasm`.

**Testing:**
- `crates/cli/vag-cli/tests/e2e.rs`: Drives `tests/e2e/` trycmd suites against `vag-uds-sim` (`just e2e`).
- `crates/cli/vag-cli-core/tests/source_guard.rs`: Static source-code guards enforcing `marks` constants and single-source (`source::Run`) isolation.
- `crates/cli/vag-cli/tests/{ctrl_c,no_real_home,stderr_closed}.rs`: Process-level tests for SIGINT handling, test-root isolation, and broken stderr safety.
- `crates/dash/vag-dash-core/tests/*.rs`: Host integration tests covering board logic (`bus_rate`, `exchange_waits`, `fault_count`, `glass_wire`, `input_queue`, `settings_saving`, `settings_schema`, `stopwatch_silence`, `unit_rematch`).
- `crates/cli/vag-cli-diag/tests/*.rs`: Diagnostic integration tests (`bus_on_ctrl_c`, `dev_vcds_split`, `levels`, `one_source`, `sensors_guard`, `setup_levels`, `watch_records_units`).

## Naming Conventions

**Files:**
- Rust source modules: `snake_case.rs` (e.g., `unit_names.rs`, `fault_count.rs`, `freezeframe.rs`).
- Multi-file modules: Either `<name>/mod.rs` (e.g., `bus/mod.rs`, `setup/mod.rs`, `watch/mod.rs`, `odis/mod.rs`) or Rust 2018-style `<name>.rs` beside `<name>/` (e.g., `dash.rs` + `dash/edit.rs`, `registry.rs` + `registry/others.rs`, `remote.rs` + `remote/tests.rs`).
- Firmware and host binaries: Named for the user-typed executable or bench tool (`dash.rs`, `slcan.rs`, `dashsim.rs`, `benchecu.rs`).
- Task files: Two-digit prefix + kebab-case (`todo/dash/19-stalk-and-stopwatch.md`, `todo/measure/01-pedal-at-rest.md`).

**Directories:**
- Crate directory name **equals** its Cargo package name, including its family prefix: `crates/<family>/vag-<family>-<role>` (e.g., `crates/uds/vag-uds-client`, `crates/data/vag-data-labels`, `crates/dash/vag-dash-fw`, `crates/cli/vag-cli-core`).
- Binary names are free of package prefixes and named for what a user types: `vag-cli` builds `vagcan`, `vag-dash-cfg` builds `dashcfg`, `vag-dash-fw` builds `dash`.
- Binary placement rule: A binary lives in its family when it serves exactly one family (`dashcfg` and `dash` in `crates/dash/`); `vagcan` spans `uds/`, `data/`, and `dash/` and lives in `crates/cli/vag-cli/`.

## Where to Add New Code

**New Top-Level or `dev` CLI Command:**
- Command implementation: `crates/cli/vag-cli-diag/src/<command>.rs` (re-export in `crates/cli/vag-cli-diag/src/lib.rs`).
- Clap surface & dispatch: Declare under `Command` (only if it requires a car; enforced by `the_top_level_is_only_what_needs_a_car` test) or `Dev` in `crates/cli/vag-cli/src/main.rs`, and update `GLOBALS_APPLY` and `names_label_data` in the same file.
- Shared primitives needed by both `diag` and `measure`: `crates/cli/vag-cli-core/src/<module>.rs`.
- E2E coverage: Add a `.md` transcript under `tests/e2e/<scenario>/` and verify with `just e2e`.

**New Stopwatch / Acceleration Analysis Feature:**
- Primary code: `crates/cli/vag-cli-measure/src/<module>.rs` (must depend on `vag-cli-core` alone, never `vag-cli-diag`).
- CLI flags: `crates/cli/vag-cli-measure/src/args.rs`.

**New UDS Protocol Service Decoder, Scheduler Rule, or Board Guard:**
- Protocol/transport traits or link framing: `crates/uds/vag-uds-transport/src/`.
- ISO-TP / CAN / slcan / filter logic: `crates/uds/vag-uds-can/src/`.
- UDS decoder, `Planner`, `Guard`, `Session`, or `Console` state machine: `crates/uds/vag-uds-client/src/` (keep `no_std` + `alloc` compatible and verify with `just no-std`).

**New Diagnostic File Parser or Cache Table:**
- Pure-Rust parser / decoder: `crates/data/vag-data-labels/src/` (or `src/odis/loaders/` for ODIS object loaders).
- SQLite table, schema migration, and queries: `crates/data/vag-data-db/src/lib.rs`.
- Ingestion step: `crates/cli/vag-cli-diag/src/setup/`.

**New Dash UI Element, State Machine, or Board Feature:**
- Pixel drawing, screen/alarm/page/button/stalk/stopwatch state machine: `crates/dash/vag-dash-render/src/` (`no_std`, allocation-free).
- Pure board decision logic (value store, frame composition, flash schema, fault-count shell, bus metrics): `crates/dash/vag-dash-core/src/` + host tests in `crates/dash/vag-dash-core/tests/`.
- ESP32-C3 hardware wiring / Embassy tasks: `crates/dash/vag-dash-fw/src/` (verify with `just fw-check` and `just fw-ram`).
- Transmitting bench firmware image: `crates/dash/vag-dash-fw/src/bin/<name>.rs` gated with `required-features = ["bench"]` in `crates/dash/vag-dash-fw/Cargo.toml`.
- Browser editor UI or WASM contract: `crates/dash/vag-dash-wasm/src/lib.rs` and `crates/cli/vag-cli-diag/src/dash/{edit.rs,editor.html,save.rs,catalog.rs}`.

**Utilities & Bench Tools:**
- Shared CLI formatting, report hints, terminal widgets, paths: `crates/cli/vag-cli-core/src/` (`marks.rs`, `report.rs`, `table.rs`, `ui/`, `datadir.rs`).
- Laptop bench-rig binaries (not shipped): `research/dash/host/src/bin/<tool>.rs` (verify with `just host-check`).

## Special Directories

**`crates/dash/vag-dash-fw/`:**
- Purpose: ESP32-C3 `no_std` firmware crate (`riscv32imc-unknown-none-elf`, `build-std`). Excluded from root workspace; has its own `.cargo/config.toml`, `[workspace]` sentinel, and `ram-budget.sh`. Must be built from inside its own directory (or via `just fw-build`).
- Generated: `target/` and `OUT_DIR/plan.rs` (yes); source (no).
- Committed: Source yes; `target/` no.

**`research/dash/host/`, `research/dash/probes/`, `research/odis-dtc/dump/`:**
- Purpose: Non-shipped bench rig, MCU bring-up probes, and ODIS dump helper. Excluded from the root Cargo workspace so `cargo test --workspace` and `vagcan` builds do not link them.
- Generated: `target/` (yes); source (no).
- Committed: Source yes; `target/` no.

**`~/.vagcan/` (Runtime User Data Directory — Outside Repo):**
- Purpose: Stores all runtime diagnostic caches and owner-specific car data: `rod/` (raw `.rod` + fault text), `vcds/` (`cache.sqlite`, `names.json`, `odx-ids.json`, `rod-keys.json`, `registry.json`), `data/<project>/` (`cache.sqlite`, `names-odis.json`, `measurements/`), `config.toml`, `names.csv`, `cars/<VIN>/` (`units.json`, `car.json`, `measures/`), and `dash/<VIN>/` (`dash.toml`, `plan.json`, `plan.rs`, `editor/`). Defined in `crates/cli/vag-cli-core/src/datadir.rs`.
- Generated: Yes, by `vagcan setup`, car commands, and `dev dash build`/`edit` (except hand-edited `dash.toml`, `config.toml`, `names.csv`, and on-car `measurements/`).
- Committed: Never (lives outside the repository; legacy `catalogs/` is gitignored).

**`.archive/`:**
- Purpose: Immutable historical record of shipped RE findings, negative results (HEX-clone cable), superseded specs, and completed tasks. Never edited for substance; live code and `todo/` supersede it.
- Generated: No.
- Committed: Yes (except gitignored proprietary binaries/samples under `.archive/research/clb-crack/`).

**`vendor/`:**
- Purpose: Git LFS-tracked VCDS installation archives (`vendor/vcds-en.zip`, `vendor/vcds-ru.zip`) for local development and testing.
- Generated: Unpacked `vendor/vcds-*/` folders are extracted locally.
- Committed: `.zip` archives via Git LFS; unpacked `vendor/vcds-*/` directories are gitignored.

**`research/dumps/`, `research/logs/`, `research/vcds-data/`, `.superpowers/`, `.playwright-mcp/`, `target/`:**
- Purpose: Local vehicle captures, VCDS dumps, symlinks to proprietary installs, local session artifacts, and Cargo build outputs (including `target/dash-wasm/` built by `vag-cli-diag/build.rs`).
- Generated: Yes / local working files.
- Committed: No (all gitignored).

---

*Structure analysis: 2026-12-04*
