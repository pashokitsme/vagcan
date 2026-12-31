package dev.vagcan.dash.car

import android.annotation.SuppressLint
import android.content.pm.ApplicationInfo
import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

class VagcanCarAppService : CarAppService() {
    @SuppressLint("PrivateResource")
    override fun createHostValidator(): HostValidator {
        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return if (isDebuggable) {
            // Debuggable builds allow Desktop Head Unit (DHU 2.0) and local Pixel sideloading
            // without Play Store host allowlist friction.
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            // Non-debuggable release builds pin the official Android Auto host allowlist (T-10-05).
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }
    }

    override fun onCreateSession(): Session = VagcanCarSession()
}
