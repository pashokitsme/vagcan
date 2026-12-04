# Phase 5: Documentation Overhaul & Visual Demo Pipeline - Context

**Gathered:** 2026-12-04
**Status:** Ready for planning

<domain>
## Phase Boundary

Deliver complete, concise English documentation (`docs/development.md`, `docs/dash/hardware.md`, `docs/media-checklist.md`), generate curated 256×64 OLED renderer preview PNGs via `dashsim --preview` into `docs/assets/oled/`, install Charm VHS (`brew install vhs`) and build a reproducible `docs/demos/` VHS + `vag-uds-sim` → `img2webp` animated `.webp` pipeline wired to `just demos` (100% synthetic fixtures, zero real VINs or vendor data, env override for real-car swap-in), and overhaul `README.md` in the owner's concise plain style with zero `USAGE.md` resurrection.

</domain>

<decisions>
## Implementation Decisions

### Charm VHS Installation & Terminal Demo Rendering (DOCS-04)
- **D-01:** Install Charm VHS via `brew install vhs` (which pulls `ttyd` as well) during Phase 5 and render all 5 animated `.webp` demos (`watch.webp`, `faults.webp`, `measure.webp`, `info.webp`, `units.webp`) into `docs/assets/demos/` using VHS `Output frames/` + `img2webp` (true-color WebP; host `ffmpeg` has no `libwebp`).
- **D-02:** Build `docs/demos/` around a 100% synthetic `car.toml` + ephemeral synthetic ODIS SQLite fixture (zero real VINs, zero real-car DIDs, zero Ross-Tech data) supporting both `watch` (looping waveforms) and `measure` (gear + speed ramp), driven by `docs/demos/run-demos.sh` with PTY readiness check, `EXIT` trap cleanup, clean non-`test-root` release binary of `vagcan`, and an environment variable override (e.g., `VAGCAN_DEMO_DEVICE` / `VAGCAN_DEMO_HOME`) so real-car recordings drop in seamlessly later.
- **D-03:** Expose `just demos` in `justfile` (and document it in `docs/development.md` and `docs/media-checklist.md`). Do NOT run `just demos` in CI (never auto-commit binary renders in CI).

### README Media Placement & Real-Hardware Photo Slots (DOCS-03, DOCS-05)
- **D-04:** Distribute the 5 animated `.webp` terminal demos in `README.md` cleanly for fast page load and clarity:
  - **Above the fold (Hero):** `docs/assets/demos/watch.webp` (live TUI telemetry & charts).
  - **In feature sections:** `docs/assets/demos/faults.webp` and `docs/assets/demos/measure.webp`.
  - **Compact expandable showcase (`<details>`):** `docs/assets/demos/info.webp` and `docs/assets/demos/units.webp`.
- **D-05:** Render curated 256×64 OLED layout previews via `dashsim --preview` into `docs/assets/oled/` and display them directly in `README.md`'s Dash gallery right now (zero broken images!). Mark future real-world hardware photo and OLED video slots in `README.md` with clean HTML comments (`<!-- MEDIA SLOT: ... -->`) paired with a complete slot map, capture specs (resolutions, EXIF stripping, `cwebp`/`ffmpeg` commands), and real-car swap-in workflow in `docs/media-checklist.md`.

### Documentation Language, Style & Structure (DOCS-01, DOCS-02, DOCS-03, DOCS-05)
- **D-06:** Write `README.md` and all new docs (`docs/development.md`, `docs/dash/hardware.md`, `docs/media-checklist.md`) in **English**, matching `ARCHITECTURE.md` and `docs/virtual-car.md`: short, plain, unambiguous, scannable tables, fenced command blocks, no lecturing, no marketing fluff, and zero AGNT-05 policy disclaimers outside `AGENTS.md`.
- **D-07:** Author `docs/development.md` covering Rust 2024 toolchain, `just`, `wasm32-unknown-unknown`, `riscv32imc-unknown-none-elf`, `espflash`, `vhs`/`img2webp`, `just check`, `just fw-ram`, `just demos`, `AGENTS.md`/`.agents/` workflow, and **external** `@opengsd/gsd-core` installation (`npx -y @opengsd/gsd-core@latest ...`) without vendoring inside `.agents/`.
- **D-08:** Author `docs/dash/hardware.md` consolidating supported CAN adapters, BOM, 120 Ω terminator removal, OBD-II pinout, SSD1322 `R6→R5` 4SPI mod + GPIO8/20/21 wiring, rev v0.4 BLE caveat, and enclosure/CAD pointers into one clean hardware reference (synthesized from `research/dash/can-bring-up.md`, `research/dash/README.md`, `ARCHITECTURE.md`, and `.planning/DECISIONS.md`).
- **D-09:** Overhaul `README.md` while keeping the owner's mandatory section order (warning, **Features** as facts, dated **Roadmap** synced with `.planning/`, Requirements, Tested on, Hardware, Install, Setting up, Reading the car, Building the dash, Where files are stored) plus: Hero `watch.webp`, 30-second zero-hardware `vagcan dev sim` quickstart, Mermaid architecture diagram, scannable Features tables, OLED preview gallery + `<!-- MEDIA SLOT -->` anchors, and clean links to `docs/` (`development.md`, `dash/hardware.md`, `dash/dash-toml.md`, `virtual-car.md`, `odis-project-mapping.md`, `media-checklist.md`). Never resurrect `USAGE.md`.

### the agent's Discretion
- Exact font (`Cascadia Mono NF` or equivalent installed monospace Nerd Font for crisp `ratatui` Braille rendering), theme, window dimensions, frame rate, and `img2webp` compression flags so each `.webp` stays lightweight (target ~150 KB–800 KB each, smooth playback, crisp text).
- Exact subset of `dashsim --preview` scenarios to curate into `docs/assets/oled/` (and optional 2× nearest-neighbor upscale if 256×64 looks too tiny in GitHub markdown, keeping crisp pixel art).
- Exact wave split (e.g., Plan 05-01 for `docs/development.md`, `docs/dash/hardware.md`, `docs/media-checklist.md` + `docs/assets/oled/`; Plan 05-02 for `brew install vhs` + `docs/demos/` + `just demos` + rendering all 5 `.webp` files; Plan 05-03 for `README.md` overhaul + full link/build/`just check`/`skill-commands.py` verification).

</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Project & Planning
- `.planning/ROADMAP.md` — Phase 5 goal, requirements (`DOCS-01..05`), and 5 success criteria
- `.planning/REQUIREMENTS.md` — Detailed definitions of `DOCS-01` through `DOCS-05`
- `.planning/research/STACK.md` — Host media tool versions (`ffmpeg`, `img2webp`, `cwebp`, `vhs`, `Cascadia Mono NF`, Chrome)
- `.planning/research/FEATURES.md` — Media slot inventory, VHS tape recipes, `README.md` information architecture
- `.planning/research/PITFALLS.md` — Pitfalls #7 (synthetic `measure` fixture, non-`test-root` binary, PTY readiness & `EXIT` trap, `img2webp` instead of `ffmpeg` for WebP)
- `AGENTS.md` — Mandatory `README.md` section order & style rules ("Documentation for people (MANDATORY)"), AGNT-05 scope boundary, commit conventions

### Existing Repo Sources for Docs & Demos
- `README.md` — Current user-facing README to overhaul (preserve factual coverage & required section order)
- `ARCHITECTURE.md` — System architecture & dash invariants (source for Mermaid diagram & `docs/dash/hardware.md`)
- `docs/virtual-car.md`, `docs/dash/dash-toml.md`, `docs/odis-project-mapping.md` — Existing user docs to link cleanly
- `research/dash/can-bring-up.md`, `research/dash/README.md` — Hardware details for `docs/dash/hardware.md`
- `tests/e2e/demo/car.toml` & `crates/uds/vag-uds-sim/` — Reference for building the synthetic `docs/demos/car.toml`
- `crates/cli/vag-cli-diag/src/sim.rs` & `crates/cli/vag-cli-measure/` — How `vagcan dev sim`, `watch`, and `measure` resolve synthetic channels and ODIS SQLite fixtures
- `research/dash/host/src/bin/dashsim.rs` — `dashsim --preview DIR` OLED PNG generator
- `justfile` — Where `just demos` will be added

</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Assets
- `research/dash/host` is already compiled from Phase 4's `just check`, so `just dashsim --preview <dir>` runs immediately with zero board needed.
- `vag-uds-sim` (`vagcan dev sim`) already drives a virtual car on a PTY from a `car.toml` profile; `tests/e2e/demo/` shows how `car.toml` + synthetic ODIS/VCDS caches are set up for `info`, `units`, `faults`, `watch`, and `measure`.
- `img2webp`, `cwebp`, and `ffmpeg` are preinstalled under `/opt/homebrew/bin/`.

### Established Patterns
- Never commit real VINs, real-car DIDs/scalings, or Ross-Tech/VW files in `docs/demos/` or anywhere in the repo.
- Never resurrect `USAGE.md`; always update `README.md`'s dated `## Roadmap` line in the same commit as roadmap changes.
- Every commit uses Conventional Commits with an impersonal subject and ends with `Assisted-By: Gemini 4 Neon <noreply@google.com>` (never `Co-Authored-By:`).

### Integration Points
- Adding `just demos` to `justfile` must NOT break `just check` or CI (CI does not install `vhs` or run `just demos`).
- Every relative link and image path in `README.md` and `docs/*.md` must resolve on disk and be verified cleanly.

</code_context>

<specifics>
## Specific Ideas

- Verify every generated `.webp` in `docs/assets/demos/` is a valid non-empty RIFF WEBP animated image (`file` / header check + reasonable file size) and every PNG in `docs/assets/oled/` is a valid PNG.
- Inspect at least one generated frame or `.webp` / OLED PNG visually (or via dimensions/metadata) to verify crisp rendering (no broken Braille glyphs, no cropped tables, no `test-root` banner).
- Check `AGENTS.md` and `README.md` Roadmap synchronization (`2026-12-04`) and ensure zero dead markdown links across `README.md` and `docs/**/*.md`.

</specifics>

<deferred>
## Deferred Ideas

- Capturing physical hardware photos, real OLED videos, and real-car VHS demos per `docs/media-checklist.md` (owner will record on physical hardware and swap in using `docs/media-checklist.md` and `just demos` env overrides).

</deferred>

---

*Phase: 05-documentation-overhaul-visual-demo-pipeline*
*Context gathered: 2026-12-04*
