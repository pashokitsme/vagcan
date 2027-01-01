# Phase 7: ESP32-C3 BLE Telemetry Transport & Quiet OLED - Context

**Gathered:** 2026-12-31
**Status:** Ready for planning

<domain>
## Phase Boundary

Upgrade `vag-dash-fw` (and linked `no_std` crates `vag-dash-core` / `vag-dash-render` / `vag-uds-client` as needed) so BLE telemetry uses rate-aware ride-along batching in `notifier` with zero wire-format breakage and zero added latency on fast channels, and so active BLE subscriptions automatically engage a host-owned "quiet OLED" mode that yields 100% of CAN bus polling budget to the BLE host while preserving all radio `Guard` invariants and `just fw-ram` limits.

</domain>

<decisions>
## Implementation Decisions

### Quiet-OLED Trigger & Lifecycle (`FWBLE-02`)
- **D-01:** Automatically enter "quiet OLED" (`BLE HOST`) mode whenever the connected BLE session holds **≥ 1 active `Subscribe`** — no new BLE command is required. Automatically restore normal OLED panel pages as soon as active BLE subscriptions drop to **0** (explicit `Unsubscribe` of last sub, `Hello` session reset, or BLE disconnect). One-shot BLE commands (`dashcfg` text, `vagcan info --ble`, `vagcan faults --ble`) leave the normal OLED panel running.

### Quiet-OLED Display Layout (`FWBLE-02`)
- **D-02:** Render a compact status screen on the 256×64 SSD1322 OLED reusing the existing `Frame::Adapter` renderer style — heading (`BLE HOST`), active subscription count, BLE reading/notification rate, and CAN exchange rate (`exch/s`), keeping static-RAM overhead near zero.

### Ride-Along Batching & Fallback Policy (`FWBLE-01`)
- **D-03:** Implement rate-aware ride-along batching for BLE `Reading` frames (pure host-testable core logic in `no_std` crate + Embassy timer integration in `vag-dash-fw` `notifier`):
  - Track active BLE subscriptions' `period_ms` to compute `min_period_ms` (the fastest active subscription cadence).
  - Flush immediately (**0 ms added latency**) on any fast-tier `Reading` (`period_ms <= min_period_ms`), any `Priority::Timing` `Reading`, any one-shot `Answer`, or any `dashcfg` `Text` line — packing all buffered slower `Reading` frames into the same notification up to `notify_size(conn)` (`UART_MTU = 244 B`).
  - Buffer slower `Reading` frames (`period_ms > min_period_ms`) without triggering an immediate `tx.notify()` until either (a) a fast/immediate frame arrives, (b) adding the next frame would exceed `notify_size(conn)`, or (c) the bounded fallback deadline **`min(2 * min_period_ms, 250 ms)`** expires (protecting slow channels if the fastest ECU goes temporarily silent / backed off).
  - Preserve 100% wire compatibility with `vag_uds_transport::link` (`Reassembler` already splits concatenated frames from one BLE chunk).

### Physical Inputs & Stalk Behavior During Quiet OLED (`FWBLE-02`)
- **D-04:** Suppress cruise-stalk polling and local button/stalk page or stopwatch transitions while quiet-OLED mode is active (matching `Adapter` mode behavior) — all interaction comes from the Android Auto screen, no stalk polling competes for CAN bus slots, and normal OLED/stalk/button behavior resumes automatically when quiet-OLED ends.

### Safety & RAM Budget (`FWBLE-03`)
- **D-05:** All board-side radio `Guard` invariants remain permanently enforced (`0x10`/`0x19`/`0x22`/`0x3E` read-only allowlist, road-speed check for session changes, subscription/sweep/walk limits, no raw `slcan` over BLE). Report exact `just fw-ram` static-RAM and `.stack` deltas (before vs after) for both `ble` and `no-ble` builds.

### Agent's Discretion
- Exact module placement of the pure `no_std` ride-along batcher state machine (e.g. `vag-dash-core` or `vag-uds-client`) so it can be thoroughly unit-tested on the host (`cargo test`) without hardware.
- Exact wording/fields of the `mode=` key in `dashcfg state` (e.g., `mode=ble-host` vs `mode=panel`/`mode=adapter`, keeping existing `dashcfg` / e2e parsers compatible).
- Exact visual layout/spacing of the `BLE HOST` screen inside `vag-dash-render` matching `Frame::Adapter`'s typography and `dashsim` preview support.

</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Project & Milestone Specs
- `.planning/PROJECT.md` — v0.5 milestone goal and permanent `vagcan` safety/RAM invariants
- `.planning/REQUIREMENTS.md` — `FWBLE-01`, `FWBLE-02`, `FWBLE-03`
- `.planning/ROADMAP.md` — Phase 7 goal and success criteria
- `AGENTS.md` — Mandatory safety rules, firmware RAM budget (`just fw-ram`), formatting (`rustfmt.toml`, edition 2024), and `Assisted-By:` commit conventions
- `ARCHITECTURE.md` — Permanent dash invariants and single-owner bus scheduler design

### Firmware & Shared `no_std` Crates
- `crates/dash/vag-dash-fw/src/bin/dash.rs` — `notifier`, `OUTBOX`, `BLE_CLIENT`, `uds_server`, `bus_task`, `render_task`, `control_task`, `adapter_mode()`, and `state_line()`
- `crates/dash/vag-dash-fw/ram-budget.sh` — Static-RAM ceilings and `.stack` floors (`ble` and `no-ble`)
- `crates/uds/vag-uds-transport/src/link.rs` — Framed `Subscribe`/`Reading`/`Answer`/`Reassembler` wire protocol
- `crates/uds/vag-uds-client/src/guard.rs` — Radio `Guard` enforcement (`MAX_SUBSCRIPTIONS`, `MIN_PERIOD_MS`, `RADIO_BUS_SHARE_PERMILLE`)
- `crates/uds/vag-uds-client/src/remote.rs` — Board-side remote `Session`
- `crates/uds/vag-uds-client/src/schedule/mod.rs` — `Planner` compression, budgets, and priorities
- `crates/dash/vag-dash-render/src/screen.rs` — `Screen` state machine and `Adapter` mode suppression
- `crates/dash/vag-dash-render/src/render.rs` — `Frame::Adapter` OLED rendering layout

</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Assets
- `vag_dash_render::render::Frame::Adapter`: Existing clean status screen renderer for non-panel modes; ideal template for the `BLE HOST` screen.
- `vag_dash_fw::bin::dash::notifier` (`dash.rs:1246-1298`): Already coalesces immediately queued `OUTBOX` items up to `notify_size(conn)` (`UART_MTU = 244 B`). Extending it with rate-aware hold/flush state reuses existing buffers cleanly.
- `vag_uds_transport::link::Reassembler::push`: Already decodes multiple concatenated frames from a single BLE notification chunk with zero wire-format changes.
- `vag_dash_core`: Host-tested `no_std` crate where pure firmware state machines (`bus_rate`, `faults`, `frames`, `exchange`, `values`) live — ideal home for a unit-tested ride-along batcher policy.

### Established Patterns
- Pure `no_std` logic lives in host-tested crates (`vag-dash-core`, `vag-dash-render`, `vag-uds-client`) and thin async/hardware glue lives in `vag-dash-fw`.
- All firmware changes report exact `just fw-ram` deltas (`ble` and `no-ble` builds) and pass full `just check` (including `just no-std`, `just fw-check`, `just fw-ram`, `just dead-code`, `just fmt-check`).

### Integration Points
- `vag-dash-fw/src/bin/dash.rs`: BLE `Session` subscription count → quiet-OLED signal (`PAGES_CHANGED` / `STATE_CHANGED`), `bus_task` skipping panel/stalk/fault-count subscriptions while BLE host owns the bus, `render_task` drawing `BLE HOST` frame, and `notifier` applying ride-along batching.

</code_context>

<specifics>
## Specific Ideas

- User insight: because polling cadences (e.g., 20 Hz / 5 Hz / 1 Hz) are known upfront from `Subscribe.period_ms`, slower measurements simply ride along in the nearest fast batch instead of triggering separate GATT notifications or adding blind Nagle latency to fast channels.
- User wants zero cruise-stalk interference during quiet-OLED — control lives on the Android Auto screen.

</specifics>

<deferred>
## Deferred Ideas

- Explicit `host on` / `host off` BLE text toggle (not needed since automatic activation on ≥1 active BLE subscription covers both AA and CLI `watch --ble` / `measure --ble` cleanly; could be revisited only if a user later wants simultaneous OLED + BLE `watch`).
- Plan-snapshot binary frame (`0x09 PlanSnapshot`) — unnecessary once OLED pauses in quiet-OLED mode and BLE subscriptions own 100% of the CAN bus directly.

### Reviewed Todos (not folded)
- `2026-12-05-replace-synthetic-sim-demos-with-real-car-captures-and-fill.md` — v0.4 README documentation media todo; unrelated to Phase 7 firmware BLE transport.

</deferred>

---

*Phase: 07-esp32-c3-ble-telemetry-transport-quiet-oled*
*Context gathered: 2026-12-31*
