# Phase 7: ESP32-C3 BLE Telemetry Transport & Quiet OLED - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in CONTEXT.md — this log preserves the alternatives considered.

**Date:** 2026-12-31
**Phase:** 07-esp32-c3-ble-telemetry-transport-quiet-oled
**Areas discussed:** Quiet-OLED trigger, Quiet-OLED display layout, Ride-along batching fallback deadline, Physical buttons/cruise stalk behavior

---

## Quiet-OLED Trigger (`FWBLE-02`)

| Option | Description | Selected |
|--------|-------------|----------|
| Explicit BLE text command (`host on` / `host off`) + auto-reset on disconnect | Requires explicit opt-in from AA | |
| Automatic activation whenever BLE session has ≥ 1 active `Subscribe` | Zero new protocol commands; restores OLED automatically when subs drop to 0 or BLE disconnects | ✓ |
| Agent's discretion | — | |

**User's choice:** Automatic quiet-OLED activation when BLE client holds ≥ 1 active `Subscribe`.

---

## Quiet-OLED Display Layout (`FWBLE-02`)

| Option | Description | Selected |
|--------|-------------|----------|
| Compact status screen in `Frame::Adapter` style (`BLE HOST`, sub count, packet/s, CAN `exch/s`) | Reuses existing renderer pattern, ~0 extra static RAM | ✓ |
| Nearly blank / off OLED matrix | Minimal light at night | |
| Agent's discretion | — | |

**User's choice:** Compact status screen reusing `Frame::Adapter` style.

---

## Ride-Along Batching Fallback Deadline (`FWBLE-01`)

| Option | Description | Selected |
|--------|-------------|----------|
| `min(2 * min_period_ms, 250 ms)` bounded fallback when fastest ECU is silent | Zero delay on fast ticks; slow readings never stall > 250 ms | ✓ |
| Wait until `period_ms / 4` of slowest buffered channel | Longer worst-case latency on silent fast ECU | |
| Agent's discretion | — | |

**User's choice:** Bounded fallback deadline `min(2 * min_period_ms, 250 ms)`.

---

## Physical Buttons & Cruise Stalk During Quiet OLED (`FWBLE-02`)

| Option | Description | Selected |
|--------|-------------|----------|
| Ignored like `Adapter` mode (all control from AA screen, no stalk polling) | Zero conflict and zero wasted CAN bus slots | ✓ |
| Button/stalk press exits quiet-OLED back to local panel | Local override | |
| Agent's discretion | — | |

**User's choice:** "Не, без рычажка. Управление с экрана" — no stalk/button control during quiet-OLED; control stays on the Android Auto screen.
