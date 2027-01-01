package dev.vagcan.dash.ble

import dev.vagcan.dash.core.SubscriptionPriorityData
import dev.vagcan.dash.data.ChannelSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionDiffEngineTest {
    private fun slot(
        id: String,
        requestId: Int = 0x7E0,
        responseId: Int = 0x7E8,
        did: Int,
        bitOffset: Int = 0,
        cadenceHz: Int = 5,
    ): ChannelSlot = ChannelSlot(
        id = id,
        requestId = requestId,
        responseId = responseId,
        did = did,
        bitOffset = bitOffset,
        bitLength = 16,
        label = id,
        unitText = "",
        cadenceHz = cadenceHz,
    )

    @Test
    fun pageSwitchEmitsMinimalUnsubscribeAndSubscribeKeepingUnchangedKeysIntact() {
        val engine = SubscriptionDiffEngine()

        // Page A: DID 0x1001 and 0x1002
        val diffA = engine.diff(
            listOf(
                slot("s1", did = 0x1001, cadenceHz = 5),
                slot("s2", did = 0x1002, cadenceHz = 1),
            ),
        )
        assertTrue(diffA.toUnsubscribe.isEmpty())
        assertEquals(2, diffA.toSubscribe.size)

        val sub1001 = diffA.toSubscribe.first { it.key.did == 0x1001 }
        val sub1002 = diffA.toSubscribe.first { it.key.did == 0x1002 }
        assertEquals(200, sub1001.periodMs)
        assertEquals(1000, sub1002.periodMs)
        assertEquals(DidKey(0x7E0, 0x7E8, 0x1001), engine.lookupBySubId(sub1001.subId))

        // Switch to Page B: keep 0x1001 at 5 Hz, drop 0x1002, add 0x1003 at 20 Hz
        val diffB = engine.diff(
            listOf(
                slot("s1", did = 0x1001, cadenceHz = 5),
                slot("s3", did = 0x1003, cadenceHz = 20),
            ),
        )
        assertEquals(listOf(sub1002.subId), diffB.toUnsubscribe)
        assertEquals(1, diffB.toSubscribe.size)
        val sub1003 = diffB.toSubscribe.single()
        assertEquals(DidKey(0x7E0, 0x7E8, 0x1003), sub1003.key)
        assertEquals(50, sub1003.periodMs)

        // 0x1001 kept its original subId; 0x1002 removed from reverse lookup
        assertEquals(DidKey(0x7E0, 0x7E8, 0x1001), engine.lookupBySubId(sub1001.subId))
        assertNull(engine.lookupBySubId(sub1002.subId))
        assertEquals(DidKey(0x7E0, 0x7E8, 0x1003), engine.lookupBySubId(sub1003.subId))

        // Switching to the exact same page emits an empty diff
        assertTrue(
            engine.diff(
                listOf(
                    slot("s1", did = 0x1001, cadenceHz = 5),
                    slot("s3", did = 0x1003, cadenceHz = 20),
                ),
            ).isEmpty,
        )
    }

    @Test
    fun deduplicatesMultiSlotDidsToFastestCadenceAndUpdatesChangedCadence() {
        val engine = SubscriptionDiffEngine()

        val initial = engine.diff(
            listOf(
                slot("slow-field", did = 0x1001, bitOffset = 0, cadenceHz = 1),
                slot("fast-field", did = 0x1001, bitOffset = 16, cadenceHz = 5),
            ),
        )
        assertEquals(1, initial.toSubscribe.size)
        val firstSub = initial.toSubscribe.single()
        assertEquals(200, firstSub.periodMs)

        // Upgrading one slot on the same DID to 20 Hz replaces the subscription cleanly
        val upgraded = engine.diff(
            listOf(
                slot("slow-field", did = 0x1001, bitOffset = 0, cadenceHz = 1),
                slot("fast-field", did = 0x1001, bitOffset = 16, cadenceHz = 20),
            ),
        )
        assertEquals(listOf(firstSub.subId), upgraded.toUnsubscribe)
        assertEquals(1, upgraded.toSubscribe.size)
        val nextSub = upgraded.toSubscribe.single()
        assertEquals(50, nextSub.periodMs)
        assertNotEquals(firstSub.subId, nextSub.subId)
        assertNull(engine.lookupBySubId(firstSub.subId))
        assertEquals(DidKey(0x7E0, 0x7E8, 0x1001), engine.lookupBySubId(nextSub.subId))
    }

    @Test
    fun capsAtMaxSubscriptionsFloorsMinPeriodMsAndClearsAllActiveSubIds() {
        val engine = SubscriptionDiffEngine(
            maxSubscriptions = SubscriptionDiffEngine.DEFAULT_MAX_SUBSCRIPTIONS,
            minPeriodMs = SubscriptionDiffEngine.DEFAULT_MIN_PERIOD_MS,
        )

        val fortySlots = (0 until 40).map { idx ->
            slot(
                id = "slot-$idx",
                did = 0x2000 + idx,
                // Excessive 500 Hz must be floored to minPeriodMs = 20 ms
                cadenceHz = if (idx == 0) 500 else 5,
            )
        }

        val diff = engine.diff(fortySlots)
        assertEquals(32, diff.toSubscribe.size)
        assertEquals(32, engine.activeSubscriptions().size)
        assertEquals(20, diff.toSubscribe.first { it.key.did == 0x2000 }.periodMs)
        assertTrue(diff.toSubscribe.all { it.periodMs >= 20 })
        assertEquals(32, diff.toSubscribe.map { it.subId }.toSet().size)

        val cleared = engine.clear()
        assertEquals(32, cleared.size)
        assertTrue(engine.activeSubscriptions().isEmpty())
        assertTrue(cleared.all { engine.lookupBySubId(it) == null })
        assertTrue(engine.clear().isEmpty())
    }

    @Test
    fun diffDesiredReplacesSameDidOnPriorityTransitionsAndSkipsUnchanged() {
        val engine = SubscriptionDiffEngine()
        val speedKey = DidKey(0x7E0, 0x7E8, 0x1001)

        // Start at NORMAL 200 ms
        val d1 = engine.diffDesired(
            listOf(DesiredSubscription(speedKey, periodMs = 200, priority = SubscriptionPriorityData.NORMAL)),
        )
        assertTrue(d1.toUnsubscribe.isEmpty())
        val subNormal200 = d1.toSubscribe.single()
        assertEquals(200, subNormal200.periodMs)
        assertEquals(SubscriptionPriorityData.NORMAL, subNormal200.priority)

        // Promote to TIMING 50 ms -> unsubscribes old subId and allocates fresh subId
        val d2 = engine.diffDesired(
            listOf(DesiredSubscription(speedKey, periodMs = 50, priority = SubscriptionPriorityData.TIMING)),
        )
        assertEquals(listOf(subNormal200.subId), d2.toUnsubscribe)
        val subTiming50 = d2.toSubscribe.single()
        assertNotEquals(subNormal200.subId, subTiming50.subId)
        assertEquals(50, subTiming50.periodMs)
        assertEquals(SubscriptionPriorityData.TIMING, subTiming50.priority)

        // Identical (periodMs, priority) produces an empty diff
        assertTrue(
            engine.diffDesired(
                listOf(DesiredSubscription(speedKey, periodMs = 50, priority = SubscriptionPriorityData.TIMING)),
            ).isEmpty,
        )

        // Same periodMs (50 ms) but downgraded priority TIMING -> NORMAL MUST unsubscribe + resubscribe
        val d3 = engine.diffDesired(
            listOf(DesiredSubscription(speedKey, periodMs = 50, priority = SubscriptionPriorityData.NORMAL)),
        )
        assertEquals(listOf(subTiming50.subId), d3.toUnsubscribe)
        val subNormal50 = d3.toSubscribe.single()
        assertNotEquals(subTiming50.subId, subNormal50.subId)
        assertEquals(50, subNormal50.periodMs)
        assertEquals(SubscriptionPriorityData.NORMAL, subNormal50.priority)
        assertNull(engine.lookupBySubId(subTiming50.subId))
        assertEquals(speedKey, engine.lookupBySubId(subNormal50.subId))
    }

    @Test
    fun switchingBetweenTelemetryPageAndStopwatchTimingUnsubscribesAndRestoresCleanly() {
        val engine = SubscriptionDiffEngine()
        val speedKey = DidKey(0x7E0, 0x7E8, 0x1001)
        val oilKey = DidKey(0x7E0, 0x7E8, 0x1002)
        val voltsKey = DidKey(0x7E1, 0x7E9, 0x2001)

        val telemetryPage = listOf(
            DesiredSubscription(speedKey, periodMs = 200, priority = SubscriptionPriorityData.NORMAL),
            DesiredSubscription(oilKey, periodMs = 1000, priority = SubscriptionPriorityData.NORMAL),
            DesiredSubscription(voltsKey, periodMs = 1000, priority = SubscriptionPriorityData.NORMAL),
        )

        val initial = engine.diffDesired(telemetryPage)
        assertEquals(3, initial.toSubscribe.size)
        val initialSubIds = initial.toSubscribe.map { it.subId }.toSet()

        // Enter Stopwatch mode: only speedKey at TIMING 50 ms
        val enterStopwatch = engine.diffDesired(
            listOf(DesiredSubscription(speedKey, periodMs = 50, priority = SubscriptionPriorityData.TIMING)),
        )
        assertEquals(initialSubIds, enterStopwatch.toUnsubscribe.toSet())
        assertEquals(1, enterStopwatch.toSubscribe.size)
        val stopwatchSub = enterStopwatch.toSubscribe.single()
        assertEquals(speedKey, stopwatchSub.key)
        assertEquals(50, stopwatchSub.periodMs)
        assertEquals(SubscriptionPriorityData.TIMING, stopwatchSub.priority)
        assertEquals(1, engine.activeSubscriptions().size)

        // Exit Stopwatch mode: restore multi-DID telemetry page at NORMAL
        val exitStopwatch = engine.diffDesired(telemetryPage)
        assertEquals(listOf(stopwatchSub.subId), exitStopwatch.toUnsubscribe)
        assertEquals(3, exitStopwatch.toSubscribe.size)
        assertTrue(exitStopwatch.toSubscribe.all { it.priority == SubscriptionPriorityData.NORMAL })
        assertEquals(3, engine.activeSubscriptions().size)
    }

    @Test
    fun enforcesMaxTimingSubscriptionsByDowngradingExcessTimingKeysToNormal() {
        val engine = SubscriptionDiffEngine(maxTimingSubscriptions = 1)
        val key1 = DidKey(0x7E0, 0x7E8, 0x1001)
        val key2 = DidKey(0x7E0, 0x7E8, 0x1002)
        val key3 = DidKey(0x7E1, 0x7E9, 0x2001)

        val diff = engine.diffDesired(
            listOf(
                DesiredSubscription(key1, periodMs = 50, priority = SubscriptionPriorityData.TIMING),
                DesiredSubscription(key2, periodMs = 50, priority = SubscriptionPriorityData.TIMING),
                DesiredSubscription(key3, periodMs = 100, priority = SubscriptionPriorityData.TIMING),
            ),
        )
        assertEquals(3, diff.toSubscribe.size)
        assertEquals(SubscriptionPriorityData.TIMING, diff.toSubscribe[0].priority)
        assertEquals(SubscriptionPriorityData.NORMAL, diff.toSubscribe[1].priority)
        assertEquals(SubscriptionPriorityData.NORMAL, diff.toSubscribe[2].priority)
    }

    @Test
    fun duplicateKeysMergeToFastestPeriodAndPromoteToTiming() {
        val engine = SubscriptionDiffEngine(maxTimingSubscriptions = 1)
        val key = DidKey(0x7E0, 0x7E8, 0x1001)

        // NORMAL 200 ms followed by TIMING 50 ms collapses to TIMING 50 ms
        val diff = engine.diffDesired(
            listOf(
                DesiredSubscription(key, periodMs = 200, priority = SubscriptionPriorityData.NORMAL),
                DesiredSubscription(key, periodMs = 50, priority = SubscriptionPriorityData.TIMING),
            ),
        )
        assertEquals(1, diff.toSubscribe.size)
        val sub = diff.toSubscribe.single()
        assertEquals(50, sub.periodMs)
        assertEquals(SubscriptionPriorityData.TIMING, sub.priority)

        // Reverse order (TIMING 200 ms followed by NORMAL 50 ms) also yields TIMING 50 ms (no diff!)
        val same = engine.diffDesired(
            listOf(
                DesiredSubscription(key, periodMs = 200, priority = SubscriptionPriorityData.TIMING),
                DesiredSubscription(key, periodMs = 50, priority = SubscriptionPriorityData.NORMAL),
            ),
        )
        assertTrue(same.isEmpty)
    }

    @Test
    fun restoreActiveRollsBackFailedSubscriptionBatchAndRetriesCleanly() {
        val engine = SubscriptionDiffEngine()
        val key1 = DidKey(0x7E0, 0x7E8, 0xF405)
        val key2 = DidKey(0x7E0, 0x7E8, 0x202F)

        val initial = engine.diffDesired(listOf(DesiredSubscription(key1, periodMs = 200)))
        assertEquals(1, initial.toSubscribe.size)
        val sub1Id = initial.toSubscribe.single().subId

        // Snapshot before switching to key2, then roll back after simulated GATT write failure
        val snapshot = engine.activeSubscriptions()
        val failedSwitch = engine.diffDesired(listOf(DesiredSubscription(key2, periodMs = 200)))
        assertEquals(listOf(sub1Id), failedSwitch.toUnsubscribe)
        assertEquals(1, failedSwitch.toSubscribe.size)

        engine.restoreActive(snapshot)
        assertEquals(key1, engine.lookupBySubId(sub1Id))
        assertEquals(1, engine.activeSubscriptions().size)

        // Next apply retries the exact unsub + sub diff instead of getting stuck empty
        val retry = engine.diffDesired(listOf(DesiredSubscription(key2, periodMs = 200)))
        assertEquals(listOf(sub1Id), retry.toUnsubscribe)
        assertEquals(1, retry.toSubscribe.size)
        assertEquals(key2, retry.toSubscribe.single().key)

        // Individual rejected subscription can be removed without affecting others
        engine.removeByKey(key2)
        assertTrue(engine.activeSubscriptions().isEmpty())
    }

    @Test
    fun bleRequestSeqWrapsStrictlyInsideU8Range1To255() {
        val first300 = (1..300).map { BleTelemetryService.nextRequestSeqU8(it) }
        assertTrue(first300.all { it in 1..255 })
        assertEquals(1, first300[0])
        assertEquals(2, first300[1])
        assertEquals(255, first300[254])
        assertEquals(1, first300[255])
        assertEquals(45, first300[299])
    }
}
