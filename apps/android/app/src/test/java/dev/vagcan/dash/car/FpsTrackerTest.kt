package dev.vagcan.dash.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FpsTrackerTest {
    @Test
    fun returnsZeroBeforeTwoSamples() {
        val tracker = FpsTracker()
        assertEquals(0.0, tracker.onFrame(1_000_000_000L), 0.0001)
    }

    @Test
    fun convergesTo60FpsForSteadyIntervals() {
        val tracker = FpsTracker()
        var nowNs = 1_000_000_000L
        var fps = 0.0
        repeat(90) {
            fps = tracker.onFrame(nowNs)
            nowNs += 16_666_667L
        }
        assertEquals(60.0, fps, 0.5)
    }

    @Test
    fun adaptsWhenFrameCadenceChanges() {
        val tracker = FpsTracker()
        var nowNs = 1_000_000_000L
        repeat(70) {
            tracker.onFrame(nowNs)
            nowNs += 16_666_667L
        }
        var fps = 0.0
        repeat(45) {
            fps = tracker.onFrame(nowNs)
            nowNs += 33_333_333L
        }
        assertEquals(30.0, fps, 0.75)
    }

    @Test
    fun ignoresNonIncreasingTimestampsWithoutNanOrInfinity() {
        val tracker = FpsTracker()
        tracker.onFrame(1_000_000_000L)
        val steady = tracker.onFrame(1_016_666_667L)
        val sameTs = tracker.onFrame(1_016_666_667L)
        val backwardsTs = tracker.onFrame(1_000_000_000L)

        assertFalse(sameTs.isNaN())
        assertFalse(sameTs.isInfinite())
        assertFalse(backwardsTs.isNaN())
        assertFalse(backwardsTs.isInfinite())
        assertTrue(steady > 0.0)
        assertEquals(steady, sameTs, 0.0001)
        assertEquals(steady, backwardsTs, 0.0001)
    }

    @Test
    fun resetClearsAccumulatedWindow() {
        val tracker = FpsTracker()
        tracker.onFrame(1_000_000_000L)
        assertTrue(tracker.onFrame(1_016_666_667L) > 0.0)

        tracker.reset()
        assertEquals(0.0, tracker.onFrame(2_000_000_000L), 0.0001)
    }

    @Test
    fun formatsResolutionWithPositiveDpi() {
        assertEquals(
            "1280 × 720 · 160 dpi",
            PocSurfaceRenderer.formatResolutionLabel(1280, 720, 160),
        )
    }

    @Test
    fun formatsResolutionWithoutDpiWhenNonPositive() {
        assertEquals(
            "1280 × 720",
            PocSurfaceRenderer.formatResolutionLabel(1280, 720, 0),
        )
        assertEquals(
            "800 × 480",
            PocSurfaceRenderer.formatResolutionLabel(800, 480, -1),
        )
    }

    @Test
    fun formatsFpsLabelForHardwareAndSoftwareModes() {
        assertEquals("60.0 FPS · HW", PocSurfaceRenderer.formatFpsLabel(60.0, isHardware = true))
        assertEquals("59.5 FPS · SW", PocSurfaceRenderer.formatFpsLabel(59.5, isHardware = false))
    }
}
