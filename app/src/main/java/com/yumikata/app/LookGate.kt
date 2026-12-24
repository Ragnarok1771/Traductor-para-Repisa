package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Rect
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Decide si una captura merece otra lectura (OCR), que es lo caro. La compara por muestreo con la última
 * leída ([OutsideChangeGate]) y espacia las lecturas de las escenas que se mueven sin traer texto nuevo.
 */
internal class LookGate {

    enum class Look { READ, SKIP, /** Algo cambia en este instante: conviene volver a mirar enseguida. */ SETTLING }

    private var seen: Bitmap? = null
    private var seenCrop: Rect? = null
    private val buffers = OutsideChangeGate.Buffers()
    private val grid = OutsideBlockGrid()
    private var compared = false
    private var skips = 0
    private var idleReads = 0
    private var readAtMs = 0L

    /** Cuándo hay que leer aunque no lleguen más imágenes: quedó un cambio sin leer. */
    var deadlineMs: Long? = null
        private set

    fun look(raw: Bitmap, crop: Rect, exclude: List<Rect>, animatedReadMs: Long, nowMs: Long): Look {
        deadlineMs = null
        val ref = seen
        if (ref == null || ref.width != raw.width || ref.height != raw.height || crop != seenCrop ||
            skips >= PinholeCalibration.GATE_RECONCILE_EVERY_SKIPS
        ) return Look.READ
        val seenNow = OutsideChangeGate.check(raw, ref, crop, exclude.map { OutsideChangeGate.Exclusion(it) }, buffers, grid)
        // La primera comparación no tiene otra anterior con la que saber qué se mueve: vale el recuento.
        val changed = seenNow.fired || !compared && seenNow.changedSamples >= PinholeCalibration.OUTSIDE_MIN_CHANGED_SAMPLES
        compared = true
        val look = when {
            changed || seenNow.volatileBlocks > 0 -> if (tooSoon(changed, animatedReadMs, nowMs)) Look.SKIP else Look.READ
            seenNow.pendingSettle -> Look.SETTLING
            else -> Look.SKIP
        }
        if (look != Look.READ) skips++
        return look
    }

    /** Si conviene esperar antes de leer: la escena no para, o los últimos cambios no trajeron texto nuevo. */
    fun tooSoon(changed: Boolean, animatedReadMs: Long, nowMs: Long): Boolean {
        val due = readAtMs + animatedReadMs
        val wait = nowMs < due && (!changed || idleReads >= IDLE_READS)
        deadlineMs = if (wait) due else null
        return wait
    }

    /** Se leyó una captura. [frame], si se da, pasa a ser de esta clase y es con la que se comparan las siguientes. */
    fun read(foundNew: Boolean, atMs: Long, frame: Bitmap? = null, crop: Rect? = null) {
        if (seen !== frame) seen?.recycle()
        seen = frame
        if (crop != seenCrop) compared = false
        seenCrop = crop
        readAtMs = atMs
        idleReads = if (foundNew) 0 else idleReads + 1
        skips = 0
        deadlineMs = null
    }

    fun forget() {
        read(foundNew = true, atMs = 0)
        grid.reset()
        compared = false
    }

    private companion object {
        /** Lecturas seguidas sin nada nuevo a partir de las que los cambios se dan por animación. */
        const val IDLE_READS = 3
    }
}

/** Ejecuta [work] y mira cada [everyMs] si el texto sigue ahí; si [gone], lo cancela y devuelve nulo. */
internal suspend fun <T : Any> unlessGone(everyMs: Long, gone: suspend () -> Boolean, work: suspend () -> T): T? =
    coroutineScope {
        val job = async { work() }
        while (withTimeoutOrNull(everyMs) { job.join() } == null) {
            if (gone()) {
                job.cancel()
                return@coroutineScope null
            }
        }
        job.await()
    }

/** Si en todas las zonas de [rects] hay ahora otra cosa que en [then]. */
internal fun allChanged(now: Bitmap, then: Bitmap, rects: List<Rect>): Boolean {
    if (now.width != then.width || now.height != then.height) return true
    return rects.all { zone ->
        val r = Rect(zone)
        if (!r.intersect(0, 0, now.width, now.height)) return@all false
        val a = IntArray(r.width())
        val b = IntArray(r.width())
        var total = 0
        var changed = 0
        for (y in r.top until r.bottom step 3) {
            now.getPixels(a, 0, r.width(), r.left, y, r.width(), 1)
            then.getPixels(b, 0, r.width(), r.left, y, r.width(), 1)
            for (x in a.indices step 3) {
                total++
                if (kotlin.math.abs(luma(a[x]) - luma(b[x])) > 40) changed++
            }
        }
        // Las letras ocupan alrededor de la quinta parte de su recuadro.
        changed * 12 > total
    }
}

private fun luma(p: Int) = ((p ushr 16 and 0xFF) * 77 + (p ushr 8 and 0xFF) * 150 + (p and 0xFF) * 29) ushr 8

/** Con los motores rápidos la traducción acaba antes y no se gasta ni una captura en vigilarla. */
internal const val WATCH_MIN_MS = 700L
