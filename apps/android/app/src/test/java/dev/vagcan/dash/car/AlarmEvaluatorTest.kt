package dev.vagcan.dash.car

import dev.vagcan.dash.ble.ReadingKey
import dev.vagcan.dash.core.DashSeedBoundAlarmData
import dev.vagcan.dash.core.DashSeedChannelData
import dev.vagcan.dash.core.DashSeedData
import dev.vagcan.dash.core.DashSeedDriftAlarmData
import dev.vagcan.dash.data.ChannelSlot
import dev.vagcan.dash.data.DashboardConfig
import dev.vagcan.dash.data.DashboardPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmEvaluatorTest {
    private val keyA = ReadingKey(requestId = 0x7E0, did = 0x1001, bitOffset = 0)
    private val keyB = ReadingKey(requestId = 0x7E0, did = 0x1002, bitOffset = 0)
    private val keyC = ReadingKey(requestId = 0x7E1, did = 0x2001, bitOffset = 0)
    private val keySpec = ReadingKey(requestId = 0x7E0, did = 0x1003, bitOffset = 0)

    private val pageChannels: Map<String, Set<ReadingKey>> = mapOf(
        "page-1" to setOf(keyA, keyB),
        "page-2" to setOf(keyC),
        "page-3" to setOf(keyA, keyC),
    )

    private fun formatValues(values: Map<ReadingKey, Double?>): (ReadingKey, Int) -> String = { key, decimals ->
        val value = values[key]
        if (value == null || !value.isFinite()) {
            "--"
        } else {
            "%.${decimals.coerceAtLeast(0)}f".format(java.util.Locale.US, value)
        }
    }

    private fun pollEvaluator(
        evaluator: AlarmEvaluator,
        userPageId: String?,
        values: Map<ReadingKey, Double?>,
        nowMs: Long,
        pages: Map<String, Set<ReadingKey>> = pageChannels,
    ): AlarmEvaluation = evaluator.poll(
        userPageId = userPageId,
        pageChannels = pages,
        valueOf = { values[it] },
        formatValue = formatValues(values),
        nowMs = nowMs,
    )

    @Test
    fun upperAndLowerBoundsRespectHysteresisDeadbandHoldAndRetrip() {
        val rule = AlarmRule.Bounds(
            channelKey = keyA,
            targetPageId = "page-1",
            label = "Temp A",
            unitText = "C",
            decimals = 1,
            max = AlarmBound(at = 110.0, off = 105.0),
            min = AlarmBound(at = 10.0, off = 15.0),
        )
        val evaluator = AlarmEvaluator(listOf(rule))

        // Normal inside range
        val calm = pollEvaluator(evaluator, "page-2", mapOf(keyA to 90.0), 0L)
        assertFalse(calm.hasShowingAlarm)
        assertFalse(calm.takingOverPage)
        assertEquals("page-2", calm.displayedPageId)
        assertNull(calm.leadingAlarm)
        assertTrue(calm.channelHighlights.isEmpty())

        // Cross upper bound -> Firing immediately and takes over page-1
        val tripped = pollEvaluator(evaluator, "page-2", mapOf(keyA to 110.0), 1_000L)
        assertTrue(tripped.hasShowingAlarm)
        assertTrue(tripped.takingOverPage)
        assertEquals("page-1", tripped.displayedPageId)
        assertEquals(AlarmHighlight.Blinking(fromMs = 1_000L), tripped.channelHighlights[keyA])
        assertEquals("110.0", tripped.leadingAlarm?.valueText)
        assertFalse(tripped.leadingAlarm!!.isHolding)
        assertTrue(tripped.leadingAlarm!!.isHighlighted)

        // Inside deadband (105.0 < 107.0 < 110.0) stays Firing, never enters Holding
        val deadband = pollEvaluator(evaluator, "page-2", mapOf(keyA to 107.0), 50_000L)
        assertTrue(deadband.hasShowingAlarm)
        assertEquals(AlarmHighlight.Blinking(fromMs = 1_000L), deadband.channelHighlights[keyA])

        // Reaches off value (105.0) -> enters Holding for HOLD_MS (2_500 ms)
        val holdingStart = pollEvaluator(evaluator, "page-2", mapOf(keyA to 105.0), 60_000L)
        assertTrue(holdingStart.hasShowingAlarm)
        assertEquals("page-1", holdingStart.displayedPageId)
        assertEquals(AlarmHighlight.Steady, holdingStart.channelHighlights[keyA])
        assertTrue(holdingStart.leadingAlarm!!.isHolding)
        assertTrue(holdingStart.leadingAlarm!!.isHighlighted)

        // Still holding 1 ms before expiry
        val holdingAlmostDone = pollEvaluator(evaluator, "page-2", mapOf(keyA to 90.0), 60_000L + AlarmEvaluator.HOLD_MS - 1L)
        assertTrue(holdingAlmostDone.hasShowingAlarm)
        assertEquals(AlarmHighlight.Steady, holdingAlmostDone.channelHighlights[keyA])

        // Re-tripping during Holding immediately returns to Firing(nowMs)
        val retripped = pollEvaluator(evaluator, "page-2", mapOf(keyA to 10.0), 60_000L + 1_000L)
        assertTrue(retripped.hasShowingAlarm)
        assertEquals(AlarmHighlight.Blinking(fromMs = 61_000L), retripped.channelHighlights[keyA])
        assertFalse(retripped.leadingAlarm!!.isHolding)

        // Return past lower off value (15.0) -> Holding -> Clear at +2_500 ms -> hands back to user page
        val lowOff = pollEvaluator(evaluator, "page-2", mapOf(keyA to 15.0), 70_000L)
        assertEquals(AlarmHighlight.Steady, lowOff.channelHighlights[keyA])
        val cleared = pollEvaluator(evaluator, "page-2", mapOf(keyA to 20.0), 70_000L + AlarmEvaluator.HOLD_MS)
        assertFalse(cleared.hasShowingAlarm)
        assertFalse(cleared.takingOverPage)
        assertEquals("page-2", cleared.displayedPageId)
        assertNull(cleared.leadingAlarm)
    }

    @Test
    fun blinkPhaseTogglesEvery400MsStartingHighlightedOnTakeover() {
        val rule = AlarmRule.Bounds(
            channelKey = keyA,
            targetPageId = "page-1",
            label = "Boost",
            unitText = "bar",
            max = AlarmBound(at = 2.0, off = 1.8),
        )
        val evaluator = AlarmEvaluator(listOf(rule))
        val takeoverMs = 777L

        val at0 = pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.5), takeoverMs)
        assertTrue(at0.leadingAlarm!!.isHighlighted)

        val at399 = pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.5), takeoverMs + AlarmEvaluator.BLINK_MS - 1L)
        assertTrue(at399.leadingAlarm!!.isHighlighted)

        val at400 = pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.5), takeoverMs + AlarmEvaluator.BLINK_MS)
        assertFalse(at400.leadingAlarm!!.isHighlighted)

        val at799 = pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.5), takeoverMs + AlarmEvaluator.BLINK_MS * 2L - 1L)
        assertFalse(at799.leadingAlarm!!.isHighlighted)

        val at800 = pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.5), takeoverMs + AlarmEvaluator.BLINK_MS * 2L)
        assertTrue(at800.leadingAlarm!!.isHighlighted)

        // Missing reading while Firing keeps blinking without ending episode
        val silent = pollEvaluator(evaluator, "page-2", emptyMap(), takeoverMs + AlarmEvaluator.BLINK_MS * 2L + 50L)
        assertTrue(silent.hasShowingAlarm)
        assertEquals(AlarmHighlight.Blinking(fromMs = takeoverMs), silent.channelHighlights[keyA])
        assertEquals("--", silent.leadingAlarm?.valueText)
    }

    @Test
    fun driftRuleRequiresContinuousHoldAndResetsOnTransientNullOrLowSetpoint() {
        val rule = AlarmRule.Drift(
            channelKey = keyA,
            specifiedKey = keySpec,
            targetPageId = "page-1",
            label = "Boost Drift",
            unitText = "bar",
            percent = 10.0,
            offPercent = 6.0,
            holdMs = 1_000L,
            minSetpoint = 0.5,
        )
        val evaluator = AlarmEvaluator(listOf(rule))

        // 10% drift starts Rising at t=0
        assertFalse(pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.2, keySpec to 2.0), 0L).hasShowingAlarm)
        assertFalse(pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.2, keySpec to 2.0), 999L).hasShowingAlarm)

        // Brief transient return resets Rising timer
        assertFalse(pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.0, keySpec to 2.0), 1_000L).hasShowingAlarm)

        // Restart Rising at 1_100, interrupted by null gap at 1_600
        assertFalse(pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.2, keySpec to 2.0), 1_100L).hasShowingAlarm)
        assertFalse(pollEvaluator(evaluator, "page-2", mapOf(keyA to null, keySpec to 2.0), 1_600L).hasShowingAlarm)
        assertFalse(pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.2, keySpec to 2.0), 2_200L).hasShowingAlarm)

        // Interrupted by |specified| < minSetpoint (0.4 < 0.5)
        assertFalse(pollEvaluator(evaluator, "page-2", mapOf(keyA to 0.1, keySpec to 0.4), 2_700L).hasShowingAlarm)
        assertFalse(pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.2, keySpec to 2.0), 3_300L).hasShowingAlarm)

        // Continuous 1_000 ms from 3_300 -> fires at 4_300
        assertFalse(pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.2, keySpec to 2.0), 4_299L).hasShowingAlarm)
        val fired = pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.2, keySpec to 2.0), 4_300L)
        assertTrue(fired.hasShowingAlarm)
        assertEquals("page-1", fired.displayedPageId)
        assertEquals(AlarmHighlight.Blinking(fromMs = 4_300L), fired.channelHighlights[keyA])

        // Drop to 5% (<= offPercent 6%) -> Holding -> re-trip during Holding fires immediately without waiting 1_000 ms
        val holding = pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.1, keySpec to 2.0), 4_500L)
        assertEquals(AlarmHighlight.Steady, holding.channelHighlights[keyA])
        val retrip = pollEvaluator(evaluator, "page-2", mapOf(keyA to 2.3, keySpec to 2.0), 4_600L)
        assertEquals(AlarmHighlight.Blinking(fromMs = 4_600L), retrip.channelHighlights[keyA])
    }

    @Test
    fun dismissSilencesDisplayedPageLetsNextPageTakeOverAndRearmsOnlyPastOff() {
        val rules = listOf(
            AlarmRule.Bounds(
                channelKey = keyA,
                targetPageId = "page-1",
                label = "Channel A",
                unitText = "C",
                max = AlarmBound(at = 100.0, off = 90.0),
            ),
            AlarmRule.Bounds(
                channelKey = keyB,
                targetPageId = "page-1",
                label = "Channel B",
                unitText = "C",
                max = AlarmBound(at = 100.0, off = 90.0),
            ),
            AlarmRule.Bounds(
                channelKey = keyC,
                targetPageId = "page-2",
                label = "Channel C",
                unitText = "bar",
                min = AlarmBound(at = 1.0, off = 1.5),
            ),
        )
        val evaluator = AlarmEvaluator(rules)

        // All three fire simultaneously -> page-1 takes glass in priority order, both keyA & keyB highlighted
        val allOut = mapOf(keyA to 105.0, keyB to 105.0, keyC to 0.5)
        val first = pollEvaluator(evaluator, "page-3", allOut, 0L)
        assertEquals("page-1", first.displayedPageId)
        assertEquals(setOf(keyA, keyB), first.channelHighlights.keys)
        assertEquals(keyA, first.leadingAlarm?.channelKey)

        // Dismiss silences all showing alarms on page-1
        assertTrue(evaluator.dismiss())
        assertFalse(evaluator.dismiss())

        // On next poll at t=500 (an odd blink half from t=0), page-2 takes over with fresh blinkFromMs = 500
        val second = pollEvaluator(evaluator, "page-3", allOut, 500L)
        assertEquals("page-2", second.displayedPageId)
        assertEquals(AlarmHighlight.Blinking(fromMs = 500L), second.channelHighlights[keyC])
        assertTrue(second.leadingAlarm!!.isHighlighted)

        // Dismiss page-2 -> hands back to user page-3 while values stay out
        assertTrue(evaluator.dismiss())
        val handedBack = pollEvaluator(evaluator, "page-3", allOut, 600L)
        assertFalse(handedBack.hasShowingAlarm)
        assertEquals("page-3", handedBack.displayedPageId)

        // Value in deadband (95.0 > off 90.0) does NOT re-arm silenced keyA
        val stillSilenced = pollEvaluator(evaluator, "page-3", mapOf(keyA to 95.0, keyB to 105.0, keyC to 0.5), 700L)
        assertFalse(stillSilenced.hasShowingAlarm)
        val stillSilencedRetrip = pollEvaluator(evaluator, "page-3", mapOf(keyA to 110.0, keyB to 105.0, keyC to 0.5), 800L)
        assertFalse(stillSilencedRetrip.hasShowingAlarm)

        // Dropping to off value (90.0) re-arms keyA; next crossing fires again
        assertFalse(pollEvaluator(evaluator, "page-3", mapOf(keyA to 90.0, keyB to 105.0, keyC to 0.5), 900L).hasShowingAlarm)
        val rearmedFire = pollEvaluator(evaluator, "page-3", mapOf(keyA to 101.0, keyB to 105.0, keyC to 0.5), 1_000L)
        assertTrue(rearmedFire.hasShowingAlarm)
        assertEquals("page-1", rearmedFire.displayedPageId)
        assertEquals(setOf(keyA), rearmedFire.channelHighlights.keys)
    }

    @Test
    fun sameChannelBoundsAndDriftPrefersBlinkingOverSteady() {
        val rules = listOf(
            AlarmRule.Bounds(
                channelKey = keyA,
                targetPageId = "page-1",
                label = "Boost",
                unitText = "bar",
                max = AlarmBound(at = 10.0, off = 8.0),
            ),
            AlarmRule.Drift(
                channelKey = keyA,
                specifiedKey = keySpec,
                targetPageId = "page-1",
                label = "Boost",
                unitText = "bar",
                percent = 10.0,
                offPercent = 5.0,
                holdMs = 0L,
                minSetpoint = 0.5,
            ),
        )
        val evaluator = AlarmEvaluator(rules)

        // First bounds fires alone
        val t0 = pollEvaluator(evaluator, "page-2", mapOf(keyA to 11.0, keySpec to 11.0), 0L)
        assertEquals(AlarmHighlight.Blinking(fromMs = 0L), t0.channelHighlights[keyA])

        // Next bounds goes to Holding (Steady) while drift fires (Blinking) -> Blinking beats Steady
        val t100 = pollEvaluator(evaluator, "page-2", mapOf(keyA to 6.0, keySpec to 4.0), 100L)
        assertEquals(AlarmHighlight.Blinking(fromMs = 100L), t100.channelHighlights[keyA])
        assertFalse(t100.leadingAlarm!!.isHolding)
    }

    @Test
    fun nonFiniteInputsAndZeroSetpointNeverThrowOrTrip() {
        val rules = listOf(
            AlarmRule.Bounds(
                channelKey = keyA,
                targetPageId = "page-1",
                label = "Temp",
                unitText = "C",
                max = AlarmBound(at = 100.0, off = 90.0),
                min = AlarmBound(at = 0.0, off = 5.0),
            ),
            AlarmRule.Drift(
                channelKey = keyB,
                specifiedKey = keySpec,
                targetPageId = "page-1",
                label = "Pressure",
                unitText = "bar",
                percent = 10.0,
                offPercent = 5.0,
                holdMs = 0L,
                minSetpoint = 0.0,
            ),
        )
        val evaluator = AlarmEvaluator(rules)

        val badValues = listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
        var now = 0L
        for (bad in badValues) {
            val eval = pollEvaluator(evaluator, "page-2", mapOf(keyA to bad, keyB to bad, keySpec to 2.0), now)
            assertFalse(eval.hasShowingAlarm)
            now += 100L
        }
        // Zero setpoint short-circuits safely even with minSetpoint = 0.0
        val zeroSpec = pollEvaluator(evaluator, "page-2", mapOf(keyA to 50.0, keyB to 5.0, keySpec to 0.0), now)
        assertFalse(zeroSpec.hasShowingAlarm)
    }

    @Test
    fun alarmRuleBuilderCombinesSeedBoundsDriftAndExtraUserSlotBoundsWithoutDuplicates() {
        val seed = DashSeedData(
            channels = listOf(
                DashSeedChannelData(0x7E0, 0x7E8, 0x1001, 0, 16, 1, "C", "Oil", true, 5.0),
                DashSeedChannelData(0x7E0, 0x7E8, 0x1002, 0, 16, 2, "bar", "Boost", true, 10.0),
                DashSeedChannelData(0x7E0, 0x7E8, 0x1003, 0, 16, 2, "bar", "Boost Spec", true, 10.0),
            ),
            pages = emptyList(),
            boundAlarms = listOf(
                DashSeedBoundAlarmData(
                    channelIndex = 0,
                    pageIndex = 0,
                    maxAt = 120.0,
                    maxOff = 115.0,
                    minAt = null,
                    minOff = null,
                ),
            ),
            stripVoltsChannel = null,
            stopwatchSpeedChannel = null,
            driftAlarms = listOf(
                DashSeedDriftAlarmData(
                    channelIndex = 1,
                    specifiedChannelIndex = 2,
                    pageIndex = 0,
                    percent = 15.0,
                    offPercent = 8.0,
                    holdMs = 1_500L,
                    minSetpoint = 1.0,
                ),
            ),
        )
        val config = DashboardConfig(
            vin = "SYNTHVIN000000001",
            activePageId = "page-1",
            pages = listOf(
                DashboardPage(
                    id = "page-1",
                    title = "Main",
                    slots = listOf(
                        // Duplicate of seed bound on same (channelKey, page-1) -> should NOT be duplicated
                        ChannelSlot(
                            id = "s1",
                            requestId = 0x7E0,
                            responseId = 0x7E8,
                            did = 0x1001,
                            bitOffset = 0,
                            bitLength = 16,
                            label = "Oil",
                            unitText = "C",
                            alarmMaxAt = 120.0,
                            alarmMaxOff = 115.0,
                        ),
                        // Extra user bound with no explicit off -> off defaults to at
                        ChannelSlot(
                            id = "s2",
                            requestId = 0x7E1,
                            responseId = 0x7E9,
                            did = 0x2001,
                            bitOffset = 0,
                            bitLength = 16,
                            label = "Clutch",
                            unitText = "C",
                            alarmMaxAt = 150.0,
                            alarmMaxOff = null,
                        ),
                    ),
                ),
            ),
        )

        val rules = AlarmRuleBuilder.build(seed, config)
        assertEquals(3, rules.size)

        val seedBound = rules[0] as AlarmRule.Bounds
        assertEquals(keyA, seedBound.channelKey)
        assertEquals("page-1", seedBound.targetPageId)
        assertEquals(AlarmBound(120.0, 115.0), seedBound.max)

        val seedDrift = rules[1] as AlarmRule.Drift
        assertEquals(keyB, seedDrift.channelKey)
        assertEquals(keySpec, seedDrift.specifiedKey)
        assertEquals(1_500L, seedDrift.holdMs)

        val extraSlotBound = rules[2] as AlarmRule.Bounds
        assertEquals(keyC, extraSlotBound.channelKey)
        assertEquals(AlarmBound(150.0, 150.0), extraSlotBound.max)
    }

    @Test
    fun glassLostRestartsBlinkPhaseOnNextPoll() {
        val rule = AlarmRule.Bounds(
            channelKey = keyA,
            targetPageId = "page-1",
            label = "Temp",
            unitText = "C",
            max = AlarmBound(at = 100.0, off = 90.0),
        )
        val evaluator = AlarmEvaluator(listOf(rule))

        val first = pollEvaluator(evaluator, "page-2", mapOf(keyA to 105.0), 0L)
        assertNotNull(first.leadingAlarm)
        assertEquals(AlarmHighlight.Blinking(fromMs = 0L), first.channelHighlights[keyA])

        evaluator.glassLost()
        // Poll at t=500 (odd half of old 0ms blink) restarts blinkFromMs at 500 -> highlighted
        val after = pollEvaluator(evaluator, "page-2", mapOf(keyA to 105.0), 500L)
        assertEquals(AlarmHighlight.Blinking(fromMs = 500L), after.channelHighlights[keyA])
        assertTrue(after.leadingAlarm!!.isHighlighted)
    }

    @Test
    fun channelShownOnAnotherAlarmsPageIsHighlightedAndSilencedWithThatPage() {
        // keyC raises page-3 (which shows both keyC and keyA); keyA raises page-1.
        val rules = listOf(
            AlarmRule.Bounds(
                channelKey = keyC,
                targetPageId = "page-3",
                label = "Oil",
                unitText = "C",
                max = AlarmBound(at = 10.0, off = 8.0),
            ),
            AlarmRule.Bounds(
                channelKey = keyA,
                targetPageId = "page-1",
                label = "Coolant",
                unitText = "C",
                max = AlarmBound(at = 10.0, off = 8.0),
            ),
        )
        val evaluator = AlarmEvaluator(rules)
        val bothOut = mapOf(keyA to 12.0, keyC to 12.0)

        val up = pollEvaluator(evaluator, "page-2", bothOut, 0L)
        assertEquals("page-3", up.displayedPageId)
        assertEquals(setOf(keyC, keyA), up.channelHighlights.keys)

        // Single dismiss silences both since keyA is visible on page-3
        assertTrue(evaluator.dismiss())
        val after = pollEvaluator(evaluator, "page-2", bothOut, 100L)
        assertFalse(after.hasShowingAlarm)
        assertEquals("page-2", after.displayedPageId)
    }
}
