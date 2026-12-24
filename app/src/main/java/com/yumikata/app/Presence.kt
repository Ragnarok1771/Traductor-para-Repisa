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

    private class Lifted(val box: TextBox, var atMs: Long, var wrong: Int = 0)

    private val lifted = ArrayDeque<Lifted>()
    private var doubted: List<TextBox> = emptyList()

    fun forget() {
        lifted.clear()
        doubted = emptyList()
    }

    private fun same(a: TextBox, b: TextBox) = a.sourceText == b.sourceText && near(a.bounds, b.bounds)

    private fun near(a: Rect, b: Rect) = abs(a.left - b.left) <= SLOP && abs(a.top - b.top) <= SLOP &&
        abs(a.right - b.right) <= SLOP && abs(a.bottom - b.bottom) <= SLOP

    /** Si [box] se puede quitar solo porque sus píxeles cambiaron. */
    fun mayLift(box: TextBox, nowMs: Long, input: Boolean): Boolean {
        val past = lifted.firstOrNull { same(it.box, box) } ?: return true
        return past.wrong < 2 || nowMs - past.atMs >= if (input) 1_000 else 3_000
    }

    fun lifted(boxes: List<TextBox>, nowMs: Long) {
        LiveStats.lifted += boxes.size
        for (box in boxes) {
            val past = lifted.firstOrNull { same(it.box, box) }
            if (past != null) past.atMs = nowMs else lifted.addLast(Lifted(box, nowMs))
        }
        while (lifted.size > 48) lifted.removeFirst()
    }

    /** Lo que trae una lectura nueva: si es lo mismo que se acaba de quitar, sobraba quitarlo. */
    fun read(boxes: List<TextBox>, nowMs: Long) {
        lifted.removeAll { nowMs - it.atMs > 15_000 }
        for (past in lifted) if (boxes.any { same(it, past.box) }) past.wrong++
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
                now.difference(then, Rect(b.bounds).apply { offset(left, top) }) > Relief.GONE && doubted.none { same(it, b) }
            }.also { away ->
                doubted = boxes.filterIndexed { i, _ -> away[i] }
                LiveStats.withheld += doubted.size
            }
        }
    }

    private val sampler = Relief.Sampler()

    private companion object {
        const val SLOP = 12
        /** Una captura más reciente que esto vale como comprobación. */
        const val JUST_NOW_MS = 120L
    }
}

/**
 * Las últimas pantallas leídas, para no volver a leer un menú al que se vuelve. Solo sirve una imagen idéntica salvo
 * el temblor de la captura, con los mismos ajustes ([forget] al cambiar cualquiera).
 */
internal class ReadMemory {
    private class Known(val screen: Relief, val key: Any, val read: OverlayToolkit.OcrPipelineRead)

    private val known = ArrayDeque<Known>()

    fun find(screen: Relief, key: Any): OverlayToolkit.OcrPipelineRead? {
        val at = known.indexOfFirst { it.key == key && it.screen.sameAs(screen) }
        if (at < 0) return null
        LiveStats.reusedReads++
        return known.removeAt(at).also(known::addLast).read
    }

    fun keep(screen: Relief, key: Any, read: OverlayToolkit.OcrPipelineRead) {
        known.addLast(Known(screen, key, read))
        if (known.size > 8) known.removeFirst()
    }

    fun forget() = known.clear()
}
