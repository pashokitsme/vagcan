---
last_mapped_commit: 05e10a9e914c1b3917c04610cf9898a1de1ec149
last_mapped_at: 2026-12-04
---
# Codebase Concerns

**Analysis Date:** 2026-12-04

## Tech Debt

**Monolithic Source Files:**
- Issue: Several core modules exceed 2,000–7,000 lines, concentrating parsing, resolution, state machines, rendering, and unit tests in single files.
- Files:
  - `crates/cli/vag-cli-core/src/dash.rs` (7,233 lines; ~3,802 production, ~3,431 test)
  - `crates/data/vag-data-db/src/lib.rs` (4,703 lines; ~687 production, ~4,016 test)
  - `crates/cli/vag-cli-diag/src/watch/mod.rs` (4,484 lines; ~2,712 production, ~1,772 test)
  - `crates/cli/vag-cli-measure/src/lib.rs` (3,967 lines; ~2,367 production, ~1,600 test)
  - `crates/dash/vag-dash-fw/src/bin/dash.rs` (3,811 lines; 100% production, 0 inline tests)
  - `crates/cli/vag-cli-diag/src/setup/mod.rs` (2,956 lines; ~2,009 production)
  - `crates/data/vag-data-labels/src/odis/mod.rs` (2,952 lines; ~1,695 production)
  - `crates/dash/vag-dash-render/src/render.rs` (2,819 lines; ~1,475 production)
- Impact: High cognitive load, slow incremental rebuilds, frequent merge conflicts when multiple worktrees touch the same crate, and `#[allow(clippy::too_many_arguments)]` suppressions in `crates/cli/vag-cli-core/src/dash.rs:3838`, `crates/cli/vag-cli-diag/src/faults.rs:817`, and `crates/dash/vag-dash-render/src/render.rs:1121,1162,1347`.
- Fix approach: Split by responsibility (e.g., `vag-dash-fw/src/bin/dash.rs` into `ble.rs`, `usb.rs`, `bus_loop.rs`, `ui_loop.rs`; `vag-cli-core/src/dash.rs` into `dash/input.rs`, `dash/resolve.rs`, `dash/codegen.rs`).

**Firmware Build Script Pulls Full Laptop Stack (`btleplug` / `tokio` / `ratatui` / `rusqlite`):**
- Issue: `crates/dash/vag-dash-fw/Cargo.toml:182` declares `[build-dependencies] vag-cli-core = { path = "../../cli/vag-cli-core" }`, which unconditionally drags `vag-dash-ble` (`btleplug` → BlueZ/D-Bus), `tokio`, `ratatui`, and `rusqlite` into host compilation for firmware builds.
- Files: `crates/dash/vag-dash-fw/Cargo.toml`, `crates/dash/vag-dash-fw/build.rs`, `.github/workflows/ci.yml:149-153`, `todo/README.md:342-346`
- Impact: CI's `firmware` job must install `libdbus-1-dev` and `libudev-dev` just to compile ESP32-C3 firmware, and clean firmware builds compile the entire laptop async/TUI/BLE dependency graph.
- Fix approach: Gate `vag-dash-ble` (and terminal/TUI deps) behind default features in `crates/cli/vag-cli-core/Cargo.toml`, and depend on `vag-cli-core` with `default-features = false` in `crates/dash/vag-dash-fw/Cargo.toml`.

**Non-Workspace Crates Outside CI and Workspace Manifest Gaps:**
- Issue: Several crates exist outside `[workspace].members`, and three of them are never built or checked by `just check` or `.github/workflows/ci.yml`. Additionally, `research/measure/roles-sweep` is omitted from root `Cargo.toml`'s `exclude` list (unlike `research/dash/host`, `research/dash/probes`, and `research/odis-dtc/dump`).
- Files: `Cargo.toml:71-76`, `research/measure/roles-sweep/Cargo.toml`, `research/odis-dtc/dump/Cargo.toml`, `research/dash/probes/Cargo.toml`, `research/tuning/frfscope/frfscope.py`, `justfile`, `.github/workflows/ci.yml`
- Impact: Path-dependent research crates (`roles-sweep` depends on `vag-cli-measure`, `vag-cli-core`, `vag-data-labels`; `odis-dtc-dump` depends on `vag-data-labels`) silently rot whenever workspace APIs change while all CI jobs stay green.
- Fix approach: Add `research/measure/roles-sweep` to `Cargo.toml`'s `exclude` list, and add an optional or periodic `just research-check` recipe that runs `cargo check` in `research/measure/roles-sweep` and `research/odis-dtc/dump`.

**Orphan Public Symbols Hidden from `just dead-code`:**
- Issue: `RUSTFLAGS="--force-warn dead_code" cargo check --workspace` cannot detect `pub` library items that only tests call. Multiple public functions have no non-test callers left.
- Files:
  - `crates/data/vag-data-labels/src/rod/mod.rs:802` (`rod::recover_classic_key` — uncalled outside tests since PR #40 replaced brute-force classic key recovery with closed-form filename keys; tracked in `todo/label-lookup/04-vcds-follow-ups.md:57-62`)
  - `crates/uds/vag-uds-client/src/uds_async.rs:85` (`AsyncUdsClient::read_data_by_identifiers` — uncalled outside tests)
  - `crates/cli/vag-cli-diag/src/anomaly.rs:294` (`Monitor::silent_span` — uncalled outside tests)
  - `crates/cli/vag-cli-core/src/project.rs:375-377` (`project::covering()` — permanently returns `None`, placeholder for multi-project auto-detection)
- Impact: Dead API surface accumulates maintenance and test burden without exercising live paths.
- Fix approach: Run `research/tools/orphans.py` routinely; decide per owner policy whether to delete `recover_classic_key`, `read_data_by_identifiers`, and `silent_span` or wire them to real callers.

**`Cargo.lock` Gitignored Despite Binary Targets:**
- Issue: `.gitignore:2` ignores `Cargo.lock` across the workspace (though `crates/dash/vag-dash-fw/Cargo.lock` or `research/dash/probes/Cargo.lock` exist locally). `git ls-files Cargo.lock` returns empty.
- Files: `.gitignore:2`, `Cargo.toml`
- Impact: Workspace binaries (`vagcan`, `dashcfg`) and CI runs resolve floating semver versions on every clean cache, risking sudden build or behavior breakage (especially across `btleplug`, `rusqlite`, `toml_edit`, and `wasm32` dependencies).
- Fix approach: Track root `Cargo.lock` (and `crates/dash/vag-dash-fw/Cargo.lock`, `research/dash/host/Cargo.lock`) in git, and use `--locked` in CI and install instructions.

**`rod-keys.json` Caching by File Name Instead of Content Hash:**
- Issue: Recovered `.rod` section keys are keyed by filename rather than section bytes, and the shared `~/.vagcan/rod/` pool is freshness-gated per file without isolating two builds of the same language.
- Files: `crates/data/vag-data-labels/src/rod/mod.rs`, `crates/cli/vag-cli-diag/src/setup/mod.rs`, `todo/label-lookup/04-vcds-follow-ups.md:43-46`
- Impact: Switching VCDS versions can reuse mismatched cached keys or leave mixed files from two builds in `~/.vagcan/rod/` (affecting the fault-naming chain).
- Fix approach: Key cached IVs by a hash of section bytes, and record/validate install fingerprint for the `~/.vagcan/rod/` pool.

**Silent Empty-WASM Fallback Without `VAGCAN_DASH_WASM_REQUIRED`:**
- Issue: `crates/cli/vag-cli-diag/build.rs` embeds an empty `dash.wasm` when `wasm32-unknown-unknown` is missing or compilation fails unless `VAGCAN_DASH_WASM_REQUIRED=1` is set (which `just test` sets, but `just build` and `just install` do not).
- Files: `crates/cli/vag-cli-diag/src/dash/edit.rs:43-77`, `justfile:73-81,121-122`
- Impact: Local `just install` or `cargo install` without the wasm target silently produces a `vagcan` binary whose `dev dash edit` subcommand fails at runtime.
- Fix approach: Set `VAGCAN_DASH_WASM_REQUIRED=1` in `just build` / `just install`, or emit a loud build warning during release installs.

## Known Bugs

**Unsafe 1-Byte Road-Speed Decode in Laptop Moving-Car Check (J2):**
- Symptoms: `safety::road_speed_kmh` accepts any non-empty `0xF40D` response and reads only its first byte, whereas the board guard (`vag_uds_client::guard::road_speed` in `crates/uds/vag-uds-client/src/guard.rs:297-301`) requires `data.len() == 1`.
- Files: `crates/cli/vag-cli-diag/src/safety.rs:32-34`, `research/new-cars/code.md:51,526-535`
- Trigger: Any unit at `0x7E0` returning a multi-byte `F40D` payload (e.g., 2-byte little-endian `×0.01` km/h at 25.6 km/h = `00 0A`) decodes as `Some(0)` ("stationary"), allowing sweeps or `0x10 0x03` extended session on a moving vehicle.
- Workaround: Reuse `vag_uds_client::guard::road_speed` directly in `crates/cli/vag-cli-diag/src/safety.rs`.

**ESC (`0x713`) Stops Answering All Diagnostics Until Ignition-Off Cycle:**
- Symptoms: On the reference car, polling ESC (`713`) for acceleration (`1822` at 10 Hz) causes `713` to stop answering every UDS service (`22`, `19`, via board or `--slcan`) ~10–60 s after ignition-on, staying silent until ignition has been off ~1 minute. Other units (`712`, `715`, `70C`) remain responsive.
- Files: `todo/README.md:176-187`
- Trigger: Running `vag-dash-fw` polling `713:1822` at 10 Hz (or `vagcan watch --did 713:1822 --hz 10`) across ignition-on startup.
- Workaround: Removed `713:1822` from the reference car's `dash.toml` DRIVE page (2026-10-28). Root cause remains unexplained; needs listen-only capture of `77D` across startup buzz.

**`measure setup` Coastdown Blocked by Absolute Pedal Reading 15.69% at Rest:**
- Symptoms: Coastdown requires `pedal_pct <= 1.0` to open a pass, but VW's engine `IDE00086` (`F449`, J1979 PID 49 absolute pedal position D) reads `0x28` (15.69%) with foot completely off the pedal on the reference car (and is the only `IDE00086` in 381/385 ODIS engine variants).
- Files: `crates/cli/vag-cli-measure/src/coastdown.rs`, `crates/cli/vag-cli-measure/src/setup.rs`, `todo/measure/01-pedal-at-rest.md`
- Trigger: Running `vagcan measure setup` coastdown on any car without a drive-proven relative pedal channel (such as gearbox `3804`).
- Workaround: Only passes on the reference car due to a proven row in `~/.vagcan/data/SK37X/measurements/0CW300041G.json`. Fix requires preferring `IDE04005` (`F45A`) and/or baseline-relative rest detection.

**`measure` Interleaves All Units' Cross-Check Speeds Into One Series:**
- Symptoms: `sample_set` guards against mixing multiple units with `cross_check_taken`, but the live loop invokes `sample_set` once per arriving sample, so `cross_check_taken` never triggers. Six units (`70E`, `767`, `712`, `714`, `7E0`, `746`) interleave whole and fractional km/h values into one `cross-check speed` track.
- Files: `crates/cli/vag-cli-measure/src/lib.rs`, `crates/cli/vag-cli-measure/src/session.rs`, `todo/measure/02-cross-check-tracks.md`
- Trigger: Any live `vagcan measure` run on a car where multiple units expose speed channels.
- Workaround: None; report currently bounds refresh period on the leading speed series only.

**Reverse-Gear Code Discrepancy (`0x0C` vs `7`):**
- Symptoms: `crates/data/vag-data-labels/src/catalog.rs:65,573-585` documents/tests reverse gear as `0x0C`, while ODIS reports reverse as `7`.
- Files: `crates/data/vag-data-labels/src/catalog.rs:65,573-585`, `todo/README.md:205-206`
- Trigger: Reading `0x210F` on `7E0` and `0x3816` on `7E1` with reverse engaged.
- Workaround: Unverified on car; needs live read in reverse.

**ESP32-C3 Rev v0.4 BLE Controller Hang in `esp-wifi`:**
- Symptoms: `BleConnector::new` hangs forever inside `btdm_controller_enable(BLE)` waiting on ROM semaphore `g_rw_init_sem` on ESP32-C3 rev v0.4 chips (while Wi-Fi works and rev v1.1 runs the same image fine).
- Files: `crates/dash/vag-dash-fw/src/bin/dash.rs:733,1012-1077`, `research/dash/ble-controller-hang.md`, `research/dash/ble-controller-hang.fix.diff`
- Trigger: Booting default `dash` image (with `ble` feature) on an ESP32-C3 rev v0.4 board.
- Workaround: Flash with `just fw-flash dash --no-default-features` on rev v0.4 hardware.

**Adapter Mode (`--slcan`) Left Active When Host Process Is Stopped or Killed on Silent Bus:**
- Symptoms: `kill -STOP` (or `kill -9` on a quiet bus) on a laptop running `vagcan --slcan` leaves the board stuck in adapter mode (`SLCAN`) rather than returning to panel mode within ~1 s (macOS buffers output for 5–15 s, or indefinitely on a silent bus until the next `Hello`).
- Files: `crates/dash/vag-dash-fw/src/slcan.rs`, `todo/dash/17-bench-ble-usb.md:65,72-84`
- Trigger: Suspending or forcefully killing a `--slcan` host process on a quiet CAN bus.
- Workaround: Issue another host command (`Hello`) or power-cycle / reconnect USB.

**Concurrent `vagcan setup` Race on Staging Files:**
- Symptoms: `datadir::remove_stale_copies` unconditionally deletes every `.<name>.<pid>.copying` file in `~/.vagcan/rod/` without checking whether `<pid>` is still alive.
- Files: `crates/cli/vag-cli-core/src/datadir.rs:408-439`, `todo/label-lookup/04-vcds-follow-ups.md:51-53`
- Trigger: Running two `vagcan setup` processes concurrently against `~/.vagcan/rod/`.
- Workaround: Run only one `vagcan setup` at a time. Fix by skipping PIDs that still exist.

## Security & Safety Considerations

**Sweep Guard Gaps in `units --identify` and `sensors --unit`:**
- Risk: Diagnostic identifier sweeps act as fuzz tests against vehicle ECU servers and can disrupt safety-critical controllers. Three specific gaps remain:
  1. `crates/cli/vag-cli-diag/src/car.rs:675-680`: `units --identify <unit>` reads three OBD-II Mode-09 DIDs (`F802`, `F804`, `F80A`) **after** `scan::scan_dids`, completely outside `anomaly::Monitor` / `scan::Guard`.
  2. `crates/cli/vag-cli-diag/src/car.rs:590-599` and `crates/cli/vag-cli/src/main.rs:345,839-854`: `units --identify <unit>` still accepts `--while-driving` to bypass `require_stationary` and suggests `--while-driving` in its error help even when road speed is `Unknown` (J3). By contrast, `sensors --unit` and `adaptations` forbid `--while-driving` (enforced by test in `crates/cli/vag-cli/src/main.rs:1500-1511`).
  3. `crates/cli/vag-cli-diag/src/car.rs:205-208`: `sensors --unit <unit>` runs with `witness: None`, so it cannot detect a unit changing an earlier answer mid-sweep (unlike `units --identify` and `adaptations`, which re-read `0xF187`).
- Files: `crates/cli/vag-cli-diag/src/car.rs:166-219,579-685`, `crates/cli/vag-cli-diag/src/safety.rs:32-34`, `crates/cli/vag-cli/src/main.rs:345,1495-1515`
- Current mitigation: UDS allowlist (`0x22`, `0x19`, `0x10`, `0x3E`), `Reach::CableOnly` on sweeps, `require_stationary`, and `anomaly::Monitor` on the main range loops.
- Recommendations: Move `F802`/`F804`/`F80A` inside `scan::Guard`; reuse `guard::road_speed` in `safety.rs` (J2); stop suggesting `--while-driving` on `NotStationary::Unknown` (or remove `--while-driving`); evaluate seeding `0xF187` as a witness in `sensors --unit` outside `7E0`–`7E7`.

**Board TWAI Starts in `TwaiMode::Normal` From Power-On (CAN FD Bus Disturbance Risk):**
- Risk: `crates/dash/vag-dash-fw/src/bin/dash.rs` and laptop `crates/cli/vag-cli-core/src/device.rs` open CAN in `Normal` mode immediately at 500 kbit/s classic CAN. Plugging a classic-CAN ESP32-C3 TWAI controller in `Normal` mode onto a CAN FD diagnostic bus (e.g., MEB / Audi A3 8Y) causes the TWAI to emit dominant error frames against FD frames, disturbing active vehicle communications.
- Files: `crates/dash/vag-dash-fw/src/bin/dash.rs`, `crates/dash/vag-dash-fw/src/can.rs`, `crates/cli/vag-cli-core/src/device.rs`, `research/new-cars/code.md:48,458-489`, `research/new-cars/transport.md:477-500`
- Current mitigation: None on boot; `rxwatch` defaults to listen-only, but `dash` starts directly in `Normal`.
- Recommendations: Boot `dash` in `ListenOnly`, monitor the bus-error interrupt (not frozen error counters) briefly, and transition to `Normal` only on a clean classic-CAN bus; otherwise stay silent and display an FD warning on the OLED.

**Unauthenticated Always-On BLE Advertising:**
- Risk: The dash board advertises permanently over BLE without pairing, bonding, or physical confirmation (`crates/dash/vag-dash-fw/src/bin/dash.rs:1034-1064`). Any BLE device within radio range while ignition is on can connect, change `dashcfg` settings (brightness, active page, saved flash state), or issue UDS reads within the radio guard limits.
- Files: `crates/dash/vag-dash-fw/src/bin/dash.rs:1030-1065`, `crates/uds/vag-uds-client/src/guard.rs:1-75`
- Current mitigation: `vag_uds_client::guard::Guard` enforces the read-only allowlist, blocks `10 02`, requires fresh 0 km/h road speed for non-default sessions, caps rate (`20 / 10s`), bus-time share (`25%`), request size (`64 B`), distinct DIDs (`32`), walk detection (`8` evenly spaced), and keeps guard memory across disconnects for `10 min`.
- Recommendations: Accepted trade-off per owner decision (`todo/README.md:102`); note that `dashcfg` settings mutations over BLE have no authentication and that `ble_task` panics on runner errors (see Fragile Areas).

**Transmitting Bench Firmware Binaries:**
- Risk: `cantx` floods `0x7E0` back-to-back from power-on; `rxprobe` drives a DC level on the CAN TX pad. Plugging a board still flashed with a bench binary into a car immediately floods the engine ECU or disrupts the bus, with nothing shown on the OLED.
- Files: `crates/dash/vag-dash-fw/Cargo.toml:43-72`, `crates/dash/vag-dash-fw/src/bin/cantx.rs`, `crates/dash/vag-dash-fw/src/bin/rxprobe.rs`, `research/dash/bench.sh`, `justfile:63-68`
- Current mitigation: Gated behind `required-features = ["bench"]`; `bench.sh` prints a reminder to reflash `dash`.
- Recommendations: Consider having `bench.sh` offer or automatically prompt to reflash `dash`/`slcan` on exit.

**Local HTTP Server in `vagcan dev dash edit`:**
- Risk: `dev dash edit` starts a hand-rolled HTTP/1.1 server on `127.0.0.1` that writes `~/.vagcan/dash/<VIN>/dash.toml`, `plan.json`, and `plan.rs`.
- Files: `crates/cli/vag-cli-diag/src/dash/edit.rs:121-144,461-705`
- Current mitigation: Strong defenses already implemented — binds `127.0.0.1:0` only; validates `Host`, `Origin`, `Sec-Fetch-Site`, constant-time 128-bit `X-Vagcan-Token` passed via URL fragment (`#t=`), strict header-token parsing, duplicate-header rejection, 1 MB `MAX_BODY`, `POST`-only save (rejects `OPTIONS` preflight), file-fingerprint optimistic lock, and `CarBuild` validation before atomic write.
- Recommendations: Note CSP uses `'unsafe-inline'` for scripts/styles (`edit.rs:465`), which is acceptable for a single-file local HTML asset, and `layout.json` is readable by any local process without the token (documented at `edit.rs:647`).

## Performance Bottlenecks

**ESP32-C3 Firmware Single-Region SRAM Budget:**
- Problem: The ESP32-C3 shares one SRAM region across IRAM (`.rwdata_dummy`), statics (`.data` + `.bss` + `.noinit`), and `.stack`. Every byte of static data or IRAM code directly shrinks `.stack`.
- Files: `crates/dash/vag-dash-fw/ram-budget.sh:31-43`, `crates/dash/vag-dash-fw/Cargo.toml:102-105`
- Cause: `ble` build baseline (2026-09-26 empty plan): 138,848 B statics vs 156,000 B ceiling; 157,116 B stack vs 140,000 B floor (~17 KB headroom reported on `f58678c`). Real car plans add ~1.7 KB of statics not measured by CI's `VAGCAN_DASH_NO_CAR=1` check, and `esp-alloc`'s 72 KB heap is heavily consumed by the BLE controller (`guard.rs:99`).
- Improvement path: Keep pixel buffers bit-packed (never `bool`), track static deltas via `just fw-ram` before/after every `no_std` or firmware PR, and periodically verify RAM with a realistic non-empty fixture plan.

**BLE Acceleration Timing Throughput (`measure --ble`):**
- Problem: `measure` over BLE reaches 34–38 speed reads/s vs 45–48 reads/s over USB cable (and degraded to 44 ms median cycle / ~22.7 Hz in the 2026-09-26 car test).
- Files: `crates/dash/vag-dash-fw/src/bin/dash.rs`, `crates/dash/vag-dash-ble/src/lib.rs`, `todo/README.md:105`, `todo/dash/17-bench-ble-usb.md:110-111`
- Cause: BLE GATT notification/connection-interval overhead plus shared bus arbitration with the panel's 25/s floor.
- Improvement path: Accepted by owner for BLE; cable remains the primary high-rate path for `measure`.

**`dash.rs` Bus-Time Estimate Uses Unverified 34 ms Exchange Constant:**
- Problem: `vagcan dev dash build` estimates bus saturation using a placeholder 34 ms/exchange figure pending real car `exch=/s` telemetry from `dashcfg state`.
- Files: `crates/cli/vag-cli-core/src/dash/bus_time.rs`, `todo/README.md:162-165`
- Cause: `f58678c` / `4db21f6` telemetry after a drive has not yet been collected to calibrate the constant.
- Improvement path: Record `dashcfg state` after a drive and update the documented/configured exchange timing.

## Fragile Areas

**ODIS Positional Binary Stream Parser:**
- Files: `crates/data/vag-data-labels/src/odis/object.rs`, `crates/data/vag-data-labels/src/odis/mod.rs`, `crates/data/vag-data-labels/src/odis/loaders/mod.rs`, `research/new-cars/labels.md:264-296`
- Why fragile: ODIS pool objects are positional (no field tags or lengths), reverse-engineered from a single VW-MCD Converter version (`2610.2.688` / SK37X). 34 of 663 layer-data objects in SK37X already have unfollowed tails kept head-only. A newer ODIS project converter reordering fields, adding a third terminator form, or renumbering type codes (including the write-service refusal list) can break import or require RE.
- Safe modification: Preserve `Stream::end` terminator validation so mismatches fail loud rather than misparsing; test against a second platform's ODIS project (`SK38X` / `VW38X` / MEB) as soon as available.
- Test coverage: Well-tested on synthetic fixtures and SK37X shapes, but **zero** tests against a second ODIS converter version.

**Firmware `ble_task` Panics Entire Board on Any BLE Runner Error:**
- Files: `crates/dash/vag-dash-fw/src/bin/dash.rs:1071-1077`, `crates/dash/vag-dash-fw/src/bin/dash.rs:733,1020`, `crates/dash/vag-dash-fw/src/bin/slcan.rs:86,95,101`
- Why fragile: `ble_task` calls `panic!("[ble_task] error: {e:?}")` inside `join(ble_task(runner), ...)`, which halts/reboots the entire dash (killing the OLED panel and CAN polling loop) if the BLE host runner ever returns an error.
- Safe modification: Log the error and degrade BLE visibility to `Dark` (or restart the runner if supported) instead of panicking the live dashboard.
- Test coverage: `crates/dash/vag-dash-fw` has 0 unit tests; BLE host failure paths are untested.

**Hardcoded 11-Bit CAN IDs and 1-Byte VCDS Unit Numbers Across ~8 Crates:**
- Files: `crates/uds/vag-uds-client/src/address.rs`, `crates/uds/vag-uds-client/src/schedule/mod.rs`, `crates/uds/vag-uds-client/src/guard.rs`, `crates/uds/vag-uds-client/src/gateway.rs`, `crates/uds/vag-uds-transport/src/link.rs`, `crates/uds/vag-uds-can/src/filter.rs`, `crates/dash/vag-dash-render/src/plan.rs`, `crates/cli/vag-cli-core/src/bus/`, `crates/dash/vag-dash-fw/src/bin/dash.rs`
- Why fragile: Every layer above the CAN frame assumes 11-bit `u16` IDs (`7E0..7E7 → +8`, `700..795 → +0x6A`) and `u8` VCDS unit numbers. On MQB itself, 10 of 54 units in SK37X use 29-bit IDs (`0x17FC00xx`/`0x17FE00xx`), and 2020+ cars (Golf 8, ID.3) use 4-digit unit numbers (`8105`–`813F`, `C002`) that `u8::from_str_radix` and `UnitAddress::parse` reject.
- Safe modification: Introduce a `Scheme` + `CanId` abstraction in `vag-uds-client` and link protocol v2 before modifying individual command callers; grep for `+ 0x6A`, `0x710`, and `CanId::Standard` across all crates (per `.claude/skills/cleanup/SKILL.md` 2026-09-26 rule).
- Test coverage: 11-bit rules are heavily tested; 29-bit addressing is only tested at the `vag-uds-can` ISO-TP/slcan layer.

**Silent Variant Fallback (`Family` Match) and 300 ms Identification Probe:**
- Files: `crates/cli/vag-cli-core/src/extracted.rs`, `crates/data/vag-data-labels/src/label_files.rs`, `crates/cli/vag-cli-core/src/units.rs`
- Why fragile: When no exact `<F19E>_<vvv>` variant matches, `extracted.rs` silently falls back to a `Family` match (alphabetically first variant), risking wrong scalings on another software revision without warning the user. Separately, `units.rs` uses a fixed 300 ms identification probe (`PROBE`); a slow/sleeping sub-bus unit missing 300 ms is silently dropped for the run.
- Safe modification: Surface `Family` fallback status in CLI output (`watch`/`measure`/`dash build`) and retry `PROBE` once at P2* or per-unit ODIS `CP_P2Max`.
- Test coverage: Unit-tested on mock answers; slow-gateway sub-bus timing is untested on real newer cars.

**Fault Record `0x01` Layout Assumption:**
- Files: `crates/uds/vag-uds-client/src/dtc.rs`, `crates/cli/vag-cli-diag/src/faults.rs`, `research/new-cars/code.md:54`
- Why fragile: Extended DTC record parsing assumes record `0x01` with length `>= 13` bytes matches the reference car's mileage/timestamp offsets; a newer ECU with a different record layout could display plausible but wrong mileage/dates.
- Safe modification: Restrict fixed decoding strictly to record `0x01` with exact length validation, or read record layout from ODIS metadata.
- Test coverage: Verified against reference car's 15 stored codes only.

## Scaling Limits

**Board Unit Cap (`MAX_UNITS = 64`) and All-or-Nothing Fault Count Refusal:**
- Current capacity: `crates/uds/vag-uds-client/src/guard.rs:124` caps remembered units at 64 (~10 KB worst-case heap on ESP32-C3); `crates/dash/vag-dash-core/src/faultcount.rs` refuses the entire fault count (showing `?`) if the gateway lists > 64 units, and decodes only the first 24 bytes of `2A26` (`0x700..=0x7BF`).
- Limit: Reference car has 15 units, Golf 8 has 24, ID.3 has 35; large MLB-evo / PPE vehicles could approach 64 units, and units outside `0x700..=0x795` are already unaddressable (`0x796..=0x7BF` skipped).
- Scaling path: Count up to the RAM-bounded cap and report partial count instead of `?`; decode all 32 bytes of `2A26` via an addressing scheme.

**Classic ISO-TP Frame and PDU Limits:**
- Current capacity: `crates/uds/vag-uds-can/src/isotp.rs` supports classic 8-byte CAN frames and 12-bit First Frame lengths (max 4,095 bytes; no 32-bit FF escape); `crates/uds/vag-uds-client/src/guard.rs:102` caps forwarded requests on the board at 64 bytes.
- Limit: `19 0A` (all supported DTCs) exceeds 4,095 bytes above 1,023 codes; any CAN FD-only response fails as silence.
- Scaling path: Add ISO 15765-2:2016 32-bit FF escape (~30 lines) on the laptop; keep board heap caps intentionally bounded.

**VCDS Shifted-`.rod` Coverage Cliff on 2017+ Cars:**
- Current capacity: ~41% of `EV_` files in VCDS EN 26.3 (6,204 of 16,576) and 99.8–100% of 2017+ platform files (MQB-A0, MQB-evo, MEB, PPE) use shifted IVs whose 8-byte mask comes from cable challenge `0x45` (not derivable offline).
- Limit: VCDS-only mode cannot decode measurements or fault lists for shifted units (only raw bytes/codes).
- Scaling path: ODIS projects remain the primary scalable source (`research/new-cars/labels.md`); an experimental RSA-OAEP/AES-256-CBC cable PoC lives on unmerged branch `feat/rod-shifted-poc` (`research/new-cars/rod-mask-direct.md`).

## Dependencies at Risk

**Pre-1.0 / Release-Candidate Embedded Crates in `vag-dash-fw`:**
- Risk: `crates/dash/vag-dash-fw/Cargo.toml:93-170` pins `esp-hal = "=1.0.0-rc.0"`, `esp-wifi = "0.15.0"`, `esp-storage = "0.7.0"`, `esp-hal-embassy = "0.9.0"`, `trouble-host = "0.2.4"`, `bt-hci = "0.3.2"`.
- Impact:
  - Pinning `esp-hal = "=1.0.0-rc.0"` blocks upgrading `esp-storage` past `0.7.0` (`Cargo.toml:110-112`).
  - `esp-wifi 0.15.x` is unmaintained/superseded by `esp-radio`, has no upstream bugfix support (upstream closed `esp-hal#6335` as too old), and causes the rev v0.4 BLE hang.
  - Upgrading to stable `esp-hal 1.x` + `esp-radio` + `esp-rtos` + newer `trouble-host` is a breaking multi-crate migration.
- Migration plan: Plan a dedicated firmware dependency upgrade phase (with bench + `just fw-ram` verification) once `esp-hal` / `esp-radio` / `trouble-host` stabilize on ESP32-C3.

**Vendored Proprietary Archives in Git LFS:**
- Risk: `vendor/vcds-en.zip` and `vendor/vcds-ru.zip` (469 MB total) are stored in Git LFS and unpacked locally by `setup.sh`.
- Impact: Any contributor/CI job enabling LFS smudge pays 469 MB download cost; redistribution of unmodified Ross-Tech installers carries licensing sensitivity (acknowledged in `setup.sh:5-9`).
- Migration plan: Keep `GIT_LFS_SKIP_SMUDGE=1` in `.github/workflows/ci.yml:20`; evaluate removing `vendor/*.zip` from the public git remote in favor of `vagcan setup`'s direct download flow.

## Missing Critical Features

**Automatic Project Selection per Connected Car (`project::covering()`):**
- Problem: `crates/cli/vag-cli-core/src/project.rs:375-377` always returns `None` (parked until a second ODIS project is available).
- Blocks: Seamless multi-car / multi-platform operation when more than one ODIS project is installed under `~/.vagcan/data/` (currently falls back to `config.toml` or errors unless `--project` is passed).

**Newer-Car Addressing (29-bit CAN IDs, 4-Digit VCDS Unit Numbers, `04A3` Gateway Fallback):**
- Problem: `UnitAddress`, `schedule::Unit`, `Guard`, `link.rs`, `filter.rs`, and `plan.rs` support only 11-bit CAN IDs (`7E0..7E7`, `700..795`) and `u8` VCDS addresses; `gateway.rs` defines `04A3` but never falls back to it when `2A26` fails; `vagcan units` fails outright instead of degrading like `faults`.
- Blocks: Reading 10/54 MQB units on 29-bit IDs (and extended-addressed sunroof/battery/headlight units) and reading 2020+ MQB-evo / MEB / PPE vehicles (`research/new-cars/code.md`, `research/new-cars/transport.md`).

**VCDS-Only Engine Assembly (`GV_`/`INC`) and Fault `[INC]` Chain:**
- Problem: `GV_` engine-list assembly through `[INC]` chains is not implemented, `UnitLookup::NoSection` skips `[INC]` for faults, and Russian-only VCDS installations cannot pull English measurement names under the single-installation `~/.vagcan/vcds/` store introduced in PR #50.
- Blocks: Full VCDS-only coverage on engines using `GV_` files and Russian VCDS users (`todo/label-lookup/04-vcds-follow-ups.md:36-56`, `research/new-cars/labels.md:365-380`).

**Dash Unimplemented / Pending Features:**
- Problem: Stopwatch runs persisted in flash (`todo/dash/21-runs-in-flash.md`), derived electrical consumption in watts in the status strip (`todo/dash/23-power-consumption.md`), and screen orientation (`turned`, `todo/dash/22-oled.md`) are designed/open but not implemented.
- Blocks: Post-drive retrieval of stopwatch runs over BLE, strip wattage readout, and inverted OLED mounting in the enclosure.

## Documentation Drift, Agent Leftovers & Repository Clutter

**Duplicated `CLAUDE.md` / `AGENTS.md` and `.claude/` / `.agents/` With Broken Bulk-Rename Artifacts:**
- Issue: Both tracked `CLAUDE.md` + `.claude/` and untracked `AGENTS.md` + `.agents/` coexist in the working tree. `AGENTS.md` and `.agents/skills/` were produced by a mechanical `Claude → Codex` find-and-replace that corrupted paths, names, and prose:
  - `AGENTS.md:9` reads `Assisted-By: Codex Fable 5 <noreply@anthropic.com>` and line 12 `Codex-Session:` (copied from `CLAUDE.md`'s `Claude Fable 5` / `Claude-Session:`).
  - `AGENTS.md:69,76-77` references `[.Codex/settings.json](.Codex/settings.json)` and `!.Codex/settings.json` — neither exists; `.gitignore:7-18` and the repo only have `.claude/settings.json`.
  - `AGENTS.md:78` reads `"It only fires inside **Codex**. Other editors/agents (Codex, etc.) do not run it"`.
  - `.agents/skills/cleanup/SKILL.md:141,275,377` references nonexistent `.Codex/skills/` (while `.claude/skills/cleanup/SKILL.md` references `.claude/skills/`).
  - Across tracked files, **123 references** still point to `CLAUDE.md` / `.claude/` (`crates/`, `.github/workflows/ci.yml`, `justfile`, `crates/dash/vag-dash-fw/ram-budget.sh`, `ARCHITECTURE.md`, `todo/README.md`, `.archive/README.md`).
- Files: `CLAUDE.md`, `AGENTS.md`, `.claude/`, `.agents/`, `.gitignore:7-18`, `justfile:157,164`, `.github/workflows/ci.yml:160,202`
- Fix approach: Decide on one canonical instructions file (`AGENTS.md` or `CLAUDE.md`) and one skills directory, fix the broken `.Codex` paths/prose, and remove the untracked duplicate or symlink cleanly.

**Docs Drifted Behind Code on `units --identify` Witness and Recent Commits:**
- Issue:
  1. `CLAUDE.md:130-133`, `AGENTS.md:130-133`, and `todo/label-lookup/04-vcds-follow-ups.md:26-29` still state that `units --identify <unit>` runs with `witness: None` and re-reads no witness — contradicted by `crates/cli/vag-cli-diag/src/car.rs:608-638`, which probes `0xF187`, seeds `monitor.seed(PART_NUMBER)`, and passes `witness: Some(PART_NUMBER)`.
  2. `todo/README.md` has a heading `## Where things stand (2026-10-21)` (`todo/README.md:9`) with `2026-10-22` and `2026-10-28` updates appended inside it (`todo/README.md:59-65`) — directly violating the `cleanup` skill's 2026-09-22 rule ("A dated status section takes no later news").
  3. `README.md:90` Roadmap is dated `2026-10-22`, 14 commits behind `HEAD` (`05e10a9e`, `2026-11-07`), and `todo/README.md:80` still lists the older `f58678c` image under "Not verified on hardware" even though `todo/README.md:59-62` notes `4db21f6` was flashed and partially verified on `2026-10-28`.
  4. `todo/README.md:137-145` still contains struck-through completed items (`1.` and `2.`) under `## Next, in order`.
- Files: `CLAUDE.md:130-133`, `AGENTS.md:130-133`, `todo/README.md:9,59-86,137-145`, `todo/label-lookup/04-vcds-follow-ups.md:26-29`, `README.md:90`
- Fix approach: Run a consolidation pass (per `.claude/skills/cleanup/SKILL.md`), archive the 2026-10-21 status section to `.archive/tasks/roadmap-history.md`, update the witness documentation, and refresh `README.md` / `todo/README.md`.

**Committed XML Artifact in `.archive/README.md`:**
- Issue: Literal tool-call closing tags `</content>` and `</invoke>` are committed at the end of `.archive/README.md`.
- Files: `.archive/README.md:176-177`
- Fix approach: Delete lines 176–177 from `.archive/README.md`.

**Git Branch, Worktree, and Stash Accumulation:**
- Issue:
  - **64 local branches** exist, including **42 stale `worktree-agent-*` branches** and ~20 already-merged `feat/` / `fix/` / `chore/` branches, plus **18 remote-only branches**.
  - **3 prunable worktrees** remain registered in git metadata (`.worktrees/flash`, `.worktrees/rod-shifted` on `feat/rod-shifted-poc`, `.worktrees/vcds-ladder` on `fix/vcds-file-ladder`).
  - **2 old git stashes** sit unapplied: `stash@{0}` (`85dd13d`, deep-sleep deletion) and `stash@{1}` (`86353af`, label cache refactor).
- Files: Git metadata (`.git/refs/heads/`, `.git/worktrees/`, `.git/refs/stash`)
- Impact: Slows git operations, clutters branch listings, and obscures active unmerged work (`feat/rod-shifted-poc`, `fix/vcds-file-ladder`).
- Fix approach: Run `git worktree prune`, verify and delete merged local/remote branches and `worktree-agent-*` refs, and inspect/drop obsolete stashes.

**Untracked / Ignored Local Clutter and Multi-Gigabyte Build/Dump Footprint:**
- Issue:
  - `.playwright-mcp/` holds 7 stale Playwright console/page logs (152 KB, dated Aug–Oct 2026, gitignored).
  - `.superpowers/sdd/` holds 44 historical spec/review/diff files (488 KB, gitignored).
  - `.DS_Store` files exist at repo root, `research/.DS_Store`, and `research/dumps/.DS_Store`.
  - Heavy local directories accumulate ~5 GB outside `target/`: `research/dash/host/target/` (~2.3 GB), `research/dumps/` (2.1 GB — includes `VCDS*.exe.dmp` minidumps, `vcds_hook.dll`, `VCDSLoader64.exe`), `.archive/research/clb-crack/` (206 MB), `research/tuning/frfscope/` (108 MB), `vendor/` (469 MB + unpacked copies).
- Files: `.playwright-mcp/`, `.superpowers/`, `.DS_Store`, `research/dumps/`, `research/dash/host/target/`, `.archive/research/clb-crack/`, `research/tuning/frfscope/`
- Fix approach: Clean `.playwright-mcp/`, `.superpowers/`, `.DS_Store`, and stale `target/` dirs inside excluded crates when reclaiming disk space; never delete captures/dumps/proven measurements without owner confirmation.

## Test Coverage Gaps

**Zero Automated Tests in Firmware Crate (`vag-dash-fw`):**
- What's not tested: `crates/dash/vag-dash-fw/src/` (16 `.rs` files, including the 3,811-line `src/bin/dash.rs`, `slcan.rs`, `store.rs`, `can.rs`, `health.rs`, `usb.rs`) has **0** unit tests (`test_fns=0`). Only compilation, clippy, and RAM budget are checked in CI.
- Files: `crates/dash/vag-dash-fw/src/`
- Risk: Board-specific glue (BLE GATT server/advertising, USB CDC-ACM framing, TWAI filter switching, flash persistence header parsing in `store.rs`, panic handler in `health.rs`, adapter mode switching) can regress without any automated test catching it.
- Priority: High

**22 Machine-Dependent Tests Silently Skipped in CI (`need_rows!`):**
- What's not tested: 22 tests across `plan`, `watch`, and `measure` call `need_rows!()` to read `~/.vagcan/data/SK37X/measurements/` and silently return/pass when those local files are absent — which is **always** true in CI and on fresh clones.
- Files:
  - `crates/cli/vag-cli-core/src/plan.rs:713,749,992` (3 tests)
  - `crates/cli/vag-cli-diag/src/watch/mod.rs:2834-4438` (15 tests)
  - `crates/cli/vag-cli-measure/src/channels.rs:1213,1749,1851,1862` (4 tests)
- Risk: Regressions in channel selection, watch TUI behavior, and measure role resolution against proven-row catalogs go completely undetected in CI (already bit the project once on 2026-09-13 per `.claude/skills/cleanup/SKILL.md:208-211`).
- Priority: High — replace `need_rows!` tests with synthetic in-repo fixtures (as `tests/e2e/` does).

**Low Unit-Test Density in Peripheral/Transport Crates:**
- What's not tested:
  - `crates/dash/vag-dash-wasm` (`2` test functions) — WASM rendering bridge for `dev dash edit`.
  - `crates/dash/vag-dash-ble` (`4` test functions) — BLE scanning, device selection, NUS pipe error handling.
  - `crates/uds/vag-uds-capture` (`6` test functions) — capture/replay serialization edge cases.
  - `crates/dash/vag-dash-cfg` (`10` test functions) — BLE CLI command parsing and session state.
- Files: `crates/dash/vag-dash-wasm/src/`, `crates/dash/vag-dash-ble/src/`, `crates/uds/vag-uds-capture/src/`, `crates/dash/vag-dash-cfg/src/`
- Risk: Regressions in BLE reconnect/filtering, WASM pixel marshaling, or `dashcfg` commands slip past unit tests.
- Priority: Medium

**Extensive Backlog of Unverified Real-Vehicle Checkpoints:**
- What's not tested: Over a dozen shipped features remain unverified on the car (`todo/README.md:80-86,162-210`): `vagcan adaptations`, freeze frames under `vagcan faults -v` (ODIS and VCDS), `sensors --unit` guard, `vagcan` over USB cable through the dash board, BLE moving-car guard (`bleuds`), Ctrl-C on a live adapter, pin `[[button]]` inputs, stopwatch comparison against `vagcan measure`, knock-retard/drift alarms on a drive, clutch temperatures (`02:102A`–`102C`), and `dash/17` §2 item 8 (USB unplug in adapter mode).
- Files: `todo/README.md:80-86,160-210`, `todo/dash/17-bench-ble-usb.md`, `todo/dash/04-alarms.md`, `todo/dash/18-setpoints-and-drift.md`, `todo/dash/19-stalk-and-stopwatch.md`, `todo/dash/20-fault-count.md`
- Risk: Live ECU quirks (like the ESC `713` silence bug or the 748/979 ms multi-frame fault timeouts fixed in `ef3a050`) only surface on physical hardware.
- Priority: Medium (requires vehicle access)

---

*Concerns audit: 2026-12-04*
