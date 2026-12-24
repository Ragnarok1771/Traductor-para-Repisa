package com.yumikata.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import com.yumikata.app.R
import com.yumikata.app.RegionEntry
import com.yumikata.app.themeColor
import kotlin.math.abs

/** La pantalla del juego en pequeño con sus regiones: se dibujan, mueven y ajustan con el dedo. */
@SuppressLint("ViewConstructor")
class ZonesView(
    context: Context,
    private val aspect: Float,
    private val onSelect: (String?) -> Unit,
    /** Al soltar: la región dibujada o cambiada. */
    private val onEdit: (RegionEntry) -> Unit,
) : View(context) {

    class Shown(val zone: RegionEntry, val excluded: Boolean)

    var preview: Bitmap? = null
        set(v) { field = v; invalidate() }
    var zones: List<Shown> = emptyList()
        set(v) { field = v; invalidate() }
    var selected: String? = null
        set(v) { field = v; invalidate() }
    /** Lo que se dibuje en un hueco será una región excluida. */
    var drawsExcluded = false

    private var gesture: Gesture? = null
    private var pending: (() -> Unit)? = null

    /** [action] ahora o, en pleno gesto, al terminarlo: rehacer la vista lo cortaría. */
    fun whenFree(action: () -> Unit) {
        if (gesture == null) action() else pending = action
    }
    private val slop = context.dp(20).toFloat()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val included = context.themeColor(R.attr.ptAccent)
    private val excludedColor = context.themeColor(R.attr.ptDanger)

    init {
        contentDescription = "Vista de la pantalla del juego. Arrastra para dibujar una región; " +
            "con el mando, usa «Ajustar» en la lista de abajo."
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = (w / aspect).toInt().coerceAtMost(resources.displayMetrics.heightPixels * 2 / 3)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(context.themeColor(R.attr.ptElevated))
        preview?.let { canvas.drawBitmap(it, null, Rect(0, 0, width, height), PREVIEW_PAINT) }
        val editing = gesture?.zone
        for (z in zones) drawZone(canvas, editing?.takeIf { it.id == z.zone.id } ?: z.zone, z.excluded)
        if (editing != null && zones.none { it.zone.id == editing.id }) drawZone(canvas, editing, drawsExcluded)
    }

    private fun drawZone(canvas: Canvas, zone: RegionEntry, excluded: Boolean) {
        val r = zone.toRect(width, height)
        val color = if (excluded) excludedColor else included
        val current = zone.id == selected || zone.id == gesture?.zone?.id
        paint.color = color
        paint.style = Paint.Style.FILL
        paint.alpha = if (!zone.enabled) 0 else if (excluded) 110 else 50
        canvas.drawRect(r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = context.dp(if (current) 3 else 1).toFloat()
        paint.alpha = if (zone.enabled) 255 else 120
        canvas.drawRect(r, paint)
        paint.style = Paint.Style.FILL
        if (current) for (x in listOf(r.left, r.right)) for (y in listOf(r.top, r.bottom)) {
            canvas.drawCircle(x.toFloat(), y.toFloat(), context.dp(6).toFloat(), paint)
        }
        paint.textSize = context.dp(12).toFloat()
        canvas.drawText(zone.label, r.left + context.dp(6).toFloat(), r.top + context.dp(16).toFloat(), paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = (event.x / width).coerceIn(0f, 1f)
        val y = (event.y / height).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                val order = zones.map { it.zone }.sortedBy { it.id != selected }
                gesture = Gesture.start(order, x, y, slop / width, slop / height)
                gesture?.zone?.id?.takeIf { id -> zones.any { it.zone.id == id } }?.let(onSelect)
            }
            MotionEvent.ACTION_MOVE -> gesture?.move(x, y)
            MotionEvent.ACTION_UP -> {
                val done = gesture
                gesture = null
                when {
                    done == null || !done.moved -> if (done?.isNew == true) onSelect(null)
                    done.zone.right - done.zone.left >= MIN && done.zone.bottom - done.zone.top >= MIN -> onEdit(done.zone)
                }
            }
            MotionEvent.ACTION_CANCEL -> gesture = null
        }
        invalidate()
        if (gesture == null) pending?.let { pending = null; it() }
        return true
    }

    /** Un arrastre: mover una región, o llevar un borde o una esquina de ella (o de una nueva). */
    internal class Gesture private constructor(
        var zone: RegionEntry, val isNew: Boolean,
        private val startX: Float, private val startY: Float,
        /** El borde que se queda quieto al ajustar; nulo si ese eje no cambia de tamaño. */
        private val anchorX: Float?, private val anchorY: Float?,
    ) {
        private val from = zone
        var moved = false
            private set

        fun move(x: Float, y: Float) {
            if (abs(x - startX) > 0.005f || abs(y - startY) > 0.005f) moved = true
            if (!moved) return
            zone = if (anchorX == null && anchorY == null) {
                val dx = (x - startX).coerceIn(-from.left, 1f - from.right)
                val dy = (y - startY).coerceIn(-from.top, 1f - from.bottom)
                from.copy(left = from.left + dx, right = from.right + dx, top = from.top + dy, bottom = from.bottom + dy)
            } else {
                var next = from
                if (anchorX != null) next = next.copy(left = minOf(anchorX, x), right = maxOf(anchorX, x))
                if (anchorY != null) next = next.copy(top = minOf(anchorY, y), bottom = maxOf(anchorY, y))
                next
            }
        }

        companion object {
            /** [zones], de la que se prefiere a la que menos. */
            fun start(zones: List<RegionEntry>, x: Float, y: Float, slopX: Float, slopY: Float): Gesture {
                for (z in zones) {
                    if (x !in z.left - slopX..z.right + slopX || y !in z.top - slopY..z.bottom + slopY) continue
                    // En una región pequeña el centro sigue sirviendo para moverla.
                    val sx = minOf(slopX, (z.right - z.left) / 3)
                    val sy = minOf(slopY, (z.bottom - z.top) / 3)
                    val ax = when {
                        x <= z.left + sx -> z.right
                        x >= z.right - sx -> z.left
                        else -> null
                    }
                    val ay = when {
                        y <= z.top + sy -> z.bottom
                        y >= z.bottom - sy -> z.top
                        else -> null
                    }
                    return Gesture(z, false, x, y, ax, ay)
                }
                return Gesture(RegionEntry("", y, y, x, x), true, x, y, x, y)
            }
        }
    }

    private companion object {
        const val MIN = 0.02f
        val PREVIEW_PAINT = Paint(Paint.FILTER_BITMAP_FLAG)
    }
}
