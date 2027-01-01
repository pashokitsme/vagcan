package dev.vagcan.dash.ble

import java.util.UUID

/**
 * Exact BLE Nordic UART Service (NUS) UUIDs, framing limits, and timing constants matching
 * `crates/dash/vag-dash-ble/src/lib.rs`, `crates/dash/vag-dash-fw/src/bin/dash.rs`, and
 * `crates/uds/vag-uds-client/src/dtc.rs`.
 */
object BleConstants {
    const val NUS_SERVICE_STR = "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
    const val NUS_RX_STR = "6e400002-b5a3-f393-e0a9-e50e24dcca9e"
    const val NUS_TX_STR = "6e400003-b5a3-f393-e0a9-e50e24dcca9e"
    const val CCCD_UUID_STR = "00002902-0000-1000-8000-00805f9b34fb"

    val NUS_SERVICE: UUID = UUID.fromString(NUS_SERVICE_STR)
    val NUS_RX: UUID = UUID.fromString(NUS_RX_STR)
    val NUS_TX: UUID = UUID.fromString(NUS_TX_STR)
    val CCCD_UUID: UUID = UUID.fromString(CCCD_UUID_STR)

    /** Advertised GAP device name from `vag-dash-fw` (`DEVICE_NAME`). */
    const val BOARD_NAME = "vagcan-dash"

    /** Outgoing RX write cap matching `vag-dash-ble::WRITE_CHUNK`. */
    const val WRITE_CHUNK_MAX = 180

    /** Target ATT MTU requested after service discovery; board negotiates ~247–251. */
    const val REQUESTED_MTU = 247

    /** Minimum legal BLE 4.0 ATT MTU (Bluetooth Core Spec Vol 3 Part F §3.2.8). */
    const val MIN_ATT_MTU = 23

    /** ATT Write Request/Command header overhead (opcode + 2-byte handle). */
    const val ATT_HEADER_BYTES = 3

    /** Idle grace period before cleanly releasing the ESP32-C3 BLE link after last lease drops. */
    const val IDLE_GRACE_MS = 12_000L

    /** Per-operation GATT callback timeout before failing and freeing the queue. */
    const val GATT_OP_TIMEOUT_MS = 5_000L

    /** Handshake timeout awaiting `link::Message::HelloReply`. */
    const val HELLO_TIMEOUT_MS = 5_000L

    /** Timeout waiting for one ECU's UDS `0x19 0x02` DTC `Answer` frame. */
    const val DTC_REQUEST_TIMEOUT_MS = 3_000L

    /** Minimum inter-ECU delay during sequential DTC scans to respect board `Guard` rate limits. */
    const val DTC_PACE_MS = 120L

    /** Initial exponential backoff delay when reconnecting while a lease is held. */
    const val RECONNECT_INITIAL_MS = 2_000L

    /** Maximum exponential backoff delay between reconnect attempts. */
    const val RECONNECT_MAX_MS = 8_000L

    /** UDS ISO 14229-1 `0x19 0x02` DTC status mask for confirmed/stored faults (`CONFIRMED`). */
    const val DTC_STATUS_MASK_STORED = 0x08

    /** UDS ISO 14229-1 `0x19 0x02` DTC status mask for all status bits. */
    const val DTC_STATUS_MASK_ALL = 0xFF

    /** SharedPreferences file persisting the last user-selected board MAC and name. */
    const val BLE_PREFS_NAME = "vagcan_ble_prefs"
}
