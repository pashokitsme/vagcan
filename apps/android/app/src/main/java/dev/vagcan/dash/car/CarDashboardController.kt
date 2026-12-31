package dev.vagcan.dash.car

import dev.vagcan.dash.ble.BleConnectionState
import dev.vagcan.dash.ble.DesiredSubscription
import dev.vagcan.dash.ble.DidKey
import dev.vagcan.dash.ble.FaultScanState
import dev.vagcan.dash.ble.LiveReading
import dev.vagcan.dash.ble.ReadingKey
import dev.vagcan.dash.ble.TelemetryReadingEvent
import dev.vagcan.dash.ble.TelemetryState
import dev.vagcan.dash.core.DashSeedData
import dev.vagcan.dash.core.DecodedValueData
import dev.vagcan.dash.core.SubscriptionPriorityData
import dev.vagcan.dash.data.DashboardConfig
import dev.vagcan.dash.data.DashboardPage
import dev.vagcan.dash.data.LoadedProfileEntry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Active top-level view rendered on the Android Auto surface.
 */
enum class CarDashboardMode {
    TELEMETRY,
    STOPWATCH,
    FAULTS,
}

/**
 * Pure-Kotlin integer rectangle decoupling viewport math from `android.graphics.Rect` so
 * layout safe-inset logic is 100% JVM-testable.
 */
data class IntRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val isEmpty: Boolean get() = left >= right || top >= bottom
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

/**
 * Clamped safe-area insets and resulting unobstructed viewport dimensions in physical pixels.
 */
data class SafeInsetsPx(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val safeWidth: Int,
    val safeHeight: Int,
)

/**
 * Surface geometry delivered by Android Auto `SurfaceCallback` (`onSurfaceAvailable`,
 * `onVisibleAreaChanged`, `onStableAreaChanged`).
 */
data class SurfaceViewport(
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val dpi: Int = DEFAULT_DPI,
    val visibleArea: IntRect? = null,
    val stableArea: IntRect? = null,
) {
    /**
     * Computes non-negative safe padding in pixels, preferring non-empty [stableArea] over
     * [visibleArea] so cards never jump when Android Auto's ActionStrip auto-hides.
     */
    fun safeInsetsPx(): SafeInsetsPx = computeInsetsPx(
        preferred = stableArea?.takeIf { !it.isEmpty } ?: visibleArea?.takeIf { !it.isEmpty },
    )

    /**
     * Computes live visible-area insets preferring [visibleArea] over [stableArea], so the
     * dashboard smoothly reclaims the full top of the display once Android Auto auto-hides the
     * `ActionStrip` overlay instead of leaving a dead black band at the top.
     */
    fun liveInsetsPx(): SafeInsetsPx = computeInsetsPx(
        preferred = visibleArea?.takeIf { !it.isEmpty } ?: stableArea?.takeIf { !it.isEmpty },
    )

    private fun computeInsetsPx(preferred: IntRect?): SafeInsetsPx {
        if (widthPx <= 0 || heightPx <= 0) {
            return SafeInsetsPx(0, 0, 0, 0, 0, 0)
        }
        val rect = preferred ?: return SafeInsetsPx(0, 0, 0, 0, widthPx, heightPx)

        val clampedLeft = rect.left.coerceIn(0, widthPx)
        val clampedTop = rect.top.coerceIn(0, heightPx)
        val clampedRight = rect.right.coerceIn(clampedLeft, widthPx)
        val clampedBottom = rect.bottom.coerceIn(clampedTop, heightPx)
        if (clampedLeft >= clampedRight || clampedTop >= clampedBottom) {
            return SafeInsetsPx(0, 0, 0, 0, widthPx, heightPx)
        }
        return SafeInsetsPx(
            left = clampedLeft,
            top = clampedTop,
            right = (widthPx - clampedRight).coerceAtLeast(0),
            bottom = (heightPx - clampedBottom).coerceAtLeast(0),
            safeWidth = clampedRight - clampedLeft,
            safeHeight = clampedBottom - clampedTop,
        )
    }

    /**
     * Classifies Coolwalk split-screen / compact head units (`safeWidthDp < 640 || safeHeightDp < 360`)
     * versus wide fullscreen head units (`1280x720+`).
     */
    fun isCompact(): Boolean {
        val insets = safeInsetsPx()
        val density = dpi.coerceAtLeast(MIN_DPI) / DEFAULT_DPI.toFloat()
        val safeWidthDp = insets.safeWidth / density
        val safeHeightDp = insets.safeHeight / density
        return safeWidthDp < COMPACT_WIDTH_DP || safeHeightDp < COMPACT_HEIGHT_DP
    }

    companion object {
        private const val DEFAULT_DPI = 160
        private const val MIN_DPI = 120
        private const val COMPACT_WIDTH_DP = 640f
        private const val COMPACT_HEIGHT_DP = 360f
    }
}

/**
 * Strictly read-only host seam linking [CarDashboardController] to `VagcanApp`, bound
 * `BleTelemetryService`, and `CarDashboardScreen.invalidate()`. Exposes zero write or
 * fault-clearing APIs.
 */
interface CarHostActions {
    fun cycleActivePage(delta: Int)

    fun setStopwatchTimingSubscription(desired: DesiredSubscription?)

    fun triggerFaultScan(includeAllStatus: Boolean = false)

    fun onTemplateInvalidationNeeded()
}

/**
 * Minimal template-relevant state fingerprint used to trigger `CarDashboardScreen.invalidate()`
 * strictly when the `ActionStrip` changes rather than on every 20 Hz telemetry tick.
 */
data class CarTemplateSignature(
    val mode: CarDashboardMode = CarDashboardMode.TELEMETRY,
    val pageCount: Int = 0,
    val hasActiveAlarm: Boolean = false,
    val isConnected: Boolean = false,
    val faultScanning: Boolean = false,
    val faultPageCount: Int = 1,
)

/**
 * Unified immutable UI state rendered on the Android Auto Compose surface.
 * When disconnected, [readings] is empty and [voltsReading] is `null` (honest `--`).
 */
data class CarDashboardState(
    val mode: CarDashboardMode = CarDashboardMode.TELEMETRY,
    val isPreviewMode: Boolean = false,
    val profileVin: String? = null,
    val profileSourceKind: String? = null,
    val hasProfile: Boolean = false,
    val connectionState: BleConnectionState = BleConnectionState.DISCONNECTED,
    val negotiatedMtu: Int? = null,
    val quietOledActive: Boolean = false,
    val readingsPerSecond: Double = 0.0,
    val pages: List<DashboardPage> = emptyList(),
    val activePageIndex: Int = 0,
    val displayedPage: DashboardPage? = null,
    val alarmTakingOverPage: Boolean = false,
    val activeAlarmBanner: ActiveAlarmBanner? = null,
    val channelHighlights: Map<ReadingKey, AlarmHighlight> = emptyMap(),
    val voltsReading: LiveReading? = null,
    val readings: Map<ReadingKey, LiveReading> = emptyMap(),
    val stopwatch: StopwatchSnapshot = StopwatchEngine(null).snapshot(),
    val faultScan: FaultScanState = FaultScanState(),
    val faultPageIndex: Int = 0,
    val faultPageCount: Int = 1,
    val templateSignature: CarTemplateSignature = CarTemplateSignature(),
)

/**
 * Session-scoped Android Auto state controller coordinating:
 * - Telemetry / Stopwatch / Read-Only Faults modes
 * - Profile-driven [AlarmEvaluator] cross-page takeover, hold, blink, and dismissal
 * - ESP32 `boardAtMs` [StopwatchEngine] + `Priority::Timing` subscription override lifecycle
 * - Strictly read-only `0x19 02 08` fault scan dispatch and non-scrollable pagination
 */
class CarDashboardController(
    scope: CoroutineScope,
    private val telemetryState: StateFlow<TelemetryState>,
    private val readingEvents: SharedFlow<TelemetryReadingEvent>,
    private val dashboardConfig: StateFlow<DashboardConfig?>,
    private val activeProfile: StateFlow<LoadedProfileEntry?>,
    private val hostActions: CarHostActions,
    private val isPreviewMode: StateFlow<Boolean> = MutableStateFlow(false),
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val tickIntervalMs: Long = DEFAULT_TICK_INTERVAL_MS,
    private val faultsPerPage: Int = DEFAULT_FAULTS_PER_PAGE,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AutoCloseable {
    private val lock = Any()
    private val controllerJob = SupervisorJob(scope.coroutineContext[Job])
    private val controllerScope = CoroutineScope(scope.coroutineContext + controllerJob + dispatcher)

    private var mode: CarDashboardMode = CarDashboardMode.TELEMETRY
    private var faultPageIndex: Int = 0

    private var currentProfileVin: String? = null
    private var currentSeed: DashSeedData? = null
    private var currentAlarmRules: List<AlarmRule> = emptyList()
    private var alarmEvaluator: AlarmEvaluator = AlarmEvaluator(emptyList())
    private var stopwatchConfig: StopwatchConfig? = null
    private var stopwatchEngine: StopwatchEngine = StopwatchEngine(null)
    private var activeTimingOverride: DesiredSubscription? = null
    private var lastStopwatchSampleWallMs: Long? = null
    private var lastTemplateSignature: CarTemplateSignature? = null

    private val _state = MutableStateFlow(CarDashboardState())
    val state: StateFlow<CarDashboardState> = _state.asStateFlow()

    init {
        val initialProfile = activeProfile.value
        val initialConfig = dashboardConfig.value
        synchronized(lock) {
            applyProfileAndConfigLocked(initialProfile, initialConfig)
            val snapshot = buildStateLocked(telemetryState.value, initialConfig, initialProfile)
            _state.value = snapshot
            lastTemplateSignature = snapshot.templateSignature
        }

        controllerScope.launch {
            combine(activeProfile, dashboardConfig) { profile, config -> profile to config }
                .collect { (profile, config) ->
                    handleProfileAndConfigUpdate(profile, config)
                }
        }

        controllerScope.launch {
            readingEvents.collect { event ->
                handleReadingEvent(event)
            }
        }

        controllerScope.launch {
            telemetryState.collect { telemetry ->
                handleTelemetryUpdate(telemetry)
            }
        }

        controllerScope.launch {
            val safeInterval = tickIntervalMs.coerceAtLeast(MIN_TICK_INTERVAL_MS)
            while (isActive) {
                delay(safeInterval)
                handlePeriodicTick()
            }
        }
    }

    fun prevPage() {
        val dismissed = synchronized(lock) {
            if (_state.value.alarmTakingOverPage || _state.value.activeAlarmBanner != null) {
                alarmEvaluator.dismiss()
                refreshStateLocked()
            } else {
                false
            }
        }
        hostActions.cycleActivePage(-1)
        if (dismissed) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    fun nextPage() {
        val dismissed = synchronized(lock) {
            if (_state.value.alarmTakingOverPage || _state.value.activeAlarmBanner != null) {
                alarmEvaluator.dismiss()
                refreshStateLocked()
            } else {
                false
            }
        }
        hostActions.cycleActivePage(1)
        if (dismissed) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    fun dismissAlarm() {
        val needsInvalidation = synchronized(lock) {
            alarmEvaluator.dismiss()
            refreshStateLocked()
        }
        if (needsInvalidation) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    fun toggleStopwatch() {
        var desiredOverride: DesiredSubscription? = null
        var overrideChanged = false
        val needsInvalidation = synchronized(lock) {
            if (mode == CarDashboardMode.STOPWATCH) {
                mode = CarDashboardMode.TELEMETRY
                lastStopwatchSampleWallMs = null
                if (activeTimingOverride != null) {
                    activeTimingOverride = null
                    desiredOverride = null
                    overrideChanged = true
                }
            } else {
                mode = CarDashboardMode.STOPWATCH
                alarmEvaluator.glassLost()
                stopwatchEngine.reset()
                lastStopwatchSampleWallMs = null
                val nextOverride = buildTimingOverrideLocked()
                if (activeTimingOverride != nextOverride) {
                    activeTimingOverride = nextOverride
                    desiredOverride = nextOverride
                    overrideChanged = true
                }
            }
            refreshStateLocked()
        }
        if (overrideChanged) {
            hostActions.setStopwatchTimingSubscription(desiredOverride)
        }
        if (needsInvalidation) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    fun resetStopwatch() {
        val needsInvalidation = synchronized(lock) {
            stopwatchEngine.reset()
            lastStopwatchSampleWallMs = null
            refreshStateLocked()
        }
        if (needsInvalidation) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    fun toggleFaults() {
        var clearOverride = false
        var shouldTriggerScan = false
        val needsInvalidation = synchronized(lock) {
            if (mode == CarDashboardMode.FAULTS) {
                mode = CarDashboardMode.TELEMETRY
            } else {
                mode = CarDashboardMode.FAULTS
                faultPageIndex = 0
                alarmEvaluator.glassLost()
                lastStopwatchSampleWallMs = null
                if (activeTimingOverride != null) {
                    activeTimingOverride = null
                    clearOverride = true
                }
                val telemetry = telemetryState.value
                if (
                    telemetry.connectionState == BleConnectionState.CONNECTED &&
                    !telemetry.faultScan.scanning &&
                    telemetry.faultScan.results.isEmpty()
                ) {
                    shouldTriggerScan = true
                }
            }
            refreshStateLocked()
        }
        if (clearOverride) {
            hostActions.setStopwatchTimingSubscription(null)
        }
        if (shouldTriggerScan) {
            hostActions.triggerFaultScan(includeAllStatus = false)
        }
        if (needsInvalidation) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    fun rescanFaults() {
        var shouldTriggerScan = false
        val needsInvalidation = synchronized(lock) {
            val telemetry = telemetryState.value
            if (!telemetry.faultScan.scanning) {
                faultPageIndex = 0
                shouldTriggerScan = true
            }
            refreshStateLocked()
        }
        if (shouldTriggerScan) {
            hostActions.triggerFaultScan(includeAllStatus = false)
        }
        if (needsInvalidation) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    fun nextFaultPage() = cycleFaultPage(1)

    fun prevFaultPage() = cycleFaultPage(-1)

    fun cycleFaultPage(delta: Int = 1) {
        val needsInvalidation = synchronized(lock) {
            val pageCount = computeFaultPageCount(telemetryState.value.faultScan.results)
            if (pageCount > 1) {
                faultPageIndex = wrapIndex(faultPageIndex + delta, pageCount)
            } else {
                faultPageIndex = 0
            }
            refreshStateLocked()
        }
        if (needsInvalidation) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    fun returnToTelemetry() {
        var clearOverride = false
        val needsInvalidation = synchronized(lock) {
            if (mode != CarDashboardMode.TELEMETRY) {
                mode = CarDashboardMode.TELEMETRY
                lastStopwatchSampleWallMs = null
                if (activeTimingOverride != null) {
                    activeTimingOverride = null
                    clearOverride = true
                }
            }
            refreshStateLocked()
        }
        if (clearOverride) {
            hostActions.setStopwatchTimingSubscription(null)
        }
        if (needsInvalidation) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    /**
     * Called when the Android Auto session stops/destroys: clears any active Stopwatch
     * `Priority::Timing` override so normal subscriptions resume cleanly.
     */
    fun onSessionStopped() {
        var clearOverride = false
        val needsInvalidation = synchronized(lock) {
            alarmEvaluator.glassLost()
            lastStopwatchSampleWallMs = null
            if (activeTimingOverride != null) {
                activeTimingOverride = null
                clearOverride = true
            }
            if (mode == CarDashboardMode.STOPWATCH) {
                stopwatchEngine.reset()
            }
            refreshStateLocked()
        }
        if (clearOverride) {
            hostActions.setStopwatchTimingSubscription(null)
        }
        if (needsInvalidation) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    override fun close() {
        onSessionStopped()
        controllerJob.cancel()
    }

    private fun handleProfileAndConfigUpdate(
        profile: LoadedProfileEntry?,
        config: DashboardConfig?,
    ) {
        var clearOverride = false
        val needsInvalidation = synchronized(lock) {
            val profileChanged = profile?.meta?.vin != currentProfileVin
            applyProfileAndConfigLocked(profile, config)
            if (profileChanged && activeTimingOverride != null) {
                activeTimingOverride = null
                clearOverride = true
                if (mode == CarDashboardMode.STOPWATCH) {
                    mode = CarDashboardMode.TELEMETRY
                }
            }
            refreshStateLocked(
                telemetry = telemetryState.value,
                config = config,
                profile = profile,
            )
        }
        if (clearOverride) {
            hostActions.setStopwatchTimingSubscription(null)
        }
        if (needsInvalidation) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    private fun handleReadingEvent(event: TelemetryReadingEvent) {
        val needsInvalidation = synchronized(lock) {
            val swCfg = stopwatchConfig ?: return@synchronized false
            if (mode != CarDashboardMode.STOPWATCH) return@synchronized false
            if (event.requestId != swCfg.requestId || event.did != swCfg.did) {
                return@synchronized false
            }
            val rawValue: Double? = when (event) {
                is TelemetryReadingEvent.Decoded -> {
                    val matched = event.readings.firstOrNull { it.bitOffset == swCfg.speedKey.bitOffset }
                    (matched?.value as? DecodedValueData.Number)?.value
                }

                is TelemetryReadingEvent.Unavailable -> null
            }
            // Strictly ESP32 boardAtMs — never clockMs()!
            stopwatchEngine.onSample(rawValue = rawValue, boardAtMs = event.boardAtMs)
            lastStopwatchSampleWallMs = clockMs()
            refreshStateLocked()
        }
        if (needsInvalidation) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    private fun handleTelemetryUpdate(telemetry: TelemetryState) {
        val needsInvalidation = synchronized(lock) {
            if (telemetry.connectionState != BleConnectionState.CONNECTED) {
                lastStopwatchSampleWallMs = null
                stopwatchEngine.onWallSilenceElapsed(StopwatchEngine.SILENCE_MS + 1L)
            }
            refreshStateLocked(telemetry = telemetry)
        }
        if (needsInvalidation) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    private fun handlePeriodicTick() {
        val needsInvalidation = synchronized(lock) {
            if (mode == CarDashboardMode.STOPWATCH) {
                val lastWall = lastStopwatchSampleWallMs
                if (lastWall != null) {
                    val elapsed = (clockMs() - lastWall).coerceAtLeast(0L)
                    stopwatchEngine.onWallSilenceElapsed(elapsed)
                }
            }
            refreshStateLocked()
        }
        if (needsInvalidation) {
            hostActions.onTemplateInvalidationNeeded()
        }
    }

    private fun applyProfileAndConfigLocked(
        profile: LoadedProfileEntry?,
        config: DashboardConfig?,
    ) {
        val vin = profile?.meta?.vin
        val profileChanged = vin != currentProfileVin
        val seed = profile?.handle?.dashSeed()
        currentProfileVin = vin
        currentSeed = seed

        val nextSwConfig = StopwatchConfig.fromSeed(seed)
        if (profileChanged || nextSwConfig != stopwatchConfig) {
            stopwatchConfig = nextSwConfig
            stopwatchEngine.reconfigure(nextSwConfig)
            lastStopwatchSampleWallMs = null
        }

        val nextRules = AlarmRuleBuilder.build(seed = seed, config = config)
        if (profileChanged || nextRules != currentAlarmRules) {
            currentAlarmRules = nextRules
            alarmEvaluator = AlarmEvaluator(nextRules)
        }
    }

    private fun buildTimingOverrideLocked(): DesiredSubscription? {
        val cfg = stopwatchConfig ?: return null
        return DesiredSubscription(
            key = DidKey(
                requestId = cfg.requestId,
                responseId = cfg.responseId,
                did = cfg.did,
            ),
            periodMs = STOPWATCH_TIMING_PERIOD_MS,
            priority = SubscriptionPriorityData.TIMING,
        )
    }

    private fun refreshStateLocked(
        telemetry: TelemetryState = telemetryState.value,
        config: DashboardConfig? = dashboardConfig.value,
        profile: LoadedProfileEntry? = activeProfile.value,
    ): Boolean {
        val next = buildStateLocked(telemetry, config, profile)
        _state.value = next
        val prevSig = lastTemplateSignature
        lastTemplateSignature = next.templateSignature
        return prevSig != null && prevSig != next.templateSignature
    }

    private fun buildStateLocked(
        telemetry: TelemetryState,
        config: DashboardConfig?,
        profile: LoadedProfileEntry?,
    ): CarDashboardState {
        val isConnected = telemetry.connectionState == BleConnectionState.CONNECTED
        val liveReadings = if (isConnected) telemetry.readings else emptyMap()
        val pages = config?.pages.orEmpty()
        val userPage = config?.activePage()

        val pageChannels: Map<String, Set<ReadingKey>> = pages.associate { page ->
            page.id to page.slots.mapTo(HashSet()) { slot ->
                ReadingKey(
                    requestId = slot.requestId,
                    did = slot.did,
                    bitOffset = slot.bitOffset,
                )
            }
        }

        val alarmEvaluation = if (mode == CarDashboardMode.TELEMETRY) {
            alarmEvaluator.poll(
                userPageId = userPage?.id,
                pageChannels = pageChannels,
                valueOf = { key -> liveReadings[key]?.numericValue },
                formatValue = { key, decimals -> formatLiveReading(liveReadings[key], decimals) },
                nowMs = clockMs(),
            )
        } else {
            AlarmEvaluation(
                displayedPageId = userPage?.id,
                takingOverPage = false,
                leadingAlarm = null,
                channelHighlights = emptyMap(),
                hasShowingAlarm = false,
            )
        }

        val displayedPage = pages.firstOrNull { it.id == alarmEvaluation.displayedPageId } ?: userPage
        val displayedIndex = if (displayedPage != null) {
            pages.indexOfFirst { it.id == displayedPage.id }.coerceAtLeast(0)
        } else {
            0
        }

        val voltsReading = if (isConnected && displayedPage?.showVoltsStrip == true) {
            val seed = currentSeed
            val voltsChannel = seed?.stripVoltsChannel?.let { seed.channels.getOrNull(it) }
            voltsChannel?.let { ch ->
                liveReadings[ReadingKey(ch.requestId, ch.did, ch.bitOffset)]
            }
        } else {
            null
        }

        val faultPageCount = computeFaultPageCount(telemetry.faultScan.results)
        val clampedFaultPage = faultPageIndex.coerceIn(0, faultPageCount - 1)
        faultPageIndex = clampedFaultPage

        val signature = CarTemplateSignature(
            mode = mode,
            pageCount = pages.size,
            hasActiveAlarm = alarmEvaluation.hasShowingAlarm,
            isConnected = isConnected,
            faultScanning = telemetry.faultScan.scanning,
            faultPageCount = faultPageCount,
        )

        return CarDashboardState(
            mode = mode,
            isPreviewMode = isPreviewMode.value,
            profileVin = profile?.meta?.vin,
            profileSourceKind = profile?.meta?.sourceKind,
            hasProfile = profile != null,
            connectionState = telemetry.connectionState,
            negotiatedMtu = telemetry.negotiatedMtu,
            quietOledActive = telemetry.quietOledActive,
            readingsPerSecond = if (isConnected) telemetry.readingsPerSecond else 0.0,
            pages = pages,
            activePageIndex = displayedIndex,
            displayedPage = displayedPage,
            alarmTakingOverPage = alarmEvaluation.takingOverPage,
            activeAlarmBanner = alarmEvaluation.leadingAlarm,
            channelHighlights = alarmEvaluation.channelHighlights,
            voltsReading = voltsReading,
            readings = liveReadings,
            stopwatch = stopwatchEngine.snapshot(),
            faultScan = telemetry.faultScan,
            faultPageIndex = clampedFaultPage,
            faultPageCount = faultPageCount,
            templateSignature = signature,
        )
    }

    private fun computeFaultPageCount(results: List<dev.vagcan.dash.ble.UnitFaultResult>): Int {
        val perPage = faultsPerPage.coerceAtLeast(1)
        val listRows = results.sumOf { unit ->
            when (unit.status) {
                dev.vagcan.dash.ble.UnitFaultStatus.OK -> unit.faults.size
                dev.vagcan.dash.ble.UnitFaultStatus.PENDING -> 0
                else -> 1
            }
        }
        val effectiveCount = if (listRows > 0) listRows else results.size
        return maxOf(1, (effectiveCount + perPage - 1) / perPage)
    }

    private fun formatLiveReading(reading: LiveReading?, decimals: Int): String {
        if (reading == null) return "--"
        val num = reading.numericValue
        if (num != null && num.isFinite()) {
            val places = decimals.coerceIn(0, 4)
            return "%.${places}f".format(Locale.US, num)
        }
        return reading.stateLabel ?: "--"
    }

    private fun wrapIndex(index: Int, size: Int): Int = ((index % size) + size) % size

    companion object {
        const val STOPWATCH_TIMING_PERIOD_MS: Int = 50
        const val DEFAULT_TICK_INTERVAL_MS: Long = 200L
        const val DEFAULT_FAULTS_PER_PAGE: Int = 4
        private const val MIN_TICK_INTERVAL_MS: Long = 50L
    }
}
