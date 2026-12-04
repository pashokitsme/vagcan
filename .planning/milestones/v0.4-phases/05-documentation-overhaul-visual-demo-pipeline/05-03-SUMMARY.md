---
phase: 05-documentation-overhaul-visual-demo-pipeline
plan: 03
subsystem: docs
tags: [readme, mermaid, webp, oled-gallery, media-slots, verification, just-check]

requires:
  - phase: 05-documentation-overhaul-visual-demo-pipeline
    provides: docs/development.md, docs/dash/hardware.md, docs/media-checklist.md, docs/assets/oled/*.png (Plan 05-01), and docs/assets/demos/*.webp + docs/demos/ + just demos (Plan 05-02)
provides:
  - Overhauled README.md in concise plain English with above-the-fold watch.webp hero, 30-second vagcan dev sim quickstart, Mermaid flowchart LR architecture overview, inline faults.webp + measure.webp demos, expandable <details> info.webp + units.webp demos, 6-image OLED renderer gallery, 5 MEDIA SLOT HTML anchors, dated 2026-12-04 Roadmap, and full docs/ index
  - Synced AGENTS.md docs/ project structure tree and verbatim-matched docs/media-checklist.md README slot map
  - Full repository verification green across all 10 `just check` recipes, `skill-commands.py`, and automated markdown link/image/AGNT-05/VIN audit
affects:
  - Milestone closeout (all 5 phases and 22/22 v1 requirements complete)

tech-stack:
  added: []
  patterns:
    - Mandatory README.md section order with distinct `### Vehicle commands` subsection heading to avoid duplicate `#reading-the-car` anchor collision
    - Automated markdown link/image/slot/AGNT-05/VIN audit stripping fenced code blocks and inline code spans

key-files:
  created: []
  modified:
    - README.md
    - AGENTS.md
    - docs/media-checklist.md

key-decisions:
  - "Renamed the `## Features` CLI subsection from `### Reading the car` to `### Vehicle commands` so `#reading-the-car` uniquely targets the top-level `## Reading the car` section and passes strict section-order verification"
  - "Aligned `docs/media-checklist.md` slot table HTML comments verbatim to `<!-- MEDIA SLOT: <id> (see docs/media-checklist.md) -->` so README anchors and checklist rows match 1-to-1"

patterns-established:
  - "Every relative markdown link and HTML `<img src>` across `README.md`, `ARCHITECTURE.md`, and `docs/**/*.md` resolves on disk with zero AGNT-05 policy disclaimers or real VIN leaks"

requirements-completed:
  - DOCS-05

duration: 17min
completed: 2026-12-04
status: complete
commits: 2
plan_head_before: 62d17e3ead3b01a93842937970152f3e1a13d874
plan_head_after: f9f6a4b25f0669137a6a2875d4ddc7fac1d61f1b
actuals:
  tokens: 14958
  tasks: 3
  commits: 2
---

# Phase 5 Plan 03: README Overhaul & Full Verification Summary

**Overhauled `README.md` with the animated `watch.webp` hero, 30-second `vagcan dev sim` quickstart, Mermaid architecture diagram, inline/expandable CLI demos, 6-image OLED gallery, 5 `MEDIA SLOT` anchors, dated `2026-12-04` Roadmap, and full `docs/` links; aligned `AGENTS.md` and `docs/media-checklist.md`; and verified all 10 `just check` recipes plus `skill-commands.py` green.**

## Performance

- **Duration:** 17 min (includes one aborted TTY-stalled `just check` run; clean non-TTY `just check < /dev/null` + `skill-commands.py` completed in ~3 min)
- **Started:** 2026-12-04T19:31:32Z
- **Completed:** 2026-12-04T19:48:30Z
- **Tasks:** 3
- **Files modified:** 3 (`README.md`, `AGENTS.md`, `docs/media-checklist.md`)

## Accomplishments

- Overhauled `README.md` (DOCS-05, D-04, D-05, D-06, D-09) in concise, plain English while preserving exact mandatory section order (`## Features`, `## Roadmap`, `## Requirements`, `## Tested on`, `## Hardware`, `## Install`, `## Setting up`, `## Reading the car`, `## Building the dash`, `## Where files are stored`) plus `## Documentation`:
  - Above the fold: development & read-only UDS allowlist (`0x10`, `0x19`, `0x22`, `0x3E`) warning blockquote, 2-line summary, hero `docs/assets/demos/watch.webp`, 30-second zero-hardware `vagcan dev sim docs/demos/car.toml` quickstart, and a valid GitHub Mermaid `flowchart LR` architecture overview (all special-char labels quoted, zero HTML tags).
  - Under `## Features`: scannable `### Vehicle commands` table, inline `faults.webp` and `measure.webp` demos, `<details>` expandable showcase for `info.webp` and `units.webp`, `### Development commands — vagcan dev` table, concise `### Dash display` summary, 6-image 2×3 OLED renderer preview gallery (`values.png`, `deviation.png`, `chart.png`, `alarm.png`, `stopwatch.png`, `adapter.png`), and all 5 `<!-- MEDIA SLOT: ... (see docs/media-checklist.md) -->` anchors.
  - Updated `## Roadmap` dated `2026-12-04` reflecting completed safety hardening, CI hygiene, and documentation/demo pipeline items alongside open hardware-verification items.
  - Preserved all factual install, setup, ODIS/VCDS precedence, BLE/USB/`--slcan`, dash build/flash/`dashcfg`, and `~/.vagcan/` layout instructions while linking `docs/development.md`, `docs/dash/hardware.md`, `docs/dash/dash-toml.md`, `docs/virtual-car.md`, `docs/odis-project-mapping.md`, `docs/media-checklist.md`, and `ARCHITECTURE.md` (never resurrecting `USAGE.md`).
- Updated `AGENTS.md`'s `docs/` repository structure block to list `development.md`, `media-checklist.md`, `virtual-car.md`, `odis-project-mapping.md`, `dash/`, `demos/`, and `assets/` (`CLAUDE.md` and `GEMINI.md` symlinks stay automatically in sync) and aligned `docs/media-checklist.md`'s slot table verbatim to the 5 HTML comments in `README.md`.
- Passed automated markdown audit across all 8 markdown files (`README.md`, `ARCHITECTURE.md`, `docs/**/*.md`): 0 broken relative links/images, 5/5 media slots synced verbatim, 0 `USAGE.md` / `todo/` / root `.archive/` links, 0 AGNT-05 disclaimer leaks, and 0 real VIN leaks.
- Passed full repository verification (`just check < /dev/null` across all 10 CI recipes: `fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `host-check`, `research-check`, `fw-check`, `fw-ram`, `dead-code`, plus `python3 research/tools/skill-commands.py target/e2e/vagcan`) with clean `git status --short`.

## Task Commits

Each task with file edits was committed atomically:

1. **Task 1 (tracer): Overhaul `README.md` preserving owner style, mandatory section order, demos, OLED gallery, and Mermaid diagram** — `1bb3a435` (`docs(05-03): overhaul README with demos, quickstart, Mermaid, and OLED gallery`)
2. **Task 2: Align `AGENTS.md` `docs/` tree + `docs/media-checklist.md` slot IDs and audit all markdown links/images & AGNT-05 boundaries** — `f9f6a4b2` (`docs(05-03): align AGENTS docs index and media-checklist slot comments`)
3. **Task 3: Run full repository verification (`just fmt-check`, `just check`, and `skill-commands.py`)** — verification-only task (all 10 `just check` recipes + `skill-commands.py` passed with zero code/doc changes required)

## Files Created/Modified

- `README.md` — Overhauled user-facing documentation with visuals, quickstart, Mermaid diagram, synced Roadmap (`2026-12-04`), OLED gallery, media slots, and full `docs/` links
- `AGENTS.md` — Expanded `docs/` listing in repository tree to include all new reference docs, demos, and assets
- `docs/media-checklist.md` — Aligned README slot map HTML comments verbatim to `README.md`

## Decisions Made

- Renamed the `## Features` subsection heading from `### Reading the car` to `### Vehicle commands` so GitHub heading anchor `#reading-the-car` uniquely points to the mandatory top-level `## Reading the car` section and strict section-order verification passes cleanly.
- Ran `just check < /dev/null` to avoid interactive stdin blocking inside a unit test's project-name prompt when executed under a PTY-allocated subshell.

## Deviations from Plan

None - plan executed as written.

## Issues Encountered

- Running `just check` directly in a PTY-allocated subshell paused inside a unit test prompting `What should this project be called? [default]` on interactive stdin. Re-running with `just check < /dev/null` (matching non-TTY CI execution) completed cleanly in ~3 minutes with exit code 0 across all 10 recipes.

## Known Stubs

None. Physical hardware photos, OLED videos, and browser UI screenshots are tracked as deferred owner-capture items (`HW-02`) via the 5 `<!-- MEDIA SLOT: ... -->` HTML anchors in `README.md` and `docs/media-checklist.md`.

## Threat Mitigation Verification

- **T-05-07 (Tampering / Repudiation):** `README.md` opens with the development/read-only safety warning, names the exact UDS allowlist (`0x10`, `0x19`, `0x22`, `0x3E`) in both prose and the Mermaid diagram, and retains parked-only/cable-only rules on `adaptations`, `sensors --unit`, `units --identify <unit>`, and `dev sniff`.
- **T-05-08 (Information Disclosure):** Automated audit across `README.md`, `ARCHITECTURE.md`, `docs/**/*.md`, and `docs/demos/*` verified 0 broken links/images, 0 real VINs, 0 AGNT-05 disclaimer leaks, and no `USAGE.md`.
- **T-05-SC (Supply Chain):** Zero packages installed in this plan.

## Next Phase Readiness

- Phase 5 (`Documentation Overhaul & Visual Demo Pipeline`) is complete (3/3 plans, DOCS-01..05 satisfied).
- All 5 milestone phases and 22/22 v1 requirements are complete and ready for phase/milestone verification.

## Self-Check: PASSED

Verified modified files (`README.md`, `AGENTS.md`, `docs/media-checklist.md`) exist on disk, commits `1bb3a435` and `f9f6a4b2` are ancestors of `HEAD`, and all automated audits + `just check` + `skill-commands.py` passed.
