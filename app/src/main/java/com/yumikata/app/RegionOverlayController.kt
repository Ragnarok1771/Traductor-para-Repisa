package com.yumikata.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.WindowManager
import com.yumikata.app.overlay.OverlayEnvironment
import com.yumikata.app.overlay.OverlayHost
import com.yumikata.app.overlay.OverlayPlacement
import com.yumikata.app.overlay.OwnWindows
import com.yumikata.app.ui.RegionDragView
import com.yumikata.app.ui.RegionEditorChrome
import com.yumikata.app.ui.RegionEditorControls

/**
 * Ventanas de región sobre el juego: el editor (elegir la zona que se lee o
 * añadir una zona que nunca se lee) y el destello que marca la zona activa.
 */
class RegionOverlayController(
    private val context: Context,
    private val overlayHost: OverlayHost,
    private val hideTranslationOverlay: () -> Unit,
) {
    enum class Mode { CAPTURE, EXCLUDE }

    private var dragView: RegionDragView? = null
    private var regionEditorBar: View? = null
    private var regionEditorLabel: View? = null
    private var regionIndicatorView: View? = null
    private val regionIndicatorHandler = Handler(Looper.getMainLooper())

    val isRegionEditorActive: Boolean get() = dragView != null

    /** Destello breve del borde de [region]; nada si es toda la pantalla. */
    fun showRegionIndicator(display: Display, region: RegionEntry) {
        hideRegionIndicator()
        if (region.isFullScreen) return
        val ctx = context.createDisplayContext(display)
        val wm = OwnWindows.manager(ctx) ?: return
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = overlayThemedContext(context).themeColor(R.attr.ptAccent)
            style = Paint.Style.STROKE
            strokeWidth = 3f * ctx.resources.displayMetrics.density
        }
        val view = object : View(ctx) {
            override fun onDraw(canvas: Canvas) {
                canvas.drawRect(
                    width * region.left, height * region.top, width * region.right, height * region.bottom, border,
                )
            }
        }
        val params = windowParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        )
        overlayHost.addOverlayWindow(view, wm, params, display.displayId, OverlayPlacement.CaptureSpace)
        regionIndicatorView = view
        regionIndicatorHandler.postDelayed({
            view.animate().alpha(0f).setDuration(600L).withEndAction { hideRegionIndicator() }.start()
        }, 400L)
    }

    fun hideRegionIndicator() {
        regionIndicatorHandler.removeCallbacksAndMessages(null)
        regionIndicatorView?.let {
            it.animate().cancel()
            it.visibility = View.INVISIBLE
            overlayHost.removeOverlayWindow(it)
        }
        regionIndicatorView = null
    }

    private fun windowParams(size: Int, extraFlags: Int) = WindowManager.LayoutParams(
        size, size, overlayHost.windowType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or extraFlags,
        PixelFormat.TRANSLUCENT,
    )

    fun showRegionEditor(display: Display, mode: Mode) {
        hideRegionEditor()
        val displayId = display.displayId
        val ctx = context.createDisplayContext(display)
        val wm = OwnWindows.manager(ctx) ?: return
        val dp = ctx.resources.displayMetrics.density
        val themed = overlayThemedContext(ctx)
        val prefs = Prefs(context)

        CaptureService.instance?.holdActive = true
        hideTranslationOverlay()
        hideRegionIndicator()

        val existing = if (mode == Mode.CAPTURE) {
            CaptureService.instance?.activeRegionForDisplay(displayId)?.takeUnless { it.isFullScreen }
        } else null
        val initial = existing ?: RegionEntry("", 0.25f, 0.75f, 0.25f, 0.75f)
        val drag = RegionDragView(ctx).apply {
            setRegion(initial.top, initial.bottom, initial.left, initial.right)
        }
        overlayHost.addOverlayWindow(
            drag, wm, windowParams(WindowManager.LayoutParams.MATCH_PARENT, 0), displayId, OverlayPlacement.CaptureSpace,
        )
        dragView = drag

        fun close(save: (() -> Unit)?) {
            hideRegionEditor()
            save?.invoke()
            CaptureService.instance?.apply {
                regionsChanged(displayId)
                refreshLiveOverlay()
            }
        }

        val bar = RegionEditorControls.bar(
            ctx, themed,
            onCancel = { close(null) },
            onClear = {
                close {
                    if (mode == Mode.CAPTURE) prefs.clearCustomRegion(displayId) else prefs.clearExclusionZones(displayId)
                }
            },
            onConfirm = {
                val drawn = RegionEntry(
                    "", drag.topFraction, drag.bottomFraction, drag.leftFraction, drag.rightFraction,
                )
                close {
                    if (mode == Mode.CAPTURE) prefs.setCustomRegion(displayId, drawn)
                    else prefs.addExclusionZone(displayId, drawn)
                }
            },
        )
        val label = RegionEditorControls.pill(
            ctx, themed,
            if (mode == Mode.CAPTURE) R.string.region_overlay_drag_instruction else R.string.exclusion_editor_instruction,
        )

        // Los controles van arriba y solo cambian de borde al soltar, para no
        // saltar mientras se arrastra.
        var decisionRegion: ClosedFloatingPointRange<Float>? = existing?.let { it.top..it.bottom }
        fun chromePlacement(env: OverlayEnvironment): RegionEditorChrome.Placement {
            val covered = env.fitted
            val clearWidth = env.geometry.width - covered.left - covered.right
            val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            label.measure(
                View.MeasureSpec.makeMeasureSpec((clearWidth - (32 * dp).toInt()).coerceAtLeast(0), View.MeasureSpec.AT_MOST),
                free,
            )
            bar.measure(free, free)
            return RegionEditorChrome.place(
                env.geometry.width, env.geometry.height, covered,
                label.measuredHeight, bar.measuredHeight, dp, decisionRegion,
            )
        }
        overlayHost.addOverlayWindow(
            bar, wm, windowParams(WindowManager.LayoutParams.WRAP_CONTENT, 0), displayId,
            OverlayPlacement.Placed { env, p ->
                val c = chromePlacement(env)
                p.gravity = c.gravity
                p.x = c.x
                p.y = c.barY
            },
        )
        regionEditorBar = bar
        overlayHost.addOverlayWindow(
            label, wm,
            windowParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
            displayId,
            OverlayPlacement.Placed { env, p ->
                val c = chromePlacement(env)
                p.gravity = c.gravity
                p.x = c.x
                p.y = c.pillY
                p.width = label.measuredWidth
                p.height = label.measuredHeight
            },
        )
        regionEditorLabel = label

        drag.onDragStart = {
            bar.visibility = View.INVISIBLE
            label.visibility = View.INVISIBLE
        }
        drag.onDragEnd = {
            decisionRegion = drag.topFraction..drag.bottomFraction
            overlayHost.invalidateLayout(displayId)
            bar.visibility = View.VISIBLE
            label.visibility = View.VISIBLE
        }
    }

    fun hideRegionEditor() {
        if (dragView == null) return
        listOfNotNull(dragView, regionEditorBar, regionEditorLabel).forEach { overlayHost.removeOverlayWindow(it) }
        dragView = null
        regionEditorBar = null
        regionEditorLabel = null
        CaptureService.instance?.holdActive = false
    }

    fun hideAll() {
        hideRegionIndicator()
        hideRegionEditor()
    }
}
