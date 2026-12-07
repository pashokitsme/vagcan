# vagcan — project instructions

## Commit messages (MANDATORY)

- Use Conventional Commits (`feat:`, `fix:`, `refactor:`, `docs:`, `chore:`, …).
- Keep commit subjects and PR titles **impersonal**: name the change, never a person (no "owner's", "his", "the user's").
- End every commit with trailers — **never** `Co-Authored-By:`:

  ```text
  <Harness>-Session: <session ID>
  Assisted-By: <Model Name> <noreply@<provider>>
  ```

  The session trailer is keyed by the harness that ran the agent (`OpenCode-Session: ses_…`,
  `Claude-Session: https://claude.ai/code/session_…`); local sessions get it too, with their
  own ID. The `Assisted-By` address is the model's provider; for a locally deployed model it
  is `noreply@localhost`.

## Commands: `just` (MANDATORY)

Use [`justfile`](justfile) recipes rather than retyping cargo commands so local checks match CI ([`.github/workflows/ci.yml`](.github/workflows/ci.yml)). Any new check goes into a `just` recipe first and CI calls the recipe alone.

- **Before pushing:** `just check` (`fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `research-check`, `fw-check`, `fw-ram`, `dead-code`).
- **Laptop:** `just build`, `just install` (sets `VAGCAN_DASH_WASM_REQUIRED=1`), `just vagcan …`, `just plan <VIN>`, `just dashcfg …`, `just host-build`, `just dashsim`, `just host <bin> …`, `just demos` (local-only).
- **Firmware:** `just fw-build|fw-flash|fw-run [bin] [cargo flags]`, `just fw-monitor`, `just fw-info`. New images/variants take flags, not new recipes. Port resolves via `ESP_PORT` or `dashsim --boards` (USB VID `303a`); car resolves via `VAGCAN_DASH_VIN` or the sole `~/.vagcan/dash/<VIN>`. Honour `CARGO_TARGET_DIR` when sharing a machine.
- **`just bench`** flashes a transmitting bench image (`research/dash/bench.sh`): always reflash `dash` or `slcan` before connecting the board to a car.

## Dead-code check

```bash
RUSTFLAGS="--force-warn dead_code" cargo check --workspace
```

`just dead-code` runs this and fails on warnings pointing into `crates/`. Never pass `--all-targets` (test harnesses make `main` and production paths look dead). Before deleting a reported symbol, check whether it is a missing call site rather than dead code.

## Formatting & excluded crates

- Style ([`rustfmt.toml`](rustfmt.toml)): hard tabs, `tab_spaces = 2`, `max_width = 150`, Unix newlines, Rust edition 2024.
- Run `just fmt` before committing (formats the workspace plus excluded crates). When invoking `rustfmt` directly on a file, pass `--edition 2024`. [`.claude/settings.json`](.claude/settings.json) ships a tracked `PostToolUse` hook for Claude Code only.
- **Excluded crates** (`crates/dash/vag-dash-fw`, `research/measure/roles-sweep`, `research/odis-dtc/dump`): skipped by workspace cargo commands; checked by `just fw-check`, `just fw-ram`, and `just research-check`.

## Firmware RAM budget

[`crates/dash/vag-dash-fw/ram-budget.sh`](crates/dash/vag-dash-fw/ram-budget.sh) (`just fw-ram`) enforces ESP32-C3 static-RAM ceilings and `.stack` floors for both BLE and `--no-default-features` builds (empty plan):

- Any change to `vag-dash-fw` or a `no_std` crate it links (`vag-uds-*`, `vag-dash-render`, `vag-dash-core`) must report its static-RAM delta (run `just fw-ram` before and after).
- Growth over 1 KB must be justified; raising a limit requires updating `ram-budget.sh` with the rationale beside it.
- Store panel pixels as 1-bit packed values, not `bool`, on the board and in host tools.

## Safety (MANDATORY)

Read-only bounds what can be changed, not what can be provoked — an identifier sweep fuzz-tests a control unit's diagnostic server.

- **Never add a write service.** The UDS allowlist is strictly `0x22`, `0x19`, `0x10`, `0x3E` (no coding, adaptation writes, fault clearing, or flashing).
- **Guard every sweep** (`units --identify <unit>`, `sensors --unit <unit>` off `7E0`–`7E7`, `adaptations`):
  - Single named unit, or `--all` as a sequence of independently guarded single-unit runs.
  - Stationary check per unit (`require_stationary`; no road-speed answer counts as moving).
  - Once any unit has been read in a multi-unit run, a recorded unit that does not answer identification stops the run with a `STOPPED` notice (before any read, it may be skipped with a note).
  - Bounded range only (`F100`–`F1FF` for identification; exact settled variant identifiers for `adaptations` — never a family union; refuse when `F1A2` is missing or unresolved).
  - Stop immediately when the unit falls silent (`anomaly::Monitor` + `scan::Guard::confirm`); `units --identify <unit>` probes `0xF187` as its witness and reads OBD-II Mode-09 DIDs (`F802`, `F804`, `F80A`) through `scan::scan_dids` under the same guard.
  - Never sweep through the dash board scheduler (only `--slcan` or the `slcan` firmware image is permitted). Never add a blind whole-car sweep.
- **Refuse state-changing requests on a moving car** (road speed check; no answer counts as moving).
- **Transmitting bench firmware** (`cantx`, `cantest`, `rxprobe`, and any new transmitting bench image) must sit behind `--features bench`.
- **Untrusted links:** over BLE, the board enforces the UDS allowlist, moving-car check, and sweep limit itself (`vag-uds-client::guard`).

## No car-specific data in code (MANDATORY)

- Never hardcode one car's scalings, DIDs, unit names, part numbers, or coding bytes. Resolve everything from user-supplied label files cached in SQLite and what the car reports (`F187`, `F19E`, gateway list).
- All runtime data lives under `~/.vagcan/` (`crates/cli/vag-cli-core/src/datadir.rs` owns the layout). Never default to paths relative to the working directory.
- Cite ISO/UDS/OBD-II standards for protocol constants; keep vehicle-specific quirks out of generic paths.

## Scope & third-party data (MANDATORY)

- **Never commit or redistribute third-party proprietary files or binaries.** Ross-Tech VCDS installations, VW ODIS-Service projects, and decoded proprietary label databases stay out of git (`.gitignore`).
- **All runtime diagnostic data lives locally under `~/.vagcan/`.** Users supply their own ODIS project or VCDS installation via `vagcan setup`; the repository ships no vendor or vehicle label databases.

## ODIS and VCDS are independent sources (MANDATORY)

- **One source per run:** ODIS by default if installed, otherwise VCDS, selectable via `[source] use = "odis" | "vcds"` in `config.toml` or `--source`.
- **Never mix sources:** never fill a gap in one source from the other; show missing metadata raw/by number and say so.
- **Test each path alone:** ODIS-only and VCDS-only on independent fixtures.

## Command output (MANDATORY)

Match established CLI conventions (`rustc`, `cargo`, `git`, `gh`):

- **Grouped records (`rustc` style)** for items with free text (`faults`, etc.): heading line, indented details, never truncate free text, readable at 80 columns.
- **Tables** only for genuinely tabular short columns fitting 80 columns (`units`, `setup --list`, `devices`); lists use `gh pr list` layout (summary line, blank line, `CAPITALS` headers, `✓`/`✗` status column where rows can fail).
- **Single-object cards** use `gh pr view` layout (`info`).
- **Multi-step commands** report on stderr in `git` style (heading, indented past-tense steps, result line, parenthesized hint).
- **Marks & streams:** join inline facts with ` · ` via `vag_cli_core::marks` (never literals); shorten paths with `~`; data on stdout, status/notes on stderr; `-v` adds provenance, `-vv` adds wire detail; colour only on a TTY.
- **Errors (`cargo` style):** lowercase `error: <what failed>`, blank line, `help: <one action>` with commands in backticks, optional `note:` only when actionable; exit 1.
- Check output changes against `tests/e2e/` (`just e2e`).

## Documentation for people (MANDATORY)

- Keep audiences split: [`README.md`](README.md) (overview, demos, quick start, documentation hub, dated Roadmap updated in the same commit as roadmap changes), [`docs/`](docs/) (detailed guides & lookup references: `setup.md`, `commands.md`, `dash/guide.md`, `dash/hardware.md`, `dash/dash-toml.md`, `development.md`, `virtual-car.md`, `odis-project-mapping.md`, `media-checklist.md`), [`ARCHITECTURE.md`](ARCHITECTURE.md) (design rationale). Never resurrect `USAGE.md`.
- Write user docs **short, plain, unambiguous**: tables for commands, one idea per bullet, fenced blocks for commands, no lecturing or fluff, no raw protocol hex jargon in `README.md`.

## Architecture & workflow

- **Stack:** Rust edition 2024 (MSRV 1.85), `tokio` async runtime (static dispatch via `CanBackend` / `AsyncIsoTpTransport` / `UnitLink`, no `dyn`/`async-trait`); `vag-data-labels` / `vag-data-db` stay sync with SQLite caching under `~/.vagcan/`.
- **Single bus owner:** `vag-cli-core/src/bus` (`Planner`) is the sole owner of the live link; one UDS exchange in flight at a time (only `dev sniff` opens the adapter bare). Never reintroduce `Arc<Mutex<link>>`.
- **Naming:** crate directory == package name (`crates/<family>/<pkg>`).
- **Planning & context:** GSD artifacts live in [`.planning/`](.planning/) (`PROJECT.md`, `ROADMAP.md`, `STATE.md`, `DECISIONS.md`, `HARDWARE-CHECKPOINTS.md`, `BACKLOG.md`, `codebase/`).
- **Testing:** TDD where practical; stop for owner verification at real-car hardware checkpoints.
