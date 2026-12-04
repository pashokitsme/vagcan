# Project Backlog

**Migrated:** 2026-12-04
**Provenance:** Extracted from all 17 retired `todo/` files and `.planning/codebase/CONCERNS.md`. Items already scheduled in the active v0.4 milestone are explicitly cross-referenced at the bottom so nothing appears dropped.

---

## Unstarted Features

### `dash/21` — Stopwatch Runs Persisted in Flash & Read Back Over BLE (`FW-02`)
- **Status:** Recorded `2026-09-27`, awaiting owner decisions on 3 open questions.
- **Problem:** `config.last_run` sits in flash with no host reader (`dashcfg runs`), leaving the stopwatch early (or cruise-on close found in PR #12 review 3) loses a finished run in RAM unless BLE `save` is sent, and the no-BLE build has no `save`.
- **Open owner questions (set aside `2026-09-27`):**
  1. **Count:** Keep only the last run, or a 16-run ring in its own flash sector (zero RAM cost, survives settings `erase`; tagged with boot counter + uptime since the board has no RTC).
  2. **When LIMIT (or cruise-on close) writes:** Immediately on press (explicit act, risks tens of ms sector-erase stall while driving), or mark pending and keep speed polled in background until next standstill (power-off before standstill loses run).
  3. **Reading & clearing:** Add `dashcfg runs` over BLE; decide whether to add USB settings commands for the no-BLE build and a board-local clear-history command (not UDS).
- **Related follow-up (`dash/21` schema 3, `2026-10-19`):** Host comparison of board `plan_id` (reported in HelloReply and `state`) against the on-disk plan for that VIN (currently `vagcan devices` has no VIN and `Bus` learns VIN later).
- **Constraints to keep:** History stays in flash and reads on demand (report static RAM delta via `just fw-ram`); preserve schema 3 store rules (keep generation/slot of a newer image's record; automatic write never overwrites an unreadable record); reading is a board-local link command, never UDS.

### `dash/23` — Derived Electrical Consumption in Watts in the Status Strip (`FW-02`)
- **Status:** Recorded `2026-10-19`, blocked on car current verification (`710:2A09,2A1C,122A` in `.planning/HARDWARE-CHECKPOINTS.md`).
- **Scope:** Show net power in the status strip right after voltage (`14.2V  480W`, two-glyph gap; `--W` whenever any input misses, never zero): `U × (I_alternator − I_battery)` running, `−U × I_battery` engine off (or `122A` directly if it already reports net consumption). Per-page toggle like `volts`; hidden on any page showing consumption as a cell.
- **Requires:** Derived-channel support (product/difference of 2–3 channels) in `dash.toml`, plan generator, and firmware (no hardcoded DIDs — owner names channels in `dash.toml`).

### `dash/22` — OLED Orientation, Grey Levels & Burn-In Shift (`FW-02`)
- **Screen orientation (`turned`):** `start(.., turned)` is currently hardcoded `false` in `dash`; make configurable in `dash.toml` if housing orientation varies.
- **Grey levels:** Renderer is 1-bit per pixel; dimmer labels under bright numbers is an open renderer enhancement.
- **Burn-in shift (set aside by owner `2026-09-30`):** Not needed soon; recorded design for future use shifts row output in `Oled::show` (not renderer) by 1 px/min around a 3×3 offset grid with a random boot start, drawing 254×62 (layout compatibility unchecked).

### `dash/13` & `dash/14` §6 — Derived Channel Candidates & Run Chart Page
- Per-car channel selection lives in `~/.vagcan/dash/<VIN>/dash.toml` (see `docs/dash/dash-toml.md`).
- Unbuilt derived candidates from `dash/13`: **D1** gauge boost (`202A − 1.0` or ambient `F433`), **D3** gear ratio / clutch slip (`380A / 380B` with `3816`), **D5** instantaneous `l/100 km` (`204C` with speed).
- Unbuilt stopwatch run chart page (`dash/14` §6): speed projected on time (seconds since launch).

---

## Owner-Decision Bugs & Follow-ups (`DIAG-01`)

### `measure/01` — Pedal at Rest Reads 15.69%, Blocking Coastdown
- **Found:** `2026-09-28` (`crates/cli/vag-cli-measure/src/coastdown.rs`, `setup.rs`).
- **Issue:** Engine `IDE00086` (`F449`, J1979 PID 49 absolute pedal position D — the only `IDE00086` in 381/385 ODIS engine variants) reads `0x28` (15.69%) with foot off the pedal on the reference car, while coastdown requires `pedal_pct <= 1.0`. Reference car only passes because gearbox `3804` has a drive-proven row (`0CW300041G.json`).
- **Owner options:**
  1. Prefer relative pedal `IDE04005` (`F45A`, J1979 PID 5A, 35 ODIS variants — absent on reference engine).
  2. Judge "foot off" relative to the pedal's own resting reading (like kickdown's max minus one raw step in `report.rs`).
  3. Both: prefer relative where supported, fall back to rest-relative baseline otherwise.

### `measure/02` — All Units' Cross-Check Speeds Interleaved Into One Series
- **Found:** `2026-09-28` (`crates/cli/vag-cli-measure/src/lib.rs`, `session.rs`).
- **Issue:** `sample_set` guards against mixing units via `cross_check_taken`, but the live loop calls `sample_set` once per arriving sample, so `cross_check_taken` never triggers. Six units (`70E`, `767`, `712`, `714`, `7E0`, `746`) interleave whole and fractional km/h samples into one `cross-check speed` track.
- **Owner options:**
  1. One track per unit named by request ID (changes session file series names, `measure view`, and report).
  2. Poll only the first unit by resolution order and skip the rest (saves bus time).

### `label-lookup/04` — VCDS Registry & Units Follow-ups
*(Note: item #4 completed in PR #39; item #8 eliminated by PR #56 one-source-per-run; item #11 cluster `22D2` 9-bit vs 16-bit is tracked in `.planning/HARDWARE-CHECKPOINTS.md`.)*

- **#1 (owner decision):** Gateway `0x710` four identification reads (`F187`/`F197`/`F19E`/`F1A2`) run on every `watch`, `measure`, and `units --identify` (needed to read gateway channels). Decide whether to keep or drop from `units::to_identify`.
- **#2 (owner decision):** Plain `[MWB]` list first row is dropped because a nonzero `product` can spoil the last three digits. A two-glyph verification check recovers 29/29 such rows in VCDS 26.3 and cuts wrong-row rate from ~1/1,300 to ~1/5,000 (not zero).
- **#3 (owner decision / Phase 4 note):** `units --identify` already wires `0xF187` as its witness in `car.rs` (doc drift fixed in Phase 4 `SAFE-02`), but `AsyncUdsClient::read_data_by_identifiers` (`uds_async.rs:85`) and `anomaly::Monitor::silent_span` (`anomaly.rs:294`) have no non-test callers. Decide whether to wire or delete them.
- **#5 (owner decision):** Russian-only VCDS installation taking measurement names and units from an English installation on the same machine (`TTText-RUS.rod` is shifted, so channels lack names and ODX IDs for `dash.toml`). Since PR #50 moved to a single `~/.vagcan/vcds/` store, this requires deciding how a second English installation lives beside it and verifying text/unit IDs agree across builds.
- **#6 (open, no car):** Cache `rod-keys.json` by section content hash instead of filename so switching VCDS builds never tries a mismatched cached key.
- **#7 (open, no car):** Isolate `~/.vagcan/rod/` shared pool across VCDS builds of the same language (currently freshness-gated per file; fault chain reads the pool directly).
- **#9 *(Scheduled in Phase 4 `SAFE-04`)*:** `datadir::remove_stale_copies` PID liveness check so concurrent `vagcan setup` processes do not delete each other's `.<name>.<pid>.copying` staging files.
- **#10 (open, no car):** Add a `dev vcds` command printing one unit's registry rows; add `[INC]` chain support for the fault chain (`UnitLookup::NoSection`) and `GV_` engine-list assembly (`research/new-cars/labels.md`).
- **#12 (owner decision):** `rod::recover_classic_key` (`crates/data/vag-data-labels/src/rod/mod.rs:802`) has no non-test caller since PR #40 replaced classic key search with closed-form filename keys (`research/tools/orphans.py`). Decide whether to delete with its test or keep as a fallback for renamed files.

### Pre-Existing Test Failure *(Scheduled in Phase 4)*
- `crates/cli/vag-cli-diag/tests/levels.rs:527` — regression introduced in `e5715b14` (logged in Phase 2 `deferred-items.md`; scheduled to be fixed in Phase 4).

---

## Parked Items (Designed, Not Implementing Now)

- **Automatic ODIS project selection (`project::covering()`, `PROTO-03`):** Parked by owner `2026-09-21` until a second ODIS project `.vi` pool is available. `crates/cli/vag-cli-core/src/project.rs:375-377` returns `None`; the surrounding resolution order is already built and tested.
- **BLE stack out of firmware build (`2026-09-14`, `FW-03`):** `vag-dash-fw/build.rs` pulls `vag-cli-core`, which unconditionally drags `vag-dash-ble` (`btleplug` / BlueZ / D-Bus), `tokio`, `ratatui`, and `rusqlite` into firmware builds. Gate `vag-dash-ble` (and TUI deps) behind default `ble` feature in `vag-cli-core`, and depend on `default-features = false` in `vag-dash-fw` so CI's firmware job drops `libdbus-1-dev` and `libudev-dev`.
- **Cross-platform `no_std` core + `vag-runtime-*` refactor:** Spec and M1 plan retired with `docs/superpowers/` in `2e4721b`; below-the-seam architectural refactor not currently prioritized.
- **Per-car cache of learned unit-number ↔ CAN-ID pairings:** `~/.vagcan/cars/<VIN>/units.json` records each identified unit's request ID and identity, not the unit-number ↔ CAN-ID mapping learned at runtime. Unverified ODIS clue (`2026-10-22`): `DOP_TEXTTABLELogicLinkNamesNodeAddre` assigns node addresses per logical link (dash = `0x14` → `0x700 + 0x14 = 0x714`); unused today.
- **Bounded open research — `TTTEXT2.ROD`:** ~21 h bounded sweep across 60 legal anchors (`research/.archive/labels/tttext2.md` §4.2, §12). Re-checked `2026-10-21` under PR #40: `[CMP]` opens by filename (8-digit number, exempt from shifted-IV mask), `[TXT]` is masked with no crib; 2 of 60 anchors run (both misses), 58 unstarted.
- **Laptop `faults` shared-ID skipping (`dash/20`, `2026-09-26`):** The board skips listed IDs sharing a CAN ID with an already-walked unit (`Why::SharedId`, e.g., `776`/`777` whose answer IDs are `7E0`/`7E1`), while laptop `vagcan faults` still sends `19 02 FF` to them. Separate future decision.
- **Planner backoff on NRC `21` (`dash/20` check 6):** A unit refusing every read with NRC `21` currently draws ~49 req/s; revisit after observing real VAG behavior during `78` on the car.

---

## Deferred Technical Debt & Initiatives (from `.planning/codebase/CONCERNS.md`)

### Newer-Car Protocol & Addressing (`PROTO-01`, `PROTO-02`)
- **29-bit CAN IDs and 4-digit VCDS unit numbers:** Lift hardcoded 11-bit `u16` CAN IDs (`7E0..7E7 → +8`, `700..795 → +0x6A`) and `u8` unit numbers across ~8 crates (`vag-uds-client`, `vag-uds-transport` link v2, `vag-uds-can::filter`, `vag-dash-render::plan`, `vag-cli-core::bus`, `vag-dash-fw`) to support MQB 29-bit units (`0x17FC00xx`/`0x17FE00xx`) and 2020+ 4-digit units (`8105`–`813F`, `C002`).
- **Gateway `04A3` fallback:** `gateway.rs` defines `04A3` but never falls back when `2A26` fails; `vagcan units` fails outright instead of degrading gracefully like `faults`.
- **ESP32-C3 TWAI `ListenOnly` CAN FD boot probe:** Boot `dash` in `ListenOnly` and monitor bus-error interrupts before entering `TwaiMode::Normal` so plugging a classic-CAN board into a CAN FD bus (MEB / Golf 8 / Audi A3 8Y) never emits dominant error frames.
- **ISO-TP 32-bit First Frame escape:** Support >4,095 B responses in `vag-uds-can::isotp` (ISO 15765-2:2016) on the laptop (needed when `19 0A` exceeds 1,023 codes).

### Firmware & Dash v2 (`FW-01`, `FW-03`)
- **Stable embedded stack migration (`esp-hal 1.x` / `esp-radio`):** Migrate `vag-dash-fw` off `esp-hal = "=1.0.0-rc.0"`, `esp-wifi 0.15` (unmaintained, causes rev v0.4 BLE hang), `esp-storage 0.7`, and `trouble-host 0.2.4` to stable `esp-hal 1.x` + `esp-radio` + `esp-rtos` with `just fw-ram` and bench checks.
- **Graceful BLE error degradation:** Replace `panic!("[ble_task] error: {e:?}")` in `crates/dash/vag-dash-fw/src/bin/dash.rs:1071-1077` with logging + degrading BLE visibility to `Dark` (or restarting runner) so a BLE runner error never reboots the live dashboard.
- **Firmware unit tests & realistic RAM budget fixture:** Add unit tests covering `vag-dash-fw` glue (`store.rs`, `slcan.rs`, `health.rs`, `usb.rs`; currently 0 tests) and periodically verify `just fw-ram` with a realistic non-empty fixture plan (adds ~1.7 KB statics over CI's empty plan).
- **Split monolithic source files:** Break up 2,800–7,200-line files (`vag-cli-core/src/dash.rs`, `vag-data-db/src/lib.rs`, `vag-cli-diag/src/watch/mod.rs`, `vag-cli-measure/src/lib.rs`, `vag-dash-fw/src/bin/dash.rs`, `vag-cli-diag/src/setup/mod.rs`, `vag-data-labels/src/odis/mod.rs`, `vag-dash-render/src/render.rs`) and eliminate `#[allow(clippy::too_many_arguments)]` suppressions.
- **Adapter mode (`--slcan`) stuck on stopped/killed host on quiet bus:** `kill -STOP` or `kill -9` on a quiet bus (or laptop sleep stopping USB SOF) leaves the board in `SLCAN` mode until the next `Hello` or reconnect (`dash/17` §2 item 11, `dash/14` §7 item 4).
- **Partial fault count past `MAX_UNITS = 64`:** Count up to the RAM-bounded 64-unit cap and report a partial count instead of all-or-nothing `?`, and decode all 32 bytes of `2A26` via the addressing scheme.

### Diagnostics, Parser Hardening & Test Quality (`DIAG-02`)
- **Replace 22 `need_rows!()` machine-dependent tests:** Convert tests in `vag-cli-core/src/plan.rs` (3), `vag-cli-diag/src/watch/mod.rs` (15), and `vag-cli-measure/src/channels.rs` (4) from local `~/.vagcan/data/SK37X/measurements/` skips to synthetic in-repo fixtures so CI runs them.
- **Increase peripheral crate test density:** Expand unit tests in `vag-dash-wasm` (2), `vag-dash-ble` (4), `vag-uds-capture` (6), and `vag-dash-cfg` (10).
- **Surface `Family` silent variant fallback & slow `PROBE` retry:** Report when `extracted.rs` falls back to an alphabetically-first `Family` variant, and retry the 300 ms identification `PROBE` once for slow/sleeping sub-bus units.
- **DTC extended record `0x01` validation:** Strictly validate record `0x01` exact length/layout in `vag-uds-client::dtc` / `faults.rs` (or read layout from ODIS metadata).
- **Multi-converter ODIS parser test coverage:** Test the positional binary ODIS parser (`vag-data-labels/src/odis/`) against a second VW-MCD converter version (`SK38X` / `VW38X` / MEB) as soon as one is available.
- **Reproducible lockfiles & Git LFS hygiene:** Evaluate tracking `Cargo.lock` (workspace root, `vag-dash-fw`, `research/dash/host`) with `--locked` in CI, and removing `vendor/*.zip` LFS archives from the public remote in favor of `vagcan setup`.

---

## Scheduled in Active Milestone (v0.4 Phase 4 Reference)

The following items from `.planning/codebase/CONCERNS.md` and `todo/` are **already scheduled in Phase 4** (`SAFE-01`–`SAFE-04`) and are listed here for traceability only:

| Requirement | Item |
|---|---|
| `SAFE-01` | Laptop `safety::road_speed_kmh` reuses `vag_uds_client::guard::road_speed` (closes J2 multi-byte `F40D` gap, 0 B firmware static-RAM delta). |
| `SAFE-02` | `units --identify <unit>` routes Mode-09 DIDs (`F802`, `F804`, `F80A`) inside `scan::Guard`, restricts `--while-driving` hint to `NotStationary::Moving(_)` (J3), and fixes drifted witness docs in `scan.rs` and `AGENTS.md`. |
| `SAFE-03` | Exclude `research/measure/roles-sweep` in root `Cargo.toml` and wire `just research-check` (`roles-sweep` + `odis-dtc/dump`) into `just check`, `just fmt`, and `.github/workflows/ci.yml`. |
| `SAFE-04` | `datadir::remove_stale_copies` PID liveness check (`label-lookup/04` #9), `VAGCAN_DASH_WASM_REQUIRED=1` in `just install`, interactive reflash prompt at the end of `research/dash/bench.sh`, and fix pre-existing `levels.rs:527` test failure. |
