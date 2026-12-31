package dev.vagcan.dash.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate

class PocNavigationScreen(carContext: CarContext) : Screen(carContext) {
    override fun onGetTemplate(): Template = buildPocTemplate()

    companion object {
        fun buildPocTemplate(): NavigationTemplate {
            // NavigationTemplate.Builder.build() throws IllegalStateException if actionStrip is
            // omitted, and ActionStrip.Builder.build() throws if empty. Use one minimal no-op
            // custom action (never Action.APP_ICON); Android Auto auto-hides the strip after ~10 s.
            val minimalStrip = ActionStrip.Builder()
                .addAction(
                    Action.Builder()
                        .setTitle("vagcan")
                        .setOnClickListener { /* PoC no-op */ }
                        .build(),
                )
                .build()

            return NavigationTemplate.Builder()
                .setActionStrip(minimalStrip)
                .build()
        }
    }
}
