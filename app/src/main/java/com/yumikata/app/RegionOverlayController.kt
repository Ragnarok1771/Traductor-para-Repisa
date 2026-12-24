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

/** Ventanas de región sobre el juego: el editor y el destello que marca las que se leen. */
class RegionOverlayController(
    private val context: Context,
    private val overlayHost: OverlayHost,
) {
    private var regionIndicatorView: View? = null
    private val regionIndicatorHandler = Handler(Looper.getMainLooper())

    /** Destello breve del borde de [regions]; nada si se lee toda la pantalla. */
    fun showRegionIndicator(display: Display, regions: List<RegionEntry>) {
        hideRegionIndicator()
        if (regions.isEmpty()) return
        val ctx = context.createDisplayContext(display)
        val wm = OwnWindows.manager(ctx) ?: return
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = overlayThemedContext(context).themeColor(R.attr.ptAccent)
            style = Paint.Style.STROKE
            strokeWidth = 3f * ctx.resources.displayMetrics.density
        }
        val view = object : View(ctx) {
            override fun onDraw(canvas: Canvas) {
                for (r in regions) canvas.drawRect(r.toRect(width, height), border)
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

    // ── Editor ────────────────────────────────────────────────────────────

    internal var dragView: RegionDragView? = null
        private set
    private val editorWindows = ArrayList<View>()

    /**
     * Abre el recuadro de [zone] en [display]. Solo dibuja: ni guarda ni decide qué pasa con la sesión.
     * [onMoved] recibe la región al soltar el dedo. Falso si Android no dejó poner las ventanas; entonces
     * no queda ninguna.
     */
    fun showRegionEditor(
        display: Display,
        zone: RegionEntry,
        excluded: Boolean,
        others: List<Pair<RegionEntry, Boolean>>,
        onMoved: (RegionEntry) -> Unit,
        onClose: (save: Boolean) -> Unit,
    ): Boolean {
        hideRegionEditor()
        hideRegionIndicator()
        val displayId = display.displayId
        val ctx = context.createDisplayContext(display)
        val wm = OwnWindows.manager(ctx) ?: return false
        val dp = ctx.resources.displayMetrics.density
        val themed = overlayThemedContext(ctx)
        fun add(view: View, size: Int, flags: Int, placement: OverlayPlacement): Boolean {
            if (!overlayHost.addOverlayWindow(view, wm, windowParams(size, flags), displayId, placement)) return false
            editorWindows += view
            return true
        }

        val drag = RegionDragView(ctx, excluded, others).apply { setRegion(zone.top, zone.bottom, zone.left, zone.right) }
        val bar = RegionEditorControls.bar(ctx, themed, onCancel = { onClose(false) }, onConfirm = { onClose(true) })
        val label = RegionEditorControls.pill(
            ctx, themed,
            if (excluded) "NO traducir aquí · arrastra para mover, los bordes para ajustar"
            else "Traducir aquí · arrastra para mover, los bordes para ajustar",
        )
        // Los controles solo cambian de borde al soltar, para no saltar mientras se arrastra.
        var at = zone.top..zone.bottom
        fun chrome(env: OverlayEnvironment): RegionEditorChrome.Placement {
            val covered = env.fitted
            val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            val clearWidth = env.geometry.width - covered.left - covered.right - (32 * dp).toInt()
            label.measure(View.MeasureSpec.makeMeasureSpec(clearWidth.coerceAtLeast(0), View.MeasureSpec.AT_MOST), free)
            bar.measure(free, free)
            return RegionEditorChrome.place(
                env.geometry.width, env.geometry.height, covered, label.measuredHeight, bar.measuredHeight, dp, at,
            )
        }
        val wrap = WindowManager.LayoutParams.WRAP_CONTENT
        // Sin los botones no habría forma de cerrarlo desde el juego: o están todas las ventanas o ninguna.
        val opened = add(drag, WindowManager.LayoutParams.MATCH_PARENT, 0, OverlayPlacement.CaptureSpace) &&
            add(bar, wrap, 0, OverlayPlacement.Placed { env, p ->
                val c = chrome(env)
                p.gravity = c.gravity
                p.x = c.x
                p.y = c.barY
            }) &&
            add(label, wrap, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, OverlayPlacement.Placed { env, p ->
                val c = chrome(env)
                p.gravity = c.gravity
                p.x = c.x
                p.y = c.pillY
                p.width = label.measuredWidth
                p.height = label.measuredHeight
            })
        if (!opened) {
            hideRegionEditor()
            return false
        }
        dragView = drag
        drag.onDragStart = {
            bar.visibility = View.INVISIBLE
            label.visibility = View.INVISIBLE
        }
        drag.onDragEnd = {
            at = drag.topFraction..drag.bottomFraction
            overlayHost.invalidateLayout(displayId)
            bar.visibility = View.VISIBLE
            label.visibility = View.VISIBLE
            onMoved(
                zone.copy(
                    top = drag.topFraction, bottom = drag.bottomFraction,
                    left = drag.leftFraction, right = drag.rightFraction,
                ),
            )
        }
        return true
    }

    /** Lleva el recuadro abierto a donde esté [zone], que se ajustó con el mando. */
    fun moveRegionEditor(zone: RegionEntry) {
        dragView?.setRegion(zone.top, zone.bottom, zone.left, zone.right)
    }

    fun hideRegionEditor() {
        dragView = null
        editorWindows.forEach { overlayHost.removeOverlayWindow(it) }
        editorWindows.clear()
    }

    fun hideAll() {
        hideRegionIndicator()
        hideRegionEditor()
    }
}
