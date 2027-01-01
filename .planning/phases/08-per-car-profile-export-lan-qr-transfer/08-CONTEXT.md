# Phase 8: Per-Car Profile Export & LAN QR Transfer - Context

**Gathered:** 2026-12-31
**Status:** Ready for planning

<domain>
## Phase Boundary

Add the offline `vagcan export-profile` command (`PROF-01`, `PROF-02`, `PROF-03`) that compiles a versioned, self-contained, single-source (ODIS or VCDS — never mixed) per-car diagnostic profile from `~/.vagcan/`, writes it atomically to disk (`.vagprofile`), and optionally serves it over a tokenized LAN HTTP server with a terminal UTF-8 QR code for Pixel 9 pickup — keeping all data structures cleanly reusable by the Phase 9 Android Rust core crate.

</domain>

<decisions>
## Implementation Decisions

### Profile Format & Shared Schema (`PROF-01`, `PROF-02`)
- **D-01:** Use **gzip-compressed JSON (`.vagprofile`)** with `schema_version = 1` and a SHA-256 integrity digest — **Reversibility:** costly — Phase 9's Android Rust core (`cargo-ndk` + UniFFI) will deserialize this exact schema and verify its SHA-256 digest. Reuse existing workspace crates (`serde`, `serde_json`, `miniz_oxide`) rather than adding heavy archive dependencies, and place the pure profile schema/codec types in a reusable library crate (so Phase 9's Android Rust core can share the exact Rust types without duplicating parsing logic).

### Profile Content Scope (`PROF-01`)
- **D-02:** Include **all** resolved measurement channels and scaling formulas + the ODX-scoped DTC fault dictionary for **every identified ECU** in `~/.vagcan/cars/<VIN>/units.json` from the single active source (ODIS or VCDS, strictly respecting `vag_cli_core::source::Run` — never mixing sources), plus vehicle metadata (VIN, source provenance, export timestamp, unit identities `request_id`/`response_id`/`part_software`/`odx`/`name`) and optional pages/alarms from `~/.vagcan/dash/<VIN>/dash.toml` when present.

### CLI Ergonomics (`PROF-01`, `PROF-02`, `PROF-03`)
- **D-03:** Command signature `vagcan export-profile [VIN] [-o|--out <PATH>] [--qr] [--host <IP>] [--port <PORT>]`:
  - `VIN` is optional: when omitted and `~/.vagcan/cars/` holds exactly one car, pick it automatically; when 0 or >1 cars exist, emit a `cargo`-style error (`error:` + `help:`) listing available VINs.
  - `-o <PATH>` writes atomically to `<PATH>` (staging temp file + atomic rename, matching `datadir::replace_file`).
  - `--qr` starts the LAN HTTP server and prints a scannable UTF-8 QR code directly in the terminal (and can be combined with `-o <PATH>` to both write the file and serve it).
  - With neither `-o` nor `--qr`, write atomically to the default path `~/.vagcan/cars/<VIN>/profile.vagprofile`.

### LAN QR HTTP Server Behavior (`PROF-03`)
- **D-04:** When `--qr` is active:
  - Auto-detect the host's primary LAN IPv4 address (with `--host <IP>` override for VPN/Tailscale/multi-NIC hosts and optional `--port <PORT>`, default ephemeral `0`).
  - Generate a per-run 128-bit CSPRNG token (`getrandom`) embedded in the download URL, and include the profile's SHA-256 hex digest in the URL query/fragment so the Android client verifies integrity before importing.
  - **Keep the server running until Ctrl-C (`SIGINT`)** (do NOT auto-exit after the first download), logging each download cleanly on stderr so the user can re-scan or transfer to multiple devices without restarting the command.
  - Reject requests with missing/wrong token (HTTP 403/404) using constant-time token comparison and serve strictly the in-memory exported bundle bytes (read-only `GET`, zero filesystem traversal).

### Single-Source, Safety & Testing (`PROF-01`, `PROF-02`, `PROF-03`)
- **D-05:** Strictly preserve single-source isolation (`ODIS` alone OR `VCDS` alone — never fill gaps from the other source; show raw/missing metadata honestly), never hardcode car-specific data, follow `AGENTS.md` CLI output conventions (data on stdout / status & QR notes on stderr, `cargo`-style errors, `vag_cli_core::marks`), and test ODIS-only and VCDS-only export paths independently on synthetic fixtures (unit + `trycmd` e2e tests, full `just check` green).

### Agent's Discretion
- Exact shared crate placement for the profile schema/codec (e.g., new lightweight crate `crates/data/vag-data-profile` vs module inside `vag-data-db` / `vag-data-labels`) — pick whichever gives Phase 9's Android `cargo-ndk` crate the cleanest dependency graph without pulling desktop CLI/TUI/SQLite build headaches if avoidable!
- Exact pure-Rust QR encoder crate (lightweight, audited, zero-native-deps crate like `qrcodegen` or `qrcode` or compact encoder) and SHA-256 implementation (lightweight pure-Rust `sha2` or zero-dep implementation) — prefer minimal, well-known, `Cargo.toml`-clean dependencies.
- Exact URL format in the QR payload (e.g. `http://<ip>:<port>/profile.vagprofile?t=<32-hex-token>&sha256=<64-hex>` or custom scheme/JSON — standard `http://` URL with `t` and `sha256` query params is both human-debuggable with `curl` and trivial to parse in Android QR scanner!).

</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Project & Milestone Specs
- `.planning/PROJECT.md` — v0.5 milestone goal and permanent `vagcan` invariants (no car-specific data in code, ODIS/VCDS single-source isolation)
- `.planning/REQUIREMENTS.md` — `PROF-01`, `PROF-02`, `PROF-03` and downstream `BLEAPP-01`, `BLEAPP-03` consumers
- `.planning/ROADMAP.md` — Phase 8 goal and success criteria
- `AGENTS.md` — CLI output conventions, single-source rules, formatting (`rustfmt.toml`, edition 2024), `Assisted-By:` commit conventions, `just check`

### Existing CLI, Data & HTTP Patterns
- `crates/cli/vag-cli/src/main.rs` — Top-level clap CLI subcommands and `overview.rs` command registration
- `crates/cli/vag-cli-diag/src/dash/edit.rs` — Existing `tokio::net::TcpListener` HTTP/1.1 server + `getrandom` 128-bit CSPRNG token pattern
- `crates/cli/vag-cli-core/src/datadir.rs` — `~/.vagcan/` layout, VIN discovery, and atomic `replace_file` helper
- `crates/cli/vag-cli-core/src/source.rs` — Single-source-per-run `source::Run` (ODIS vs VCDS isolation)
- `crates/cli/vag-cli-core/src/dash.rs` & `plan.rs` — How `dash.toml` + `units.json` + ODIS/VCDS caches resolve measurement channels, scalings, and alarms
- `crates/data/vag-data-db/src/lib.rs` — SQLite cache schema v6 (measurement rows, scalings, DTC fault rows, ODX variants)
- `tests/e2e/` — Existing `trycmd` e2e suite conventions

</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Assets
- `crates/cli/vag-cli-diag/src/dash/edit.rs`: Proven zero-framework HTTP/1.1 server on `tokio::net::TcpListener` with `getrandom` 128-bit CSPRNG token — ideal template for the `--qr` LAN HTTP server.
- `crates/cli/vag-cli-core/src/datadir.rs`: Owns `~/.vagcan/` path helpers (`cars/<VIN>/units.json`, `dash/<VIN>/dash.toml`) and atomic temp+rename writes.
- `crates/cli/vag-cli-core/src/source.rs` & `vag-data-db`: Already cleanly resolve ODIS-only vs VCDS-only measurements, scalings, and DTC fault dictionaries per ECU identity (`F187`, `F19E`, `odx`).
- Workspace already depends on `serde`, `serde_json`, `miniz_oxide`, `getrandom`, and `tokio`.

### Established Patterns
- Every CLI command follows `cargo`/`rustc`/`gh` output conventions via `vag_cli_core::marks` and is verified by `tests/e2e/` (`just e2e`).
- ODIS-only and VCDS-only paths are always tested independently on synthetic fixtures (never local `~/.vagcan/` real-car data).

### Integration Points
- `crates/cli/vag-cli/src/main.rs` + `overview.rs`: Wire new `ExportProfile` subcommand.
- Shared profile schema crate (usable by both `vagcan` CLI in Phase 8 and `apps/android/` Rust UniFFI core in Phase 9).

</code_context>

<specifics>
## Specific Ideas

- User specifically asked for `vagcan export-profile` + terminal QR code so the phone on the same LAN fetches the profile directly without manual file copying.
- User specifically prefers the `--qr` LAN HTTP server to stay open until Ctrl-C (not auto-exit after 1 download) so re-scanning or transferring to another device is effortless.

</specifics>

<deferred>
## Deferred Ideas

- Automatic `--once` auto-exit flag (can be added trivially later if scripted workflows need it; default is stay open until Ctrl-C per D-04).
- Multi-car bundle export (exporting multiple VINs in a single file) — Phase 8 exports one VIN per `.vagprofile`.

### Reviewed Todos (not folded)
- `2026-12-05-replace-synthetic-sim-demos-with-real-car-captures-and-fill.md` — v0.4 README media todo; unrelated to Phase 8.

</deferred>

---

*Phase: 08-per-car-profile-export-lan-qr-transfer*
*Context gathered: 2026-12-31*
