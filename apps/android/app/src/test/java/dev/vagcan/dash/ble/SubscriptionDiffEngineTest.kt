package dev.vagcan.dash.ble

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
}
