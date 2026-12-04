# vagcan — build, flash and check. `just` lists the recipes.
#
# Two environment variables steer the firmware recipes:
#   VAGCAN_DASH_VIN  the car whose plan the image is built with; unset = the one car under
#                    ~/.vagcan/dash (the firmware's build.rs decides, and says so)
#   ESP_PORT         the board's serial port; unset = the one serial port with Espressif's USB
#                    vendor id (303a), as `dashsim --boards` lists them; none or several: set it
#
# `vagcan setup -v` prints, on stderr, how long each stage of the read took (`timing` lines);
# it was VAGCAN_TIMING=1 before `-v` took it over.
#
# The recipes that write or read the board need espflash: `cargo install espflash --locked`.

set shell := ["bash", "-euo", "pipefail", "-c"]

fw := "crates/dash/vag-dash-fw"
host := "research/dash/host"
roles_sweep := "research/measure/roles-sweep"
odis_dtc_dump := "research/odis-dtc/dump"

# the list of recipes
default:
    @just --list --unsorted

# ---- the firmware (crates/dash/vag-dash-fw) ----------------------------------------------

# Flags after the image name go to cargo: `--no-default-features` for a board whose BLE does not
# start, `--features bench` for the bench images (they transmit: never in a car).
_elf bin:
    @echo "${CARGO_TARGET_DIR:-target}/riscv32imc-unknown-none-elf/release/{{bin}}"

# build an image: `just fw-build`, `just fw-build dash --no-default-features`, `just fw-build oledtest`
fw-build bin="dash" *flags:
    cd {{fw}} && cargo build --release --bin {{bin}} {{flags}}

# build and flash an image (oledtest: the test picture; slcan: a plain adapter), same flags
fw-flash bin="dash" *flags: _espflash (fw-build bin flags)
    port="$(just _esp-port)" && cd {{fw}} && espflash flash --chip esp32c3 --partition-table partitions.csv --non-interactive \
        --port "$port" "$(just _elf {{bin}})"

# build, flash and stay on the board's console (Ctrl-C leaves), same flags
fw-run bin="dash" *flags: _espflash (fw-build bin flags)
    port="$(just _esp-port)" && cd {{fw}} && espflash flash --chip esp32c3 --partition-table partitions.csv --monitor \
        --port "$port" "$(just _elf {{bin}})"

# the board's console, without flashing (opening the port resets the board)
fw-monitor: _espflash
    port="$(just _esp-port)" && espflash monitor --chip esp32c3 --port "$port"

# which board is on USB: chip revision (v0.4 has no working BLE), MAC
fw-info: _espflash
    port="$(just _esp-port)" && espflash board-info --chip esp32c3 --non-interactive --port "$port" | grep -E "Chip type|MAC|Flash size"

# CI `firmware`: fmt, clippy with BLE, without it and with every feature; empty plan, no car needed
fw-check:
    cd {{fw}} && cargo fmt -- --check
    cd {{fw}} && VAGCAN_DASH_NO_CAR=1 cargo clippy --release --bins -- -D warnings
    cd {{fw}} && VAGCAN_DASH_NO_CAR=1 cargo clippy --release --bins --no-default-features -- -D warnings
    cd {{fw}} && VAGCAN_DASH_NO_CAR=1 cargo clippy --release --bins --all-features -- -D warnings

# CI `firmware`: the static-RAM budget, with and without BLE
fw-ram:
    {{fw}}/ram-budget.sh

# The bench image transmits on its own from power-on and `bench.sh` does not flash `dash` back.
# Never leave it on a board that goes into a car: `just fw-flash` after it.

# the CAN bench with the CANable: flashes a TRANSMITTING image (cantx), sniffs, says if frames arrive
bench secs="15" bin="cantx": _espflash
    research/dash/bench.sh {{secs}} {{bin}}

# ---- the laptop side ------------------------------------------------------------------------

# build vagcan (target/release/)
build:
    cargo build --release -p vag-cli

# install vagcan into ~/.cargo/bin, over whatever installed it before (an old checkout's
# `crates/vagcan` package included); extra flags go to cargo: `just install --locked`.
# Requires the dash renderer WASM build (`rustup target add wasm32-unknown-unknown`) so
# `vagcan dev dash edit` never ships with an empty embedded WASM payload.
# The stopwatch is `vagcan measure`; a `vagcan-measure` an earlier install left there is
# removed by `cargo uninstall vag-cli-measure`.
install *args:
    VAGCAN_DASH_WASM_REQUIRED=1 cargo install --force --path crates/cli/vag-cli {{args}}

# run vagcan from the checkout: `just vagcan info`, `just vagcan watch --device /dev/cu.usbmodem1101`
vagcan *args:
    cargo run --release -q -p vag-cli -- {{args}}

# the dash plan for a car, offline (~/.vagcan/dash/<VIN>/plan.json and plan.rs): `just plan <VIN>`
plan vin:
    cargo run --release -q -p vag-cli -- dev dash build {{vin}}

# dashcfg, the board's settings over BLE (from Terminal.app: macOS refuses BLE to an agent's shell)
dashcfg *args:
    cargo run --release -q -p vag-dash-cfg -- {{args}}

# a bench-rig tool from research/dash/host: `just host dashsim`, `just host benchecu --bench …`
host bin *args:
    cd {{host}} && cargo run --release -q --bin {{bin}} -- {{args}}

# the board's screen in this terminal, over USB
dashsim *args:
    cd {{host}} && cargo run --release -q --bin dashsim -- {{args}}

# render animated terminal demos into docs/assets/demos/ via Charm VHS + vag-uds-sim + img2webp.
# Local-only (requires `vhs`, `ffmpeg`, `img2webp`; never run in `just check` or CI).
# Env overrides for real-car recordings: VAGCAN_DEMO_DEVICE, VAGCAN_DEMO_CAR, VAGCAN_DEMO_HOME.
demos *names:
    docs/demos/run-demos.sh {{names}}

# ---- checks: each recipe is one CI job, so a green `just check` is a green CI ------------------

# rustfmt everywhere: the workspace, the bench crate, the firmware, and host research crates
fmt:
    cargo fmt --all
    cd {{host}} && cargo fmt
    cd {{fw}} && cargo fmt
    cd {{roles_sweep}} && cargo fmt
    cd {{odis_dtc_dump}} && cargo fmt

# CI `fmt`: the workspace is rustfmt-clean
fmt-check:
    cargo fmt --all -- --check

# CI `clippy`: the workspace, tests and examples included
clippy:
    cargo clippy --workspace --all-targets -- -D warnings

# CI `test`: the workspace's tests, and the dash renderer compiled for the browser's page — a
# renderer that does not build for wasm fails here (needs `rustup target add wasm32-unknown-unknown`)
test:
    VAGCAN_DASH_WASM_REQUIRED=1 cargo test --workspace

# CI `e2e`: the commands as a person runs them, against the virtual car (`tests/e2e/`,
# docs/virtual-car.md). Builds the vagcan `just install` would — a `cargo test` build is a test
# build and says so on every run — and copies it aside before the test target is built, which
# puts a test build back in its place. Extra args go to the test: `just e2e trycmd=units`.
e2e *args:
    #!/usr/bin/env bash
    set -euo pipefail
    target="${CARGO_TARGET_DIR:-target}"
    # Absolute: the test runs from its crate's directory, where a relative path means another.
    case "$target" in /*) ;; *) target="$PWD/$target" ;; esac
    cargo build -p vag-cli --bin vagcan
    mkdir -p "$target/e2e"
    cp "$target/debug/vagcan" "$target/e2e/vagcan"
    VAGCAN_E2E_BIN="$target/e2e/vagcan" cargo test -p vag-cli --test e2e -- e2e {{args}}

# rewrite what the e2e cases expect with what the commands print now; read the diff after
e2e-bless *args:
    TRYCMD=overwrite just e2e {{args}}

# CI `no-std`: the workspace crates the board links, without `std`, for the board's target
# (`vag-dash-core` brings `vag-dash-render` with it)
no-std:
    cargo check -p vag-uds-transport --no-default-features --target riscv32imc-unknown-none-elf
    cargo check -p vag-uds-client --no-default-features --target riscv32imc-unknown-none-elf
    cargo check -p vag-uds-can --no-default-features --target riscv32imc-unknown-none-elf
    cargo check -p vag-dash-core --target riscv32imc-unknown-none-elf

# CI `bench-host`: the bench crate outside the workspace (fmt, clippy, tests)
host-check:
    cd {{host}} && cargo fmt -- --check
    cd {{host}} && cargo clippy --all-targets -- -D warnings
    cd {{host}} && cargo test

# CI `research`: host research crates outside the workspace (explicit paths, never globbed)
research-check:
    cd {{roles_sweep}} && cargo fmt -- --check
    cd {{roles_sweep}} && cargo clippy --all-targets -- -D warnings
    cd {{roles_sweep}} && cargo test
    cd {{odis_dtc_dump}} && cargo fmt -- --check
    cd {{odis_dtc_dump}} && cargo clippy --all-targets -- -D warnings
    cd {{odis_dtc_dump}} && cargo test

# CI `dead-code`: --workspace, never --all-targets (AGENTS.md); fails on a dead symbol in crates/
dead-code:
    #!/usr/bin/env bash
    set -euo pipefail
    log="$(RUSTFLAGS='--force-warn dead_code' cargo check --workspace 2>&1 | tee /dev/stderr)"
    # --force-warn lints every dependency too; only a warning pointing into crates/ counts
    if grep -E -A2 'never (used|read|constructed)' <<<"$log" | grep -qE '^\s*-->\s.*crates/'; then
        echo "dead code in a workspace crate: a symbol nobody calls. If it was written to be called, the fix is the missing call site, not deletion (AGENTS.md)." >&2
        exit 1
    fi

# everything CI checks, in CI's jobs: workspace, e2e, no-std, bench crate, research crates, firmware, dead code
check: fmt-check clippy test e2e no-std host-check research-check fw-check fw-ram dead-code

# ---- helpers --------------------------------------------------------------------------------

# the board's serial port: ESP_PORT, or the one port with Espressif's USB vendor id
_esp-port:
    #!/usr/bin/env bash
    set -euo pipefail
    if [ -n "${ESP_PORT:-}" ]; then echo "$ESP_PORT"; exit 0; fi
    # By the USB vendor id the system reports, opening no port. Never by name: a CANable is a
    # usbmodem too, and a guess that misses writes the dash image onto it.
    boards="$(cd {{host}} && cargo run --release -q --bin dashsim -- --boards)"
    case "$(grep -c . <<<"$boards" || true)" in
        1) echo "$boards" ;;
        0)
            echo "no ESP32 board on USB: plug it in (USB before external power); a board that comes and goes: hold BOOT, tap RESET." >&2
            echo "To name its port yourself: ESP_PORT=<port> just fw-flash" >&2
            exit 1 ;;
        *)
            echo "several ESP32 boards on USB; name one: ESP_PORT=<port> just fw-flash" >&2
            sed 's/^/  /' <<<"$boards" >&2
            exit 1 ;;
    esac

# espflash writes and reads the board; without it, say how to install it
_espflash:
    @command -v espflash >/dev/null || { echo "espflash is not installed. Install it: cargo install espflash --locked" >&2; exit 1; }
