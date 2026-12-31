package dev.vagcan.dash.car

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.activity.OnBackPressedCallback
import androidx.car.app.AppManager
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dev.vagcan.dash.VagcanApp
import dev.vagcan.dash.ble.BleConnectionState
import dev.vagcan.dash.ble.BleTelemetryService
import dev.vagcan.dash.ble.ClientSource
import dev.vagcan.dash.ble.DesiredSubscription
import dev.vagcan.dash.ble.TelemetryReadingEvent
import dev.vagcan.dash.ble.TelemetryState
import dev.vagcan.dash.car.ui.CarDashboardRoot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn

@OptIn(ExperimentalCoroutinesApi::class)
class VagcanCarSession : Session() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controller: CarDashboardController? = null
    private var previewFeed: CarPreviewFeed? = null
    private var surfaceHost: CarComposeSurfaceHost? = null
    private var dashboardScreen: CarDashboardScreen? = null

    private var bleServiceBound: Boolean = false
    private var bleService: BleTelemetryService? = null

    private val bleConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val localBinder = service as? BleTelemetryService.LocalBinder ?: return
            val boundService = localBinder.service()
            bleService = boundService
            val app = VagcanApp.from(carContext)
            val state = app.telemetryStore.state.value.connectionState
            if (app.idleLeaseController.isActive() &&
                (state == BleConnectionState.DISCONNECTED || state == BleConnectionState.PERMISSION_REQUIRED)
            ) {
                boundService.requestConnectFromBoundClient()
            } else if (state == BleConnectionState.CONNECTED) {
                boundService.triggerApplySubscriptions()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bleService = null
        }
    }

    override fun onCreateScreen(intent: Intent): Screen {
        val app = VagcanApp.from(carContext)

        val feed = CarPreviewFeed(
            scope = sessionScope,
            previewEnabled = app.previewMode,
            dashboardConfig = app.dashboardConfig,
            activeProfile = app.activeProfile,
            currentMode = { controller?.state?.value?.mode ?: CarDashboardMode.TELEMETRY },
        )
        previewFeed = feed

        val effectiveTelemetry: StateFlow<TelemetryState> = combine(
            app.previewMode,
            app.telemetryStore.state,
            feed.telemetry,
        ) { preview, live, sim ->
            if (preview) sim else live
        }.stateIn(
            scope = sessionScope,
            started = SharingStarted.Eagerly,
            initialValue = if (app.previewMode.value) feed.telemetry.value else app.telemetryStore.state.value,
        )

        val effectiveReadingEvents = app.previewMode
            .flatMapLatest { preview ->
                if (preview) feed.readingEvents else app.telemetryStore.readingEvents
            }
            .shareIn(
                scope = sessionScope,
                started = SharingStarted.Eagerly,
                replay = 0,
            )

        val hostActions = object : CarHostActions {
            override fun cycleActivePage(delta: Int) {
                app.cycleActivePage(delta)
                bleService?.triggerApplySubscriptions()
            }

            override fun setStopwatchTimingSubscription(desired: DesiredSubscription?) {
                if (app.previewMode.value) {
                    feed.resetStopwatchCycle()
                    return
                }
                val bound = bleService
                app.setStopwatchTimingSubscription(
                    desired = desired,
                    notifyViaIntent = (bound == null),
                )
                bound?.triggerApplySubscriptions()
            }

            override fun triggerFaultScan(includeAllStatus: Boolean) {
                if (app.previewMode.value) {
                    feed.refreshFaults()
                    return
                }
                val bound = bleService
                if (bound != null) {
                    bound.triggerFaultScanFromBoundClient(includeAllStatus)
                } else {
                    app.startBleAction(BleTelemetryService.ACTION_SCAN_FAULTS) {
                        putExtra(BleTelemetryService.EXTRA_INCLUDE_ALL_STATUS, includeAllStatus)
                    }
                }
            }

            override fun onTemplateInvalidationNeeded() {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    dashboardScreen?.invalidate()
                } else {
                    mainHandler.post { dashboardScreen?.invalidate() }
                }
            }
        }

        val sessionController = CarDashboardController(
            scope = sessionScope,
            telemetryState = effectiveTelemetry,
            readingEvents = effectiveReadingEvents,
            dashboardConfig = app.dashboardConfig,
            activeProfile = app.activeProfile,
            hostActions = hostActions,
            isPreviewMode = app.previewMode,
        )
        controller = sessionController
        app.debugCarNavHandler = { mode, pageIndex ->
            mainHandler.post {
                if (pageIndex != null) {
                    sessionController.dismissAlarm()
                    app.selectPageByIndex(pageIndex)
                }
                when (mode?.lowercase()) {
                    "telemetry", "dash" -> sessionController.returnToTelemetry()
                    "stopwatch", "0-100" -> {
                        if (sessionController.state.value.mode != CarDashboardMode.STOPWATCH) {
                            sessionController.toggleStopwatch()
                        }
                    }

                    "faults" -> {
                        if (sessionController.state.value.mode != CarDashboardMode.FAULTS) {
                            sessionController.toggleFaults()
                        }
                    }
                }
            }
        }

        // Pressing hardware / system Back inside Stopwatch or Faults always returns to Telemetry.
        carContext.onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val activeMode = sessionController.state.value.mode
                    if (activeMode != CarDashboardMode.TELEMETRY) {
                        Log.i(TAG, "Hardware Back pressed in $activeMode -> Telemetry")
                        sessionController.returnToTelemetry()
                    } else {
                        isEnabled = false
                        carContext.onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            },
        )

        val host = CarComposeSurfaceHost(carContext) { viewportFlow ->
            val state by sessionController.state.collectAsState()
            val viewport by viewportFlow.collectAsState()
            CarDashboardRoot(
                state = state,
                viewport = viewport,
            )
        }
        surfaceHost = host

        val screen = CarDashboardScreen(carContext, sessionController)
        dashboardScreen = screen

        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                carContext.getCarService(AppManager::class.java)
                    .setSurfaceCallback(host)
            }

            override fun onStart(owner: LifecycleOwner) {
                bindBleServiceSafely()
                app.idleLeaseController.acquire(ClientSource.ANDROID_AUTO)
            }

            override fun onStop(owner: LifecycleOwner) {
                sessionController.onSessionStopped()
                app.idleLeaseController.release(ClientSource.ANDROID_AUTO)
                unbindBleServiceSafely()
            }

            override fun onDestroy(owner: LifecycleOwner) {
                app.debugCarNavHandler = null
                sessionController.onSessionStopped()
                sessionController.close()
                controller = null

                previewFeed?.close()
                previewFeed = null

                app.idleLeaseController.release(ClientSource.ANDROID_AUTO)
                unbindBleServiceSafely()

                runCatching {
                    carContext.getCarService(AppManager::class.java)
                        .setSurfaceCallback(null)
                }
                host.release()
                surfaceHost = null
                dashboardScreen = null
                sessionScope.cancel()
            }
        })

        return screen
    }

    private fun bindBleServiceSafely() {
        if (bleServiceBound) return
        try {
            val intent = Intent(carContext, BleTelemetryService::class.java)
            bleServiceBound = carContext.bindService(intent, bleConnection, Context.BIND_AUTO_CREATE)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to bind BleTelemetryService from Android Auto session", e)
            bleServiceBound = false
        }
    }

    private fun unbindBleServiceSafely() {
        if (!bleServiceBound) return
        try {
            carContext.unbindService(bleConnection)
        } catch (_: Exception) {
        } finally {
            bleServiceBound = false
            bleService = null
        }
    }

    companion object {
        private const val TAG = "VagcanCarSession"
    }
}
