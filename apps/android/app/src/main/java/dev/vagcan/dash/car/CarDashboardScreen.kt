package dev.vagcan.dash.car

import androidx.annotation.DrawableRes
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import dev.vagcan.dash.R

/**
 * Callback bundle invoked by [CarDashboardScreen]'s 4-action [ActionStrip].
 * Strictly read-only: exposes zero UDS write, coding, or fault-clearing callbacks.
 */
data class CarDashboardCallbacks(
    val onPrevPage: () -> Unit = {},
    val onNextPage: () -> Unit = {},
    val onDismissAlarm: () -> Unit = {},
    val onReturnToTelemetry: () -> Unit = {},
    val onToggleStopwatch: () -> Unit = {},
    val onResetStopwatch: () -> Unit = {},
    val onToggleFaults: () -> Unit = {},
    val onRescanFaults: () -> Unit = {},
    val onNextFaultPage: () -> Unit = {},
)

/**
 * Android Auto [Screen] returning a [NavigationTemplate] with a strictly bounded 4-button
 * [ActionStrip] across Telemetry, Stopwatch (`0–100`), and Read-Only Faults modes.
 */
class CarDashboardScreen(
    carContext: CarContext,
    private val controller: CarDashboardController,
) : Screen(carContext) {

    private val callbacks = CarDashboardCallbacks(
        onPrevPage = controller::prevPage,
        onNextPage = controller::nextPage,
        onDismissAlarm = controller::dismissAlarm,
        onReturnToTelemetry = controller::returnToTelemetry,
        onToggleStopwatch = controller::toggleStopwatch,
        onResetStopwatch = controller::resetStopwatch,
        onToggleFaults = controller::toggleFaults,
        onRescanFaults = controller::rescanFaults,
        onNextFaultPage = controller::nextFaultPage,
    )

    override fun onGetTemplate(): Template = buildDashboardTemplate(
        signature = controller.state.value.templateSignature,
        carAppApiLevel = carContext.carAppApiLevel,
        iconProvider = { resId ->
            CarIcon.Builder(IconCompat.createWithResource(carContext, resId)).build()
        },
        callbacks = callbacks,
    )

    companion object {
        const val LABEL_PREV = "Prev"
        const val LABEL_NEXT = "Next"
        const val LABEL_DISMISS = "Dismiss"
        const val LABEL_DASH = "Dash"
        const val LABEL_RESET = "Reset"
        const val LABEL_STOPWATCH = "0\u2013100"
        const val LABEL_FAULTS = "Faults"
        const val LABEL_SCAN = "Scan"
        const val LABEL_MORE = "More"

        /**
         * Pure template builder verified by JVM unit tests without an Android runtime.
         *
         * Enforces `androidx.car.app` `ACTIONS_CONSTRAINTS_NAVIGATION` invariants across every
         * mode (`1..4` actions, `<= 1` `FLAG_PRIMARY`, zero `Action.APP_ICON`, zero write/clear
         * controls) and guards `@RequiresCarApi(4)` / `@RequiresCarApi(5)` calls by
         * [carAppApiLevel] so `minCarApiLevel = 1` stays crash-safe on older hosts.
         */
        fun buildDashboardTemplate(
            signature: CarTemplateSignature,
            carAppApiLevel: Int = 5,
            iconProvider: (Int) -> CarIcon? = { null },
            callbacks: CarDashboardCallbacks = CarDashboardCallbacks(),
        ): NavigationTemplate {
            val stripBuilder = ActionStrip.Builder()
            val canCyclePages = signature.pageCount > 1

            when (signature.mode) {
                CarDashboardMode.TELEMETRY -> {
                    if (signature.hasActiveAlarm) {
                        stripBuilder.addAction(
                            buildAction(
                                title = LABEL_DISMISS,
                                iconRes = null,
                                primary = true,
                                enabled = true,
                                carAppApiLevel = carAppApiLevel,
                                iconProvider = iconProvider,
                                onClick = callbacks.onDismissAlarm,
                            ),
                        )
                    } else {
                        stripBuilder.addAction(
                            buildIconOnlyAction(
                                fallbackTitle = LABEL_PREV,
                                iconRes = R.drawable.ic_car_prev,
                                enabled = canCyclePages,
                                carAppApiLevel = carAppApiLevel,
                                iconProvider = iconProvider,
                                onClick = {
                                    if (canCyclePages) callbacks.onPrevPage()
                                },
                            ),
                        )
                    }

                    stripBuilder.addAction(
                        buildIconOnlyAction(
                            fallbackTitle = LABEL_NEXT,
                            iconRes = R.drawable.ic_car_next,
                            enabled = canCyclePages,
                            carAppApiLevel = carAppApiLevel,
                            iconProvider = iconProvider,
                            onClick = {
                                if (canCyclePages) callbacks.onNextPage()
                            },
                        ),
                    )
                    stripBuilder.addAction(
                        buildAction(
                            title = LABEL_STOPWATCH,
                            iconRes = R.drawable.ic_car_stopwatch,
                            primary = false,
                            enabled = true,
                            carAppApiLevel = carAppApiLevel,
                            iconProvider = iconProvider,
                            onClick = callbacks.onToggleStopwatch,
                        ),
                    )
                    stripBuilder.addAction(
                        buildAction(
                            title = LABEL_FAULTS,
                            iconRes = R.drawable.ic_car_faults,
                            primary = false,
                            enabled = true,
                            carAppApiLevel = carAppApiLevel,
                            iconProvider = iconProvider,
                            onClick = callbacks.onToggleFaults,
                        ),
                    )
                }

                CarDashboardMode.STOPWATCH -> {
                    stripBuilder.addAction(
                        buildAction(
                            title = LABEL_DASH,
                            iconRes = R.drawable.ic_car_dashboard,
                            primary = false,
                            enabled = true,
                            carAppApiLevel = carAppApiLevel,
                            iconProvider = iconProvider,
                            onClick = callbacks.onReturnToTelemetry,
                        ),
                    )
                    stripBuilder.addAction(
                        buildAction(
                            title = LABEL_RESET,
                            iconRes = R.drawable.ic_car_reset,
                            primary = false,
                            enabled = true,
                            carAppApiLevel = carAppApiLevel,
                            iconProvider = iconProvider,
                            onClick = callbacks.onResetStopwatch,
                        ),
                    )
                    stripBuilder.addAction(
                        buildAction(
                            title = LABEL_STOPWATCH,
                            iconRes = R.drawable.ic_car_stopwatch,
                            primary = true,
                            enabled = true,
                            carAppApiLevel = carAppApiLevel,
                            iconProvider = iconProvider,
                            onClick = callbacks.onToggleStopwatch,
                        ),
                    )
                    stripBuilder.addAction(
                        buildAction(
                            title = LABEL_FAULTS,
                            iconRes = R.drawable.ic_car_faults,
                            primary = false,
                            enabled = true,
                            carAppApiLevel = carAppApiLevel,
                            iconProvider = iconProvider,
                            onClick = callbacks.onToggleFaults,
                        ),
                    )
                }

                CarDashboardMode.FAULTS -> {
                    val canScan = signature.isConnected && !signature.faultScanning
                    stripBuilder.addAction(
                        buildAction(
                            title = LABEL_DASH,
                            iconRes = R.drawable.ic_car_dashboard,
                            primary = false,
                            enabled = true,
                            carAppApiLevel = carAppApiLevel,
                            iconProvider = iconProvider,
                            onClick = callbacks.onReturnToTelemetry,
                        ),
                    )
                    stripBuilder.addAction(
                        buildAction(
                            title = LABEL_SCAN,
                            iconRes = R.drawable.ic_car_refresh,
                            primary = false,
                            enabled = canScan,
                            carAppApiLevel = carAppApiLevel,
                            iconProvider = iconProvider,
                            onClick = {
                                if (canScan) callbacks.onRescanFaults()
                            },
                        ),
                    )
                    if (signature.faultPageCount > 1) {
                        stripBuilder.addAction(
                            buildAction(
                                title = LABEL_MORE,
                                iconRes = R.drawable.ic_car_next,
                                primary = false,
                                enabled = true,
                                carAppApiLevel = carAppApiLevel,
                                iconProvider = iconProvider,
                                onClick = callbacks.onNextFaultPage,
                            ),
                        )
                    } else {
                        stripBuilder.addAction(
                            buildAction(
                                title = LABEL_STOPWATCH,
                                iconRes = R.drawable.ic_car_stopwatch,
                                primary = false,
                                enabled = true,
                                carAppApiLevel = carAppApiLevel,
                                iconProvider = iconProvider,
                                onClick = callbacks.onToggleStopwatch,
                            ),
                        )
                    }
                    stripBuilder.addAction(
                        buildAction(
                            title = LABEL_FAULTS,
                            iconRes = R.drawable.ic_car_faults,
                            primary = true,
                            enabled = true,
                            carAppApiLevel = carAppApiLevel,
                            iconProvider = iconProvider,
                            onClick = callbacks.onToggleFaults,
                        ),
                    )
                }
            }

            return NavigationTemplate.Builder()
                .setActionStrip(stripBuilder.build())
                .build()
        }

        private fun buildIconOnlyAction(
            fallbackTitle: String,
            @DrawableRes iconRes: Int,
            enabled: Boolean,
            carAppApiLevel: Int,
            iconProvider: (Int) -> CarIcon?,
            onClick: () -> Unit,
        ): Action {
            val builder = Action.Builder()
            val icon = iconProvider(iconRes)
            if (icon != null) {
                builder.setIcon(icon)
            } else {
                // Pure-JVM unit tests supply a null iconProvider; attach compact fallback text
                // so Action.Builder.build() satisfies its title-or-icon invariant.
                builder.setTitle(fallbackTitle)
            }
            if (carAppApiLevel >= 5) {
                builder.setEnabled(enabled)
            }
            builder.setOnClickListener(onClick)
            return builder.build()
        }

        private fun buildAction(
            title: String,
            @DrawableRes iconRes: Int?,
            primary: Boolean,
            enabled: Boolean,
            carAppApiLevel: Int,
            iconProvider: (Int) -> CarIcon?,
            onClick: () -> Unit,
        ): Action {
            val builder = Action.Builder().setTitle(title)
            if (iconRes != null) {
                iconProvider(iconRes)?.let { builder.setIcon(it) }
            }
            if (primary && carAppApiLevel >= 4) {
                builder.setFlags(Action.FLAG_PRIMARY)
            }
            if (carAppApiLevel >= 5) {
                builder.setEnabled(enabled)
            }
            builder.setOnClickListener(onClick)
            return builder.build()
        }
    }
}
