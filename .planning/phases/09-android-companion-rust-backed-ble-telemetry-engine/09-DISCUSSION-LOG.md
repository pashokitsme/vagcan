# Phase 9: Android Companion & Rust-Backed BLE Telemetry Engine - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in CONTEXT.md — this log preserves the alternatives considered.

**Date:** 2026-12-31
**Phase:** 09-android-companion-rust-backed-ble-telemetry-engine
**Areas discussed:** QR scanner approach, BLE device discovery & memory, Phone page/channel editor, BLE ForegroundService lifecycle

---

## QR Scanner (`BLEAPP-01`)

| Option | Description | Selected |
|--------|-------------|----------|
| System Google Code Scanner (`play-services-code-scanner`) + SAF file picker + manual URL field | Zero `CAMERA` permission on Pixel 9, lightweight APK, instant LAN QR scan | ✓ |
| In-app CameraX + ZXing | Offline without Play Services, requires `CAMERA` permission and larger APK | |
| Agent's discretion | — | |

**User's choice:** System Google Code Scanner + file picker + manual URL field.

---

## BLE Discovery & Board Selection (`BLEAPP-02`)

| Option | Description | Selected |
|--------|-------------|----------|
| Auto-scan by NUS UUID / `vagcan-dash` + saved last MAC for fast reconnect + manual board picker screen | Zero friction daily reconnect with multi-board support | ✓ |
| Auto-connect to first `vagcan-dash` with no picker | Simpler but no board switching | |
| Agent's discretion | — | |

**User's choice:** Auto-scan + saved last MAC + manual board picker screen.

---

## Phone Page & Channel Editor (`BLEAPP-04`)

| Option | Description | Selected |
|--------|-------------|----------|
| Seed from imported `dash.toml` + full on-phone page/channel editor (any profile channel, 20/5/1 Hz, widget style) shared with Phase 10 AA | Unified page model powering both phone Live view and Android Auto | ✓ |
| View/toggle `dash.toml` pages only | No channel editing on phone | |
| Agent's discretion | — | |

**User's choice:** Seed from `dash.toml` + full on-phone page/channel editor shared with Phase 10.

---

## BLE ForegroundService Lifecycle (`BLEAPP-02`)

| Option | Description | Selected |
|--------|-------------|----------|
| Auto-start on AA open or phone Connect; auto-disconnect ~10–15 s after both AA and phone UI close | ESP32 promptly resumes advertising and restores normal OLED | ✓ |
| Keep BLE connected indefinitely until manual Disconnect | Holds ESP32 single-central slot continuously | |
| Agent's discretion | — | |

**User's choice:** Auto-start on AA/Connect, auto-disconnect ~10–15 s after both AA and phone UI close.
