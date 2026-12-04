# Milestones

## v0.4 Repository Cleanup, Safety & Visual Docs (Shipped: 2026-12-04)

**Phases completed:** 5 phases, 13 plans, 39 tasks

**Key accomplishments:**
- Protected proprietary Ross-Tech `clb-crack` artifacts in `.gitignore` before migrating `.archive/research/` into `research/.archive/`, retiring `.archive/specs/`, `.archive/tasks/`, and `.venv/`, and eliminating root `.archive/`.
- Archived `research/dash/layout-editor/` and `research/dash/probes/` into `research/.archive/{layout-editor,dash-probes}/`, updated root `Cargo.toml` and `research/tools/orphans.py` to exclude `.archive`, and removed ~2.3 GB of allowlisted local clutter while preserving all local research data intact.
- Canonical `AGENTS.md` and `.agents/skills/` rebuilt from tracked clean sources with relative Claude/Gemini symlinks, non-empty `skill-commands.py` assertion, and repo-wide reference alignment
- Purged all scattered refusal, clean-room interop, legal/policy caveat, proprietary-fixture, and redistribution disclaimers across 36 tracked config, doc, crate, and research files while preserving every ignore rule, factual technical finding, and CLI/e2e test contract
- Pruned all 3 dead worktrees, cherry-picked `2e50a331` (`§6c` VCDS file-selection ladder and list-assembly research) onto `master` with canonical archive paths, deleted all 63 stale local branches leaving only `master`, and dropped both obsolete stashes
- Extracted all dated owner decisions, permanent dash invariants, 36 hardware checkpoints, unstarted/parked/deferred backlog items, negative results, and command-name history from all 17 `todo/` files into `.planning/{DECISIONS,HARDWARE-CHECKPOINTS,BACKLOG}.md`, `ARCHITECTURE.md`, and `research/.archive/README.md` with zero `todo/` files deleted yet
- Deleted all 17 legacy `todo/` files (`git rm -r todo`), aligned `AGENTS.md`, `README.md`, and `.agents/skills/cleanup/SKILL.md` natively to `.planning/` and `research/.archive/` (verified against `target/debug/vagcan`), and eliminated every `todo/` and unprefixed root-archive reference across all 44 affected `research/
- Eliminated all 192 legacy `todo/` and unprefixed root-archive comment references across all 80 affected Rust files in `crates/
- Unified laptop `0xF40D` road-speed decoding with `vag_uds_client::guard::road_speed` (0 B firmware SRAM delta), brought `units --identify` Mode-09 reads under `scan::Guard` + `guard.confirm` with `Moving(_)`-only `--while-driving` advice, aligned witness docs, and repaired `tests/levels.rs:527`.
- Excluded `research/measure/roles-sweep` and wired explicit `just research-check` (`roles-sweep` + `odis-dtc/dump`) into `just fmt`, `just check`, and CI; enforced `VAGCAN_DASH_WASM_REQUIRED=1` in `just install`; added live-PID skipping to `datadir::remove_stale_copies` and a TTY-guarded reflash prompt to `research/dash/bench.sh`; and verified all 10 `just check` recipes (0 B ESP32-C3 static-RAM delta) plus `skill-commands.py` 100% green.
- Generated 6 curated 4x-scaled (1032x264) OLED renderer previews via `just dashsim --preview` and authored `docs/media-checklist.md`, `docs/development.md`, and `docs/dash/hardware.md` in concise, plain English.
- Installed Charm VHS 0.12.1 (`ttyd 1.7.7`), built the 100% synthetic `docs/demos/` terminal demo pipeline (`car.toml`, `mkfixture.py`, `common.tape`, 5 tapes, `run-demos.sh`) wired to local-only `just demos`, and rendered all 5 verified animated `.webp` demos into `docs/assets/demos/` (1.91 MB total).
- Overhauled `README.md` with the animated `watch.webp` hero, 30-second `vagcan dev sim` quickstart, Mermaid architecture diagram, inline/expandable CLI demos, 6-image OLED gallery, 5 `MEDIA SLOT` anchors, dated `2026-12-04` Roadmap, and full `docs/` links; aligned `AGENTS.md` and `docs/media-checklist.md`; and verified all 10 `just check` recipes plus `skill-commands.py` green.

---
