# Phase 8: Per-Car Profile Export & LAN QR Transfer - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in CONTEXT.md — this log preserves the alternatives considered.

**Date:** 2026-12-31
**Phase:** 08-per-car-profile-export-lan-qr-transfer
**Areas discussed:** Profile format, Profile channel/DTC scope, CLI ergonomics, LAN QR server lifecycle

---

## Profile Format

| Option | Description | Selected |
|--------|-------------|----------|
| Gzip-JSON (`.vagprofile`) with `schema_version = 1` + SHA-256 | Compact (~30–150 KB), reuses workspace `serde_json` + `miniz_oxide`, easy to version and share with Phase 9 Rust core | ✓ |
| Uncompressed JSON (`.json`) | Directly editable, larger (~1–3 MB with full DTC dictionary) | |
| Agent's discretion | — | |

**User's choice:** Gzip-JSON (`.vagprofile`) with SHA-256 digest.

---

## Profile Channel & DTC Scope

| Option | Description | Selected |
|--------|-------------|----------|
| All resolved channels + ODX-scoped DTC dictionary for every unit in `units.json` (single source ODIS or VCDS) + optional `dash.toml` pages/alarms | Full sensor selection on phone without re-exporting | ✓ |
| Only channels from `dash.toml` + DTC dictionary | Minimal file size, requires re-export to add sensors | |
| Agent's discretion | — | |

**User's choice:** All resolved channels and DTCs across all identified units in `units.json`, plus optional `dash.toml` pages/alarms.

---

## CLI Ergonomics

| Option | Description | Selected |
|--------|-------------|----------|
| Optional VIN (auto-pick sole car under `~/.vagcan/cars/`); `-o <path>`, `--qr` (combinable); default path `~/.vagcan/cars/<VIN>/profile.vagprofile` | Minimal typing, consistent with `vagcan` dash conventions | ✓ |
| Mandatory VIN + explicit `-o` or `--qr` | Strict explicit arguments | |
| Agent's discretion | — | |

**User's choice:** Optional VIN with automatic sole-car detection, combinable `-o` / `--qr`, default path under `~/.vagcan/cars/<VIN>/profile.vagprofile`.

---

## LAN QR Server Lifecycle

| Option | Description | Selected |
|--------|-------------|----------|
| Auto-exit after 1 successful download (or 5 min timeout / Ctrl-C) | One-shot shutdown | |
| Stay open until Ctrl-C (no auto-exit after download) | Allows easy re-scan or multi-device pickup | ✓ |
| Agent's discretion | — | |

**User's choice:** Keep the LAN HTTP server open until Ctrl-C (log each download on stderr, still protected by 128-bit CSPRNG token and SHA-256 in URL).
