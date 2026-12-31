package dev.vagcan.dash.car

import dev.vagcan.dash.ble.ReadingKey
import dev.vagcan.dash.core.DashSeedData
import kotlin.math.sqrt

/**
 * Profile-resolved stopwatch channel configuration derived exclusively from [DashSeedData.stopwatch].
 * Never hardcodes any fallback speed DID or vehicle scaling.
 */
data class StopwatchConfig(
    val speedKey: ReadingKey,
    val requestId: Int,
    val responseId: Int,
    val did: Int,
    val label: String,
    val unitText: String,
    val kmHPerUnit: Double,
    val marks: List<Int>,
) {
    companion object {
        fun fromSeed(seed: DashSeedData?): StopwatchConfig? {
            val sw = seed?.stopwatch ?: return null
            if (sw.responseId <= 0) return null
            return StopwatchConfig(
                speedKey = ReadingKey(
                    requestId = sw.requestId,
                    did = sw.did,
                    bitOffset = sw.bitOffset,
                ),
                requestId = sw.requestId,
                responseId = sw.responseId,
                did = sw.did,
                label = sw.label,
                unitText = sw.unitText,
                kmHPerUnit = sw.kmHPerUnit,
                marks = sw.marks.filter { it > 0 }.take(StopwatchEngine.MAX_MARKS),
            )
        }
    }
}

/**
 * Lifecycle phase of [StopwatchEngine], matching `vag-dash-render/src/stopwatch.rs` plus
 * an explicit [UNCONFIGURED] state when no stopwatch profile is active.
 */
enum class StopwatchPhase {
    UNCONFIGURED,
    NOT_MEASURED,
    IDLE,
    ARMED,
    RUNNING,
    DONE,
}

/**
 * Timing outcome for one speed target mark (e.g., `60` or `100` km/h).
 */
data class StopwatchMarkResult(
    val targetKmh: Int,
    val elapsedSec: Double?,
)

/**
 * Snapshot of one active, finished, or aborted acceleration run.
 */
data class StopwatchRun(
    val marks: List<StopwatchMarkResult>,
    val launchOffsetSec: Double?,
    val aborted: Boolean,
)

/**
 * Immutable UI snapshot emitted by [StopwatchEngine].
 */
data class StopwatchSnapshot(
    val phase: StopwatchPhase,
    val speedKmh: Double?,
    val liveElapsedSec: Double?,
    val run: StopwatchRun?,
    val bestPrimaryMarkSec: Double?,
    val primaryTargetKmh: Int?,
    val marks: List<Int>,
    val speedLabel: String?,
)

/**
 * Pure-Kotlin ESP32 `boardAtMs` acceleration stopwatch engine reproducing
 * `vag-dash-render/src/stopwatch.rs` verbatim:
 * - `ARMING_HOLD_MS = 1_000`, `START_FIT_MS = 400`, `MIN_FIT_SAMPLES = 3`, `SILENCE_MS = 1_300`
 * - Strictly driven by ESP32 `boardAtMs` timestamps (never phone wall clock)
 * - Constant-jerk `sqrt(v)` least-squares + 2-point line bracket launch reconstruction
 * - Linear crossing interpolation between consecutive samples
 * - Clean auto-reset on ESP32 `boardAtMs` reboot/wrap (`boardAtMs < previousBoardAtMs`)
 */
class StopwatchEngine(
    config: StopwatchConfig? = null,
) {
    private data class TimedSample(
        val atMs: Long,
        val kmh: Double,
    )

    private data class Point(
        val t: Double,
        val kmh: Double,
    )

    /**
     * Online running-sum launch estimator matching `stopwatch.rs::Fit`.
     */
    private class LaunchFit {
        private var n: Int = 0
        private var st: Double = 0.0
        private var sy: Double = 0.0
        private var stt: Double = 0.0
        private var sty: Double = 0.0
        private var first: Point? = null
        private var second: Point? = null

        fun push(tSec: Double, kmh: Double) {
            if (!tSec.isFinite() || !kmh.isFinite() || kmh <= 0.0) return
            val y = sqrt(kmh)
            if (!y.isFinite()) return
            n += 1
            st += tSec
            sy += y
            stt += tSec * tSec
            sty += tSec * y
            when {
                first == null -> first = Point(tSec, kmh)
                second == null -> second = Point(tSec, kmh)
            }
        }

        fun launch(): Double? {
            val (earliest, latest) = bracket() ?: return null
            val mid = 0.5 * (earliest + latest)
            return mid.takeIf { it.isFinite() }
        }

        fun bracket(): Pair<Double, Double>? {
            val f = first ?: return null
            val s = second ?: return null
            val rise = s.kmh - f.kmh
            val step = s.t - f.t
            val line = if (rise > 0.0 && step > 0.0) {
                minOf(f.t - f.kmh * step / rise, f.t)
            } else {
                f.t
            }
            val quadRaw = constantJerkLaunch() ?: return null
            val quadratic = minOf(quadRaw, f.t)
            if (!line.isFinite() || !quadratic.isFinite()) return null
            return minOf(quadratic, line) to maxOf(quadratic, line)
        }

        private fun constantJerkLaunch(): Double? {
            if (n < MIN_FIT_SAMPLES) return null
            val count = n.toDouble()
            val xBar = st / count
            val yBar = sy / count
            val sxx = stt - count * xBar * xBar
            val sxy = sty - count * xBar * yBar
            if (!sxx.isFinite() || sxx <= 0.0) return null
            val gradient = sxy / sxx
            if (!gradient.isFinite() || gradient <= 0.0) return null
            val root = xBar - yBar / gradient
            return root.takeIf { it.isFinite() }
        }
    }

    private var activeConfig: StopwatchConfig? = null
    private var activeMarks: List<Int> = emptyList()
    private var primaryIndex: Int? = null

    private var phase: StopwatchPhase = StopwatchPhase.UNCONFIGURED
    private var standingSinceMs: Long? = null
    private var previous: TimedSample? = null
    private var lastBoardAtMs: Long? = null
    private var lastSpeedKmh: Double? = null

    private var startedMs: Long = 0L
    private var fit: LaunchFit = LaunchFit()
    private var currentCrossed: Array<Double?> = arrayOfNulls(MAX_MARKS)
    private var currentLaunch: Double? = null

    private var lastRun: StopwatchRun? = null
    private var finishedRun: StopwatchRun? = null
    private var bestPrimaryMarkSec: Double? = null

    init {
        reconfigure(config)
    }

    fun reconfigure(config: StopwatchConfig?) {
        activeConfig = config
        activeMarks = config?.marks?.filter { it > 0 }?.take(MAX_MARKS).orEmpty()
        primaryIndex = activeMarks.indices.maxByOrNull { activeMarks[it] }

        standingSinceMs = null
        previous = null
        lastBoardAtMs = null
        lastSpeedKmh = null
        startedMs = 0L
        fit = LaunchFit()
        currentCrossed = arrayOfNulls(MAX_MARKS)
        currentLaunch = null
        lastRun = null
        finishedRun = null
        bestPrimaryMarkSec = null

        phase = when {
            config == null -> StopwatchPhase.UNCONFIGURED
            !config.kmHPerUnit.isFinite() || config.kmHPerUnit <= 0.0 || activeMarks.isEmpty() -> {
                StopwatchPhase.NOT_MEASURED
            }

            else -> StopwatchPhase.IDLE
        }
    }

    fun onSample(rawValue: Double?, boardAtMs: Long): StopwatchSnapshot {
        if (phase == StopwatchPhase.UNCONFIGURED || phase == StopwatchPhase.NOT_MEASURED) {
            return snapshot()
        }
        val cfg = activeConfig ?: return snapshot()

        val prevSeen = lastBoardAtMs
        if (prevSeen != null && boardAtMs < prevSeen) {
            handleClockReset()
        }

        checkSilenceAt(boardAtMs)
        lastBoardAtMs = boardAtMs

        val validRaw = rawValue?.takeIf { it.isFinite() }
        if (validRaw == null) {
            lastSpeedKmh = null
            return snapshot()
        }

        val standing = validRaw == 0.0
        val kmh = validRaw * cfg.kmHPerUnit
        if (!kmh.isFinite()) {
            lastSpeedKmh = null
            return snapshot()
        }
        lastSpeedKmh = kmh

        when (phase) {
            StopwatchPhase.UNCONFIGURED, StopwatchPhase.NOT_MEASURED -> Unit
            StopwatchPhase.IDLE, StopwatchPhase.DONE -> {
                if (standing) {
                    val since = standingSinceMs ?: boardAtMs.also { standingSinceMs = it }
                    if ((boardAtMs - since).coerceAtLeast(0L) >= ARMING_HOLD_MS) {
                        phase = StopwatchPhase.ARMED
                    }
                } else {
                    standingSinceMs = null
                }
            }

            StopwatchPhase.ARMED -> {
                when {
                    validRaw > 0.0 -> launch(boardAtMs)
                    !standing -> {
                        phase = StopwatchPhase.IDLE
                        standingSinceMs = null
                    }
                }
            }

            StopwatchPhase.RUNNING -> {
                if (standing) {
                    endRun(aborted = true)
                    standingSinceMs = boardAtMs
                }
            }
        }

        if (phase == StopwatchPhase.RUNNING) {
            advance(boardAtMs, kmh)
        }
        previous = TimedSample(atMs = boardAtMs, kmh = kmh)
        return snapshot()
    }

    fun onSilenceCheck(boardAtMs: Long): StopwatchSnapshot {
        if (phase == StopwatchPhase.UNCONFIGURED || phase == StopwatchPhase.NOT_MEASURED) {
            return snapshot()
        }
        val prevSeen = lastBoardAtMs
        if (prevSeen != null && boardAtMs < prevSeen) {
            handleClockReset()
            return snapshot()
        }
        checkSilenceAt(boardAtMs)
        return snapshot()
    }

    /**
     * Checks silence using an externally measured elapsed interval since the last received
     * BLE sample (for total radio silence where no board `at_ms` arrives at all).
     */
    fun onWallSilenceElapsed(elapsedSinceLastSampleMs: Long): StopwatchSnapshot {
        if (phase == StopwatchPhase.UNCONFIGURED || phase == StopwatchPhase.NOT_MEASURED) {
            return snapshot()
        }
        if (elapsedSinceLastSampleMs <= SILENCE_MS) {
            return snapshot()
        }
        applySilenceTransition()
        return snapshot()
    }

    /**
     * Drops any in-progress or aborted run while preserving the last finished run and
     * [StopwatchSnapshot.bestPrimaryMarkSec], returning to [StopwatchPhase.IDLE].
     */
    fun reset(): StopwatchSnapshot {
        if (phase == StopwatchPhase.UNCONFIGURED || phase == StopwatchPhase.NOT_MEASURED) {
            return snapshot()
        }
        if (lastRun?.aborted == true) {
            lastRun = finishedRun
        }
        phase = StopwatchPhase.IDLE
        standingSinceMs = null
        previous = null
        fit = LaunchFit()
        currentCrossed = arrayOfNulls(MAX_MARKS)
        currentLaunch = null
        return snapshot()
    }

    fun snapshot(): StopwatchSnapshot {
        val runOnShow = when (phase) {
            StopwatchPhase.RUNNING -> buildCurrentRun(aborted = false)
            StopwatchPhase.UNCONFIGURED, StopwatchPhase.NOT_MEASURED -> null
            else -> lastRun
        }
        val liveElapsed = if (phase == StopwatchPhase.RUNNING) {
            val currentAtMs = previous?.atMs ?: startedMs
            val sinceFirstSec = (currentAtMs - startedMs).coerceAtLeast(0L) / 1000.0
            (sinceFirstSec - (currentLaunch ?: 0.0)).coerceAtLeast(0.0)
        } else {
            null
        }
        val shownSpeed = when (phase) {
            StopwatchPhase.UNCONFIGURED, StopwatchPhase.NOT_MEASURED -> null
            else -> lastSpeedKmh
        }

        return StopwatchSnapshot(
            phase = phase,
            speedKmh = shownSpeed,
            liveElapsedSec = liveElapsed,
            run = runOnShow,
            bestPrimaryMarkSec = bestPrimaryMarkSec,
            primaryTargetKmh = primaryIndex?.let { activeMarks[it] },
            marks = activeMarks,
            speedLabel = activeConfig?.label,
        )
    }

    internal fun currentLaunchBracket(): Pair<Double, Double>? = fit.bracket()

    private fun handleClockReset() {
        if (lastRun?.aborted == true) {
            lastRun = finishedRun
        }
        phase = StopwatchPhase.IDLE
        standingSinceMs = null
        previous = null
        lastBoardAtMs = null
        lastSpeedKmh = null
        fit = LaunchFit()
        currentCrossed = arrayOfNulls(MAX_MARKS)
        currentLaunch = null
    }

    private fun checkSilenceAt(boardAtMs: Long) {
        val prev = previous ?: return
        if ((boardAtMs - prev.atMs).coerceAtLeast(0L) <= SILENCE_MS) {
            return
        }
        applySilenceTransition()
    }

    private fun applySilenceTransition() {
        when (phase) {
            StopwatchPhase.RUNNING -> {
                previous = null
                standingSinceMs = null
                lastSpeedKmh = null
                endRun(aborted = true)
            }

            StopwatchPhase.ARMED -> {
                previous = null
                standingSinceMs = null
                lastSpeedKmh = null
                phase = StopwatchPhase.IDLE
            }

            else -> Unit
        }
    }

    private fun launch(boardAtMs: Long) {
        phase = StopwatchPhase.RUNNING
        startedMs = boardAtMs
        fit = LaunchFit()
        currentCrossed = arrayOfNulls(MAX_MARKS)
        currentLaunch = null
    }

    private fun sinceStartSec(atMs: Long): Double = (atMs - startedMs) / 1000.0

    private fun advance(boardAtMs: Long, kmh: Double) {
        val t = sinceStartSec(boardAtMs)
        val afterMs = (boardAtMs - startedMs).coerceAtLeast(0L)
        if (kmh > 0.0 && afterMs <= START_FIT_MS) {
            fit.push(afterMs / 1000.0, kmh)
            currentLaunch = fit.launch()
        }

        val prev = previous
        if (prev != null) {
            val t0 = sinceStartSec(prev.atMs)
            val before = prev.kmh
            for (i in activeMarks.indices) {
                val target = activeMarks[i].toDouble()
                if (currentCrossed[i] == null && before < target && kmh >= target) {
                    val deltaKmh = kmh - before
                    if (deltaKmh > 0.0) {
                        val crossedAt = t0 + (t - t0) * (target - before) / deltaKmh
                        if (crossedAt.isFinite()) {
                            currentCrossed[i] = crossedAt
                        }
                    }
                }
            }
        }

        val highestIdx = primaryIndex
        if (highestIdx != null && currentCrossed[highestIdx] != null) {
            endRun(aborted = false)
            standingSinceMs = null
        }
    }

    private fun endRun(aborted: Boolean) {
        val completed = buildCurrentRun(aborted = aborted)
        lastRun = completed
        if (!aborted) {
            finishedRun = completed
            val primaryTime = primaryIndex?.let { completed.marks.getOrNull(it)?.elapsedSec }
            if (primaryTime != null && primaryTime.isFinite() && primaryTime > 0.0) {
                val prevBest = bestPrimaryMarkSec
                if (prevBest == null || primaryTime < prevBest) {
                    bestPrimaryMarkSec = primaryTime
                }
            }
        }
        phase = StopwatchPhase.DONE
    }

    private fun buildCurrentRun(aborted: Boolean): StopwatchRun {
        val results = activeMarks.indices.map { i ->
            StopwatchMarkResult(
                targetKmh = activeMarks[i],
                elapsedSec = markTime(currentCrossed[i], currentLaunch),
            )
        }
        return StopwatchRun(
            marks = results,
            launchOffsetSec = currentLaunch,
            aborted = aborted,
        )
    }

    private fun markTime(crossedAt: Double?, launch: Double?): Double? {
        if (crossedAt == null || launch == null) return null
        val elapsed = crossedAt - launch
        return if (elapsed.isFinite() && elapsed >= 0.0) elapsed else null
    }

    companion object {
        const val ARMING_HOLD_MS: Long = 1_000L
        const val START_FIT_MS: Long = 400L
        const val MIN_FIT_SAMPLES: Int = 3
        const val SILENCE_MS: Long = 1_300L
        const val MAX_MARKS: Int = 3
    }
}
