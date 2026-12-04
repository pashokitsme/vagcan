# Dash Display Guide

How to configure, build, flash, and tune the ESP32-C3 + 3.12″ 256×64 SSD1322 OLED dash display.

- Hardware BOM, wiring, OBD-II pinout, 120 Ω termination removal, and rev `v0.4` BLE notes: **[`docs/dash/hardware.md`](hardware.md)**
- Complete `dash.toml` schema (pages, channels, alarms, status strip, stalk buttons): **[`docs/dash/dash-toml.md`](dash-toml.md)**

## What it does

- Runs on an ESP32-C3 SuperMini + `SN65HVD230` CAN transceiver + 256×64 SSD1322 OLED (`vag-dash-fw`).
- Multi-page live telemetry (values pages, fixed-scale charts with setpoint deviation, acceleration stopwatch) with per-channel alarms that take over the screen and blink the offending cell.
- Status strip across the top: battery voltage, page title, stored fault-count warning badge, and USB/BLE link icons.
- Page switching and stopwatch control from the car's cruise-control stalk while cruise is off (or physical buttons).
- Acts as a USB/BLE UDS bridge for `vagcan` while keeping the OLED live, or as a plain slcan adapter (`--slcan` or the `slcan` image).

### Display demos

Rendered directly by `vag-dash-render` using real road-drive telemetry (peak boost pull and live boost curve):

| Drive values | Setpoint deviation | Boost chart |
|---|---|---|
| ![4-cell drive page with status strip and fault badge](../assets/oled/values.png) | ![Temperatures and actual vs specified boost deviation](../assets/oled/deviation.png) | ![Boost pressure chart from road drive](../assets/oled/chart.png) |
| **Alarm takeover** | **Stopwatch armed (`GO`)** | **`--slcan` adapter mode** |
| ![Alarm takeover with inverted coolant cell](../assets/oled/alarm.png) | ![Stopwatch armed for 0-60 0-100 0-150 km/h](../assets/oled/stopwatch.png) | ![SLCAN adapter mode screen with bit rate and counters](../assets/oled/adapter.png) |

## Build and flash

The firmware compiles a car's channels and pages directly into the image. Run these steps from a local clone after [`docs/setup.md`](../setup.md).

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

To look up channel ids, run `vagcan watch`, press `,`, and toggle "Key at the end of each row". Full schema reference: [`docs/dash/dash-toml.md`](dash-toml.md).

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
| Verify OLED wiring | `just fw-flash oledtest` |
| Plain USB-CAN adapter image | `just fw-flash slcan` |
| Mirror OLED over USB in terminal | `just dashsim` |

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
