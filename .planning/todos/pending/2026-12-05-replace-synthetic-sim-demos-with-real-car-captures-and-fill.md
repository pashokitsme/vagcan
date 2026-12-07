---
created: 2026-12-04T21:11:02.731Z
title: Replace synthetic SIM demos with real-car captures and fill missing media slots
area: docs
severity: major
files:
  - README.md:10-64
  - docs/demos/car.toml
  - docs/demos/run-demos.sh
  - docs/media-checklist.md:37-142
  - docs/dash/hardware.md
---

## Problem

All five shipped CLI terminal demos (`docs/assets/demos/*.webp`) still run against the synthetic `SIM*` fixture (`SIMVIN00000000001`, `SIM 1.8T ENGINE`, `SIM 7-SPD DCT`, `SIM906000A`, `EV_SimEngine`, `Made-up ...` DTCs), and five `<!-- MEDIA SLOT: ... -->` anchors in `README.md` plus the assembly walkthrough in `docs/dash/hardware.md` still have no real-world captures.

Before public release, visitors landing on `README.md` should see real VAG control-unit output, real DIDs/scalings, real hardware photos/video, and the browser UI — with personal VINs and EXIF/GPS metadata sanitized.

### 1. Existing demos to rebuild on real car data (remove all `SIM*` / `Made-up` output)

| Asset | What is still synthetic / `SIM*` today | Target real-data rebuild |
|---|---|---|
| `docs/assets/demos/watch.webp` | ✅ Done (rebuilt from real 10 Hz `drive-watch.csv` on `01 1.8l R4 TFSI` + `02 GSG DQ200G2_M`, real DIDs `202A/2029`, `202F`, `F405`, `F40C`, `028D`, `F40D`) | — |
| `docs/assets/demos/measure.webp` | Deferred until dry spring roads (winter safety); still synthetic `SIMVIN` | Re-record with a real anonymized car profile + vehicle mass/power config in dry weather |
| `docs/assets/demos/info.webp` | ✅ Done (rebuilt on anonymized 15-unit MQB profile `TMBAJ7NE0H0000000` + ODIS `SK37X`) | — |
| `docs/assets/demos/units.webp` | ✅ Done (rebuilt on anonymized 15-unit MQB profile `TMBAJ7NE0H0000000` + ODIS `SK37X`, all 15 named) | — |
| `docs/assets/demos/faults.webp` | ✅ Done (rebuilt from real `faults-vv.log` on `70E BCM MQBAB M+` + `714 KOMBI` with decoded VCDS English freeze frames) | — |

### 2. New demos & real-world captures still needed

| Slot / Asset | Target file / URL | What to build / capture |
|---|---|---|
| `dash-hero-in-car` | `docs/assets/hardware/dash-in-car.webp` | Mounted 256×64 OLED dash photo in the car (day/night lighting, 1400 px wide, `<250 KB`, EXIF/GPS stripped, no license plate or personal VIN) |
| `dash-bench-setup` | `docs/assets/hardware/dash-bench.webp` | Overhead / 45° bench photo of ESP32-C3 SuperMini + SN65HVD230 + SSD1322 OLED + CANable + OBD-II plug showing wiring cleanly (1400 px wide, `<250 KB`, EXIF/GPS stripped) |
| `dash-oled-video` | GitHub `user-attachments` `.mp4` URL (≤10 MB, H.264 `yuv420p`, muted, no EXIF) | 5–10 s phone video of live OLED in-car: cruise-stalk paging, alarm blink takeover, and 0–100 stopwatch run |
| `dash-edit-ui` | `docs/assets/ui/dash-edit.webp` | ✅ Done (`2560×1600` lossless WebP, 90.6 KB, wired into `README.md`, VIN masked as `TMBAJ7NE0H0000000`) |
| `measure-view-chart` | `docs/assets/ui/measure-view.webp` | Browser screenshot (`1280×800`) of `vagcan measure view` HTML report chart from a real 0–100 run (speed, acceleration, boost, power) |
| Dash assembly photos + walkthrough | `docs/dash/hardware.md` (`## Assembly walkthrough` TODO) | Step-by-step wiring/soldering/enclosure assembly guide and photos for the "Build your own dash" section |
| New CLI demos (optional) | `docs/assets/demos/adaptations.webp` | ✅ Done (rebuilt from real `adapt-09-vv.log`, 132 answered DIDs / 2419 channels on `09 70E BCM MQBAB M+`, wired into `README.md` + `docs/commands.md`) |

## Solution

1. **Terminal `.webp` rebuilds (no `SIM*`):**
   - Generate a local, anonymized car profile outside git (`/tmp/real-car.toml`) from `~/.vagcan/cars/<VIN>/units.json` and a real high-rate drive log (keeping the personal VIN masked, e.g. `TMBAJ7NE0H0XXXXXX`), then run:
     ```sh
     VAGCAN_DEMO_CAR=/tmp/real-car.toml VAGCAN_DEMO_HOME=~/.vagcan just demos
     ```
     (or live parked capture via `VAGCAN_DEMO_DEVICE=/dev/cu.usbmodem... VAGCAN_DEMO_HOME=~/.vagcan just demos` for `info`, `units`, `faults`, `adaptations`).
   - Add `docs/demos/adaptations.tape` (and optionally `sensors.tape`) to `docs/demos/run-demos.sh` using the same Noir `common.tape`.
   - Keep `docs/demos/car.toml` + `mkfixture.py` purely synthetic in git for `vagcan dev sim docs/demos/car.toml` ("Try it without a car") and zero-dependency local testing, while the rendered `docs/assets/demos/*.webp` showcase sanitized real-car output.
2. **Real-world captures & browser screenshots:**
   - Follow `docs/media-checklist.md` optimization + EXIF/GPS stripping commands (`sips` + `ffmpeg -map_metadata -1` + `cwebp`) and drop each asset into its corresponding `<!-- MEDIA SLOT: ... -->` anchor in `README.md`.
   - Complete the `## Assembly walkthrough` section in `docs/dash/hardware.md`.
3. **Privacy check before committing:** verify every frame and image contains zero personal VINs, license plates, local home paths, or EXIF/GPS tags.
