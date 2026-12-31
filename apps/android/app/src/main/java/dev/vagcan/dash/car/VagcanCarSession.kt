package dev.vagcan.dash.car

import android.content.Intent
import androidx.car.app.AppManager
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

class VagcanCarSession : Session() {
    private var renderer: PocSurfaceRenderer? = null

    override fun onCreateScreen(intent: Intent): Screen {
        val surfaceRenderer = PocSurfaceRenderer()
        renderer = surfaceRenderer

        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                carContext.getCarService(AppManager::class.java)
                    .setSurfaceCallback(surfaceRenderer)
            }

            override fun onDestroy(owner: LifecycleOwner) {
                carContext.getCarService(AppManager::class.java)
                    .setSurfaceCallback(null)
                surfaceRenderer.release()
                renderer = null
            }
        })

        return PocNavigationScreen(carContext)
    }
}
