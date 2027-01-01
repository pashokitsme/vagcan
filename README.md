# vagcan

> **Under development, not battle-tested.** Commands and formats may change. Readings may be wrong. Reading a car can still make a control unit log a fault.
>
> **Read-only by design.** `vagcan` never changes anything on the car — no coding, adaptation writes, fault clearing, or flashing.
> 
> Any questions about the project? Feel free to create an issue or reach out on Telegram: [@pashokitsme](https://t.me/pashokitsme).

Command-line diagnostics tool, ESP32-C3 OLED dash, and Android Auto companion app for VW, Audi, Škoda, and SEAT cars, written in Rust and Kotlin.
Talks to the car over a plain slcan USB-CAN adapter (`MKS CANable V2.0 Pro`) or the repository's ESP32-C3 firmware over USB or BLE.

<p align="center">
  <img src="docs/assets/demos/watch.webp" alt="vagcan watch live telemetry and Braille chart" width="760">
</p>

## Try it without a car

From a clone of this repository, start the built-in virtual car in one terminal, then run any command against the printed port in another (see [`docs/virtual-car.md`](docs/virtual-car.md)):

```sh
# Terminal 1 — starts a virtual car and prints a /dev/ttysNNN port
vagcan dev sim docs/demos/car.toml

# Terminal 2 — works immediately without `vagcan setup`
vagcan info --device /dev/ttysNNN
vagcan sensors --device /dev/ttysNNN

# After indexing a source (e.g. `vagcan setup --download SK37X`)
vagcan faults --device /dev/ttysNNN
vagcan watch --device /dev/ttysNNN
```

## Features

- **Diagnostics:** vehicle info, control-unit listing and identification, stored fault codes with decoded freeze frames, read-only adaptation channels, and standard OBD-II sensors.
- **Live telemetry & timing:** multi-unit `watch` with charts and CSV recording, plus `measure` acceleration timing with HTML charts.
- **Independent offline data sources:** reads either a VW ODIS-Service project (default) or a Ross-Tech VCDS installation — one source per run, never mixed, cached in SQLite under `~/.vagcan/`.
- **ESP32-C3 OLED dash:** standalone 256×64 SSD1322 display with multi-page layouts, setpoint deviation charts, alarm takeovers, cruise-stalk paging, stopwatch, browser layout editor (`dev dash edit`), and USB/BLE passthrough.
- **Android Auto dashboard:** head-unit telemetry pages, live charts, visual alarms, `0–100` stopwatch, and read-only ECU fault list over ESP32-C3 BLE, configured from a per-car `.vagprofile` exported via `vagcan export-profile --qr`.

<p align="center">
  <img src="docs/assets/demos/faults.webp" alt="vagcan faults grouped DTCs and freeze frames" width="760"><br>
  <em><code>vagcan faults</code>: grouped fault codes with text and decoded freeze frames.</em>
</p>

<p align="center">
  <img src="docs/assets/demos/measure.webp" alt="vagcan measure acceleration stopwatch" width="760"><br>
  <em><code>vagcan measure</code>: acceleration run timing (<code>ARMED</code> → <code>RUN</code> → <code>DONE</code>) from the car's speed signal.</em>
</p>

<!-- MEDIA SLOT: measure-view-chart (see docs/media-checklist.md) -->

<details>
<summary>More CLI demos: info, units, and adaptations</summary>

<p align="center"><img src="docs/assets/demos/info.webp" alt="vagcan info vehicle identity card" width="760"></p>
<p align="center"><img src="docs/assets/demos/units.webp" alt="vagcan units control-unit table" width="760"></p>
<p align="center"><img src="docs/assets/demos/adaptations.webp" alt="vagcan adaptations read-only channel dump" width="760"></p>

</details>

### Dash display

Standalone 256×64 OLED layouts — live values, setpoint deviation, boost chart, alarms, stopwatch, and USB-CAN adapter mode:

| Drive values | Setpoint deviation | Boost chart |
|:---:|:---:|:---:|
| ![4-cell drive page with status strip and fault badge](docs/assets/oled/values.png) | ![Temperatures and actual vs specified boost deviation](docs/assets/oled/deviation.png) | ![Boost pressure chart from road drive](docs/assets/oled/chart.png) |
| **Alarm takeover** | **Stopwatch armed (`GO`)** | **`--slcan` adapter mode** |
| ![Alarm takeover with inverted coolant cell](docs/assets/oled/alarm.png) | ![Stopwatch armed for 0-60 0-100 0-150 km/h](docs/assets/oled/stopwatch.png) | ![SLCAN adapter mode screen with bit rate and counters](docs/assets/oled/adapter.png) |

<!-- MEDIA SLOT: dash-hero-in-car (see docs/media-checklist.md) -->
<!-- MEDIA SLOT: dash-bench-setup (see docs/media-checklist.md) -->
<!-- MEDIA SLOT: dash-oled-video (see docs/media-checklist.md) -->
<p align="center">
  <img src="docs/assets/ui/dash-edit.webp" alt="vagcan dev dash edit browser layout editor" width="760"><br>
  <em><code>vagcan dev dash edit</code>: browser layout editor backed by the board's own WebAssembly renderer.</em>
</p>

### Android Auto

Run the same live telemetry on the car's infotainment screen over the ESP32-C3 board's BLE link:

- **Views:** multi-page telemetry tiles and charts, visual alarms, `0–100` acceleration stopwatch, and read-only ECU fault list.
- **Single-source profiles:** export your car's resolved definitions once (`vagcan export-profile --qr`) and scan the QR code in the phone app.
- **Ride-along BLE:** shares the board's existing polling schedule and switches the OLED into a quiet status view while Android Auto is active.

Download the latest APK from [GitHub Releases (`latest`)](https://github.com/pashokitsme/vagcan/releases/download/latest/vagcan-android-auto.apk) or build it locally with `just aa-build-release`. Full sideloading (without a Play Store account, via Shizuku-Next + KingInstaller) and profile import instructions live in **[`docs/android-auto.md`](docs/android-auto.md)**.

<!-- MEDIA SLOT: android-auto-in-car (see docs/media-checklist.md) -->

## Quick start

```sh
cargo install --git https://github.com/pashokitsme/vagcan vag-cli
vagcan setup              # index a local ODIS project or VCDS installation
vagcan faults             # read stored fault codes and freeze frames
vagcan watch              # live telemetry and charts
```

Needs an slcan USB-CAN adapter (`MKS CANable V2.0 Pro` — **remove the 120 Ω termination jumper/resistor** before connecting to a car) or the ESP32-C3 dash board. Does **not** work over proprietary VCDS `HEX-V2` / `VNCI` cables.

## Build your own dash

The standalone OLED dash is built from off-the-shelf parts:

- **MCU:** ESP32-C3 SuperMini (rev `v0.4` recommended for working BLE)
- **CAN transceiver:** 3.3 V `SN65HVD230` module (120 Ω terminator removed)
- **Display:** 3.12″ 256×64 SSD1322 OLED (4-wire SPI)
- **Power & wiring:** OBD-II plug + 12 V → 5 V buck converter (ignition-switched pin 1) + 3D-printed enclosure

Full parts list, wiring pinouts, SSD1322 SPI mod, and safety notes live in **[`docs/dash/hardware.md`](docs/dash/hardware.md)** *(step-by-step assembly guide and build photos: TODO)*. Firmware configuration and flashing: **[`docs/dash/guide.md`](docs/dash/guide.md)**.

## Tested on

| Car | Platform | Adapter |
|---|---|---|
| Škoda Octavia III FL, 2017 | MQB | MKS CANable V2.0 Pro (slcan) |
| Škoda Octavia III FL, 2017 | MQB | ESP32-C3 SuperMini + SN65HVD230 CAN transceiver (OLED dash + Android Auto over BLE on MIB2 8″) |

## Documentation

### Using `vagcan`

| Document | Covers |
|---|---|
| [`docs/setup.md`](docs/setup.md) | Requirements, installation, ODIS / VCDS setup, source switching, and `~/.vagcan/` file layout |
| [`docs/commands.md`](docs/commands.md) | Full CLI reference (`info`, `units`, `faults`, `adaptations`, `watch`, `measure`, `vagcan dev`), USB/BLE transport |
| [`docs/odis-project-mapping.md`](docs/odis-project-mapping.md) | Platform-to-ODIS project lookup table (VW, Audi, Škoda, SEAT) |
| [`docs/virtual-car.md`](docs/virtual-car.md) | Virtual car (`vagcan dev sim`) profile format and end-to-end testing |

### Dash display & hardware

| Document | Covers |
|---|---|
| [`docs/dash/guide.md`](docs/dash/guide.md) | Configuring, building, flashing, and tuning the ESP32-C3 OLED dash (`dev dash edit`, `just fw-flash`, `dashcfg`) |
| [`docs/dash/hardware.md`](docs/dash/hardware.md) | Supported CAN adapters, BOM, 120 Ω termination removal, OBD-II / ESP32-C3 / SSD1322 wiring, rev `v0.4` BLE caveat, CAD |
| [`docs/dash/dash-toml.md`](docs/dash/dash-toml.md) | Complete `dash.toml` schema: channels, pages, setpoints, alarms, status strip, buttons, and cruise-stalk controls |
| [`docs/android-auto.md`](docs/android-auto.md) | Building, sideloading to a real car without Play Store (Shizuku-Next + KingInstaller), and importing profiles for Android Auto |

### Contributing & architecture

| Document | Covers |
|---|---|
| [`docs/development.md`](docs/development.md) | Rust 2024 / WASM / ESP32-C3 setup, `just` recipes, CI checks, and AI agent / external GSD workflow |
| [`ARCHITECTURE.md`](ARCHITECTURE.md) | System architecture, UDS/ISO-TP layering, data sources, crate map, and dash firmware invariants |
| [`docs/media-checklist.md`](docs/media-checklist.md) | Demo generation (`just demos`), hardware capture specs, EXIF stripping, and `README.md` media slot map |

## Roadmap

Updated 2026-12-31.

**Open**
- [ ] Page the dash with physical buttons on its pins
- [ ] Electrical consumption in watts in the dash strip beside voltage

<details>
<summary>Completed</summary>

- [x] Android Auto custom telemetry dashboard & companion app (`apps/android/`) over ESP32-C3 BLE with exported single-source per-car profiles (`vagcan export-profile` + LAN QR transfer), ride-along BLE batching, automatic quiet-OLED mode, visual alarms, `0–100` stopwatch, and read-only ECU faults
- [x] Read the car: identity, units, faults with decoded freeze frames (ODIS or VCDS alone), read-only adaptation channels (`adaptations`), OBD-II sensors, live values, acceleration timing with HTML report
- [x] Independent ODIS-Service and VCDS offline parsers (~3–4 s setup) with SQLite caching and source management (`setup --list` / `--drop`)
- [x] ESP32-C3 + 3.12″ SSD1322 OLED dash: status strip, per-channel alarms, multi-page values/charts, setpoint deviation, fault-count badge, cruise-stalk paging, on-board stopwatch, USB/BLE passthrough, and `slcan` adapter mode
- [x] Browser dash layout editor (`vagcan dev dash edit`) backed by embedded WebAssembly renderer
- [x] Virtual car simulator (`vagcan dev sim`), recorded drive dash replay (`dev recording dash`), and golden e2e suite (`just e2e`)

</details>

## License

Licensed under the [PolyForm Noncommercial License 1.0.0](LICENSE) — **non-commercial use only**. Free for personal, hobby, and educational use; commercial use and resale are not permitted.

> Required Notice: Copyright Pavel Smirnov (https://github.com/pashokitsme/vagcan)
