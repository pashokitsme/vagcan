package dev.vagcan.dash.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.content.ContextCompat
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
        onPrevPage = {
            Log.i(TAG, "ActionStrip tap: Prev")
            controller.prevPage()
        },
        onNextPage = {
            Log.i(TAG, "ActionStrip tap: Next")
            controller.nextPage()
        },
        onDismissAlarm = {
            Log.i(TAG, "ActionStrip tap: Dismiss")
            controller.dismissAlarm()
        },
        onReturnToTelemetry = {
            Log.i(TAG, "ActionStrip tap: Back -> Telemetry")
            controller.returnToTelemetry()
        },
        onToggleStopwatch = {
            Log.i(TAG, "ActionStrip tap: 0-100")
            controller.toggleStopwatch()
        },
        onResetStopwatch = {
            Log.i(TAG, "ActionStrip tap: Reset Stopwatch")
            controller.resetStopwatch()
        },
        onToggleFaults = {
            Log.i(TAG, "ActionStrip tap: Faults")
            controller.toggleFaults()
        },
        onRescanFaults = {
            Log.i(TAG, "ActionStrip tap: Scan Faults")
            controller.rescanFaults()
        },
        onNextFaultPage = {
            Log.i(TAG, "ActionStrip tap: Next Fault Page")
            controller.nextFaultPage()
        },
    )

    private val iconCache = HashMap<Int, CarIcon>()

    override fun onGetTemplate(): Template {
        val sig = controller.state.value.templateSignature
        Log.i(TAG, "onGetTemplate mode=${sig.mode} pages=${sig.pageCount} faultPages=${sig.faultPageCount}")
        return buildDashboardTemplate(
            signature = sig,
            carAppApiLevel = carContext.carAppApiLevel,
            iconProvider = ::loadBitmapCarIcon,
            callbacks = callbacks,
        )
    }

    /**
     * Renders vector drawables to explicit ARGB bitmaps (`IconCompat.createWithBitmap`) instead of
     * `IconCompat.createWithResource` so Android Auto's host icon cache can never serve stale
     * shifted icons when `R.drawable.*` integer IDs change across APK updates.
     */
    private fun loadBitmapCarIcon(@DrawableRes resId: Int): CarIcon {
        return iconCache.getOrPut(resId) {
            val drawable = ContextCompat.getDrawable(carContext, resId)
                ?: return@getOrPut CarIcon.Builder(IconCompat.createWithResource(carContext, resId)).build()
            val sizePx = ICON_BITMAP_PX
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, sizePx, sizePx)
            drawable.draw(canvas)
            CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
        }
    }

    companion object {
        private const val TAG = "VagcanCarScreen"
        private const val ICON_BITMAP_PX = 64
        const val LABEL_PREV = "Prev"
        const val LABEL_NEXT = "Next"
        const val LABEL_BACK = "Back"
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
                }

                CarDashboardMode.STOPWATCH -> {
                    stripBuilder.addAction(
                        buildIconOnlyAction(
                            fallbackTitle = LABEL_BACK,
                            iconRes = R.drawable.ic_car_back,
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
                        buildIconOnlyAction(
                            fallbackTitle = LABEL_BACK,
                            iconRes = R.drawable.ic_car_back,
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
                            enabled = true,
                            carAppApiLevel = carAppApiLevel,
                            iconProvider = iconProvider,
                            onClick = {
                                if (canScan) callbacks.onRescanFaults()
                            },
                        ),
                    )
                    if (signature.faultPageCount > 1) {
                        stripBuilder.addAction(
                            buildIconOnlyAction(
                                fallbackTitle = LABEL_MORE,
                                iconRes = R.drawable.ic_car_next,
                                enabled = true,
                                carAppApiLevel = carAppApiLevel,
                                iconProvider = iconProvider,
                                onClick = callbacks.onNextFaultPage,
                            ),
                        )
                    }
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
