package dev.vagcan.dash.ble

import dev.vagcan.dash.core.SubscriptionPriorityData
import dev.vagcan.dash.data.ChannelSlot

/**
 * Unique board-side subscription key for a single UDS `0x22` identifier on one ECU.
 * Multiple [ChannelSlot]s at different `bitOffset`s share one [DidKey].
 */
data class DidKey(
    val requestId: Int,
    val responseId: Int,
    val did: Int,
)

/**
 * Currently active board-side subscription tracked by [SubscriptionDiffEngine].
 */
data class ActiveSub(
    val subId: Int,
    val periodMs: Int,
    val priority: SubscriptionPriorityData = SubscriptionPriorityData.NORMAL,
)

/**
 * Specification for a new `link::Message::Subscribe` frame emitted by [SubscriptionDiffEngine.diff].
 */
data class SubSpec(
    val subId: Int,
    val key: DidKey,
    val periodMs: Int,
    val priority: SubscriptionPriorityData = SubscriptionPriorityData.NORMAL,
)

/**
 * Minimal wire diff to transition the board from the previously subscribed page to a new page.
 * Callers MUST send [toUnsubscribe] before [toSubscribe] so live subscriptions never exceed
 * `maxSubscriptions`.
 */
data class SubscriptionDiff(
    val toUnsubscribe: List<Int>,
    val toSubscribe: List<SubSpec>,
) {
    val isEmpty: Boolean get() = toUnsubscribe.isEmpty() && toSubscribe.isEmpty()
}

/**
 * Desired board-side subscription input consumed by [SubscriptionDiffEngine.diffDesired].
 */
data class DesiredSubscription(
    val key: DidKey,
    val periodMs: Int,
    val priority: SubscriptionPriorityData = SubscriptionPriorityData.NORMAL,
)

/**
 * Pure-Kotlin subscription diff engine enforcing `vag_uds_client::guard` radio caps
 * (`maxSubscriptions = 32`, `minPeriodMs = 20`, `maxTimingSubscriptions = 1`) and deduplicating
 * multi-field DIDs to the fastest requested cadence and highest requested priority.
 */
class SubscriptionDiffEngine(
    val maxSubscriptions: Int = DEFAULT_MAX_SUBSCRIPTIONS,
    val minPeriodMs: Int = DEFAULT_MIN_PERIOD_MS,
    val maxTimingSubscriptions: Int = DEFAULT_MAX_TIMING_SUBSCRIPTIONS,
) {
    init {
        require(maxSubscriptions in 1..MAX_SUB_ID) {
            "maxSubscriptions must be in 1..$MAX_SUB_ID, got $maxSubscriptions"
        }
        require(minPeriodMs > 0) {
            "minPeriodMs must be positive, got $minPeriodMs"
        }
        require(maxTimingSubscriptions >= 0) {
            "maxTimingSubscriptions must be non-negative, got $maxTimingSubscriptions"
        }
    }

    private data class DesiredTarget(
        val periodMs: Int,
        val priority: SubscriptionPriorityData,
    )

    private val activeByKey = LinkedHashMap<DidKey, ActiveSub>()
    private val keyBySubId = HashMap<Int, DidKey>()
    private var nextSubId = 1

    fun diff(desiredSlots: List<ChannelSlot>): SubscriptionDiff = diffDesired(
        desiredSlots.map { slot ->
            DesiredSubscription(
                key = DidKey(
                    requestId = slot.requestId,
                    responseId = slot.responseId,
                    did = slot.did,
                ),
                periodMs = periodMsForCadence(slot.cadenceHz),
                priority = SubscriptionPriorityData.NORMAL,
            )
        },
    )

    fun diffDesired(desired: List<DesiredSubscription>): SubscriptionDiff {
        val desiredByKey = LinkedHashMap<DidKey, DesiredTarget>()
        var timingCount = 0

        for (req in desired) {
            val periodMs = req.periodMs.coerceAtLeast(minPeriodMs)
            val existing = desiredByKey[req.key]
            if (existing != null) {
                val nextPeriodMs = minOf(existing.periodMs, periodMs)
                val nextPriority = if (
                    existing.priority == SubscriptionPriorityData.NORMAL &&
                    req.priority == SubscriptionPriorityData.TIMING &&
                    timingCount < maxTimingSubscriptions
                ) {
                    timingCount += 1
                    SubscriptionPriorityData.TIMING
                } else {
                    existing.priority
                }
                desiredByKey[req.key] = DesiredTarget(
                    periodMs = nextPeriodMs,
                    priority = nextPriority,
                )
            } else if (desiredByKey.size < maxSubscriptions) {
                val effectivePriority = if (
                    req.priority == SubscriptionPriorityData.TIMING &&
                    timingCount < maxTimingSubscriptions
                ) {
                    timingCount += 1
                    SubscriptionPriorityData.TIMING
                } else {
                    SubscriptionPriorityData.NORMAL
                }
                desiredByKey[req.key] = DesiredTarget(
                    periodMs = periodMs,
                    priority = effectivePriority,
                )
            }
        }

        val toUnsubscribe = ArrayList<Int>()
        val toSubscribe = ArrayList<SubSpec>()

        // 1. Remove keys no longer needed.
        val removedKeys = activeByKey.keys.filter { it !in desiredByKey }
        for (key in removedKeys) {
            val active = activeByKey.remove(key) ?: continue
            keyBySubId.remove(active.subId)
            toUnsubscribe.add(active.subId)
        }

        // 2. Add new keys and replace keys whose cadence or priority changed.
        for ((key, target) in desiredByKey) {
            val existing = activeByKey[key]
            if (existing != null && existing.periodMs == target.periodMs && existing.priority == target.priority) {
                continue
            }
            if (existing != null) {
                activeByKey.remove(key)
                keyBySubId.remove(existing.subId)
                toUnsubscribe.add(existing.subId)
            }
            val subId = allocateSubId()
            val sub = ActiveSub(
                subId = subId,
                periodMs = target.periodMs,
                priority = target.priority,
            )
            activeByKey[key] = sub
            keyBySubId[subId] = key
            toSubscribe.add(
                SubSpec(
                    subId = subId,
                    key = key,
                    periodMs = target.periodMs,
                    priority = target.priority,
                ),
            )
        }

        return SubscriptionDiff(
            toUnsubscribe = toUnsubscribe,
            toSubscribe = toSubscribe,
        )
    }

    fun lookupBySubId(subId: Int): DidKey? = keyBySubId[subId]

    fun activeSubscriptions(): Map<DidKey, ActiveSub> = activeByKey.toMap()

    fun restoreActive(snapshot: Map<DidKey, ActiveSub>) {
        activeByKey.clear()
        keyBySubId.clear()
        for ((key, sub) in snapshot) {
            activeByKey[key] = sub
            keyBySubId[sub.subId] = key
        }
    }

    fun removeByKey(key: DidKey) {
        val removed = activeByKey.remove(key) ?: return
        keyBySubId.remove(removed.subId)
    }

    fun clear(): List<Int> {
        val activeIds = activeByKey.values.map { it.subId }
        activeByKey.clear()
        keyBySubId.clear()
        return activeIds
    }

    private fun periodMsForCadence(cadenceHz: Int): Int {
        val effectiveHz = cadenceHz.coerceAtLeast(1)
        return (1000 / effectiveHz).coerceAtLeast(minPeriodMs)
    }

    private fun allocateSubId(): Int {
        repeat(MAX_SUB_ID) {
            val candidate = nextSubId
            nextSubId = if (candidate >= MAX_SUB_ID) 1 else candidate + 1
            if (candidate !in keyBySubId) {
                return candidate
            }
        }
        error("Exhausted all $MAX_SUB_ID subscription identifiers")
    }

    companion object {
        const val DEFAULT_MAX_SUBSCRIPTIONS = 32
        const val DEFAULT_MIN_PERIOD_MS = 20
        const val DEFAULT_MAX_TIMING_SUBSCRIPTIONS = 1
        private const val MAX_SUB_ID = 0xFFFF
    }
}
