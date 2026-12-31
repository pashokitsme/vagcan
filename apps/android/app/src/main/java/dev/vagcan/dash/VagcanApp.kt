package dev.vagcan.dash

import android.Manifest
import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import dev.vagcan.dash.ble.BleConnectionState
import dev.vagcan.dash.ble.BleConstants
import dev.vagcan.dash.ble.BleTelemetryService
import dev.vagcan.dash.ble.DesiredSubscription
import dev.vagcan.dash.ble.DidKey
import dev.vagcan.dash.ble.IdleLeaseController
import dev.vagcan.dash.ble.TelemetryStore
import dev.vagcan.dash.core.DashSeedData
import dev.vagcan.dash.core.MobileCoreBridge
import dev.vagcan.dash.core.NativeMobileCore
import dev.vagcan.dash.core.ProfileHandle
import dev.vagcan.dash.core.SubscriptionPriorityData
import dev.vagcan.dash.data.ChannelSlot
import dev.vagcan.dash.data.DashboardConfig
import dev.vagcan.dash.data.DashboardConfigRepository
import dev.vagcan.dash.data.LoadedProfileEntry
import dev.vagcan.dash.data.ProfileImporter
import dev.vagcan.dash.data.ProfileRepository
import dev.vagcan.dash.data.StoredProfileMeta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Process singleton wiring Rust [NativeMobileCore], offline profile/dashboard repositories,
 * [TelemetryStore], and [IdleLeaseController] shared across the Phone companion UI and Android Auto.
 */
class VagcanApp : Application() {

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val mobileCore: MobileCoreBridge = NativeMobileCore()
    val profileImporter: ProfileImporter = ProfileImporter()
    val telemetryStore: TelemetryStore = TelemetryStore()

    lateinit var profileRepository: ProfileRepository
        private set

    lateinit var dashboardConfigRepository: DashboardConfigRepository
        private set

    lateinit var idleLeaseController: IdleLeaseController
        private set

    private val _profiles = MutableStateFlow<List<StoredProfileMeta>>(emptyList())
    val profiles: StateFlow<List<StoredProfileMeta>> = _profiles.asStateFlow()

    private val _activeProfile = MutableStateFlow<LoadedProfileEntry?>(null)
    val activeProfile: StateFlow<LoadedProfileEntry?> = _activeProfile.asStateFlow()

    private val _dashboardConfig = MutableStateFlow<DashboardConfig?>(null)
    val dashboardConfig: StateFlow<DashboardConfig?> = _dashboardConfig.asStateFlow()

    private val _stopwatchTimingOverride = MutableStateFlow<DesiredSubscription?>(null)
    val stopwatchTimingOverride: StateFlow<DesiredSubscription?> = _stopwatchTimingOverride.asStateFlow()

    private val _previewMode = MutableStateFlow(false)
    val previewMode: StateFlow<Boolean> = _previewMode.asStateFlow()

    @Volatile
    internal var debugCarNavHandler: ((mode: String?, pageIndex: Int?) -> Unit)? = null

    override fun onCreate() {
        super.onCreate()
        profileRepository = ProfileRepository(
            profilesDir = File(filesDir, "profiles"),
            mobileCore = mobileCore,
        )
        dashboardConfigRepository = DashboardConfigRepository(
            dashboardsDir = File(filesDir, "dashboards"),
        )
        idleLeaseController = IdleLeaseController(
            scope = appScope,
            gracePeriodMs = BleConstants.IDLE_GRACE_MS,
            onBecameActive = { startBleAction(BleTelemetryService.ACTION_CONNECT) },
            onIdleExpired = { startBleAction(BleTelemetryService.ACTION_DISCONNECT) },
        )

        restoreSavedBoard()
        reloadProfileAndConfig()

        // Automatically exit preview mode if a live ESP32-C3 BLE link connects.
        appScope.launch {
            telemetryStore.state.collect { state ->
                if (state.connectionState == BleConnectionState.CONNECTED && _previewMode.value) {
                    _previewMode.value = false
                }
            }
        }

        // In debuggable builds only, allow toggling profile-driven DHU preview and screen inspection via adb broadcast.
        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (isDebuggable) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    when (intent?.action) {
                        ACTION_SET_PREVIEW -> {
                            val enabled = intent.getBooleanExtra(EXTRA_PREVIEW_ENABLED, false)
                            setPreviewMode(enabled)
                        }

                        ACTION_CAR_NAV -> {
                            val mode = intent.getStringExtra(EXTRA_NAV_MODE)
                            val page = if (intent.hasExtra(EXTRA_NAV_PAGE)) {
                                intent.getIntExtra(EXTRA_NAV_PAGE, 0)
                            } else {
                                null
                            }
                            debugCarNavHandler?.invoke(mode, page)
                        }
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(ACTION_SET_PREVIEW)
                addAction(ACTION_CAR_NAV)
            }
            ContextCompat.registerReceiver(
                this,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
        }
    }

    fun setPreviewMode(enabled: Boolean) {
        if (enabled && telemetryStore.state.value.connectionState == BleConnectionState.CONNECTED) {
            return
        }
        Log.i(TAG, "Preview mode set to $enabled")
        _previewMode.value = enabled
    }

    fun activeProfileHandle(): ProfileHandle? = _activeProfile.value?.handle

    fun activePageSlots(): List<ChannelSlot> = _dashboardConfig.value?.activePage()?.slots.orEmpty()

    fun setStopwatchTimingSubscription(
        desired: DesiredSubscription?,
        notifyViaIntent: Boolean = true,
    ) {
        if (_stopwatchTimingOverride.value == desired) return
        _stopwatchTimingOverride.value = desired
        if (notifyViaIntent && BleTelemetryService.isRunning.get()) {
            startBleAction(BleTelemetryService.ACTION_APPLY_SUBSCRIPTIONS)
        }
    }

    fun desiredSubscriptions(): List<DesiredSubscription> = buildDesiredSubscriptions(
        config = _dashboardConfig.value,
        seed = _activeProfile.value?.handle?.dashSeed(),
        stopwatchOverride = _stopwatchTimingOverride.value,
    )

    fun reloadProfileAndConfig() {
        val list = try {
            profileRepository.listProfiles()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read profile index", e)
            emptyList()
        }
        _profiles.value = list

        val active = try {
            profileRepository.loadActive().getOrElse { err ->
                Log.w(TAG, "Failed to load active profile", err)
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected error loading active profile", e)
            null
        }
        _activeProfile.value = active

        _dashboardConfig.value = if (active != null) {
            dashboardConfigRepository.loadOrSeed(active.handle).getOrElse { err ->
                Log.w(TAG, "Failed to load/seed dashboard config for ${active.meta.vin}", err)
                null
            }
        } else {
            null
        }
    }

    fun onProfileChanged(entry: LoadedProfileEntry?) {
        _profiles.value = try {
            profileRepository.listProfiles()
        } catch (_: Exception) {
            emptyList()
        }
        _activeProfile.value = entry
        _stopwatchTimingOverride.value = null
        _dashboardConfig.value = if (entry != null) {
            dashboardConfigRepository.loadOrSeed(entry.handle).getOrNull()
        } else {
            null
        }
        telemetryStore.clearAllReadings()
        if (BleTelemetryService.isRunning.get()) {
            startBleAction(BleTelemetryService.ACTION_APPLY_SUBSCRIPTIONS)
        }
    }

    fun updateDashboardConfig(config: DashboardConfig): Result<Unit> {
        val saved = dashboardConfigRepository.save(config)
        if (saved.isSuccess) {
            _dashboardConfig.value = config
            if (BleTelemetryService.isRunning.get()) {
                startBleAction(BleTelemetryService.ACTION_APPLY_SUBSCRIPTIONS)
            }
        }
        return saved
    }

    fun selectActivePage(pageId: String) {
        val current = _dashboardConfig.value ?: return
        if (current.activePageId == pageId) return
        if (current.pages.none { it.id == pageId }) return
        updateDashboardConfig(current.copy(activePageId = pageId))
    }

    fun cycleActivePage(delta: Int): String? {
        val current = _dashboardConfig.value ?: return null
        val pages = current.pages
        if (pages.isEmpty()) return null
        if (pages.size == 1) return pages[0].id
        val currentIndex = pages.indexOfFirst { it.id == current.activePageId }.takeIf { it >= 0 } ?: 0
        val nextIndex = wrapIndex(currentIndex + delta, pages.size)
        val nextPageId = pages[nextIndex].id
        if (nextPageId != current.activePageId) {
            updateDashboardConfig(current.copy(activePageId = nextPageId))
        }
        return nextPageId
    }

    fun selectPageByIndex(index: Int): String? {
        val current = _dashboardConfig.value ?: return null
        val pages = current.pages
        if (pages.isEmpty()) return null
        val targetId = pages[wrapIndex(index, pages.size)].id
        if (targetId != current.activePageId) {
            updateDashboardConfig(current.copy(activePageId = targetId))
        }
        return targetId
    }

    fun hasBleConnectPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Manifest.permission.BLUETOOTH_CONNECT
        } else {
            Manifest.permission.BLUETOOTH
        }
        return ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun hasBleScanPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Manifest.permission.BLUETOOTH_SCAN
        } else {
            Manifest.permission.ACCESS_FINE_LOCATION
        }
        return ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun startBleAction(
        action: String,
        extras: (Intent.() -> Unit)? = null,
    ): Boolean {
        val intent = Intent(this, BleTelemetryService::class.java).setAction(action)
        extras?.invoke(intent)

        val passiveAction = action == BleTelemetryService.ACTION_DISCONNECT ||
            action == BleTelemetryService.ACTION_STOP_SCAN ||
            action == BleTelemetryService.ACTION_APPLY_SUBSCRIPTIONS

        if (passiveAction) {
            if (!BleTelemetryService.isRunning.get()) {
                if (action == BleTelemetryService.ACTION_DISCONNECT) {
                    telemetryStore.clearSessionTelemetry(BleConnectionState.DISCONNECTED)
                }
                return false
            }
            return try {
                startService(intent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Passive BLE action $action skipped: ${e.javaClass.simpleName}")
                false
            }
        }

        if (!hasBleConnectPermission()) {
            telemetryStore.setConnectionState(
                BleConnectionState.PERMISSION_REQUIRED,
                error = "Grant Nearby devices (Bluetooth) permission to connect",
            )
            return false
        }

        return try {
            ContextCompat.startForegroundService(this, intent)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "BLE foreground service blocked by SecurityException", e)
            telemetryStore.setConnectionState(
                BleConnectionState.PERMISSION_REQUIRED,
                error = "Bluetooth permission required for foreground service",
            )
            false
        } catch (e: Exception) {
            val isRestricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            Log.w(TAG, "startForegroundService($action) failed (restricted=$isRestricted)", e)
            telemetryStore.setConnectionState(
                BleConnectionState.PERMISSION_REQUIRED,
                error = if (isRestricted) {
                    "Foreground BLE service blocked in background — open vagcan to connect"
                } else {
                    "Failed to start BLE service: ${e.message}"
                },
            )
            false
        }
    }

    private fun restoreSavedBoard() {
        val prefs = getSharedPreferences(BleConstants.BLE_PREFS_NAME, MODE_PRIVATE)
        val address = prefs.getString(BleTelemetryService.KEY_BOARD_ADDRESS, null)
        val name = prefs.getString(BleTelemetryService.KEY_BOARD_NAME, null)
        telemetryStore.setSavedBoard(address, name)
    }

    companion object {
        private const val TAG = "VagcanApp"
        internal const val BACKGROUND_ALARM_PERIOD_MS = 1_000
        const val ACTION_SET_PREVIEW = "dev.vagcan.dash.ACTION_SET_PREVIEW"
        const val EXTRA_PREVIEW_ENABLED = "enabled"
        const val ACTION_CAR_NAV = "dev.vagcan.dash.ACTION_CAR_NAV"
        const val EXTRA_NAV_MODE = "mode"
        const val EXTRA_NAV_PAGE = "page"

        fun from(context: Context): VagcanApp = context.applicationContext as VagcanApp

        private fun wrapIndex(index: Int, size: Int): Int = ((index % size) + size) % size

        private fun periodMsForHz(hz: Double): Int {
            val snapped = ChannelSlot.snapCadenceHz(hz).coerceAtLeast(1)
            return 1_000 / snapped
        }

        internal fun buildDesiredSubscriptions(
            config: DashboardConfig?,
            seed: DashSeedData?,
            stopwatchOverride: DesiredSubscription?,
        ): List<DesiredSubscription> {
            if (stopwatchOverride != null) {
                return listOf(stopwatchOverride)
            }

            val desired = ArrayList<DesiredSubscription>()
            val activePage = config?.activePage()
            val activePageIndex = if (config != null && activePage != null) {
                config.pages.indexOfFirst { it.id == activePage.id }
            } else {
                -1
            }

            var activeFastestPeriodMs: Int? = null
            if (activePage != null) {
                for (slot in activePage.slots) {
                    if (slot.responseId <= 0) continue
                    val periodMs = 1_000 / slot.cadenceHz.coerceAtLeast(1)
                    if (activeFastestPeriodMs == null || periodMs < activeFastestPeriodMs) {
                        activeFastestPeriodMs = periodMs
                    }
                    desired.add(
                        DesiredSubscription(
                            key = DidKey(
                                requestId = slot.requestId,
                                responseId = slot.responseId,
                                did = slot.did,
                            ),
                            periodMs = periodMs,
                            priority = SubscriptionPriorityData.NORMAL,
                        ),
                    )
                    val spReq = slot.setpointRequestId
                    val spResp = slot.setpointResponseId
                    val spDid = slot.setpointDid
                    if (spReq != null && spResp != null && spResp > 0 && spDid != null) {
                        desired.add(
                            DesiredSubscription(
                                key = DidKey(
                                    requestId = spReq,
                                    responseId = spResp,
                                    did = spDid,
                                ),
                                periodMs = periodMs,
                                priority = SubscriptionPriorityData.NORMAL,
                            ),
                        )
                    }
                }
            }

            if (seed != null) {
                if (activePageIndex >= 0) {
                    for (alarm in seed.driftAlarms) {
                        if (alarm.pageIndex != activePageIndex) continue
                        val specCh = seed.channels.getOrNull(alarm.specifiedChannelIndex) ?: continue
                        if (specCh.responseId <= 0) continue
                        val periodMs = activeFastestPeriodMs ?: periodMsForHz(specCh.hz)
                        desired.add(
                            DesiredSubscription(
                                key = DidKey(
                                    requestId = specCh.requestId,
                                    responseId = specCh.responseId,
                                    did = specCh.did,
                                ),
                                periodMs = periodMs,
                                priority = SubscriptionPriorityData.NORMAL,
                            ),
                        )
                    }
                }

                for (alarm in seed.boundAlarms) {
                    val ch = seed.channels.getOrNull(alarm.channelIndex) ?: continue
                    if (ch.responseId <= 0) continue
                    desired.add(
                        DesiredSubscription(
                            key = DidKey(
                                requestId = ch.requestId,
                                responseId = ch.responseId,
                                did = ch.did,
                            ),
                            periodMs = BACKGROUND_ALARM_PERIOD_MS,
                            priority = SubscriptionPriorityData.NORMAL,
                        ),
                    )
                }

                for (alarm in seed.driftAlarms) {
                    val actualCh = seed.channels.getOrNull(alarm.channelIndex)
                    if (actualCh != null && actualCh.responseId > 0) {
                        desired.add(
                            DesiredSubscription(
                                key = DidKey(
                                    requestId = actualCh.requestId,
                                    responseId = actualCh.responseId,
                                    did = actualCh.did,
                                ),
                                periodMs = BACKGROUND_ALARM_PERIOD_MS,
                                priority = SubscriptionPriorityData.NORMAL,
                            ),
                        )
                    }
                    val specCh = seed.channels.getOrNull(alarm.specifiedChannelIndex)
                    if (specCh != null && specCh.responseId > 0) {
                        desired.add(
                            DesiredSubscription(
                                key = DidKey(
                                    requestId = specCh.requestId,
                                    responseId = specCh.responseId,
                                    did = specCh.did,
                                ),
                                periodMs = BACKGROUND_ALARM_PERIOD_MS,
                                priority = SubscriptionPriorityData.NORMAL,
                            ),
                        )
                    }
                }
            }

            if (config != null) {
                for (page in config.pages) {
                    if (page.id == activePage?.id) continue
                    for (slot in page.slots) {
                        if (slot.responseId <= 0) continue
                        if (slot.alarmMaxAt == null && slot.alarmMinAt == null) continue
                        desired.add(
                            DesiredSubscription(
                                key = DidKey(
                                    requestId = slot.requestId,
                                    responseId = slot.responseId,
                                    did = slot.did,
                                ),
                                periodMs = BACKGROUND_ALARM_PERIOD_MS,
                                priority = SubscriptionPriorityData.NORMAL,
                            ),
                        )
                    }
                }
            }

            if (activePage?.showVoltsStrip == true && seed != null) {
                val voltsCh = seed.stripVoltsChannel?.let { seed.channels.getOrNull(it) }
                if (voltsCh != null && voltsCh.responseId > 0) {
                    desired.add(
                        DesiredSubscription(
                            key = DidKey(
                                requestId = voltsCh.requestId,
                                responseId = voltsCh.responseId,
                                did = voltsCh.did,
                            ),
                            periodMs = BACKGROUND_ALARM_PERIOD_MS,
                            priority = SubscriptionPriorityData.NORMAL,
                        ),
                    )
                }
            }

            return desired
        }
    }
}
