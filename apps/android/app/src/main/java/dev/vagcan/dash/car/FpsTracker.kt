package dev.vagcan.dash.car

/**
 * Pure-Kotlin rolling-window FPS tracker with zero Android framework dependencies.
 */
class FpsTracker(
    private val windowNs: Long = 1_000_000_000L,
    private val maxSamples: Int = 240,
) {
    private val timestamps = ArrayDeque<Long>()
    private var lastFps: Double = 0.0

    fun onFrame(nowNs: Long): Double {
        if (timestamps.isNotEmpty() && nowNs <= timestamps.last()) {
            return lastFps
        }
        timestamps.addLast(nowNs)
        while (timestamps.size > 2 && (nowNs - timestamps.first() > windowNs || timestamps.size > maxSamples)) {
            timestamps.removeFirst()
        }
        if (timestamps.size < 2) {
            lastFps = 0.0
            return 0.0
        }
        val elapsedNs = timestamps.last() - timestamps.first()
        if (elapsedNs <= 0L) {
            return lastFps
        }
        lastFps = (timestamps.size - 1) * 1_000_000_000.0 / elapsedNs.toDouble()
        return lastFps
    }

    fun reset() {
        timestamps.clear()
        lastFps = 0.0
    }
}
