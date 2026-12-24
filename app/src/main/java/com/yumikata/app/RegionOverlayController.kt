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
import com.yumikata.app.overlay.OverlayHost
import com.yumikata.app.overlay.OverlayPlacement
import com.yumikata.app.overlay.OwnWindows

/** El destello que marca sobre el juego las regiones que se leen. */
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

    fun hideAll() {
        hideRegionIndicator()
    }
}
