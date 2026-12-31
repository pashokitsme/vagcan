package dev.vagcan.dash.car

import dev.vagcan.dash.ble.ReadingKey
import dev.vagcan.dash.core.DashSeedData
import dev.vagcan.dash.core.DashSeedStopwatchData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StopwatchEngineTest {
    private val speedKey = ReadingKey(requestId = 0x7E0, did = 0x1005, bitOffset = 0)

    private fun testConfig(
        kmHPerUnit: Double = 0.5,
        marks: List<Int> = listOf(60, 100),
    ): StopwatchConfig = StopwatchConfig(
        speedKey = speedKey,
        requestId = 0x7E0,
        responseId = 0x7E8,
        did = 0x1005,
        label = "Road Speed",
        unitText = "km/h",
        kmHPerUnit = kmHPerUnit,
        marks = marks,
    )

    private fun drive(
        engine: StopwatchEngine,
        kmHPerUnit: Double,
        kmhAtSec: (Double) -> Double,
        fromMs: Long,
        toMs: Long,
        stepMs: Long,
    ): StopwatchSnapshot {
        var t = fromMs
        var last = engine.snapshot()
        while (t <= toMs) {
            val raw = kmhAtSec(t / 1000.0) / kmHPerUnit
            last = engine.onSample(raw, t)
            t += stepMs
        }
        return last
    }

    private fun ramp(t0Sec: Double, accelKmhPerSec: Double): (Double) -> Double = { t ->
        if (t <= t0Sec) 0.0 else accelKmhPerSec * (t - t0Sec)
    }

    private fun constantJerk(t0Sec: Double, jerk: Double): (Double) -> Double = { t ->
        if (t <= t0Sec) 0.0 else 0.5 * jerk * (t - t0Sec) * (t - t0Sec)
    }

    @Test
    fun unconfiguredAndUnmeasuredStatesStayHonest() {
        val unconfigured = StopwatchEngine(null)
        assertEquals(StopwatchPhase.UNCONFIGURED, unconfigured.snapshot().phase)
        assertNull(unconfigured.snapshot().speedKmh)
        assertNull(unconfigured.snapshot().run)
        assertEquals(StopwatchPhase.UNCONFIGURED, unconfigured.onSample(0.0, 0L).phase)

        for (badFactor in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val unmeasured = StopwatchEngine(testConfig(kmHPerUnit = badFactor))
            assertEquals(StopwatchPhase.NOT_MEASURED, unmeasured.snapshot().phase)
            val after = drive(unmeasured, 1.0, ramp(1.0, 20.0), 0L, 5_000L, 50L)
            assertEquals(StopwatchPhase.NOT_MEASURED, after.phase)
            assertNull(after.run)
            assertNull(after.speedKmh)
        }

        val noMarks = StopwatchEngine(testConfig(marks = emptyList()))
        assertEquals(StopwatchPhase.NOT_MEASURED, noMarks.snapshot().phase)
    }

    @Test
    fun fromSeedMapsStopwatchOrReturnsNullWithoutHardcodedFallback() {
        assertNull(StopwatchConfig.fromSeed(null))

        val emptySeed = DashSeedData(
            channels = emptyList(),
            pages = emptyList(),
            boundAlarms = emptyList(),
            stripVoltsChannel = null,
            stopwatchSpeedChannel = null,
            stopwatch = null,
        )
        assertNull(StopwatchConfig.fromSeed(emptySeed))

        val populated = emptySeed.copy(
            stopwatch = DashSeedStopwatchData(
                speedChannel = 0,
                requestId = 0x7E1,
                responseId = 0x7E9,
                did = 0x2201,
                bitOffset = 8,
                bitLength = 16,
                signed = false,
                bigEndian = true,
                label = "Vehicle Speed",
                unitText = "km/h",
                kmHPerUnit = 1.0,
                marks = listOf(60, 100, 200, 250),
            ),
        )
        val cfg = StopwatchConfig.fromSeed(populated)
        assertNotNull(cfg)
        assertEquals(ReadingKey(0x7E1, 0x2201, 8), cfg!!.speedKey)
        assertEquals(listOf(60, 100, 200), cfg.marks) // capped at MAX_MARKS = 3
        assertEquals(1.0, cfg.kmHPerUnit, 1e-9)
    }

    @Test
    fun standstillHoldRequiresFull1000MsAndCreepingOrReversingResets() {
        val engine = StopwatchEngine(testConfig())

        assertEquals(StopwatchPhase.IDLE, engine.onSample(0.0, 0L).phase)
        assertEquals(StopwatchPhase.IDLE, engine.onSample(0.0, StopwatchEngine.ARMING_HOLD_MS - 1L).phase)

        // Creeping at 500 ms resets hold timer
        val engine2 = StopwatchEngine(testConfig())
        engine2.onSample(0.0, 0L)
        engine2.onSample(2.0, 500L)
        engine2.onSample(0.0, 600L)
        assertEquals(StopwatchPhase.IDLE, engine2.onSample(0.0, 1_599L).phase)
        // Missing answer does not break hold
        assertEquals(StopwatchPhase.IDLE, engine2.onSample(null, 1_650L).phase)
        assertEquals(StopwatchPhase.ARMED, engine2.onSample(0.0, 1_600L + 100L).phase)

        // Exact 1_000 ms arms
        assertEquals(StopwatchPhase.ARMED, engine.onSample(0.0, StopwatchEngine.ARMING_HOLD_MS).phase)
        // Missing answer while armed does not launch
        assertEquals(StopwatchPhase.ARMED, engine.onSample(null, 1_100L).phase)
        // Reversing (negative raw value) disarms back to IDLE
        assertEquals(StopwatchPhase.IDLE, engine.onSample(-2.0, 1_150L).phase)
    }

    @Test
    fun constantJerkLaunchReconstructionMatchesFirmwareMidpointFormula() {
        // Matches stopwatch.rs::the_launch_is_the_midpoint_of_the_two_estimators
        val engine = StopwatchEngine(testConfig(kmHPerUnit = 0.5))
        drive(engine, 0.5, constantJerk(t0Sec = 1.05, jerk = 20.0), fromMs = 0L, toMs = 2_000L, stepMs = 100L)

        val snap = engine.snapshot()
        assertEquals(StopwatchPhase.RUNNING, snap.phase)
        val launch = snap.run?.launchOffsetSec
        assertNotNull(launch)
        val bracket = engine.currentLaunchBracket()
        assertNotNull(bracket)
        // Relative to first moving sample at 1.1 s:
        // constant-jerk root = 1.05 - 1.1 = -0.05
        // 2-point line root  = 1.0875 - 1.1 = -0.0125
        // midpoint           = -0.03125
        assertEquals(1.05 - 1.1, bracket!!.first, 1e-4)
        assertEquals(1.0875 - 1.1, bracket.second, 1e-4)
        assertEquals((1.05 + 1.0875) / 2.0 - 1.1, launch!!, 1e-4)
        assertTrue(launch <= 0.0)
    }

    @Test
    fun full20HzLinearRampRunInterpolatesMarksAndTracksBestPrimaryMark() {
        val engine = StopwatchEngine(testConfig(kmHPerUnit = 0.5, marks = listOf(60, 100)))

        // Run 1: 10 km/h per second from t=1.02 s -> first moving sample at 1.05 s,
        // 60 km/h crossed at 7.02 s (+5.97 s), 100 km/h crossed at 11.02 s (+9.97 s).
        val run1 = drive(engine, 0.5, ramp(t0Sec = 1.02, accelKmhPerSec = 10.0), 0L, 12_000L, 50L)
        assertEquals(StopwatchPhase.DONE, run1.phase)
        assertNotNull(run1.run)
        assertFalse(run1.run!!.aborted)
        val launch1 = run1.run!!.launchOffsetSec!!
        val bracket1 = engine.currentLaunchBracket()!!
        assertEquals(-0.03, bracket1.second, 1e-4) // 2-point line is exact on a ramp
        assertTrue(bracket1.first < bracket1.second)
        assertTrue(launch1 <= 0.0)

        val split60 = run1.run!!.marks[0].elapsedSec!!
        val split100 = run1.run!!.marks[1].elapsedSec!!
        assertEquals(5.97 - launch1, split60, 1e-4)
        assertEquals(9.97 - launch1, split100, 1e-4)
        assertEquals(split100, run1.bestPrimaryMarkSec!!, 1e-9)
        assertEquals(100, run1.primaryTargetKmh)

        // Run 2 (faster): stand still from 20_000..21_000 then 20 km/h per second from 21.02 s
        // -> first moving sample at 21.05 s, 100 km/h crossed at 26.02 s (+4.97 s)
        val run2 = drive(engine, 0.5, ramp(t0Sec = 21.02, accelKmhPerSec = 20.0), 20_000L, 27_000L, 50L)
        assertEquals(StopwatchPhase.DONE, run2.phase)
        val launch2 = run2.run!!.launchOffsetSec!!
        val split100Fast = run2.run!!.marks[1].elapsedSec!!
        assertEquals(4.97 - launch2, split100Fast, 1e-4)
        assertTrue(split100Fast < split100)
        assertEquals(split100Fast, run2.bestPrimaryMarkSec!!, 1e-9)

        // Run 3 (slower): bestPrimaryMarkSec remains run 2's faster time
        val run3 = drive(engine, 0.5, ramp(t0Sec = 41.02, accelKmhPerSec = 8.0), 40_000L, 55_000L, 50L)
        assertEquals(StopwatchPhase.DONE, run3.phase)
        assertEquals(split100Fast, run3.bestPrimaryMarkSec!!, 1e-9)
    }

    @Test
    fun fewerThanThreeSamplesInStartFitWindowProducesHonestNullTimes() {
        val engine = StopwatchEngine(testConfig(kmHPerUnit = 0.5))
        // 4 Hz (250 ms step) puts only 2 samples inside START_FIT_MS = 400 ms
        val snap = drive(engine, 0.5, ramp(t0Sec = 1.1, accelKmhPerSec = 20.0), 0L, 8_000L, 250L)
        assertEquals(StopwatchPhase.DONE, snap.phase)
        assertFalse(snap.run!!.aborted)
        assertNull(snap.run!!.launchOffsetSec)
        assertNull(snap.run!!.marks[0].elapsedSec)
        assertNull(snap.run!!.marks[1].elapsedSec)
        assertNull(snap.bestPrimaryMarkSec)
    }

    @Test
    fun returningToStandstillMidRunAbortsAndPreservesClosedSplits() {
        val engine = StopwatchEngine(testConfig(kmHPerUnit = 0.5))
        val upAndDown: (Double) -> Double = { t ->
            when {
                t <= 1.0 -> 0.0
                t <= 5.0 -> 20.0 * (t - 1.0) // reaches 80 km/h (past 60, short of 100)
                t <= 9.0 -> 80.0 - 20.0 * (t - 5.0)
                else -> 0.0
            }
        }
        val snap = drive(engine, 0.5, upAndDown, 0L, 9_100L, 50L)
        assertEquals(StopwatchPhase.DONE, snap.phase)
        assertTrue(snap.run!!.aborted)
        assertNotNull(snap.run!!.marks[0].elapsedSec) // 0-60 preserved
        assertNull(snap.run!!.marks[1].elapsedSec) // 0-100 not reached
        assertNull(snap.bestPrimaryMarkSec)

        // The standstill at 9_000 started the next hold -> armed by 10_000
        assertEquals(StopwatchPhase.ARMED, engine.onSample(0.0, 10_000L).phase)
    }

    @Test
    fun silenceOver1300MsAbortsRunningAndDisarmsArmedWhile1300MsInclusiveSurvives() {
        // Running silence check
        val running = StopwatchEngine(testConfig(kmHPerUnit = 0.5))
        drive(running, 0.5, ramp(1.0, 20.0), 0L, 2_500L, 50L)
        assertEquals(StopwatchPhase.RUNNING, running.snapshot().phase)

        // Exactly 1_300 ms survives
        assertEquals(StopwatchPhase.RUNNING, running.onSilenceCheck(2_500L + StopwatchEngine.SILENCE_MS).phase)
        // 1_301 ms aborts
        val aborted = running.onSilenceCheck(2_501L + StopwatchEngine.SILENCE_MS)
        assertEquals(StopwatchPhase.DONE, aborted.phase)
        assertTrue(aborted.run!!.aborted)

        // Armed silence disarms to IDLE
        val armed = StopwatchEngine(testConfig(kmHPerUnit = 0.5))
        armed.onSample(0.0, 0L)
        assertEquals(StopwatchPhase.ARMED, armed.onSample(0.0, 1_000L).phase)
        assertEquals(StopwatchPhase.ARMED, armed.onSilenceCheck(1_000L + StopwatchEngine.SILENCE_MS).phase)
        assertEquals(StopwatchPhase.IDLE, armed.onSilenceCheck(1_001L + StopwatchEngine.SILENCE_MS).phase)

        // Wall-silence elapsed helper also aborts RUNNING when BLE goes totally quiet
        val quiet = StopwatchEngine(testConfig(kmHPerUnit = 0.5))
        drive(quiet, 0.5, ramp(1.0, 20.0), 0L, 2_500L, 50L)
        assertEquals(StopwatchPhase.RUNNING, quiet.onWallSilenceElapsed(StopwatchEngine.SILENCE_MS).phase)
        val wallAborted = quiet.onWallSilenceElapsed(StopwatchEngine.SILENCE_MS + 1L)
        assertEquals(StopwatchPhase.DONE, wallAborted.phase)
        assertTrue(wallAborted.run!!.aborted)
    }

    @Test
    fun boardAtMsRebootWrapResetsActiveStateCleanlyWithoutNegativeDurations() {
        val engine = StopwatchEngine(testConfig(kmHPerUnit = 0.5))
        drive(engine, 0.5, ramp(1.0, 20.0), 0L, 2_500L, 50L)
        assertEquals(StopwatchPhase.RUNNING, engine.snapshot().phase)

        // ESP32 reboots and boardAtMs wraps back to 100 ms
        val afterReboot = engine.onSample(0.0, 100L)
        assertEquals(StopwatchPhase.IDLE, afterReboot.phase)
        assertNull(afterReboot.liveElapsedSec)
        assertNull(afterReboot.run)

        // Can re-arm cleanly in the new boardAtMs epoch
        assertEquals(StopwatchPhase.ARMED, engine.onSample(0.0, 1_100L).phase)
    }

    @Test
    fun resetClearsAbortedOrRunningAttemptWhileRetainingBestAndRearmingCleanly() {
        val engine = StopwatchEngine(testConfig(kmHPerUnit = 0.5))

        // Finish a valid run first
        val done = drive(engine, 0.5, ramp(1.0, 20.0), 0L, 7_000L, 50L)
        assertEquals(StopwatchPhase.DONE, done.phase)
        val best = done.bestPrimaryMarkSec!!

        // Start a second run and abort it
        drive(engine, 0.5, ramp(11.0, 20.0), 10_000L, 13_000L, 50L)
        val aborted = engine.onSample(0.0, 13_050L)
        assertTrue(aborted.run!!.aborted)

        // Manual reset drops the aborted run, restores finished run & bestPrimaryMarkSec, returns to IDLE
        val reset = engine.reset()
        assertEquals(StopwatchPhase.IDLE, reset.phase)
        assertNotNull(reset.run)
        assertFalse(reset.run!!.aborted)
        assertEquals(best, reset.bestPrimaryMarkSec!!, 1e-9)

        // Fresh 1_000 ms standstill arms cleanly
        assertEquals(StopwatchPhase.IDLE, engine.onSample(0.0, 14_000L).phase)
        assertEquals(StopwatchPhase.ARMED, engine.onSample(0.0, 15_000L).phase)
    }
}
