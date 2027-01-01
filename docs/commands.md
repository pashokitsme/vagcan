# CLI Command Reference

All commands are strictly read-only — no coding, adaptation writes, fault clearing, or flashing.

## Vehicle commands

| Command | What it does |
|---|---|
| `vagcan` | Shows where you stand: adapter, car data, what to type next |
| `vagcan setup` | Reads an ODIS project or a VCDS installation, offline, in seconds (see [`docs/setup.md`](setup.md)) |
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
| `vagcan export-profile [VIN]` | Offline: exports a recorded car's units, channels, fault text, and optional `dash.toml` as a `.vagprofile` bundle (default `~/.vagcan/cars/<VIN>/profile.vagprofile`, `-o <PATH>`, or `--qr` for tokenized LAN QR transfer until Ctrl-C) |
| `--source odis\|vcds` | On car commands, `export-profile`, and `dev dash build`/`edit`: picks which source names everything for one run. One source per run, never mixed. Default: ODIS when present, else VCDS |
| `-v`, `-vv` | On any command. `-v`: data provenance, why a row is unnamed or skipped, caveats, timings. `-vv`: also every request and answer on the bus. Data goes to stdout, status and diagnostics to stderr |

### Demos

<img src="assets/demos/faults.webp" alt="vagcan faults grouped DTCs and freeze frames" width="760">

*`vagcan faults`: grouped fault codes with text and decoded freeze frames.*

<img src="assets/demos/measure.webp" alt="vagcan measure acceleration stopwatch" width="760">

*`vagcan measure`: acceleration run timing (`ARMED` → `RUN` → `DONE`) from the car's speed signal.*

<details>
<summary>More demos: info, units, and adaptations</summary>

<p><img src="assets/demos/info.webp" alt="vagcan info vehicle identity card" width="760"></p>
<p><img src="assets/demos/units.webp" alt="vagcan units control-unit table" width="760"></p>
<p><img src="assets/demos/adaptations.webp" alt="vagcan adaptations read-only channel dump" width="760"></p>

</details>

## Reading the car

```sh
vagcan info               # VIN, engine, gearbox
vagcan units --identify   # every control unit on the gateway list, each naming itself
vagcan faults             # stored fault codes and freeze frames (after setup)
vagcan adaptations 09     # one unit's adaptation channels and current values (parked, cable only)
vagcan watch              # live values from several units at once
```

Address a unit by its request id (always valid) or its VAG unit number when the active source numbers it (for example `vagcan faults --unit 01,713` or `vagcan watch --did 713:IDE00001`).

### Connecting over USB or BLE

| `--device` | Transport used |
|---|---|
| omitted | The single USB-CAN adapter or dash board on USB |
| serial path | That specific adapter or dash board on USB |
| `ble` | Dash board over BLE (prompts if multiple are visible) |
| `ble:<name>` | Specific dash board over BLE without prompting |

- `--ble` is shorthand for `--device ble` (ignition must be on): `vagcan faults --ble`.
- Add `--slcan` to use a USB-connected dash board as a plain slcan adapter for one command (`vagcan --slcan dev sniff`).
- **macOS Bluetooth note:** grant Bluetooth access to your terminal in System Settings → Privacy & Security → Bluetooth. Terminals embedded inside IDEs or agent tools may be terminated silently by macOS Bluetooth TCC — run `vagcan --ble` and `dashcfg` from Terminal.app.

**No car or adapter yet?** Offline commands include `vagcan setup`, `vagcan dev sim`, `vagcan dev vcds names <text>`, and `vagcan dev recording …`.

## Development commands — `vagcan dev`

| Command | What it does |
|---|---|
| `dev sniff` | Records raw CAN frames. Listen-only by default. Reports dropped frames if the adapter can tell |
| `dev sim` | Runs a virtual car on a pseudo-terminal: every car command runs against it through `--device`. `--from` generates a profile from a recording, capture, or `units.json`. See [`docs/virtual-car.md`](virtual-car.md) |
| `dev glossary` | Manages custom channel names in `~/.vagcan/names.csv` |
| `dev recording` | Works on recorded drives: `discover` finds gear and mode channels, `dash` replays a recording on the dash panel in the terminal |
| `dev vcds` | Works on VCDS files: label lookup, name search, `.rod` inspection, log analysis |
| `dev dash build` | Builds the dash configuration (`plan.json`, `plan.rs`) for one car, offline |
| `dev dash edit` | Browser layout editor drawn by the board's own renderer (WebAssembly), using your car's channels. Saving validates with `dev dash build` before updating `dash.toml` |
