---
phase: 05-documentation-overhaul-visual-demo-pipeline
plan: 02
subsystem: docs
tags: [vhs, demos, webp, img2webp, vag-uds-sim, synthetic-fixture, justfile]

requires:
  - phase: 05-documentation-overhaul-visual-demo-pipeline
    provides: docs/media-checklist.md and docs/development.md documenting `just demos` and env overrides
provides:
  - Charm VHS 0.12.1 and ttyd 1.7.7 installed locally via Homebrew
  - 100% synthetic virtual-car profile (`docs/demos/car.toml`, VIN `SIMVIN00000000001`) supporting `info`, `units --identify`, `faults`, `watch` (looping waveforms), and `measure` (0->105.5 km/h 3-gear pull + coastdown)
  - Synthetic vag-data-db schema v6 ODIS SQLite fixture + `config.toml` generator (`docs/demos/mkfixture.py`)
  - Shared VHS preset (`docs/demos/common.tape`), 5 command tapes (`info`, `units`, `faults`, `watch`, `measure`), and deterministic harness (`docs/demos/run-demos.sh`) with PTY readiness check, `EXIT` trap, per-tape isolated `VAGCAN_HOME`, non-`test-root` release build, and `VAGCAN_DEMO_DEVICE`/`VAGCAN_DEMO_CAR`/`VAGCAN_DEMO_HOME` overrides
  - Local-only `just demos` recipe in `justfile` (excluded from `just check` and `.github/workflows/ci.yml`)
  - Five visually and structurally verified animated `.webp` demos in `docs/assets/demos/` (1.91 MB total)
affects:
  - 05-03-PLAN (README.md embeds `watch.webp`, `faults.webp`, `measure.webp`, `info.webp`, and `units.webp` from `docs/assets/demos/`)

tech-stack:
  added:
    - vhs 0.12.1 (Homebrew, local demo rendering only)
    - ttyd 1.7.7 (Homebrew dependency of vhs)
  patterns:
    - VHS composited MP4 -> `ffmpeg` PNG frame extraction -> consecutive-frame deduplication -> `img2webp -loop 0 -lossy -q 75 -m 4` animated WebP pipeline
    - Per-tape fresh `vagcan dev sim` + ephemeral synthetic `VAGCAN_HOME` with `EXIT` trap cleanup and env overrides for real-car recordings

key-files:
  created:
    - docs/demos/car.toml
    - docs/demos/mkfixture.py
    - docs/demos/common.tape
    - docs/demos/info.tape
    - docs/demos/units.tape
    - docs/demos/faults.tape
    - docs/demos/watch.tape
    - docs/demos/measure.tape
    - docs/demos/run-demos.sh
    - docs/assets/demos/info.webp
    - docs/assets/demos/units.webp
    - docs/assets/demos/faults.webp
    - docs/assets/demos/watch.webp
    - docs/assets/demos/measure.webp
  modified:
    - justfile

key-decisions:
  - "Render VHS tapes to composited `target/demo-frames/<name>.mp4` then extract PNGs via `ffmpeg` and encode via `img2webp` instead of VHS raw `Output frames/`, because VHS 0.12.1 `Output dir/` writes uncomposited xterm layers without WindowBar, Padding, Margin, BorderRadius, or cursor"
  - "Spawn a fresh `vagcan dev sim` and fresh synthetic `VAGCAN_HOME` per tape (when env overrides are unset) with a 0..5500 ms standstill window before the 0->105.5 km/h pull so `units --identify` passes `require_stationary`, `measure` arms reliably (`ARMING -> ARMED -> RUN -> DONE`), and `watch` renders live Braille waveforms + gear shifts"
  - "Tune `img2webp` to `-loop 0 -lossy -q 75 -m 4` with consecutive identical-frame coalescing so all 5 demos render quickly (<90 s total) and stay well below 1 MB each (1.91 MB total)"

patterns-established:
  - "`just demos` is strictly local-only and excluded from `just check` and `.github/workflows/ci.yml`"
  - "Zero real VINs, real part numbers, or vendor files anywhere under `docs/demos/`"

requirements-completed:
  - DOCS-04

duration: 19min
completed: 2026-12-04
status: complete
commits: 3
plan_head_before: f7ec954e019f96ae821fdaa8c78ab941f9fdf44c
plan_head_after: 0c34d1e86917c2bb9442df34d6766f784ea5f4ce
actuals:
  tokens: 8587
  tasks: 3
  commits: 3
---

# Phase 5 Plan 02: Charm VHS Synthetic Demo Pipeline Summary

**Installed Charm VHS 0.12.1 (`ttyd 1.7.7`), built the 100% synthetic `docs/demos/` terminal demo pipeline (`car.toml`, `mkfixture.py`, `common.tape`, 5 tapes, `run-demos.sh`) wired to local-only `just demos`, and rendered all 5 verified animated `.webp` demos into `docs/assets/demos/` (1.91 MB total).**

## Performance

- **Duration:** 19 min (includes `brew install vhs` and initial release build of `vagcan`)
- **Started:** 2026-12-04T19:09:49Z
- **Completed:** 2026-12-04T19:29:00Z
- **Tasks:** 3
- **Files created/modified:** 15 (9 pipeline files + 5 animated `.webp` demos + `justfile`)

## Accomplishments

- Installed Charm VHS (`0.12.1`) and `ttyd` (`1.7.7`) via `brew install vhs` alongside existing `img2webp` (`1.6.0`) and `ffmpeg` (`9.1`).
- Built 100% synthetic `docs/demos/car.toml` (`SIMVIN00000000001`, 6 units including silent `70E`, synthetic faults + freeze frames, and a 14 s looping profile with 5.5 s standstill window -> 3-gear 0–105.5 km/h pull -> smooth coastdown) and `docs/demos/mkfixture.py` (exact `vag-data-db` schema v6 ODIS SQLite fixture with `units_at`/`adaptations_at`, hex integer VAG addresses in `unit_name`, `upper = raw` on `reading_level`, `FFMUX` freeze-frame rows with `lead = 100 + record_length`, and `config.toml` watch favourites/charted channels).
- Authored `docs/demos/common.tape` (Cascadia Mono NF, Catppuccin Mocha, Colorful WindowBar, 20 fps, Columns/Rows geometry), all 5 command tapes (`info.tape`, `units.tape` running `vagcan units --identify`, `faults.tape`, `watch.tape` opening live Braille charts with `g`, `measure.tape` waiting for `DONE` on `0-60,0-100`), and `docs/demos/run-demos.sh` (clean non-`test-root` release build, PTY `-c` readiness polling, `EXIT` trap killing `SIM_PID` and removing temp dirs, per-tape isolated synthetic `VAGCAN_HOME`, optional `VAGCAN_DEMO_STILL_DIR`, and `VAGCAN_DEMO_DEVICE`/`VAGCAN_DEMO_CAR`/`VAGCAN_DEMO_HOME` overrides).
- Wired local-only `just demos` in `justfile` (explicitly kept out of `just check` and `.github/workflows/ci.yml`).
- Rendered and visually spot-checked all 5 animated `.webp` demos in `docs/assets/demos/`:
  - `docs/assets/demos/info.webp`: **27,620 B** (RIFF/WEBP/ANIM verified)
  - `docs/assets/demos/units.webp`: **41,792 B** (full 6-unit table with `✓`/`✗` and `70E (no answer)`)
  - `docs/assets/demos/faults.webp`: **54,310 B** (grouped faults with synthetic ODIS text + decoded freeze frames)
  - `docs/assets/demos/watch.webp`: **847,288 B** (live telemetry table + twin sawtooth RPM/boost Braille curves)
  - `docs/assets/demos/measure.webp`: **934,190 B** (`ARMING -> ARMED -> RUN -> DONE` closing `0-60 ≈2.70 s` and `0-100 ≈5.19 s`)
  - **Total:** **1,905,200 B** (~1.91 MB, well under the 4.5 MB ceiling; zero `test-root` banners, zero real VINs/part numbers, zero orphaned `vagcan dev sim` processes).

## Task Commits

Each task was committed atomically:

1. **Task 1 (tracer): Install Charm VHS, build synthetic demo fixture + harness, and prove end-to-end `info.webp` tracer** — `e01c3356` (`feat(05-02): add synthetic demo fixture, VHS harness, and info.webp tracer`)
2. **Task 2: Add `units`, `faults`, `watch`, and `measure` tapes and wire local-only `just demos` in `justfile`** — `eb9fc828` (`feat(05-02): add units, faults, watch, and measure tapes and local-only just demos`)
3. **Task 3: Run `just demos` to render and visually/structurally verify all 5 animated `.webp` demos** — `0c34d1e8` (`feat(05-02): render all 5 animated WebP terminal demos via just demos`)

## Files Created/Modified

- `docs/demos/car.toml` — 100% synthetic virtual-car profile (`SIMVIN00000000001`, 6 units, 2 faults with freeze frames, 14 s looping pull/coastdown)
- `docs/demos/mkfixture.py` — Schema v6 synthetic ODIS SQLite cache + `config.toml` generator
- `docs/demos/common.tape` — Shared VHS 0.12.1 typography, Columns/Rows geometry, Catppuccin Mocha theme, and 20 fps preset
- `docs/demos/info.tape` — `vagcan info` card recording
- `docs/demos/units.tape` — `vagcan units --identify` full 6-unit table recording
- `docs/demos/faults.tape` — `vagcan faults` grouped DTC + freeze-frame recording
- `docs/demos/watch.tape` — `vagcan watch` hero recording with live Braille chart (`g`)
- `docs/demos/measure.tape` — `vagcan measure --quiet --marks 0-60,0-100` full `ARMED -> RUN -> DONE` recording
- `docs/demos/run-demos.sh` — Deterministic VHS + `vag-uds-sim` + `ffmpeg` + `img2webp` harness with env overrides and `EXIT` trap
- `justfile` — Added local-only `demos *names:` recipe
- `docs/assets/demos/{info,units,faults,watch,measure}.webp` — Rendered animated WebP terminal demos (1,905,200 B total)

## Decisions Made

- Used composited VHS `.mp4` output + `ffmpeg` PNG extraction + `img2webp` encoding (instead of VHS raw `Output dir/` uncomposited xterm layers) so every animated WebP includes the Colorful macOS WindowBar, rounded border radius, padding, margin, and cursor.
- Tuned `img2webp` to `-q 75 -m 4` with consecutive identical-frame coalescing so `just demos` finishes cleanly in ~90 seconds while keeping every `.webp` crisp and under 1 MB.

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 1 - Bug] VHS `Output dir/` writes uncomposited raw layers and fails when target dir pre-exists**
- **Found during:** Task 1 (tracer)
- **Issue:** In VHS 0.12.1, `Output target/demo-frames/<name>/` left an empty directory when the folder was pre-created, and when absent wrote raw uncomposited `frame-text-*.png` / `frame-cursor-*.png` without WindowBar, Padding, Margin, BorderRadius, or cursor.
- **Fix:** Switched `.tape` files to `Output target/demo-frames/<name>.mp4`, extracted composited PNG frames via `ffmpeg`, deduplicated consecutive identical frames, and encoded animated `.webp` via `img2webp`.
- **Files modified:** `docs/demos/info.tape`, `docs/demos/run-demos.sh`
- **Commit:** `e01c3356`

**2. [Rule 1 - Bug] Tuned `img2webp` speed/size and post-pull coastdown deceleration**
- **Found during:** Task 3 (`just demos` full render & visual inspection)
- **Issue:** `img2webp -m 6` stalled >2 min on 275-frame `watch.webp`, `measure.webp` was 1.44 MB at `-q 85`, and the sharp deceleration step after 105.5 km/h displayed `-3.28 g` on `measure`'s `DONE` screen.
- **Fix:** Changed `img2webp` to `-q 75 -m 4` (bringing all 5 demos under 1 MB each and total render time to ~90 s), smoothed `car.toml`'s post-pull deceleration tail (`-1.02 g` braking), and trimmed `watch.tape`'s pre-chart pause to `400ms`.
- **Files modified:** `docs/demos/car.toml`, `docs/demos/run-demos.sh`, `docs/demos/watch.tape`
- **Commit:** `0c34d1e8`

## Issues Encountered

None beyond the two auto-fixed deviations above.

## Known Stubs

None. All 5 animated `.webp` demos are fully rendered and ready for `README.md` embedding in Plan 05-03; real-car swap-in later requires only `VAGCAN_DEMO_DEVICE` / `VAGCAN_DEMO_HOME` without modifying any `.tape` file.

## Threat Mitigation Verification

- **T-05-04 (Information Disclosure):** `run-demos.sh` isolates `VAGCAN_HOME` to a fresh `mktemp -d` per tape populated by 100% synthetic `SIM*` data unless `VAGCAN_DEMO_HOME` is explicitly passed; automated check verified zero real VINs (`XW8AD4NE9JH008917`) or part numbers (`8V0906264H`, `0CW300041G`) anywhere in `docs/demos/`.
- **T-05-05 (DoS / Tampering in harness):** `run-demos.sh` enforces `set -euo pipefail`, double-quoted expansions, `mktemp -d`, PTY `-c` readiness check with 10 s timeout, and `trap cleanup EXIT` (verified zero orphaned `vagcan dev sim` processes and zero leftover `target/demo-frames/` directories).
- **T-05-06 (Tampering / Availability):** `run-demos.sh` builds a clean non-`test-root` release `vagcan` binary, and `just demos` is verified absent from `just check` and `.github/workflows/ci.yml`.
- **T-05-SC (Supply Chain):** `vhs` (`0.12.1`) and `ttyd` (`1.7.7`) were installed strictly via Homebrew with zero new npm/pip/cargo dependencies added.

## Next Phase Readiness

- Plan 05-03 (`README.md` overhaul) can now embed all 5 animated `.webp` demos from `docs/assets/demos/` alongside the 6 OLED previews from `docs/assets/oled/` and link directly to `docs/development.md`, `docs/dash/hardware.md`, and `docs/media-checklist.md`.

## Self-Check: PASSED
