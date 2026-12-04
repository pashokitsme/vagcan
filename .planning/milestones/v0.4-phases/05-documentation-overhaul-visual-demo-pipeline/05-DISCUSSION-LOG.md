# Phase 5: Documentation Overhaul & Visual Demo Pipeline - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in CONTEXT.md — this log preserves the alternatives considered.

**Date:** 2026-12-04
**Phase:** 05-documentation-overhaul-visual-demo-pipeline
**Areas discussed:** Installing `vhs`, README `.webp` demo distribution, Hardware photo slot presentation, Documentation language

---

## Charm VHS Installation (`brew install vhs`)

| Option | Description | Selected |
|--------|-------------|----------|
| Install `brew install vhs` during Phase 5 and render all 5 `.webp` demos | Produces ready-to-view animated `.webp` assets immediately | ✓ |
| Write tapes/script only; install `vhs` later manually | Defers rendering | |

**User's choice:** Install `vhs` via Homebrew during Phase 5 and render all 5 animated `.webp` demos.

---

## Terminal `.webp` Demo Placement in `README.md`

| Option | Description | Selected |
|--------|-------------|----------|
| Hero `watch.webp`, inline `faults.webp` + `measure.webp`, collapsible `<details>` for `info.webp` + `units.webp` | Fast load, high visual impact without clutter | ✓ |
| Embed all 5 `.webp` directly inline in `README.md` | Heavier page | |
| Hero `watch.webp` + OLED gallery only; move other 4 `.webp` to `docs/virtual-car.md` | Less visible in README | |

**User's choice:** Hero `watch.webp`, inline `faults.webp` and `measure.webp`, `<details>` for `info.webp` and `units.webp`.

---

## Real-Hardware Photo & Video Slots in `README.md`

| Option | Description | Selected |
|--------|-------------|----------|
| Show curated `dashsim --preview` OLED PNGs now + clean HTML comments (`<!-- MEDIA SLOT: ... -->`) mapped in `docs/media-checklist.md` | Zero broken images or ugly placeholders while keeping exact swap-in anchors | ✓ |
| Visible blockquote placeholders (`> [Photo slot: ...]`) in `README.md` | Exposes unfinished placeholders to visitors | |

**User's choice:** Real `dashsim --preview` OLED gallery now + clean `<!-- MEDIA SLOT: ... -->` HTML comments mapped in `docs/media-checklist.md`.

---

## Documentation Language

| Option | Description | Selected |
|--------|-------------|----------|
| English across `README.md` and all `docs/` files | Matches `ARCHITECTURE.md` and `docs/virtual-car.md` | ✓ |
| English for `README.md`/`development.md`/`hardware.md`, Russian for `media-checklist.md` | Mixed languages in `docs/` | |

**User's choice:** English across `README.md` and all `docs/` files.
