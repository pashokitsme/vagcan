# Architecture Research

**Domain:** Repository Reorganization, Agent-Config Unification, GSD Migration, Docs/VHS Demo Pipeline, and Safety-Guard Integration (`vagcan`)
**Researched:** 2026-12-04
**Confidence:** HIGH

## Standard Architecture

### System Overview

`vagcan` already has a clean, dependency-enforced Rust crate architecture (`crates/{uds,data,dash,cli}/`) guarded by `just check` and `crates/cli/vag-cli-core/tests/source_guard.rs`. This milestone does **not** alter crate family boundaries or `no_std` contracts; instead, it reorganizes the **surrounding repository surfaces** (agent config, planning, research/archives, docs/media) and closes three **protocol/CI boundary leaks** inside the existing architecture.

```text
┌───────────────────────────────────────────────────────────────────────────────┐
│                    Repository Governance & Contributor Surface                │
├──────────────────────────┬───────────────────────────┬────────────────────────┤
│   Agent Instructions     │   Project Planning (GSD)  │  User & Dev Docs/Media │
│   `AGENTS.md` (canonical)│   `.planning/`            │  `README.md`, `docs/`  │
│   `CLAUDE.md` (wrapper)  │   (replaces `todo/` &     │  `docs/dev-setup.md`   │
│   `GEMINI.md` (wrapper)  │    `.archive/{specs,tasks}`│  `docs/media/tapes/`  │
│   `.agents/skills/`      │   `DECISIONS.md`          │  `docs/media/demos/`   │
│   `.claude/settings.json`│   `HARDWARE-VERIFICATION` │  `docs/media/photos/`  │
└────────────┬─────────────┴─────────────┬─────────────┴────────────┬───────────┘
             │                           │                          │
             ▼                           ▼                          ▼
┌───────────────────────────────────────────────────────────────────────────────┐
│                    Build, Verification & Safety Guard Spine                   │
├──────────────────────────┬───────────────────────────┬────────────────────────┤
│   Workspace & CI Gates   │  Shared Safety Primitives │  Research & Bench      │
│   `Cargo.toml` (exclude) │  `vag_uds_client::guard`  │  `research/` (active)  │
│   `justfile` (`check`,   │  (`SPEED_REQUEST*`,       │  `research/.archive/`  │
│    `research-check`)     │   `road_speed()`)         │  (shipped RE & dead    │
│   `.github/workflows/    │         ▲                 │   ends from `.archive`)│
│    ci.yml`               │         │ reuses          │                        │
│   `source_guard.rs`      │  `vag_cli_diag::safety`   │  `research/dumps/` &   │
│   `tests/e2e/` (trycmd)  │  `vag_cli_diag::car` +    │  `research/captures/`  │
│   `skill-commands.py`    │  `vag_cli_diag::scan`     │  (preserved in place)  │
└──────────────────────────┴───────────────────────────┴────────────────────────┘
```

### Component Responsibilities

| Component | Responsibility | Concrete Implementation |
|-----------|----------------|-------------------------|
| Agent Config (`AGENTS.md`, `.agents/skills/`) | Single canonical source of engineering, safety, formatting, and workflow rules for all AI coding runtimes | `AGENTS.md` (cleaned canonical prose), `CLAUDE.md` & `GEMINI.md` (thin `@AGENTS.md` wrappers), `.agents/skills/{cleanup,use-vagcan}/SKILL.md`, `.claude/skills -> ../.agents/skills` symlink, `.claude/settings.json` (Claude Code `PostToolUse` `rustfmt --edition 2024` hook) |
| Planning Store (`.planning/`) | Single source of truth for roadmap, phase execution, owner architectural decisions, open backlog items, and hardware verification checkpoints | Replaces root `todo/` (17 files) and retired `.archive/{specs,tasks}/`; uses native GSD `.planning/PROJECT.md`, `.planning/ROADMAP.md`, `.planning/todos/pending/`, plus `.planning/DECISIONS.md` and `.planning/HARDWARE-VERIFICATION.md` |
| Research & Archive (`research/`, `research/.archive/`) | Separates active RE/bench tooling from retired/shipped RE evidence and negative results while eliminating root `.archive/` | Moves `.archive/research/*` + cleaned `.archive/README.md` into `research/.archive/`; keeps active bench/RE directories (`dash/host`, `new-cars`, `measure/roles-sweep`, `odis-dtc`, `vcds-registry`, `tuning`, `tools`, `captures`, `dumps`) |
| Safety & Sweep Guard Boundary | Guarantees identical 1-byte `0xF40D` speed decoding across ESP32-C3 and laptop, and places every read inside `units --identify <unit>` (including Mode-09 `F802`/`F804`/`F80A`) under `scan::Guard` + `anomaly::Monitor` | `crates/uds/vag-uds-client/src/guard.rs` (canonical `no_std` constants + `road_speed`), `crates/cli/vag-cli-diag/src/safety.rs` (delegates to `guard::road_speed`), `crates/cli/vag-cli-diag/src/car.rs` (routes Mode-09 through `scan::scan_dids` with the same `guard` and stops suggesting `--while-driving` on `NotStationary::Unknown`) |
| Workspace & CI Hygiene (`Cargo.toml`, `justfile`, `ci.yml`) | Keeps excluded research crates from silently rotting and ensures every CI check maps 1:1 to a `just` recipe | Adds `research/measure/roles-sweep` (and updated probe path if moved) to `Cargo.toml` `exclude`; adds `just research-check` checking `roles-sweep` and `odis-dtc/dump`; updates `skill-commands.py` to scan `.agents/skills/*/SKILL.md` |
| Docs & Reproducible Demo Pipeline (`README.md`, `docs/`, `docs/media/`) | Welcoming user README, contributor setup guide (including external GSD install), hardware photo slots, and deterministic Charm VHS `.tape` terminal demos | `docs/dev-setup.md`, `docs/media/CAPTURE-CHECKLIST.md`, `docs/media/tapes/*.tape` + `demo-car.toml` runner driving `vag-uds-sim` (`VAGCAN_DEVICE` + `VAGCAN_HOME` env contract for effortless swap to real-car captures) |

## Recommended Project Structure

### Target Top-Level & Reorganized Directory Layout

```text
vcds/
├── AGENTS.md                          # CANONICAL agent/engineering rules (fixed, tracked)
├── CLAUDE.md                          # Thin wrapper (`@AGENTS.md` + 2-line pointer)
├── GEMINI.md                          # Thin wrapper (`@AGENTS.md` + 2-line pointer)
├── ARCHITECTURE.md                    # System design rationale (updated paths, no todo/.archive refs)
├── README.md                          # Overhauled user-facing README with embedded demos/media slots
├── Cargo.toml                         # Root workspace (16 members; complete `exclude` list)
├── justfile                           # Canonical build/flash/check recipes (+ `research-check`)
├── rustfmt.toml                       # Formatting rules (unchanged)
├── setup.sh                           # Local VCDS LFS unpack helper (unchanged)
├── .gitignore                         # Updated BEFORE moves (`research/.archive/clb-crack/*`, `.agents/*`)
├── .agents/
│   └── skills/                        # CANONICAL project skills (tracked; GSD NOT vendored here)
│       ├── cleanup/SKILL.md
│       └── use-vagcan/SKILL.md
├── .claude/
│   ├── settings.json                  # KEPT: Claude Code PostToolUse `rustfmt --edition 2024` hook
│   └── skills -> ../.agents/skills    # Symlink so Claude Code loads canonical skills with zero drift
├── .github/workflows/ci.yml           # Updated refs (`AGENTS.md`) + `research-check` job
├── .planning/                         # SINGLE planning source of truth (replaces `todo/`)
│   ├── PROJECT.md                     # Core context, constraints, high-level decisions
│   ├── ROADMAP.md                     # Active milestone phases
│   ├── DECISIONS.md                   # Migrated owner decisions ledger from `todo/README.md`
│   ├── HARDWARE-VERIFICATION.md       # Consolidated bench / parked / drive checklists from `todo/`
│   ├── codebase/                      # Existing brownfield codebase maps
│   ├── research/                      # Milestone research files (including this file)
│   └── todos/
│       └── pending/                   # Migrated open features/bugs from `todo/` (GSD native format)
├── crates/                            # Unchanged 4-directory crate structure (16 workspace + vag-dash-fw)
│   ├── uds/
│   ├── data/
│   ├── dash/
│   └── cli/
├── tests/
│   └── e2e/                           # Trycmd virtual-car suites (unchanged + new safety assertions)
├── docs/
│   ├── dev-setup.md                   # NEW: contributor toolchain, `just`, Linux deps, external GSD install
│   ├── dash/dash-toml.md              # Existing `dash.toml` reference
│   ├── odis-project-mapping.md        # Existing ODIS project ID -> car table
│   ├── virtual-car.md                 # Existing `vag-uds-sim` reference
│   └── media/                         # NEW: committed docs visuals, VHS tapes, capture checklist
│       ├── CAPTURE-CHECKLIST.md       # Shot list & drop-in paths for hardware photos/OLED/UI shots
│       ├── tapes/                     # Reproducible Charm VHS `.tape` scripts + sim harness
│       │   ├── demo-car.toml          # Synthetic demo vehicle profile (no real VIN/car data)
│       │   ├── run-tapes.sh           # Starts `vagcan dev sim`, seeds temp `VAGCAN_HOME`, runs `vhs`
│       │   ├── info.tape
│       │   ├── units.tape
│       │   ├── faults.tape
│       │   ├── watch.tape
│       │   └── measure.tape
│       ├── demos/                     # Rendered GIF/WebP outputs embedded in `README.md`
│       └── photos/                    # Owner hardware/OLED/editor images (populated per checklist)
├── research/                          # Active RE, bench rig, preserved dumps/captures + `.archive/`
│   ├── .archive/                      # REPLACES root `.archive/research/` + retired `research/` items
│   │   ├── README.md                  # Migrated from `.archive/README.md` (XML tags fixed, paths updated)
│   │   ├── clone-crypto.md            # From `.archive/research/` (negative result: do not retry)
│   │   ├── vag-hex-framing.md         # From `.archive/research/`
│   │   ├── vcds-rus-crack.md          # From `.archive/research/`
│   │   ├── car/                       # From `.archive/research/car/`
│   │   ├── clb-crack/                 # From `.archive/research/clb-crack/` (`.venv/` deleted; gitignored bins preserved)
│   │   ├── labels/                    # From `.archive/research/labels/`
│   │   ├── layout-editor/             # From `research/dash/layout-editor/` (shipped as `dev dash edit`)
│   │   └── dash-probes/               # From `research/dash/probes/` (completed C3 wifi/ble bring-up probes)
│   ├── captures/                      # PRESERVED IN PLACE (CSV/text captures; `.pcapng` gitignored)
│   ├── dumps/                         # PRESERVED IN PLACE (~2.1 GB local dumps, gitignored)
│   ├── logs/                          # PRESERVED IN PLACE (gitignored)
│   ├── vcds-data/                     # PRESERVED IN PLACE (gitignored symlinks)
│   ├── dash/                          # ACTIVE hardware handoff & bench rig
│   │   ├── README.md
│   │   ├── bench.sh                   # Referenced by `justfile` (`just bench`)
│   │   ├── can-bring-up.md
│   │   ├── alarm-thresholds.md
│   │   ├── ble-controller-hang.md
│   │   ├── ble-controller-hang.fix.diff
│   │   ├── usbflood.py
│   │   └── host/                      # EXCLUDED crate `vag-dash-host` (CI `bench-host`, `just host-check`)
│   ├── measure/
│   │   └── roles-sweep/               # EXCLUDED crate (newly registered in `Cargo.toml` + `just research-check`)
│   ├── new-cars/                      # ACTIVE investigation for 29-bit/MEB/MQB-evo future milestone
│   ├── odis-dtc/                      # ACTIVE format reference + `dump/` crate (`just research-check`)
│   ├── tools/                         # ACTIVE dev scripts (`orphans.py`, `sigint.py`, `skill-commands.py`)
│   ├── tuning/                        # ACTIVE future stage-1 FRF research + `frfscope/`
│   └── vcds-registry/                 # ACTIVE `RM.rod` format reference + scripts
└── vendor/                            # Unchanged (LFS `vcds-*.zip`; unpacked `vcds-*/` gitignored)
```

**Deleted completely from root:**
- `.archive/` (eliminated after migrating `.archive/research/` → `research/.archive/` and deleting `.archive/specs/` + `.archive/tasks/`)
- `todo/` (eliminated after migrating all 17 files into `.planning/`)
- Local untracked clutter: `.superpowers/` (488 KB), `.playwright-mcp/` (152 KB), `.DS_Store` (root, `research/`, `research/dumps/`), `.archive/research/clb-crack/.venv/` (189 MB), `research/tuning/frfscope/__pycache__/` (32 KB), and `research/dash/host/target/` (2.3 GB regenerable cargo cache)

### Exact File Migration Map

#### 1. `.archive/` Disposition

| Current Path | Action | Target Path | Rationale & Gotchas |
|--------------|--------|-------------|---------------------|
| `.archive/README.md` | `git mv` + edit | `research/.archive/README.md` | Delete committed XML tags `</content>` / `</invoke>` at lines 176–177; drop deleted `specs/` and `tasks/` sections; fix relative links (`../crates/...` → `../../crates/...`, `../CLAUDE.md` → `../../AGENTS.md`, `../research/vcds-registry/` → `../vcds-registry/`) |
| `.archive/research/car/` | `git mv` | `research/.archive/car/` | Preserves reference-car RE evidence |
| `.archive/research/labels/` | `git mv` | `research/.archive/labels/` | Preserves `.rod`/`.clb`/`TTTEXT`/`Codes.dat`/ODIS RE evidence |
| `.archive/research/clb-crack/` (tracked files) | `git mv` | `research/.archive/clb-crack/` | Preserves TEA crack scripts & notes |
| `.archive/research/clb-crack/{bin,ref,samples,decoded_*.txt}` (gitignored) | `mv` (after `.gitignore` update!) | `research/.archive/clb-crack/` | **CRITICAL:** `git mv` ignores untracked files. Update `.gitignore` to ignore `research/.archive/clb-crack/{bin/,ref/,samples/,decoded_*.txt}` FIRST, then `mv` them so proprietary Ross-Tech binaries are never staged and `.archive/` empties cleanly |
| `.archive/research/clb-crack/.venv/` (189 MB, untracked) | `rm -rf` | *(deleted)* | Regenerable Python venv junk |
| `.archive/research/{clone-crypto,vag-hex-framing,vcds-rus-crack}.md` | `git mv` | `research/.archive/` | Permanent negative results ("do not retry") |
| `.archive/specs/` (60 KB) | `git rm -r` | *(git history only)* | Superseded pre-pivot specs; full text remains in git history |
| `.archive/tasks/` (344 KB, `done/` + `roadmap-history.md`) | `git rm -r` | *(git history only)* | Retired historical task briefs; active decisions live in `.planning/DECISIONS.md` |

#### 2. `research/` Active vs Archived Audit

| Current Path | Action | Target Path | Rationale |
|--------------|--------|-------------|-----------|
| `research/dash/host/` | **KEEP** | `research/dash/host/` | Referenced by `justfile` (`host := "research/dash/host"`), `ci.yml` (`bench-host`), and `Cargo.toml` `exclude`. Clean its 2.3 GB `target/` locally if reclaiming space |
| `research/dash/{bench.sh,can-bring-up.md,alarm-thresholds.md,ble-controller-hang*,README.md,usbflood.py}` | **KEEP** | `research/dash/` | `bench.sh` is invoked by `just bench`; markdown docs are active hardware references |
| `research/dash/layout-editor/` | `git mv` | `research/.archive/layout-editor/` | Contains only 32-line historical `README.md` — already shipped as `vagcan dev dash edit` |
| `research/dash/probes/` | `git mv` | `research/.archive/dash-probes/` | Completed ESP32-C3 Wi-Fi/BLE recon probes with **zero** relative path deps on `crates/` (verified in `research/dash/probes/Cargo.toml`). Update `Cargo.toml` `exclude` from `"research/dash/probes"` to `"research/.archive/dash-probes"` |
| `research/odis-dtc/` (incl. `dump/`) | **KEEP** | `research/odis-dtc/` | `odis-dtc/dump` is a live ODIS pool inspector needed for future ODIS platforms (SK38X/VW38X/MEB) and depends on `../../../crates/data/vag-data-labels`; moving it would break path depth and put a CI-checked crate inside `.archive/`. Checked by new `just research-check` |
| `research/vcds-registry/` | **KEEP** | `research/vcds-registry/` | Authoritative live `RM.rod` format reference & verification scripts |
| `research/measure/roles-sweep/` | **KEEP** | `research/measure/roles-sweep/` | Active role-coverage probe; register in `Cargo.toml` `exclude` + `just research-check` |
| `research/new-cars/` | **KEEP** | `research/new-cars/` | Active RE for future 29-bit/CAN-FD/MEB milestone |
| `research/tuning/` | **KEEP** | `research/tuning/` | Future tuning pipeline + `frfscope/`; remove only `frfscope/__pycache__/` |
| `research/tools/` | **KEEP** | `research/tools/` | Active dev audit tools; update `skill-commands.py` to scan `.agents/skills/*/SKILL.md` |
| `research/captures/`, `research/dumps/`, `research/logs/`, `research/vcds-data/` | **KEEP** | *(in place)* | Explicitly preserved per `PROJECT.md` |

#### 3. `todo/` (All 17 Files) → `.planning/` Migration Map

| Current File | Disposition | Target in `.planning/` | What Is Preserved |
|--------------|-------------|------------------------|-------------------|
| `todo/README.md` ("Decisions (owner)") | Distill & migrate | `.planning/DECISIONS.md` + link from `PROJECT.md` | All ~40 dated owner decisions (pin 1 power, single source per run, output shapes, alarm thresholds, BLE unauthenticated tradeoff, etc.) |
| `todo/README.md` ("Not verified on hardware" + Next #8–#20) | Distill & migrate | `.planning/HARDWARE-VERIFICATION.md` | Consolidated Bench / Parked Car / On-a-Drive verification matrix with exact commands (`vagcan adaptations`, `faults -v`, ESC `713` silence repro, `02:102A–102C`, reverse gear `0x0C` vs `7`, `710:2A09,2A1C`, `dashcfg state`) |
| `todo/dash/04-alarms.md`, `06-car-and-bench.md`, `17-bench-ble-usb.md`, `18-setpoints-and-drift.md`, `19-stalk-and-stopwatch.md`, `20-fault-count.md` | Extract open car/bench checks, then delete | `.planning/HARDWARE-VERIFICATION.md` + `.planning/todos/pending/slcan-unplug-recovery.md` | Every unverified car check + open `dash/17` §2 item 8 (`--slcan` stuck on `kill -STOP` / unplug) |
| `todo/dash/15-enclosure.md` | Extract open print item, then delete | `.planning/todos/pending/dash-enclosure-print.md` | CAD location (`~/CAD/projects/vagcan/`), 2026-10-03 unprinted CAD deltas (`9554fc9`, `44c19c7`) |
| `todo/dash/21-runs-in-flash.md` | Migrate as pending todo | `.planning/todos/pending/dash-runs-in-flash.md` | Design + open owner questions (how many runs, when LIMIT writes) |
| `todo/dash/22-oled.md` | Extract open orientation item, then delete | `.planning/todos/pending/dash-oled-orientation.md` | `turned` screen orientation paired with enclosure mounting |
| `todo/dash/23-power-consumption.md` | Migrate as pending todo | `.planning/todos/pending/dash-power-consumption.md` | Strip watts design + dependency on `710:2A09,2A1C` car check |
| `todo/label-lookup/04-vcds-follow-ups.md` | Migrate as pending todo | `.planning/todos/pending/vcds-follow-ups.md` | Open owner decisions (`GV_`/`INC` chain, Russian-only fallback under single `~/.vagcan/vcds/`, `rod-keys.json` content hash, `remove_stale_copies` live PID, `recover_classic_key` disposition) |
| `todo/measure/01-pedal-at-rest.md` | Migrate as pending todo | `.planning/todos/pending/measure-pedal-at-rest.md` | 15.69% absolute pedal `F449` bug blocking coastdown + `IDE04005` (`F45A`) / baseline options |
| `todo/measure/02-cross-check-tracks.md` | Migrate as pending todo | `.planning/todos/pending/measure-cross-check-tracks.md` | Interleaved multi-unit cross-check speed bug + two owner options |
| `todo/dash/13-screens.md`, `14-one-bus-three-clients.md`, `todo/dash/README.md` | Verify design rationale is in `ARCHITECTURE.md`, then delete | `ARCHITECTURE.md` (if any gap) | Shipped architecture; verbatim files remain in git history |

#### 4. Agent Instructions & Skills Unification

| Path | Action | Notes |
|------|--------|-------|
| `AGENTS.md` | Clean & track in git | Fix all `Claude → Codex` corruption: line 9 (`Assisted-By:` example), line 12 (remove stale `Codex-Session:` or make runtime-neutral), lines 69–78 (restore `.claude/settings.json` path and accurate Claude Code hook description), lines 130–133 (fix drifted `units --identify` witness + Mode-09 guard description), Project structure tree (reflect `.planning/` and `research/.archive/`, remove `.archive/` and `todo/`) |
| `CLAUDE.md` | Replace with thin wrapper | `@AGENTS.md` + 1-line note (`Canonical engineering rules live in AGENTS.md.`) — natively expanded by Claude Code, portable across OSes |
| `GEMINI.md` | Create thin wrapper | `@AGENTS.md` + 1-line note (`Canonical engineering rules live in AGENTS.md.`) — natively expanded by Gemini CLI / Antigravity |
| `.agents/skills/{cleanup,use-vagcan}/SKILL.md` | Clean & track in git | Start from `.claude/skills/` (which was NOT corrupted by `Claude → Codex`), then cleanly update paths to `AGENTS.md`, `.agents/skills/`, `.planning/`, and `research/.archive/` |
| `.claude/skills` | Replace dir with relative symlink `../.agents/skills` | Preserves Claude Code auto-discovery without duplicating skill text |
| `.claude/settings.json` | **KEEP** | Claude Code `PostToolUse` `rustfmt --edition 2024` hook only fires from `.claude/settings.json` |
| `.gitignore` | Update | Keep `.claude/*`, `!.claude/settings.json`, `!.claude/skills`; add `.agents/*`, `!.agents/skills/`; move `.archive/research/clb-crack/*` ignores to `research/.archive/clb-crack/*` |
| `research/tools/skill-commands.py` | Edit line 13 & line 56 | Change `.claude/skills/*/SKILL.md` → `.agents/skills/*/SKILL.md` |
| Live code/CI/doc references (~123 hits for `CLAUDE.md`) | Update `CLAUDE.md` → `AGENTS.md` | Priority: `justfile:157,164`, `.github/workflows/ci.yml:160,202`, `crates/dash/vag-dash-fw/ram-budget.sh:9,39`, `crates/cli/vag-cli-core/tests/source_guard.rs:1,172`, `ARCHITECTURE.md`, `docs/virtual-car.md`, then crate doc comments in one mechanical commit |

### Structure Rationale

- **Eliminating root `.archive/` and `todo/`:** Drops top-level directory count and eliminates two overlapping planning/archiving models. Active planning lives exclusively in `.planning/` (GSD); retired RE evidence lives under `research/.archive/` directly beside active research.
- **Thin `@AGENTS.md` wrappers instead of root symlinks:** Both Claude Code and Gemini CLI expand `@AGENTS.md` natively without symlink portability edge cases, while `.claude/skills -> ../.agents/skills` keeps skill discovery zero-duplication on macOS/Linux (the only supported dev OSes for `vagcan` + ESP32 firmware).
- **Keeping `research/odis-dtc/` and `research/dash/host/` in place:** Both contain excluded Cargo crates with relative `path = "../../../crates/..."` dependencies (and `host` is hardcoded in `justfile` and `ci.yml`). Leaving them at depth 2 avoids needless path churn and keeps CI-checked crates outside `.archive/`.

## Architectural Patterns

### Pattern 1: Single-Source Road-Speed Decoding Across MCU and Host (Safety Fix J2)

**What:** Reuse `vag_uds_client::guard::{SPEED_REQUEST_ID, SPEED_RESPONSE_ID, SPEED_REQUEST, road_speed}` directly from `crates/cli/vag-cli-diag/src/safety.rs` instead of maintaining a parallel `0xF40D` parser.
**When to use:** Any host safety check that shares protocol validation semantics with the `no_std` ESP32-C3 board guard.
**Trade-offs:** Calling `uds.request(SPEED_REQUEST[0], &SPEED_REQUEST[1..])` and passing `[0x62, ...resp]` to `guard::road_speed(&pdu)` requires **zero changes to `vag-uds-client`**, which guarantees **0 bytes of ESP32-C3 static-RAM delta** (`just fw-ram`) and zero `no_std` API churn, while guaranteeing byte-for-byte identical rejection of multi-byte `F40D` payloads (e.g. `[0x00, 0x0A]` = 25.6 km/h LE ×0.01 → `None` → `NotStationary::Unknown`).

**Exact Boundary (`crates/cli/vag-cli-diag/src/safety.rs`):**
```rust
use vag_uds_client::guard::{self, SPEED_REQUEST, SPEED_REQUEST_ID, SPEED_RESPONSE_ID};

/// Is the car standing still?
///
/// Reuses `vag_uds_client::guard::road_speed` — the exact same decoder the board
/// runs — so any multi-byte, short, or negative `0xF40D` answer returns `None`
/// (treated as moving), never `Some(0)`.
pub async fn road_speed_kmh<T: AsyncIsoTpTransport>(uds: &mut AsyncUdsClient<T>) -> Option<u8> {
	let resp = uds.request(SPEED_REQUEST[0], &SPEED_REQUEST[1..]).await.ok()?;
	let mut pdu = Vec::with_capacity(1 + resp.len());
	pdu.push(0x62);
	pdu.extend_from_slice(&resp);
	guard::road_speed(&pdu)
}
```
And in `require_stationary`: address `CanId::Standard(SPEED_REQUEST_ID)` / `CanId::Standard(SPEED_RESPONSE_ID)` directly, removing duplicate local constants `ENGINE_REQUEST`, `ENGINE_RESPONSE`, and `SPEED_DID`.

**Required regression tests in `crates/cli/vag-cli-diag/src/safety.rs`:**
- Multi-byte `F40D` response `[0x00, 0x0A]` returns `None` (and `require_stationary` returns `Err((_, NotStationary::Unknown))`).
- Empty `F40D` response `[]` returns `None`.
- Single-byte `[0x00]` returns `Some(0)`; `[57]` returns `Some(57)`.

### Pattern 2: Unbroken `scan::Guard` Coverage Across Multi-Stage Sweeps (`car.rs` Mode-09 Fix)

**What:** Route the Mode-09 reads (`F802`, `F804`, `F80A` from `vag_data_labels::obd::VEHICLE_INFO`) in `crates/cli/vag-cli-diag/src/car.rs:674-683` through a second `scan::scan_dids` call sharing the **same** `&mut scan::Guard` (same `anomaly::Monitor` and `witness: Some(0xF187)`) rather than raw `uds.read_data_by_identifier(did)` calls.
**When to use:** Any command that reads additional DIDs after a primary sweep range while wanting to preserve separate `stats.asked` reporting for the primary block (`"6 of 256 identifiers of F100-F1FF answered"` in `props::render` and `tests/e2e/demo/identify.md`).
**Trade-offs:**
- Preserves `stats.asked == 256` for `F100-F1FF` so existing golden `tests/e2e/demo/identify.md` output stays valid.
- Preserves continuous silence counting across the `F1FF` → `F802` boundary (2 silences at `F1FE`–`F1FF` + 1 silence at `F802` immediately triggers `QUIET_RUN = 3` halt!).
- Appending `if guard.monitor.halted().is_none() { guard.confirm(&mut uds).await; }` matches `crates/cli/vag-cli-diag/src/adaptations.rs:525-527` so a unit that collapsed during Mode-09 is also caught by re-reading `0xF187`.

**Exact Boundary (`crates/cli/vag-cli-diag/src/car.rs:671-688`):**
```rust
	let mode09: Vec<std::ops::RangeInclusive<u16>> = vag_data_labels::obd::VEHICLE_INFO
		.iter()
		.map(|(pid, _)| {
			let did = vag_data_labels::obd::did_for_info_pid(*pid);
			did..=did
		})
		.collect();
	let mut info = Vec::new();
	scan::scan_dids(&mut uds, &mode09, std::time::Duration::from_millis(2), 0, &mut guard, |hit| {
		if let Some((_, name)) = vag_data_labels::obd::VEHICLE_INFO
			.iter()
			.find(|(pid, _)| vag_data_labels::obd::did_for_info_pid(*pid) == hit.did)
			&& let Some(items) = vag_data_labels::obd::decode_info_text(&hit.data)
		{
			info.push((hit.did, (*name).to_string(), items.join(", ")));
		}
		Ok(())
	})
	.await?;
	if guard.monitor.halted().is_none() {
		guard.confirm(&mut uds).await;
	}
	if let Some(halt) = monitor.halted() {
		let mut progress = progress::Line::new();
		progress.notice(&halt.report());
		anyhow::bail!("the read was stopped: control unit {} changed while it was being read", halt.unit());
	}
```

**Companion J3 fix in `car.rs:593-600`:**
Only attach `.help("to read it while driving anyway, add `--while-driving`")` when `matches!(why, safety::NotStationary::Moving(_))`. When `why == safety::NotStationary::Unknown`, never suggest overriding the moving-car check — this closes J3 without breaking `tests/e2e/moving/refused.md` (which tests `30 km/h`) or `crates/cli/vag-cli/src/main.rs:1500`.

**Companion doc fix in `crates/cli/vag-cli-diag/src/scan.rs:24-26`:**
Update the module doc comment that falsely says `units --identify <unit> and sensors run with witness: None` — `units --identify <unit>` probes `0xF187` and passes `witness: Some(0xF187)`; only `sensors` passes `witness: None`.

### Pattern 3: Environment-Parameterized Charm VHS Demo Pipeline

**What:** Author Charm VHS `.tape` files under `docs/media/tapes/` that never hardcode a PTY path or `~/.vagcan` path; instead, a thin runner (`docs/media/tapes/run-tapes.sh`) boots `vagcan dev sim` against a synthetic `demo-car.toml`, populates an ephemeral `VAGCAN_HOME` SQLite cache (mirroring `crates/cli/vag-cli/tests/e2e.rs`), exports `VAGCAN_DEVICE` + `VAGCAN_HOME`, and invokes `vhs`.
**When to use:** Generating crisp, reproducible terminal GIFs for `README.md` (`info`, `units`, `faults`, `watch`, `measure`) with zero dependency on physical car access or private vehicle data.
**Trade-offs:**
- Requires `vhs` (not currently installed on this machine — must be documented in `docs/dev-setup.md` via `brew install vhs` and kept outside `just check` / CI so CI does not need Chromium/ttyd).
- **Zero-rewrite upgrade path to real-car captures:** Swapping a sim demo for a real-car capture only requires generating a sanitized profile via `vagcan dev sim --from <recording.csv>` (with VIN redacted) or pointing `VAGCAN_DEVICE` at a live adapter / replay capture and re-running the identical `.tape` file.

## Data Flow & Dependency Graph (Build / Phase Order)

### Why Build Order Matters

Several hidden couplings will break CI, `source_guard.rs`, `tests/e2e/`, or proprietary-file isolation if phases execute out of order:

```text
[Phase 1: Git Hygiene, `.gitignore`, Agent Unification & Archive Move]
    │  1a. Update `.gitignore` FIRST (`research/.archive/clb-crack/*`, `.agents/*`)
    │  1b. Clean untracked junk (`.superpowers`, `.playwright-mcp`, `.venv`, `.DS_Store`)
    │  1c. `git mv` `.archive/research/*` → `research/.archive/`; `mv` gitignored bins;
    │      `git rm -r` `.archive/{specs,tasks}`; move `layout-editor` & `probes`
    │  1d. Unify `AGENTS.md` + `.agents/skills/` + `CLAUDE.md`/`GEMINI.md` wrappers
    │      + `.claude/skills` symlink + update `skill-commands.py` + `CLAUDE.md` refs
    │  1e. Prune 3 stale worktrees, delete merged/agent branches, triage 2 stashes
    │  ── Gate: `just check` green + `git status` clean of proprietary Ross-Tech files ──
    ▼
[Phase 2: `todo/` → `.planning/` (GSD) Migration & Retirement]
    │  2a. Audit all 17 `todo/` files → `.planning/{DECISIONS.md,HARDWARE-VERIFICATION.md}`
    │      and `.planning/todos/pending/*.md`
    │  2b. Distill any remaining design facts into `ARCHITECTURE.md`
    │  2c. `git rm -r todo/` + update remaining `todo/` pointers in `AGENTS.md`/`README.md`
    │  ── Gate: `todo/` gone; zero dangling links in `AGENTS.md` / `ARCHITECTURE.md` ──
    ▼
[Phase 3: Targeted Safety, Witness-Doc & CI Hygiene Fixes]
    │  3a. `safety.rs`: delegate `road_speed_kmh` to `vag_uds_client::guard::road_speed`
    │      + multi-byte regression tests (0 B firmware RAM delta)
    │  3b. `car.rs`: route Mode-09 (`F802`/`F804`/`F80A`) through `scan::scan_dids`
    │      with `&mut guard` + `confirm` + J3 (`--while-driving` only on `Moving`)
    │      + integration tests in `sensors_guard.rs`
    │  3c. Fix drifted witness docs in `scan.rs` & `AGENTS.md`
    │  3d. `Cargo.toml` `exclude` (`roles-sweep`, moved `dash-probes`) + `just research-check`
    │      + `.github/workflows/ci.yml` job + `VAGCAN_DASH_WASM_REQUIRED=1` on `just build/install`
    │  3e. Triage high-priority `CONCERNS.md` hygiene items (e.g., `remove_stale_copies` live PID)
    │  ── Gate: `just check` (incl. `e2e`, `no-std`, `fw-check`, `fw-ram`, `dead-code`,
    │      `research-check`) 100% green + `skill-commands.py` green ──
    ▼
[Phase 4: README Overhaul, Dev-Setup Docs, Media Slots & Charm VHS Demos]
    │  4a. Write `docs/dev-setup.md` (Rust, `just`, targets, `espflash`, external GSD install)
    │  4b. Create `docs/media/CAPTURE-CHECKLIST.md` & `docs/media/{photos,demos,tapes}/`
    │  4c. Author `docs/media/tapes/{demo-car.toml,run-tapes.sh,info,units,faults,watch,measure}.tape`
    │      (runs against final Phase 3 CLI output — no re-recording after safety fixes!)
    │  4d. Overhaul `README.md` with updated roadmap, demos, media slots, and `docs/dev-setup.md` link
    │  ── Gate: `just check` green + `python3 research/tools/skill-commands.py target/e2e/vagcan` ──
```

### Ordering Rationale

1. **Phase 1 before Phase 2:** Moving `.archive/` and unifying `AGENTS.md`/`.agents/` establishes canonical paths FIRST so the migrated `.planning/` files never get written with stale `CLAUDE.md` or `.archive/research/` links that immediately need rewriting. Updating `.gitignore` *before* moving `.archive/research/clb-crack/` prevents accidental staging of proprietary Ross-Tech binaries.
2. **Phase 2 before Phase 3:** Retiring `todo/` before touching code ensures `AGENTS.md`, `scan.rs`, and commit messages reference `.planning/` cleanly and any follow-up notes discovered during Phase 3 land directly in GSD `.planning/todos/pending/`.
3. **Phase 3 before Phase 4:** Finalizing safety-guard CLI behavior (`car.rs` Mode-09 + J3 messages) and `justfile` recipes (`research-check`, `dev-setup.md` commands) BEFORE recording VHS demos and finalizing `README.md` guarantees terminal demos and docs reflect the exact shipped CLI output and recipes on the first pass.

## Scaling & Maintenance Considerations

| Concern | Current State | Target / Guard |
|---------|---------------|----------------|
| Excluded research crate rot | 3 excluded crates unchecked by CI; `roles-sweep` missing from `Cargo.toml` `exclude` | Register all excluded crates in `Cargo.toml`; run `just research-check` (`roles-sweep` + `odis-dtc/dump`) in `just check` and CI |
| Media asset bloat in git | No media assets yet | Keep VHS GIFs compact (900×520, low FPS, <= 500 KB each) under `docs/media/demos/`; document size/format rules in `docs/media/CAPTURE-CHECKLIST.md` so raw 50 MB phone videos are never committed directly |
| Multi-runtime agent drift | `CLAUDE.md` + `.claude/` vs broken auto-renamed `AGENTS.md` + `.agents/` | Single canonical `AGENTS.md` + `.agents/skills/`; thin `@AGENTS.md` wrappers for `CLAUDE.md`/`GEMINI.md`; `skill-commands.py` validates `.agents/skills/*/SKILL.md` |
| Firmware SRAM budget | `vag-dash-fw` has ~17 KB stack headroom with BLE (`ram-budget.sh`) | Unifying `safety.rs` inside `vag-cli-diag` avoids touching `vag-uds-client` (`no_std`), keeping firmware static-RAM delta at **0 B** |

## Anti-Patterns

### Anti-Pattern 1: Running `git mv .archive/research research/.archive` Before Updating `.gitignore`

**What people do:** Move `.archive/research/` first and update `.gitignore` afterwards, or assume `git mv` moves untracked files.
**Why it's wrong:** `.archive/research/clb-crack/` contains 15+ MB of gitignored proprietary Ross-Tech binaries/samples (`bin/`, `ref/`, `samples/`, `decoded_*.txt`) and a 189 MB `.venv/`. Moving them before `.gitignore` matches `research/.archive/clb-crack/*` makes `git add` stage proprietary binaries; forgetting to move them leaves `.archive/` non-empty.
**Do this instead:** Update `.gitignore` first, `rm -rf .archive/research/clb-crack/.venv`, `git mv` tracked files, `mv` the gitignored `clb-crack` data dirs into `research/.archive/clb-crack/`, and verify with `git status --ignored` before committing.

### Anti-Pattern 2: Deleting `.claude/settings.json` During `.agents/` Unification

**What people do:** Delete the entire `.claude/` directory when making `.agents/` canonical.
**Why it's wrong:** Claude Code only reads `PostToolUse` hooks from `.claude/settings.json`. Removing it silently disables automatic `rustfmt --edition 2024` formatting on edits for Claude Code sessions.
**Do this instead:** Keep `.claude/settings.json` tracked via `!.claude/settings.json` in `.gitignore`, and replace `.claude/skills/` with a symlink `../.agents/skills`.

### Anti-Pattern 3: Checking `research/dash/probes` in Host `just research-check`

**What people do:** Loop over every `research/**/Cargo.toml` in `just research-check`.
**Why it's wrong:** `research/dash/probes` (moved to `research/.archive/dash-probes`) targets `riscv32imc-unknown-none-elf` with `esp-hal = "=1.0.0-rc.0"` and `build-std`; running host `cargo check` on it fails immediately, and it has zero path dependencies on workspace crates so it cannot rot from workspace API changes.
**Do this instead:** Scope `just research-check` strictly to the host path-dependent research crates: `research/measure/roles-sweep` and `research/odis-dtc/dump`.

### Anti-Pattern 4: Merging Mode-09 (`F802`/`F804`/`F80A`) Into `F100..=F1FF` `stats.asked`

**What people do:** Append `0xF802..=0xF802`, `0xF804..=0xF804`, `0xF80A..=0xF80A` to `ranges` in the first `scan::scan_dids` call in `car.rs:640`.
**Why it's wrong:** Changes `stats.asked` from `256` to `259`, producing `"6 of 259 identifiers of F100-F1FF answered"` (factually wrong) and breaking `tests/e2e/demo/identify.md:49`.
**Do this instead:** Run a second `scan::scan_dids` over the 3 Mode-09 single-DID spans using the **same** `&mut guard` (`anomaly::Monitor` + `witness: Some(0xF187)`), preserving `stats.asked == 256` while maintaining continuous silence/witness enforcement.

## Integration Points

### Internal Boundaries Affected

| Boundary | Interaction | Required Verification |
|----------|-------------|-----------------------|
| `vag-cli-diag::safety` → `vag-uds-client::guard` | Calls `guard::road_speed(&pdu)` using `SPEED_REQUEST_ID`, `SPEED_RESPONSE_ID`, `SPEED_REQUEST` | `cargo test -p vag-cli-diag safety` + `just e2e` (`tests/e2e/moving/refused.md`) |
| `vag-cli-diag::car::identification` → `vag-cli-diag::scan` | Routes `F802`/`F804`/`F80A` through `scan::scan_dids` + `guard.confirm` on the shared `scan::Guard` | `cargo test -p vag-cli-diag --test sensors_guard` + `just e2e` (`demo/identify.md`, `flaky/stopped.md`) |
| `vag-cli-core/tests/source_guard.rs` → CLI crates | Scans non-test `.rs` lines across 5 crates for literal glyphs and direct store access | `just test` (update comment `CLAUDE.md` → `AGENTS.md` only; no behavioral change) |
| `Cargo.toml` `[workspace].exclude` → `research/` | Excludes non-workspace crates (`vag-dash-fw`, `research/dash/host`, `research/.archive/dash-probes`, `research/odis-dtc/dump`, `research/measure/roles-sweep`) | `just check` + `just research-check` |
| `justfile` → `.github/workflows/ci.yml` | Every CI job calls exactly one `just <recipe>`; `just check` runs the full CI matrix locally | Run full `just check` (plus `just research-check`) |
| `research/tools/skill-commands.py` → `.agents/skills/` | Validates every backticked `vagcan …` command and flag in skills against compiled `target/e2e/vagcan --help` | `just e2e && python3 research/tools/skill-commands.py target/e2e/vagcan` |
| `docs/media/tapes/*.tape` → `vagcan dev sim` | Spawns PTY virtual car (`vag-uds-sim`), injects `VAGCAN_DEVICE` + `VAGCAN_HOME`, records deterministic GIFs | `vhs` local run against `docs/media/tapes/run-tapes.sh` (non-CI dev recipe) |

## Sources

- Direct repository inspection at `HEAD` (`2026-12-04`):
  - `Cargo.toml`, `justfile`, `.github/workflows/ci.yml`, `.gitignore`, `.claude/settings.json`
  - `crates/cli/vag-cli-diag/src/{safety.rs,car.rs,scan.rs,props.rs,adaptations.rs,anomaly.rs}`
  - `crates/cli/vag-cli-diag/tests/sensors_guard.rs`
  - `crates/uds/vag-uds-client/src/{guard.rs,uds_async.rs}`
  - `crates/cli/vag-cli/src/main.rs`, `crates/cli/vag-cli/tests/e2e.rs`, `crates/cli/vag-cli-core/tests/source_guard.rs`
  - `tests/e2e/{demo/identify.md,demo/car.toml,moving/refused.md,flaky/stopped.md}`
  - `.archive/README.md`, `todo/README.md`, `README.md`, `research/{dash,odis-dtc,vcds-registry,measure,tools}/`
- `.planning/PROJECT.md`, `.planning/codebase/{ARCHITECTURE.md,STRUCTURE.md,CONCERNS.md}`

---
*Architecture research for: vagcan repo reorganization, agent unification, GSD migration, docs/VHS demos, and safety/CI fixes*
*Researched: 2026-12-04*
