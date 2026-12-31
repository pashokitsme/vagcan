# Installation & Setup

How to install `vagcan`, index diagnostic data from ODIS-Service or VCDS, and where files are stored.

## Requirements

- **Rust stable**, edition 2024 (MSRV 1.85).
- **An slcan USB-CAN adapter.** Developed and tested primarily on `MKS CANable V2.0 Pro`. No driver is needed: it enumerates as a serial port. See [`docs/dash/hardware.md`](dash/hardware.md) for wiring and termination requirements.
- **`espflash`** (optional, for flashing the ESP32-C3 dash board): `cargo install espflash --locked`.
- **Diagnostic data**, for names and scaled readings instead of raw bytes: an **ODIS-Service project** for your car's platform, or a **VCDS installation**. `vagcan setup` offers to download either if you have neither.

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

The stopwatch is `vagcan measure`. Remove an older standalone binary with `cargo uninstall vag-cli-measure`.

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

## Setting up diagnostic data

```sh
vagcan setup                          # pick a source (or download ODIS/VCDS) from a menu
vagcan setup ~/Downloads/SK37X        # pass an extracted folder
vagcan setup ~/Downloads/SK37X.zip    # or pass a project .zip archive directly
vagcan setup --download SK37X         # download a hosted ODIS project and index it
```

`setup` reads one of two diagnostic sources once, offline. The car is not needed.

### An ODIS-Service project (preferred)

ODIS-Service is VW's dealer diagnostic software.

- Data is organized as one **project per platform** (for example `SK37X` covers Octavia III, Karoq, and Kodiaq).
- A single project describes channels, byte layouts, scalings, and fault text for every control-unit variant.
- `info`, `units`, `faults`, `watch`, `measure`, and the dash all run from an ODIS project alone. It parses in seconds.
- `vagcan setup` accepts either an extracted project folder or a `.zip` archive directly (unpacked into a temporary directory and cleaned up automatically; downloaded ODIS `.zip` archives are also removed after indexing).

1. Find your platform's project name in [`docs/odis-project-mapping.md`](odis-project-mapping.md).
2. Download a hosted project (`SK37X`, `SK38X`, `SK38XPA`, `VW37X`, `VW38X`, `VW38XPA`, `AU37X`, `AU38X`, `AU38XPA`) or point `setup` at your local folder / `.zip`:

   ```sh
   vagcan setup --download SK37X
   # or from a local folder / .zip archive:
   vagcan setup ~/Downloads/SK37X.zip
   ```

   Set `VAGCAN_ARCHIVE_BASE=https://your-host` to fetch other platform `.zip` archives from a custom file server (`<base>/odis/<PROJECT>.zip`).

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

### Both sources

The first menu entry of `vagcan setup` indexes both sources. They remain strictly independent: a run reads **one** source for everything (channels, scalings, fault text, freeze frames, adaptations) and never mixes fields between them.

- An ODIS project is stored in `~/.vagcan/data/<project id>/`, one per platform.
- The VCDS installation is stored in `~/.vagcan/vcds/`, one per machine.
- Car commands default to the car's ODIS project when present, otherwise VCDS.
- Per-car data is stored in `~/.vagcan/cars/<VIN>/`.

Override the active source:

| Scope | Command / setting |
|---|---|
| One command | `vagcan --source vcds watch` |
| One shell or firmware build | `export VAGCAN_SOURCE=vcds` |
| Every run | `[source] use = "vcds"` in `~/.vagcan/config.toml` |

Precedence: `--source` > `VAGCAN_SOURCE` > `config.toml`. Requesting a source that is not set up returns an error rather than falling back to the other.

### Listing and removing sources

| Command | What it does |
|---|---|
| `vagcan setup --list` | Lists each configured source (`vcds` first, then projects): id (`v1`, `p1`, or `<PROJECT>:<n>` with multiple projects), kind, project, language, timestamp, channels, path (`-v` adds cache details) |
| `vagcan setup --drop vcds` | Removes the VCDS store, its rows, log, and any downloaded `vendor/vcds-en` (prompts for confirmation) |
| `vagcan setup --drop odis` | Removes the current project's ODIS source and rows, vacuums the cache, and removes the project if empty (prompts for confirmation) |
| `vagcan setup --drop <id>` | Drops a specific source by id or project name from `--list` (e.g. `SK37X`, `SK37X:1`, `v1`, `p1`) |
| `vagcan setup --drop <id> --yes` | Skips confirmation (required when non-interactive) |

- Source metadata lives in each store's `cache.sqlite` `source` table.
- Older per-project VCDS stores migrate automatically to `~/.vagcan/vcds/` on first run.
- `stale` in `--list` marks a legacy relative path (drop by id); `gone` marks a moved folder whose cached rows still work.
- Re-running `setup` on the same folder refreshes its rows in place without duplicating sources.

## Where files are stored

Everything lives under `~/.vagcan/`. Nothing is written into the repository checkout.

```
~/.vagcan/
  config.toml           settings: current project, source, name language, fault language, favourites
  names.csv             custom channel names (vagcan dev glossary)
  rod/                  VCDS .rod files and fault text (only created when VCDS is set up)
  vendor/               downloaded VCDS files (kept for on-demand unit channel indexing; zip removed after unpack)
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

- **Safe to delete**: `rod/`, `vendor/`, `vcds/`, and everything in `data/<project id>/` except `measurements/` (`vagcan setup` rebuilds them).
- **Custom location**: set `VAGCAN_HOME=/absolute/path` to override `~/.vagcan`.
- **Tests**: test builds always use a temporary directory and never touch `~/.vagcan`.
