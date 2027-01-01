package dev.vagcan.dash.car

import dev.vagcan.dash.ble.ReadingKey
import dev.vagcan.dash.core.DashSeedChannelData
import dev.vagcan.dash.core.DashSeedData
import dev.vagcan.dash.data.DashboardConfig
import kotlin.math.abs

/**
 * One hysteresis bound of a channel: trips at [at] and clears past [off].
 *
 * For upper bounds: trips at `v >= at`, goes off at `v <= off`.
 * For lower bounds: trips at `v <= at`, goes off at `v >= off`.
 */
data class AlarmBound(
    val at: Double,
    val off: Double,
)

/**
 * Pure-Kotlin alarm rule mirroring `vag-dash-render/src/alarm.rs`.
 */
sealed interface AlarmRule {
    val channelKey: ReadingKey
    val targetPageId: String
    val label: String
    val unitText: String
    val decimals: Int

    data class Bounds(
        override val channelKey: ReadingKey,
        override val targetPageId: String,
        override val label: String,
        override val unitText: String,
        override val decimals: Int = 1,
        val max: AlarmBound? = null,
        val min: AlarmBound? = null,
    ) : AlarmRule

    data class Drift(
        override val channelKey: ReadingKey,
        val specifiedKey: ReadingKey,
        override val targetPageId: String,
        override val label: String,
        override val unitText: String,
        override val decimals: Int = 1,
        val percent: Double,
        val offPercent: Double,
        val holdMs: Long,
        val minSetpoint: Double,
    ) : AlarmRule
}

/**
 * How an alarmed channel cell should be highlighted on the dashboard surface.
 */
sealed interface AlarmHighlight {
    fun isHighlighted(nowMs: Long): Boolean

    data class Blinking(val fromMs: Long) : AlarmHighlight {
        override fun isHighlighted(nowMs: Long): Boolean =
            ((nowMs - fromMs).coerceAtLeast(0L) / AlarmEvaluator.BLINK_MS) % 2L == 0L
    }

    data object Steady : AlarmHighlight {
        override fun isHighlighted(nowMs: Long): Boolean = true
    }
}

/**
 * Compact top-bar alarm summary for the leading showing rule on the dashboard surface.
 */
data class ActiveAlarmBanner(
    val channelKey: ReadingKey,
    val label: String,
    val valueText: String,
    val unitText: String,
    val targetPageId: String,
    val isHolding: Boolean,
    val isHighlighted: Boolean,
)

/**
 * Snapshot produced by [AlarmEvaluator.poll] for one UI tick.
 */
data class AlarmEvaluation(
    val displayedPageId: String?,
    val takingOverPage: Boolean,
    val leadingAlarm: ActiveAlarmBanner?,
    val channelHighlights: Map<ReadingKey, AlarmHighlight>,
    val hasShowingAlarm: Boolean,
)

/**
 * Compiles ordered [AlarmRule] lists from the profile's [DashSeedData] and user-edited [DashboardConfig].
 */
object AlarmRuleBuilder {
    fun build(
        seed: DashSeedData?,
        config: DashboardConfig?,
    ): List<AlarmRule> {
        val rules = ArrayList<AlarmRule>()
        val coveredBounds = HashSet<Pair<ReadingKey, String>>()

        if (seed != null) {
            for (alarm in seed.boundAlarms) {
                val ch = seed.channels.getOrNull(alarm.channelIndex) ?: continue
                val key = ch.toReadingKey()
                val maxBound = makeBound(alarm.maxAt, alarm.maxOff)
                val minBound = makeBound(alarm.minAt, alarm.minOff)
                if (maxBound == null && minBound == null) continue

                val targetPageId = resolveTargetPageId(
                    pageIndex = alarm.pageIndex,
                    channelKey = key,
                    config = config,
                )
                rules.add(
                    AlarmRule.Bounds(
                        channelKey = key,
                        targetPageId = targetPageId,
                        label = ch.label,
                        unitText = ch.unitText,
                        decimals = ch.decimals,
                        max = maxBound,
                        min = minBound,
                    ),
                )
                coveredBounds.add(key to targetPageId)
            }

            for (alarm in seed.driftAlarms) {
                val actualCh = seed.channels.getOrNull(alarm.channelIndex) ?: continue
                val specCh = seed.channels.getOrNull(alarm.specifiedChannelIndex) ?: continue
                if (!alarm.percent.isFinite() || !alarm.offPercent.isFinite() || !alarm.minSetpoint.isFinite()) {
                    continue
                }
                if (alarm.holdMs < 0L) continue

                val actualKey = actualCh.toReadingKey()
                val specKey = specCh.toReadingKey()
                val targetPageId = resolveTargetPageId(
                    pageIndex = alarm.pageIndex,
                    channelKey = actualKey,
                    config = config,
                )
                rules.add(
                    AlarmRule.Drift(
                        channelKey = actualKey,
                        specifiedKey = specKey,
                        targetPageId = targetPageId,
                        label = actualCh.label,
                        unitText = actualCh.unitText,
                        decimals = actualCh.decimals,
                        percent = alarm.percent,
                        offPercent = alarm.offPercent,
                        holdMs = alarm.holdMs,
                        minSetpoint = alarm.minSetpoint,
                    ),
                )
            }
        }

        if (config != null) {
            for (page in config.pages) {
                for (slot in page.slots) {
                    val maxBound = makeBound(slot.alarmMaxAt, slot.alarmMaxOff)
                    val minBound = makeBound(slot.alarmMinAt, slot.alarmMinOff)
                    if (maxBound == null && minBound == null) continue

                    val key = ReadingKey(
                        requestId = slot.requestId,
                        did = slot.did,
                        bitOffset = slot.bitOffset,
                    )
                    if (!coveredBounds.add(key to page.id)) continue

                    rules.add(
                        AlarmRule.Bounds(
                            channelKey = key,
                            targetPageId = page.id,
                            label = slot.label,
                            unitText = slot.unitText,
                            decimals = slot.decimals,
                            max = maxBound,
                            min = minBound,
                        ),
                    )
                }
            }
        }

        return rules
    }

    private fun makeBound(at: Double?, off: Double?): AlarmBound? {
        val finiteAt = at?.takeIf { it.isFinite() } ?: return null
        val finiteOff = off?.takeIf { it.isFinite() } ?: finiteAt
        return AlarmBound(at = finiteAt, off = finiteOff)
    }

    private fun resolveTargetPageId(
        pageIndex: Int,
        channelKey: ReadingKey,
        config: DashboardConfig?,
    ): String {
        val candidateId = "page-${pageIndex + 1}"
        if (config == null || config.pages.isEmpty()) {
            return candidateId
        }
        if (config.pages.any { it.id == candidateId }) {
            return candidateId
        }
        val containingPage = config.pages.firstOrNull { page ->
            page.slots.any { slot ->
                slot.requestId == channelKey.requestId &&
                    slot.did == channelKey.did &&
                    slot.bitOffset == channelKey.bitOffset
            }
        }
        return containingPage?.id ?: config.pages.first().id
    }

    private fun DashSeedChannelData.toReadingKey(): ReadingKey = ReadingKey(
        requestId = requestId,
        did = did,
        bitOffset = bitOffset,
    )
}

/**
 * Pure-Kotlin hysteresis + drift alarm state machine reproducing `vag-dash-render/src/alarm.rs`
 * semantics verbatim:
 * - `HOLD_MS = 2_500`, `BLINK_MS = 400`
 * - `Clear -> Rising -> Firing -> Holding -> Clear`
 * - Per-episode `Silenced` state re-arming only after the value returns past `off`
 * - Priority-ordered cross-page takeover and handback to the caller's `userPageId`
 * - Strict finite-value guards (`NaN` / `Infinity` treated as unanswered)
 */
class AlarmEvaluator(
    private val rules: List<AlarmRule>,
) {
    private sealed interface Episode {
        fun showing(): AlarmHighlight?

        data object Clear : Episode {
            override fun showing(): AlarmHighlight? = null
        }

        data class Rising(val sinceMs: Long) : Episode {
            override fun showing(): AlarmHighlight? = null
        }

        data class Firing(val blinkFromMs: Long) : Episode {
            override fun showing(): AlarmHighlight = AlarmHighlight.Blinking(fromMs = blinkFromMs)
        }

        data class Holding(val untilMs: Long) : Episode {
            override fun showing(): AlarmHighlight = AlarmHighlight.Steady
        }

        data object Silenced : Episode {
            override fun showing(): AlarmHighlight? = null
        }
    }

    private val episodes: MutableList<Episode> = MutableList(rules.size) { Episode.Clear }
    private var activeShowingIndex: Int? = null
    private var activeHeldPageId: String? = null
    private var lastPageChannels: Map<String, Set<ReadingKey>> = emptyMap()

    fun watchedKeys(): Set<ReadingKey> {
        val out = LinkedHashSet<ReadingKey>()
        for (rule in rules) {
            out.add(rule.channelKey)
            if (rule is AlarmRule.Drift) {
                out.add(rule.specifiedKey)
            }
        }
        return out
    }

    fun poll(
        userPageId: String?,
        pageChannels: Map<String, Set<ReadingKey>>,
        valueOf: (ReadingKey) -> Double?,
        formatValue: (ReadingKey, Int) -> String,
        nowMs: Long,
    ): AlarmEvaluation {
        lastPageChannels = pageChannels

        for (i in rules.indices) {
            episodes[i] = step(rules[i], episodes[i], valueOf, nowMs)
        }

        val leadIndex = episodes.indexOfFirst { it.showing() != null }.takeIf { it >= 0 }
        val heldPageId = leadIndex?.let { rules[it].targetPageId }

        if (heldPageId != null && heldPageId != activeHeldPageId) {
            for (i in rules.indices) {
                if (isOnPage(rules[i], heldPageId, pageChannels) && episodes[i] is Episode.Firing) {
                    episodes[i] = Episode.Firing(blinkFromMs = nowMs)
                }
            }
        }

        activeShowingIndex = leadIndex
        activeHeldPageId = heldPageId

        if (leadIndex == null) {
            return AlarmEvaluation(
                displayedPageId = userPageId,
                takingOverPage = false,
                leadingAlarm = null,
                channelHighlights = emptyMap(),
                hasShowingAlarm = false,
            )
        }
        val activePageId = rules[leadIndex].targetPageId

        val highlights = LinkedHashMap<ReadingKey, AlarmHighlight>()
        for (i in rules.indices) {
            val rule = rules[i]
            if (!isOnPage(rule, activePageId, pageChannels)) continue
            val hl = episodes[i].showing() ?: continue
            val existing = highlights[rule.channelKey]
            when {
                existing == null -> highlights[rule.channelKey] = hl
                existing is AlarmHighlight.Steady && hl is AlarmHighlight.Blinking -> {
                    highlights[rule.channelKey] = hl
                }
            }
        }

        val leadRule = rules[leadIndex]
        val leadHighlight = highlights[leadRule.channelKey] ?: episodes[leadIndex].showing()!!
        val banner = ActiveAlarmBanner(
            channelKey = leadRule.channelKey,
            label = leadRule.label,
            valueText = formatValue(leadRule.channelKey, leadRule.decimals),
            unitText = leadRule.unitText,
            targetPageId = leadRule.targetPageId,
            isHolding = leadHighlight is AlarmHighlight.Steady,
            isHighlighted = leadHighlight.isHighlighted(nowMs),
        )

        return AlarmEvaluation(
            displayedPageId = activePageId,
            takingOverPage = activePageId != userPageId,
            leadingAlarm = banner,
            channelHighlights = highlights,
            hasShowingAlarm = true,
        )
    }

    /**
     * Silences every showing rule on the currently held alarm page.
     * Returns `true` if an alarm page was active and silenced, `false` otherwise.
     */
    fun dismiss(): Boolean {
        activeShowingIndex = null
        val pageId = activeHeldPageId ?: return false
        activeHeldPageId = null

        for (i in rules.indices) {
            if (isOnPage(rules[i], pageId, lastPageChannels) && episodes[i].showing() != null) {
                episodes[i] = Episode.Silenced
            }
        }
        return true
    }

    /**
     * Marks the surface as no longer showing the alarm page (e.g., switched to Stopwatch/Faults),
     * so the next poll restarts `blinkFromMs` cleanly if an alarm takes the glass again.
     */
    fun glassLost() {
        activeShowingIndex = null
        activeHeldPageId = null
    }

    fun reset() {
        for (i in episodes.indices) {
            episodes[i] = Episode.Clear
        }
        activeShowingIndex = null
        activeHeldPageId = null
        lastPageChannels = emptyMap()
    }

    private fun isOnPage(
        rule: AlarmRule,
        pageId: String,
        pageChannels: Map<String, Set<ReadingKey>>,
    ): Boolean = rule.targetPageId == pageId || pageChannels[pageId]?.contains(rule.channelKey) == true

    private fun step(
        rule: AlarmRule,
        episode: Episode,
        valueOf: (ReadingKey) -> Double?,
        nowMs: Long,
    ): Episode {
        val reading = ruleReading(rule, valueOf)
        val out = reading != null && ruleTrips(rule, reading)
        val off = reading != null && ruleGoesOff(rule, reading)
        val holdMs = ruleHoldMs(rule)

        return when (episode) {
            Episode.Clear -> when {
                !out -> Episode.Clear
                holdMs <= 0L -> Episode.Firing(blinkFromMs = nowMs)
                else -> Episode.Rising(sinceMs = nowMs)
            }

            is Episode.Rising -> when {
                out && (nowMs - episode.sinceMs).coerceAtLeast(0L) >= holdMs -> {
                    Episode.Firing(blinkFromMs = nowMs)
                }

                out -> episode
                else -> Episode.Clear
            }

            is Episode.Firing -> when {
                out -> episode
                off -> Episode.Holding(untilMs = saturatingAdd(nowMs, HOLD_MS))
                else -> episode
            }

            is Episode.Holding -> when {
                out -> Episode.Firing(blinkFromMs = nowMs)
                nowMs >= episode.untilMs -> Episode.Clear
                else -> episode
            }

            Episode.Silenced -> when {
                off -> Episode.Clear
                else -> Episode.Silenced
            }
        }
    }

    private fun ruleReading(
        rule: AlarmRule,
        valueOf: (ReadingKey) -> Double?,
    ): Double? {
        return when (rule) {
            is AlarmRule.Bounds -> finite(valueOf(rule.channelKey))
            is AlarmRule.Drift -> {
                val actual = finite(valueOf(rule.channelKey)) ?: return null
                val wanted = finite(valueOf(rule.specifiedKey)) ?: return null
                val magnitude = abs(wanted)
                if (magnitude < rule.minSetpoint || magnitude == 0.0) {
                    return null
                }
                val pct = abs(actual - wanted) / magnitude * 100.0
                finite(pct)
            }
        }
    }

    private fun ruleTrips(rule: AlarmRule, v: Double): Boolean = when (rule) {
        is AlarmRule.Bounds -> {
            (rule.max != null && v >= rule.max.at) ||
                (rule.min != null && v <= rule.min.at)
        }

        is AlarmRule.Drift -> v >= rule.percent
    }

    private fun ruleGoesOff(rule: AlarmRule, v: Double): Boolean = when (rule) {
        is AlarmRule.Bounds -> {
            (rule.max == null || v <= rule.max.off) &&
                (rule.min == null || v >= rule.min.off)
        }

        is AlarmRule.Drift -> v <= rule.offPercent
    }

    private fun ruleHoldMs(rule: AlarmRule): Long = when (rule) {
        is AlarmRule.Bounds -> 0L
        is AlarmRule.Drift -> rule.holdMs.coerceAtLeast(0L)
    }

    private fun finite(value: Double?): Double? = value?.takeIf { it.isFinite() }

    private fun saturatingAdd(a: Long, b: Long): Long =
        if (a > Long.MAX_VALUE - b) Long.MAX_VALUE else a + b

    companion object {
        const val HOLD_MS: Long = 2_500L
        const val BLINK_MS: Long = 400L
    }
}
