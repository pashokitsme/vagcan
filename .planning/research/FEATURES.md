# Feature Research

**Domain:** Open-source Rust CLI + ESP32-C3 embedded hardware repository cleanup, `todo/` → GSD migration, safety/CI hardening, and welcoming README/docs overhaul (`vagcan`)
**Researched:** 2026-12-04
**Confidence:** HIGH (repository audit of all 17 `todo/` files, 3 `docs/` files, `.archive/`, `README.md`, `CONCERNS.md`, and live Rust safety code) / MEDIUM (external open-source CLI/hardware README & Charm VHS patterns, cross-checked via web search)

---

## Existing File Audit (`todo/` and `docs/`)

Before categorizing features, this audit maps every existing file in `todo/` (17 files) and `docs/` (3 files) to its exact migration or overhaul disposition so zero details are lost when `todo/` is retired.

### `todo/` Complete 17-File Migration Map

| # | Current File | Lines | Contents & Open Payload | Migration Destination |
|---|---|---|---|---|
| 1 | `todo/README.md` | 350 | 2026-10-21/28 status, **38 owner decisions**, **20 "Next, in order" items** (5 offline, 13 car checks, 2 struck-through), command-name history, **6 dead/negative results**, **2 open-and-bounded items** (`TTTEXT2.ROD`, per-car unit pairings), **3 parked items** (`project::covering()`, BLE out of `fw` build, `vag-runtime-*`) | Split cleanly into: `.planning/DECISIONS.md` (38 owner decisions), `.planning/HARDWARE-CHECKPOINTS.md` (car/bench checks + ESC `713` bug + `f58678c`/`4db21f6` verification), `.planning/BACKLOG.md` (future milestones, parked items, open owner calls), `research/.archive/README.md` (negative results + command-name history) |
| 2 | `todo/dash/README.md` | 75 | 5 permanent dash invariants (board resolves no label data; single-car plan + `F187` check; no writes; no invented data; fixed chart scale), crate map, task table | Fold permanent invariants into `ARCHITECTURE.md` (Dash section) and `docs/dash/hardware.md`; retire task table |
| 3 | `todo/dash/04-alarms.md` | 294 | Merged (PR #26); full alarm spec + owner threshold table (misfires `291D`–`2920`, knock retard `200A`–`200D`, coolant `F405`, boost drift `202A`/`2029`) + **open car checks** (misfire window, retard recording with `200A`–`200D` for replay, blink on drive) | Open car checks → `.planning/HARDWARE-CHECKPOINTS.md`; reference threshold rationale → `research/dash/alarm-thresholds.md` (verify already captured) |
| 4 | `todo/dash/06-car-and-bench.md` | 63 | **6 car-only open questions**: `0x22` batch limit on `7E0`/`7E1`, `0x4E60` clutch slip, `200A`–`200D`/`291D`–`2920` live sign/rest, boost absolute vs gauge owner choice (`202A` answered absolute 2026-09-13), DQ200 live clutch temp, real poll rate/chart window | `.planning/HARDWARE-CHECKPOINTS.md` (section: Car Discovery Questions) + owner choice on boost gauge vs absolute in `.planning/BACKLOG.md` |
| 5 | `todo/dash/13-screens.md` | 105 | Reference-car channel menu (Engine E1–E29, Gearbox G1–G12, Cluster K1–K3, ESC S1–S3, Derived D1–D5) | Move to `research/dash/screen-channel-menu.md` (reference-car evidence, not a backlog task) |
| 6 | `todo/dash/14-one-bus-three-clients.md` | 379 | Consolidated scheduler/subscription/two-mode (`dash` vs `--slcan`) architecture design + §6a lever probe + §7 work order | Move to `research/.archive/dash/14-one-bus-three-clients.md` (implemented architectural record; ensure key decisions are in `.planning/DECISIONS.md` and `ARCHITECTURE.md`) |
| 7 | `todo/dash/15-enclosure.md` | 254 | CAD hand-off (`~/CAD/projects/vagcan/`), Bambu A1 clearance lessons (0.1 mm XY, 1.2 mm solder rails), caliper dimensions, **open print** of 2026-10-03 changes (`9554fc9`, `44c19c7`) | Open print checkpoint → `.planning/HARDWARE-CHECKPOINTS.md`; hardware/enclosure summary & CAD pointer → `docs/dash/hardware.md`; detailed CAD hand-off → `research/dash/enclosure.md` |
| 8 | `todo/dash/17-bench-ble-usb.md` | 162 | Bench & car test matrix; **open bench**: §2 item 8 (unplug USB in adapter mode) + known `kill -STOP` adapter-mode bug; **open car §4**: USB cable through board, moving-car guard (`bleuds`), CANable on car traffic, ESC wheel speeds `1800`–`1803` & `1822` | Open bench/car matrix → `.planning/HARDWARE-CHECKPOINTS.md`; `kill -STOP` adapter-mode bug → `.planning/BACKLOG.md` |
| 9 | `todo/dash/18-setpoints-and-drift.md` | 123 | Merged (PR #4); **open car check**: tune `drift_percent`, `drift_hold_ms`, `drift_min_setpoint` on a real pull | Open car check → `.planning/HARDWARE-CHECKPOINTS.md` |
| 10 | `todo/dash/19-stalk-and-stopwatch.md` | 490 | Merged (PR #12); **open car checks** items 4–6 (0–100 vs `measure --ble`, run saved before `GO` surviving power cycle, `+`/`−` never triggering LIMIT/previous) + item 7 (GPIO 3–5 pin buttons on bench) | Open checks → `.planning/HARDWARE-CHECKPOINTS.md`; permanent stalk/button design rules already live in `docs/dash/dash-toml.md` & `.planning/DECISIONS.md` |
| 11 | `todo/dash/20-fault-count.md` | 447 | Built 2026-09-27; **6 open car checks** (compare count vs `vagcan faults`, USB log timing/NRC 21 watch, skipped shared IDs `776`/`777`, BLE `info` during count, inverted badge on active fault, NRC 21 backoff check) | Open car checks → `.planning/HARDWARE-CHECKPOINTS.md`; design notes (`MAX_UNITS`, `SharedId`, `Busy` backoff) → `research/.archive/dash/20-fault-count.md` |
| 12 | `todo/dash/21-runs-in-flash.md` | 83 | **Unstarted feature** + 3 owner decisions (single run vs ring of N in own sector, when LIMIT/cruise-close writes, `dashcfg runs` / USB read / erase) + shipped schema-3 / `PLAN_ID` record | Feature spec + 3 owner questions → `.planning/BACKLOG.md` (future Dash milestone seed); schema-3 record → `ARCHITECTURE.md` |
| 13 | `todo/dash/22-oled.md` | 65 | Merged (PR #21); SSD1322 Ver 2.1 `R6→R5` 4SPI mod, GPIO8/20/21 standard wiring, rev v1.1 USB enumeration issue; **4 open items** (`turned` orientation with housing, burn-in shift parked, housing, 4-bit grey levels) | Hardware wiring/mod notes → `docs/dash/hardware.md`; rev v1.1 USB check → `.planning/HARDWARE-CHECKPOINTS.md`; `turned` / burn-in / grey levels → `.planning/BACKLOG.md` |
| 14 | `todo/dash/23-power-consumption.md` | 54 | **Unstarted feature**: watts in status strip; needs car watch (`710:2A09,2A1C`, `122A` check) + derived-channel support | Car check → `.planning/HARDWARE-CHECKPOINTS.md`; derived-channel + strip watts feature → `.planning/BACKLOG.md` |
| 15 | `todo/label-lookup/04-vcds-follow-ups.md` | 68 | **3 owner decisions** (gateway 4 ID reads, plain `[MWB]` first-row check, `rod::recover_classic_key` orphan; note item #3 witness is drifted — `units --identify` already seeds `0xF187`), **5 offline tasks** (Russian-only dual install, content-hash `rod-keys.json`, `~/.vagcan/rod/` build isolation, concurrent `setup` PID race, `dev vcds` unit-rows + `[INC]` fault chain), **1 car check** (cluster `22D2` 9-bit vs 16-bit) | Concurrent `setup` PID race → optional fix in this milestone or `.planning/BACKLOG.md`; all other open items & owner decisions → `.planning/BACKLOG.md`; `22D2` check → `.planning/HARDWARE-CHECKPOINTS.md` |
| 16 | `todo/measure/01-pedal-at-rest.md` | 29 | **Bug + owner decision**: engine `F449` reads 15.69% at rest blocking `measure setup` coastdown (`<= 1.0%`); 3 options (`IDE04005`/`F45A`, rest-relative baseline, both) | `.planning/BACKLOG.md` (section: Owner Decisions Needed / Measure Bugs) |
| 17 | `todo/measure/02-cross-check-tracks.md` | 27 | **Bug + owner decision**: 6 units' cross-check speeds interleave into one series; 2 options (one track per unit vs poll first unit only) | `.planning/BACKLOG.md` (section: Owner Decisions Needed / Measure Bugs) |

### `docs/` Current State & Gaps (3 Existing Files → Target Doc Suite)

| File | Status Today | Needed Changes / Role |
|---|---|---|
| `docs/dash/dash-toml.md` (762 lines) | Comprehensive, well-maintained reference | Keep intact; repair any links pointing to `todo/` or `.archive/` |
| `docs/odis-project-mapping.md` (261 lines) | Authoritative S42 platform table | Keep intact; linked from `README.md` setup section |
| `docs/virtual-car.md` (232 lines) | Clear `vagcan dev sim` + TOML profile guide | Keep intact; elevate visibility from `README.md` Quickstart ("Try without a car") |
| **`docs/development.md`** *(missing)* | Does not exist | **NEW (Table Stakes):** Contributor/developer onboarding — Rust 2024, `just`, `wasm32-unknown-unknown`, `riscv32imc-unknown-none-elf`, `espflash`, `just check`, `just fw-ram`, `AGENTS.md`/`.agents/` workflow, and external GSD installation (`npx -y @opengsd/gsd-core@latest`) |
| **`docs/dash/hardware.md`** *(missing)* | Hardware BOM, wiring tables, and OLED notes live scattered across `README.md`, `todo/dash/15`, `todo/dash/22`, `research/dash/README.md` | **NEW (Table Stakes):** Dedicated hardware build guide (BOM, CANable vs ESP32-C3 SuperMini, 120 Ω terminator removal, OBD-II pinout, SSD1322 4SPI `R6→R5` mod & GPIO8/20/21 wiring, rev v0.4 BLE caveat, enclosure/CAD pointer) — lets `README.md` stay concise and scannable |
| **`docs/demos/` + `docs/media-checklist.md`** *(missing)* | Zero demo GIFs, zero `.tape` files, zero hardware/OLED screenshots in repo (only 11 vendored `VW_Flash` PNGs under `research/tuning/`) | **NEW (Table Stakes):** Charm VHS `.tape` scripts + rendered GIFs (`info`, `units`, `faults`, `watch`, `measure`) running on `vag-uds-sim`, plus a concrete hardware/UI capture shot-list and real-car swap-in guide |

---

## Feature Landscape

### Table Stakes (Users & Maintainers Expect These for This Milestone to Succeed)

Missing any item here leaves the repository split across competing trackers, keeps known safety bugs open, or leaves `README.md` unwelcoming and stale.

| Feature | Why Expected | Complexity | Notes |
|---|---|---|---|
| **1. Lossless `todo/` → GSD migration & `todo/` deletion** | Eliminates split-brain tracking; GSD `.planning/` becomes the single source of truth | MEDIUM | Audit and transfer all 17 `todo/` files into structured GSD files: `.planning/DECISIONS.md` (all 38 owner decisions), `.planning/HARDWARE-CHECKPOINTS.md` (all ~25 car/bench verification items + ESC `713` note), `.planning/BACKLOG.md` (unstarted features, parked items, owner-decision bugs, `CONCERNS.md` deferred tech debt), and `research/.archive/` (design records + negative results). Delete `todo/` completely and repair every link to `todo/` in `README.md`, `ARCHITECTURE.md`, `AGENTS.md`, `docs/`. |
| **2. Root `.archive/` elimination & `research/` cleanup** | Removes root clutter and fixes broken archive artifacts while preserving RE evidence | LOW | `git mv .archive/research/ research/.archive/`; remove committed XML tags `</content></invoke>` at `.archive/README.md:176-177`; merge "Do not retry" negative results + command-name history into `research/.archive/README.md`; delete `.archive/specs/` and `.archive/tasks/` (git preserves history); remove local `.superpowers/`, `.playwright-mcp/`, `.DS_Store`, and stale `target/`/`.venv/` inside excluded dirs. **Strictly preserve** `research/dumps/` (~2.1 GB) and `research/captures/`. |
| **3. Canonical `AGENTS.md` + `.agents/` consolidation** | Fixes mechanical `Claude → Codex` corruption and 123 drifted references across the repo | MEDIUM | Clean `AGENTS.md` (fix `Codex Fable 5`, `.Codex/settings.json`, "fires inside Codex. Other agents (Codex, etc.)", and drifted `units --identify` witness note); make `.agents/skills/` canonical (fix `.Codex/skills/` paths in `cleanup/SKILL.md`); replace `CLAUDE.md` (and add `GEMINI.md`) with thin wrappers/symlinks; update tracked references in `justfile`, `.github/workflows/ci.yml`, `ARCHITECTURE.md`, `ram-budget.sh`, and `crates/` comments. Keep `.claude/settings.json` auto-format hook working if Claude Code is used. |
| **4. Git hygiene: prune worktrees, stale branches & triage stashes** | Cleans 64 local branches (42 `worktree-agent-*`), 3 prunable worktrees, and 2 old stashes | LOW | Run `git worktree prune`; delete merged local branches and stale `worktree-agent-*` refs while explicitly preserving active unmerged feature branches (`feat/rod-shifted-poc`, `fix/vcds-file-ladder`) or documenting their status in `.planning/BACKLOG.md`; inspect `stash@{0}` (`85dd13d`) and `stash@{1}` (`86353af`) and drop or archive if obsolete. |
| **5. Safety fix: unify laptop `road_speed_kmh` with `guard::road_speed` (J2)** | Closes real vehicle-safety bug where a multi-byte `0xF40D` reply (e.g., `00 0A` = 25.6 km/h) decodes as `Some(0)` ("stationary") | LOW | Update `crates/cli/vag-cli-diag/src/safety.rs:32-34` to delegate to `vag_uds_client::guard::road_speed` (strict `data.len() == 1` check) and add regression unit tests for 0-byte, 2-byte (`&[0x00, 0x0A]`), and 1-byte payloads. |
| **6. Safety fix: move `units --identify` Mode-09 DIDs (`F802`/`F804`/`F80A`) under `scan::Guard` + fix J3 `--while-driving` hint** | Closes unguarded post-sweep UDS reads and unsafe `--while-driving` suggestion when road speed is `Unknown` | LOW | In `crates/cli/vag-cli-diag/src/car.rs:675-680`, route `VEHICLE_INFO` reads (`F802`, `F804`, `F80A`) through the active `anomaly::Monitor` / `scan::Guard` (halting on silence/anomaly); in `car.rs:590-600`, stop suggesting `--while-driving` when `NotStationary::Unknown` (or evaluate removing `--while-driving` to match `sensors --unit` and `adaptations`). Update `AGENTS.md` safety section to reflect that `F187` witness + Mode-09 guard are now closed. |
| **7. CI & workspace manifest hygiene (`roles-sweep` + `just research-check`)** | Prevents path-dependent research crates from silently rotting when workspace APIs evolve | LOW | Add `"research/measure/roles-sweep"` to root `Cargo.toml:71-76` `exclude`; add a `just research-check` recipe running `cargo check` in `research/measure/roles-sweep` and `research/odis-dtc/dump` (per `AGENTS.md`: recipe first, CI step second if included); run full `just check` (including `just fw-ram`) to verify green baseline. |
| **8. Welcoming, scannable `README.md` overhaul (owner voice preserved)** | Current `README.md` (478 lines) has zero visuals, a 34-bullet dense dash wall (lines 53–86), stale Roadmap (2026-10-22), and dead `todo/README.md` link | MEDIUM | Restructure with clear visual hierarchy while honoring owner's **"short, plain, unambiguous"** rule: (1) crisp title + safety/status notice + badges (CI, Rust 2024, Read-Only), (2) **Hero VHS terminal demo GIF** above the fold, (3) 60-second **Quickstart** (Install → Try right now on virtual car OR connect adapter + `vagcan setup`), (4) compact **Features** tables (CLI + Dash highlights, moving 34-bullet edge-case trivia to `docs/dash/`), (5) **Dash Hardware Gallery** (rendered OLED `dashsim --preview` PNGs + clean slots for physical photos), (6) **Current Roadmap** (updated date, synced with GSD, no `todo/` links), (7) Install / Setup / Reading / Dash summary + links to `docs/`. |
| **9. Reproducible Charm VHS `.tape` terminal demos on `vag-uds-sim`** | Shows real tool output (`info`, `units`, `faults`, `watch`, `measure`) immediately without waiting for car access | MEDIUM | Author versioned `.tape` scripts under `docs/demos/` (using `tests/e2e/demo/car.toml` or a richer synthetic `docs/demos/car.toml` with realistic `series` waveforms for `watch`/`measure`, zero real-car hardcoded tables), render crisp GIFs (`assets/demos/*.gif` or `docs/assets/demos/*.gif`), and document exact swap-in steps to re-record with real-car captures or a live `--device`. |
| **10. Developer setup guide (`docs/development.md`) with external GSD setup** | Gives contributors and AI agents one authoritative onboarding page without vendoring GSD | LOW | Cover prerequisites (Rust 2024, `just`, `wasm32-unknown-unknown`, `riscv32imc-unknown-none-elf`, `espflash`), running `just check` / `just e2e` / `just fw-ram`, `vagcan dev sim`, working with `AGENTS.md` + `.agents/`, and installing `@opengsd/gsd-core` externally (`npx -y @opengsd/gsd-core@latest` for Claude/Gemini/Codex) — explicitly stating why GSD is not vendored. |
| **11. Dedicated hardware build doc (`docs/dash/hardware.md`)** | Keeps `README.md` welcoming while preserving every pinout, BOM, and wiring detail | LOW | Consolidate supported adapters (CANable V2.0 Pro, ESP32-C3 SuperMini + SN65HVD230), 120 Ω jumper removal, OBD-II pinout, SSD1322 Ver 2.1 `R6→R5` 4SPI mod + GPIO8/20/21 wiring, rev v0.4 BLE hang caveat (`--no-default-features`), and enclosure/CAD notes. |
| **12. Hardware & UI media capture checklist (`docs/media-checklist.md`)** | Turns "need real photos/videos later" into an actionable, concrete shot list with exact specs | LOW | Enumerate exact shots needed: (a) Hero in-car OLED in enclosure/vent (day + night), (b) Desk bench setup (ESP32-C3 + SSD1322 + CANable + OBD plug), (c) Short 5–10 s OLED videos (cruise-stalk paging, alarm blinking takeover, 0–100 stopwatch run), (d) Browser screenshot of `vagcan dev dash edit`, (e) HTML chart screenshot of `vagcan measure view`, plus target resolution, filename convention, and README slot mapping. |

---

### Differentiators (High-Leverage Polish That Sets `vagcan` Apart)

Not strictly blocking cleanup, but dramatically improves contributor DX, first-impression delight, and safety reliability at low implementation cost.

| Feature | Value Proposition | Complexity | Notes |
|---|---|---|---|
| **1. Zero-hardware "Try it in 30 seconds" Quickstart via `vagcan dev sim`** | Most open-source automotive tools cannot be tried without a car and a $30–$300 cable; `vagcan` ALREADY ships a virtual car (`vag-uds-sim`)! | LOW | Add a 4-line copy-paste snippet in `README.md` launching `vagcan dev sim tests/e2e/demo/car.toml` and running `vagcan faults` / `vagcan watch` against it. Instant proof of value for curious Rust devs and VAG owners alike. |
| **2. Pixel-accurate OLED previews in `README.md` via `dashsim --preview`** | `research/dash/host/src/bin/dashsim.rs` ALREADY renders 4×-scaled framed PNGs (`preview-*.png`) straight from `vag-dash-render` with zero hardware! | LOW | Export 3–4 curated preview PNGs (Values page w/ status strip + fault badge, Chart page w/ setpoint deviation, Alarm blinking cell, 0–100 Stopwatch) into `docs/assets/oled/` labeled clearly as renderer previews, giving `README.md` authentic hardware visuals immediately while real photos are pending. |
| **3. `just demos` recipe + real-car swap-in workflow** | Keeps terminal GIFs deterministic and one command away from regeneration whenever CLI output changes | LOW | Add a `just demos` recipe (checking `vhs` is installed, building release `vagcan`, spawning `vagcan dev sim`, and running `vhs docs/demos/*.tape`). Support `VAGCAN_DEMO_CAR=<path>` or `VAGCAN_DEVICE=<port>` override so the owner can swap simulated profiles for a real car or `--from` recorded capture with zero tape rewrites. |
| **4. Visual system architecture diagram in `README.md` / `ARCHITECTURE.md`** | Explains the two-transport (`CANable` / `ESP32-C3` USB & BLE) + two-independent-sources (`ODIS` / `VCDS` → SQLite) architecture in 3 seconds | LOW | Clean GitHub-rendered Mermaid diagram (or crisp box-drawing diagram matching `vagcan` aesthetic) showing: Vehicle OBD-II → `[CANable slcan | ESP32-C3 Dash (USB/BLE)]` → `vagcan` CLI ← `[ODIS Project | VCDS Install]` (strictly one source per run, read-only `0x10/0x19/0x22/0x3E`). |
| **5. Concurrent `vagcan setup` staging-file PID check (`datadir.rs`)** | Low-cost fix from `CONCERNS.md` & `todo/label-lookup/04` #9 preventing two simultaneous `setup` runs from deleting each other's `.copying` temp files | LOW | In `crates/cli/vag-cli-core/src/datadir.rs:408-439`, parse `<pid>` from `.<name>.<pid>.copying` and skip deletion when the process is still alive. |
| **6. Fail-loud WASM check in `just build` / `just install`** | Prevents silent broken `vagcan dev dash edit` binaries when `wasm32-unknown-unknown` is missing (`CONCERNS.md`) | LOW | Set `VAGCAN_DASH_WASM_REQUIRED=1` in `just install` (or print a clear actionable `rustup target add wasm32-unknown-unknown` error) so local installs match CI's `just test`. |
| **7. Safety prompt at end of `research/dash/bench.sh`** | Reinforces the mandatory safety rule against plugging a `cantx`-flashed board into a car (`CONCERNS.md`) | LOW | End `bench.sh` with an interactive "Reflash `dash` now? [y/N]" prompt (or non-interactive loud banner) so a transmitting bench image is never accidentally left on the ESP32-C3. |
| **8. Browser screenshot of `vagcan dev dash edit` (offline synthetic car)** | Showcases the embedded WebAssembly layout editor visually without needing a car | LOW | Can be captured offline against a synthetic `VAGCAN_HOME` fixture (or included in `docs/media-checklist.md` if Playwright/manual capture is preferred). |

---

### Anti-Features (Commonly Requested, Deliberately NOT Built)

Explicit boundaries that prevent safety regressions, scope creep, and stylistic drift.

| Anti-Feature | Why Requested / Tempting | Why Problematic | Alternative |
|---|---|---|---|
| **Any UDS write services (`0x2E`, `0x14`, `0x34`, `0x36`, `0x37`)** | Users ask for fault clearing, coding, or adaptation writes | Violates permanent core safety invariant; read-only bounds vehicle risk | Strictly maintain `0x10`, `0x19`, `0x22`, `0x3E` allowlist; state read-only design upfront in `README.md` |
| **Vendoring `@opengsd/gsd-core` inside `.agents/`** | Seems convenient for zero-step agent bootstrap | Bloats repo with 100+ upstream framework files, drifts immediately, creates review noise | Document external `npx -y @opengsd/gsd-core@latest` install in `docs/development.md` |
| **Deleting `research/dumps/` (~2.1 GB) or `research/captures/`** | Tempting during disk-space / clutter cleanup | Destroys irreplaceable VCDS memory dumps, pcapng traces, and vehicle CSV captures | Clean only `.superpowers/`, `.playwright-mcp/`, `.DS_Store`, `.venv/`, and excluded `target/` dirs |
| **Hardcoding real-car DIDs, scalings, or part numbers in demo fixtures or Rust** | Tempting to make VHS demos look like an Octavia III | Violates mandatory "No car-specific data in code" rule and risks redistributing Ross-Tech/VW data | Build VHS demos exclusively on synthetic `SIM*` profiles (like `tests/e2e/demo/car.toml`) with a clean swap-in path for local real-car captures |
| **Marketing-fluff README / emoji-overload / resurrecting `USAGE.md`** | Generic GitHub templates push hype copy, 15 badges, and sprawling prose | Violates owner's explicit 2026-09-14 style rule ("short, plain, unambiguous; no lecturing, no hedging") and 2026-09-13 `USAGE.md` deletion | Keep `README.md` punchy, visual, factual, and scannable; put reference details in `docs/` |
| **Auto-committing rendered VHS GIFs in GitHub Actions on every push** | Commonly shown in VHS blog posts | Bloats git object store with binary GIF diffs on minor text tweaks and adds CI flakiness (`ttyd`/`ffmpeg` version drift) | Provide an explicit local `just demos` recipe run deliberately when CLI output changes |
| **Mixing ODIS and VCDS data in demos or docs** | Tempting to show "best of both" in one command | Directly violates mandatory "ODIS and VCDS are independent sources — one source per run, never mixed" invariant | Show `--source odis` and `--source vcds` as distinct, self-contained modes |
| **Bundling major protocol/firmware rewrites into this milestone** | `CONCERNS.md` lists tempting big refactors (29-bit CAN addressing across 8 crates, `esp-hal 1.x`/`esp-radio`, TWAI `ListenOnly` boot probe, `vag-dash-fw` monolith split, `need_rows!` 22-test rewrite, `dash/21` flash ring, `dash/23` watts, `project::covering()`, `ble_task` panic handling) | Massive blast radius requiring hardware bench/car cycles and RAM-budget re-baselining; stalls cleanup & docs milestone indefinitely | Capture every single one with clear rationale in `.planning/BACKLOG.md` as dedicated future milestones/phases |
| **Blindly deleting orphan `pub` symbols or using `--all-targets` for dead-code checks** | `orphans.py` / `CONCERNS.md` lists `rod::recover_classic_key`, `read_data_by_identifiers`, `Monitor::silent_span` | `--all-targets` produces ~140 false positives from test harnesses; `recover_classic_key` is an explicit owner decision in `todo/label-lookup/04` #12 | Keep `just dead-code` strictly on `--workspace`; record orphan symbol decisions in `.planning/BACKLOG.md` for owner call |
| **Maintaining dual full copies of `CLAUDE.md` + `AGENTS.md` and `.claude/skills/` + `.agents/skills/`** | Seems easier than updating 123 references | Guarantees immediate drift (already happened with `.Codex` corruption and witness drift) | Make `AGENTS.md` + `.agents/` canonical and use thin wrappers/symlinks for `CLAUDE.md` and `GEMINI.md` |

---

## Feature Dependencies

```
[1. Lossless todo/ → GSD migration]
    ├──blocks──> [Delete todo/]
    ├──blocks──> [2. Eliminate root .archive/ & clean research/]  (needs negative results + decisions captured first)
    └──blocks──> [8. README.md overhaul]                          (Roadmap sync + removing dead todo/ links)

[3. Canonical AGENTS.md + .agents/ consolidation]
    ├──requires──> [6. Safety fix: F802/F804/F80A guard & witness docs]  (so AGENTS.md safety section states final truth)
    └──blocks──>   [10. docs/development.md with GSD setup]              (must point to canonical AGENTS.md + .agents/)

[5. Safety fix: safety::road_speed_kmh (J2)]
    └──paired with──> [6. Safety fix: Mode-09 under scan::Guard + J3]
                          └──validated by──> [7. CI hygiene + full `just check`]

[11. docs/dash/hardware.md] ──enables──> [8. README.md overhaul]   (offloads pinout/wiring bulk so README stays crisp)

[9. Charm VHS .tape demos on vag-uds-sim]
    ├──enhances──> [8. README.md overhaul]       (provides hero GIF + command demos)
    └──requires──> [7. `just check` / `just e2e` green]  (ensures CLI output matches golden trycmd shapes before recording)

[D2. dashsim --preview OLED PNGs] ──enhances──> [8. README.md overhaul]  (immediate authentic OLED visuals)
[12. docs/media-checklist.md]     ──enhances──> [8. README.md overhaul]  (defines real-photo/video upgrade path)

[4. Git worktree/branch/stash cleanup]  (independent — safe early or at milestone close; run before final verification)
```

### Dependency Notes

- **Migrate before delete (`todo/` & `.archive/`):** Every item in the 17-file audit table must land in `.planning/` or `research/.archive/` and be verified before `git rm -r todo/ .archive/specs/ .archive/tasks/`.
- **Safety fixes before agent-doc and README finalization:** Fixing `safety.rs` (J2) and `car.rs` (`F802`/`F804`/`F80A` + J3) changes the exact safety caveats currently documented in `AGENTS.md:130-133` and `CLAUDE.md:130-133`; doing code fixes first avoids rewriting docs twice.
- **CLI stability before VHS recording:** Author and render `.tape` demos *after* any CLI help/error/output tweaks from the safety fixes so the GIFs match the final `just e2e` golden output verbatim.
- **Destination docs before `README.md` rewrite:** Create `docs/development.md`, `docs/dash/hardware.md`, `docs/media-checklist.md`, and `docs/demos/` first so every link in the overhauled `README.md` resolves cleanly on commit.

---

## MVP Definition

### Launch With (This Milestone — Must Ship)

Minimum complete set that satisfies every Active Requirement in `.planning/PROJECT.md`:

- [ ] **Repo & archive cleanup:** `.archive/research/` → `research/.archive/`, XML tags fixed, `.archive/specs/` & `.archive/tasks/` deleted, local clutter (`.superpowers/`, `.playwright-mcp/`, `.DS_Store`, stale `target/`/`.venv/`) removed, `research/dumps/` & `research/captures/` untouched.
- [ ] **Complete 17-file `todo/` → GSD migration:** `.planning/DECISIONS.md`, `.planning/HARDWARE-CHECKPOINTS.md`, `.planning/BACKLOG.md`, and `research/.archive/` capture 100% of open items, owner decisions, car checks, parked features, and negative results; `todo/` deleted.
- [ ] **Canonical `AGENTS.md` + `.agents/` + Git hygiene:** All `.Codex` artifacts fixed, `CLAUDE.md`/`GEMINI.md` thin wrappers/symlinks, tracked repo references updated, 3 prunable worktrees + merged/`worktree-agent-*` branches pruned, 2 stashes triaged.
- [ ] **Critical safety & CI fixes:** `safety::road_speed_kmh` delegates to `vag_uds_client::guard::road_speed` (J2); `units --identify` Mode-09 DIDs (`F802`/`F804`/`F80A`) guarded by `scan::Guard`; J3 `--while-driving` hint fixed on `Unknown`; `research/measure/roles-sweep` added to `Cargo.toml` `exclude` + `just research-check`; full `just check` green.
- [ ] **Welcoming `README.md` + `docs/` suite + VHS demos:** Overhauled `README.md` (with updated Roadmap, Hero VHS GIF, zero-hardware Quickstart via `vagcan dev sim`, crisp Features, OLED previews via `dashsim --preview`, hardware gallery slots), `docs/development.md` (including external GSD setup), `docs/dash/hardware.md`, `docs/media-checklist.md`, and reproducible `docs/demos/*.tape` + rendered GIFs (`info`, `units`, `faults`, `watch`, `measure`) + `just demos` recipe.

### Add Immediately After (Next Polish Pass / Quick Wins)

High-value low-risk items if time permits in this milestone or immediately after:

- [ ] Concurrent `vagcan setup` staging-file live-PID check (`datadir.rs:408-439`) — trigger: trivial 20-line bugfix with unit test.
- [ ] `VAGCAN_DASH_WASM_REQUIRED=1` guard on `just install` — trigger: prevents broken local `dev dash edit` builds.
- [ ] `bench.sh` exit prompt to reflash `dash`/`slcan` — trigger: physical bench safety reinforcement.
- [ ] Real-world hardware photos, OLED videos, and `dev dash edit` screenshot swapped into `README.md` slots — trigger: owner executes `docs/media-checklist.md` with physical car/board.

### Future Milestones (Captured in `.planning/BACKLOG.md`, Explicitly Deferred)

- [ ] **Hardware Verification Milestone:** Execute `.planning/HARDWARE-CHECKPOINTS.md` on the reference Škoda (including ESC `713` silence investigation, `adaptations`, freeze frames, `dash/17` §4, `dash/19` items 4–6, `dash/20` fault count, `exch=` calibration).
- [ ] **Newer-Car & Protocol Milestone:** 29-bit CAN IDs + 4-digit VCDS unit numbers across ~8 crates, `04A3` gateway fallback, board TWAI `ListenOnly` CAN FD boot probe, ISO-TP 32-bit FF escape, `project::covering()` auto-selection.
- [ ] **Firmware & Dash v2 Milestone:** `esp-hal 1.x` / `esp-radio` / `trouble-host` upgrade, `ble_task` non-panicking error recovery, `dash/21` stopwatch runs ring in flash + `dashcfg runs`, `dash/23` derived channels & strip watts, `dash/22` screen orientation (`turned`), `vag-dash-fw` monolith split + firmware unit tests.
- [ ] **Diagnostics & Test Quality Milestone:** Resolve owner-decision bugs (`measure/01` pedal at rest, `measure/02` cross-check tracks, `label-lookup/04` VCDS follow-ups + `rod-keys.json` content hash), replace 22 `need_rows!` machine-dependent tests with synthetic fixtures, track `Cargo.lock`, untangle `vag-dash-fw` build-dependency on `btleplug`.

---

## Feature Prioritization Matrix

| Feature | User / Maintainer Value | Implementation Cost | Priority |
|---|---|---|---|
| Safety fixes: `safety.rs` (J2) + `F802`/`F804`/`F80A` guard + J3 hint | HIGH (vehicle safety) | LOW | **P1** |
| Lossless 17-file `todo/` → GSD migration + `todo/` deletion | HIGH (single source of truth) | MEDIUM | **P1** |
| Canonical `AGENTS.md` + `.agents/` + fix `.Codex` / 123 refs | HIGH (stops agent/CI drift) | MEDIUM | **P1** |
| Eliminate root `.archive/` + clean local clutter (preserve dumps/captures) | HIGH (clean repo root) | LOW | **P1** |
| `Cargo.toml` `roles-sweep` exclude + `just research-check` + green `just check` | HIGH (prevents crate rot) | LOW | **P1** |
| Git worktree / branch / stash cleanup | MEDIUM | LOW | **P1** |
| Welcoming `README.md` overhaul + `docs/dash/hardware.md` + `docs/development.md` (with GSD) | HIGH (contributor & user onboarding) | MEDIUM | **P1** |
| Charm VHS `.tape` terminal demos on `vag-uds-sim` (`info`, `units`, `faults`, `watch`, `measure`) + `just demos` | HIGH (instant visual proof) | MEDIUM | **P1** |
| `docs/media-checklist.md` (hardware photo/video/UI capture shot list + real-car swap guide) | HIGH (actionable next step) | LOW | **P1** |
| Zero-hardware "Try in 30s" Quickstart (`vagcan dev sim`) in `README.md` | HIGH (adoption differentiator) | LOW | **P2** |
| Curated `dashsim --preview` OLED PNGs embedded in `README.md` | HIGH (immediate OLED visuals) | LOW | **P2** |
| Visual Mermaid/ASCII architecture diagram in `README.md` | MEDIUM | LOW | **P2** |
| Concurrent `setup` PID check (`datadir.rs`), `just install` WASM check, `bench.sh` reflash prompt | MEDIUM | LOW | **P2** |
| Real-car hardware photos, OLED videos, and real-car VHS re-recordings | HIGH (final polish) | MEDIUM (needs car) | **P3** (post-milestone) |

**Priority key:**
- **P1:** Must have for this milestone to succeed
- **P2:** High-leverage polish; include if cleanly within phase scope
- **P3:** Post-milestone once hardware/car access is scheduled

---

## Reference Pattern Analysis (Open-Source Rust CLI + Hardware Repos)

| Feature | Typical Open-Source Rust CLI (e.g., Charm VHS ecosystem) | Typical Open-Source ESP32 Hardware Repo | `vagcan` Approach (Tailored to Project Rules) |
|---|---|---|---|
| **Above-the-fold proof** | Hero animated GIF via Charm VHS `.tape` (1000–1200 px wide, `Hide`/`Show` setup, 2–3 s read pauses, consistent dark theme) | Photo gallery table (3D render, assembled board, live display) | **Both:** Hero VHS GIF of `vagcan` CLI on `vag-uds-sim` at top + OLED `dashsim --preview` gallery (with real-photo upgrade slots) in Dash section |
| **Quickstart friction** | `cargo install` + run on sample input in <60 s | Clone + flash board + serial monitor | Dual-track Quickstart: **(A) 30-second virtual car** (`vagcan dev sim`) with zero hardware, **(B) Real car** (CANable + `vagcan setup` + `vagcan faults`/`watch`) |
| **Writing style** | Often marketing-heavy, emoji headers, badge walls | Often fragmented across Wiki / PDFs / forum posts | Owner's strict **"short, plain, unambiguous"** standard: factual tables, fenced commands, zero fluff, clean split between `README.md` (entry) and `docs/` (reference) |
| **Demo maintenance** | Often automated via GitHub Actions auto-commit (causes git bloat) | Static stale photos | Local deterministic `just demos` recipe from `.tape` files + swap-in path for real-car captures |
| **Safety disclosures** | Rarely applicable | Brief electrical warnings | Prominent top-level read-only boundary (`0x10/0x19/0x22/0x3E`), stationary-only sweeps, 120 Ω terminator removal, and `--features bench` warning |

---

## Sources

- **Direct repository audit (Confidence: HIGH):**
  - `.planning/PROJECT.md`, `.planning/codebase/CONCERNS.md`
  - All 17 files under `todo/` (`todo/README.md`, `todo/dash/{README,04,06,13,14,15,17,18,19,20,21,22,23}*.md`, `todo/label-lookup/04-vcds-follow-ups.md`, `todo/measure/{01,02}*.md`)
  - All 3 files under `docs/` (`docs/dash/dash-toml.md`, `docs/odis-project-mapping.md`, `docs/virtual-car.md`)
  - `README.md`, `ARCHITECTURE.md`, `.archive/README.md`, `AGENTS.md`, `CLAUDE.md`, `justfile`, `Cargo.toml`
  - Live safety & preview code: `crates/cli/vag-cli-diag/src/safety.rs`, `crates/cli/vag-cli-diag/src/car.rs`, `research/dash/host/src/bin/dashsim.rs`, `tests/e2e/demo/car.toml`
- **External ecosystem patterns (Confidence: MEDIUM — websearch, cross-checked):**
  - Charm VHS `.tape` authoring best practices (`Hide`/`Show` setup blocks, `TypingSpeed`, generous `Sleep` pacing, release-binary recording, width/color discipline, lightweight GIF dimensions)
  - Open-source ESP32 hardware README visual hierarchy patterns (above-the-fold summary, gallery table, architecture block diagram, quickstart, dedicated hardware/BOM/pinout docs)

---
*Feature research for: `vagcan` repository cleanup, `todo/` → GSD migration, safety/CI hardening, and welcoming README/docs overhaul*
*Researched: 2026-12-04*
