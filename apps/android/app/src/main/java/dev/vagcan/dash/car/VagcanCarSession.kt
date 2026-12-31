package dev.vagcan.dash.car

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import androidx.car.app.AppManager
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dev.vagcan.dash.VagcanApp
import dev.vagcan.dash.ble.BleConnectionState
import dev.vagcan.dash.ble.BleTelemetryService
import dev.vagcan.dash.ble.ClientSource

class VagcanCarSession : Session() {
    private var renderer: PocSurfaceRenderer? = null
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
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bleService = null
        }
    }

    override fun onCreateScreen(intent: Intent): Screen {
        val surfaceRenderer = PocSurfaceRenderer()
        renderer = surfaceRenderer

        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                carContext.getCarService(AppManager::class.java)
                    .setSurfaceCallback(surfaceRenderer)
            }

            override fun onStart(owner: LifecycleOwner) {
                val app = VagcanApp.from(carContext)
                bindBleServiceSafely()
                app.idleLeaseController.acquire(ClientSource.ANDROID_AUTO)
            }

            override fun onStop(owner: LifecycleOwner) {
                val app = VagcanApp.from(carContext)
                app.idleLeaseController.release(ClientSource.ANDROID_AUTO)
                unbindBleServiceSafely()
            }

            override fun onDestroy(owner: LifecycleOwner) {
                val app = VagcanApp.from(carContext)
                app.idleLeaseController.release(ClientSource.ANDROID_AUTO)
                unbindBleServiceSafely()
                carContext.getCarService(AppManager::class.java)
                    .setSurfaceCallback(null)
                surfaceRenderer.release()
                renderer = null
            }
        })

        return PocNavigationScreen(carContext)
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
