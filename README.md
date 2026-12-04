# vagcan

> **Under development, not battle-tested.** Commands and formats may change. Readings may be wrong. Reading a car can still make a control unit log a fault.
>
> **Read-only by design.** The UDS allowlist is strictly `0x10`, `0x19`, `0x22`, `0x3E`. Coding, adaptation writes, fault clearing, and flashing are not supported.

Command-line diagnostics tool and ESP32-C3 OLED dash for VW, Audi, Škoda, and SEAT cars, written in Rust.
Talks to the car over a plain slcan USB-CAN adapter (`MKS CANable V2.0 Pro`) or the repository's ESP32-C3 dash over USB or BLE.

<img src="docs/assets/demos/watch.webp" alt="vagcan watch live telemetry and Braille chart" width="760">

*Recorded against the built-in virtual car (`vagcan dev sim`).*

### Try it in 30 seconds (no car or adapter needed)

Start the built-in virtual car on a pseudo-terminal in one shell, then run any command against the printed port in another (see [`docs/virtual-car.md`](docs/virtual-car.md)):

```sh
# Terminal 1 — starts a synthetic virtual car and prints a /dev/ttysNNN port
vagcan dev sim docs/demos/car.toml

# Terminal 2 — talk to it exactly like a real USB-CAN adapter
vagcan faults --device /dev/ttysNNN
vagcan watch --device /dev/ttysNNN
```

### Architecture overview

```mermaid
flowchart LR
  Car["VAG Vehicle (OBD-II CAN)"] --> Adapter["CANable 2.0 (slcan)"]
  Car --> Dash["ESP32-C3 Dash (OLED + USB/BLE)"]
  Adapter --> CLI["vagcan CLI (Read-Only UDS: 0x10 0x19 0x22 0x3E)"]
  Dash --> CLI
  ODIS["ODIS-Service Project"] --> Cache["~/.vagcan SQLite Cache (one source per run)"]
  VCDS["VCDS Installation"] --> Cache
  Cache --> CLI
```

## Features

### Vehicle commands

| Command | What it does |
|---|---|
| `vagcan` | Shows where you stand: adapter, car data, what to type next |
| `vagcan setup` | Reads an ODIS project or a VCDS installation, offline, in seconds |
| `vagcan setup --list` | Lists the sources on this machine: the VCDS installation, then each ODIS project |
| `vagcan setup --drop <SOURCE>` | Removes one source and everything it wrote (`odis`, `vcds`, or an id from `--list`) |
| `vagcan devices` | Lists USB-CAN adapters and dash boards on USB |
| `vagcan info` | VIN, and the engine's and gearbox's part numbers and software versions |
| `vagcan units` | Lists the car's control units from your label files and earlier `--identify` runs. `--identify` makes each unit name itself |
| `vagcan adaptations <unit>` | Reads one unit's adaptation channels and current values (read-only). No unit: pick one. `--all`: every unit that has them. Refused on a moving car; requires a cable adapter |
| `vagcan faults` | Stored fault codes with VW's own text (`[faults] language = "en"\|"de"\|"ru"\|...` picks the language) and decoded freeze frames (priority, aging counter, operating conditions). Undescribed codes show as numbers; unknown bytes show raw |
| `vagcan sensors` | Standard OBD-II readings. `--unit <unit>` outside `7E0`–`7E7`: parked car and cable adapter only |
| `vagcan watch` | Live values from several units at once, with a Braille chart of up to 6 channels. States show by name. `--out` records to CSV |
| `vagcan measure` | Acceleration run timing from the car's own speed signal. `measure view` opens a saved run as an HTML chart |
| `--source odis\|vcds` | On car commands and `dev dash build`/`edit`: picks which source names everything for one run. One source per run, never mixed. Default: ODIS when present, else VCDS |
| `-v`, `-vv` | On any command. `-v`: data provenance, why a row is unnamed or skipped, caveats, timings. `-vv`: also every request and answer on the bus. Data goes to stdout, status and diagnostics to stderr |

<img src="docs/assets/demos/faults.webp" alt="vagcan faults grouped DTCs and freeze frames" width="760">

*`vagcan faults`: grouped fault codes with text and decoded freeze frames.*

<img src="docs/assets/demos/measure.webp" alt="vagcan measure acceleration stopwatch" width="760">

*`vagcan measure`: acceleration run timing (`ARMED` → `RUN` → `DONE`) from the car's speed signal.*

<!-- MEDIA SLOT: measure-view-chart (see docs/media-checklist.md) -->

<details>
<summary>More CLI demos: info and units</summary>

<p><img src="docs/assets/demos/info.webp" alt="vagcan info vehicle identity card" width="760"></p>
<p><img src="docs/assets/demos/units.webp" alt="vagcan units control-unit table" width="760"></p>

</details>

### Development commands — `vagcan dev`

| Command | What it does |
|---|---|
| `dev sniff` | Records raw CAN frames. Listen-only by default. Reports dropped frames if the adapter can tell |
| `dev sim` | Runs a virtual car on a pseudo-terminal: every car command runs against it through `--device`. `--from` generates a profile from a recording, capture, or `units.json`. See [`docs/virtual-car.md`](docs/virtual-car.md) |
| `dev glossary` | Manages custom channel names in `~/.vagcan/names.csv` |
| `dev recording` | Works on recorded drives: `discover` finds gear and mode channels, `dash` replays a recording on the dash panel in the terminal |
| `dev vcds` | Works on VCDS files: label lookup, name search, `.rod` inspection, log analysis |
| `dev dash build` | Builds the dash configuration (`plan.json`, `plan.rs`) for one car, offline |
| `dev dash edit` | Browser layout editor drawn by the board's own renderer (WebAssembly), using your car's channels. Saving validates with `dev dash build` before updating `dash.toml` |

<!-- MEDIA SLOT: dash-edit-ui (see docs/media-checklist.md) -->

### Where names and numbers come from

- **ODIS-Service project** (default when present): channels, byte layouts, scalings, and fault text for every control-unit variant.
- **VCDS installation** (when no ODIS project is installed, or with `--source vcds`): channel names, fault text, and channels for the units of every car `watch`, `measure`, or `units --identify` has recorded.
- **Own drives**: scalings measured on a car override either source.
- **One source per run, never mixed**: `--source odis|vcds` switches it. Everything lives under `~/.vagcan/`; nothing car-specific is built into the tool.

### Dash display

An ESP32-C3 board on the OBD-II port driving a 3.12″ 256×64 SSD1322 OLED. To build one for your car, see [Building the dash](#building-the-dash).

- **Pages & status strip**: values pages (up to 4 cells with label, value, unit, and optional `setpoint` deviation), fixed-scale chart pages, and a 0–60 / 0–100 / 0–150 km/h stopwatch. Every page shares a top status strip with title, battery voltage (`[strip]`, suppressed if shown as a cell or with `volts = false`), USB/BLE link icons, and the fault badge.
- **Controls**: page with GPIO buttons (`[[button]]`) or the cruise-control stalk while cruise is off (`[stalk]`; `LIMIT` opens the stopwatch). Without physical input, `dashsim` or `dashcfg` switches pages and silences alarms.
- **Alarms & drift**: channels accept `alarm_max`, `alarm_min` (with hysteresis), or setpoint `drift_percent`, monitored across all pages. An active alarm jumps to the channel's page, blinks the inverted cell, and holds for 2.5 s after recovery.
- **Startup fault count**: 10 s after power-on, the board counts stored codes across engine, gearbox, gateway, and the gateway installation list (pausing during stopwatch or laptop `measure` runs). The strip shows a warning triangle and count (inverted when a fault is failing now, `?` if uncountable); `dashcfg` reports stored vs. failing totals.
- **Safety & identity**: silent channels display dashes (no invented values). The board polls a unit only if its `F187` part number matches the built plan. Settings (brightness, active page, last run) survive reflashing a new `dash.toml`; `vagcan devices` and `dashcfg` show the active plan id.
- **USB / BLE pass-through & adapter modes**: `vagcan` reads the car through the `dash` image over USB or BLE while the OLED keeps running. Sweeps (`units --identify <unit>`) are refused through the board; `vagcan --slcan …` switches the board into a plain slcan adapter for one command (ending when the command finishes or the laptop sleeps). Flash the `slcan` image for a dedicated plain adapter.
- **Offline simulator & replay**: `just dashsim` mirrors the OLED over USB in a terminal; `vagcan dev recording dash <VIN> --log drive.csv` replays a recorded drive with alarms and `--press` page turns without hardware.

Configuration reference: [`docs/dash/dash-toml.md`](docs/dash/dash-toml.md). Wiring, BOM, and power rules: [`docs/dash/hardware.md`](docs/dash/hardware.md).

#### OLED renderer previews

Pixel-accurate 4× previews rendered directly by `vag-dash-render` (`just dashsim --preview`):

| Values page | Setpoint deviation | Boost chart |
|---|---|---|
| ![4-cell values page with status strip and fault badge](docs/assets/oled/values.png) | ![4-cell values page with actual vs specified setpoint deviation](docs/assets/oled/deviation.png) | ![Fixed-scale boost chart with setpoint deviation](docs/assets/oled/chart.png) |
| **Alarm takeover** | **Stopwatch armed (`GO`)** | **`--slcan` adapter mode** |
| ![Alarm takeover with inverted cell and failing fault badge](docs/assets/oled/alarm.png) | ![Stopwatch armed for 0-60 0-100 0-150 km/h](docs/assets/oled/stopwatch.png) | ![SLCAN adapter mode screen with bit rate and counters](docs/assets/oled/adapter.png) |

<!-- MEDIA SLOT: dash-hero-in-car (see docs/media-checklist.md) -->
<!-- MEDIA SLOT: dash-bench-setup (see docs/media-checklist.md) -->
<!-- MEDIA SLOT: dash-oled-video (see docs/media-checklist.md) -->

## Roadmap

Updated 2026-12-04 (repository consolidated, safety & CI hardened, contributor/hardware docs and demo pipeline added).

**Done**
- [x] Read the car: identity, units, faults, OBD-II sensors, live values, acceleration timing with HTML report
- [x] ODIS project as the main data source, with fault text from ODIS
- [x] `setup` in about 4 s on an ODIS project
- [x] `setup` in about 3 s cold on a VCDS installation, down from ~5 min (2026-10-20): `.rod` keys derived from file names, parallel steps
- [x] Dash reads the car: 13 channels from 2 units, values and chart pages; alarms take over the screen and blink the cell
- [x] ESP32 board as a CAN adapter (`slcan`), tested on the bench
- [x] UDS over BLE: read the car from a laptop without a cable (`info`, `faults`, `watch`, `units` on the car; full `measure` run waits for the road)
- [x] Replay a recorded drive on the dash panel, without the car
- [x] `dev survey` removed (2026-09-28): units recorded by `watch`, `measure`, and `units --identify`; `dev dash build` reads them offline
- [x] Laptop reads the car through the dash while its screen keeps working (BLE passed on the car; cable waits)
- [x] Dash shows setpoint deviation and triggers a drift alarm
- [x] OLED on the board: 3.12″ panel running in the car since 2026-09-30
- [x] Page the dash with cruise-control buttons while cruise is off; `LIMIT` opens the stopwatch (in the car, 2026-09-30)
- [x] `vagcan faults` on the car with fault text from ODIS only
- [x] Scalings and names from a VCDS install alone, without an ODIS project (built 2026-09-28; checked offline, waits for a drive)
- [x] 0–60 and 0–100 km/h stopwatch on the dash (works in the car, 2026-09-30; not yet compared with `vagcan measure`)
- [x] Dash counts the car's stored fault codes once after start and shows the warning-triangle badge
- [x] List and remove sources: `setup --list`, `setup --drop` (2026-10-20)
- [x] Units without their own label file (such as BCM) read from a VCDS install through `ReDir.rod` (2026-10-20)
- [x] `measure view` plots speed in km/h, including old sessions (2026-10-21)
- [x] Virtual car (`dev sim`) and end-to-end test suite against it: `just e2e` (2026-10-21)
- [x] Single machine-wide VCDS store in `~/.vagcan/vcds/` with automatic migration from older layouts (2026-10-21)
- [x] Established-tool CLI output: grouped records, card/list shapes, cargo-style errors (2026-10-21)
- [x] ODIS and VCDS strictly independent: one source per run via `--source`, `VAGCAN_SOURCE`, or `[source] use` (2026-10-21)
- [x] `dev dash edit` saves `dash.toml` directly after verifying the build, preserving comments and alarms (2026-10-22)
- [x] Unit names and numbers sourced exclusively from the active run's source (2026-10-22)
- [x] Safety hardening: laptop moving-car check unified with firmware `guard::road_speed` (0 B firmware RAM delta) and `units --identify` Mode-09 reads routed through `scan::Guard` (2026-12-04)
- [x] CI hygiene: excluded research crates (`roles-sweep`, `odis-dtc/dump`) checked in `just research-check` and CI; `just install` enforces embedded WASM build (2026-12-04)
- [x] Documentation & visual pipeline: contributor guide, consolidated hardware guide, media checklist, OLED renderer previews, and reproducible Charm VHS synthetic terminal demos via `just demos` (2026-12-04)

**Open**
- [ ] Adaptation channels and their values, read-only: `vagcan adaptations <unit>`, `--all` (built 2026-10-21, waiting for the car)
- [ ] Freeze frames under each stored code in `vagcan faults`, from an ODIS project or VCDS install alone (built 2026-10-21, checked offline; waits for the car)
- [ ] Page the dash with physical buttons on its pins
- [ ] Dash status strip: page title, battery voltage, link icons, and fault badge across the top (built 2026-10-19, waiting for the car)
- [ ] Alarms as channel keys (`alarm_max`/`alarm_min`/off values/priority; `[[alarm]]` removed — built 2026-10-19, waiting for the car)
- [ ] Electrical consumption in watts in the dash strip beside voltage (not started: needs derived channels and car current checks)

Details: [`.planning/ROADMAP.md`](.planning/ROADMAP.md).

## Requirements

- **Rust stable**, edition 2024 (MSRV 1.85).
- **An slcan USB-CAN adapter.** Developed and tested primarily on `MKS CANable V2.0 Pro`. No driver is needed: it enumerates as a serial port.
- **`espflash`** (optional, for flashing the dash board): `cargo install espflash --locked` (tested with 4.1.0).
- **Diagnostic data**, for names and scaled readings instead of raw bytes: an **ODIS-Service project** for your car's platform, or a **VCDS installation** (see [Setting up](#setting-up)). `vagcan setup` offers to download VCDS if you have neither.

## Tested on

| Car | Platform | Adapter |
|---|---|---|
| Škoda Octavia III FL, 2017 | MQB | MKS CANable V2.0 Pro (slcan) |
| Škoda Octavia III FL, 2017 | MQB | ESP32-C3 SuperMini + SN65HVD230 CAN transceiver |

## Hardware

This tool does **not** work over VCDS's `HEX-V2`, a `VNCI`, or similar proprietary diagnostic interfaces — they do not expose raw CAN frames over slcan.

- **`MKS CANable V2.0 Pro`**: works out of the box (other CANable 2.0 slcan boards likely work too).
- **`ESP32-C3 SuperMini` + `SN65HVD230` CAN transceiver**: requires soldering and the firmware from this repository.

> **Remove the 120 Ω termination jumper or resistor** on your adapter/transceiver before connecting to a car. The vehicle's diagnostic CAN bus is already terminated at both ends (~60 Ω).

**OBD-II quick pinout**

| OBD-II pin | Signal |
|---|---|
| 6 | `CAN-H` |
| 14 | `CAN-L` |
| 4 or 5 | `GND` |
| 1 (or 16) | `+12 V` (pin 1 is ignition-switched, preferred for standalone dash boards) |

Full BOM, 3.3 V transceiver wiring (`GPIO6`/`GPIO1`), SSD1322 `R6 → R5` 4-wire SPI mod (`GPIO0`/`GPIO8`/`GPIO10`/`GPIO20`/`GPIO21`), ESP32-C3 rev `v0.4` BLE caveat, bench safety rules, and enclosure notes live in **[`docs/dash/hardware.md`](docs/dash/hardware.md)**.

## Install

With cargo:

```sh
cargo install --git https://github.com/pashokitsme/vagcan vag-cli
```

From a local clone:

```sh
git clone https://github.com/pashokitsme/vagcan
cd vagcan
just install    # or: cargo install --path crates/cli/vag-cli
```

In a clone, [`just`](https://github.com/casey/just) runs every build, flash, and CI recipe (`just` lists all recipes):

| Command | Does |
|---|---|
| `just install` | Installs `vagcan` with the embedded WASM dash editor renderer |
| `just vagcan …` | Runs `vagcan` from the checkout |
| `just plan <VIN>` | Builds the dash configuration for one car (`vagcan dev dash build <VIN>`) |
| `just fw-flash` | Builds the dash firmware and flashes the ESP32-C3 board over USB |
| `just fw-flash dash --no-default-features` | Same without BLE (for ESP32-C3 rev `v0.4` boards) |
| `just fw-flash oledtest` | Flashes the OLED wiring test pattern |
| `just fw-run` / `just fw-monitor` | Flashes with live console / attaches to the board's console |
| `just fw-info` | Prints the board's chip revision and MAC |
| `just dashcfg` | Configures the dash over BLE (run from Terminal.app on macOS) |
| `just dashsim` | Mirrors the board's OLED in this terminal over USB (`--preview DIR` renders PNGs) |
| `just fw-ram` | Checks ESP32-C3 static-RAM budget with and without BLE |
| `just demos` | Renders the animated `.webp` terminal demos locally via Charm VHS (not run in CI) |
| `just check` | Runs all 10 CI jobs (`fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `host-check`, `research-check`, `fw-check`, `fw-ram`, `dead-code`) |

The stopwatch is `vagcan measure`. Remove an older standalone binary with `cargo uninstall vag-cli-measure`.

`just fw-flash` auto-detects the board by its USB vendor id. With multiple boards or none found, specify the port:

```sh
ESP_PORT=/dev/cu.usbmodem1101 just fw-flash
```

Run `vagcan` with no arguments to see what is connected and what to do next:

```sh
vagcan
```

Check that your adapter is detected:

```
$ vagcan devices
path                           adapter  device
/dev/cu.usbmodem206E37A148451  yes      CANable 2.0 (slcan)
```

If nothing appears while the adapter is plugged in, unplug it and plug it back in — some USB-serial adapters enumerate without creating a serial port until replugged.

## Setting up

```sh
vagcan setup                    # pick a source from a menu
vagcan setup ~/Downloads/SK37X  # or pass the folder path directly
```

`setup` reads one of two diagnostic sources once, offline. The car is not needed.

### An ODIS-Service project (preferred)

ODIS-Service is VW's dealer diagnostic software. `vagcan` does not ship or download ODIS data — provide your own local copy.

- Data is organized as one **project per platform** (for example `SK37X` covers Octavia III, Karoq, and Kodiaq).
- A single project describes channels, byte layouts, scalings, and fault text for every control-unit variant.
- `info`, `units`, `faults`, `watch`, `measure`, and the dash all run from an ODIS project alone. It parses in seconds.

1. Find your platform's project name in [`docs/odis-project-mapping.md`](docs/odis-project-mapping.md).
2. Extract that project folder (the folder containing `AStringData.data.gz` and the `.key` files).
3. Index it:

   ```sh
   vagcan setup ~/Downloads/SK37X
   ```

### A VCDS installation

For cars not covered by an ODIS project:

- Provides measurement names, fault text, and channel scalings for the units of cars recorded by `watch`, `measure`, or `units --identify`.
- Roughly 40 % of VCDS unit files are locked to VCDS itself; a VCDS-only run displays those units raw.
- Parses in ~3 s cold (encrypted `.rod` section keys derive from file names).
- **Use an English VCDS installation** for measurement names (a Russian-only install provides fault text, not measurement names). Run `vagcan setup` with no path and pick "Download VCDS", or download from <https://www.ross-tech.com/vcds/download/>.
- **One installation serves every car** under `~/.vagcan/vcds/`; installing another replaces it.

With VCDS alone, unit channels are indexed the first time `vagcan watch`, `vagcan measure`, or `vagcan units --identify` connects to the car (or offline during `vagcan dev dash build` for an already recorded car). Keep the installation folder so newly seen units can be indexed later:

```sh
vagcan setup ~/vcds    # names and fault text
vagcan watch           # with the car: records its units and indexes their channels once
```

### Both

The first menu entry of `vagcan setup` indexes both sources. They remain strictly independent: a run reads **one** source for everything (channels, scalings, fault text, freeze frames, adaptations) and never mixes fields between them.

- An ODIS project is stored in `~/.vagcan/data/<project id>/`, one per platform.
- The VCDS installation is stored in `~/.vagcan/vcds/`, one per machine.
- Car commands default to the car's ODIS project when present, otherwise VCDS.
- Per-car data is stored in `~/.vagcan/cars/<VIN>/`.

Override the source:

| Scope | Command / setting |
|---|---|
| One command | `vagcan --source vcds watch` |
| One shell or firmware build | `export VAGCAN_SOURCE=vcds` |
| Every run | `[source] use = "vcds"` in `~/.vagcan/config.toml` |

Precedence: `--source` > `VAGCAN_SOURCE` > `config.toml`. Requesting a source that is not set up returns an error rather than falling back to the other.

Sample `setup` stderr output (`-v` adds per-step timings and paths):

```
Read the VCDS installation at ~/vcds-en
  copied 16577 files, all up to date
  parsed 3035 label files
  read 192469 measurement names, 42640 with an IDE or MAS id
  saved no .rod keys: every section opens by its file name
  read 6085 channels for 15 of 15 units
Ready: fault text and scalings for every car.
  (use "vagcan faults" with the car connected)
```

### Listing and removing sources

| Command | What it does |
|---|---|
| `vagcan setup --list` | Lists each configured source (`vcds` first, then projects): id, store, kind, state, language, timestamp, channels, path (`-v` adds cache details) |
| `vagcan setup --drop vcds` | Removes the VCDS store, its rows, and log (prompts for confirmation) |
| `vagcan setup --drop odis` | Removes the current project's ODIS source and rows (prompts for confirmation) |
| `vagcan setup --drop <id>` | Drops a specific source by id from `--list` (use `vcds` or `odis` if an id exists in both stores) |
| `vagcan setup --drop <id> --yes` | Skips confirmation (required when non-interactive) |

- Source metadata lives in each store's `cache.sqlite` `source` table.
- Older per-project VCDS stores migrate automatically to `~/.vagcan/vcds/` on first run.
- `stale` in `--list` marks a legacy relative path (drop by id); `gone` marks a moved folder whose cached rows still work.
- Re-running `setup` on the same folder refreshes its rows in place without duplicating sources.

## Reading the car

```sh
vagcan info               # VIN, engine, gearbox
vagcan units --identify   # every control unit on the gateway list, each naming itself
vagcan faults             # stored fault codes and freeze frames (after setup)
vagcan adaptations 09     # one unit's adaptation channels and current values (parked, cable only)
vagcan watch              # live values from several units at once
```

Address a unit by its request id (always valid) or its VAG unit number when the active source numbers it (for example `vagcan faults --unit 01,713` or `vagcan watch --did 713:IDE00001`).

**Through the dash board over BLE:** add `--ble` (ignition must be on). On macOS:

- Grant Bluetooth access to your terminal in System Settings → Privacy & Security → Bluetooth.
- Terminals embedded inside IDEs or agent tools may be terminated silently by macOS Bluetooth TCC — run `vagcan --ble` and `dashcfg` from Terminal.app.

| `--device` | Transport used |
|---|---|
| omitted | The single USB-CAN adapter or dash board on USB |
| serial path | That specific adapter or dash board on USB |
| `ble` | Dash board over BLE (prompts if multiple are visible) |
| `ble:<name>` | Specific dash board over BLE without prompting |

`--ble` is shorthand for `--device ble`. Add `--slcan` to use a USB-connected dash board as a plain slcan adapter for one command (`vagcan --slcan dev sniff`).

```sh
vagcan faults --ble
```

**No car or adapter yet?** Offline commands include `vagcan setup`, `vagcan dev sim`, `vagcan dev vcds names <text>`, and `vagcan dev recording …`.

## Building the dash

The dash firmware compiles a car's channels and pages directly into the image. Run these steps from a local clone after [Setting up](#setting-up).

**1. Record the car once.** Connect to the car and run either command to save its control units in `~/.vagcan/cars/<VIN>/units.json`:

```sh
vagcan watch
vagcan units --identify
```

Without `units.json`, `dev dash build` stops with `no record of <VIN>'s control units`.

**2. Write `~/.vagcan/dash/<VIN>/dash.toml`.** Minimal single-value example:

```toml
vin = "<VIN>"

[[channel]]
ref = "01:IDE00025"    # coolant temperature: unit 01, channel id IDE00025

[[page]]
kind = "values"
cells = ["01:IDE00025"]
```

To look up channel ids, run `vagcan watch`, press `,`, and toggle "Key at the end of each row". Full schema reference: [`docs/dash/dash-toml.md`](docs/dash/dash-toml.md).

Alternatively, lay out pages visually in a browser with `vagcan dev dash edit <VIN>` (requires `vagcan` built with `rustup target add wasm32-unknown-unknown`):

- **Save** (`Cmd-S` / `Ctrl-S`) validates with `dev dash build` first; a failed build writes nothing and shows why.
- A passing build updates `dash.toml` (replacing `[[page]]` entries, adding new `[[channel]]` entries, updating labels while preserving comments and alarms) alongside `plan.json` and `plan.rs`.
- External edits to `dash.toml` on disk are never silently overwritten — reload the page first.
- Keep the `#t=` token in the opened URL; Save authenticates with it.

**3. Verify the plan:**

```sh
vagcan dev dash build <VIN>
```

Prints each resolved channel or why a channel/page was refused. Fix `dash.toml` until the build passes.

**4. Flash the ESP32-C3 board over USB:**

```sh
cargo install espflash --locked   # once
just fw-flash
```

| Situation | Command |
|---|---|
| Several cars under `~/.vagcan/dash/` | `VAGCAN_DASH_VIN=<VIN> just fw-flash` |
| Board BLE fails to start (rev `v0.4`) | `just fw-flash dash --no-default-features` |
| Multiple boards or auto-detect misses | `ESP_PORT=/dev/cu.usbmodem1101 just fw-flash` |

**5. Configure brightness over BLE** (from Terminal.app on macOS):

```sh
just dashcfg
```

At the `dash>` prompt (`save` persists across power cycles):

```
set brightness 128
save
q
```

| Command | Connects to |
|---|---|
| `just dashcfg` | Board named `vagcan-dash` |
| `just dashcfg <name>` | Board with that Bluetooth name |
| `just dashcfg --help` | Prints available interactive commands without connecting |

## Where files are stored

Everything lives under `~/.vagcan/`. Nothing is written into the repository checkout.

```
~/.vagcan/
  config.toml           settings: current project, source, name language, fault language, favourites
  names.csv             custom channel names (vagcan dev glossary)
  rod/                  VCDS .rod files and fault text
  vcds/                 machine-wide VCDS store, shared across cars
    cache.sqlite          label rows, channels, scalings, and source metadata (vagcan setup --list)
    names.json            measurement names
    odx-ids.json          VW channel id mapping
    rod-keys.json         recovered .rod section keys
    registry.json         source installation and per-unit status
  data/<project id>/    one ODIS project per platform (e.g. SK37X)
    cache.sqlite          channels, scalings, fault text, and source metadata
    names-odis.json       measurement names from ODIS
    measurements/         scalings measured on a car (one file per part number)
  cars/<VIN>/           per-vehicle records
    car.json              mass, tyre size, measured road load
    units.json            identified control units
    measures/             saved acceleration runs
  dash/<VIN>/           per-vehicle dash configuration
    dash.toml             pages, channels, alarms, and buttons
    plan.json, plan.rs    generated firmware plan (vagcan dev dash build)
    editor/               assets served by vagcan dev dash edit (rebuilt each run)
```

- **Safe to delete**: `rod/`, `vcds/`, and everything in `data/<project id>/` except `measurements/` (`vagcan setup` rebuilds them).
- **Custom location**: set `VAGCAN_HOME=/absolute/path` to override `~/.vagcan`.
- **Tests**: test builds always use a temporary directory and never touch `~/.vagcan`.

## Documentation

| Document | Covers |
|---|---|
| [`docs/development.md`](docs/development.md) | Rust 2024 / WASM / ESP32-C3 setup, excluded crates, `just` recipes, CI checks, and AI agent / external GSD workflow |
| [`docs/dash/hardware.md`](docs/dash/hardware.md) | Supported CAN adapters, dash BOM, 120 Ω termination removal, OBD-II / ESP32-C3 / SSD1322 wiring, rev `v0.4` BLE caveat, bench safety, and CAD |
| [`docs/dash/dash-toml.md`](docs/dash/dash-toml.md) | Complete `dash.toml` schema: channels, pages, setpoints, alarms, status strip, buttons, and cruise-stalk controls |
| [`docs/virtual-car.md`](docs/virtual-car.md) | `vagcan dev sim` profile format, virtual-car flags, and end-to-end testing |
| [`docs/odis-project-mapping.md`](docs/odis-project-mapping.md) | Platform-to-ODIS project lookup table (VW, Audi, Škoda, SEAT) |
| [`docs/media-checklist.md`](docs/media-checklist.md) | OLED previews, `just demos` pipeline, `MEDIA SLOT` map, EXIF stripping, and real-car demo swap-in workflow |
| [`ARCHITECTURE.md`](ARCHITECTURE.md) | System architecture, UDS/ISO-TP layering, data sources, crate map, and dash firmware invariants |
