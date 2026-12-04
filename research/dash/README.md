# research / dash — the ESP32 board, from the laptop's side

Recon tooling for the dash subsystem (`ARCHITECTURE.md` "The dash" /
`.planning/HARDWARE-CHECKPOINTS.md`). What was proven on the hardware, and the
landmines found doing it, is in [`research/dash/can-bring-up.md`](can-bring-up.md)
(C3 bring-up record; original recon task retired to git history).

The CAN side's own bring-up — what the first run on the car said, what has been
proven good and what has not — is [`can-bring-up.md`](can-bring-up.md).

## `bleecho`

Scans for BLE devices, lets you pick one from the listing, and drops into an
echo session over the Nordic UART Service: what you type is written to the
device, what it notifies back is printed.

```
cargo run --release --manifest-path research/dash/host/Cargo.toml --bin bleecho
```

It is **not a workspace member**, deliberately. `btleplug` binds CoreBluetooth
on macOS and needs dbus/BlueZ headers on Linux; as a member those would land on
the critical path of `cargo build --workspace` and of CI, for a tool the product
does not link. The root manifest lists it under `exclude`.

Two things it exists to answer, both of which it has:

- **can a laptop reach the board from Rust** — yes, and with the same crate
  `vagcan` would use if BLE ever becomes a transport;
- **how much fits in one exchange** — macOS negotiates ATT MTU 251, so 248
  bytes are usable per write. The real ceiling is the *characteristic's*
  storage on the device: exceed it and the server answers ATT `Invalid Offset`
  (0x07) rather than truncating, which is the failure mode you want.

It reads stdin once, in `main`, and passes the reader down. Two `BufReader`s
over one stdin silently eat each other's input — the first buffers everything
available and discards the remainder when dropped, so the second sees EOF. That
does not reproduce interactively, only through a pipe.

The firmware it talks to is `crates/dash/vag-dash-fw`: in this repository, but not a
workspace member, because it is `no_std` on `riscv32imc-unknown-none-elf` with its own
`build-std` configuration and would not survive inside the workspace. Build it from its
own directory.

## `dashsim`

Be the panel and the buttons, so the board can be the device: draws the
256×64 frames the board sends over its USB serial in the terminal (half blocks
or braille, by window width) and sends `BTN S` / `BTN L` back for space and
`l`. Same crate as `bleecho` (`research/dash/host`), same reason it is not a
workspace member.

```
cargo run --release --manifest-path research/dash/host/Cargo.toml --bin dashsim
```

With no port it opens the one port under Espressif's USB vendor id (`303a`) —
not the first `usbmodem`, which on a desk with a CANable is the CANable — and
says so when there is none or several. The status line names the port it
opened. `--help` for the rest.

**One press is one press.** A held key auto-repeats, and on 2026-09-13 every
repeat went down the wire — one keystroke, a dozen page turns. Where the
terminal speaks the kitty keyboard protocol (kitty, WezTerm, foot, Ghostty,
iTerm2 3.5+) `dashsim` asks it to report repeats
(`PushKeyboardEnhancementFlags(REPORT_EVENT_TYPES)`) and drops them; where it
does not (Terminal.app) a second press inside 250 ms — the board's own
`PRESS_GAP_MS` — is taken for a repeat. The footer says which of the two is in
force. The board gates by the same number on its side, so neither end can
reproduce the burst alone.

## Which car an image is built for

Every firmware image links one car's plan, chosen when `build.rs` runs:

- `VAGCAN_DASH_VIN=<VIN>` names the car;
- unset, the build takes the one car under `~/.vagcan/dash/` and prints which — this is
  what `bench.sh` gets — and stops if there are none or several;
- `VAGCAN_DASH_NO_CAR=1` builds an empty plan, for CI with no `~/.vagcan/`. **Never
  flash it.**

`vagcan dev dash build --help` describes the plan input.

## Bench tools — which may see a car and which may not

All in `crates/dash/vag-dash-fw/src/bin/`; the rule is whether the image ever
drives the pair. Anything that does is bench only, because a car's units log
what they see — and it is built only with `--features bench`
(`cargo build --release --features bench --bin cantx`), so a plain build of the
firmware cannot produce one.

| tool | does | car? |
|---|---|---|
| `rxwatch` | listen-only frame counter, ids per second; `--features ack` switches it to Normal mode | **yes** — acknowledges nothing; with `ack` it acknowledges but still sends no frame, which is the car test after the transceiver fix |
| `cantest` | UDS round trip through the chip's own loopback | no — transmits |
| `cantx` | hammers one `7E0` request, prints `TEC` | no — transmits |
| `rxprobe` | drives `D`, reads `R`: idle, echo, edge timing | no — holds a DC level |
| `slcan` | the board as a CAN adapter: slcan on the USB console, `vagcan --device` drives it like the CANable | **yes** — it is the adapter; it puts on the bus only what `vagcan` asks, which the allowlist bounds. `can-bring-up.md` §9 |

`bench.sh` (here) flashes a transmitter and sniffs on the CANable in one
command; `can-bring-up.md` §5.3 says how to read its verdict. It leaves the
board running the bench image and says so as its last line: reflash `dash` or
`slcan` before the board goes anywhere near a car.

`usbflood.py` (here) floods the `dash` image's USB cable with 4095-byte framed
requests for the USB 4095-byte flood stress check (`.planning/HARDWARE-CHECKPOINTS.md`);
its docstring says what it takes and writes. It found three faults on 2026-09-22
(`can-bring-up.md` §9.14).

## References

Datasheets the dash hardware is read against. Cited by part and section rather
than quoted, so the numbers in this directory can be checked without guessing
which revision they came from.

- **SN65HVD230** — the CAN transceiver on the board, marked `VP230`.
  [SLOS346O, TI, rev. April 2018](https://www.ti.com/lit/ds/symlink/sn65hvd230.pdf).
  The sections this project leans on: §6 the `VP230`/`VP231`/`VP232` marking
  table, §7 the pinout (`1 D`, `2 GND`, `3 V_CC`, `4 R`, `5 V_ref`, `6 CANL`,
  `7 CANH`, `8 R_S`) and the three `R_S` modes, §8.3 the 0.75·V_CC standby
  threshold, §8.6 the receiver's 2.4 V `V_OH` floor, §8.7 the slope-control slew
  rates, §8.9 the driver-to-receiver loop delay.
- **ESP32-C3 SuperMini** — the board itself.
  [Vendor datasheet, espboards.net](https://cdn.espboards.net/boards/esp32-c3-super-mini/docs/datasheet.pdf).
  The pin map (with USB-C at the bottom the left row is `0, 1, 2, 3, 4, 3.3, G,
  5V` top to bottom, which is the order `frame/wiring.py` draws), `GPIO8` as the
  blue LED, `GPIO9` as BOOT, and the warning that USB and external power are
  mutually exclusive.
