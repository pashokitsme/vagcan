---
phase: 8
slug: per-car-profile-export-lan-qr-transfer
status: draft
nyquist_compliant: true
wave_0_complete: false
created: 2026-12-31
---

# Phase 8 — Validation Strategy

> Per-phase validation contract for feedback sampling during execution.

---

## Test Infrastructure

| Property | Value |
|----------|-------|
| **Framework** | Rust `cargo test` + `trycmd 0.15` (`crates/cli/vag-cli/tests/e2e.rs`) |
| **Config file** | `Cargo.toml` (workspace) + `justfile` |
| **Quick run command** | `cargo test -p vag-data-profile && cargo test -p vag-cli-diag export_profile && cargo test -p vag-cli-core --test source_guard` |
| **Full suite command** | `just check </dev/null` |
| **Estimated runtime** | ~45–90 seconds (full `just check` including `e2e`, `no-std`, `fw-check`, `fw-ram`, `dead-code`) |

---

## Sampling Rate

- **After every task commit:** Run the task's `<verify><automated>` command (`cargo test -p vag-data-profile ...`, `cargo test -p vag-cli-diag export_profile`, `cargo test -p vag-cli-core --test source_guard`).
- **After every plan wave:** Run `just dead-code && just fmt-check` (Wave 1) and full `just check </dev/null` (Wave 2).
- **Before `/gsd-verify-work`:** Full `just check </dev/null` must be 100% green with 0 B ESP32-C3 static-RAM delta.
- **Max feedback latency:** < 30 seconds per task test run; < 90 seconds for full `just check`.

---

## Per-Task Verification Map

| Task ID | Plan | Wave | Requirement | Threat Ref | Secure Behavior | Test Type | Automated Command | File Exists | Status |
|---------|------|------|-------------|------------|-----------------|-----------|-------------------|-------------|--------|
| 08-01-01 | 08-01 | 1 | PROF-01, PROF-02 | T-08-01, T-08-02, T-08-SC-01 | Pure-Rust `vag-data-profile` round-trips gzip+JSON v1, verifies SHA-256 before inflate, blocks >64 MiB gzip bombs & unknown schema versions, decodes all 9 `RawForm`s (LSB-first `Bits`, `> i32::MAX` overflow -> `None`), all 3 `Scaling`s (bounded-before-`INFINITE` `Enum`), and DTC lookup | unit | `cargo test -p vag-data-profile && RUSTFLAGS="--force-warn dead_code" cargo check -p vag-data-profile` | ❌ W0 (`crates/data/vag-data-profile/`) | ⬜ pending |
| 08-01-02 | 08-01 | 1 | PROF-01, PROF-02 | T-08-03, T-08-04, T-08-05 | Single-source ODIS-only, VCDS-only, and two-source profile compilation; DTC enumerators (`UnitCatalogue::codes`, `OdisFaults::open_run`/`all_named`); UDS cross-parity vs `MeasurementDef`; VIN auto-pick & traversal refusal; incompatible `dash.toml` graceful warning; atomic `replace_file`; `source_guard` + `dead-code` clean | unit + integration + static guard | `cargo test -p vag-data-profile && cargo test -p vag-data-labels dtc && cargo test -p vag-cli-diag export_profile && cargo test -p vag-cli-diag odisfaults && cargo test -p vag-cli-core --test source_guard && just dead-code` | ❌ W0 (`crates/cli/vag-cli-diag/src/export_profile.rs`) | ⬜ pending |
| 08-02-01 | 08-02 | 2 | PROF-03 | T-08-06, T-08-07, T-08-08, T-08-09, T-08-SC-02 | `--qr` loopback HTTP/1.1 server validates 128-bit CSPRNG token in constant time, serves strictly in-memory gzip bytes matching advertised SHA-256 across multiple downloads until shutdown, returns 400/403/404/405/431 on invalid/unauthorized requests, never logs secret token; UTF-8 half-block QR fits <=80 cols with TTY ANSI and `NO_COLOR` fallback | unit + loopback integration | `cargo test -p vag-cli-diag export_profile && cargo test -p vag-cli-core --test source_guard` | ❌ W0 (`crates/cli/vag-cli-diag/src/export_profile/{qr.rs,serve.rs}`) | ⬜ pending |
| 08-02-02 | 08-02 | 2 | PROF-01, PROF-02, PROF-03 | T-08-03, T-08-04, T-08-05 | `Command::ExportProfile` wired with `GLOBALS_APPLY` (`project`+`source`, no `slcan`) & `names_label_data`; `trycmd` e2e passes on `demo` (ODIS-only), `vcds-only`, and `two-sources`; `docs/commands.md` updated; full `just check </dev/null` green with 0 B `fw-ram` delta | unit + e2e + full CI suite | `just fmt && just check </dev/null` | ❌ W0 (`tests/e2e/*/export-profile.md`) | ⬜ pending |

*Status: ⬜ pending · ✅ green · ❌ red · ⚠️ flaky*

---

## Wave 0 Requirements

- [ ] `crates/data/vag-data-profile/{Cargo.toml,src/lib.rs,src/decode.rs}` — created in `08-01` Task 1 (TDD tracer)
- [ ] `crates/cli/vag-cli-diag/src/export_profile.rs` — created in `08-01` Task 2 (TDD)
- [ ] `crates/cli/vag-cli-diag/src/export_profile/{qr.rs,serve.rs}` — created in `08-02` Task 1 (TDD)
- [ ] `tests/e2e/{demo,vcds-only,two-sources}/export-profile.md` — created in `08-02` Task 2

*(Existing test harnesses `vag-cli-core --test source_guard`, `vag-cli --bin vagcan`, and `just e2e` / `just check` already exist and run cleanly.)*

---

## Manual-Only Verifications

| Behavior | Requirement | Why Manual | Test Instructions |
|----------|-------------|------------|-------------------|
| Visual camera scan of terminal UTF-8 QR code on Pixel 9 (dark & light terminal themes) | PROF-03 | Automated tests verify QR matrix encoding, quiet zone, ANSI/NO_COLOR output, <=80 col width, and loopback HTTP download, but phone camera optical contrast on a real terminal emulator is visual. | Run `vagcan export-profile --qr` in Terminal.app (dark and light profiles), point Pixel 9 camera at the QR code, confirm it decodes `http://<LAN-IP>:<port>/profile.vagprofile?t=...&sha256=...`, fetch via mobile browser or `curl`, confirm download log on stderr, and confirm Ctrl-C exits cleanly. *(End-to-end Android app QR scan will also be exercised on Pixel 9 in Phase 9 `BLEAPP-01`.)* |

---

## Validation Sign-Off

- [x] All tasks have `<automated>` verify or Wave 0 dependencies
- [x] Sampling continuity: no 3 consecutive tasks without automated verify
- [x] Wave 0 covers all MISSING references
- [x] No watch-mode flags
- [x] Feedback latency < 90s
- [x] `nyquist_compliant: true` set in frontmatter

**Approval:** pending execution
