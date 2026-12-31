package dev.vagcan.dash.car

import android.content.Intent
import androidx.car.app.Screen
import androidx.car.app.Session

class VagcanCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen = PocNavigationScreen(carContext)
}
