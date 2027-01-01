# Hardware Checkpoints

**Migrated:** 2026-12-04
**Provenance:** Consolidated from all 17 retired `todo/` files (`todo/README.md`, `todo/dash/{04,06,14,15,17,18,19,20,22,23}`, `todo/label-lookup/04`). Every unverified bench and vehicle item is listed below; run car items strictly per `AGENTS.md` safety rules (one tester on the bus at a time, sweeps parked & cable-only, never provoke faults).

## Current Hardware Baseline

- **Board in the car (rev v1.1):** running `dash` with BLE from `4db21f6` (`master`), flashed `2026-10-28` 19:47 UTC, plan `30adc85bd61fec27`. `ef3a050`'s answer window (500 ms to start, N_Cr per consecutive frame) was verified the same evening on `746` and `773` fault lists (126 and 169 codes, 748 and 979 ms).
- **Pending plan (built, not yet flashed):** `76d4b42d0af5a787` (`2026-10-28`) — ESC `713:1822` removed from the DRIVE page pending the silence investigation below.
- **Earlier flashed reference images:** `6d7406a` (PR #59, `2026-10-22` 14:20 UTC — SERVICE page `714` ESI, no RPM chart, BLE active); `f58678c` (PR #56, `2026-10-21` 20:13 UTC — VCDS plan, 6 pages, English labels, #41 `F187` retry fix, #33 exchange count, #34 core); `451e3b5` (PR #31, `2026-10-19` 21:21 UTC).
- **OLED wiring standard (`365c21e`, `2026-10-03`):** SCLK `GPIO10`, SDIN `GPIO8` (blue LED pin), D/C `GPIO0`, CS `GPIO20`, RES `GPIO21`. SSD1322 4SPI (`R6 → R5`), powered from `5V`.
- **Spare / bench boards:** rev v0.4 board wired to the same standard (`2026-10-03`), runs `dash --no-default-features` (no BLE — rev v0.4 BLE hang). Bench board transceiver runs from 5 V (broken 3V3 trace; expendable — unplug if it acts up in a car).
- **Ports (reference laptop):** `B` = board (`/dev/cu.usbmodem1101`), `C` = CANable (`/dev/cu.usbmodem206E37A148451`). Note: BLE tools run from Terminal.app on macOS (`open -a Terminal <script>.command`) so TCC grants Bluetooth access.

---

## Bench Checkpoints (No Car Needed)

- [ ] **Pin buttons (`[[button]]` on GPIO 3/4/5)** (`dash/19` item 7, `2026-09-27`): Wire a button from GPIO 3 (and 4, 5) to GND (active-low internal pull-up), configure `[[button]]` with `action = "next" | "previous" | "stopwatch"`, build, and flash. Verify each press logs `GPIO3: page N of M`, 10 ms debounce / 250 ms cooldown holds, holding emits one press (no repeat), `next`/`previous` are ignored while the stopwatch page is up, and BOOT (`GPIO9`) does nothing.
- [ ] **Enclosure round 3 follow-up print & mechanical fit** (`dash/15`, `2026-10-03`): Print CAD `9554fc9` / `44c19c7` from `~/CAD/projects/vagcan/` (0.4 mm socket rim in the wall in front of the socket, ESP clip +0.5 mm further off board, face teeth 0.7 mm). Verify every board snaps in cleanly and stays put when shaken upside down, the 3 mm smoked acrylic faceplate seats cleanly, and the USB-C plug clears the closed housing.
- [ ] **Screen orientation (`turned`) once housing settles** (`dash/22`, `2026-09-30`): Confirm after fitting the display into the round 3 enclosure whether `start(.., turned)` stays `false` or needs `true` / a `dash.toml` key.
- [ ] **USB unplug in adapter mode (`--slcan`)** (`dash/17` §2 item 8, `2026-09-14`/`2026-09-22` — 12 V bench supply or car so unplugging USB does not reset the board): Enter Mode 2 (`vagcan --slcan`), channel open on a busy bus, pull the USB cable → board returns to `mode=panel` within ~0.2 s and BLE requests are not refused.
- [ ] **Busy-port error message** (`dash/17` §3): Hold the board's serial port open in another process and verify `vagcan` reports the busy-port message cleanly.
- [ ] **Rev v1.1 board USB enumeration recovery** (`dash/22`, `2026-10-03`): The rev v1.1 board stopped enumerating on macOS USB (takes power; device absent or vanishes in ~1 s). Try holding BOOT (`GPIO9`) through RESET to test ROM download mode and diagnose the USB failure.

---

## Reference-Car Checkpoints (Vehicle Needed)

### Flashed Firmware, Strip & Bus Timing

- [x] **Drive check of `f58678c` / `4db21f6` — status strip & per-channel alarms on hardware** (confirmed working on car, 2026-12-05).
- [ ] **Capture real `exch=` / `exch_ms=` to calibrate bus-time estimate** (`todo/README.md` #8, `dash/24`, `2026-10-20`): Run `dashcfg state` after a drive (and inspect USB console per-unit rates) to record the car's actual `exch=…/s exch_ms=…` and replace the placeholder 34 ms upper-bound constant in `crates/cli/vag-cli-core/src/dash/bus_time.rs`.
- [ ] **Real panel poll rate with armed alarms** (`dash/06` #6): Measure the actual panel refresh rate under the real page + armed alarm set to confirm chart time-window width (`190 px`).

### ESC (`713`) Silence Investigation

- [ ] **ESC (`713`) silence root-cause tests** (`todo/README.md` #11, `2026-10-28`): On `2026-10-28`, ESC `713` stopped answering **all** UDS services (`22`, `19`, via board and `--slcan` with 2 s wait) ~10–60 s after ignition-on near the startup buzz when polled on `1822` at 10 Hz, staying silent until ignition had been off ~1 min (`712`, `715`, `70C` kept answering; plugging board in after the buzz showed values briefly then went silent ~15 s later; a 3-min `watch --did 713:1822 --hz 10` across ignition cycle got zero answers). Already ruled out: `22 02BD`, `22 F187` (16 reads answered), `19 02 FF` alone, engine running vs off, board reboot. Run the two untried tests:
  1. Leave the car ignition-on for several minutes with **no tester** on the bus, then send a single read to `713`.
  2. Capture `77D` listen-only (`vagcan --slcan dev sniff`) across the ignition-on startup buzz.
  *(Flash pending plan `76d4b42d0af5a787` with `713:1822` removed from DRIVE in the meantime.)*

### Diagnostics Commands (`adaptations`, `faults`, `sensors`, `watch`, `measure`)

- [x] **`vagcan adaptations` on the car** (confirmed working on car, 2026-12-05).
- [x] **Freeze frames under `vagcan faults -v`** (confirmed working on car, 2026-12-05).
- [ ] **`sensors --unit <unit>` guard off `7E0`–`7E7`** (`todo/README.md`, PR #44, `2026-10-21`): Verify guarded behavior on a unit outside `7E0`–`7E7` (parked, cable only; refuses through dash board without `--slcan`; refuses when speed is moving or unknown).
- [ ] **Ctrl-C (`SIGINT`) on a live adapter** (`todo/README.md`, PR #48, `2026-10-21`): Verify Ctrl-C terminates long-running live commands (`watch`, `measure`, `dev sniff`) cleanly on a real adapter with no timer panic on exit (`research/tools/sigint.py` live check).
- [ ] **`watch` and `measure` across all 15 units** (`todo/README.md` #19): Verify live coverage across all 15 units of the reference car (previously checked against catalog files only).
- [ ] **Reverse-gear code discrepancy (`0x0C` vs `7`)** (`todo/README.md` #18): `catalog.rs` records `0x0C` while ODIS declares `7`. Engage reverse and read `7E0:210F` and `7E1:3816`.
- [ ] **Cluster `22D2` bit width (9 bits vs 16 bits)** (`label-lookup/04` item 11, `2026-09-28`): VCDS declares 9 bits while the proven row reads 16 bits. Drive through the speed range where the 9th bit flips to settle width.

### Lever, Stopwatch & Standstill (`dash/14`, `dash/19`, `dash/26`)

- [ ] **0–100 stopwatch run compared against `vagcan measure --ble`** (`dash/19` item 4, `2026-09-27`/`2026-09-30`): Start `vagcan measure --ble` **first**, then press LIMIT (once the board's stopwatch arms, it holds the single timing channel and rejects `measure --ble`). **Never attach a second adapter (CANable) while the board polls.** Compare 0–60 and 0–100 times from `02:IDE00075` (`F40D`); optionally log `vagcan watch --did "02:380B,F40D" --out launch.csv` to check whether `F40D` lags `380B`.
- [ ] **Stopwatch run saved at standstill before `GO` and across power cycle** (`dash/19` item 5, `2026-09-27`): Stop after a finished run with the stopwatch page still open; after 1 s standstill verify USB logs `stopwatch: the run is saved` **before** `stopwatch: armed` (`GO`), and confirm the times survive a power cycle.
- [ ] **Cruise rocker `+` / `−` ladder transitions never trigger LIMIT or reverse page** (`dash/19` item 6, `2026-09-27`): With cruise OFF, press and release `+` and `−` a dozen times each (quickly and slowly); verify releasing through LIMIT's band (`146–181`) never logs `lever: the stopwatch`, and releasing `+` through `−`'s band (`111–145`) never turns the page back.
- [ ] **Cruise CANCEL gate safety probe (optional)** (`dash/14` §6a, `2026-09-26`): Parked (if set speed can be latched): switch cruise ON, set, push CANCEL, press `+` (`RES`) standing still, monitor `7E0:203C,4383,2018` to test whether `+` after CANCEL resumes speed. Default gate remains `OFF` alone.
- [ ] **Standstill source candidates (`70A:25E0`, `01:414B`)** (`todo/README.md` #12, `dash/26`): Run `vagcan watch --did 70A:25E0,01:414B` while stopping and moving off and compare parking-aid standstill state and engine stop counter against gearbox speed `0` to judge whether either warrants a `[standstill]` source.

### Alarms & Setpoint Drift (`dash/04`, `dash/06`, `dash/18`)

- [ ] **Knock retard alarm (`200A`–`200D`), 400 ms blink, and replay recording** (`dash/04`, `dash/06` #3, `2026-09-26`/`2026-10-19`): Confirm `200A`–`200D` sign (negative under load) and −6.0 / −4.5 trip/off thresholds on a drive; verify cell-only 400 ms blink while firing, steady inversion through the 2.5 s hold, and silence via lever/button. Record a drive with `vagcan watch --out` including `200A`–`200D` and replay it with `vagcan dev recording dash <VIN> --log drive.csv`.
- [ ] **Misfire window (`291D`–`2920`) rolling vs latching & idle baseline** (`dash/04`, `dash/06` #3): Confirm `291D`–`2920` answer, observe idle baseline and whether the per-1000-rev counter rolls or latches, and tune trip/off thresholds (`5/3` vs `20/10`).
- [ ] **Boost setpoint difference & drift alarm on a real pull** (`dash/18`, `2026-09-15`): Watch `202A` actual vs `2029` specified difference on a full-throttle pull and tune `drift_percent`, `drift_off_percent`, `drift_hold_ms`, and `drift_min_setpoint` (currently 10% / 5% / 2000 ms / 1.3 bar).

### Board Links, Moving-Car Guard & ESC Wheel Speeds (`dash/17` §4)

- [ ] **Laptop over USB cable through dash board (`--device B`) and `dashsim B`** (`dash/17` §4, `2026-09-14`): Plug USB before OBD power; verify `vagcan info --device B`, `watch --device B --hz 10` (panel keeps updating at 25/s floor), `measure --device B` (note timing channel rate), `vagcan --slcan dev sniff --device B` (check 512-line ring drop count), and `dashsim B` on live car traffic (zero `[bad frame]`). Also verify BLE `faults` keeps the panel updating and the acceptance filter drops no answers under live engine traffic.
- [ ] **BLE moving-car guard (`bleuds`)** (`dash/17` §4, `2026-09-14`): Run `bleuds 7E0 7E8 1003` (1) standing → forwarded after one `22 F40D` read; (2) while rolling → refused (`"moving"` with speed); (3) ignition off with board powered → refused (no speed answer counts as moving).
- [ ] **CANable (`--device C`) `discard_queued` sweep on car traffic** (`dash/17` §4): Run `vagcan info --device C` and `watch --device C` on busy bus and verify the 5 ms stale-answer sweep does not slow commands.
- [ ] **ESC wheel speeds (`713:1800..1803`) + `1822` launch check** (`dash/17` §4, `dash/14` §6 — after ESC `713` silence is resolved): Run `vagcan watch --did 713:1822,1800,1801,1802,1803` parked (verify all 5 answer), rolling through a tight turn (identify wheel indices), record ESC response spacing, and log with `7E1:380B` through a launch to compare non-driven rear wheel speed vs `380B` for wheelspin and `1822` step at launch.

### On-Board Fault Count (`dash/20` Car Checks 1–6)

- [ ] **Fault count total & mask `08` vs `FF` parity** (`dash/20` check 1, `2026-09-27`): On the same car and ignition cycle, compare board `faults=` / `failing=` against `vagcan faults` last line, accounting for `776`/`777` (skipped as shared IDs on board, asked on laptop). Any other mismatch indicates a unit treats mask `08` differently from `FF`.
- [ ] **Fault count timing, panel continuity, skipped units, concurrent BLE, and NRC `21` observation** (`dash/20` checks 2–6, `2026-09-27`):
  - Check USB log duration (`faults: … counted in X.X s`), verify panel cells keep updating without dashing, and watch for `refused, NRC 21` right after `asked for time (78)`.
  - Compare skipped/not-counted units against `vagcan units` (`776`/`777` skipped, no ID past `795`).
  - Run `vagcan info --device ble` while the boot fault count is in progress and confirm completion.
  - Observe inverted failing-now badge only if the car naturally has an active fault (never provoke one).
  - Note whether any VAG unit answers NRC `21` to a second request while sending `78` for `19` (informs whether planner should back off on NRC `21`).

### Open Car-Only Channel Questions (`dash/06`, `dash/23`)

- [ ] **Max DIDs per `0x22` request on `7E0` and `7E1`** (`dash/06` #1): Measure maximum batched DID count accepted by engine `7E0` and gearbox `7E1` separately (planner defaults to 8 on cable / 4 over BLE and falls back to single on NRC `13`/`14`).
- [ ] **Clutch slip speed `0x4E60` (`IDE10634`) live check** (`dash/06` #2): Verify whether engine `0x4E60` answers and tracks `206E - 380A` during shifts.
- [ ] **Boost display convention (owner decision)** (`dash/06` #4, `dash/13` D1): Confirmed absolute (`0.99 bar` at idle, `2026-09-13`); decide whether the panel shows absolute pressure or gauge pressure (`202A - 1.0` or ambient `F433`).
- [ ] **Gearbox clutch temperatures (`02:102A,102B,102C`) & DQ200 live temperature check** (`todo/README.md` #13, `dash/06` #5): Run `vagcan watch --did 02:102A,102B,102C` at idle and after several launches to check whether they answer (outside August survey pages) and move; if live, candidate 250/200 alarm (`research/dash/alarm-thresholds.md`). Confirm whether any live DQ200 clutch temperature exists alongside mechatronic `028D` (note `IDE80032` appears only in snapshots).
- [ ] **Gateway electrical currents (`710:2A09,2A1C,122A`) for strip wattage** (`dash/23`, `todo/README.md` #20, `2026-10-19`): Run `vagcan watch --did 710:2A09,2A1C` (and check `710:122A` `EM_electrical_system_current` and `2A0C` SoC) parked, engine off and running with loads switched on/off (lights, fan, rear heater) to determine battery-current sign, scaling factors, update rate, and whether `122A` already reports net consumption.

### Android Auto (`v0.5`)

- [ ] **Real-vehicle head-unit smoke test of `dev.vagcan.dash` (`AAPOC-03`, `2026-12-31`)**: Already verified on Pixel 9 Pro (Android 17 / AA `18.2.664664`) via `just aa-install` (`installer=com.android.vending`) and live DHU 2.0 (`59.1 FPS · HW`, `800 × 400 · 160 dpi`, Coolwalk split-screen alongside Spotify, 0 crashes). Plug Pixel 9 Pro into the car head unit, launch **vagcan** from Android Auto, and record the head unit's native `width × height`, DPI, FPS, and `HW`/`SW` mode (and optionally test `just aa-install plain`).
- [ ] **ESP32-C3 BLE ride-along batching & automatic quiet-OLED check (`FWBLE-01..03`, `2026-12-31`)**: Flash updated `dash` (`just fw-flash`) on ESP32-C3 and verify from `Terminal.app`: (1) `just dashcfg state` stays `mode=panel` (one-shot BLE does not engage quiet-OLED); (2) multi-rate BLE telemetry session (`watch --ble` / `bleuds` with 1 fast + ≥1 slower sub) switches OLED & `dashsim` immediately to `BLE HOST` showing `N sub(s)  X exch/s`, `ble Y rdg/s · Z ntf/s` (`ntf/s < rdg/s`), and `panel paused`, with `dashcfg state` reporting `mode=ble-host`; (3) buttons/stalk are ignored on `BLE HOST`; (4) disconnecting/unsubscribing restores OLED panel pages cleanly; (5) refused `Subscribe` (`period_ms < 20`) or disallowed write services never engage `BLE HOST`.
- [ ] **Pixel 9 Pro ↔ ESP32-C3 live BLE NUS telemetry & clean disconnect (`BLEAPP-02..04`, `2026-12-31`)**: Offline LAN QR profile import (`/profile/<VIN>?t=<6-hex>` + `X-Vagcan-Sha256`), 16 KB `.so` + JNA native loading, and 4-tab Compose UI already verified live on Pixel 9 Pro (Android 17). With ESP32-C3 powered on bench or in car: (1) tap Connect / Select board (`vagcan-dash`) and verify `Connected`, `MTU >= 247`, `HelloReply`, and `Quiet OLED` active; (2) verify ESP32-C3 OLED enters `BLE HOST`; (3) verify Live tab page switching + read-only Faults (`0x19`) scan; (4) close app / tap Disconnect and confirm FGS clears within ~15 s and ESP32-C3 restores normal OLED pages & BLE advertising.
- [ ] **Android Auto full telemetry, alarms, stopwatch & faults in-car drive (`AAUI-01..05`, `2026-12-31`)**: Live Jetpack Compose Virtual Cockpit UI (`DRIVE`, `TEMPERATURES`, `IGNITION TIMING ANGLE`, `MISFIRE`, `BRAKES`, `SERVICE`, `0–100` stopwatch, read-only `ECU Faults`, alarm takeover + `Dismiss`/`Faults` strip, Coolwalk split-screen + fullscreen) verified on Pixel 9 Pro + macOS DHU 2.0 (`dhu-approved`). After flashing updated ESP32-C3 firmware (`just fw-flash` from `feat/android-auto`): (1) plug Pixel 9 Pro into the car head unit and verify automatic BLE connect + `BLE HOST` quiet OLED; (2) verify smooth 60 fps updates across 20 Hz batched pages (`DRIVE`, `IGNITION TIMING ANGLE`, `BRAKES`), `SPEC · DRIFT` boost tracking, and single-write BLE RX page switching; (3) test `0–100` `Priority::Timing` launch using ESP32 `at_ms` timestamps; (4) run read-only `Faults` scan (`0x19 02 08`) and verify decoded ECU names + descriptions; (5) unplug/exit Android Auto and confirm clean BLE disconnect and automatic ESP32 OLED recovery.
