# Architecture

High-level overview of how `vagcan` is structured. For usage see [`README.md`](README.md); for working rules and safety constraints see [`AGENTS.md`](AGENTS.md).

Detailed, maintained architecture maps and project records live in the GSD planning directory ([`.planning/`](.planning/)):

| Document | Covers |
|---|---|
| [`.planning/codebase/ARCHITECTURE.md`](.planning/codebase/ARCHITECTURE.md) | System layers, data flow, async bus planner, and firmware architecture |
| [`.planning/codebase/STRUCTURE.md`](.planning/codebase/STRUCTURE.md) | Workspace layout, crate boundaries, and key module paths |
| [`.planning/codebase/STACK.md`](.planning/codebase/STACK.md) | Rust toolchain, dependencies, WASM target, and ESP32-C3 stack |
| [`.planning/codebase/INTEGRATIONS.md`](.planning/codebase/INTEGRATIONS.md) | External hardware (slcan, ESP32-C3, SSD1322, BLE) and offline data sources |
| [`.planning/codebase/CONVENTIONS.md`](.planning/codebase/CONVENTIONS.md) | Coding patterns, error style, formatting, and CLI output conventions |
| [`.planning/codebase/TESTING.md`](.planning/codebase/TESTING.md) | Unit, e2e (`trycmd`), `no_std`, WASM, and firmware RAM-budget checks |
| [`.planning/DECISIONS.md`](.planning/DECISIONS.md) | Recorded owner & design decisions |
| [`.planning/HARDWARE-CHECKPOINTS.md`](.planning/HARDWARE-CHECKPOINTS.md) | Bench and real-car hardware verification checkpoints |
| [`.planning/BACKLOG.md`](.planning/BACKLOG.md) | Unstarted features, parked items, and deferred technical debt |

---

## Core principles

- **Read-only by construction:** UDS traffic is restricted to `0x22`, `0x19`, `0x10`, and `0x3E` in both the laptop client and the dash board's untrusted-link guard. No coding, adaptation writes, fault clearing, or flashing.
- **Data, not code:** No vehicle-specific DIDs, scalings, part numbers, or unit names are hardcoded in Rust. Everything is resolved at runtime from user-supplied offline diagnostic data cached under `~/.vagcan/` and what the car reports (`F187`, `F19E`, gateway list).
- **Single bus owner:** One scheduler (`vag_uds_client::schedule::Planner`, wrapped on the laptop by `vag_cli_core::bus::Bus`) owns the live CAN link and keeps a single UDS exchange in flight at a time — on both the laptop and the ESP32-C3 board.

### One source per run

An ODIS-Service project (`~/.vagcan/data/<project>/cache.sqlite`) and a VCDS installation (`~/.vagcan/vcds/cache.sqlite` + `~/.vagcan/rod/`) are independent sources. Each run picks one (`--source`, `VAGCAN_SOURCE`, `[source] use` in `config.toml`, else ODIS if installed, else VCDS) and never fills gaps in one from the other.

### The catalog schema

Runtime diagnostic data is split by scope under `~/.vagcan/`:
- **Platform projects** (`data/<project>/`): ODIS SQLite cache, names, and drive-proven scalings (`measurements/`).
- **Machine VCDS store** (`vcds/`, `rod/`): one VCDS installation per machine, parsed once via `vagcan setup` and queried per unit.
- **Per-car records** (`cars/<VIN>/`, `dash/<VIN>/`): identified unit inventory (`units.json`), recordings, acceleration runs, and `dash.toml` + generated firmware plans.

---

## The crates

Workspace crates live under `crates/` in four families (see [`.planning/codebase/STRUCTURE.md`](.planning/codebase/STRUCTURE.md) for the complete crate map):

| Family | Crates | Role |
|---|---|---|
| `crates/uds/` | `vag-uds-transport`, `vag-uds-can`, `vag-uds-client`, `vag-uds-capture`, `vag-uds-sim` | Framed link, ISO-TP/slcan, read-only UDS client, scheduler & guard, traffic capture, virtual car |
| `crates/data/` | `vag-data-labels`, `vag-data-db` | Offline ODIS and VCDS parsers, SQLite cache |
| `crates/dash/` | `vag-dash-render`, `vag-dash-core`, `vag-dash-wasm`, `vag-dash-ble`, `vag-dash-cfg`, `vag-dash-host`, `vag-dash-fw` *(excluded)* | Shared `no_std` OLED renderer & board logic, WASM browser editor renderer, BLE host client, bench rig, ESP32-C3 firmware |
| `crates/cli/` | `vag-cli-core`, `vag-cli-diag`, `vag-cli-measure`, `vag-cli` | Bus/config/source core, diagnostic commands & TUI, acceleration timing, top-level binary |

---

## The dash

The standalone OLED dash runs on an ESP32-C3 (`crates/dash/vag-dash-fw`, `no_std`, excluded from workspace cargo commands) backed by host-tested `no_std` crates (`vag-dash-core`, `vag-dash-render`, `vag-uds-client`).

### Permanent dash invariants

1. **The board resolves no label data; it executes a plan.** `build.rs` compiles `~/.vagcan/dash/<VIN>/dash.toml` against `units.json` and the active source cache into a static Rust plan linked into the image. The only protocol read outside the plan is the once-per-boot fault count (`22 2A26` gateway list + `19 02 08`, bounded by `MAX_UNITS = 64`).
2. **Built for one car, verified on every unit.** Generated plans live under `~/.vagcan/` and `target/`, never in git. Each unit is polled only after its `F187` part number matches the plan.
3. **No write services, ever.** The UDS allowlist (`0x22`, `0x19`, `0x10`, `0x3E`) holds permanently on the board, including for remote USB and BLE hosts (`vag_uds_client::guard`).
4. **No invented data.** Unanswered channels show dashes (`--`); no placeholder values.
5. **Fixed chart scale & pure input commands.** Charts use fixed vertical ranges from `dash.toml`; physical buttons, cruise stalk (dual-witness OFF-only gate), and `dashsim` all feed one bounded command queue; alarms belong to channels with hysteresis and hold; the stopwatch never writes flash while moving.

### The USB cable & BLE link

- **BLE (always on):** Nordic UART service for `dashcfg` settings (flash schema 3) and guarded framed UDS (`vag_uds_transport::link` + `vag_uds_client::remote`).
- **USB cable:** Speaks the same framed UDS link as BLE (`Guard::cable()`), or switches to transparent LAWICEL **adapter mode** (`vagcan --slcan`) when spoken to in slcan with no active framed session.
- **Firmware images:** `dash` (display + USB/BLE + adapter mode), `slcan` (adapter-only), `rxwatch` (listen-only), and bench-only images (`cantx`, `cantest`, `rxprobe`) gated behind `--features bench`.

---

## Repository layout

```text
crates/            Rust workspace (uds/, data/, dash/, cli/) + excluded vag-dash-fw
docs/              User guides, CLI reference, dash docs, virtual car, demo pipeline
research/          Active protocol/hardware investigations and tooling (research/.archive/ for retired notes)
tests/e2e/         End-to-end CLI suite against the virtual car (`just e2e`)
.planning/         GSD roadmap, state, codebase maps, decisions, checkpoints, backlog, and todos
```
