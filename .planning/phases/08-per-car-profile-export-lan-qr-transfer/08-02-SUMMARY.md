---
phase: 08-per-car-profile-export-lan-qr-transfer
plan: 02
subsystem: cli-lan-transfer
tags: [rust, qrcodegen, http, lan-transfer, cli, trycmd, e2e, odis, vcds, single-source]

requires:
  - phase: 08-per-car-profile-export-lan-qr-transfer
    provides: "Pure-Rust `vag-data-profile` codec (`schema_version = 1`) and single-source offline `export_profile` compiler"
provides:
  - "UTF-8 half-block terminal QR renderer (`crates/cli/vag-cli-diag/src/export_profile/qr.rs`) with black-on-white ANSI TTY output and `NO_COLOR` inverted quiet-zone fallback"
  - "Tokenized zero-framework in-memory LAN HTTP/1.1 transfer server (`crates/cli/vag-cli-diag/src/export_profile/serve.rs`) with 128-bit `getrandom` CSPRNG token, constant-time validation, UDP route LAN IPv4 detection, and stay-open multi-download loop until Ctrl-C"
  - "Top-level `vagcan export-profile [VIN] [-o|--out <PATH>] [--qr] [--host <IP>] [--port <PORT>]` subcommand wired in `crates/cli/vag-cli/src/main.rs` with `GLOBALS_APPLY` (`project` + `source`, no `slcan`) and `names_label_data` pre-flight"
  - "Independent `trycmd` e2e test suites for ODIS-only (`demo`), VCDS-only (`vcds-only`), and two-source isolation (`two-sources`), plus CLI reference entry in `docs/commands.md`"
affects:
  - "Phase 9 Android Rust core & app (consumes `http://<host>:<port>/profile.vagprofile?t=<32-hex>&sha256=<64-hex>` QR payload and `X-Vagcan-Sha256` header)"
  - "Phase 10 Android Auto UI (consumes exported `.vagprofile` bundles)"

actuals:
  tokens: 10586
  tasks: 2
  commits: 3
plan_head_before: be256381342f06ba8e7c971895a16b35b5ae79a5
plan_head_after: 5acbcf459878af2a8c890f9b65c6c6cbceda04a3

tech-stack:
  added:
    - "qrcodegen = 1.8 (MIT, zero transitive dependencies, verified `[OK]`)"
  patterns:
    - "Zero-framework `tokio::net::TcpListener` in-memory HTTP/1.1 transfer server (`Arc<Vec<u8>>`, zero filesystem I/O, `MAX_HEAD = 16 KiB`, `10s` read/write timeouts)"
    - "Constant-time 128-bit CSPRNG token validation (`same_secret`) with strict unique `?t=` query parsing and query-free request logging"
    - "Loopback bind (`127.0.0.1`) when `--host` is loopback to avoid macOS firewall prompts in tests; wildcard `0.0.0.0` bind for LAN hosts"
    - "Isolated throwaway `work/` cwd in `crates/cli/vag-cli/tests/e2e.rs` for cases without `.in/` so explicit `-o` outputs never leave artifacts in the repo"

key-files:
  created:
    - "crates/cli/vag-cli-diag/src/export_profile/qr.rs"
    - "crates/cli/vag-cli-diag/src/export_profile/serve.rs"
    - "tests/e2e/demo/export-profile.md"
    - "tests/e2e/vcds-only/export-profile.md"
    - "tests/e2e/two-sources/export-profile.md"
  modified:
    - "crates/cli/vag-cli-diag/Cargo.toml"
    - "crates/cli/vag-cli-diag/src/export_profile.rs"
    - "crates/cli/vag-cli/src/main.rs"
    - "crates/cli/vag-cli/tests/e2e.rs"
    - "docs/commands.md"

key-decisions:
  - "Server stays open across multiple sequential downloads until Ctrl-C (`SIGINT`) per locked decision D-04, logging each completed `GET` byte count and peer IP on stderr without ever logging `?t=`"
  - "Isolated `trycmd` e2e cases without `.in/` into a per-case temp `work/` directory inside `scratch` (without touching `vcds_home`) so `export-profile -o exported.vagprofile` never writes untracked files into the repository"

patterns-established:
  - "Eager `--host` validation in `export_profile::run` before opening SQLite/label caches so typos fail immediately"
  - "UTF-8 half-block QR polarity switches cleanly on `Colour::for_stderr()`: `\x1b[30;47m...\x1b[0m` on TTY vs ANSI-free inverted half-blocks with 2-module `█` quiet zone under `NO_COLOR`/non-TTY"

requirements-completed: [PROF-01, PROF-02, PROF-03]

coverage:
  - id: D1
    description: "UTF-8 half-block QR renderer (`render_qr`) with <= 80-col width, TTY black-on-white ANSI, and ANSI-free `NO_COLOR` inverted quiet-zone border"
    requirement: "PROF-03"
    verification:
      - kind: unit
        ref: "cargo test -p vag-cli-diag export_profile::qr"
        status: pass
    human_judgment: false
  - id: D2
    description: "Tokenized zero-framework LAN HTTP/1.1 transfer server (`serve::start`, `detect_lan_ipv4`, `resolve_host`) serving in-memory gzip bytes across multiple downloads until Ctrl-C with 400/403/404/405/431 enforcement and constant-time token check"
    requirement: "PROF-03"
    verification:
      - kind: integration
        ref: "cargo test -p vag-cli-diag export_profile::serve"
        status: pass
      - kind: unit
        ref: "cargo test -p vag-cli-core --test source_guard"
        status: pass
    human_judgment: false
  - id: D3
    description: "`Command::ExportProfile` CLI wiring, `GLOBALS_APPLY` (`project` + `source`, no `slcan`), `names_label_data`, CLI docs, and independent ODIS-only / VCDS-only / two-source `trycmd` e2e suites + full `just check` with 0 B firmware RAM delta"
    requirement: "PROF-01, PROF-02, PROF-03"
    verification:
      - kind: unit
        ref: "cargo test -p vag-cli --bin vagcan"
        status: pass
      - kind: e2e
        ref: "just e2e"
        status: pass
      - kind: other
        ref: "just check </dev/null"
        status: pass
      - kind: other
        ref: "just fw-ram"
        status: pass
    human_judgment: false

duration: 22min
completed: 2026-12-31
status: complete
---

# Phase 8 Plan 02: LAN QR Transfer Server, CLI Wiring & E2E Verification Summary

**Tokenized stay-open LAN HTTP/1.1 `.vagprofile` transfer server with UTF-8 half-block terminal QR rendering (`--qr`), top-level `vagcan export-profile` CLI wiring, and independent ODIS-only / VCDS-only / two-source `trycmd` e2e suites passing full `just check` with 0 B ESP32-C3 firmware RAM delta**

## Performance

- **Duration:** 22 min
- **Started:** 2026-12-31T13:53:27Z
- **Completed:** 2026-12-31T14:15:19Z
- **Tasks:** 2
- **Files modified:** 10 (5 created, 5 modified)

## Accomplishments
- Implemented `crates/cli/vag-cli-diag/src/export_profile/qr.rs` using `qrcodegen = "1.8"` (MIT, zero transitive dependencies) to render ~160-character tokenized URLs within 80 columns using Unicode half-blocks and a 2-module quiet zone (`\x1b[30;47m...\x1b[0m` black-on-white on colour TTYs; ANSI-free inverted `█` border on `NO_COLOR`/non-TTY).
- Implemented `crates/cli/vag-cli-diag/src/export_profile/serve.rs` with zero-packet UDP routing-table LAN IPv4 detection (`detect_lan_ipv4`), `--host` validation (`resolve_host`), per-run 128-bit `getrandom` CSPRNG token generation, constant-time `same_secret` comparison, RFC 9110 header validation (`400`/`431`/`405`/`404`/`403`), strictly in-memory `Arc<Vec<u8>>` responses with `Content-Type: application/gzip`, `Content-Disposition`, `X-Vagcan-Sha256`, `X-Content-Type-Options: nosniff`, and `Cache-Control: no-store`, staying open across multiple downloads until Ctrl-C (`SIGINT`) per D-04 while logging downloads on stderr without leaking `?t=`.
- Wired `export_profile::run` in `crates/cli/vag-cli-diag/src/export_profile.rs` and `Command::ExportProfile` in `crates/cli/vag-cli/src/main.rs` (`GLOBALS_APPLY` under `project` and `source` only, `names_label_data => true`, offline `-v` help, and `export_profile_cli_flags_and_global_scoping` unit test).
- Added independent `trycmd` e2e suites (`tests/e2e/demo/export-profile.md`, `tests/e2e/vcds-only/export-profile.md`, `tests/e2e/two-sources/export-profile.md`) and concise reference entry in `docs/commands.md`.
- Verified full `just check </dev/null` green across all 9 recipes (`fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `research-check`, `fw-check`, `fw-ram`, `dead-code`), with **0 B** ESP32-C3 static-RAM delta (`dash, ble`: 138352 B static / 157676 B stack; `dash, no-ble`: 128804 B static / 189112 B stack).

## Task Commits

Each task was committed atomically on `feat/android-auto`:

1. **Task 1: Implement UTF-8 half-block QR renderer and tokenized in-memory LAN HTTP/1.1 server (`--qr`)** - `d0d20130` (feat)
2. **Task 2: Wire `Command::ExportProfile` in `vag-cli`, add `trycmd` e2e suites + CLI docs, and pass full `just check`** - `70ba1159` (feat)
3. **Task 2 follow-up (Rule 1 fix): Isolate `trycmd` e2e working directory into scratch tempdir** - `5acbcf45` (fix)

## Files Created/Modified
- `crates/cli/vag-cli-diag/Cargo.toml` - Added `qrcodegen = "1.8"` dependency
- `crates/cli/vag-cli-diag/src/export_profile/qr.rs` - UTF-8 half-block terminal QR renderer + ANSI / `NO_COLOR` / <=80-col unit tests
- `crates/cli/vag-cli-diag/src/export_profile/serve.rs` - LAN IPv4 detector, `--host` validator, 128-bit CSPRNG token generator, constant-time check, in-memory HTTP/1.1 server, and integration tests
- `crates/cli/vag-cli-diag/src/export_profile.rs` - Declared `qr` and `serve` submodules, added `Options` and `run`
- `crates/cli/vag-cli/src/main.rs` - Wired `Command::ExportProfile`, `GLOBALS_APPLY`, `names_label_data`, `long_about`, dispatch, and unit test
- `crates/cli/vag-cli/tests/e2e.rs` - Isolated `run_case` cwd to a throwaway `work/` directory inside `scratch` (leaving `vcds_home` untouched)
- `tests/e2e/demo/export-profile.md` - ODIS-only e2e suite (0-car error, sole-car auto-VIN write, explicit `-o` write, missing-VIN error)
- `tests/e2e/vcds-only/export-profile.md` - VCDS-only e2e suite (sole-car auto-VIN, `-v` no-fault-text note, zero ODIS mixing)
- `tests/e2e/two-sources/export-profile.md` - Two-source isolation e2e suite (ODIS default warns/skips VCDS-only `dash.toml`; `--source vcds` includes `dash.toml` with 0 fault texts)
- `docs/commands.md` - Added concise `vagcan export-profile [VIN]` command reference row

## Decisions Made
- Kept `--qr` server open across multiple downloads until Ctrl-C (`SIGINT`) with per-download stderr logging (`sent <N> bytes to <peer-ip>`) and query-free `wire!` logs per D-04.
- Isolated `trycmd` e2e cases without `.in/` into a per-case throwaway `work/` directory inside `scratch` so relative `-o` paths tested by e2e suites never leave untracked files in the repository.

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 1 - Bug] Isolated `trycmd` e2e working directory to prevent stray `-o exported.vagprofile` file in git**
- **Found during:** Task 2 post-e2e `git status` check
- **Issue:** `trycmd` runs `.md` cases without a `.out/` directory directly in the current directory (or `.in/`), causing `$ vagcan export-profile SIMVIN00000000001 -o exported.vagprofile` to leave an untracked `exported.vagprofile` inside the repository working tree after `just e2e`.
- **Fix:** Updated `run_case` in `crates/cli/vag-cli/tests/e2e.rs` (leaving `vcds_home` completely untouched) to create `scratch/work` and restore the original cwd via a `Drop` guard after `cases.run()`.
- **Files modified:** `crates/cli/vag-cli/tests/e2e.rs`
- **Verification:** `just e2e` (all 96 e2e assertions pass, `git status --short` completely clean), `just fmt-check`, `just clippy`, and `just dead-code` all pass.
- **Committed in:** `5acbcf45`

**2. [Rule 1 - Bug] Handled macOS TCP RST after HTTP 431 in loopback test client**
- **Found during:** Task 1 (`security_and_error_responses_enforce_token_path_method_and_head_limits`)
- **Issue:** On macOS/BSD, closing the server socket after writing `HTTP/1.1 431` while unread bytes from a >16 KiB header remain in the kernel receive buffer delivers a TCP `RST` after the 431 payload, causing `TcpStream::read_to_end` in the test helper to return `ConnectionReset`.
- **Fix:** Updated `send_raw` test helper in `serve.rs` to read in a loop and treat `ConnectionReset` after response bytes have been received as end-of-stream.
- **Files modified:** `crates/cli/vag-cli-diag/src/export_profile/serve.rs`
- **Verification:** All 10 `export_profile` unit/integration tests pass.
- **Committed in:** `d0d20130`

---

**Total deviations:** 2 auto-fixed (2 Rule 1 bugs)
**Impact on plan:** Both fixes ensure deterministic, clean test execution on macOS/Linux without touching production safety or architecture. Zero scope creep.

## Issues Encountered
- Encountered one pre-existing minute-boundary clock rollover flake in `crates/cli/vag-cli-diag/tests/levels.rs` (`car::info` timestamp minute ticked over between level 0 and level 1); re-running `levels` and full `just check </dev/null` passed cleanly.

## User Setup Required
None - no external service configuration required.

## Next Phase Readiness
- Phase 8 (`PROF-01`, `PROF-02`, `PROF-03`) is complete: `vag-data-profile` (`schema_version = 1`), `vagcan export-profile` (default disk write, `-o`, and `--qr` LAN HTTP transfer with UTF-8 QR), unit/integration/e2e tests, and CLI documentation are all verified green on `feat/android-auto`.
- Ready for Phase 8 verification (`/gsd-verify-work`) and Phase 9 Android BLE/UDS Rust core + QR importer (`BLEAPP-01`).

## Self-Check: PASSED

---
*Phase: 08-per-car-profile-export-lan-qr-transfer*
*Completed: 2026-12-31*
