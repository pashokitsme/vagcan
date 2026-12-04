# Owner Decisions

**Migrated:** 2026-12-04
**Provenance:** Extracted verbatim from `todo/README.md` ("Decisions (owner)") and retired task records under `todo/dash/*` (git history preserves the full original task prose).

## Decisions (owner)

| Decision | Status | Provenance |
|---|---|---|
| Two firmware modes; the host picks slcan with `vagcan --slcan` | Active | `dash/14` §3 |
| Power from OBD pin 1 (ignition); sleep, power budget, wake button dropped | Active | retired `dash/` specs (git history) |
| The cruise lever pages the dash only with cruise OFF | Active | `dash/14` §6a |
| Stopwatch on the gearbox's vehicle speed `IDE00075`, already km/h, factor 1 — not the output shaft speed `380B` with a factor measured per car, the 2026-09-13 decision (2026-09-27) | Active | `dash/14` §6 |
| Acceleration on the panel from the ESC's own sensor `IDE03660`, `+` taken as speeding up; nothing derived on the board (2026-09-27) | Active | `dash/14` §6 |
| UDS over BLE: slow single reads, board always visible and guarding itself | Active | `dash/16` |
| No `frame` mirror; no separate link crate | Active | `dash/14` §7 |
| Enclosure redesigned, `flat` layout, snap-in boards; CAD in `~/CAD/projects/vagcan/` | Active | `dash/15` |
| M3 (whole-car measurement coverage by survey) off the list (2026-09-10) | Active | — |
| The scheduler is subscriptions with drop semantics, one layer on the board and the laptop; rates only from `hz` in `dash.toml` (2026-09-14) — except the lever's and the stopwatch's, fixed in code by what a press and a launch need (2026-09-26) | Active | `dash/14` §2, `dash/19` |
| BLE with no pairing and no button, and only when asked (`--device ble`, no automatic scan); `watch` and `measure` over BLE (2026-09-14) | Active | `dash/16` |
| Link icons and the fault badge at the status strip's right end, on every values and chart page and the stopwatch's; the page under the strip never changes with them; none on the adapter screen (2026-10-19; a column over the page at the right edge from 2026-09-14) | Active | `PR #3`, `PR #28` |
| BLE on the rev v0.4 board is not pursued; the board is a spare, run without BLE (2026-09-22) | Active | `research/dash/ble-controller-hang.md` |
| `measure` over BLE at 34–38 speed reads a second, under the cable's 45–48, is accepted (2026-09-22) | Active | `research/dash/can-bring-up.md` §9.15 |
| The bench board's transceiver stays on 5 V: its 3V3 trace is broken, and the board is expendable (2026-09-22). The risk is `RXD` at 5 V into `GPIO1`, not the car's bus; if the board acts up in the car, unplug it | Active | `research/dash/can-bring-up.md` §9.12 |
| A channel's specified value written by hand as `setpoint`, never guessed from names; the panel shows the difference, not the value; a drift alarm is a percentage, a hold and a floor (2026-09-14/15) | Active | `dash/18` |
| A recording's cell off the plan's scaling drops the column in the replay; no guessing at old bare hex (2026-09-26) | Active | `dash/04` |
| The alarm highlight blinks while the value is out, steady in the hold, the cell only (2026-09-26) | Active | `dash/04` |
| Cruise lever with cruise off: RES/+ next page, SET/− previous, LIMIT the stopwatch; lever and stopwatch page as one feature (2026-09-26) | Active | `dash/19` |
| Input backends: `[[button]]`s on GPIO 3–5 (one action each, no long press), the lever and `dashsim` in any mix, one command path; BOOT and RESET are technical, not inputs (owner, 2026-09-27) | Active | `dash/19` |
| Knock retard alarm −6.0/−4.5, from the research (owner, 2026-09-26) | Active | `dash/04` |
| An alarm is a channel's minimum and maximum with an "off" value each, not a rule of its own; `[[alarm]]` removed; priority by `alarm_priority`, then the file's order; no bus-budget refusal — the build only says what is read (owner, 2026-10-19) | Active | `dash/04` |
| ~~A proven row outranks ODIS, and ODIS outranks VCDS, field by field (owner, 2026-09-28)~~ — superseded 2026-10-21: ODIS and VCDS are independent, one source per run, never mixed (`AGENTS.md`) | Superseded (2026-10-21) | `label-lookup/02` (retired) |
| One source per run, picked by `--source`, then `VAGCAN_SOURCE`, then `[source] use` in `config.toml`, else ODIS when the project has one, else VCDS; a source asked for and not set up is an error; built 2026-10-21. Unit names and numbering follow the rule (decided 2026-10-21, built 2026-10-22): an ODIS run names a unit by the logical link that reaches its base variant and numbers it by the project's table of logical links by diagnostic address; a VCDS run by the label file its part number resolves to; a unit the run's source does not name goes by its request id | Active | `vag_cli_core::source`, `vag_cli_core::unit_names` |
| `calibrate` removed entirely — «паразитный, никто этим заморачиваться не будет» (owner, 2026-09-28) | Active | `label-lookup/02` (retired) |
| `dev survey` removed entirely, with `faults --from`, `--diff` and the blind sweep: nobody runs a command just to feed the tool — the commands that meet the car record its units (owner, «б», 2026-09-28) | Active | `label-lookup/03` (retired) |
| `measure` times a run from the gearbox's speed, the board's stopwatch channel, and finds its roles by text id (owner, 2026-09-28) | Active | `PR #17` |
| A Russian-only VCDS installation takes names and units from an English one on the same machine (owner, 2026-09-28) — not built; since #50 a machine keeps one installation, so this needs a second one beside it, the owner's call (2026-10-21) | Open (re-evaluate after PR #50) | `label-lookup/04` |
| The glass's pins follow how the board is wired: SDIN `GPIO8` (the blue LED's pin; the LED no longer blinks on its own), CS `GPIO20`, RES `GPIO21` (owner, 2026-09-30) | Active | `README.md` "OLED wiring", `dash/22` |
| Scan clock `B3 F1`; burn-in shift set aside, burn-in will not come quickly (owner, 2026-09-30) | Active | `dash/22` |
| `oledtest`'s clock sweep and the `oledpins` multimeter probe removed from PR #21 before the merge (owner, 2026-09-30); `oledtest`'s test picture stays | Active | `dash/22` |
| A status strip on every page: the voltage at the left, the page's title in the middle, no rule; the voltage per page, never twice on one page (owner, 2026-10-19) | Active | `PR #24` |
| An alarm is a channel's threshold — a max and/or a min, each with the value it goes off at — and no cap on how many; what limits them is bus time, measured, not a count (`dash/24`); priority explicit, `alarm_priority` (owner, 2026-10-19) | Active | `PR #26`, `dash/24` (retired) |
| Oil alarm 115/110, the gearbox's control module 120/110, as researched (owner, 2026-10-19) | Active | `research/dash/alarm-thresholds.md` |
| The enclosure off the README roadmap (owner, 2026-10-19); the CAD work goes on in `~/CAD` | Active | `dash/15` |
| One VCDS installation per machine, read for every car, in `~/.vagcan/vcds/`; a project is an ODIS project alone (owner, «делай», 2026-10-21) | Active | `PR #50` |
| Every command's output in the shape of `rustc`/`cargo`/`git`/`gh`, picked from mockups: lists as `gh pr list`, one object as `gh pr view`, `faults` grouped by unit, `setup` as `git` reports, errors as cargo's, ` · ` from one constant (owner, 2026-10-21) | Active | `AGENTS.md` "Command output" |
| Adaptations are their own command, `vagcan adaptations [<unit>]`: a picker without a unit, `--all` for every unit (owner, 2026-10-21) | Active | `PR #51` |
| e2e cases are input → output, as `cargo` and `rustc` test themselves (trycmd); no case reads one owner's car, and the board's protocol is not emulated (owner, 2026-10-21) | Active | `PR #49` |
| `vagcan-measure` removed; `vagcan measure` is the one way in (owner, «убери», 2026-10-20) | Active | `PR #46` |

## Additional Owner & Review Decisions (from retired task records)

Dated owner and architectural calls recorded inside `todo/README.md` prose and `todo/dash/*` outside the main summary table:

| Date | Decision | Provenance |
|---|---|---|
| 2026-08-20 | **Dash built for one car is allowed:** the plan and firmware image are generated under `~/.vagcan/` and `target/`, never committed; at runtime the board polls a unit only after its `F187` part number matches the plan. | `dash/README.md` |
| 2026-08-20 | **Alarm screen takeover and 2.5 s hold:** alarms replace the current view with the offending page rather than using an external LED/buzzer, and hold the view for 2.5 s after the value returns inside the release threshold before returning to the previous page. | `dash/04` |
| 2026-09-13 | **Bus budget and degradation:** ceiling of ~100 exchanges/s with thinning in priority order ("a small delay is fine, the bus is shared with the whole car, a run needs speed fast"); slowing down is allowed, dropping frames/answers silently is forbidden. | `dash/14` §2–§3 |
| 2026-09-14 | **Slow timing unit accepted (no share cap):** «Ну пусть ошибку дропаем. measure не основной кейс всё же» — when the unit holding the timing channel answers in ≥21 ms, other channels may drop to the 5 s starvation rule (`starve_after_ms`) with no share cap for the timing channel; on the board, foreground under its 25/s floor still precedes timing (`Budget::timing_yields_to_floor`). | `dash/14` §2 |
| 2026-09-14 | **No sweeps through the board:** `units --identify <unit>` (and formerly `dev survey`) is refused before opening the board link; sweeps run only over cable / exclusive `--slcan` mode with host guards. | `dash/14` §8 |
| 2026-09-14 | **No second setpoint trace on chart:** offered and declined; show actual minus specified difference text instead, reconsider only after watching boost difference on the car. | `dash/18` §7 |
| 2026-09-26 | **No flash write at speed:** a finished stopwatch run is kept in RAM (`run_pending`) and written to flash only at the next standstill **before** arming `GO` (or via explicit BLE `save`), never while driving because erasing a flash sector stalls the executor, glass, CAN, and BLE. | `dash/19` |
| 2026-09-27 | **Lever closes the stopwatch:** with `[stalk]` configured, two consecutive engaged cruise reads (or cruise/lever gate not seen open for >3 s, `stalk::STALE_CLOSE_MS`) close the stopwatch directly via `Screen::close_stopwatch` (bypassing the command queue so it never silences an alarm or blocks on settings). Applies whether opened by lever or pin button. | `dash/19` |
| 2026-09-27 | **Four fault-count answers and badge colors:** (1) gateway installation list (`22 2A26`) + `19 02 08` per unit is a once-per-boot protocol read, not label resolution; (2) bounded by `MAX_UNITS = 64` (`guard::MAX_UNITS`) and VW's block (`0x700..=0x7BF`); (3) each count exchange has its own 2 s deadline (`78`s included) and counting pauses while the stopwatch is up (extended in review to host timing channel too); (4) `?` badge shown when count fails (no list, >64 units, or no unit answered). Badge originally matched rightmost-cell colors over the page; moved into the top status strip on 2026-10-19 (`PR #28`). | `dash/20`, `dash/README.md` |
| 2026-10-19 | **Settings record schema 3:** drop stored page lists from flash settings (`vag-dash-core/src/schema.rs`) and store FNV-1a 64 `plan_id` (`vag_cli_core::dash::plan_id`) alongside brightness, active page, and last stopwatch run; keep brightness and run across plan changes, clamping out-of-range page index to 0 without marking `unsaved`. | `dash/21` |
| 2026-10-19 | **README roadmap ticks & status strip:** owner ticked off laptop-through-dash BLE, drift alarm, `faults` with ODIS text only, VCDS-only scalings, 0–100 stopwatch, and fault count as done on `README.md` (while keeping open car checks tracked in `.planning/HARDWARE-CHECKPOINTS.md`). Approved status strip layout (`Volt::StripLeft`); deferred watts readout to `dash/23`. | `todo/README.md`, `dash/23` |
| 2026-10-21 | **Reference machine default source & dash language:** owner set `[source] use = "vcds"` in `~/.vagcan/config.toml` (English fault text) and `language = "en"` in the reference car's `dash.toml` (plan `46df4dd19f9cc72c` → `30adc85bd61fec27`, later `76d4b42d0af5a787`). | `todo/README.md` |
| 2026-10-22 | **Unit names review round 1:** strip trailing protocol suffix ` UDS` from ODIS logical link names (`Dash Board`, not `Dash Board UDS`); `NAME` column in `units` is the run source's name alone, `F197` lives in its own `COMPONENT` column; built-in unit-number pairings are `01 → 7E0` and `02 → 7E1` only (removed car-specific `09`, `16`, `17`). | `todo/README.md` Next #2 |
| 2026-10-28 | **ESC `1822` removed from reference DRIVE page:** owner removed ESC longitudinal acceleration (`713:1822`) from the reference car's `dash.toml` (plan `76d4b42d0af5a787`) after observing ESC `713` go silent until ignition-off when polled at 10 Hz across startup. | `todo/README.md` Next #11 |
