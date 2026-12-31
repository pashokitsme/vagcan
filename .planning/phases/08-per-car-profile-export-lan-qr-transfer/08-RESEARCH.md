# Phase 8: Per-Car Profile Export & LAN QR Transfer - Research

**Researched:** 2026-12-31
**Domain:** Offline VAG diagnostic profile compilation (ODIS / VCDS single-source), pure-Rust gzip/JSON/SHA-256 shared codec crate, tokenized LAN HTTP server & terminal UTF-8 QR transfer
**Confidence:** HIGH

<user_constraints>
## User Constraints (from CONTEXT.md)

### Locked Decisions
- **D-01:** Use **gzip-compressed JSON (`.vagprofile`)** with `schema_version = 1` and a SHA-256 integrity digest — **Reversibility:** costly — Phase 9's Android Rust core (`cargo-ndk` + UniFFI) will deserialize this exact schema and verify its SHA-256 digest. Reuse existing workspace crates (`serde`, `serde_json`, `miniz_oxide`) rather than adding heavy archive dependencies, and place the pure profile schema/codec types in a reusable library crate (so Phase 9's Android Rust core can share the exact Rust types without duplicating parsing logic).
- **D-02:** Include **all** resolved measurement channels and scaling formulas + the ODX-scoped DTC fault dictionary for **every identified ECU** in `~/.vagcan/cars/<VIN>/units.json` from the single active source (ODIS or VCDS, strictly respecting `vag_cli_core::source::Run` — never mixing sources), plus vehicle metadata (VIN, source provenance, export timestamp, unit identities `request_id`/`response_id`/`part_software`/`odx`/`name`) and optional pages/alarms from `~/.vagcan/dash/<VIN>/dash.toml` when present.
- **D-03:** Command signature `vagcan export-profile [VIN] [-o|--out <PATH>] [--qr] [--host <IP>] [--port <PORT>]`:
  - `VIN` is optional: when omitted and `~/.vagcan/cars/` holds exactly one car, pick it automatically; when 0 or >1 cars exist, emit a `cargo`-style error (`error:` + `help:`) listing available VINs.
  - `-o <PATH>` writes atomically to `<PATH>` (staging temp file + atomic rename, matching `datadir::replace_file`).
  - `--qr` starts the LAN HTTP server and prints a scannable UTF-8 QR code directly in the terminal (and can be combined with `-o <PATH>` to both write the file and serve it).
  - With neither `-o` nor `--qr`, write atomically to the default path `~/.vagcan/cars/<VIN>/profile.vagprofile`.
- **D-04:** When `--qr` is active:
  - Auto-detect the host's primary LAN IPv4 address (with `--host <IP>` override for VPN/Tailscale/multi-NIC hosts and optional `--port <PORT>`, default ephemeral `0`).
  - Generate a per-run 128-bit CSPRNG token (`getrandom`) embedded in the download URL, and include the profile's SHA-256 hex digest in the URL query/fragment so the Android client verifies integrity before importing.
  - **Keep the server running until Ctrl-C (`SIGINT`)** (do NOT auto-exit after the first download), logging each download cleanly on stderr so the user can re-scan or transfer to multiple devices without restarting the command.
  - Reject requests with missing/wrong token (HTTP 403/404) using constant-time token comparison and serve strictly the in-memory exported bundle bytes (read-only `GET`, zero filesystem traversal).
- **D-05:** Strictly preserve single-source isolation (`ODIS` alone OR `VCDS` alone — never fill gaps from the other source; show raw/missing metadata honestly), never hardcode car-specific data, follow `AGENTS.md` CLI output conventions (data on stdout / status & QR notes on stderr, `cargo`-style errors, `vag_cli_core::marks`), and test ODIS-only and VCDS-only export paths independently on synthetic fixtures (unit + `trycmd` e2e tests, full `just check` green).

> **Decision alignment note (`PROF-03` vs D-04):** `.planning/REQUIREMENTS.md:26` and `.planning/ROADMAP.md:76` originally described `PROF-03` as shutting down automatically after the first transfer, whereas locked decision **D-04** (`08-CONTEXT.md:33,91,98`) explicitly overrides that to **keep the server running until Ctrl-C (`SIGINT`)** and defers `--once` auto-exit to a future enhancement. The planner MUST implement D-04 (stay open until Ctrl-C, log every download on stderr).

### the agent's Discretion
- Exact shared crate placement for the profile schema/codec (e.g., new lightweight crate `crates/data/vag-data-profile` vs module inside `vag-data-db` / `vag-data-labels`) — pick whichever gives Phase 9's Android `cargo-ndk` crate the cleanest dependency graph without pulling desktop CLI/TUI/SQLite build headaches if avoidable!
- Exact pure-Rust QR encoder crate (lightweight, audited, zero-native-deps crate like `qrcodegen` or `qrcode` or compact encoder) and SHA-256 implementation (lightweight pure-Rust `sha2` or zero-dep implementation) — prefer minimal, well-known, `Cargo.toml`-clean dependencies.
- Exact URL format in the QR payload (e.g. `http://<ip>:<port>/profile.vagprofile?t=<32-hex-token>&sha256=<64-hex>` or custom scheme/JSON — standard `http://` URL with `t` and `sha256` query params is both human-debuggable with `curl` and trivial to parse in Android QR scanner!).

### Deferred Ideas (OUT OF SCOPE)
- Automatic `--once` auto-exit flag (can be added trivially later if scripted workflows need it; default is stay open until Ctrl-C per D-04).
- Multi-car bundle export (exporting multiple VINs in a single file) — Phase 8 exports one VIN per `.vagprofile`.
</user_constraints>

<phase_requirements>
## Phase Requirements

| ID | Description | Research Support |
|----|-------------|------------------|
| PROF-01 | `vagcan export-profile <VIN>` compiles a versioned, self-contained, single-source (ODIS or VCDS, never mixed) car profile bundle from `~/.vagcan/` containing vehicle metadata, identified ECU inventory (`units.json` with CAN IDs / `F187` / `F19E`), resolved measurement channels & scaling formulas, ODX-scoped DTC fault dictionary, and optional `dash.toml` pages/alarms. | `crates/data/vag-data-profile` schema (`schema_version = 1`), single-source extraction via `vag_cli_core::source::run`, `extracted::open_run().for_car(Some(vin))`, `plan::available`, `unit_names::UnitNames::for_run_async`, `odisfaults::OdisFaults` / `faultnames::Namer` (with small public enumerators), and optional `dash::parse_input` + `dash::build`. |
| PROF-02 | `vagcan export-profile <VIN> -o <path>` writes the profile bundle atomically to disk with integrity digest and schema version (verified by unit and `trycmd` e2e tests on synthetic fixtures). | Pure-Rust RFC 1952 gzip via `flate2` (`rust_backend`, already in `Cargo.lock`) + `sha2 = "0.10"` SHA-256 digest + atomic temp-and-rename via `vag_cli_core::datadir::replace_file`; verified by ODIS-only, VCDS-only, and two-sources unit + `trycmd` e2e tests. |
| PROF-03 | `vagcan export-profile <VIN> --qr` serves the profile bundle over a LAN HTTP server bound to the local network with a per-run 128-bit CSPRNG token, renders the download URL as a UTF-8 QR code directly in the terminal, and runs until Ctrl-C (per locked decision D-04). | Zero-framework `tokio::net::TcpListener` HTTP/1.1 server modeled on `crates/cli/vag-cli-diag/src/dash/edit.rs`, `getrandom = "0.4"` 128-bit token, constant-time `same_secret` check, UDP routing-table LAN IPv4 auto-detection (+ `--host`/`--port`), `qrcodegen = "1.8"` UTF-8 half-block rendering, and `vag_cli_core::interrupt` Ctrl-C handling. |
</phase_requirements>

## Project Constraints (from GEMINI.md / AGENTS.md)

All directives below carry the same authority as locked decisions (`GEMINI.md` / `AGENTS.md`):

- **Commit messages:** Conventional Commits (`feat:`, `fix:`, `refactor:`, `docs:`, `chore:`), impersonal subjects, ending with `Assisted-By: <Model Name> <noreply@provider>` (never `Co-Authored-By:`).
- **Verification via `just`:** Always run `just check` (`fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `research-check`, `fw-check`, `fw-ram`, `dead-code`) before finishing (`justfile:319`).
- **Rust edition & MSRV:** Rust edition `2024`, `rust-version = "1.85"` (`Cargo.toml:79-82`), hard tabs (`tab_spaces = 2`, `max_width = 150`, Unix newlines in `rustfmt.toml`). Run `just fmt` before committing.
- **Dead-code check:** `RUSTFLAGS="--force-warn dead_code" cargo check --workspace` (never `--all-targets`) fails on any dead symbol under `crates/` (`justfile:308-316`).
- **Firmware RAM budget:** `just fw-ram` enforces ESP32-C3 static-RAM limits (`vag-dash-fw` does not link `vag-data-profile`, so Phase 8 has a **0-byte** firmware static-RAM delta).
- **Read-only UDS safety:** Never add a write service; Phase 8 is 100% offline and opens no CAN/BLE adapter.
- **No car-specific data in code:** Never hardcode DIDs, scalings, unit names, part numbers, or VINs in Rust; all data comes from `~/.vagcan/` (owned by `vag_cli_core::datadir`).
- **Single source per run (enforced by tests):** `crates/cli/vag-cli-core/tests/source_guard.rs` statically scans all 5 CLI crates and **fails `cargo test`** if any non-owner file calls `cache_of(`, `open_from(`, `.caches()`, `project::vcds()`, `project::vcds_at(`, `project::current()`, `stores.vcds.cache()`, `.vcds.names()`, or `stores_or_vcds()`, or writes literal `'·'`/`'•'` instead of `vag_cli_core::marks`.
- **CLI output conventions:** Data on stdout (invariant across `-v`/`-vv`), status/notes/QR/warnings on stderr, `vag_cli_core::marks::facts` for ` · ` joins, `datadir::tilde` for `~` paths, `cargo`-style `error:` / `help:` / `note:` via `vag_cli_core::report::Advice`, colour only on TTY.
- **Naming convention:** Crate directory == package name (`crates/<family>/<pkg>`, `Cargo.toml:30-39`).

## Summary

Phase 8 should introduce a tiny, self-contained pure-Rust library crate `crates/data/vag-data-profile` and a new offline CLI module `crates/cli/vag-cli-diag/src/export_profile.rs` wired as top-level subcommand `Command::ExportProfile` in `crates/cli/vag-cli/src/main.rs`. Making `vag-data-profile` completely independent of `vag-data-labels`, `vag-data-db`, `rusqlite`, `rayon`, and `tokio` gives Phase 9's Android `cargo-ndk` + UniFFI crate a minimal, C-free dependency graph (`vag-uds-transport` + `vag-uds-client` with `default-features = false` + `vag-data-profile`), while sharing the exact `schema_version = 1` structs, RFC 1952 gzip+JSON codec, SHA-256 verifier, raw UDS bit/byte field extractor, linear/enum/anchor scaling engine, and DTC lookup logic.

On the extraction side, the codebase already enforces single-source isolation via `vag_cli_core::source::Run`, `extracted::open_run(&run).for_car(Some(vin))`, `plan::available`, `unit_names::UnitNames::for_run_async`, and `dash::build`. Only two small read-only accessors are missing to enumerate every ECU's complete ODX-scoped DTC fault dictionary without duplicating policy: `UnitCatalogue::codes()` in `crates/data/vag-data-labels/src/dtc.rs` (for VCDS) and `OdisFaults::open_run()` + `OdisFaults::all_named()` in `crates/cli/vag-cli-diag/src/odisfaults.rs` (for ODIS). Because `flate2` (v1.1.10 with pure-Rust `miniz_oxide` + `crc32fast`) and `getrandom` (v0.4.3) are already in `Cargo.lock`, Phase 8 needs only two minimal, audited pure-Rust crates: `sha2 = "0.10"` (pinned to `0.10` because `0.11.3` bumps MSRV to `1.88`, above the workspace's `1.85`) and `qrcodegen = "1.8"` (zero transitive dependencies).

**Primary recommendation:** Create `crates/data/vag-data-profile` (depending only on `serde`, `serde_json`, `flate2` `rust_backend`, and `sha2 0.10`) for the canonical `CarProfile` schema, codec, SHA-256 verification, and UDS decoding; implement `vagcan export-profile` and its `edit.rs`-style LAN HTTP/QR server in `crates/cli/vag-cli-diag/src/export_profile.rs` with strict `source_guard.rs` compliance and independent ODIS-only, VCDS-only, and two-source test coverage.

## Architectural Responsibility Map

| Capability | Primary Tier | Secondary Tier | Rationale |
|------------|-------------|----------------|-----------|
| `CarProfile` schema (`v1`), gzip-JSON encode/decode, SHA-256 hash/verify, UDS field extraction & scaling, DTC lookup | Shared Data Library (`crates/data/vag-data-profile`) | Phase 9 Android Rust Core (`apps/android/` UniFFI consumer) | Pure-Rust, zero C/SQLite/CLI/async deps; compiled natively on laptop in Phase 8 and cross-compiled to `arm64-v8a` in Phase 9 so serializer and deserializer can never drift. |
| Single-source offline data extraction (`units.json`, ODIS/VCDS channels, proven `measurements/`, ODX-scoped DTCs, optional `dash.toml`) | CLI Diagnostics Crate (`crates/cli/vag-cli-diag/src/export_profile.rs`) | `vag-cli-core` (`source`, `extracted`, `plan`, `units`, `dash`, `unit_names`, `datadir`), `odisfaults`, `faultnames` | Keeps all `~/.vagcan/` filesystem/SQLite/ODIS/VCDS policy in the existing desktop CLI layer and obeys `source_guard.rs`. |
| Tokenized LAN HTTP/1.1 server, primary LAN IPv4 detection, UTF-8 half-block QR rendering | CLI Diagnostics Crate (`crates/cli/vag-cli-diag/src/export_profile.rs` or `export_profile/serve.rs` + `qr.rs`) | `vag-cli-core::interrupt` (Ctrl-C) | Mirrors `vag-cli-diag/src/dash/edit.rs` (`tokio::net::TcpListener` + `getrandom` + `same_secret`); serves strictly in-memory bytes. |
| Command-line parsing, global flag scoping (`--project`, `--source`, `-v`; no `--slcan`), `source::check()` pre-flight | CLI Binary Surface (`crates/cli/vag-cli/src/main.rs`) | — | Per `Cargo.toml:23-24`, `vag-cli` is strictly clap declarations and dispatch. |

## Standard Stack

### Core
| Library | Version | Purpose | Why Standard |
|---------|---------|---------|--------------|
| `serde` + `serde_json` | `1.0.228` / `1.0.150` (`workspace = true`) | Canonical JSON serialization of `CarProfile` (`schema_version = 1`) | Already pinned in workspace `[VERIFIED: Cargo.toml:89-90]` and `Cargo.lock`. |
| `flate2` | `1.1` (`1.1.10` in `Cargo.lock`, `default-features = false, features = ["rust_backend"]`) | RFC 1952 gzip compression (`GzEncoder`) & decompression (`GzDecoder`) | Already in `Cargo.lock` `[VERIFIED: Cargo.lock]`, MSRV `1.67.0` `[VERIFIED: cargo info flate2@1.1.10]`, uses pure-Rust `miniz_oxide` + `crc32fast` with zero C `zlib` deps `[CITED: docs.rs/flate2]`, making `.vagprofile` inspectable via `gzip -dc` and trivially cross-compilable for Android `arm64-v8a`. |
| `sha2` | `0.10` (`0.10.9`, `default-features = false`) | Pure-Rust SHA-256 digest & verification | RustCrypto standard (`43.4M/wk` downloads, `[VERIFIED: crates.io]`), pure Rust `[CITED: docs.rs/sha2]`. **Must pin `0.10` (not `0.11`)** because `sha2 0.11.3` declares `rust-version = "1.88"` `[VERIFIED: cargo info sha2@0.11.3]`, exceeding workspace MSRV `1.85` `[VERIFIED: Cargo.toml:81]`. |
| `qrcodegen` | `1.8` (`1.8.0`) | Pure-Rust QR code matrix encoding (`QrCode::encode_text`) | Nayuki's reference implementation, MIT license, **zero transitive dependencies**, `458k/wk` downloads `[VERIFIED: crates.io]`, `[CITED: docs.rs/qrcodegen/1.8.0]`. |
| `getrandom` | `0.4` (`0.4.3` in `Cargo.lock`) | OS CSPRNG 128-bit per-run download token | Already a direct dependency of `vag-cli-diag` (`crates/cli/vag-cli-diag/Cargo.toml:36`) and used in `dash/edit.rs:175-179`. |
| `tokio` | `1` (`1.52.3`, `workspace = true`) | LAN HTTP/1.1 `TcpListener` server + timeouts + Ctrl-C | Already a direct dependency of `vag-cli-diag` with `["rt-multi-thread", "macros", "signal", "io-std", "io-util", "sync", "time", "net"]` `[VERIFIED: crates/cli/vag-cli-diag/Cargo.toml:23]`. |
| `chrono` | `0.4` (`0.4.45`, `default-features = false, features = ["clock", "std"]`) | RFC 3339 UTC `exported_at` timestamp | Already a direct dependency of `vag-cli-diag` `[VERIFIED: crates/cli/vag-cli-diag/Cargo.toml:26]`. |

### Supporting
| Library | Version | Purpose | When to Use |
|---------|---------|---------|-------------|
| `tempfile` | `3` | Isolated temp directories in unit & integration tests | Already in `dev-dependencies` across workspace `[VERIFIED: crates/cli/vag-cli-diag/Cargo.toml:71]`. |
| `trycmd` | `0.15` | Black-box CLI stdout/stderr/exit-code e2e tests | Already used by `crates/cli/vag-cli/tests/e2e.rs` (`just e2e`) `[VERIFIED: crates/cli/vag-cli/Cargo.toml:65]`. |

### Alternatives Considered
| Instead of | Could Use | Tradeoff |
|------------|-----------|----------|
| `flate2` (`rust_backend`) | Raw `miniz_oxide` + manual RFC 1952 header + `crc32fast` | `flate2 1.1.10` is **already in `Cargo.lock`** and wraps `miniz_oxide` + `crc32fast` cleanly; hand-rolling the 10-byte gzip header, CRC32 trailer, and ISIZE trailer saves zero dependencies and risks edge-case bugs (e.g., concatenated gzip streams, trailer validation). |
| `qrcodegen = "1.8"` | `qrcode = { version = "0.15", default-features = false }` | Both are verified `OK` (`qrcode 0.15.0` has MSRV `1.85.0` and built-in `unicode::Dense1x2`). `qrcodegen 1.8.0` has zero transitive dependencies and writing a 25-line UTF-8 half-block renderer gives exact control over quiet zone + TTY black-on-white ANSI vs `NO_COLOR` dark-terminal polarity. Either is viable; `qrcodegen` is leaner. |
| `sha2 = "0.10"` | Hand-rolled FIPS 180-4 SHA-256 | Never hand-roll cryptographic primitives (ASVS V6); `sha2 0.10` is audited RustCrypto standard. |
| Dedicated `crates/data/vag-data-profile` | Module inside `vag-data-labels` or `vag-data-db` | `vag-data-db` pulls `rusqlite` (C SQLite); `vag-data-labels` pulls `rayon` + ODIS/VCDS parsers. A dedicated `crates/data/vag-data-profile` keeps Phase 9's Android `cargo-ndk` build free of `rusqlite`, `rayon`, and desktop parser weight. |

**Installation (Cargo.toml edits):**
- Root `Cargo.toml`: add `"crates/data/vag-data-profile"` to `workspace.members` under `# data/`.
- `crates/data/vag-data-profile/Cargo.toml`: `serde = { workspace = true }`, `serde_json = { workspace = true }`, `flate2 = { version = "1.1", default-features = false, features = ["rust_backend"] }`, `sha2 = { version = "0.10", default-features = false }`.
- `crates/cli/vag-cli-diag/Cargo.toml`: add `vag-data-profile = { path = "../../data/vag-data-profile" }` and `qrcodegen = "1.8"`.

**Version verification:** Verified via `cargo info` on 2026-12-31 against crates.io index:
- `flate2`: `1.1.10` locked in `Cargo.lock` (`1.2.0` latest; both MSRV `1.67.0`)
- `sha2`: `0.10.9` (compatible with MSRV `1.85`; `0.11.3` requires MSRV `1.88`)
- `qrcodegen`: `1.8.0` (latest, MIT)
- `qrcode`: `0.15.0` (latest, MSRV `1.85.0`)
- `crc32fast`: `1.5.2` locked in `Cargo.lock` (`1.5.6` latest)
- `getrandom`: `0.4.3` locked in `Cargo.lock`

## Package Legitimacy Audit

Verified via `gsd_run query package-legitimacy check --ecosystem crates` on 2026-12-31:

| Package | Registry | Published | Downloads | Source Repo | Verdict | Disposition |
|---------|----------|-----------|-----------|-------------|---------|-------------|
| `sha2` | crates.io | 2016-05-06 | 43.4M/wk | `https://github.com/RustCrypto/hashes` | `[OK]` | Approved (`0.10` for MSRV 1.85) |
| `flate2` | crates.io | 2014-11-11 | 25.8M/wk | `https://github.com/rust-lang/flate2-rs` | `[OK]` | Approved (`1.1`, already in `Cargo.lock`) |
| `crc32fast` | crates.io | 2018-11-13 | 27.4M/wk | `https://github.com/srijs/rust-crc32fast` | `[OK]` | Transitive via `flate2`, already in `Cargo.lock` |
| `miniz_oxide` | crates.io | 2017-10-10 | 34.1M/wk | `https://github.com/Frommi/miniz_oxide` | `[OK]` | Transitive via `flate2`, already in `Cargo.lock` |
| `qrcodegen` | crates.io | 2017-09-06 | 458K/wk | `https://github.com/nayuki/QR-Code-generator` | `[OK]` | Approved (zero deps, MIT) |
| `qrcode` | crates.io | 2014-11-28 | 1.07M/wk | `https://github.com/kennytm/qrcode-rust` | `[OK]` | Approved alternative (`default-features = false`) |
| `getrandom` | crates.io | 2019-01-19 | 88.3M/wk | `https://github.com/rust-random/getrandom` | `[OK]` | Approved (already in `vag-cli-diag`) |

**Packages removed due to `[SLOP]` verdict:** none
**Packages flagged as suspicious `[SUS]`:** none

## Architecture Patterns

### System Architecture Diagram

```text
~/.vagcan/
 ├── cars/<VIN>/units.json ─────────────────────────┐
 ├── data/<PROJECT>/{cache.sqlite,measurements/} ───┼─► source::run(&stores) [STRICT SINGLE SOURCE]
 ├── vcds/{cache.sqlite,names.json,registry.json} ──┤     ├── ODIS alone: extracted + odisfaults + unit_names(ODIS)
 ├── rod/{RD.rod,Codes*.dat,*.rod} ─────────────────┤     └── VCDS alone: extracted(for_car) + faultnames + unit_names(VCDS)
 ├── names.csv (owner glossary, source-agnostic) ───┤
 └── dash/<VIN>/dash.toml (optional) ───────────────┘
                                                    │
                                                    ▼
                                     vag-cli-diag::export_profile
                                     compile(vin, &stores, &run, ...)
                                                    │
                                                    ▼
                                      vag-data-profile::CarProfile
                                      (schema_version = 1, pure Rust)
                                                    │
                                    encode_gzip() + sha256_hex()
                                                    │
                       ┌────────────────────────────┴────────────────────────────┐
                       ▼                                                         ▼
          [default or -o <PATH>]                                              [--qr]
     datadir::replace_file(path, gz)                               In-memory Arc<Vec<u8>> + 128-bit
      (atomic temp file + rename)                                  CSPRNG token (getrandom) + LAN IPv4
                       │                                                         │
                       ▼                                           ┌─────────────┴──────────────┐
           stdout: card (path, VIN,                                ▼                            ▼
           source, counts, sha256)                      stderr: UTF-8 half-block     tokio::net::TcpListener
                                                        QR + Ctrl-C hint +           GET /profile.vagprofile
                                                        per-download log             ?t=<token>&sha256=<hex>
                                                                                     (constant-time token check)
                                                                                                │
                                                                                                ▼
                                                                                     Phase 9 Android App / curl
                                                                                     verify_sha256() -> decode_gzip()
```

### Recommended Project Structure

```text
crates/data/vag-data-profile/
├── Cargo.toml                  # serde, serde_json, flate2 (rust_backend), sha2 0.10
└── src/
    ├── lib.rs                  # SCHEMA_VERSION = 1, CarProfile types, encode/decode/verify, re-exports
    └── decode.rs               # Pure UDS raw bit/byte extraction, Linear/Enum/Anchor scaling, DTC lookup

crates/cli/vag-cli-diag/src/
├── export_profile.rs           # Command entry point, VIN auto-pick, single-source extraction, card output
└── export_profile/
    ├── qr.rs                   # qrcodegen -> UTF-8 half-block renderer (TTY black-on-white + NO_COLOR fallback)
    └── serve.rs                # LAN IPv4 detection, 128-bit token, HTTP/1.1 in-memory server (stays open until Ctrl-C)
```

Plus minimal touchpoints in existing files:
- `Cargo.toml` — register `"crates/data/vag-data-profile"` in `workspace.members`.
- `crates/data/vag-data-labels/src/dtc.rs` — add `pub fn codes(&self) -> impl Iterator<Item = u32> + '_` on `UnitCatalogue`.
- `crates/cli/vag-cli-diag/src/odisfaults.rs` — add `pub fn open_run(run: &vag_cli_core::source::Run) -> Option<OdisFaults>` (or `open_cache`) and `pub fn all_named(&self, unit: &UnitTexts) -> Vec<(u32, Naming)>`.
- `crates/cli/vag-cli-diag/src/lib.rs` — add `pub mod export_profile;`.
- `crates/cli/vag-cli/src/main.rs` — add `Command::ExportProfile`, register `"export-profile"` in `GLOBALS_APPLY` (`"project"` and `"source"`, NOT `"slcan"`), add `Command::ExportProfile { .. } => true` in `names_label_data`, dispatch to `export_profile::run`, and mention in `long_about()`.

### Pattern 1: Self-Contained `vag-data-profile` Schema (`schema_version = 1`)

**What:** A versioned, self-contained JSON schema with exact bit-level UDS field descriptions, lossless scaling variants, ODX-scoped per-ECU DTC tables, and optional resolved `dash.toml` configuration.

**Exact in-repo source types verified this session:**
1. **`UnitIdentity`** (`[VERIFIED: crates/cli/vag-cli-core/src/plan.rs:191-208]`):
   ```rust
   pub struct UnitIdentity {
       pub request: u16,
       pub part_number: Option<String>,
       pub odx_name: Option<String>,
       pub odx_version: Option<String>,
       pub component: Option<String>,
   }
   ```
   And `units.json` on disk (`[VERIFIED: crates/cli/vag-cli-core/src/units.rs:252-271]`):
   ```rust
   struct File { vin: String, units: Vec<Row> }
   struct Row {
       request: String,
       part_number: Option<String>,
       odx_name: Option<String>,
       odx_version: Option<String>,
       component: Option<String>,
   }
   ```
   CAN response ID derivation (`[VERIFIED: crates/uds/vag-uds-client/src/address.rs:41-73]`):
   ```rust
   const ISO_FIRST: u16 = 0x7E0;
   const ISO_LAST: u16 = 0x7E7;
   const ISO_OFFSET: u16 = 8;
   pub(crate) const VW_FIRST: u16 = 0x700;
   pub const VW_LAST: u16 = 0x7BF;
   const VW_OFFSET: u16 = 0x6A;
   const STANDARD_ID_LAST: u16 = 0x7FF;
   // UnitAddress::from_request(request): ISO -> request + 8, VW -> request + 0x6A (if <= 0x7FF)
   ```

2. **`RawForm`** (`[VERIFIED: crates/data/vag-data-labels/src/measure.rs:61-151]`):
   ```rust
   pub enum RawForm {
       U8First,
       U8Second,
       U16Be,
       U16Le,
       I16Be,
       U24Be,
       U32Be,
       Int { byte_offset: u8, byte_length: u8, signed: bool, big_endian: bool },
       Bits { bit_offset: u32, bit_length: u8, signed: bool },
   }
   ```
   Every variant reduces losslessly to `{ bit_offset: u32, bit_length: u8, signed: bool, big_endian: bool }`:
   - Whole-byte (`bit_offset % 8 == 0 && bit_length % 8 == 0`, `byte_length in 1..=4`): big-endian or little-endian, two's-complement sign extension when `signed`, or `i32::try_from(wide).ok()` when unsigned (refusing `> i32::MAX` rather than wrapping negative — exact parity with `measure.rs:195,249`).
   - Sub-byte / unaligned (`Bits`): within one byte (`(bit_offset % 8) + u32::from(bit_length) <= 8`, `bit_length in 1..=8`), **LSB-first** per ASAM MCD-2D (`shift = bit_offset % 8`, `raw = (byte >> shift) & mask`), sign-extended when `signed && bit_length > 1` (exact parity with `measure.rs:198-220`).

3. **`Scaling` and `Level`** (`[VERIFIED: crates/data/vag-data-labels/src/catalog.rs:55-83,113-194]`):
   ```rust
   pub enum Scaling {
       Linear(LinearScale), // { factor: f64, offset: f64 }
       Enum { levels: Vec<Level> }, // Level { lower: i32, upper: i32, name: String }
       Anchor { raw: i32, value: f64 },
   }
   ```
   - `Scaling::Enum` lookup rule (`catalog.rs:170-194`): bounded intervals (`lower != i32::MIN && upper != i32::MAX`) are matched **first** in table order; unbounded catch-all intervals (`i32::MIN` or `i32::MAX`, representing ODX `INFINITE`) are matched **after** all bounded intervals in table order. Unmatched raw values return `None` (never guessed).
   - `Scaling::Anchor` matches ONLY when `raw == anchor.raw`; any other value returns `None` (never extrapolated).

4. **`dash::Plan` (optional `dash.toml`)** (`[VERIFIED: crates/cli/vag-cli-core/src/dash.rs:1246-1421]`):
   - `Plan` has `vin`, `language`, `units`, `channels` (`unit`, `did`, `bit_offset`, `bit_length`, `signed`, `big_endian`, `factor`, `offset`, `decimals`, `unit_text`, `label`, `proven`, `hz`, `source`, `setpoint`, `zero_at_rest`), `pages` (`Page::Values { title, cells, volts }` | `Page::Chart { title, channel, min, max, volts }`), `alarms` (`Alarm { channel, page, rule: AlarmRule::Bounds { max, min } | AlarmRule::Drift { specified, percent, off_percent, hold_ms, min_setpoint } }`), `stopwatch` (`Stopwatch { speed, km_h_per_unit, marks }`), `strip` (`Strip { volts }`), `standstill` (`Standstill::Speed { channel }`).
   - Note: `stalk` and `buttons` are ESP32-C3 hardware-specific (GPIO pins / cruise lever), whereas `pages`, `channels`, `alarms`, `stopwatch`, `strip`, and `standstill` are directly consumable by Phase 9 & Phase 10 Android Auto (`AAUI-02`, `AAUI-03`, `AAUI-04`)!

**Recommended `CarProfile` schema (`crates/data/vag-data-profile/src/lib.rs`):**
```rust
pub const SCHEMA_VERSION: u32 = 1;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct CarProfile {
    pub schema_version: u32,
    pub vin: String,
    pub exported_at: String,          // RFC 3339 UTC, e.g. "2026-12-31T13:30:00Z"
    pub source: ProfileSource,        // Single source provenance: "odis" or "vcds"
    pub language: String,             // Effective display language ("en" / "ru")
    pub units: Vec<UnitProfile>,      // Sorted by request_id
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub dash: Option<DashProfile>,    // Present when ~/.vagcan/dash/<VIN>/dash.toml resolves cleanly
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ProfileSource {
    pub kind: SourceKind,             // SourceKind::Odis ("odis") | SourceKind::Vcds ("vcds")
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub project: Option<String>,      // ODIS project id (e.g. "SK37X"); None for VCDS
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub fault_language: Option<String>, // Declared fault text language if known
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct UnitProfile {
    pub request_id: u16,              // CAN TX id (e.g. 0x7E0)
    pub response_id: u16,             // CAN RX id (e.g. 0x7E8) via UnitAddress::from_request
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub number: Option<u8>,           // VW short diagnostic address (e.g. 0x01) from active source
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,         // Source unit name (e.g. "Engine") from active source
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub part_number: Option<String>,  // F187
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub odx_name: Option<String>,     // F19E
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub odx_version: Option<String>,  // F1A2
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub component: Option<String>,    // F197
    pub channels: Vec<ChannelProfile>, // Sorted by (did, bit_offset)
    pub dtcs: BTreeMap<String, DtcEntry>, // Keyed by 6-char uppercase hex 24-bit code, e.g. "000129"
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ChannelProfile {
    pub did: u16,
    pub bit_offset: u32,
    pub bit_length: u8,
    pub signed: bool,
    pub big_endian: bool,
    pub name: String,                 // Effective label (glossary / VCDS names.json / def.name)
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub raw_name: String,             // Original catalog/ODIS def.name when `name` differs
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub unit: String,                 // Engineering unit ("°C", "bar", "/min", "")
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub text_id: Option<String>,      // IDE##### / MAS##### / VCDS text id
    pub proven: bool,                 // True only for drive-proven measurements/ rows
    pub scaling: ProfileScaling,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "lowercase")]
pub enum ProfileScaling {
    Linear { factor: f64, offset: f64 },
    Enum { levels: Vec<ProfileLevel> },
    Anchor { raw: i32, value: f64 },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ProfileLevel {
    pub lower: i32,
    pub upper: i32,
    pub name: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DtcEntry {
    pub code: u32,                    // 24-bit raw fault number (big-endian [b0, b1, b2])
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub display_code: Option<String>, // e.g. "P000129" / "B1168F2"
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub text: Option<String>,         // Flattened single-line fault description
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub level: Option<u32>,           // ODIS LEVEL when present (None for VCDS)
    pub settled: bool,                // false when ODIS matched only by family / variants disagree
}
```

**Why `dtcs: BTreeMap<String, DtcEntry>` (keyed by 6-hex string `"000129"`):**
- JSON object keys MUST be strings; `"000129"` is deterministic (`BTreeMap`), human-inspectable with `gzip -dc | jq`, and matches `vag_cli_diag::faults::code_hex([b0, b1, b2])` (`[VERIFIED: crates/cli/vag-cli-diag/src/faults.rs:70-72]`).
- `CarProfile::lookup_dtc(&self, request_id: u16, raw_code: [u8; 3]) -> Option<&DtcEntry>` formats `{:02X}{:02X}{:02X}` and looks up in O(log N) directly for Phase 9/10 `AAUI-05`.
- Note on `DtcEntry` size: a typical VAG car with 15–20 ECUs has ~3,000–8,000 channels + ~5,000–15,000 ODX-scoped DTC rows across those 15–20 variants. As JSON that is ~2–4 MB raw, which gzip compresses to **~200–450 KB** — transfers over LAN HTTP in <50 ms! `[ASSUMED]` (size estimate based on reference project counts in `extracted.rs:3` & `odisfaults.rs:550`).

### Pattern 2: Strict Single-Source Extraction (Satisfying `source_guard.rs`)

**What:** Follow the exact `source::Run` pipeline so `crates/cli/vag-cli-core/tests/source_guard.rs` passes without adding any exception to `ALLOWED`.

**Exact sequence:**
1. **Pre-flight in `vag-cli/src/main.rs`:** Register `"export-profile"` in `GLOBALS_APPLY` (`"project"` and `"source"`, NOT `"slcan"`) and return `true` from `names_label_data` so `vag_cli_core::source::check()?` runs before anything else (`[VERIFIED: crates/cli/vag-cli/src/main.rs:137-191,779-807]`).
2. **Resolve VIN:**
   - If `vin: Some(v)`: call `let record = vag_cli_core::datadir::units_record(&v)?;` (validates ISO 3779 alphanumeric via `car_folder` — refuses `../` path traversal `[VERIFIED: crates/cli/vag-cli-core/src/datadir.rs:507-513]`), then `units::read_record(&record)?.ok_or_else(|| dash::no_record(&v, &record))?`.
   - If `vin: None`: call `let cars = vag_cli_core::units::recorded_cars()?;` (`[VERIFIED: crates/cli/vag-cli-core/src/units.rs:119-121,212-226]`):
     - `cars.len() == 1` → take `(cars[0].vin, cars[0].units)`.
     - `cars.is_empty()` → return `cargo`-style error (`error: no recorded cars under ~/.vagcan/cars/` + `help: connect to the car and run \`vagcan units --identify\` or \`vagcan watch\` once`).
     - `cars.len() > 1` → return `cargo`-style error listing every VIN (`error: several cars are recorded: <VIN1>, <VIN2>` + `help: name one: \`vagcan export-profile <VIN>\``).
3. **Open the run's single source:**
   - `let stores = vag_cli_core::project::stores()?;`
   - `let run = vag_cli_core::source::run(&stores)?.ok_or_else(...)?;` (always `Some` when `stores()` succeeded because `stores()` returns `NoLabelData` when neither source is set up `[VERIFIED: crates/cli/vag-cli-core/src/project.rs:156-172]`).
   - Install unit names from the single run: `let unit_names = vag_cli_core::unit_names::UnitNames::for_run_async().await;` and `unit_names.install(&units);` (so `dash.toml` short-number references resolve identically to `dev dash build` `[VERIFIED: crates/cli/vag-cli-diag/src/dash/edit.rs:81]`).
   - If `run.source == Source::Vcds`, run `vag_cli_core::registry::ensure_async(units.clone()).await;` (matches `dash/edit.rs:89` & `dash.rs:154` so any newly recorded car unit gets its VCDS registry rows extracted if the install is present, and degrades gracefully if absent).
   - Open extracted channels: `let extracted = vag_cli_core::extracted::open_run(&run).for_car(Some(&vin));` (`[VERIFIED: crates/cli/vag-cli-core/src/extracted.rs:174-194,302-319]`).
   - Open proven rows: `let catalog_store = vag_data_labels::catalog::CatalogStore::open(stores.measurements_dir());` (`[VERIFIED: crates/cli/vag-cli-diag/src/dash/edit.rs:239]`).
   - Resolve all channels: `let all_channels = vag_cli_core::plan::available(&catalog_store, &extracted, &units);` (`[VERIFIED: crates/cli/vag-cli-core/src/plan.rs:220-281]`).
     - **Important nuance:** `plan::available` prepends the standard SAE J1979 OBD-II mirror rows (`0xF4xx`) on `ENGINE` (`0x7E0`) even if `units` does not contain `0x7E0` (`plan.rs:222-236`). Filter `all_channels` to only `request` IDs present in `units` so a synthetic fixture without `0x7E0` does not fabricate a phantom engine unit, while any car with `0x7E0` gets both its own channels and OBD-II mirrors (with the unit's own rows overriding mirrors at the same field, as `plan::available` already guarantees).
4. **Resolve ODX-scoped DTC fault dictionary per unit (single source only!):**
   - When `run.source == Source::Odis`:
     - Open via new `OdisFaults::open_run(&run)` inside `crates/cli/vag-cli-diag/src/odisfaults.rs` (reads `run.cache()`, never touches `vcds/` or `rod/`!).
     - For each unit with `odx_name: Some(odx)`: call `let texts = odis.unit(odx, unit.odx_version.as_deref().unwrap_or(""));` and iterate `odis.all_named(&texts)` (deduplicating raw 24-bit codes in `BTreeSet<u32>` order and calling `odis.name(&texts, code_bytes)` so `[faults] language` preference and `confirmed`/`disagrees` match `vagcan faults` identically).
   - When `run.source == Source::Vcds`:
     - Open VCDS fault namer only when `faultnames::has_fault_labels(&vcds_root)` is true (using `run.store.rod_keys()` and `project::rod_pool()?`, matching `faults.rs:515-520`! Never touches ODIS `cache.sqlite`!).
     - Note: if `rod/` has no fault labels (as in `tests/e2e/two-sources/` and `tests/e2e/vcds-only/`), emit empty `dtcs` maps and a `-v` note (`note: VCDS installation has no fault text — exported without DTC descriptions`), NEVER fail and NEVER fall back to ODIS!
     - If `rod/` has fault labels and keys, for each unit with `odx_name: Some(odx)`: call `namer.unit(odx, version)`; on `UnitLookup::Found { catalogue, .. }`, iterate `catalogue.codes()` and map `Naming::Named { text, sae, failure_type }` into `DtcEntry` (with `display_code` formatted identically to `faults.rs:528-532`: `"{sae}{ftb:02X}"` or `"{sae}"`, `text` flattened with `.replace('\n', " / ")`, `settled: sealed_before.is_none()`). On `Locked`/`NoFile`/`Mismatched`/`NoData`, emit empty `dtcs` for that unit + `-v` note from `faultnames::unit_note`.
5. **Resolve optional `dash.toml`:**
   - Check `let dash_path = vag_cli_core::datadir::dash_dir(&vin)?.join("dash.toml");`.
   - If `!dash_path.is_file()` → `dash = None`.
   - If present → read UTF-8, `dash::parse_input(&text)`, verify `input.vin.eq_ignore_ascii_case(&vin)`, then `dash::build(&input, &catalog_store, &extracted, &units, default_language)`.
   - On `Ok(built)` → map `built.plan` (`pages`, `channels`, `alarms`, `stopwatch`, `strip`, `standstill`, `language`) into `DashProfile`.
   - On `Err(why)` (e.g., `dash.toml` references a channel only the *other* source describes, as in `tests/e2e/two-sources/one-source.md:55-60`!) → emit `vag_cli_core::say!("warning: skipped {}: {why}", datadir::tilde(&dash_path));` on stderr and set `dash = None`, rather than blocking profile export or leaking the other source!

### Pattern 3: Tokenized LAN HTTP/1.1 Server + UTF-8 Half-Block QR (`--qr`)

**What:** Reuses the exact zero-framework `tokio::net::TcpListener` architecture proven in `crates/cli/vag-cli-diag/src/dash/edit.rs` (`[VERIFIED: crates/cli/vag-cli-diag/src/dash/edit.rs:175-179,485-565,826-896]`).

**Key design details:**
1. **LAN IPv4 detection (`detect_lan_ipv4`)**:
   - If `--host <IP>` is passed: parse `std::net::IpAddr` (or `Ipv4Addr` — validate non-unspecified `0.0.0.0`, return `cargo`-style error if invalid).
   - Otherwise probe OS routing table via `std::net::UdpSocket::bind("0.0.0.0:0")` + `.connect(probe)` across `["192.0.2.1:80", "192.168.1.1:80", "10.255.255.255:80", "172.16.0.1:80"]` (UDP `connect` performs a local kernel route lookup and **never sends a packet**). Accept the first `IpAddr::V4(ip)` where `!ip.is_loopback() && !ip.is_unspecified() && !ip.is_link_local()`.
   - If none succeeds, fail with:
     `error: could not detect a local network IPv4 address`
     `help: pass your LAN IP explicitly: \`vagcan export-profile <VIN> --qr --host <IP>\``
   - **Bind address:** If `--host` is explicitly loopback (`127.0.0.1`, e.g. in automated tests), bind `("127.0.0.1", port)` (avoids macOS firewall dialogs during tests!). Otherwise bind `("0.0.0.0", port)` (with `port = cli_port.unwrap_or(0)`) so connections arriving on the chosen LAN NIC always succeed, and embed `<host>:<actual_port>` in the QR URL.
2. **Per-run 128-bit CSPRNG token & URL format:**
   - `let mut raw = [0u8; 16]; getrandom::fill(&mut raw)?;` → 32 lowercase hex chars (`[VERIFIED: crates/cli/vag-cli-diag/src/dash/edit.rs:175-179]`).
   - Canonical URL:
     `http://<host>:<port>/profile.vagprofile?t=<32-hex-token>&sha256=<64-hex-sha256>`
   - Query-param parsing: split `target` at `'?'`, require path `== "/profile.vagprofile"`, split query on `'&'`, find `t=<val>` (reject duplicate `t=` params), compare with constant-time `same_secret(val.as_bytes(), token.as_bytes())` (`[VERIFIED: crates/cli/vag-cli-diag/src/dash/edit.rs:563-565]`).
   - **Never log the token value** in request/error logs (log path + status + peer IP only).
   - Strict HTTP responses:
     - Malformed request line / header → `400 Bad Request`
     - Header > 16 KiB → `431 Request Header Fields Too Large`
     - Method not `GET` or `HEAD` → `405 Method Not Allowed` (`Allow: GET, HEAD`)
     - Path != `/profile.vagprofile` → `404 Not Found`
     - Missing or wrong `t` query param → `403 Forbidden`
     - Valid `GET`/`HEAD` → `200 OK` with `Content-Type: application/gzip`, `Content-Disposition: attachment; filename="<VIN>.vagprofile"`, `Content-Length: <len>`, `X-Vagcan-Sha256: <sha256>`, `X-Content-Type-Options: nosniff`, `Cache-Control: no-store`, `Connection: close`, body from `Arc<Vec<u8>>` (omitted for `HEAD`).
   - On every `200 OK` `GET` after write completes, log on stderr:
     `vag_cli_core::say!("sent      {} {} to {}", bytes.len(), plural(bytes.len(), "byte"), peer.ip());`
   - Server stays alive in `loop { listener.accept().await ... }` until Ctrl-C (`SIGINT`), handled cleanly by `vag_cli_core::interrupt::run` (`[VERIFIED: crates/cli/vag-cli/src/main.rs:733-736]`).
3. **UTF-8 half-block QR rendering (`qr.rs`):**
   - Encode URL with `qrcodegen::QrCode::encode_text(url, QrCodeEcc::Medium)` (`[CITED: docs.rs/qrcodegen/1.8.0]`).
   - Use a **2-module quiet zone** around the matrix (at URL length ~154 chars, Version 9 is `53×53` → `57` columns × `29` rows — fits comfortably in an 80-column terminal!).
   - Pair vertical rows `(y, y + 1)` into Unicode half-blocks (`' '`, `'▀'` `\u{2580}`, `'▄'` `\u{2584}`, `'█'` `\u{2588}`):
     - **When stderr is a TTY and colour is enabled** (`Colour::for_stderr() == Colour::Always`): prefix each line with `\x1b[30;47m` (black foreground on white background) and suffix with `\x1b[0m`, rendering dark module as foreground (`█`/`▀`/`▄`) and light/quiet-zone as background (` `) — guarantees high-contrast **black-on-white** scanning on BOTH dark and light terminal themes!
     - **When `NO_COLOR` / non-TTY:** emit plain UTF-8 half-blocks with inverted dark-terminal polarity (`█` for light/quiet-zone, ` ` for dark module) so dark terminals still scan cleanly and output stays ANSI-free for tests.
4. **Stream discipline (`stdout` vs `stderr`):**
   - **stdout (data, invariant across `-v`):**
     - Summary card (`gh pr view` shape, matching `dash.rs:202-228`):
       - Line 1: `facts([vin, source_label, format!("schema v{SCHEMA_VERSION}")])`
       - Line 2: `facts([count(units, "unit"), count(channels, "channel"), count(dtcs, "fault text"), dash_fact])`
       - Line 3: `format!("sha256    {sha256}")`
       - When file written (default or `-o`): `WRITTEN` section with `datadir::tilde(&out_path)` + byte size
       - When `--qr`: `URL` section (or single URL line) with `http://<host>:<port>/profile.vagprofile?t=...&sha256=...`
   - **stderr (status, QR, notes, warnings, download log):**
     - When `--qr`: the rendered UTF-8 QR code + `say!("Scan on Pixel 9 (same Wi-Fi); Ctrl-C ends it")` + `note!("listening on {bind_addr}; pass --host <IP> if your phone cannot reach {host}")` + per-download `sent ...` lines.
     - At `-v`: source provenance, per-unit channel/DTC counts, skipped/unsealed VCDS `.rod` notes.

### Anti-Patterns to Avoid
- **Mixing ODIS and VCDS data:** Never open both caches or fall back to the other source for missing DTC texts or unit names. `source_guard.rs` enforces this mechanically.
- **Putting `vag-data-labels` or `rusqlite` in `vag-data-profile`:** Pulls `rayon` or C `libsqlite3` into Phase 9's Android `cargo-ndk` build. Keep `vag-data-profile` pure Rust with 4 tiny deps.
- **Auto-exiting after 1 HTTP request:** Contradicts locked decision **D-04** (user explicitly requested staying open until Ctrl-C so re-scanning or multi-device pickup works without restarting).
- **Serving files from disk in the `--qr` server:** Always serve from the in-memory `Arc<Vec<u8>>` bundle bytes — zero path traversal surface, zero race with disk edits.
- **Writing literal `'·'` in CLI source:** Fails `vag-cli-core/tests/source_guard.rs::no_literal_glyphs` immediately; always use `vag_cli_core::marks::facts` / `SEP`.

## Don't Hand-Roll

| Problem | Don't Build | Use Instead | Why |
|---------|-------------|-------------|-----|
| Gzip RFC 1952 header + CRC32 + deflate + ISIZE trailer | Manual header/trailer assembly around `miniz_oxide` | `flate2 = { version = "1.1", default-features = false, features = ["rust_backend"] }` | Already in `Cargo.lock`, pure Rust (`miniz_oxide` + `crc32fast`), handles CRC32/ISIZE verification and multi-member streams properly. |
| SHA-256 hashing | Custom FIPS 180-4 round function | `sha2 = { version = "0.10", default-features = false }` | Audited RustCrypto implementation; ASVS V6 forbids hand-rolled crypto. |
| QR code Reed-Solomon ECC & mask selection | Custom QR encoder | `qrcodegen = "1.8"` | Complex Galois field math, 8 mask penalties, format/version info bits; `qrcodegen` is zero-dep, MIT, battle-tested. |
| Atomic file write | `std::fs::write` | `vag_cli_core::datadir::replace_file` | Already handles unique PID+counter temp file in target dir, atomic rename, and cleanup on failure (`datadir.rs:308-326`). |
| VIN path-traversal validation | Custom regex / string replace | `vag_cli_core::datadir::units_record` / `car_dir` | Enforces ISO 3779 ASCII alphanumeric via `car_folder` (`datadir.rs:507-513`). |
| Single-source selection & car channel merge | Custom SQLite queries | `vag_cli_core::source::run`, `extracted::open_run`, `plan::available`, `unit_names::UnitNames` | Preserves proven-over-extracted precedence, VCDS `for_car` stem join, owner glossary `names.csv`, and `source_guard.rs` compliance. |

**Key insight:** Every piece of vehicle data resolution (unit identities, proven-vs-extracted precedence, VCDS `for_car` stem join, ODIS `[faults] language` selection, `dash.toml` strict validation) already has subtle, battle-tested edge cases solved in `vag-cli-core` and `vag-cli-diag`. Reusing those exact entry points ensures exported profiles match `vagcan watch`, `vagcan faults`, and `vagcan dev dash build` 100%.

## Common Pitfalls

### Pitfall 1: `sha2 0.11` Breaks Workspace MSRV (`1.85`)
**What goes wrong:** Running `cargo add sha2` resolves `sha2 0.11.3`, which declares `rust-version = "1.88"` (`[VERIFIED: cargo info sha2@0.11.3]`), conflicting with `Cargo.toml:81` (`rust-version = "1.85"`).
**Why it happens:** RustCrypto's `0.11` release bumped MSRV to `1.88`.
**How to avoid:** Pin `sha2 = { version = "0.10", default-features = false }` (`0.10.9`).
**Warning signs:** `cargo check` or CI MSRV check fails on `package sha2 v0.11.3 cannot be built because it requires rustc 1.88 or newer`.

### Pitfall 2: `source_guard.rs` Rejects Direct Store Access or Literal `'·'`
**What goes wrong:** `cargo test --workspace` fails in `crates/cli/vag-cli-core/tests/source_guard.rs` (`no_literal_glyphs`, `no_reader_picks_a_store_past_the_runs_one_source`, or `no_reader_opens_a_store_by_itself`).
**Why it happens:** `source_guard.rs:9-256` scans all non-test `.rs` files in `vag-cli-*` and rejects literal `'·'`/`'•'` as well as any direct call to `project::current()`, `project::vcds()`, `stores_or_vcds()`, `cache_of(`, or `open_from(`.
**How to avoid:** Always use `vag_cli_core::marks::facts` for separators; obtain `stores` via `project::stores()?` and `run` via `source::run(&stores)?`; put `OdisFaults::open_run(&run)` inside `odisfaults.rs` (where `run.cache()` is passed in cleanly with zero direct `project::current()` calls!).
**Warning signs:** Test failures in `vag-cli-core --test source_guard`.

### Pitfall 3: `vag-cli` Global Flag Scoping Tests Fail on New Subcommand
**What goes wrong:** Adding `Command::ExportProfile` without updating `GLOBALS_APPLY` and `names_label_data` in `crates/cli/vag-cli/src/main.rs` hides `--project` and `--source` from `vagcan export-profile -h` and skips `source::check()` pre-flight.
**Why it happens:** `main.rs:135-136`: `"A path not listed hides both, so a new command shows a flag only once somebody has said it means something there."`
**How to avoid:** Add `"export-profile"` to `"project"` and `"source"` in `GLOBALS_APPLY` (`main.rs:137-191`), leave it OUT of `"slcan"` (so `--slcan` stays hidden and `-v` gets `VERBOSE_OFFLINE`), and add `Command::ExportProfile { .. } => true` in `names_label_data` (`main.rs:779-799`).
**Warning signs:** `vagcan export-profile -h` omits `--source`/`--project`, or `the_global_flags_are_shown_only_where_they_mean_something` fails.

### Pitfall 4: `just dead-code` Fails on Uncalled Private Helpers or Unused Binary Code
**What goes wrong:** `just dead-code` runs `RUSTFLAGS="--force-warn dead_code" cargo check --workspace` (without `--all-targets`) and fails if any symbol under `crates/` is unused in production targets (`justfile:308-316`).
**Why it happens:** Helper functions only called by `#[cfg(test)]` appear dead in non-test builds; Phase 9 methods like `CarProfile::decode_gzip` or `CarProfile::lookup_dtc` would appear dead if private or placed in a binary crate.
**How to avoid:** Put all Phase 9 consumer APIs as `pub` items in the library crate `crates/data/vag-data-profile` (`pub` items in a library crate are never flagged as `dead_code`), and gate test-only helpers with `#[cfg(test)]`.
**Warning signs:** `just dead-code` exits 1 pointing at `crates/cli/vag-cli-diag/src/export_profile.rs`.

### Pitfall 5: Subtle UDS Bit/Byte & Enum Decoding Mismatches
**What goes wrong:** Reimplementing `RawForm::read` or `Scaling::Enum` in `vag-data-profile` gets one of four real VAG edge cases wrong:
1. Bitfields are counted **LSB-first** within a byte (ASAM MCD-2D `BIT-POSITION`, proven on `710/2A49` and `7E0/20A4` `[VERIFIED: crates/data/vag-data-labels/src/measure.rs:127-144]`).
2. Signed bitfields sign-extend from `bit_length` only when `bit_length > 1` (`measure.rs:216-219`).
3. Unsigned 32-bit values `> i32::MAX` return `None` rather than wrapping negative (`measure.rs:195,249`).
4. `Scaling::Enum` tries **bounded** intervals first and **unbounded** (`i32::MIN` / `i32::MAX`) catch-all intervals second (`[VERIFIED: crates/data/vag-data-labels/src/catalog.rs:170-194]`).
**How to avoid:** Port the exact rules verbatim into `vag-data-profile/src/decode.rs` and add a cross-verification unit test in `vag-cli-diag` asserting that `vag_data_profile` and `vag_data_labels::MeasurementDef` produce identical results across all 9 `RawForm` variants, signed/unsigned/BE/LE, and all 3 `Scaling` variants (including unbounded `INFINITE` levels).

### Pitfall 6: `dash.toml` Source Conflict on Two-Source Machines
**What goes wrong:** On a machine holding both ODIS and VCDS (like `tests/e2e/two-sources/`), `dash.toml` may reference a channel that exists only in VCDS (`01:1003`). If `export-profile` aborts on `dash::build` failure, running `vagcan export-profile <VIN>` (default ODIS) breaks completely!
**Why it happens:** `dash.toml` is a single per-VIN file, whereas `export-profile` strictly uses one source per run.
**How to avoid:** Treat `dash.toml` as best-effort optional metadata: if absent, `dash: None`; if present and resolves under the active source, `dash: Some(...)`; if present but fails to parse or resolve under the active source, emit a clear `warning:` on stderr naming the reason and export the full profile with `dash: None` (never borrow from the other source).

### Pitfall 7: Terminal QR Polarity & Width
**What goes wrong:** Printing dark-module = `'█'` on a dark terminal background produces an inverted (white-on-black) QR code with no light quiet zone, which phone cameras struggle to scan; printing full-width blocks (`██`) doubles width to `>110` columns and wraps at 80 columns, destroying the QR code!
**Why it happens:** Terminal character cells are ~2× taller than wide, and dark terminal themes invert foreground/background.
**How to avoid:** Always use **Unicode half-blocks** (`▀`, `▄`, `█`, ` `) — 1 column per module, 2 module rows per terminal line (~57 columns wide, fits inside 80 columns!). On a TTY with colour enabled, wrap every line in `\x1b[30;47m...\x1b[0m` (black ink on white paper, works on BOTH dark and light themes); when `NO_COLOR`/non-TTY, emit inverted half-blocks (`█` for light + 2-module quiet zone).

### Pitfall 8: `vagcan export-profile --qr` Tests Binding `0.0.0.0` or Triggering macOS Firewall
**What goes wrong:** Integration tests binding `0.0.0.0:0` on macOS can pop up the macOS Application Firewall prompt or expose a test listener on the LAN.
**Why it happens:** macOS flags unsigned debug test binaries binding wildcard `0.0.0.0`.
**How to avoid:** Bind `("127.0.0.1", port)` whenever `--host` is a loopback address (`ip.is_loopback()`), and test `--qr --host 127.0.0.1 --port 0` in all automated HTTP server tests.

## Code Examples

Verified patterns from the codebase and official crate documentation:

### 1. Pure-Rust Gzip + SHA-256 Codec (`crates/data/vag-data-profile/src/lib.rs`)
```rust
// Sources: docs.rs/flate2 (rust_backend), docs.rs/sha2 (0.10)
use std::io::{Read, Write};

use flate2::Compression;
use flate2::read::GzDecoder;
use flate2::write::GzEncoder;
use sha2::{Digest, Sha256};

pub const SCHEMA_VERSION: u32 = 1;
/// Hard ceiling on decompressed JSON size (64 MiB) to guard against gzip bombs on Android import.
pub const MAX_DECOMPRESSED_BYTES: usize = 64 * 1024 * 1024;

pub fn sha256_hex(bytes: &[u8]) -> String {
	let digest = Sha256::digest(bytes);
	let mut out = String::with_capacity(64);
	for b in digest {
		use std::fmt::Write as _;
		let _ = write!(&mut out, "{b:02x}");
	}
	out
}

pub fn verify_sha256(bytes: &[u8], expected_hex: &str) -> bool {
	let actual = sha256_hex(bytes);
	let expected = expected_hex.trim().to_ascii_lowercase();
	actual.len() == expected.len()
		&& actual
			.as_bytes()
			.iter()
			.zip(expected.as_bytes())
			.fold(0u8, |d, (a, b)| d | (a ^ b))
			== 0
}

pub fn encode_gzip(profile: &CarProfile) -> Result<Vec<u8>, ProfileError> {
	let json = serde_json::to_vec(profile)?;
	let mut encoder = GzEncoder::new(Vec::new(), Compression::default());
	encoder.write_all(&json)?;
	Ok(encoder.finish()?)
}

pub fn decode_gzip(gzip_bytes: &[u8]) -> Result<CarProfile, ProfileError> {
	let decoder = GzDecoder::new(gzip_bytes);
	let mut limited = decoder.take((MAX_DECOMPRESSED_BYTES as u64) + 1);
	let mut json = Vec::new();
	limited.read_to_end(&mut json)?;
	if json.len() > MAX_DECOMPRESSED_BYTES {
		return Err(ProfileError::TooLarge { max: MAX_DECOMPRESSED_BYTES });
	}
	let profile: CarProfile = serde_json::from_slice(&json)?;
	if profile.schema_version != SCHEMA_VERSION {
		return Err(ProfileError::UnsupportedSchema {
			found: profile.schema_version,
			supported: SCHEMA_VERSION,
		});
	}
	Ok(profile)
}
```

### 2. Primary LAN IPv4 Auto-Detection (Zero External Crates)
```rust
use std::net::{IpAddr, Ipv4Addr, UdpSocket};

/// Detect the host's primary non-loopback LAN IPv4 via an OS routing-table lookup.
/// UDP `connect()` never transmits a packet on the network.
pub fn detect_lan_ipv4() -> Option<Ipv4Addr> {
	const PROBES: [&str; 4] = ["192.0.2.1:80", "192.168.1.1:80", "10.255.255.255:80", "172.16.0.1:80"];
	for target in PROBES {
		let Ok(socket) = UdpSocket::bind((Ipv4Addr::UNSPECIFIED, 0)) else {
			continue;
		};
		if socket.connect(target).is_ok()
			&& let Ok(addr) = socket.local_addr()
			&& let IpAddr::V4(ip) = addr.ip()
			&& !ip.is_loopback()
			&& !ip.is_unspecified()
			&& !ip.is_link_local()
		{
			return Some(ip);
		}
	}
	None
}
```

### 3. UTF-8 Half-Block QR Renderer (`qrcodegen = "1.8"`)
```rust
// Source: docs.rs/qrcodegen/1.8.0 (QrCode::encode_text, QrCodeEcc::Medium, get_module)
use qrcodegen::{QrCode, QrCodeEcc};

pub fn render_qr(payload: &str, ansi_black_on_white: bool) -> Result<String, qrcodegen::DataTooLong> {
	let qr = QrCode::encode_text(payload, QrCodeEcc::Medium)?;
	let size = qr.size();
	let border: i32 = 2;
	let total = size + 2 * border;
	let is_dark = |x: i32, y: i32| -> bool {
		let (mx, my) = (x - border, y - border);
		mx >= 0 && my >= 0 && mx < size && my < size && qr.get_module(mx, my)
	};
	let mut out = String::new();
	let mut y = 0;
	while y < total {
		if ansi_black_on_white {
			out.push_str("\x1b[30;47m");
		}
		for x in 0..total {
			let top_dark = is_dark(x, y);
			let bot_dark = y + 1 < total && is_dark(x, y + 1);
			// With ANSI black-fg/white-bg, foreground = dark module;
			// without ANSI (dark terminal default), foreground = light module (incl. quiet zone).
			let (top_fg, bot_fg) = if ansi_black_on_white {
				(top_dark, bot_dark)
			} else {
				(!top_dark, !bot_dark)
			};
			let ch = match (top_fg, bot_fg) {
				(true, true) => '\u{2588}',   // █
				(true, false) => '\u{2580}',  // ▀
				(false, true) => '\u{2584}',  // ▄
				(false, false) => ' ',
			};
			out.push(ch);
		}
		if ansi_black_on_white {
			out.push_str("\x1b[0m");
		}
		out.push('\n');
		y += 2;
	}
	Ok(out)
}
```

### 4. Constant-Time Token Validation & HTTP/1.1 Server (`dash/edit.rs` Pattern)
```rust
// Source: crates/cli/vag-cli-diag/src/dash/edit.rs:175-179,562-565
fn generate_token() -> anyhow::Result<String> {
	let mut bytes = [0u8; 16];
	getrandom::fill(&mut bytes).map_err(|e| anyhow::anyhow!("no random bytes from the system for the transfer token: {e}"))?;
	Ok(bytes.iter().map(|b| format!("{b:02x}")).collect())
}

fn same_secret(a: &[u8], b: &[u8]) -> bool {
	a.len() == b.len() && a.iter().zip(b).fold(0u8, |d, (x, y)| d | (x ^ y)) == 0
}
```

## State of the Art

| Old Approach | Current Approach | When Changed | Impact |
|--------------|------------------|--------------|--------|
| `vagcan` desktop-only SQLite + `.rod` lookup (`vag-data-db` + `vag-data-labels`) | Self-contained offline `.vagprofile` (gzip JSON v1 + SHA-256) in pure-Rust `vag-data-profile` | v0.5 (Phase 8–9) | Android Pixel 9 never ships SQLite/ODIS/VCDS files or C deps, yet decodes every channel and DTC offline with zero hardcoded car data. |
| Manual USB file transfer for mobile telemetry apps | One-command `vagcan export-profile --qr` tokenized LAN HTTP + UTF-8 terminal QR | v0.5 (Phase 8) | Zero manual file copying; verified via SHA-256 in the QR URL before Android import. |

## Assumptions Log

| # | Claim | Section | Risk if Wrong |
|---|-------|---------|---------------|
| A1 | Typical real-car `.vagprofile` size is ~200–450 KB gzipped (~2–4 MB raw JSON across 15–20 ECUs). | Architecture Patterns (Pattern 1) | If a real car's profile exceeds ~10 MB gzipped, transfer takes ~1–2 s instead of <50 ms; `MAX_DECOMPRESSED_BYTES = 64 MiB` has generous headroom (16×+). |
| A2 | On macOS hosts running TUN VPN/proxy software (e.g., FlClash FakeIP `198.18.x.x` or Tailscale `100.64.x.x`), `UdpSocket::connect("192.0.2.1:80")` may pick the TUN interface IP instead of Wi-Fi `en0`. | Architecture Patterns (Pattern 3) | Already mitigated by locked decision D-04 `--host <IP>` override and printing the bound URL + `--host` hint on stderr. |

## Open Questions (RESOLVED)

1. **Shared crate placement (`crates/data/vag-data-profile` vs inside `vag-data-labels`)**
   - **Resolved:** Create `crates/data/vag-data-profile` as a standalone workspace member under `crates/data/`. Verified `crates/data/vag-data-labels/Cargo.toml` pulls `rayon` and `miniz_oxide 0.7`, and `vag-uds-client --no-default-features` does NOT depend on `vag-data-labels`. A dedicated `vag-data-profile` keeps Phase 9's Android Rust core (`cargo-ndk` + UniFFI) completely free of `rusqlite`, `rayon`, and desktop parsers.
2. **Gzip framing & SHA-256 & QR crates**
   - **Resolved:** Use `flate2 = { version = "1.1", default-features = false, features = ["rust_backend"] }` (already in `Cargo.lock` as `1.1.10`, pure Rust `miniz_oxide` + `crc32fast`), `sha2 = { version = "0.10", default-features = false }` (MSRV 1.85 compatible; `0.11` requires `1.88`), and `qrcodegen = "1.8"` (zero transitive dependencies, MIT). All verified `OK` via `package-legitimacy check`.
3. **QR download URL format**
   - **Resolved:** `http://<ip>:<port>/profile.vagprofile?t=<32-hex-token>&sha256=<64-hex>`. Human-debuggable via `curl`, trivial `Uri.parse()` in Android Kotlin (Phase 9 `BLEAPP-01`), carries both the 128-bit auth token and the 256-bit integrity digest, and fits cleanly inside an 80-column terminal QR code (~57 columns wide with 2-module quiet zone).
4. **Enumerating full DTC fault dictionaries for ODIS and VCDS**
   - **Resolved:** Add two minimal read-only helpers: `UnitCatalogue::codes(&self)` in `crates/data/vag-data-labels/src/dtc.rs` (3 lines) and `OdisFaults::open_run(&run)` + `OdisFaults::all_named(&self, unit)` in `crates/cli/vag-cli-diag/src/odisfaults.rs` (~20 lines). Reuses 100% of existing ODIS language/variant policy and VCDS `.rod` + `RD.rod` + `Codes.dat` chain.
5. **Behavior when optional `dash.toml` fails to resolve under the active source**
   - **Resolved:** When `~/.vagcan/dash/<VIN>/dash.toml` is absent → `dash: None` silently. When present and valid for the active source → `dash: Some(DashProfile)`. When present but fails to parse or references a channel absent from the active source (e.g., `tests/e2e/two-sources/` ODIS run) → emit a `warning:` on stderr explaining why `dash.toml` was omitted and continue exporting the full car profile with `dash: None`. Never mix sources.
6. **Interaction with `PROF-03` wording vs locked D-04**
   - **Resolved:** Locked decision D-04 (`08-CONTEXT.md:33`) explicitly governs: `--qr` server stays open until Ctrl-C (`SIGINT`) and logs each download on stderr (no auto-exit after first transfer).

## Environment Availability

| Dependency | Required By | Available | Version | Fallback |
|------------|------------|-----------|---------|----------|
| `rustc` | Rust workspace build (edition 2024, MSRV ≥1.85) | ✓ | `1.100.0` | — |
| `cargo` | Build & test | ✓ | `1.100.0` | — |
| `just` | `just check`, `just e2e`, `just fmt` | ✓ | `1.43.0` | — |
| `wasm32-unknown-unknown` target | `just test` (`VAGCAN_DASH_WASM_REQUIRED=1`) | ✓ (pre-existing workspace CI) | — | — |
| `riscv32imc-unknown-none-elf` target | `just no-std` / `just fw-check` / `just fw-ram` | ✓ (pre-existing workspace CI) | — | — |

**Missing dependencies with no fallback:** none.

## Validation Architecture

### Test Framework
| Property | Value |
|----------|-------|
| Framework | Rust `cargo test` + `trycmd 0.15` (`crates/cli/vag-cli/tests/e2e.rs`) |
| Config file | `Cargo.toml` workspace + `justfile` |
| Quick run command | `cargo test -p vag-data-profile -p vag-cli-diag -p vag-cli` |
| E2E command | `just e2e` |
| Full suite command | `just check` |

### Phase Requirements → Test Map
| Req ID | Behavior | Test Type | Automated Command | File Exists? |
|--------|----------|-----------|-------------------|-------------|
| PROF-01 | `CarProfile` schema v1 encode/decode gzip round-trip, `schema_version` rejection, `MAX_DECOMPRESSED_BYTES` guard, UDS `RawForm` (all 9 shapes + signed/LE/Bits LSB-first + `> i32::MAX` overflow) & `Scaling` (`Linear`/`Enum` with `INFINITE` bounds/`Anchor`) & DTC lookup | unit | `cargo test -p vag-data-profile` | ❌ Wave 0 (new crate `crates/data/vag-data-profile`) |
| PROF-01 | Cross-parity check: `vag-data-profile` decoder matches `vag-data-labels::MeasurementDef` on every `RawForm` & `Scaling` variant | unit | `cargo test -p vag-cli-diag export_profile` | ❌ Wave 0 (`crates/cli/vag-cli-diag/src/export_profile.rs`) |
| PROF-01 | Single-source isolation on synthetic ODIS-only, VCDS-only, and two-sources fixtures (channels, proven rows, unit names, ODX-scoped DTCs, optional `dash.toml` present/absent/incompatible) | integration | `cargo test -p vag-cli-diag export_profile` | ❌ Wave 0 (`crates/cli/vag-cli-diag/src/export_profile.rs`) |
| PROF-01 | Static source-isolation & marks lint (`source_guard.rs`) passes with new `export_profile` module | static guard | `cargo test -p vag-cli-core --test source_guard` | ✅ (`crates/cli/vag-cli-core/tests/source_guard.rs`) |
| PROF-02 | Atomic file write (`-o <path>` and default `~/.vagcan/cars/<VIN>/profile.vagprofile`), SHA-256 verification, optional VIN auto-pick (0 / 1 / >1 cars), VIN path-traversal rejection, stdout/stderr split (`assert_split`) | unit + integration | `cargo test -p vag-cli-diag export_profile` | ❌ Wave 0 (`crates/cli/vag-cli-diag/src/export_profile.rs`) |
| PROF-02 | CLI arg parsing, global flag scoping (`--project`, `--source`, no `--slcan`, offline `-v`), `names_label_data` pre-flight | unit | `cargo test -p vag-cli --bin vagcan` | ✅ (`crates/cli/vag-cli/src/main.rs`) |
| PROF-02 | E2E `trycmd` sessions on `demo` (ODIS-only), `vcds-only` (VCDS-only), and `two-sources` (`--source odis` vs `--source vcds`) | e2e | `just e2e` | ❌ Wave 0 (new `tests/e2e/*/export-profile.md` cases) |
| PROF-03 | `--qr` LAN HTTP/1.1 server: valid token `GET`/`HEAD` returns exact gzip bytes + `X-Vagcan-Sha256` + `Content-Disposition`, server stays alive across multiple downloads, missing/wrong token returns `403`, wrong path returns `404`, `POST` returns `405`, malformed headers return `400`, constant-time `same_secret`, QR UTF-8 rendering width ≤ 80 cols | integration | `cargo test -p vag-cli-diag export_profile` | ❌ Wave 0 (`crates/cli/vag-cli-diag/src/export_profile/serve.rs`, `qr.rs`) |

### Sampling Rate
- **Per task commit:** `cargo test -p vag-data-profile -p vag-cli-diag -p vag-cli && cargo test -p vag-cli-core --test source_guard`
- **Per wave merge:** `just check`
- **Phase gate:** Full `just check` green (`fmt-check`, `clippy`, `test`, `e2e`, `no-std`, `research-check`, `fw-check`, `fw-ram`, `dead-code`) before `/gsd-verify-work`

### Wave 0 Gaps
- [ ] `crates/data/vag-data-profile/Cargo.toml` + `src/lib.rs` + `src/decode.rs` — covers `PROF-01`, `PROF-02`
- [ ] `crates/cli/vag-cli-diag/src/export_profile.rs` + `export_profile/{qr.rs,serve.rs}` — covers `PROF-01`, `PROF-02`, `PROF-03`
- [ ] `tests/e2e/demo/export-profile.md`, `tests/e2e/vcds-only/export-profile.md`, `tests/e2e/two-sources/export-profile.md` — covers `PROF-01`, `PROF-02` e2e (note: `vcds-only` fixture in `e2e.rs` needs a synthetic VCDS reading/unit record or `$ vagcan units --identify` before `export-profile`, matching `tests/e2e/demo/offline.md`!)

## Security Domain

### Applicable ASVS Categories

| ASVS Category | Applies | Standard Control |
|---------------|---------|------------------|
| V2 Authentication | yes (per-run LAN transfer token) | 128-bit CSPRNG token via `getrandom::fill` (`0.4`), constant-time equality (`same_secret`), never logged in stderr/errors. |
| V3 Session Management | no | Stateless per-run ephemeral HTTP download server; no persistent sessions or cookies. |
| V4 Access Control | yes (local network transfer + filesystem) | HTTP server serves strictly one in-memory `Arc<Vec<u8>>` at `/profile.vagprofile` with valid token (read-only `GET`/`HEAD`, zero filesystem access); VIN validated via `datadir::car_folder` (ASCII alphanumeric only, blocks `../`). |
| V5 Input Validation | yes | Strict HTTP/1.1 request head limit (`MAX_HEAD = 16 KiB`), read/write timeouts (`10s`), RFC 9110 header token validation, `MAX_DECOMPRESSED_BYTES = 64 MiB` gzip-bomb guard in `decode_gzip`, strict `schema_version == 1` check. |
| V6 Cryptography | yes (integrity digest + CSPRNG) | `sha2 0.10` (RustCrypto FIPS 180-4 SHA-256) and `getrandom 0.4` (OS CSPRNG) — zero hand-rolled crypto. |

### Known Threat Patterns for Rust CLI + LAN HTTP Server

| Pattern | STRIDE | Standard Mitigation |
|---------|--------|---------------------|
| LAN eavesdropper / unauthorized device downloading profile | Information Disclosure | 128-bit per-run CSPRNG token (`?t=<32-hex>`) validated in constant time; missing/wrong token returns `403 Forbidden`; token never written to disk or stderr logs; user explicitly terminates server with Ctrl-C. |
| Path traversal via HTTP target or VIN argument | Tampering / Info Disclosure | HTTP server never touches the filesystem (serves in-memory `Arc<Vec<u8>>` only for exact path `/profile.vagprofile`); VIN validated via `datadir::car_folder` (`is_ascii_alphanumeric`). |
| Slowloris / unbounded header DoS against `--qr` server | Denial of Service | Per-connection `10s` read & write timeouts + `MAX_HEAD = 16 KiB` cap (matching `dash/edit.rs:827-893`). |
| Corrupted or tampered `.vagprofile` during LAN transfer | Tampering | QR URL embeds full 64-hex SHA-256 digest of the gzip bundle bytes; `vag-data-profile::verify_sha256` validates before gzip decompression (`MAX_DECOMPRESSED_BYTES` bounded) and JSON parsing. |
| Accidental ODIS/VCDS source cross-contamination | Repudiation / Data Integrity | Single `source::Run` enforced statically by `vag-cli-core/tests/source_guard.rs` and dynamically by independent ODIS-only, VCDS-only, and two-sources tests. |

## Sources

### Primary (HIGH confidence)
- In-repo files read verbatim this session:
  - `.planning/phases/08-per-car-profile-export-lan-qr-transfer/08-CONTEXT.md`
  - `.planning/REQUIREMENTS.md`, `.planning/ROADMAP.md`, `.planning/config.json`
  - `Cargo.toml`, `Cargo.lock`, `justfile`, `AGENTS.md`, `ARCHITECTURE.md`
  - `crates/cli/vag-cli/src/main.rs`, `crates/cli/vag-cli/src/overview.rs`, `crates/cli/vag-cli/Cargo.toml`, `crates/cli/vag-cli/tests/e2e.rs`
  - `crates/cli/vag-cli-core/Cargo.toml`, `src/{datadir.rs,source.rs,units.rs,extracted.rs,plan.rs,dash.rs,unit_names.rs,project.rs,interrupt.rs,marks.rs,verbosity.rs}`, `tests/source_guard.rs`
  - `crates/cli/vag-cli-diag/Cargo.toml`, `src/{lib.rs,dash.rs,dash/edit.rs,dash/catalog.rs,faults.rs,odisfaults.rs,faultnames.rs}`
  - `crates/data/vag-data-labels/Cargo.toml`, `src/{measure.rs,catalog.rs,dtc.rs}`
  - `crates/data/vag-data-db/src/lib.rs`
  - `crates/uds/vag-uds-client/Cargo.toml`, `src/address.rs`, `crates/uds/vag-uds-transport/Cargo.toml`
  - `tests/e2e/two-sources/one-source.md`, `tests/e2e/demo/offline.md`
- Registry & legitimacy verification (2026-12-31):
  - `gsd_run query package-legitimacy check --ecosystem crates sha2 flate2 crc32fast miniz_oxide qrcodegen qrcode getrandom`
  - `cargo info sha2@0.11.3`, `sha2@0.10.9`, `qrcodegen@1.8.0`, `qrcode@0.15.0`, `flate2@1.1.10`, `flate2@1.2.0`
  - `cargo tree --invert flate2@1.1.10`

### Secondary (MEDIUM confidence)
- Official crate docs via `docs.rs` web search (verified against crates.io metadata):
  - `docs.rs/qrcodegen/1.8.0` (`QrCode::encode_text`, `QrCodeEcc`, `size`, `get_module`)
  - `docs.rs/sha2` (`Sha256`, `Digest`)
  - `docs.rs/flate2` (`GzEncoder`, `GzDecoder`, `Compression`, `rust_backend`)

## Metadata

**Confidence breakdown:**
- Standard stack: HIGH — every crate verified via `package-legitimacy check`, `cargo info` (including MSRV `1.85` check catching `sha2 0.11`), `Cargo.lock`, and `docs.rs`.
- Architecture: HIGH — every extraction path (`units.json`, `source::Run`, `extracted`, `plan::available`, `odisfaults`, `faultnames`, `UnitCatalogue`, `dash::build`, `edit.rs` HTTP server, `interrupt.rs`) read directly from source this session.
- Pitfalls: HIGH — static guards (`source_guard.rs`, `GLOBALS_APPLY` tests, `just dead-code`), MSRV trap (`sha2 0.11`), and UDS bit/enum edge cases directly verified in source.

**Research date:** 2026-12-31
**Valid until:** 2027-01-30 (30 days — stable Rust crates and internal workspace architecture)
