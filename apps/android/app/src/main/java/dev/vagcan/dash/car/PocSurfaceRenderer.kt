package dev.vagcan.dash.car

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Surface
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import java.util.Locale
import java.util.concurrent.locks.LockSupport
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class PocSurfaceRenderer : SurfaceCallback {
    private val surfaceLock = Any()
    private var surface: Surface? = null
    private var width: Int = 0
    private var height: Int = 0
    private var dpi: Int = 0
    private var visibleArea: Rect? = null
    private var stableArea: Rect? = null

    private var useHardwareCanvas: Boolean = true
    private var hwCanvasEverSucceeded: Boolean = false

    @Volatile
    private var running: Boolean = false
    private var renderThread: Thread? = null

    private val fpsTracker = FpsTracker()

    // Reusable drawing primitives (render thread only, accessed under surfaceLock)
    private val ringBounds = RectF()
    private val safeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1F2A37")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dotGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3338BDF8")
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        style = Paint.Style.FILL
    }
    private val pulseTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val pulseBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val fpsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val dimsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
    }

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        stopRenderThread()
        synchronized(surfaceLock) {
            surface?.release()
            surface = surfaceContainer.surface
            width = surfaceContainer.width
            height = surfaceContainer.height
            dpi = surfaceContainer.dpi
            visibleArea = null
            stableArea = null
            useHardwareCanvas = true
            hwCanvasEverSucceeded = false
            fpsTracker.reset()
        }
        if (surfaceContainer.surface != null && surfaceContainer.width > 0 && surfaceContainer.height > 0) {
            startRenderThread()
        }
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        synchronized(surfaceLock) {
            this.visibleArea = Rect(visibleArea)
        }
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        synchronized(surfaceLock) {
            this.stableArea = Rect(stableArea)
        }
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        release()
    }

    fun release() {
        stopRenderThread()
        synchronized(surfaceLock) {
            surface?.release()
            surface = null
            width = 0
            height = 0
            dpi = 0
            visibleArea = null
            stableArea = null
        }
    }

    private fun startRenderThread() {
        running = true
        val startNs = System.nanoTime()
        renderThread = Thread({
            val framePeriodNs = 16_666_667L // 60 fps target
            while (running) {
                val frameStartNs = System.nanoTime()
                val ok = drawFrame(frameStartNs, startNs)
                if (!ok) break
                val elapsedNs = System.nanoTime() - frameStartNs
                val sleepNs = framePeriodNs - elapsedNs
                if (sleepNs > 0L && running) {
                    LockSupport.parkNanos(sleepNs)
                }
            }
        }, "vagcan-aa-render").apply {
            isDaemon = true
            start()
        }
    }

    private fun stopRenderThread() {
        running = false
        val thread = renderThread
        renderThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            thread.interrupt()
            try {
                thread.join(500L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun drawFrame(nowNs: Long, startNs: Long): Boolean {
        synchronized(surfaceLock) {
            val s = surface ?: return false
            if (!s.isValid) return false

            var canvas: Canvas? = null
            try {
                canvas = lockBestCanvas(s) ?: return false
                val fps = fpsTracker.onFrame(nowNs)
                val elapsedSec = (nowNs - startNs) / 1_000_000_000f
                val safeRect = stableArea?.takeIf { !it.isEmpty }
                    ?: visibleArea?.takeIf { !it.isEmpty }
                    ?: Rect(0, 0, canvas.width, canvas.height)
                renderPocScene(
                    canvas = canvas,
                    safeRect = safeRect,
                    surfaceWidth = width,
                    surfaceHeight = height,
                    surfaceDpi = dpi,
                    fps = fps,
                    isHardware = useHardwareCanvas,
                    elapsedSec = elapsedSec,
                )
            } catch (_: IllegalArgumentException) {
                return false
            } catch (_: IllegalStateException) {
                return false
            } finally {
                if (canvas != null) {
                    try {
                        s.unlockCanvasAndPost(canvas)
                    } catch (_: IllegalArgumentException) {
                        // Surface torn down concurrently by host
                    } catch (_: IllegalStateException) {
                        // Surface torn down concurrently by host
                    }
                }
            }
            return true
        }
    }

    private fun lockBestCanvas(s: Surface): Canvas? {
        if (useHardwareCanvas) {
            try {
                val c = s.lockHardwareCanvas()
                hwCanvasEverSucceeded = true
                return c
            } catch (_: UnsupportedOperationException) {
                if (hwCanvasEverSucceeded || !s.isValid) return null
                useHardwareCanvas = false
            } catch (_: IllegalStateException) {
                if (hwCanvasEverSucceeded || !s.isValid) return null
                useHardwareCanvas = false
            } catch (_: Surface.OutOfResourcesException) {
                if (hwCanvasEverSucceeded || !s.isValid) return null
                useHardwareCanvas = false
            }
        }
        return if (s.isValid) s.lockCanvas(null) else null
    }

    private fun renderPocScene(
        canvas: Canvas,
        safeRect: Rect,
        surfaceWidth: Int,
        surfaceHeight: Int,
        surfaceDpi: Int,
        fps: Double,
        isHardware: Boolean,
        elapsedSec: Float,
    ) {
        // Repaint full surface every frame (projection buffers are not preserved).
        canvas.drawColor(BG_COLOR)

        val safeW = safeRect.width().toFloat()
        val safeH = safeRect.height().toFloat()
        if (safeW <= 0f || safeH <= 0f) return

        // Subtle inset outline visualizing Android Auto safe area.
        canvas.drawRect(
            safeRect.left + 1f,
            safeRect.top + 1f,
            safeRect.right - 1f,
            safeRect.bottom - 1f,
            safeBorderPaint,
        )

        val cx = safeRect.exactCenterX()
        val cy = safeRect.exactCenterY()
        val unit = min(safeW, safeH)
        val radius = unit * 0.34f
        val stroke = (unit * 0.022f).coerceAtLeast(3f)

        trackPaint.strokeWidth = stroke
        sweepPaint.strokeWidth = stroke

        ringBounds.set(cx - radius, cy - radius, cx + radius, cy + radius)
        canvas.drawCircle(cx, cy, radius, trackPaint)

        // Smooth continuous rotation (~0.45 rev/s) + gentle sweep modulation.
        val startDeg = (elapsedSec * 162f) % 360f
        val sweepDeg = 105f + 25f * sin(elapsedSec * 2.0f)
        canvas.drawArc(ringBounds, startDeg, sweepDeg, false, sweepPaint)

        // Orbiting head dot on leading edge of the arc.
        val leadRad = ((startDeg + sweepDeg) * PI / 180.0)
        val dotX = cx + (radius * cos(leadRad)).toFloat()
        val dotY = cy + (radius * sin(leadRad)).toFloat()
        canvas.drawCircle(dotX, dotY, stroke * 1.45f, dotGlowPaint)
        canvas.drawCircle(dotX, dotY, stroke * 0.7f, dotPaint)

        // Subtle horizon pulse line below the ring to make frame pacing immediately visible.
        val barHalfW = (safeW * 0.22f).coerceAtMost(radius * 1.15f)
        val barY = cy + radius + stroke * 2.2f
        if (barY + stroke < safeRect.bottom) {
            val pulseStroke = (stroke * 0.45f).coerceAtLeast(2f)
            pulseTrackPaint.strokeWidth = pulseStroke
            pulseBarPaint.strokeWidth = pulseStroke
            canvas.drawLine(cx - barHalfW, barY, cx + barHalfW, barY, pulseTrackPaint)
            val phase = sin(elapsedSec * 3.1415927f)
            val segHalfW = barHalfW * 0.22f
            val segCenter = cx + phase * (barHalfW - segHalfW)
            canvas.drawLine(segCenter - segHalfW, barY, segCenter + segHalfW, barY, pulseBarPaint)
        }

        // Centered typography: brand title, live FPS + HW/SW mode, head-unit resolution.
        titlePaint.textSize = (unit * 0.095f).coerceIn(22f, 72f)
        fpsPaint.textSize = (unit * 0.068f).coerceIn(16f, 52f)
        dimsPaint.textSize = (unit * 0.044f).coerceIn(13f, 32f)

        val titleBaseline = cy - unit * 0.055f
        val fpsBaseline = cy + unit * 0.055f
        val dimsBaseline = cy + unit * 0.14f

        canvas.drawText("vagcan", cx, titleBaseline, titlePaint)
        canvas.drawText(formatFpsLabel(fps, isHardware), cx, fpsBaseline, fpsPaint)
        canvas.drawText(
            formatResolutionLabel(surfaceWidth, surfaceHeight, surfaceDpi),
            cx,
            dimsBaseline,
            dimsPaint,
        )
    }

    companion object {
        private const val BG_COLOR: Int = 0xFF0B0F14.toInt()

        fun formatResolutionLabel(width: Int, height: Int, dpi: Int): String =
            if (dpi > 0) {
                "$width × $height · $dpi dpi"
            } else {
                "$width × $height"
            }

        fun formatFpsLabel(fps: Double, isHardware: Boolean): String {
            val mode = if (isHardware) "HW" else "SW"
            return String.format(Locale.US, "%.1f FPS · %s", fps, mode)
        }
    }
}
