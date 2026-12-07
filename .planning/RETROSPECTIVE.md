# Retrospective

## Milestone: v0.4 — Repository Cleanup, Safety & Visual Docs

**Shipped:** 2026-12-04
**Phases:** 5 | **Plans:** 13 | **Tasks:** 39 | **Requirements:** 22/22

### What Was Built
1. **Archive Consolidation & Safe Clutter Cleanup (Phase 1):** Protected ignored Ross-Tech `clb-crack` artifacts in `.gitignore` before moving `.archive/research/` → `research/.archive/`, retired `.archive/{specs,tasks}` and `research/dash/{layout-editor,probes}`, updated `Cargo.toml` and `research/tools/orphans.py`, and reclaimed ~2.3 GB of allowlisted clutter while keeping `research/{dumps,captures,logs,vcds-data}/` untouched.
2. **Multi-Runtime Agent Consolidation, Policy Centralization & Git Hygiene (Phase 2):** Rebuilt canonical `AGENTS.md` + `.agents/skills/` cleanly from tracked sources with relative symlinks (`CLAUDE.md`, `GEMINI.md`, `.claude/skills`), added fail-closed `skill-commands.py`, centralized third-party/proprietary scope boundaries exclusively in `AGENTS.md` while purging scattered disclaimers across 87 files (`AGNT-05`), cherry-picked `§6c` (`fix/vcds-file-ladder`), pruned 3 worktrees, deleted 63 stale branches, and dropped 2 obsolete stashes.
3. **Lossless `todo/` → GSD Migration (Phase 3):** Extracted all 54 dated owner/dash decisions (`.planning/DECISIONS.md`), 36 bench/car checkpoints (`.planning/HARDWARE-CHECKPOINTS.md`), full open/parked/deferred backlog (`.planning/BACKLOG.md`), permanent dash invariants (`ARCHITECTURE.md`), and negative results/command history (`research/.archive/README.md`), deleted all 17 `todo/` files, updated `.agents/skills/cleanup/SKILL.md`, and eliminated all 351 dead `todo/` and legacy root `.archive/` links across docs, research, and 80 Rust files.
4. **Vehicle-Safety Fixes & CI Hygiene (Phase 4):** Unified laptop `road_speed_kmh` with `vag_uds_client::guard::road_speed` (0 B ESP32-C3 static-RAM delta), routed `units --identify` Mode-09 DIDs (`F802`/`F804`/`F80A`) through a second `scan::scan_dids` preserving `stats.asked == 256`, gated `--while-driving` hints strictly to `NotStationary::Moving(_)`, repaired pre-existing `tests/levels.rs:527`, added `just research-check` (`roles-sweep` + `odis-dtc/dump`) to `justfile` and CI, added POSIX live-PID checking to `datadir.rs`, enforced `VAGCAN_DASH_WASM_REQUIRED=1` in `just install`, added a TTY-guarded reflash prompt to `research/dash/bench.sh`, and brought all 10 `just check` recipes green.
5. **Documentation Overhaul & Visual Demo Pipeline (Phase 5):** Generated 6 curated 4× (1032×264) OLED preview PNGs via `dashsim --preview`, authored `docs/development.md` (with external `@opengsd/gsd-core` install), `docs/dash/hardware.md`, and `docs/media-checklist.md`, installed Charm VHS `0.12.1`, built the 100% synthetic `docs/demos/` + `just demos` pipeline rendering all 5 animated `.webp` demos (`info`, `units`, `faults`, `watch`, `measure`, 1.91 MB total) via `img2webp`, and overhauled `README.md` with hero animation, 30-second `vagcan dev sim` quickstart, Mermaid architecture diagram, OLED gallery, and 5 mapped `<!-- MEDIA SLOT -->` anchors.

### What Worked
- **Plan-checker verification before execution:** Caught real concrete bugs before a single file was edited (binary file `UnicodeDecodeError` in `02-02`, Python f-string `SyntaxError` + missing `just e2e`/`just fw-check` in `03-01`/`03-03`, SQLite schema v6 hex-integer `unit_name.address` / `units_at` / `reading_level.upper` / `FFMUX` columns and `units --identify` in `05-02`).
- **Strict dependency ordering (Phases 1 → 5):** Updating `.gitignore` before archive moves, consolidating paths before code fixes, and stabilizing CLI/CI before recording VHS demos prevented cascading rework.
- **Interactive discuss + inline execution in main worktree:** Kept user input crisp on all non-trivial decisions while maintaining clean linear git history on `master`.

### What Was Inefficient
- **Narrow initial regex for `AGNT-05`:** The first pass cleaned 36 files, and a broader second pass for paraphrased ownership/legal/RE phrasing caught 51 additional files. Starting with a semantic + broad-phrase audit upfront would have saved one pass.
- **Pre-existing `levels.rs:527` failure surfaced in Phase 2:** Had to be deferred to Phase 4 so Phase 2 stayed strictly scoped; once fixed in `04-01`, `just check` went 100% green.

### Key Lessons
- Any Python verification script iterating `git ls-files` must guard against tracked binary fixtures (`rod_ks.bin`, `rod_mt.bin`) with `try/except UnicodeDecodeError`.
- When creating synthetic `vag-data-db` fixtures outside Rust, mirror schema v6 `NOT NULL` and freshness columns (`units_at`, `adaptations_at`, `reading_level.upper`, hex integer `unit_name.address`) to avoid silent runtime fallbacks or warnings.
- Always run `git check-ignore -v` on destination paths *before* moving ignored proprietary artifacts.

## Cross-Milestone Trends

| Milestone | Phases | Plans | Requirements | Audit Status | Notes |
|-----------|--------|-------|--------------|--------------|-------|
| v0.4 | 5 | 13 | 22/22 | passed | Cleanup, AGNT-05 scope purge, safety fixes (0 B SRAM delta), VHS visual demos & docs |
