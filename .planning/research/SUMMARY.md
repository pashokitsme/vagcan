# Project Research Summary

**Project:** `vagcan` — Repository Consolidation, GSD Migration, Safety/CI Hardening & Welcoming Docs/Media Overhaul
**Domain:** Mature Rust workspace (edition 2024, 16 crates) + ESP32-C3 (`no_std`) embedded OLED automotive diagnostic repository cleanup, multi-runtime AI agent configuration, vehicle-safety boundary hardening, and Charm VHS terminal demo pipeline
**Researched:** 2026-12-04
**Confidence:** HIGH

## Executive Summary

`vagcan` already has a well-structured, dependency-enforced Rust crate architecture (`crates/{uds,data,dash,cli}/`) and a comprehensive CI matrix (`just check`). The current problem is surrounding-surface entropy accumulated across rapid reverse-engineering and firmware bring-up: dual competing trackers (`todo/` with 17 files vs `.planning/`), root `.archive/` clutter sitting next to `research/` (including 206 MB of gitignored Ross-Tech binaries and committed XML artifacts), corrupted multi-runtime agent docs (`CLAUDE.md` vs an auto-renamed `AGENTS.md` containing `.Codex` / `Codex Fable 5` artifacts and 123 drifted references), 64 stale local branches and 3 prunable worktrees, two concrete laptop vehicle-safety boundary leaks (`safety::road_speed_kmh` multi-byte decoding and unguarded Mode-09 reads in `units --identify`), unchecked excluded research crates, and a 478-line text-only `README.md` with zero visuals or contributor dev-setup docs.

The recommended approach preserves the existing crate families and `no_std` boundaries untouched while executing a strict five-phase consolidation: (1) update `.gitignore` and move `.archive/research/` cleanly into `research/.archive/` with allowlisted clutter removal, (2) establish a single canonical `AGENTS.md` + `.agents/skills/` with thin `@./AGENTS.md` wrappers (`CLAUDE.md`, `GEMINI.md`) and safe git branch/worktree/stash triage, (3) perform a lossless 17-for-17 migration of `todo/` into `.planning/` (owner decisions, hardware verification checkpoints, and backlog) before deleting `todo/`, (4) close the two vehicle-safety bugs and wire excluded host research crates into `just research-check` and CI with a guaranteed 0 B ESP32-C3 static-RAM delta, and (5) overhaul `README.md` and `docs/` with a Charm VHS + `vag-uds-sim` animated WebP demo pipeline, `dashsim --preview` OLED images, and a concrete hardware photo/video capture checklist.

The highest risks are irreversible data/IP mistakes and silent regressions rather than technical unknowns: moving `.archive/research/clb-crack/` before updating `.gitignore` exposes 206 MB of proprietary Ross-Tech binaries; running `git clean -X` destroys ~2.1 GB of irreplaceable `research/dumps/` and `research/captures/`; blind branch deletion wipes two genuinely unmerged branches (`feat/rod-shifted-poc`, `fix/vcds-file-ladder`) hidden among 19 squash-merged PR branches; naive unification of `safety::road_speed_kmh` with `guard::road_speed` breaks every parked car if stripped vs full UDS PDU framing is confused; and naive Mode-09 guarding breaks pinned `trycmd` E2E goldens (`256` vs `259` DIDs). Every one of these risks has been mapped to an exact pre-check and automated verification gate in the phase sequence below.

## Key Findings

### Recommended Stack

The application and firmware stack (`tokio`, Rust 2024, `ratatui 0.29`, `esp-hal`, `just`) stays unchanged. This milestone adds lightweight host-side tooling for deterministic terminal demos, GitHub-native media optimization, cross-runtime agent discovery, and excluded-crate CI hygiene — see [STACK.md](STACK.md).

**Core technologies:**
- **Charm VHS (`vhs 0.12.1`) + `ttyd 1.7.7` (via `brew install vhs`)**: Declarative `.tape` scripts rendered via already-installed macOS `Google Chrome.app` and `ffmpeg 9.0.1` — reproducible terminal demos with `Set Columns`/`Set Rows`, `Hide`/`Show`, `Wait+Screen`, `Env KEY "VAL"`, and `Source` shared theme presets.
- **`libwebp` CLI (`img2webp`, `gif2webp`, `cwebp`, already installed)**: Encodes VHS `frames/` PNG sequences into 24-bit true-color animated `.webp` demos (5–10× smaller than GIF, zero 256-color dithering on `ratatui` Braille charts, native inline autoplay on GitHub README). Note: Homebrew `ffmpeg 9.0.1` lacks `libwebp`, so `img2webp`/`cwebp` must be used directly.
- **`Cascadia Mono NF` (already installed)**: Braille-complete (`U+2800..U+28FF`) monospace font for VHS `Set FontFamily`, preventing missing-glyph boxes in `vagcan watch`'s `Marker::Braille` charts and `marks.rs` glyphs (`·`, `✓`, `✗`, `○`, `…`).
- **Canonical `AGENTS.md` + `.agents/skills/` + thin wrappers**: `@./AGENTS.md` wrappers in `CLAUDE.md` and `GEMINI.md`, `.claude/skills -> ../.agents/skills` relative symlink (with `!.claude/skills` no trailing slash in `.gitignore`), and preserved `.claude/settings.json` for Claude Code's `PostToolUse` `rustfmt --edition 2024` hook.
- **Cargo dual isolation (`workspace.exclude` + empty `[workspace]`) + `just research-check`**: Registers `research/measure/roles-sweep` in root `Cargo.toml` and runs explicit `cd <dir> && cargo ...` checks (never `--manifest-path` or globbing) for active host research crates (`roles-sweep`, `odis-dtc/dump`) with Linux `libdbus-1-dev libudev-dev pkg-config` in CI.

### Expected Features

Full 17-file `todo/` audit, `docs/` gap analysis, and prioritization live in [FEATURES.md](FEATURES.md).

**Must have (table stakes):**
- **Lossless 17-file `todo/` → GSD migration & `todo/` deletion**: Preserve all ~38–40 dated owner decisions (`.planning/DECISIONS.md`), all ~25 unverified bench/car checkpoints including ESC `713` silence and `4db21f6` verification (`.planning/HARDWARE-CHECKPOINTS.md`), all open features/bugs (`.planning/BACKLOG.md` / `.planning/todos/pending/`), and shipped design records (`research/.archive/`).
- **Root `.archive/` elimination & selective local clutter cleanup**: Move `.archive/research/` → `research/.archive/`, fix XML tags `</content></invoke>` in `README.md`, delete `.archive/{specs,tasks}` and allowlisted clutter (`.superpowers/`, `.playwright-mcp/`, `.DS_Store`, `.venv/`, stale `research/dash/host/target/`), while strictly preserving `research/dumps/` and `research/captures/`.
- **Canonical `AGENTS.md` + `.agents/skills/` & Git hygiene**: Scrub `.Codex` / `Codex Fable` corruption, update ~123 `CLAUDE.md` refs and `research/tools/skill-commands.py`, prune 3 dead worktrees, clean merged/`worktree-agent-*` branches while protecting unmerged work, and triage 2 stashes.
- **Vehicle-safety & CI fixes**: Fix `safety::road_speed_kmh` multi-byte `0xF40D` bug (J2), route `units --identify` Mode-09 reads (`F802`/`F804`/`F80A`) through `scan::Guard` + `guard.confirm` and fix J3 `--while-driving` hint on `Unknown`, fix drifted witness docs (`scan.rs`, `AGENTS.md`), add `roles-sweep` to `Cargo.toml` `exclude` + `just research-check`, and pass full `just check`.
- **Welcoming `README.md` overhaul, new `docs/` suite & VHS demos**: Scannable `README.md` (owner's "short, plain, unambiguous" style, updated dated Roadmap, Hero animated `.webp` demo, 30s virtual-car Quickstart, `dashsim --preview` OLED gallery, hardware photo slots), plus `docs/development.md` (including external GSD install — never vendored), `docs/dash/hardware.md`, `docs/media-checklist.md`, and reproducible `docs/demos/*.tape` + `just demos` recipe on 100% synthetic `vag-uds-sim` fixtures.

**Should have (high-leverage polish):**
- **Zero-hardware "Try in 30 seconds" Quickstart** via `vagcan dev sim` and **pixel-accurate OLED previews** via existing `dashsim --preview` (`vag-dash-render`).
- **Mermaid/ASCII architecture diagram** in `README.md` / `ARCHITECTURE.md` showing dual transports (`CANable` / `ESP32-C3` USB+BLE) and independent sources (`ODIS` | `VCDS`).
- **Low-risk `CONCERNS.md` quick wins** (if cleanly in scope during Phase 4): live-PID check in `datadir.rs::remove_stale_copies`, `VAGCAN_DASH_WASM_REQUIRED=1` on `just install`, and interactive reflash reminder at the end of `research/dash/bench.sh`.

**Defer (v2+ / captured in `.planning/BACKLOG.md`):**
- Physical car/bench execution of `.planning/HARDWARE-CHECKPOINTS.md` and real-car hardware photos/videos (`docs/media-checklist.md` swap-in).
- Newer-car protocol milestone (29-bit CAN IDs across ~8 crates, 4-digit VCDS units, `04A3` gateway, TWAI `ListenOnly` CAN FD boot probe, `project::covering()`).
- Firmware/Dash v2 (`esp-hal 1.x`/`esp-radio`, `ble_task` non-panicking recovery, `dash/21` flash runs ring, `dash/23` derived channels/watts, `dash/22` `turned` orientation, `vag-dash-fw` monolith split).
- Diagnostics & test quality (`measure/01` pedal at rest, `measure/02` cross-check tracks, `label-lookup/04` owner calls, replacing 22 `need_rows!()` tests with synthetic fixtures, `Cargo.lock`, `vag-dash-fw` `btleplug` build-dep untangling).

### Architecture Approach

The repository's four crate families (`uds/`, `data/`, `dash/`, `cli/`) and `source_guard.rs` contracts stay intact; this milestone reorganizes the governance, planning, archive, and media surfaces around them and seals two safety-guard leaks — see [ARCHITECTURE.md](ARCHITECTURE.md).

**Major components:**
1. **Agent Config Surface (`AGENTS.md`, `CLAUDE.md`, `GEMINI.md`, `.agents/skills/`, `.claude/settings.json`)** — Single canonical ruleset and skill directory with thin `@./AGENTS.md` wrappers, `.claude/skills -> ../.agents/skills` symlink, and preserved Claude Code auto-`rustfmt` hook; validated by `skill-commands.py` with a non-empty assertion.
2. **Planning Store (`.planning/`)** — Single source of truth replacing `todo/` and `.archive/{specs,tasks}/`, structured into `DECISIONS.md`, `HARDWARE-CHECKPOINTS.md`, `BACKLOG.md` / `todos/pending/`, and active GSD milestone files.
3. **Research & Archive Boundary (`research/` + `research/.archive/`)** — Keeps active CI-checked/RE directories (`dash/host`, `odis-dtc/dump`, `measure/roles-sweep`, `vcds-registry`, `new-cars`, `tuning`, `tools`, `captures`, `dumps`) at stable relative paths while retiring `.archive/research/`, `dash/layout-editor/`, and `dash/probes/` (→ `dash-probes/`, zero workspace path deps) into `research/.archive/`.
4. **Shared Safety & Sweep Guard Spine (`vag-uds-client::guard` ← `vag-cli-diag::{safety,car,scan}`)** — Unifies `0xF40D` 1-byte decoding without touching ESP32-C3 static RAM (0 B delta), routes `units --identify` Mode-09 DIDs (`F802`/`F804`/`F80A`) through a second `scan::scan_dids` sharing `&mut guard` + `guard.confirm` (preserving `stats.asked == 256` and continuous `QUIET_RUN = 3` silence tracking), and gates the `--while-driving` hint to `NotStationary::Moving(_)` only.
5. **Environment-Parameterized VHS Demo Pipeline (`docs/demos/` → `docs/assets/`)** — Wrapper script builds a clean non-`test-root` release `vagcan`, boots `vagcan dev sim` against a 100% synthetic `car.toml` + ephemeral `VAGCAN_HOME` SQLite cache (with `trap` cleanup), renders VHS `frames/` → `img2webp` animated `.webp`, and allows 1-env-var local swap-in for real-car recordings later.

### Critical Pitfalls

All 10 codebase-verified pitfalls and recovery paths live in [PITFALLS.md](PITFALLS.md). Top 5:

1. **Moving `.archive/research/` before updating `.gitignore` leaks 206 MB of proprietary Ross-Tech files (and pollutes `orphans.py`)** — Update `.gitignore` for `research/.archive/clb-crack/{bin/,ref/,samples/,decoded_*.txt}` FIRST, verify with `git check-ignore -v`, delete `.venv/`, `git mv` tracked files, `mv` ignored dirs, never use `git clean -X` (protects `research/dumps/` & `research/captures/`), and make `research/tools/orphans.py` skip `".archive"`.
2. **Blind branch/stash pruning destroys genuinely unmerged work (`feat/rod-shifted-poc`, `fix/vcds-file-ladder`)** — GitHub squash-merges make 19 merged PR branches look unmerged alongside 2 genuinely unmerged branches. Run `git worktree prune` first, protect those 2 branches explicitly, delete the 42 `worktree-agent-*` branches with lowercase `-d`, verify the 19 squash-merged branches individually before `-D`, and inspect full diffs (`git stash show -p`) of `stash@{0}`/`stash@{1}` before dropping.
3. **Agent consolidation silently breaks `.claude/settings.json`, `skill-commands.py`, and `.gitignore` — or commits `.Codex` corruption** — Rebuild canonical `AGENTS.md` from tracked `CLAUDE.md` (not the corrupted untracked `AGENTS.md`), keep `.claude/*` + `!.claude/settings.json` + `!.claude/skills` (no trailing slash for symlink) in `.gitignore`, and update `skill-commands.py` to scan `.agents/skills/*/SKILL.md` AND assert `>= 1` file matched (preventing silent `[]` exit-0 pass).
4. **Confusing stripped vs raw UDS PDU framing in `safety::road_speed_kmh` (J2) breaks every parked car** — `read_data_by_identifier(SPEED_DID)` strips `[0x62, 0xF4, 0x0D]`, whereas `guard::road_speed` expects the full 4-byte PDU. Either call `uds.request` + prepend `0x62` before calling `guard::road_speed` (zero edits to `vag-uds-client`) or extract a `no_std` `guard::road_speed_payload(data: &[u8]) -> Option<u8>` helper; test 0-byte, 2-byte (`&[0x00, 0x0A]`), and 1-byte payloads and verify `just no-std`, `just fw-check`, and `just fw-ram` (0 B delta).
5. **Naive Mode-09 guarding or `e2e-bless` breaks pinned CLI tests and `tests/e2e/` goldens** — Never append `F802`/`F804`/`F80A` to the `F100..=F1FF` range (changes `256` → `259` in `tests/e2e/demo/identify.md`); use a second `scan::scan_dids` sharing `&mut guard`. Keep `--while-driving` CLI flag intact (pinned by `main.rs:1498` and `tests/e2e/moving/refused.md`), gating only the help hint on `NotStationary::Moving(_)`, and always inspect `git diff tests/e2e/` so `[PORT]`/`[..]` elisions are never overwritten.

## Implications for Roadmap

Based on verified file couplings, `.gitignore` safety ordering, doc cross-references, and CLI output stability before demo recording, a **5-phase** roadmap is strongly recommended:

### Phase 1: Repository Archive & Selective Clutter Cleanup
**Rationale:** Must execute first so `.gitignore` covers `research/.archive/clb-crack/*` before any file moves, eliminating root `.archive/` and setting canonical `research/.archive/` paths before agent docs or `.planning/` files link to them.
**Delivers:** Clean root (no `.archive/`), migrated `research/.archive/` (including cleaned `README.md` without XML tags, `layout-editor/`, and `dash-probes/`), updated `Cargo.toml` `exclude` for moved `dash-probes`, updated `research/tools/orphans.py` skipping `.archive`, and removal of allowlisted local clutter (`.superpowers/`, `.playwright-mcp/`, `.DS_Store`, `.venv/`, `__pycache__/`, regenerable `research/dash/host/target/`).
**Addresses:** Table stakes #2 (Root `.archive/` elimination & `research/` cleanup).
**Avoids:** Pitfall 1 (206 MB Ross-Tech leak + `orphans.py` pollution) and Pitfall 7 (`git clean -X` wiping `research/dumps/` or `research/captures/`).

### Phase 2: Multi-Runtime Agent Consolidation & Git Hygiene
**Rationale:** Establishes canonical `AGENTS.md` + `.agents/skills/` and clean git refs before `todo/` migration writes new `.planning/` docs and before code edits rely on the `PostToolUse` hook and skill checks.
**Delivers:** Clean canonical `AGENTS.md` (rebuilt from tracked `CLAUDE.md`, zero `.Codex` artifacts), thin `@./AGENTS.md` wrappers in `CLAUDE.md` and `GEMINI.md`, canonical `.agents/skills/{cleanup,use-vagcan}/SKILL.md` with `.claude/skills -> ../.agents/skills` symlink and preserved `.claude/settings.json`, updated `.gitignore` (`!.claude/skills`, `.agents/*`, `!.agents/skills/`), hardened `research/tools/skill-commands.py` (scanning `.agents/skills/` + non-empty assertion), ~123 `CLAUDE.md` refs updated across `justfile`, `ci.yml`, `ram-budget.sh`, `source_guard.rs`, `docs/`, `ARCHITECTURE.md`, and `crates/`, plus pruned worktrees/branches (protecting `feat/rod-shifted-poc` and `fix/vcds-file-ladder`) and triaged stashes.
**Addresses:** Table stakes #3 (Canonical `AGENTS.md` + `.agents/`) and #4 (Git hygiene).
**Avoids:** Pitfall 2 (destroying unmerged branches behind squash-merge noise) and Pitfall 3 (breaking `PostToolUse` hook, silent false-positive `skill-commands.py`, trailing-slash symlink `.gitignore` bug, or committing `.Codex` prose).

### Phase 3: Lossless `todo/` → GSD Migration & Retirement
**Rationale:** Runs after canonical `AGENTS.md` and `research/.archive/` paths exist so zero newly migrated `.planning/` records contain dead links, and completes before Phase 4 code edits so any follow-ups land directly in GSD.
**Delivers:** 17-for-17 audited migration of `todo/` into `.planning/DECISIONS.md` (~38–40 owner decisions), `.planning/HARDWARE-CHECKPOINTS.md` (~25 car/bench checks + ESC `713` + `4db21f6`), `.planning/BACKLOG.md` / `.planning/todos/pending/` (unstarted features, owner-decision bugs, deferred `CONCERNS.md` items), and `research/.archive/` (shipped design notes); permanent dash invariants folded into `ARCHITECTURE.md`; `todo/` deleted; zero stale `todo/` links in `AGENTS.md`, `ARCHITECTURE.md`, `.agents/skills/cleanup/SKILL.md`, and `docs/`.
**Addresses:** Table stakes #1 (Lossless `todo/` → GSD migration & `todo/` deletion).
**Avoids:** Pitfall 6 (dropping hardware checkpoints, ESC `713` bug details, owner decisions, or `cleanup` skill links).

### Phase 4: Vehicle-Safety Fixes & CI Hygiene
**Rationale:** Must finish before Phase 5 so VHS demos record final CLI error/output strings, `AGENTS.md` safety notes state final truth, and `docs/development.md` documents the finalized `just` recipes.
**Delivers:**
- `crates/cli/vag-cli-diag/src/safety.rs`: J2 fix unifying `road_speed_kmh` with `vag_uds_client::guard` (0 B ESP32-C3 SRAM delta) + regression unit tests (`&[]`, `&[0x00, 0x0A]`, `&[0]`, `&[30]`).
- `crates/cli/vag-cli-diag/src/car.rs` & `scan.rs`: Mode-09 DIDs (`F802`/`F804`/`F80A`) routed through a second `scan::scan_dids` sharing `&mut guard` + `guard.confirm` (preserving `stats.asked == 256`) + silence-halt integration test; J3 `--while-driving` hint restricted to `NotStationary::Moving(_)`; drifted witness docs fixed in `scan.rs` and `AGENTS.md`.
- `Cargo.toml`, `justfile`, `.github/workflows/ci.yml`: `"research/measure/roles-sweep"` added to `exclude`; `just research-check` added (explicit paths for `roles-sweep` + `odis-dtc/dump`, wired into `just fmt`/`just check` and CI with `libdbus-1-dev libudev-dev pkg-config`).
- High-leverage P2 quick wins (optional within phase): `datadir.rs` live-PID check on `.copying` cleanup, `VAGCAN_DASH_WASM_REQUIRED=1` on `just install`, and `bench.sh` reflash reminder.
- Gate: full `just check` (all 9 recipes + `research-check` + `fw-ram` delta = 0 B) and `skill-commands.py` 100% green.
**Addresses:** Table stakes #5, #6, #7 and Differentiators #5, #6, #7.
**Avoids:** Pitfall 4 (PDU framing mismatch / `no_std` SRAM regression), Pitfall 5 (breaking `256` E2E golden, `main.rs` `--while-driving` test, or `e2e-bless` elisions), and Pitfall 9 (globbing broken archived crates or missing Linux `dbus`/`udev` CI libs).

### Phase 5: Welcoming `README.md`, Docs Suite & Charm VHS Demo Pipeline
**Rationale:** Final phase — creates all target reference docs and records deterministic demos against the stabilized Phase 4 CLI before writing the overhauled `README.md` so every link, command, and visual renders cleanly on the first commit.
**Delivers:**
- `docs/development.md` (Rust 2024, `just`, `wasm32-unknown-unknown`, `riscv32imc-unknown-none-elf`, `espflash`, `vhs`, `AGENTS.md`/`.agents/` workflow, external `@opengsd/gsd-core` install).
- `docs/dash/hardware.md` (BOM, CANable/ESP32-C3, 120 Ω terminator removal, OBD-II pinout, SSD1322 `R6→R5` & GPIO8/20/21 wiring, rev v0.4 BLE caveat, enclosure/CAD pointer).
- `docs/media-checklist.md` (concrete hardware photo/video/UI capture shot list, EXIF-stripping + `cwebp`/`ffmpeg` commands, real-car swap-in workflow).
- Curated `dashsim --preview` OLED PNGs in `docs/assets/oled/`.
- `docs/demos/` (`common.tape`, synthetic `car.toml` with working gear + road-speed ramp for `measure` and looping waveforms for `watch`, `run-demos.sh` with `trap` cleanup, `{info,units,faults,watch,measure}.tape`) + `just demos` recipe + compact animated `.webp` demos in `docs/assets/` via `img2webp` (zero `test-root`, zero real VIN/Ross-Tech data).
- Overhauled `README.md` (owner's plain style, no `USAGE.md`, Hero animated `.webp`, 30-second virtual-car Quickstart, Mermaid architecture diagram, compact Features tables, OLED preview gallery + hardware photo slots, updated dated Roadmap synced to `.planning/`).
**Uses:** Charm VHS `0.12.1`, `ttyd 1.7.7`, `Cascadia Mono NF`, `img2webp`/`cwebp`, `vag-uds-sim`, `dashsim --preview`.
**Addresses:** Table stakes #8, #9, #10, #11, #12 and Differentiators #1, #2, #3, #4.
**Avoids:** Pitfall 8 (`test-root` binary poisoning, `e2e/demo/car.toml` missing `measure` channels, PTY race/orphans, Ratatui alternate-screen ghosting, real VIN leakage, multi-MB GIF bloat) and UX pitfalls (fluff prose, resurrecting `USAGE.md`, stale Roadmap date).

### Phase Ordering Rationale

- **Phases 1 → 2 → 3 (Filesystem → Agent/Git → Planning):** Guarantees `.gitignore` protects proprietary Ross-Tech files before moves, establishes canonical `AGENTS.md` and `research/.archive/` paths before `.planning/` is populated, and keeps every commit atomic and easy to review.
- **Phase 3 → 4 (Planning → Safety/CI):** Retires `todo/` before touching Rust code so doc updates (`scan.rs`, `AGENTS.md`) point straight to `.planning/` and all deferred items already have a home.
- **Phase 4 → 5 (Code/CI → Docs/Demos):** Locks down CLI output (`units --identify`, `--while-driving` error hints) and `just` recipes (`research-check`, `install`) before recording VHS demos and writing `README.md` / `docs/development.md`, eliminating rework.

### Research Flags

Phases likely needing deeper research / hands-on validation during planning:
- **Phase 5 (VHS Demo Pipeline & Synthetic `measure` Profile):** `vhs` (`0.12.1`) and `ttyd` (`1.7.7`) must be installed locally (`brew install vhs`) and validated live against a synthetic `vag-uds-sim` catalog that satisfies `vagcan measure`'s gear/road-speed channel requirements (since `tests/e2e/demo/car.toml` intentionally fails `measure`), plus empirical tuning of `ratatui` `Wait+Screen`/`Sleep` pacing and `img2webp` (`-lossless -m 6` vs `-lossy -q 85 -m 6`) file sizes.

Phases with standard, directly verified patterns (skip `/gsd-plan-phase --research-phase`):
- **Phase 1 (Archive & Clutter Cleanup):** Exact paths, `.gitignore` rules, and `orphans.py` behavior verified directly at `HEAD`.
- **Phase 2 (Agent Consolidation & Git Hygiene):** Exact branches, stashes, `.claude/settings.json` hook, and `skill-commands.py` verified directly.
- **Phase 3 (`todo/` → GSD Migration):** Complete 17-for-17 file disposition map already audited in [FEATURES.md](FEATURES.md) and [ARCHITECTURE.md](ARCHITECTURE.md).
- **Phase 4 (Safety Fixes & CI Hygiene):** Exact Rust call sites, `no_std` guard contract, pinned unit/E2E tests, and Linux CI library requirements verified directly.

## Confidence Assessment

| Area | Confidence | Notes |
|------|------------|-------|
| Stack | HIGH | Local host binaries (`ffmpeg 9.0.1`, `img2webp`/`cwebp`, `Chrome.app`, `Cascadia Mono NF`), Homebrew `vhs 0.12.1`, and Charm VHS official `.tape` syntax verified directly; cross-runtime `@./AGENTS.md` and GitHub WebP/media limits cross-checked at MEDIUM. |
| Features | HIGH | All 17 `todo/` files, all 3 `docs/` files, `.archive/`, `README.md`, `CONCERNS.md`, and live safety/preview code audited line-by-line; external README/VHS patterns cross-checked at MEDIUM. |
| Architecture | HIGH | Direct inspection of every affected boundary (`guard.rs`, `safety.rs`, `car.rs`, `scan.rs`, `source_guard.rs`, `Cargo.toml`, `justfile`, `ci.yml`, `.gitignore`, `tests/e2e/`). |
| Pitfalls | HIGH | Every critical pitfall backed by concrete file/line citations, `git status --ignored`, `git worktree list`, `git branch --no-merged`, and live test assertions at `HEAD` `9738dd2e`. |

**Overall confidence:** HIGH

### Gaps to Address

- **`vhs` & `ttyd` local installation (`brew install vhs`):** Not yet installed on this host; install and smoke-test on a trivial tape at the start of Phase 5 before authoring all 5 demos (and optionally install `oxipng` for static PNG optimization).
- **Synthetic `measure` demo fixture (`docs/demos/car.toml` + ephemeral ODIS SQLite):** `tests/e2e/demo/car.toml` intentionally fails `vagcan measure` (`no gear channel`). Phase 5 planning must verify the minimal synthetic ODIS cache + `series` speed/gear/RPM ramp needed for `vagcan measure` to run a clean, short 0–100 km/h demo in `vag-uds-sim`.
- **Unmerged local branches & stashes owner disposition:** `feat/rod-shifted-poc` (2 commits, +909 lines) and `fix/vcds-file-ladder` (1 commit, +82 lines) are genuinely unmerged (and exist on `origin`); `stash@{0}`/`stash@{1}` need full `git stash show -p` verification before dropping. Keep the 2 unmerged branches protected in Phase 2 unless the owner explicitly approves deleting them; keep remote branch pruning out of automated cleanup.
- **`@./AGENTS.md` wrapper vs symlink confirmation:** Both Claude Code and Gemini CLI support `@./AGENTS.md` imports, while macOS/Linux symlinks (`CLAUDE.md -> AGENTS.md`) have zero parser dependency. Validate the chosen mechanism against local Claude Code / Gemini CLI startup during Phase 2.
- **Owner policy on `VAGCAN_DEVICE` stderr notice in VHS demos:** `vag-cli-core/src/device.rs:125` prints `note: adapter from VAGCAN_DEVICE=/dev/ttys...` on stderr when `VAGCAN_DEVICE` is set. Decide in Phase 5 whether to show it honestly as sim output or pass `--device` cleanly in the demo shell wrapper (never patch `device.rs`'s safety note).

## Sources

### Primary (HIGH confidence)
- **Repository inspection at `HEAD` `9738dd2e` (`2026-12-04`)** — `Cargo.toml`, `justfile`, `.github/workflows/ci.yml`, `.gitignore`, `.claude/settings.json`, `CLAUDE.md`, `AGENTS.md`, `README.md`, `ARCHITECTURE.md`, `.archive/README.md`, all 17 files under `todo/`, all 3 files under `docs/`, `crates/uds/vag-uds-client/src/guard.rs`, `crates/cli/vag-cli-diag/src/{safety,car,scan,props,adaptations,anomaly}.rs`, `crates/cli/vag-cli-core/{src/device.rs,src/datadir.rs,src/ui/chart.rs,src/ui/term.rs,src/marks.rs,tests/source_guard.rs}`, `crates/cli/vag-cli/{src/main.rs,tests/e2e.rs}`, `crates/dash/vag-dash-fw/ram-budget.sh`, `tests/e2e/`, `research/dash/host/src/bin/dashsim.rs`, `research/measure/roles-sweep/`, `research/odis-dtc/dump/`, `research/tools/{orphans.py,skill-commands.py}`, and read-only git metadata (`git status --ignored`, `git worktree list`, `git branch --no-merged`, `git stash list`).
- **Charm VHS official documentation** (`https://raw.githubusercontent.com/charmbracelet/vhs/main/README.md`) — verified exact `.tape` syntax (`Env KEY "VAL"`, `Set Columns`/`Set Rows`, `Wait+Screen`, `Hide`/`Show`, `Source`, `Screenshot`, multi-`Output`).
- **Local macOS M4 host verification** (`brew info vhs ttyd gifsicle oxipng`, `ffmpeg -version`, `ffmpeg -encoders`, `fc-list`, `command -v`) — confirmed installed `ffmpeg 9.0.1` (without `libwebp`), `img2webp`/`gif2webp`/`cwebp`, `Google Chrome.app`, `Cascadia Mono NF`, `just`, and missing `vhs`/`ttyd`.

### Secondary (MEDIUM confidence)
- **GitHub Markdown media & theme specs** (GitHub docs/blog, community benchmarks) — verified 10 MB image/GIF cap, 10 MB Free / 100 MB Paid video cap, `<picture>` replacing deprecated `#gh-dark-mode-only`, animated WebP inline autoplay, and repo-relative `<video>` / `user-attachments` caveats.
- **Multi-runtime AI agent configuration conventions** (`agents.md`, Claude Code docs, Gemini CLI docs) — verified `AGENTS.md` standard, `@./AGENTS.md` imports, `.agents/skills/` native discovery, and `.claude/skills` relative symlink behavior.
- **Charm VHS + `ttyd` + Ratatui recording practices** (web search cross-check) — verified TUI alternate-screen timing buffers (`Sleep`), clean `q` exit, and Open-Source Rust CLI / ESP32 hardware README visual hierarchy patterns.

---
*Research completed: 2026-12-04*
*Ready for roadmap: yes*
