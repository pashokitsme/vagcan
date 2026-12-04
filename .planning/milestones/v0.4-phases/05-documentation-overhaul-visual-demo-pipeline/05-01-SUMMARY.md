---
phase: 05-documentation-overhaul-visual-demo-pipeline
plan: 01
subsystem: docs
tags: [documentation, oled-previews, dashsim, hardware, gsd, media-checklist]

requires:
  - phase: 04-vehicle-safety-fixes-ci-hygiene
    provides: stabilized justfile recipes (including research-check and VAGCAN_DASH_WASM_REQUIRED=1 in just install), AGENTS.md canonical rules, and green CI baseline
provides:
  - Six curated 4x-scaled (1032x264) OLED renderer previews under docs/assets/oled/
  - docs/media-checklist.md with synthetic visual inventory, real-world hardware/UI capture specs, EXIF/GPS stripping commands, README MEDIA SLOT map, and real-car demo swap-in workflow
  - docs/development.md with contributor prerequisites, excluded crates, just recipes, AI agent workflow, and external @opengsd/gsd-core installation
  - docs/dash/hardware.md consolidating supported CAN adapters, BOM, 120 Ohm terminator removal, OBD-II pinout, ESP32-C3 CAN & SSD1322 R6->R5 4-wire SPI wiring, rev v0.4 BLE caveat, bench safety warning, and CAD pointers
affects:
  - 05-02-PLAN (docs/demos/ and just demos referenced by docs/media-checklist.md and docs/development.md)
  - 05-03-PLAN (README.md links directly to docs/development.md, docs/dash/hardware.md, docs/media-checklist.md, and docs/assets/oled/*.png)

tech-stack:
  added: []
  patterns:
    - Synthetic 4x-scaled 256x64 monochrome OLED PNG generation via `just dashsim --preview`
    - HTML `<!-- MEDIA SLOT: <id> -->` anchor map separating shipped synthetic visuals from real-world captures
    - External `@opengsd/gsd-core` installation documented without vendoring into `.agents/`

key-files:
  created:
    - docs/assets/oled/values.png
    - docs/assets/oled/deviation.png
    - docs/assets/oled/chart.png
    - docs/assets/oled/alarm.png
    - docs/assets/oled/stopwatch.png
    - docs/assets/oled/adapter.png
    - docs/media-checklist.md
    - docs/development.md
    - docs/dash/hardware.md
  modified: []

key-decisions:
  - "Rendered 6 curated 1032x264 OLED renderer previews via `just dashsim --preview` into `docs/assets/oled/` so README.md ships authentic visuals immediately with zero broken links"
  - "Documented external `npx -y @opengsd/gsd-core@latest` installation in `docs/development.md` and kept `.agents/` free of vendored GSD files"
  - "Consolidated all hardware safety rules (120 Ohm terminator removal, strictly 3.3 V transceiver supply for GPIO1, rev v0.4 `--no-default-features` BLE caveat, and mandatory `just fw-flash` after `just bench`) into `docs/dash/hardware.md`"

patterns-established:
  - "All user/contributor docs follow the short, plain, table-and-fence English style with zero real VINs, zero `USAGE.md` references, and zero AGNT-05 policy disclaimers outside `AGENTS.md`"

requirements-completed:
  - DOCS-01
  - DOCS-02
  - DOCS-03

duration: 3min
completed: 2026-12-04
status: complete
commits: 3
plan_head_before: 63d828335c29be7f314f812b7bdd2815b430bda5
plan_head_after: 5f1ce7413801161f0c3f8e38ce3b0246fe0bf9a7
actuals:
  tokens: 5339
  tasks: 3
  commits: 3
---

# Phase 5 Plan 01: OLED Previews & Reference Docs Summary

**Generated 6 curated 4x-scaled (1032x264) OLED renderer previews via `just dashsim --preview` and authored `docs/media-checklist.md`, `docs/development.md`, and `docs/dash/hardware.md` in concise, plain English.**

## Performance

- **Duration:** 3 min
- **Started:** 2026-12-04T19:04:31Z
- **Completed:** 2026-12-04T19:07:24Z
- **Tasks:** 3
- **Files created:** 9 (6 PNGs + 3 Markdown docs)

## Accomplishments

- Rendered 6 curated 1032×264 monochrome OLED preview PNGs (`values.png`, `deviation.png`, `chart.png`, `alarm.png`, `stopwatch.png`, `adapter.png`, 23–31 KB each) from `vag-dash-render` via `just dashsim --preview` into `docs/assets/oled/`.
- Authored `docs/media-checklist.md` (DOCS-03, D-05, T-05-01) defining shipped synthetic visuals, hardware/OLED/UI capture specs, the `<!-- MEDIA SLOT: ... -->` README slot map, `sips`/`ffmpeg -map_metadata -1`/`cwebp` EXIF-stripping and H.264 `yuv420p` video optimization commands, and the `VAGCAN_DEMO_CAR` / `VAGCAN_DEMO_DEVICE` / `VAGCAN_DEMO_HOME` real-car swap-in workflow.
- Authored `docs/development.md` (DOCS-01, D-07, T-05-03) documenting Rust 2024/MSRV 1.85, `just`, `wasm32-unknown-unknown`, `riscv32imc-unknown-none-elf` + `rust-src` + `llvm-tools`, `espflash`, optional `vhs`/`ffmpeg`/`webp` demo tools, Linux `libdbus-1-dev`/`libudev-dev`, excluded crates, all 10 `just check` recipes, `just fw-ram`, local-only `just demos`, `skill-commands.py`, `AGENTS.md`/`.agents/` workflow, external `npx -y @opengsd/gsd-core@latest` install, and commit conventions.
- Authored `docs/dash/hardware.md` (DOCS-02, D-08, T-05-02) consolidating supported CAN adapters, BOM (including counterfeit `VP230` warning), mandatory 120 Ω terminator removal, OBD-II J1962 pinout + polarity/resistance checks, strictly 3.3 V ESP32-C3 CAN wiring (`GPIO6`/`GPIO1`), SSD1322 Ver 2.1 `R6 → R5` 4-wire SPI mod and `GPIO0`/`GPIO8`/`GPIO10`/`GPIO20`/`GPIO21` wiring, rev `v0.4` BLE caveat (`just fw-info`, `--no-default-features`), `just bench` safety warning, and external CAD pointers.

## Task Commits

Each task was committed atomically:

1. **Task 1 (tracer): Render curated OLED previews via `dashsim --preview` and author `docs/media-checklist.md`** — `aa92a179` (`docs(05-01): add OLED renderer previews and media checklist`)
2. **Task 2: Author `docs/development.md` contributor & external GSD setup guide** — `e06b0ce4` (`docs(05-01): add contributor and external GSD development guide`)
3. **Task 3: Author `docs/dash/hardware.md` consolidated hardware & wiring reference** — `5f1ce741` (`docs(05-01): add consolidated dash and CAN hardware guide`)

## Files Created/Modified

- `docs/assets/oled/values.png` — 4-cell values page preview (1032×264 PNG, 29 KB)
- `docs/assets/oled/deviation.png` — 4-cell setpoint deviation preview (1032×264 PNG, 31 KB)
- `docs/assets/oled/chart.png` — Fixed-scale boost chart preview (1032×264 PNG, 23 KB)
- `docs/assets/oled/alarm.png` — Alarm takeover preview with inverted cell and failing fault badge (1032×264 PNG, 31 KB)
- `docs/assets/oled/stopwatch.png` — 0–60/0–100/0–150 stopwatch armed `GO` preview (1032×264 PNG, 28 KB)
- `docs/assets/oled/adapter.png` — `--slcan` adapter mode preview (1032×264 PNG, 31 KB)
- `docs/media-checklist.md` — Synthetic visual inventory, physical capture checklist, EXIF stripping, slot map, and real-car swap-in guide
- `docs/development.md` — Contributor prerequisites, excluded crates, `just` recipes, agent workflow, and external `@opengsd/gsd-core` installation
- `docs/dash/hardware.md` — Consolidated CAN adapter, BOM, bus termination, OBD-II/ESP32-C3/SSD1322 wiring, rev `v0.4` BLE caveat, bench safety, and CAD guide

## Decisions Made

- Kept `crates/dash/vag-dash-fw/rust-toolchain.toml` accurately documented in `docs/development.md` as `stable` + `rust-src` + `riscv32imc-unknown-none-elf` (plus `llvm-tools` for `just fw-ram`), matching `.github/workflows/ci.yml` rather than falsely claiming nightly is required.
- Followed `AGENTS.md` ("Documentation for people (MANDATORY)") across all three documents: concise plain English, scannable tables, fenced command blocks, zero real VINs, zero `USAGE.md` references, and zero AGNT-05 policy disclaimers.

## Deviations from Plan

None - plan executed exactly as written.

## Issues Encountered

None.

## Known Stubs

None. Real-world hardware photos, OLED videos, and browser UI screenshots are intentionally deferred to owner hardware capture and tracked via `<!-- MEDIA SLOT: ... -->` anchors in `docs/media-checklist.md` (per D-05 and v2 requirement `HW-02`).

## Threat Mitigation Verification

- **T-05-01 (Information Disclosure):** `docs/media-checklist.md` documents mandatory `-map_metadata -1` / `cwebp` EXIF/GPS stripping and VIN scrubbing; all 6 `docs/assets/oled/*.png` files are generated solely from synthetic `dashsim --preview` placeholders.
- **T-05-02 (Denial of Service / Tampering):** `docs/dash/hardware.md` prominently requires 120 Ω terminator removal before connecting to a car, strictly 3.3 V supply for `SN65HVD230` (`GPIO1` is not 5 V tolerant), and `just fw-flash` reflash after `just bench`.
- **T-05-03 (Tampering):** `docs/development.md` specifies external `npx -y @opengsd/gsd-core@latest` installation and explicitly prohibits vendoring inside `.agents/`.

## Next Phase Readiness

- Ready for Plan 05-02 (`brew install vhs`, synthetic `docs/demos/` pipeline, `just demos`, and rendering the 5 animated `.webp` terminal demos into `docs/assets/demos/`).
- All destination `docs/` files and OLED preview PNGs that Plan 05-03's `README.md` overhaul will link to are in place and verified.

## Self-Check: PASSED

All 9 created files (`docs/assets/oled/{values,deviation,chart,alarm,stopwatch,adapter}.png`, `docs/media-checklist.md`, `docs/development.md`, `docs/dash/hardware.md`) and all 3 task commits (`aa92a179`, `e06b0ce4`, `5f1ce741`) verified present on disk and in git history.
