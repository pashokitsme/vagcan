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

# build all dash host bench-rig binaries (dashsim, benchecu, bleuds, bleecho, bleadv)
host-build:
    cargo build --release -p vag-dash-host

# run a dash host bench-rig binary: `just host dashsim`, `just host benchecu --bench …`
host bin *args:
    cargo run --release -q -p vag-dash-host --bin {{bin}} -- {{args}}

# the board's screen in this terminal, over USB
dashsim *args:
    cargo run --release -q -p vag-dash-host --bin dashsim -- {{args}}

# render animated terminal demos into docs/assets/demos/ via Charm VHS + vag-uds-sim + img2webp.
# Local-only (requires `vhs`, `ffmpeg`, `img2webp`; never run in `just check` or CI).
# Env overrides for real-car recordings: VAGCAN_DEMO_DEVICE, VAGCAN_DEMO_CAR, VAGCAN_DEMO_HOME.
demos *names:
    docs/demos/run-demos.sh {{names}}

# ---- Android Auto (apps/android) ------------------------------------------------------------

aa_dir := "apps/android"
aa_apk := "apps/android/app/build/outputs/apk/debug/app-debug.apk"
aa_release_apk := "apps/android/app/build/outputs/apk/release/app-release.apk"
aa_pkg := "dev.vagcan.dash"
aa_ndk_ver := "28.2.13676358"
aa_cargo_ndk_ver := "4.1.2"
aa_jni_dir := "apps/android/app/src/main/jniLibs"
aa_uniffi_out := "apps/android/app/src/generated/uniffi/kotlin"

# resolve JDK 21 (default system JDK on macOS may be 26+, which Gradle 8.13 does not support)
_aa-java:
    #!/usr/bin/env bash
    set -euo pipefail
    if [ -n "${VAGCAN_AA_JAVA_HOME:-}" ]; then echo "$VAGCAN_AA_JAVA_HOME"; exit 0; fi
    if [ -x /usr/libexec/java_home ]; then
        /usr/libexec/java_home -v 21 && exit 0
        echo "error: OpenJDK 21 not found. Install Temurin 21 or set VAGCAN_AA_JAVA_HOME." >&2
        exit 1
    elif [ -n "${JAVA_HOME:-}" ]; then
        echo "$JAVA_HOME"
    else
        echo "error: OpenJDK 21 not found. Install Temurin 21 or set VAGCAN_AA_JAVA_HOME." >&2
        exit 1
    fi

# resolve Android SDK root
_aa-sdk:
    #!/usr/bin/env bash
    set -euo pipefail
    for candidate in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" /opt/homebrew/share/android-commandlinetools "$HOME/Library/Android/sdk"; do
        if [ -n "$candidate" ] && [ -d "$candidate/platforms" ]; then
            echo "$candidate"
            exit 0
        fi
    done
    echo "error: Android SDK not found. Set ANDROID_HOME or install android-commandlinetools." >&2
    exit 1

# resolve or auto-provision Android NDK r28 (16 KB ELF alignment by default)
_aa-ndk:
    #!/usr/bin/env bash
    set -euo pipefail
    if [ -n "${ANDROID_NDK_HOME:-}" ] && [ -d "$ANDROID_NDK_HOME" ]; then
        echo "$ANDROID_NDK_HOME"
        exit 0
    fi
    sdk_root="$(just _aa-sdk)"
    ndk_dir="${sdk_root}/ndk/{{aa_ndk_ver}}"
    if [ ! -d "$ndk_dir" ]; then
        java_home="$(just _aa-java)"
        sdkmanager_bin="${sdk_root}/cmdline-tools/latest/bin/sdkmanager"
        if [ ! -x "$sdkmanager_bin" ]; then
            sdkmanager_bin="$(command -v sdkmanager || true)"
        fi
        if [ -z "$sdkmanager_bin" ] || [ ! -x "$sdkmanager_bin" ]; then
            echo "error: sdkmanager not found in ${sdk_root}/cmdline-tools/latest/bin or PATH." >&2
            exit 1
        fi
        echo "Installing Android NDK {{aa_ndk_ver}}..." >&2
        { yes || true; } | JAVA_HOME="$java_home" "$sdkmanager_bin" --sdk_root="$sdk_root" "ndk;{{aa_ndk_ver}}" >&2
        if [ ! -d "$ndk_dir" ]; then
            echo "error: Android NDK not found at ${ndk_dir} after sdkmanager install." >&2
            exit 1
        fi
    fi
    echo "$ndk_dir"

# cross-compile vag-mobile-core (arm64-v8a, 16 KB ELF aligned) and generate Kotlin UniFFI bindings
aa-rust:
    #!/usr/bin/env bash
    set -euo pipefail
    if ! command -v cargo-ndk >/dev/null 2>&1; then
        echo "Installing cargo-ndk {{aa_cargo_ndk_ver}}..." >&2
        cargo install cargo-ndk --version "{{aa_cargo_ndk_ver}}" --locked
    fi
    if ! rustup target list --installed | grep -qx 'aarch64-linux-android'; then
        rustup target add aarch64-linux-android
    fi
    ndk_home="$(just _aa-ndk)"
    ANDROID_NDK_HOME="$ndk_home" ANDROID_NDK_ROOT="$ndk_home" cargo ndk -t arm64-v8a --platform 29 -o "{{aa_jni_dir}}" build --release -p vag-mobile-core --lib
    rm -rf "{{aa_uniffi_out}}"
    mkdir -p "{{aa_uniffi_out}}"
    cargo run --release -q -p vag-mobile-core --features bindgen --bin uniffi-bindgen -- \
        generate --no-format --library "{{aa_jni_dir}}/arm64-v8a/libvag_mobile_core.so" \
        --language kotlin --out-dir "{{aa_uniffi_out}}" --config crates/mobile/vag-mobile-core/uniffi.toml

# build the Android Auto debug APK (selects OpenJDK 21 automatically; uses ~/.vagcan/android-signing.env if present)
aa-build: aa-rust
    #!/usr/bin/env bash
    set -euo pipefail
    if [ -z "${VAGCAN_KEYSTORE_PATH:-}" ] && [ -f "$HOME/.vagcan/android-signing.env" ]; then
        set -a
        # shellcheck disable=SC1091
        source "$HOME/.vagcan/android-signing.env"
        set +a
    fi
    if [ -z "${VAGCAN_VERSION_CODE:-}" ]; then
        VAGCAN_VERSION_CODE="$(git rev-list --count HEAD 2>/dev/null || echo 1)"
        export VAGCAN_VERSION_CODE
    fi
    java_home="$(just _aa-java)"
    sdk_root="$(just _aa-sdk)"
    (cd "{{aa_dir}}" && JAVA_HOME="$java_home" ANDROID_HOME="$sdk_root" ANDROID_SDK_ROOT="$sdk_root" ./gradlew assembleDebug)
    echo "Built: {{aa_apk}}"

# build the Android Auto release APK (uses VAGCAN_KEYSTORE_* or ~/.vagcan/android-signing.env when set, otherwise debug signing)
aa-build-release: aa-rust
    #!/usr/bin/env bash
    set -euo pipefail
    if [ -z "${VAGCAN_KEYSTORE_PATH:-}" ] && [ -f "$HOME/.vagcan/android-signing.env" ]; then
        set -a
        # shellcheck disable=SC1091
        source "$HOME/.vagcan/android-signing.env"
        set +a
    fi
    if [ -z "${VAGCAN_VERSION_CODE:-}" ]; then
        VAGCAN_VERSION_CODE="$(git rev-list --count HEAD 2>/dev/null || echo 1)"
        export VAGCAN_VERSION_CODE
    fi
    java_home="$(just _aa-java)"
    sdk_root="$(just _aa-sdk)"
    (cd "{{aa_dir}}" && JAVA_HOME="$java_home" ANDROID_HOME="$sdk_root" ANDROID_SDK_ROOT="$sdk_root" ./gradlew assembleRelease)
    echo "Built: {{aa_release_apk}}"

# run Android JVM unit tests
aa-test: aa-rust
    #!/usr/bin/env bash
    set -euo pipefail
    java_home="$(just _aa-java)"
    sdk_root="$(just _aa-sdk)"
    (cd "{{aa_dir}}" && JAVA_HOME="$java_home" ANDROID_HOME="$sdk_root" ANDROID_SDK_ROOT="$sdk_root" ./gradlew testDebugUnitTest)

# install the debug APK on a connected phone (`just aa-install` uses -i com.android.vending; `just aa-install plain` uses plain adb install -r)
aa-install mode="vending": aa-build
    #!/usr/bin/env bash
    set -euo pipefail
    case "{{mode}}" in
        vending|plain) ;;
        *)
            echo "error: unknown install mode '{{mode}}' (expected 'vending' or 'plain')" >&2
            exit 1
            ;;
    esac
    sdk_root="$(just _aa-sdk)"
    adb_bin="${sdk_root}/platform-tools/adb"
    if [ ! -x "$adb_bin" ]; then
        adb_bin="$(command -v adb || true)"
    fi
    if [ -z "$adb_bin" ] || [ ! -x "$adb_bin" ]; then
        echo "error: adb not found in ${sdk_root}/platform-tools or PATH." >&2
        exit 1
    fi
    case "{{mode}}" in
        vending)
            if ! "$adb_bin" install -r -i com.android.vending "{{aa_apk}}"; then
                echo "direct adb install -i failed; falling back to pm install via /data/local/tmp" >&2
                "$adb_bin" push "{{aa_apk}}" /data/local/tmp/vagcan-debug.apk
                rc=0
                "$adb_bin" shell pm install -r -i com.android.vending /data/local/tmp/vagcan-debug.apk || rc=$?
                "$adb_bin" shell rm -f /data/local/tmp/vagcan-debug.apk || true
                [ "$rc" -eq 0 ] || exit "$rc"
            fi
            ;;
        plain)
            "$adb_bin" install -r "{{aa_apk}}"
            ;;
    esac
    "$adb_bin" shell pm list packages -i "{{aa_pkg}}"

# ensure DHU 2.0 (extras;google;auto) is installed, forward tcp:5277, and launch Desktop Head Unit
aa-dhu *args:
    #!/usr/bin/env bash
    set -euo pipefail
    java_home="$(just _aa-java)"
    sdk_root="$(just _aa-sdk)"
    adb_bin="${sdk_root}/platform-tools/adb"
    if [ ! -x "$adb_bin" ]; then
        adb_bin="$(command -v adb || true)"
    fi
    if [ -z "$adb_bin" ] || [ ! -x "$adb_bin" ]; then
        echo "error: adb not found in ${sdk_root}/platform-tools or PATH." >&2
        exit 1
    fi
    sdkmanager_bin="${sdk_root}/cmdline-tools/latest/bin/sdkmanager"
    if [ ! -x "$sdkmanager_bin" ]; then
        sdkmanager_bin="$(command -v sdkmanager || true)"
    fi
    dhu_dir="${sdk_root}/extras/google/auto"
    dhu_bin="${dhu_dir}/desktop-head-unit"
    if [ ! -e "$dhu_bin" ]; then
        if [ -z "$sdkmanager_bin" ] || [ ! -x "$sdkmanager_bin" ]; then
            echo "error: sdkmanager not found in ${sdk_root}/cmdline-tools/latest/bin or PATH." >&2
            exit 1
        fi
        echo "Installing Android Auto Desktop Head Unit (extras;google;auto)..." >&2
        { yes || true; } | JAVA_HOME="$java_home" "$sdkmanager_bin" --sdk_root="$sdk_root" "extras;google;auto"
        if [ ! -e "$dhu_bin" ]; then
            echo "error: desktop-head-unit not found at ${dhu_bin} after sdkmanager install." >&2
            exit 1
        fi
    fi
    chmod +x "$dhu_bin"
    if [ "$(uname -s)" = "Darwin" ]; then
        xattr -dr com.apple.quarantine "$dhu_dir" 2>/dev/null || true
    fi
    if ! "$adb_bin" get-state >/dev/null 2>&1; then
        echo "error: no Android device connected via adb. Connect an Android phone via USB or 'adb connect <ip>:<port>' and check 'adb devices'." >&2
        exit 1
    fi
    "$adb_bin" forward tcp:5277 tcp:5277
    echo "DHU forwarding tcp:5277 -> phone. Ensure Android Auto Developer Settings -> 'Start head unit server' is active." >&2
    exec "$dhu_bin" {{args}}

# ---- checks: each recipe is one CI job, so a green `just check` is a green CI ------------------

# rustfmt everywhere: the workspace, the firmware, and host research crates
fmt:
    cargo fmt --all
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

# everything CI checks, in CI's jobs: workspace, e2e, no-std, research crates, firmware, dead code
check: fmt-check clippy test e2e no-std research-check fw-check fw-ram dead-code

# ---- helpers --------------------------------------------------------------------------------

# the board's serial port: ESP_PORT, or the one port with Espressif's USB vendor id
_esp-port:
    #!/usr/bin/env bash
    set -euo pipefail
    if [ -n "${ESP_PORT:-}" ]; then echo "$ESP_PORT"; exit 0; fi
    # By the USB vendor id the system reports, opening no port. Never by name: a CANable is a
    # usbmodem too, and a guess that misses writes the dash image onto it.
    boards="$(cargo run --release -q -p vag-dash-host --bin dashsim -- --boards)"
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
