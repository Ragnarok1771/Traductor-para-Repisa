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

    /** [height]: altura en píxeles de la tinta de un renglón. [bold]: si el trazo es grueso, o nulo si no se distingue. */
    class Glyphs(val height: Int, val bold: Boolean?)

    /** Mide las letras de [area]. */
    fun glyphs(raw: Bitmap, area: Rect, lineCount: Int, bg: Int, fg: Int): Glyphs {
        val r = Rect(area)
        if (!r.intersect(0, 0, raw.width, raw.height)) return Glyphs(0, null)
        val w = r.width()
        val px = IntArray(w * r.height())
        raw.getPixels(px, 0, w, r.left, r.top, w, r.height())
        val runs = ArrayList<Int>()
        val strokes = ArrayList<Int>()
        var run = 0
        for (y in 0..r.height()) {
            var inked = 0
            var stroke = 0
            if (y < r.height()) for (x in 0..w) {
                if (x < w && px[y * w + x].let { distance(it, fg) < distance(it, bg) }) { inked++; stroke++ }
                else if (stroke > 0) { strokes += stroke; stroke = 0 }
            }
            if (inked >= 2) run++ else if (run > 0) { runs += run; run = 0 }
        }
        val line = r.height().toFloat() / lineCount.coerceAtLeast(1)
        val tall = runs.filter { it >= 0.4f * runs.max() }.sorted()
        val measured = tall.getOrElse(tall.size / 2) { 0 }
        // Fondo con dibujo o renglones pegados: la caja del OCR es la única medida fiable.
        if (measured < 0.35f * line || measured > 1.05f * line) return Glyphs((0.8f * line).toInt(), null)
        // Con letra muy pequeña un píxel de más ya es la diferencia entre fina y gruesa.
        val thick = if (measured < 14) null else strokes.sorted()[strokes.size / 2] >= 0.19f * measured
        return Glyphs(measured, thick)
    }

    /** Fondo liso, en píxeles, a cada lado de [area] sin salir de [limits]: ahí
     *  puede crecer la traducción sin tapar iconos, barras ni otros textos. */
    fun freeSpace(raw: Bitmap, area: Rect, bg: Int, limits: Rect): Rect {
        val gap = area.height() / 8
        fun free(from: Rect, side: Side) = (clear(raw, from, side, bg, limits) - gap).coerceAtLeast(0)
        val left = free(area, Side.LEFT)
        val right = free(area, Side.RIGHT)
        val row = Rect(area.left - left, area.top, area.right + right, area.bottom)
        // Un degradado largo no es liso de punta a punta, pero sí justo encima y debajo del texto.
        fun across(side: Side) = free(row, side).let { if (it > 0) it else minOf(free(area, side), area.height() / 4) }
        return Rect(left, across(Side.TOP), right, across(Side.BOTTOM))
    }

    /** Separa los renglones que el juego dibuja en recuadros distintos: opciones apiladas que
     *  el agrupador, que no ve el dibujo, toma por un solo párrafo. */
    fun splitByFrames(groups: List<OcrGroup>, raw: Bitmap): List<OcrGroup> = groups.flatMap { g ->
        if (g.lines.size < 2 || g.angleDeg != 0f || g.orientation == TextOrientation.VERTICAL) return@flatMap listOf(g)
        val cuts = (1 until g.lines.size).filter { hasBorder(raw, g.lines[it - 1].bounds, g.lines[it].bounds) }
        if (cuts.isEmpty()) return@flatMap listOf(g)
        (listOf(0) + cuts).zip(cuts + g.lines.size) { from, to ->
            val lines = g.lines.subList(from, to)
            val start = lines[0].textStart
            val end = lines.last().let { it.textStart + it.text.length }
            val bounds = Rect(lines[0].bounds).apply { lines.forEach { union(it.bounds) } }
            g.copy(
                text = g.text.substring(start, end), bounds = bounds, drawBounds = bounds,
                lines = lines.map { it.copy(textStart = it.textStart - start) },
            )
        }
    }

    /** Entre dos renglones hay una raya de lado a lado, y no solo el fondo del texto. */
    private fun hasBorder(raw: Bitmap, above: Rect, below: Rect): Boolean {
        val left = max(above.left, below.left).coerceAtLeast(0)
        val right = minOf(above.right, below.right, raw.width)
        val top = above.bottom.coerceAtLeast(0)
        val bottom = minOf(below.top, raw.height)
        if (right - left < 8 || bottom - top < 6) return false
        val row = IntArray(right - left)
        var paper = 0
        for (y in top until bottom) {
            raw.getPixels(row, 0, row.size, left, y, row.size, 1)
            val color = median(row)
            if (y == top) paper = color
            // En un fondo con dibujo ninguna fila es de un solo color.
            if (differs(color, paper) && row.count { !differs(it, color) } >= 0.95f * row.size) return true
        }
        return false
    }

    /** Completa la alineación de los renglones sueltos, que el agrupador da por
     *  izquierda: mandan sus vecinos de columna y, si no los hay, su recuadro. */
    fun align(groups: List<OcrGroup>, raw: Bitmap): List<OcrGroup> = groups.map { g ->
        // Un párrafo ya trae la suya; una etiqueta partida en dos renglones cortos, no siempre.
        val label = g.lines.size in 2..3 && g.alignment == TextAlignment.LEFT && g.text.length <= 24
        if (g.lines.size > 1 && !label || g.angleDeg != 0f || g.orientation == TextOrientation.VERTICAL) return@map g
        if (label) return@map if (containerAlignment(raw, g.bounds) == TextAlignment.CENTER) g.copy(alignment = TextAlignment.CENTER) else g
        val alignment = columnAlignment(g, groups) ?: containerAlignment(raw, g.bounds) ?: TextAlignment.LEFT
        if (alignment == g.alignment) g else g.copy(alignment = alignment)
    }

    internal fun columnAlignment(g: OcrGroup, all: List<OcrGroup>): TextAlignment? {
        val a = g.bounds
        val tol = 0.3f * a.height()
        val votes = all.mapNotNull { o ->
            val b = o.bounds
            val gap = max(a.top - b.bottom, b.top - a.bottom)
            val left = abs(a.left - b.left)
            val right = abs(a.right - b.right)
            when {
                o === g || o.lines.size > 1 || o.angleDeg != 0f || o.orientation == TextOrientation.VERTICAL -> null
                gap < 0 || gap > 8 * a.height() -> null
                max(a.height(), b.height()) > 1.4f * minOf(a.height(), b.height()) -> null
                // Dos textos igual de anchos coinciden por los dos lados y no dicen nada.
                max(left, right) <= tol -> null
                left <= tol && left <= right / 2 -> TextAlignment.LEFT
                right <= tol && right <= left / 2 -> TextAlignment.RIGHT
                abs(a.centerX() - b.centerX()) <= tol -> TextAlignment.CENTER
                else -> null
            }
        }.groupingBy { it }.eachCount()
        val best = votes.maxByOrNull { it.value } ?: return null
        // Dos centros coinciden por casualidad más que dos bordes: con uno solo decide el recuadro.
        if (best.key == TextAlignment.CENTER && best.value < 2) return null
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
            minOf(left, right) >= 0.4f * h && abs(left - right) <= max(0.25f * h, 0.08f * (left + right)) -> TextAlignment.CENTER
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
                var run = 0
                var longest = 0
                var r = 0; var g = 0; var b = 0
                for (j in 0 until across) {
                    val p = if (horizontal) px[j * w + at] else px[at * w + j]
                    if (differs(p, bg)) { off++; run++; longest = max(longest, run) } else run = 0
                    r += Color.red(p); g += Color.green(p); b += Color.blue(p)
                }
                // Un icono pequeño encima de una frase larga ocupa poco de la fila, pero está ahí.
                // La cola de una letra también sobresale, pero acaba enseguida.
                val small = !horizontal && longest > area.height() / 4
                if (off * 10 > across || small) {
                    val remains = if (off * 10 > across) GLYPH_REMAINS else max(GLYPH_REMAINS, area.height() / 4)
                    if (done + i >= remains) return lastClean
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
