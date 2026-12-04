# Dash & CAN adapter hardware

Supported CAN adapters, dash bill of materials, bus termination rules, OBD-II and ESP32-C3 wiring, OLED 4-wire SPI modification, chip-revision notes, and bench safety.

## Supported CAN adapters

| Adapter | Status | Notes |
|---|---|---|
| `MKS CANable V2.0 Pro` | Tested | slcan over USB serial; works out of the box (other CANable 2.0 slcan boards likely work) |
| `ESP32-C3 SuperMini` + `SN65HVD230` | Tested | Needs soldering; runs the `dash` or `slcan` firmware from this repository |

`HEX-V2`, `VNCI`, and similar proprietary diagnostic interfaces do **not** work: they do not pass raw CAN frames as plain slcan data.

## Dash bill of materials (BOM)

| Part | Spec / notes |
|---|---|
| `ESP32-C3 SuperMini` | Prefer silicon rev `v1.1+` if you want BLE (see [Chip revision `v0.4` BLE caveat](#chip-revision-v04-ble-caveat)). USB-C power and external power are mutually exclusive — never power both at once. |
| `SN65HVD230` CAN transceiver | Genuine TI 3.3 V part (`VP230` marking per SLOS346O). Counterfeit blue marketplace `VP230` modules often receive frames fine but fail to drive a 60 Ω bus; see [`research/dash/can-bring-up.md`](../../research/dash/can-bring-up.md). |
| `SSD1322` 3.12″ OLED module | 256×64 monochrome, 16-pin header, configured for 4-wire SPI (`R6 → R5`). |
| 12 V → 3.3 V buck converter | E.g. `MP1584EN`, fed from OBD-II pin 1 (ignition-switched +12 V). |
| OBD-II J1962 male plug | Avoid overheating pins while soldering — warped plastic lets CAN pins back out once seated. Verify a steady ~60 Ω across CAN-H and CAN-L with the plug seated and released. |

## 120 Ω bus termination removal (mandatory)

> **Remove the 120 Ω termination jumper or resistor (`121`) on both the CANable and the `SN65HVD230` module before connecting to a car.**

A car's diagnostic CAN bus is already terminated at both ends (~60 Ω total). Adding a third 120 Ω terminator loads the bus down to 40 Ω and degrades signal integrity. Keep a 120 Ω terminator fitted only on a standalone two-node desk bench.

## OBD-II J1962 pinout

| OBD-II pin | Signal | Notes |
|---|---|---|
| 6 | `CAN-H` | Diagnostic CAN high |
| 14 | `CAN-L` | Diagnostic CAN low |
| 4 or 5 | `GND` | Chassis / signal ground |
| 1 | `+12 V` (ignition-switched) | Preferred power source for the dash — powers off with ignition |
| 16 | `+12 V` (constant) | Battery live; use only if continuous power is wanted |

Quick harness checks before plugging in electronics:

- **Ignition off**: ~60 Ω across `CAN-H` and `CAN-L`, measured with the plug seated and **released** (wiggle the harness — a loose pin often reads ~69 Ω while pressed and open when let go).
- **Ignition on**: `CAN-H` > 2.5 V and `CAN-L` < 2.5 V relative to `GND`.

## ESP32-C3 CAN transceiver wiring

| ESP32-C3 | `SN65HVD230` | Notes |
|---|---|---|
| `GPIO6` | `D` (TXD) | CAN transmit |
| `GPIO1` | `R` (RXD) | CAN receive — **3.3 V logic only** |
| `3.3V` | `VCC` | **Strictly 3.3 V.** `GPIO1` is not 5 V tolerant; never run the transceiver on 5 V without a voltage divider on `R`. |
| `GND` | `GND` | Common ground |

Optional physical buttons (`[[button]]` in `dash.toml`) wire to `GPIO3`, `GPIO4`, or `GPIO5`. `GPIO9` is `BOOT` and `RESET` is hardware reset — neither is available as a button input.

## SSD1322 3.12″ OLED 4-wire SPI mod (`R6 → R5`) & wiring

On Ver 2.1 16-pin `SSD1322` modules, move the mode-selection resistor from **`R6` to `R5`** to select **4-wire SPI** (default ships set for parallel / 3-wire mode).

| OLED module pin | ESP32-C3 | Notes |
|---|---|---|
| 1 `GND` | `G` | Ground |
| 2 `VCC` | Supply | Match the module's voltage rating |
| 4 `SCLK` | `GPIO10` | SPI clock |
| 5 `SDIN` | `GPIO8` | SPI MOSI; shares the board's blue LED, which flickers with panel data |
| 14 `D/C` | `GPIO0` | Data / Command |
| 15 `RES` | `GPIO21` | Reset |
| 16 `CS` | `GPIO20` | Chip select |

Leave module pins **3** and **6** unconnected; tie pins **7–13** to `GND`.

Verify the panel wiring immediately after soldering by flashing the built-in test pattern:

```sh
just fw-flash oledtest
```

## Chip revision `v0.4` BLE caveat

Check the board's silicon revision over USB:

```sh
just fw-info
```

`ESP32-C3` rev **`v0.4`** hangs inside `btdm_controller_enable(BLE)` under `esp-wifi 0.15.1` (rev **`v1.1`** works normally; full investigation in [`research/dash/ble-controller-hang.md`](../../research/dash/ble-controller-hang.md)).

On a rev `v0.4` board, build and flash `dash` without BLE:

```sh
just fw-flash dash --no-default-features
```

## Bench tools & safety warning

> **`just bench` flashes `cantx` (`--features bench`), which floods `0x7E0` at the bus ceiling from power-on and does NOT flash `dash` back.**

Never plug a board running a `bench` image (`cantx`, `cantest`, `rxprobe`) into a car. Always reflash `dash` or `slcan` after bench testing:

```sh
just fw-flash          # reflashes dash
# or:
just fw-flash slcan    # plain USB-CAN adapter image
```

For configuring channels, pages, alarms, and cruise-stalk controls, see [`dash-toml.md`](dash-toml.md). For firmware build commands and static-RAM budget checks (`just fw-ram`), see [`../development.md`](../development.md).

## Enclosure & CAD

The snap-in flat enclosure CAD lives outside this repository at `~/CAD/projects/vagcan/`, sized for Bambu A1 tolerances (`0.1 mm` XY clearance, `1.2 mm` solder rails). For upcoming real-hardware photo and OLED video slots, see [`../media-checklist.md`](../media-checklist.md).

## Assembly walkthrough

*TODO: step-by-step soldering, bench power-up, enclosure fitment, and vehicle installation photos (tracked in [`docs/media-checklist.md`](../media-checklist.md)).*
