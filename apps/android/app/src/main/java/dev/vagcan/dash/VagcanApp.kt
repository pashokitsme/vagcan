package dev.vagcan.dash

import android.Manifest
import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import dev.vagcan.dash.ble.BleConnectionState
import dev.vagcan.dash.ble.BleConstants
import dev.vagcan.dash.ble.BleTelemetryService
import dev.vagcan.dash.ble.IdleLeaseController
import dev.vagcan.dash.ble.TelemetryStore
import dev.vagcan.dash.core.MobileCoreBridge
import dev.vagcan.dash.core.NativeMobileCore
import dev.vagcan.dash.core.ProfileHandle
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
    }

    fun activeProfileHandle(): ProfileHandle? = _activeProfile.value?.handle

    fun activePageSlots(): List<ChannelSlot> = _dashboardConfig.value?.activePage()?.slots.orEmpty()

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

        fun from(context: Context): VagcanApp = context.applicationContext as VagcanApp
    }
}
