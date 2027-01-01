# Media checklist & demo asset workflow

Visual assets in `README.md` are split into two groups:

- **Shipped demos in git**: OLED display demos (`docs/assets/oled/`) and animated terminal demos (`docs/assets/demos/`).
- **Real-world captures**: hardware photos, OLED videos, and browser screenshots captured on physical hardware and swapped into `<!-- MEDIA SLOT: ... -->` anchors in `README.md`.

## Shipped visuals

### Dash OLED display demos (`docs/assets/oled/`)

Rendered with the board's own `vag-dash-render` crate at 4× scale (`1032×264` PNG) using anonymized road-drive telemetry:

| File | Shows |
|---|---|
| [`docs/assets/oled/values.png`](assets/oled/values.png) | 4-cell drive page with status strip, USB + BLE icons, and fault badge |
| [`docs/assets/oled/deviation.png`](assets/oled/deviation.png) | Temperatures and actual vs. specified boost setpoint deviation |
| [`docs/assets/oled/chart.png`](assets/oled/chart.png) | Fixed-scale boost chart from a road pull with setpoint deviation |
| [`docs/assets/oled/alarm.png`](assets/oled/alarm.png) | Alarm takeover with inverted coolant cell and failing fault badge |
| [`docs/assets/oled/stopwatch.png`](assets/oled/stopwatch.png) | 0–60 / 0–100 / 0–150 km/h stopwatch armed (`GO`) |
| [`docs/assets/oled/adapter.png`](assets/oled/adapter.png) | `--slcan` adapter mode screen with bit rate and RX/TX counters |

You can also dump the built-in renderer test gallery locally with `just dashsim --preview /tmp/oled-out`.

### Animated terminal demos (`docs/assets/demos/`)

Rendered locally with `just demos` (Charm VHS + `vagcan dev sim` + `img2webp`). Not run in CI.

| File | Command shown | Placement in `README.md` |
|---|---|---|
| `docs/assets/demos/watch.webp` | `vagcan watch` live TUI telemetry & chart | Above-the-fold hero |
| `docs/assets/demos/faults.webp` | `vagcan faults` grouped DTCs + freeze frames | Feature section |
| `docs/assets/demos/measure.webp` | `vagcan measure` acceleration timing run | Feature section |
| `docs/assets/demos/info.webp` | `vagcan info` vehicle identity card | Expandable showcase (`<details>`) |
| `docs/assets/demos/units.webp` | `vagcan units` control-unit list | Expandable showcase (`<details>`) |
| `docs/assets/demos/adaptations.webp` | `vagcan adaptations 09` read-only channel dump | Expandable showcase (`<details>`) |

### Browser UI screenshots (`docs/assets/ui/`)

| File | Command shown | Placement in `README.md` |
|---|---|---|
| [`docs/assets/ui/dash-edit.webp`](assets/ui/dash-edit.webp) | `vagcan dev dash edit <VIN>` WebAssembly layout editor | Dash display section |

## Hardware photo, OLED video, and browser UI capture checklist

Capture these on physical hardware and optimize them before committing or uploading:

| Slot ID | Subject | Format & target size | Notes |
|---|---|---|---|
| `dash-hero-in-car` | Assembled dash OLED mounted in-car (day & night lighting) | `.webp`, 1400 px wide, `<250 KB` | Strip EXIF/GPS; frame cleanly with no license plate or personal VIN visible |
| `dash-bench-setup` | Desk bench setup: ESP32-C3 SuperMini + SN65HVD230 + SSD1322 OLED + CANable + OBD-II plug | `.webp`, 1400 px wide, `<250 KB` | Well-lit overhead or 45° shot showing wiring clearly; strip EXIF/GPS |
| `dash-oled-video` | 5–10 s phone video of live OLED: cruise-stalk paging, alarm blink takeover, 0–100 stopwatch run | `.mp4` (H.264 `yuv420p`, muted), `≤10 MB` | Upload via GitHub `user-attachments` bare URL; never commit raw `.mp4` files to git |
| `android-auto-in-car` | Android Auto dashboard on a real head unit (telemetry tiles, ECU faults, `0–100` stopwatch) | `.webp`, 1400 px wide, `<250 KB` | Strip EXIF/GPS; keep personal VIN or plate out of frame |
| `measure-view-chart` | Browser screenshot of `vagcan measure view` HTML report chart | `.png` or `.webp`, `1280×800` | Strip personal VIN if taken from a real-car session |

## README slot map

Each `<!-- MEDIA SLOT: <id> (see docs/media-checklist.md) -->` HTML comment in `README.md` marks where a remaining real-world capture drops in:

| HTML comment in `README.md` | Target path or URL | Replacement Markdown |
|---|---|---|
| `<!-- MEDIA SLOT: dash-hero-in-car (see docs/media-checklist.md) -->` | `docs/assets/hardware/dash-in-car.webp` | `![vagcan dash mounted in-car](docs/assets/hardware/dash-in-car.webp)` |
| `<!-- MEDIA SLOT: dash-bench-setup (see docs/media-checklist.md) -->` | `docs/assets/hardware/dash-bench.webp` | `![ESP32-C3 dash bench setup](docs/assets/hardware/dash-bench.webp)` |
| `<!-- MEDIA SLOT: dash-oled-video (see docs/media-checklist.md) -->` | GitHub `user-attachments` `.mp4` URL | Paste the bare `https://github.com/user-attachments/assets/...` URL on its own line (GitHub renders an inline video player) |
| `<!-- MEDIA SLOT: android-auto-in-car (see docs/media-checklist.md) -->` | `docs/assets/hardware/android-auto-in-car.webp` | `![vagcan Android Auto dashboard on head unit](docs/assets/hardware/android-auto-in-car.webp)` |
| `<!-- MEDIA SLOT: measure-view-chart (see docs/media-checklist.md) -->` | `docs/assets/ui/measure-view.webp` | `![vagcan measure view HTML report](docs/assets/ui/measure-view.webp)` |

## EXIF/GPS stripping & optimization commands

Always strip metadata (`-map_metadata -1` / `cwebp`) before committing photos or uploading videos so GPS coordinates, camera serial numbers, and timestamps never enter git history.

### Photos (`sips` + `ffmpeg` + `cwebp`)

```sh
# 1. Resize to max 1400 px wide on macOS
sips -Z 1400 raw-photo.jpg --out /tmp/resized.jpg

# 2. Strip all EXIF/GPS/XMP metadata
ffmpeg -y -i /tmp/resized.jpg -map_metadata -1 -c:v copy /tmp/stripped.jpg

# 3. Encode to lightweight WebP (also strips metadata by default)
cwebp -q 82 -m 6 /tmp/stripped.jpg -o docs/assets/hardware/dash-in-car.webp

# Optional verification (requires exiftool): strip in place and confirm zero GPS/EXIF tags
exiftool -all= /tmp/stripped.jpg
exiftool docs/assets/hardware/dash-in-car.webp
```

### Browser screenshots (`cwebp`)

```sh
cwebp -lossless -m 6 raw-screenshot.png -o docs/assets/ui/dash-edit.webp
# Or lossy if over 200 KB:
cwebp -q 90 -m 6 raw-screenshot.png -o docs/assets/ui/dash-edit.webp
```

### OLED phone video (`ffmpeg` → GitHub `user-attachments`)

Do not commit `.mp4` files to git. Strip audio and metadata, encode H.264 `yuv420p` for browser compatibility, keep under 10 MB, then drop the file into a GitHub issue/PR comment to get a `user-attachments` URL:

```sh
ffmpeg -y -i raw-oled.mov \
  -an -map_metadata -1 \
  -vf "scale='min(1280,iw)':-2" \
  -c:v libx264 -pix_fmt yuv420p -crf 24 -movflags +faststart \
  /tmp/dash-oled-demo.mp4
```

## Real-car terminal demo swap-in workflow

`just demos` defaults to the synthetic profile in `docs/demos/car.toml` and an ephemeral synthetic ODIS SQLite fixture. To re-render the terminal `.webp` demos against a real car (or a profile captured from one) without committing personal data:

1. **Create a local profile outside git** (using a sanitized placeholder VIN if publishing):

   ```sh
   vagcan dev sim --from ~/.vagcan/cars/<VIN>/units.json \
     --from /path/to/drive.csv \
     --vin SIMVIN00000000001 > /tmp/real-car.toml
   ```

2. **Render the `.webp` demos** against that local profile and your local `~/.vagcan` label cache:

   ```sh
   VAGCAN_DEMO_CAR=/tmp/real-car.toml VAGCAN_DEMO_HOME=~/.vagcan just demos
   ```

   Or record directly against a live USB-CAN adapter (parked car, ignition on):

   ```sh
   VAGCAN_DEMO_DEVICE=/dev/cu.usbmodem1101 VAGCAN_DEMO_HOME=~/.vagcan just demos
   ```

3. **Review every `.webp` before committing**:
   - Confirm no private VIN, license plate, or local home path leaks into the frames.
   - Confirm file sizes stay reasonable (target `150 KB–800 KB` per `.webp`).
   - Confirm `/tmp/real-car.toml` stays outside the repository.
4. **Commit the updated `docs/assets/demos/*.webp`** files.
