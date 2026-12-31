package dev.vagcan.dash.car

import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

class VagcanCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator {
        // Phase 6 PoC / sideload gate (T-06-01): accept DHU and Android Auto hosts without Play
        // allowlist friction. This PoC renders only synthetic animation with zero BLE, network,
        // PII, or vehicle-bus access. Phase 9/10 will evaluate tightening host validation.
        return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
    }

    override fun onCreateSession(): Session = VagcanCarSession()
}
