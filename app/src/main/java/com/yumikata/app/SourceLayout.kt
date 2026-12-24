package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.yumikata.app.OcrManager.OcrGroup
import com.yumikata.app.language.TextAlignment
import com.yumikata.app.language.TextOrientation
import kotlin.math.abs
import kotlin.math.max

/** Lo que el dibujo original dice de cada texto y el OCR no: cuánto miden sus
 *  letras, a qué lado está alineado y cuánto fondo libre tiene alrededor.
 *  Trabaja sobre la captura; no guarda nada. */
object SourceLayout {

    /** Diferencia por canal a partir de la cual un píxel ya no es fondo. */
    private const val BG_TOLERANCE = 40

    /** Restos de la propia letra (contorno, sombra) que el OCR deja fuera de su caja. */
    private const val GLYPH_REMAINS = 3
    private const val CHUNK = 64

    private enum class Side { LEFT, TOP, RIGHT, BOTTOM }

    /** Altura en píxeles de la tinta de un renglón de [area]; 0 si no se puede medir. */
    fun glyphHeight(raw: Bitmap, area: Rect, lineCount: Int, bg: Int, fg: Int): Int {
        val r = Rect(area)
        if (!r.intersect(0, 0, raw.width, raw.height)) return 0
        val w = r.width()
        val px = IntArray(w * r.height())
        raw.getPixels(px, 0, w, r.left, r.top, w, r.height())
        val runs = ArrayList<Int>()
        var run = 0
        for (y in 0..r.height()) {
            val ink = y < r.height() && (0 until w).count { distance(px[y * w + it], fg) < distance(px[y * w + it], bg) } >= 2
            if (ink) run++ else if (run > 0) { runs += run; run = 0 }
        }
        val line = r.height().toFloat() / lineCount.coerceAtLeast(1)
        val tall = runs.filter { it >= 0.4f * runs.max() }.sorted()
        val measured = tall.getOrElse(tall.size / 2) { 0 }
        // Fondo con dibujo o renglones pegados: la caja del OCR es la única medida fiable.
        return if (measured >= 0.35f * line && measured <= 1.05f * line) measured else (0.8f * line).toInt()
    }

    /** Fondo liso, en píxeles, a cada lado de [area] sin salir de [limits]: ahí
     *  puede crecer la traducción sin tapar iconos, barras ni otros textos. */
    fun freeSpace(raw: Bitmap, area: Rect, bg: Int, limits: Rect): Rect {
        val gap = area.height() / 8
        fun free(from: Rect, side: Side) = (clear(raw, from, side, bg, limits) - gap).coerceAtLeast(0)
        val left = free(area, Side.LEFT)
        val right = free(area, Side.RIGHT)
        val row = Rect(area.left - left, area.top, area.right + right, area.bottom)
        return Rect(left, free(row, Side.TOP), right, free(row, Side.BOTTOM))
    }

    /** Completa la alineación de los renglones sueltos, que el agrupador da por
     *  izquierda: mandan sus vecinos de columna y, si no los hay, su recuadro. */
    fun align(groups: List<OcrGroup>, raw: Bitmap): List<OcrGroup> = groups.map { g ->
        if (g.lines.size > 1 || g.angleDeg != 0f || g.orientation == TextOrientation.VERTICAL) return@map g
        val alignment = columnAlignment(g, groups) ?: containerAlignment(raw, g.bounds) ?: TextAlignment.LEFT
        if (alignment == g.alignment) g else g.copy(alignment = alignment)
    }

    internal fun columnAlignment(g: OcrGroup, all: List<OcrGroup>): TextAlignment? {
        val a = g.bounds
        val tol = 0.3f * a.height()
        val votes = all.mapNotNull { o ->
            val b = o.bounds
            val gap = max(a.top - b.bottom, b.top - a.bottom)
            when {
                o === g || o.lines.size > 1 || o.angleDeg != 0f || o.orientation == TextOrientation.VERTICAL -> null
                gap < 0 || gap > 3 * a.height() -> null
                max(a.height(), b.height()) > 1.5f * minOf(a.height(), b.height()) -> null
                // Dos textos igual de anchos coinciden por los dos lados y no dicen nada.
                abs(a.width() - b.width()) <= 2 * tol -> null
                abs(a.left - b.left) <= tol -> TextAlignment.LEFT
                abs(a.right - b.right) <= tol -> TextAlignment.RIGHT
                abs(a.centerX() - b.centerX()) <= tol -> TextAlignment.CENTER
                else -> null
            }
        }.groupingBy { it }.eachCount()
        val best = votes.maxByOrNull { it.value } ?: return null
        return best.key.takeIf { votes.count { it.value == best.value } == 1 }
    }

    private fun containerAlignment(raw: Bitmap, a: Rect): TextAlignment? {
        val h = a.height()
        val screen = Rect(0, 0, raw.width, raw.height)
        if (h < 4 || a.left < 2 || a.right > raw.width - 2 || !screen.contains(a)) return null
        val before = IntArray(h).also { raw.getPixels(it, 0, 1, a.left - 1, a.top, 1, h) }
        val after = IntArray(h).also { raw.getPixels(it, 0, 1, a.right, a.top, 1, h) }
        val bg = median(before)
        if (differs(bg, median(after))) return null
        val left = clear(raw, a, Side.LEFT, bg, screen)
        val right = clear(raw, a, Side.RIGHT, bg, screen)
        return when {
            minOf(left, right) >= 0.4f * h && abs(left - right) <= max(0.25f * h, 0.06f * (left + right)) -> TextAlignment.CENTER
            right <= 1.5f * h && left >= 3 * h && left >= 3 * right -> TextAlignment.RIGHT
            else -> null
        }
    }

    /** Píxeles seguidos de fondo desde un borde de [area] hacia fuera. */
    private fun clear(raw: Bitmap, area: Rect, side: Side, background: Int, limits: Rect): Int {
        val horizontal = side == Side.LEFT || side == Side.RIGHT
        val bounds = Rect(limits).apply { if (!intersect(0, 0, raw.width, raw.height)) return 0 }
        val strip = Rect(area)
        if (!strip.intersect(bounds)) return 0
        val across = if (horizontal) strip.height() else strip.width()
        val room = when (side) {
            Side.LEFT -> strip.left - bounds.left
            Side.TOP -> strip.top - bounds.top
            Side.RIGHT -> bounds.right - strip.right
            Side.BOTTOM -> bounds.bottom - strip.bottom
        }
        var bg = background
        var done = 0
        var lastClean = 0
        while (done < room) {
            val n = minOf(CHUNK, room - done)
            val x = when (side) {
                Side.LEFT -> strip.left - done - n
                Side.RIGHT -> strip.right + done
                else -> strip.left
            }
            val y = when (side) {
                Side.TOP -> strip.top - done - n
                Side.BOTTOM -> strip.bottom + done
                else -> strip.top
            }
            val w = if (horizontal) n else across
            val px = IntArray(n * across)
            raw.getPixels(px, 0, w, x, y, w, if (horizontal) across else n)
            for (i in 0 until n) {
                val at = if (side == Side.LEFT || side == Side.TOP) n - 1 - i else i
                var off = 0
                var r = 0; var g = 0; var b = 0
                for (j in 0 until across) {
                    val p = if (horizontal) px[j * w + at] else px[at * w + j]
                    if (differs(p, bg)) off++
                    r += Color.red(p); g += Color.green(p); b += Color.blue(p)
                }
                if (off * 10 > across) {
                    if (done + i >= GLYPH_REMAINS) return lastClean
                } else {
                    lastClean = done + i + 1
                    // Un degradado cambia poco a poco; un borde, de golpe.
                    bg = Color.rgb(
                        (Color.red(bg) * 3 + r / across) / 4,
                        (Color.green(bg) * 3 + g / across) / 4,
                        (Color.blue(bg) * 3 + b / across) / 4,
                    )
                }
            }
            done += n
        }
        return lastClean
    }

    private fun median(px: IntArray): Int {
        fun mid(channel: (Int) -> Int) = px.map(channel).sorted()[px.size / 2]
        return Color.rgb(mid(Color::red), mid(Color::green), mid(Color::blue))
    }

    private fun distance(a: Int, b: Int) = max(
        abs(Color.red(a) - Color.red(b)), max(abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b))),
    )

    private fun differs(a: Int, b: Int) = distance(a, b) > BG_TOLERANCE
}
