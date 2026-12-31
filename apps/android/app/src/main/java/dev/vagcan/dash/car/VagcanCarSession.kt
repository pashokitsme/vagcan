package dev.vagcan.dash.car

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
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
import dev.vagcan.dash.car.ui.CarDashboardRoot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

class VagcanCarSession : Session() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controller: CarDashboardController? = null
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

        val hostActions = object : CarHostActions {
            override fun cycleActivePage(delta: Int) {
                app.cycleActivePage(delta)
                bleService?.triggerApplySubscriptions()
            }

            override fun setStopwatchTimingSubscription(desired: DesiredSubscription?) {
                val bound = bleService
                app.setStopwatchTimingSubscription(
                    desired = desired,
                    notifyViaIntent = (bound == null),
                )
                bound?.triggerApplySubscriptions()
            }

            override fun triggerFaultScan(includeAllStatus: Boolean) {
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
            telemetryState = app.telemetryStore.state,
            readingEvents = app.telemetryStore.readingEvents,
            dashboardConfig = app.dashboardConfig,
            activeProfile = app.activeProfile,
            hostActions = hostActions,
        )
        controller = sessionController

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
                sessionController.onSessionStopped()
                sessionController.close()
                controller = null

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
