---
phase: 08-per-car-profile-export-lan-qr-transfer
verified: 2026-12-31T17:17:00+03:00
status: passed
score: 3/3 must-haves verified
---

# Phase 8: Per-Car Profile Export & LAN QR Transfer — Verification Report

**Phase Goal:** Users can export any vehicle's self-contained, single-source diagnostic profile from `~/.vagcan/` atomically to disk or transfer it directly to a phone over the local network using a one-shot terminal QR code.
**Status:** `passed` (all 9 `just check` recipes green, 96 `trycmd` e2e assertions passing across ODIS-only, VCDS-only, and two-source suites, 0 B firmware RAM delta)

## Requirement Coverage

| Req ID | Description | Status | Evidence |
|--------|-------------|--------|----------|
| `PROF-01` | `vagcan export-profile <VIN>` compiles versioned, single-source (ODIS or VCDS) profile bundle from `~/.vagcan/` | ✓ Passed | `c23092eb`, `6a4b4621`, `70ba1159`; `crates/data/vag-data-profile` (`schema_version = 1`, pure Rust `flate2` `rust_backend` + `sha2 0.10`), ODIS-only & VCDS-only unit + `trycmd` tests, `source_guard` 4/4 |
| `PROF-02` | `vagcan export-profile [VIN] -o <path>` writes atomically with schema version & SHA-256 digest | ✓ Passed | `6a4b4621`, `70ba1159`, `5acbcf45`; `datadir::replace_file`, sole-VIN auto-pick, 10 new `trycmd` e2e assertions across `demo`, `vcds-only`, `two-sources` |
| `PROF-03` | `vagcan export-profile [VIN] --qr` serves over tokenized LAN HTTP with UTF-8 terminal QR code | ✓ Passed | `d0d20130`, `70ba1159`; `qrcodegen 1.8` <=80-col QR, 128-bit `getrandom` CSPRNG token with constant-time validation, stay-open-until-Ctrl-C per D-04, loopback multi-download & 400/403/404/405/431 HTTP tests |
