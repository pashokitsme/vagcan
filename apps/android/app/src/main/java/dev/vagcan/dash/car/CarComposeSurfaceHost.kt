package dev.vagcan.dash.car

import android.app.Presentation
import android.content.Context
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.vagcan.dash.R
import dev.vagcan.dash.ui.theme.VagcanTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android Auto [SurfaceCallback] hosting Jetpack Compose on a private [VirtualDisplay] +
 * themed [Presentation] with a dedicated per-surface [SurfaceLifecycleOwner].
 *
 * Guarantees:
 * - Strict main-thread execution across every lifecycle callback and [release]
 * - Private presentation flags (`VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY | VIRTUAL_DISPLAY_FLAG_PRESENTATION`)
 * - Sanitized DPI (`> 0`) and `ContextThemeWrapper` display-context fallback if direct
 *   `Presentation(carContext, ...)` construction or show fails
 * - All 4 `ViewTree*Owner` attachments on BOTH `window.decorView` and `ComposeView` with
 *   [ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed]
 * - Deterministic teardown (`owner.destroy() -> presentation.dismiss() -> virtualDisplay.release()`)
 *   without ever releasing the Android Auto host-owned [android.view.Surface]
 */
class CarComposeSurfaceHost(
    private val carContext: CarContext,
    private val content: @Composable (viewport: StateFlow<SurfaceViewport>) -> Unit,
) : SurfaceCallback {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _viewportFlow = MutableStateFlow(SurfaceViewport())
    val viewportFlow: StateFlow<SurfaceViewport> = _viewportFlow.asStateFlow()

    private var activeSurface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var lifecycleOwner: SurfaceLifecycleOwner? = null

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        runOnMain {
            attachSurfaceOnMain(surfaceContainer)
        }
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        val mapped = IntRect(
            left = visibleArea.left,
            top = visibleArea.top,
            right = visibleArea.right,
            bottom = visibleArea.bottom,
        )
        runOnMain {
            _viewportFlow.value = _viewportFlow.value.copy(visibleArea = mapped)
        }
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        val mapped = IntRect(
            left = stableArea.left,
            top = stableArea.top,
            right = stableArea.right,
            bottom = stableArea.bottom,
        )
        runOnMain {
            _viewportFlow.value = _viewportFlow.value.copy(stableArea = mapped)
        }
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        val destroyedSurface = surfaceContainer.surface
        runOnMain {
            if (destroyedSurface != null && activeSurface != null && activeSurface !== destroyedSurface) {
                return@runOnMain
            }
            teardownSurfaceOnMain()
        }
    }

    fun release() {
        runOnMain {
            teardownSurfaceOnMain()
        }
    }

    private fun attachSurfaceOnMain(surfaceContainer: SurfaceContainer) {
        val surface = surfaceContainer.surface
        val width = surfaceContainer.width
        val height = surfaceContainer.height
        if (surface == null || width <= 0 || height <= 0) {
            Log.w(TAG, "Ignoring invalid SurfaceContainer (surface=${surface != null}, ${width}x$height)")
            return
        }

        val safeDpi = (
            surfaceContainer.dpi.takeIf { it > 0 }
                ?: carContext.resources.displayMetrics.densityDpi
            ).coerceAtLeast(DEFAULT_DPI)
        Log.i(TAG, "Attaching Compose surface ${width}x$height rawDpi=${surfaceContainer.dpi} safeDpi=$safeDpi")

        val prev = _viewportFlow.value
        val dimensionsChanged = prev.widthPx != width || prev.heightPx != height
        _viewportFlow.value = SurfaceViewport(
            widthPx = width,
            heightPx = height,
            dpi = safeDpi,
            visibleArea = if (dimensionsChanged) null else prev.visibleArea,
            stableArea = if (dimensionsChanged) null else prev.stableArea,
        )

        // Cleanly tear down any prior display/presentation before recreating (e.g. Coolwalk resize).
        teardownSurfaceOnMain()

        val displayManager = carContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        if (displayManager == null) {
            Log.w(TAG, "DisplayManager unavailable; cannot attach Compose surface")
            return
        }

        var createdDisplay: VirtualDisplay? = null
        var createdOwner: SurfaceLifecycleOwner? = null
        var createdPresentation: Presentation? = null

        try {
            createdDisplay = displayManager.createVirtualDisplay(
                VIRTUAL_DISPLAY_NAME,
                width,
                height,
                safeDpi,
                surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION,
            )
            if (createdDisplay == null) {
                Log.w(TAG, "createVirtualDisplay returned null for ${width}x$height@$safeDpi")
                return
            }

            createdOwner = SurfaceLifecycleOwner().apply { start() }
            createdPresentation = createAndShowPresentation(
                display = createdDisplay.display,
                owner = createdOwner,
            )

            activeSurface = surface
            virtualDisplay = createdDisplay
            lifecycleOwner = createdOwner
            presentation = createdPresentation
        } catch (e: Exception) {
            Log.w(TAG, "Failed to host Compose Presentation on Android Auto surface", e)
            runCatching { createdOwner?.destroy() }
            runCatching { createdPresentation?.dismiss() }
            runCatching { createdDisplay?.release() }
        }
    }

    private fun createAndShowPresentation(
        display: Display,
        owner: SurfaceLifecycleOwner,
    ): Presentation {
        return try {
            buildAndShowPresentation(
                presentationContext = carContext,
                display = display,
                owner = owner,
            )
        } catch (primaryErr: Exception) {
            if (primaryErr !is WindowManager.BadTokenException && primaryErr !is IllegalStateException) {
                throw primaryErr
            }
            Log.w(TAG, "Primary Presentation(carContext) failed; retrying with display-scoped ContextThemeWrapper", primaryErr)
            val fallbackContext = ContextThemeWrapper(
                carContext.createDisplayContext(display),
                R.style.Theme_Vagcan,
            )
            buildAndShowPresentation(
                presentationContext = fallbackContext,
                display = display,
                owner = owner,
            )
        }
    }

    private fun buildAndShowPresentation(
        presentationContext: Context,
        display: Display,
        owner: SurfaceLifecycleOwner,
    ): Presentation {
        val pres = Presentation(presentationContext, display, R.style.Theme_Vagcan)
        val composeView = ComposeView(pres.context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            attachViewTreeOwners(this, owner)
            setContent {
                val baseDensity = LocalDensity.current
                // Keep head-unit typography deterministic regardless of phone accessibility fontScale.
                CompositionLocalProvider(
                    LocalDensity provides Density(density = baseDensity.density, fontScale = 1f),
                ) {
                    VagcanTheme(carSurface = true) {
                        content(viewportFlow)
                    }
                }
            }
        }

        pres.window?.let { win ->
            win.setBackgroundDrawable(CANVAS_ARGB.toDrawable())
            win.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            attachViewTreeOwners(win.decorView, owner)
        }
        try {
            pres.setContentView(composeView)
            // Re-assert ViewTree owners on decorView after setContentView ensures decor tree is initialized.
            pres.window?.decorView?.let { attachViewTreeOwners(it, owner) }
            pres.show()
            return pres
        } catch (e: Exception) {
            runCatching { pres.dismiss() }
            throw e
        }
    }

    private fun attachViewTreeOwners(view: View, owner: SurfaceLifecycleOwner) {
        view.setViewTreeLifecycleOwner(owner)
        view.setViewTreeSavedStateRegistryOwner(owner)
        view.setViewTreeViewModelStoreOwner(owner)
        view.setViewTreeOnBackPressedDispatcherOwner(owner)
    }

    private fun teardownSurfaceOnMain() {
        val owner = lifecycleOwner
        val pres = presentation
        val vd = virtualDisplay

        activeSurface = null
        lifecycleOwner = null
        presentation = null
        virtualDisplay = null

        // Deterministic teardown order: dispose Compose composition first, then dismiss window,
        // then release VirtualDisplay. Never release the host-owned SurfaceContainer.surface.
        if (owner != null) {
            runCatching { owner.destroy() }
        }
        if (pres != null) {
            runCatching { pres.dismiss() }
        }
        if (vd != null) {
            runCatching { vd.release() }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    /**
     * Per-surface AndroidX owner graph satisfying Jetpack Compose `WindowRecomposer` inside
     * an Android Auto [Presentation].
     */
    private class SurfaceLifecycleOwner :
        LifecycleOwner,
        SavedStateRegistryOwner,
        ViewModelStoreOwner,
        OnBackPressedDispatcherOwner {

        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateController = SavedStateRegistryController.create(this)
        private val store = ViewModelStore()
        private val backDispatcher = OnBackPressedDispatcher()

        private var started = false
        private var destroyed = false

        override val lifecycle: Lifecycle
            get() = lifecycleRegistry

        override val savedStateRegistry: SavedStateRegistry
            get() = savedStateController.savedStateRegistry

        override val viewModelStore: ViewModelStore
            get() = store

        override val onBackPressedDispatcher: OnBackPressedDispatcher
            get() = backDispatcher

        fun start() {
            if (started || destroyed) return
            started = true
            savedStateController.performAttach()
            savedStateController.performRestore(null)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }

        fun destroy() {
            if (destroyed) return
            destroyed = true
            if (started) {
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            }
            store.clear()
        }
    }

    companion object {
        private const val TAG = "CarComposeSurfaceHost"
        private const val VIRTUAL_DISPLAY_NAME = "vagcan-aa-compose"
        private const val DEFAULT_DPI = 160
        private const val CANVAS_ARGB = 0xFF000000.toInt()
    }
}
