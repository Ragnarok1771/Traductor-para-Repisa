package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.sqrt

internal enum class PinholeResult {
    KEEP,
    /** No se puede asegurar que el texto siga debajo: ni está claro ni se ha ido. */
    DOUBT,
    /** Algo cambió debajo de la caja. */
    REMOVE,
    /** Las letras que había debajo ya no están, tengan el contraste que tengan. */
    GONE,
}

/**
 * Mira por los agujeritos de una caja si el texto que tapa sigue ahí.
 *
 * En cada agujerito lo que se ve es mitad juego y mitad caja, así que el juego de ahora se despeja con la caja que
 * dibujamos y se compara con el de antes de taparlo ([PinholeCalibration]). Vale solo a escala identidad: con la
 * captura reducida no queda ningún punto a medias (ver [FrameCoordinates]).
 *
 * Dos preguntas distintas:
 *  - Cambió mucho en bastantes puntos: umbral fijo, el de siempre. Ve también texto nuevo donde no había nada.
 *  - Siguen las mismas letras: cuánto del dibujo de antes se reconoce en el de ahora, por celdas y quitando la luz
 *    media de cada una. No depende del contraste, así que ve irse un gris sobre gris que nunca llega al umbral fijo; un
 *    degradado, un fundido o una escena que se mueve detrás no lo engañan, porque ensanchan su margen de error.
 *
 * Unas letras sueltas sobre una escena en marcha hacen saltar las dos, porque casi todo lo que hay entre ellas cambia. Por eso
 * manda antes lo que tienen de fijo: los puntos de su color siguen siendo de su color y no han salido más ([Letters]).
 */
internal object PinholeCheck {

    private const val CELL = 24
    /** Puntos por celda y contraste a partir de los que una celda sola puede decidir. */
    private const val CELL_HOLES = 40
    private const val CELL_INK = 64.0
    /** Puntos del color de las letras que bastan para reconocerlas: un nombre pequeño y fino no da más. */
    private const val LETTER_HOLES = 20
    /** Contraste medio por debajo del que no hay dibujo que reconocer. */
    private const val NO_INK = 4.0
    private const val SAME = 0.7
    private const val LOST = 0.5
    /** Lo que puede variar cada componente de un color y seguir siendo el de las letras. */
    private const val LIKE = 40

    /** Cuánto queda del dibujo ([slope]: 1 todo, 0 nada) y su margen de error. */
    private class Likeness(refInk: Double, both: Double, nowInk: Double, samples: Int, sigmas: Int = 3) {
        val slope = both / refInk
        val margin = sigmas * sqrt(maxOf(0.0, nowInk - slope * both) / maxOf(1, samples - 1) / refInk)
        val lost get() = slope + margin < LOST
    }

    /** Los puntos del color de las letras, por celda: cuántos había, cuántos siguen y cuántos hay nuevos. */
    private class Letters(private val color: Int, cells: Int) {
        private val had = IntArray(cells)
        private val kept = IntArray(cells)
        private var new = 0
        private var total = 0

        private fun mine(r: Int, g: Int, b: Int) =
            abs(r - Color.red(color)) <= LIKE && abs(g - Color.green(color)) <= LIKE && abs(b - Color.blue(color)) <= LIKE

        fun point(cell: Int, before: Int, r: Int, g: Int, b: Int) {
            total++
            val was = mine(Color.red(before), Color.green(before), Color.blue(before))
            val isNow = mine(r, g, b)
            if (was) had[cell]++
            if (was && isNow) kept[cell]++
            if (!was && isNow) new++
        }

        val stay get() = had.sum().let { n -> n >= LETTER_HOLES && kept.sum() * 10 >= n * 9 } && new * 20 <= total &&
            had.indices.none { had[it] >= 5 && kept[it] * 10 < had[it] * 7 }
    }

    /** [ink]: el color de las letras del original, si se conoce. [chrome]: ventanas nuestras que pueden tapar la caja. Una tapada entera no se puede comprobar y se quita. */
    fun judge(raw: Bitmap, ref: Bitmap, overlay: Bitmap, box: Rect, chrome: List<Rect>, ink: Int? = null): PinholeResult {
        val r = Rect(box)
        if (!r.intersect(0, 0, raw.width, raw.height)) return PinholeResult.KEEP
        if (overlay.width < r.right || overlay.height < r.bottom) return PinholeResult.DOUBT
        val w = r.width()
        val h = r.height()
        fun pixels(b: Bitmap) = IntArray(w * h).also { b.getPixels(it, 0, w, r.left, r.top, w, h) }
        val rawPx = pixels(raw)
        val refPx = pixels(ref)
        val ovPx = pixels(overlay)
        val covering = chrome.filter { Rect.intersects(it, r) }

        val across = (w + CELL - 1) / CELL
        val cells = across * ((h + CELL - 1) / CELL)
        val holes = IntArray(cells)
        val letters = ink?.let { Letters(it, cells) }
        val rgb = IntArray(3)
        // Por celda y color: suma de antes, de ahora, y sus productos.
        val sums = LongArray(cells * 3 * 5)
        var total = 0
        var changed = 0
        var hidden = 0
        val spacing = PinholeCalibration.PINHOLE_SPACING
        // La rejilla nace en el origen de la vista, no en el de la caja.
        for (y in (r.top + spacing - 1) / spacing * spacing until r.bottom step spacing) {
            val offset = if (y / spacing % 2 == 0) 0 else spacing / 2
            var x = offset + (maxOf(0, r.left - offset) + spacing - 1) / spacing * spacing
            while (x < r.right) {
                val i = (y - r.top) * w + x - r.left
                val hiddenHere = covering.any { it.contains(x, y) }
                // Donde la caja no pinta (las esquinas de una girada) no hay mezcla que despejar.
                if (hiddenHere) hidden++ else if (Color.alpha(ovPx[i]) == 255) {
                    total++
                    val cell = (y - r.top) / CELL * across + (x - r.left) / CELL
                    holes[cell]++
                    var most = 0
                    for (c in 0..2) {
                        val shift = c * 8
                        val before = refPx[i] ushr shift and 0xFF
                        val drawn = ovPx[i] ushr shift and 0xFF
                        val seen = rawPx[i] ushr shift and 0xFF
                        most = maxOf(most, abs(seen - (before + drawn) / 2))
                        val now = 2 * seen - drawn
                        rgb[c] = now
                        val s = (cell * 3 + c) * 5
                        sums[s] += before.toLong()
                        sums[s + 1] += now.toLong()
                        sums[s + 2] += (before * before).toLong()
                        sums[s + 3] += (before * now).toLong()
                        sums[s + 4] += (now * now).toLong()
                    }
                    letters?.point(cell, refPx[i], rgb[2], rgb[1], rgb[0])
                    if (most > PinholeCalibration.SPLATTER_THRESHOLD) changed++
                }
                x += spacing
            }
        }
        if (total == 0) return if (hidden > 0) PinholeResult.REMOVE else PinholeResult.KEEP
        if (letters?.stay == true) return PinholeResult.KEEP

        var refInk = 0.0
        var both = 0.0
        var nowInk = 0.0
        var cellLost = false
        for (cell in 0 until cells) {
            val n = holes[cell]
            if (n < 4) continue
            var a = 0.0
            var b = 0.0
            var d = 0.0
            for (c in 0..2) {
                val s = (cell * 3 + c) * 5
                val before = sums[s].toDouble()
                val now = sums[s + 1].toDouble()
                a += sums[s + 2] - before * before / n
                b += sums[s + 3] - before * now / n
                d += sums[s + 4] - now * now / n
            }
            refInk += a
            both += b
            nowInk += d
            if (n >= CELL_HOLES && a / n >= CELL_INK && Likeness(a, b, d, n, sigmas = 2).lost) cellLost = true
        }
        val whole = if (refInk / total < NO_INK) null else Likeness(refInk, both, nowInk, total)
        return when {
            whole?.lost == true -> PinholeResult.GONE
            cellLost || changed >= total * PinholeCalibration.PINHOLE_CHANGE_PCT -> PinholeResult.REMOVE
            whole == null || whole.slope < SAME -> PinholeResult.DOUBT
            else -> PinholeResult.KEEP
        }
    }
}
