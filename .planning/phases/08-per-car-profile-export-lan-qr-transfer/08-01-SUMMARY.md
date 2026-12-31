---
phase: 08-per-car-profile-export-lan-qr-transfer
plan: 01
subsystem: data-profile
tags: [rust, vag-data-profile, gzip, sha256, uds, dtc, odis, vcds, single-source]

requires: []
provides:
  - "Pure-Rust `crates/data/vag-data-profile` crate with `schema_version = 1` `CarProfile` schema, RFC 1952 gzip-JSON + SHA-256 codec, 64 MiB decompression guard, and pure UDS/DTC decoder"
  - "Read-only DTC code enumerators: `vag_data_labels::dtc::UnitCatalogue::codes` (VCDS) and `vag_cli_diag::odisfaults::OdisFaults::{open_run, all_named, effective_language}` (ODIS)"
  - "Offline single-source profile compiler, VIN resolver/validator, atomic file writer, and `gh pr view` card renderer in `crates/cli/vag-cli-diag/src/export_profile.rs`"
affects:
  - "08-02 (LAN QR HTTP server, CLI wiring, trycmd e2e tests)"
  - "Phase 9 Android Rust core (`cargo-ndk` / UniFFI consumer of `vag-data-profile`)"
  - "Phase 10 Android Auto UI (consumes `DashProfile` and `CarProfile::lookup_dtc`)"

actuals:
  tokens: 18181
  tasks: 2
  commits: 2
plan_head_before: 2a6825bd3302840e6a93e8e6984191beff2c6c10
plan_head_after: 131a97edd17acc8b9d465cb27196a1dc75207031

tech-stack:
  added:
    - "sha2 = 0.10 (default-features = false, MSRV 1.85 compatible)"
    - "flate2 = 1.1 (default-features = false, features = [\"rust_backend\"])"
    - "serde_json feature `float_roundtrip` in vag-data-profile for exact f64 round-tripping"
  patterns:
    - "Zero-C shared data crate (`vag-data-profile`) decoupled from rusqlite, rayon, and tokio for cross-compilation"
    - "Single-source offline compilation strictly routed through `project::stores()` -> `source::run(&stores)` -> `extracted::open_run(&run)` / `OdisFaults::open_run(&run)`"
    - "Atomic `.vagprofile` persistence via `vag_cli_core::datadir::replace_file` and ISO 3779 VIN validation via `datadir::units_record`"

key-files:
  created:
    - "crates/data/vag-data-profile/Cargo.toml"
    - "crates/data/vag-data-profile/src/lib.rs"
    - "crates/data/vag-data-profile/src/decode.rs"
    - "crates/cli/vag-cli-diag/src/export_profile.rs"
  modified:
    - "Cargo.toml"
    - "crates/data/vag-data-labels/src/dtc.rs"
    - "crates/cli/vag-cli-diag/Cargo.toml"
    - "crates/cli/vag-cli-diag/src/lib.rs"
    - "crates/cli/vag-cli-diag/src/odisfaults.rs"

key-decisions:
  - "Enabled `serde_json` `float_roundtrip` feature in `vag-data-profile` (zero extra deps) so irrational scaling factors such as OBD-II `100.0 / 255.0` round-trip bit-for-bit without 1-ULP drift"
  - "Used explicit `% 8 == 0` instead of `is_multiple_of(8)` in `vag-data-profile::decode` to preserve workspace MSRV 1.85 compatibility"

patterns-established:
  - "Testable `compile_with` + `resolve_car_in` inner seams isolate unit tests on temporary directories without mutating shared `VAGCAN_HOME` state"
  - "Incompatible `dash.toml` on a two-source machine emits a stderr warning and sets `dash: None` rather than borrowing channels from the other source"

requirements-completed: [PROF-01, PROF-02]

coverage:
  - id: D1
    description: "Pure-Rust `vag-data-profile` crate (`schema_version = 1` schema, RFC 1952 gzip-JSON + SHA-256 codec with 64 MiB decompression guard, UDS field extraction & Linear/Enum/Anchor scaling, DTC lookup)"
    requirement: "PROF-01"
    verification:
      - kind: unit
        ref: "cargo test -p vag-data-profile"
        status: pass
      - kind: unit
        ref: "cargo test -p vag-cli-diag export_profile::tests::cross_parity_all_raw_forms_and_scalings_match_vag_data_labels"
        status: pass
    human_judgment: false
  - id: D2
    description: "Read-only ODIS and VCDS DTC enumerators (`UnitCatalogue::codes`, `OdisFaults::open_run`, `OdisFaults::all_named`, `OdisFaults::effective_language`)"
    requirement: "PROF-01"
    verification:
      - kind: unit
        ref: "cargo test -p vag-data-labels dtc"
        status: pass
      - kind: unit
        ref: "cargo test -p vag-cli-diag odisfaults"
        status: pass
    human_judgment: false
  - id: D3
    description: "Single-source offline profile compiler (`export_profile::compile`), VIN auto-pick & path-traversal rejection (`resolve_car`), atomic file write (`write_bundle`), and `gh pr view` card (`render_card`) verified on ODIS-only, VCDS-only, and two-source fixtures"
    requirement: "PROF-02"
    verification:
      - kind: integration
        ref: "cargo test -p vag-cli-diag export_profile"
        status: pass
      - kind: unit
        ref: "cargo test -p vag-cli-core --test source_guard"
        status: pass
      - kind: other
        ref: "just dead-code"
        status: pass
    human_judgment: false

duration: 10min
completed: 2026-12-31
status: complete
---

# Phase 8 Plan 01: Shared Profile Schema, Codec & Single-Source Compiler Summary

**Pure-Rust `vag-data-profile` (`schema_version = 1` gzip-JSON + SHA-256 + UDS/DTC decoder) and single-source offline `export_profile` compiler with ODIS/VCDS DTC enumerators and atomic disk persistence**

## Performance

- **Duration:** 10 min
- **Started:** 2026-12-31T13:40:14Z
- **Completed:** 2026-12-31T13:49:58Z
- **Tasks:** 2
- **Files modified:** 9 (4 created, 5 modified)

## Accomplishments
- Created pure-Rust workspace crate `crates/data/vag-data-profile` with zero C, SQLite, rayon, or tokio dependencies (`serde`, `serde_json`, `flate2` `rust_backend`, `sha2 0.10`, `thiserror`), defining `SCHEMA_VERSION = 1`, `CarProfile`, `UnitProfile`, `ChannelProfile`, `ProfileScaling`, `DtcEntry`, `DashProfile`, `encode_bundle`, `decode_bundle` (with pre-decompression constant-time SHA-256 check and 64 MiB `Read::take` gzip-bomb cap), and `extract_raw`/`apply_scaling`/`decode_channel` matching `vag-data-labels` verbatim.
- Added minimal read-only DTC enumerators: `UnitCatalogue::codes` in `vag-data-labels` and `OdisFaults::{open_run, all_named, effective_language}` in `vag-cli-diag::odisfaults`.
- Implemented `crates/cli/vag-cli-diag/src/export_profile.rs` compiling identified ECUs, resolved channels (proven over extracted, OBD-II mirrors scoped to recorded units), ODX-scoped DTC fault dictionaries strictly from the single active source (ODIS or VCDS, never mixed), optional `dash.toml` resolution with graceful skip warning on source mismatch, VIN auto-pick and ISO 3779 traversal protection, atomic `datadir::replace_file` persistence, and `gh pr view` summary card rendering.

## Task Commits

Each task was committed atomically:

1. **Task 1: Create pure-Rust `crates/data/vag-data-profile` schema, gzip-JSON + SHA-256 codec, and UDS/DTC decoder** - `d18bf3c7` (feat)
2. **Task 2: Add ODIS/VCDS read-only DTC enumerators and build single-source `export_profile` compiler + atomic writer** - `131a97ed` (feat)

## Files Created/Modified
- `Cargo.toml` - Registered `crates/data/vag-data-profile` under workspace `# data/` members
- `crates/data/vag-data-profile/Cargo.toml` - Pure-Rust manifest pinned to `sha2 0.10` and `flate2` `rust_backend` with `serde_json/float_roundtrip`
- `crates/data/vag-data-profile/src/lib.rs` - `SCHEMA_VERSION = 1` schema types, RFC 1952 gzip-JSON + SHA-256 codec, decompression limit guard, `lookup_dtc`, and unit tests
- `crates/data/vag-data-profile/src/decode.rs` - Pure UDS whole-byte and LSB-first bitfield extractor + Linear/Enum/Anchor scaling engine with unit tests
- `crates/data/vag-data-labels/src/dtc.rs` - Added `UnitCatalogue::codes(&self)` deterministic ascending 24-bit DTC code iterator
- `crates/cli/vag-cli-diag/Cargo.toml` - Added `vag-data-profile` path dependency
- `crates/cli/vag-cli-diag/src/lib.rs` - Exported `pub mod export_profile`
- `crates/cli/vag-cli-diag/src/odisfaults.rs` - Added `OdisFaults::open_run`, `all_named`, and `effective_language` with unit tests
- `crates/cli/vag-cli-diag/src/export_profile.rs` - Offline single-source compiler, VIN resolver, atomic bundle writer, summary card renderer, and cross-parity / ODIS-only / VCDS-only / two-source / VIN validation tests

## Decisions Made
- Enabled `serde_json` `float_roundtrip` feature in `vag-data-profile` so `f64` scaling factors (e.g., OBD-II `100.0 / 255.0`) round-trip bit-for-bit across JSON serialization without adding any transitive crate dependencies.
- Structured `export_profile` with testable `compile_with` and `resolve_car_in` helpers so integration tests run in isolated temp directories without colliding on shared `test_root()` state.

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 1 - Bug] Enabled `serde_json` `float_roundtrip` feature for exact `f64` round-tripping**
- **Found during:** Task 2 (`odis_only_compilation_extracts_channels_dtcs_dash_and_writes_atomically`)
- **Issue:** Without `serde_json`'s `float_roundtrip` feature, OBD-II linear scaling factor `100.0 / 255.0` (`0.39215686274509803`) deserialized 1 ULP lower (`0.392156862745098`), causing `decode_bundle(encode_bundle(profile))` equality checks to fail on profiles containing standard OBD-II mirrors.
- **Fix:** Enabled `features = ["float_roundtrip"]` on `serde_json` in `crates/data/vag-data-profile/Cargo.toml` (uses Rust std's exact float parser with zero extra dependencies).
- **Files modified:** `crates/data/vag-data-profile/Cargo.toml`
- **Verification:** `cargo test -p vag-data-profile`, `cargo test -p vag-cli-diag export_profile`, and `cargo tree -p vag-data-profile` all pass with zero added crates.
- **Committed in:** `131a97ed` (Task 2 commit)

---

**Total deviations:** 1 auto-fixed (1 Rule 1 bug)
**Impact on plan:** Essential for lossless `.vagprofile` round-trip fidelity across all OBD-II and ODIS scaling factors. Zero scope creep and zero added dependencies.

## Issues Encountered
- Replaced `u32::is_multiple_of` (stabilized in Rust 1.87) with `% 8 == 0` in `vag-data-profile::decode` before commit to preserve workspace MSRV 1.85 compatibility.

## User Setup Required
None - no external service configuration required.

## Next Phase Readiness
- `vag-data-profile` schema, codec, decoder, and `export_profile::{Compiled, compile, resolve_car, default_output_path, write_bundle, render_card}` are ready for Plan `08-02` to add the LAN HTTP/QR server (`--qr`), wire `vagcan export-profile` into `crates/cli/vag-cli`, and add `trycmd` e2e coverage and documentation.

## Self-Check: PASSED

---
*Phase: 08-per-car-profile-export-lan-qr-transfer*
*Completed: 2026-12-31*
