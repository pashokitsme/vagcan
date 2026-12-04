# Development guide

Setup, `just` recipes, verification checks, and agent tooling for working on `vagcan`.

## Prerequisites

| Tool / component | Purpose | Install |
|---|---|---|
| Rust stable (edition 2024, MSRV 1.85) | Workspace and firmware builds | `rustup toolchain install stable` |
| `just` | Task runner (CI runs the same recipes) | `brew install just` or `cargo install just` |
| `wasm32-unknown-unknown` | Embedded WASM renderer for `vagcan dev dash edit` (`just test`, `just install`) | `rustup target add wasm32-unknown-unknown` |
| `riscv32imc-unknown-none-elf` + `rust-src` + `llvm-tools` | `no_std` checks, ESP32-C3 firmware (`build-std`), and `just fw-ram` (`llvm-size`/`llvm-nm`) | `rustup target add riscv32imc-unknown-none-elf && rustup component add rust-src llvm-tools` |
| `espflash` (tested with 4.1.0) | Flash and inspect the ESP32-C3 board | `cargo install espflash --locked` |
| `vhs` (+ `ttyd`), `ffmpeg`, `webp` (`img2webp`, `cwebp`), Chrome/Chromium | Optional: local terminal demo rendering (`just demos`) | `brew install vhs ffmpeg webp` |

On Linux (Ubuntu/Debian), install the system libraries required by `btleplug` (BlueZ over D-Bus) and `serialport` (`libudev`) before running workspace, firmware, or host checks:

```sh
sudo apt-get update
sudo apt-get install -y libdbus-1-dev libudev-dev pkg-config
```

`crates/dash/vag-dash-fw/rust-toolchain.toml` pins `stable`, `rust-src`, and `riscv32imc-unknown-none-elf` for the firmware crate; its `.cargo/config.toml` enables `build-std`.

## Repository layout & excluded crates

Workspace crates live under `crates/` in four families:

| Family | Crates | Role |
|---|---|---|
| `crates/uds/` | `vag-uds-transport`, `vag-uds-can`, `vag-uds-client`, `vag-uds-capture`, `vag-uds-sim` | ISO-TP, slcan, UDS allowlist/client, capture/replay, virtual car |
| `crates/data/` | `vag-data-labels`, `vag-data-db` | Diagnostic label parsers and SQLite cache |
| `crates/dash/` | `vag-dash-render`, `vag-dash-core`, `vag-dash-wasm`, `vag-dash-ble`, `vag-dash-cfg` | OLED renderer, `no_std` core, WASM build, BLE client, `dashcfg` |
| `crates/cli/` | `vag-cli-core`, `vag-cli-diag`, `vag-cli-measure`, `vag-cli` | Shared bus/storage core, diagnostic commands, stopwatch, `vagcan` CLI |

Four crates are excluded from the Cargo workspace:

- `crates/dash/vag-dash-fw` — `no_std` ESP32-C3 firmware with its own `.cargo/config.toml` (`riscv32imc-unknown-none-elf` + `build-std`).
- `research/dash/host` — bench rig binaries (`dashsim`, `bleecho`, `bleadv`, `bleuds`, `benchecu`).
- `research/measure/roles-sweep` — offline role sweep against a local ODIS cache.
- `research/odis-dtc/dump` — offline DTC dump helper.

Workspace commands (`cargo fmt --all`, `cargo clippy --workspace`, `cargo test --workspace`) skip these four crates. Always build or check them by `cd`-ing into their directory (as the `just` recipes do) rather than passing `--manifest-path`: Cargo discovers `.cargo/config.toml` from the working directory, so invoking firmware builds from the repository root targets the host instead of `riscv32imc-unknown-none-elf`.

## Everyday `just` recipes

CI calls `just` recipes directly (`.github/workflows/ci.yml`), so a green `just check` matches CI. Run `just` with no arguments to list all recipes.

| Recipe | What it runs |
|---|---|
| `just build` | Release build of `vagcan` (`target/release/vagcan`) |
| `just install` | Installs `vagcan` into `~/.cargo/bin` with `VAGCAN_DASH_WASM_REQUIRED=1` so the embedded WASM renderer is never empty |
| `just vagcan …` | Runs `vagcan` from the checkout |
| `just fmt` | Runs `cargo fmt` across the workspace and all four excluded crates (`rustfmt.toml`: tabs, `tab_spaces = 2`, `max_width = 150`) |
| `just check` | Runs all 10 CI jobs in order: `fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `host-check`, `research-check`, `fw-check`, `fw-ram`, `dead-code` |
| `just e2e` | Runs `trycmd` end-to-end cases against the virtual car (`tests/e2e/`); see [docs/virtual-car.md](virtual-car.md) |
| `just e2e-bless` | Updates `tests/e2e/` golden expectations (`TRYCMD=overwrite just e2e`); inspect the diff afterward |
| `just fw-ram` | Runs `crates/dash/vag-dash-fw/ram-budget.sh` with and without BLE and fails if static RAM passes the ceiling or `.stack` drops below the floor |
| `just dead-code` | Runs `RUSTFLAGS="--force-warn dead_code" cargo check --workspace` and fails on any dead symbol in `crates/` |
| `just demos` | Local-only: renders the animated `.webp` terminal demos under `docs/assets/demos/` (never run in CI); see [docs/media-checklist.md](media-checklist.md) |

Notes on specific checks:

- **Firmware RAM delta**: when changing `crates/dash/vag-dash-fw` or any `no_std` crate it links (`vag-uds-transport`, `vag-uds-client`, `vag-uds-can`, `vag-dash-render`, `vag-dash-core`), run `just fw-ram` before and after and report the static-RAM delta. Growth over 1 KB must be justified; raising a limit requires editing `ram-budget.sh` with the reason alongside it.
- **Why `just dead-code` uses `--workspace` (never `--all-targets`)**: `--all-targets` recompiles binaries as test harnesses where `fn main` is unreachable, producing ~140 false positives. `--workspace` alone reports genuine unused code.
- **Concurrent builds**: set a distinct `CARGO_TARGET_DIR` (for example `CARGO_TARGET_DIR=/tmp/vagcan-target just fw-flash`) when running parallel builds or multiple agents so builds do not overwrite each other's binaries.
- **Skill CLI verification**: after `just e2e` builds `target/e2e/vagcan`, verify that every command documented in `.agents/skills/` still matches `--help`:

```sh
python3 research/tools/skill-commands.py target/e2e/vagcan
```

## AI agent workflow & external GSD setup

- **Project instructions**: canonical rules live in [`AGENTS.md`](../AGENTS.md). `CLAUDE.md` and `GEMINI.md` at the repository root are symlinks to `AGENTS.md`.
- **Project skills**: canonical skills live in `.agents/skills/`; `.claude/skills` symlinks to `../.agents/skills`.
- **Auto-format hook**: `.claude/settings.json` is tracked in git and runs `rustfmt --edition 2024` on every `.rs` file edited inside Claude Code. Other editors and agents do not fire that hook — run `just fmt` before committing.
- **Planning store**: `.planning/` holds `ROADMAP.md`, `STATE.md`, `DECISIONS.md`, `HARDWARE-CHECKPOINTS.md`, `BACKLOG.md`, and per-phase plans under `.planning/phases/`.

### Installing GSD externally

Phase planning and execution use `@opengsd/gsd-core`, installed **externally** in your user/runtime environment — never vendored inside `.agents/` (to keep repository history lean and avoid committing third-party executable scripts):

```sh
# Interactive installer (choose Claude Code, Gemini CLI, or Codex and global install)
npx -y @opengsd/gsd-core@latest

# Examples for a specific runtime:
npx -y @opengsd/gsd-core@latest --claude --global
npx -y @opengsd/gsd-core@latest --gemini --global
npx -y @opengsd/gsd-core@latest --codex --global
```

## Commit & PR conventions

- **Conventional Commits** (`feat:`, `fix:`, `refactor:`, `docs:`, `chore:`, `test:`, …) with **impersonal subjects** (describe the change, never a person — e.g., `fix: first-run setup path`, not `fix: owner's setup path`).
- **AI attribution trailer**: end AI-assisted commits with `Assisted-By: <Model Name> <noreply@provider>` — never `Co-Authored-By:`.
- **Pre-push gate**: run `just check` and confirm all 10 recipes pass before pushing.
- **Roadmap sync**: any commit that finishes, adds, or drops a user-visible roadmap item updates `README.md`'s dated `## Roadmap` section in the same commit.
