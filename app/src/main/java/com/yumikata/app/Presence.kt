package com.yumikata.app

import android.graphics.Rect
import android.os.SystemClock
import com.yumikata.app.capture.LiveCaptureSource
import com.yumikata.app.diagnostics.LiveStats
import com.yumikata.app.ui.TextBox
import kotlin.math.abs

/**
 * Que ninguna traducción aparezca o se quede donde ya no está su texto: comprueba cada una justo antes de enseñarla
 * ([moved]) y recuerda las que se quitaron sin motivo ([mayLift]), para que un fondo animado detrás de las letras no
 * las deje sin salir ni las haga parpadear.
 */
internal class Presence {

    private class Lifted(val box: TextBox, var atMs: Long, var wrong: Int = 0, var counted: Boolean = false)

    private val lifted = ArrayDeque<Lifted>()
    private var doubted: List<TextBox> = emptyList()
    /** Cajas que no se pueden comprobar y desde cuándo. */
    private val unsure = ArrayList<Lifted>()

    fun forget() {
        unsure.clear()
        lifted.clear()
        doubted = emptyList()
    }

    private fun same(a: TextBox, b: TextBox) = a.sourceText == b.sourceText && near(a.bounds, b.bounds)

    private fun near(a: Rect, b: Rect) = abs(a.left - b.left) <= SLOP && abs(a.top - b.top) <= SLOP &&
        abs(a.right - b.right) <= SLOP && abs(a.bottom - b.bottom) <= SLOP

    /**
     * Si [box] se quita ya por lo que se ve debajo. Unas letras que se han ido se quitan siempre; un cambio que otras
     * veces resultó ser el fondo, con calma; y una duda que no se aclara, tras [DOUBT_MS] y cada vez más de tarde en tarde.
     */
    fun mayLift(box: TextBox, seen: PinholeResult, nowMs: Long, input: Boolean): Boolean {
        if (seen != PinholeResult.DOUBT) unsure.removeAll { it.box === box }
        if (seen == PinholeResult.KEEP) return false
        val past = lifted.firstOrNull { same(it.box, box) }
        val wrong = past?.wrong ?: 0
        val since = nowMs - (past?.atMs ?: 0)
        return when (seen) {
            PinholeResult.GONE -> wrong < 2 || since >= 500
            PinholeResult.REMOVE -> wrong < 2 || since >= if (input) 1_000 else 3_000
            else -> {
                val doubt = unsure.firstOrNull { it.box === box } ?: Lifted(box, nowMs).also(unsure::add)
                nowMs - doubt.atMs >= DOUBT_MS shl minOf(wrong, 5)
            }
        }
    }

    fun lifted(boxes: List<TextBox>, nowMs: Long) {
        LiveStats.lifted += boxes.size
        for (box in boxes) {
            val past = lifted.firstOrNull { same(it.box, box) }
            if (past != null) { past.atMs = nowMs; past.counted = false } else lifted.addLast(Lifted(box, nowMs))
        }
        unsure.removeAll { u -> boxes.any { it === u.box } }
        while (lifted.size > 48) lifted.removeFirst()
    }

    /** Lo que trae una lectura nueva: si es lo mismo que se acaba de quitar, sobraba quitarlo. */
    fun read(boxes: List<TextBox>, nowMs: Long) {
        lifted.removeAll { nowMs - it.atMs > if (it.wrong < 2) 15_000 else 180_000 }
        for (past in lifted) if (boxes.any { same(it, past.box) }) {
            past.wrong++
            if (!past.counted && nowMs - past.atMs <= BACK_MS) LiveStats.liftedWrong++
            past.counted = true
        }
        LiveStats.withheldWrong += doubted.count { d -> boxes.any { same(it, d) } }
    }

    /**
     * De [boxes], leídas en la captura [then] tomada en [takenAtMs], cuáles ya no están donde se leyeron. La que se
     * lee dos veces igual y en el mismo sitio está, aunque detrás se mueva todo.
     */
    suspend fun moved(
        boxes: List<TextBox>, then: Relief?, takenAtMs: Long, left: Int, top: Int, crop: Rect, source: LiveCaptureSource, displayId: Int,
    ): List<Boolean> {
        val still = boxes.map { false }
        if (then == null || SystemClock.uptimeMillis() - takenAtMs < JUST_NOW_MS) return still
        val signal = source.deliverySignal
        if (signal != null && signal.seqNow() <= signal.lastServedSeq) return still
        return LiveStats.timed(LiveStats.Stage.VERIFY) {
            val shot = source.requestRaw(displayId)?.bitmap ?: return still
            val now = sampler.sample(shot, crop)
            shot.recycle()
            if (!now.fits(then)) return boxes.map { true }
            boxes.map { b ->
                now.left(then, Rect(b.bounds).apply { offset(left, top) }) && doubted.none { same(it, b) }
            }.also { away ->
                doubted = boxes.filterIndexed { i, _ -> away[i] }
                LiveStats.withheld += doubted.size
                LiveStats.withheldGone += doubted.count { b -> !now.vouches(Rect(b.bounds).apply { offset(left, top) }) }
            }
        }
    }

    /**
     * Si la mayoría de [texts], hallados en la captura [then] tomada en [takenAtMs], ya no están: reconocerlos sería trabajo
     * perdido. No cuesta nada si no ha llegado otra imagen. Con uno o dos, un diálogo que se escribe, sale más a cuenta acabar.
     */
    suspend fun leaving(texts: List<Rect>, then: Relief, takenAtMs: Long, source: LiveCaptureSource, displayId: Int): Boolean {
        if (texts.size < 3 || SystemClock.uptimeMillis() - takenAtMs < JUST_NOW_MS) return false
        val signal = source.deliverySignal ?: return false
        if (signal.seqNow() <= signal.lastServedSeq) return false
        return LiveStats.timed(LiveStats.Stage.VERIFY) {
            val shot = source.requestRaw(displayId)?.bitmap ?: return false
            val now = sampler.sample(shot, then.crop)
            shot.recycle()
            !now.fits(then) || texts.count { now.left(then, it) } * 2 > texts.size
        }
    }

    private val sampler = Relief.Sampler()

    private companion object {
        const val SLOP = 12
        /** Lo que vuelve igual antes de esto no se había ido: después puede ser el mismo menú abierto otra vez. */
        const val BACK_MS = 3_000L
        /** Lo que se deja en pantalla una traducción que no se puede comprobar. */
        const val DOUBT_MS = 3_000L
        /** Una captura más reciente que esto vale como comprobación. */
        const val JUST_NOW_MS = 120L
    }
}
