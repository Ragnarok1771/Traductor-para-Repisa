package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Rect
import com.yumikata.app.diagnostics.LiveStats

/**
 * Decide cuándo una captura merece otra lectura (OCR), que es lo caro. Todo sale de comparar relieves ([Relief]):
 * con la captura anterior, para saber qué se mueve ahora, y con la última leída, para saber qué hay nuevo.
 *
 *  - Nada cambió desde la última lectura: no se lee ([Look.SKIP]).
 *  - Cambió y aún se mueve (un menú que entra, un fundido): se vuelve a mirar enseguida ([Look.SETTLING]) hasta que
 *    se quede quieto o se agote [Performance.settleMs]. Lo que lleva moviéndose un buen rato es el fondo del juego y
 *    ya no cuenta, así que un menú o un diálogo quietos sobre una escena animada se leen sin esperar a la escena.
 *  - Cambió y hay algo nuevo y quieto: se lee ([Look.READ]). Si solo se mueve el fondo no hay texto que leer, y se
 *    repasa de tarde en tarde.
 *  - Van varias pantallas seguidas (alguien baja por un menú o pasa hojas): se espera a que se detenga en una, que es la
 *    que quiere leer, en lugar de leer las de paso. Un diálogo que avanza solo o que se escribe letra a letra no cuenta
 *    como pantalla nueva tan seguida, y la espera tiene tope ([BURST_MAX_MS]).
 */
internal class LookGate {

    enum class Look { READ, SKIP, /** Algo cambia en este instante: conviene volver a mirar enseguida. */ SETTLING }

    private val sampler = Relief.Sampler()
    private var last: Relief? = null
    /** Memoria que ya nadie mira, para la captura siguiente. */
    private var spare: Relief? = null
    /** La última captura leída y lo que entonces no se miraba. */
    private var seen: Relief? = null
    /** Desde cuándo se mueve cada bloque sin parar, y la última vez que se movió. */
    private var movingSince = LongArray(0)
    private var movedAt = LongArray(0)
    private var waitingSince = 0L
    private var skips = 0
    private var idleReads = 0
    private var readAtMs = 0L

    /** Cuándo hay que leer aunque no lleguen más imágenes: quedó un cambio sin leer. */
    var deadlineMs: Long? = null
        private set

    /** Cuándo volver a mirar, sin obligar a leer, por si se paró lo que se movía al leer: si todo se para no llega otra imagen que avise. */
    var recheckAtMs: Long? = null
        private set

    /** Bloques que ya no son los de la última lectura, y cuántos de ellos están quietos. */
    var changed = 0
        private set
    private var fresh = 0

    /** Bloques que llevan un buen rato moviéndose sin parar: el fondo del juego. */
    var background = BooleanArray(0)
        private set

    /** Lo que era fondo en la última lectura, y por eso no se leyó: si se para, puede ser el final de una frase. */
    private var unread = BooleanArray(0)

    /** Cuándo cambió de golpe la pantalla las últimas veces, de más antigua a más nueva. */
    private val turns = ArrayDeque<Long>()
    private var wasMoving = false
    private var lastMoveAt = 0L

    /** Hasta cuándo no se vuelve a esperar a que se pare: acaba de no pararse en todo el plazo. */
    private var restlessUntil = 0L
    private var livelyUntil = 0L

    /** Algo empezó a moverse hace un momento: la siguiente mirada no espera el intervalo entero. */
    fun lively(nowMs: Long) = nowMs < livelyUntil

    /**
     * [forced]: hay que leer aunque nada haya cambiado, pero no a mitad de un movimiento. [input]: se acaba de pulsar
     * algo, así que lo nuevo y quieto se lee ya.
     */
    fun look(
        raw: Bitmap, crop: Rect, exclude: List<Rect>, pace: Performance, nowMs: Long, forced: Boolean = false, input: Boolean = false,
        readGapMs: Long = 0,
    ): Look {
        deadlineMs = null
        recheckAtMs = null
        val previous = last
        val now = sampler.sample(raw, crop, spare)
        spare = previous?.takeIf { it !== seen }
        val before = previous?.takeIf { it.fits(now) }
        if (seen?.fits(now) == false) seen = null
        last = now
        if (movingSince.size != now.blocks) {
            movingSince = LongArray(now.blocks)
            movedAt = LongArray(now.blocks)
        }
        if (background.size != now.blocks) background = BooleanArray(now.blocks)
        val mask = now.mask(exclude)
        val moved = before?.let { now.changed(it, mask) }
        val new = seen?.let { now.changed(it, mask) }
        var moving = 0
        var stirred = 0
        changed = 0
        fresh = 0
        for (b in 0 until now.blocks) {
            val moves = moved?.get(b) == true
            if (moves) {
                if (movingSince[b] == 0L) movingSince[b] = nowMs
                movedAt[b] = nowMs
                if (nowMs - movingSince[b] < BACKGROUND_MS) moving++
                if (movingSince[b] == nowMs) stirred++
            } else if (nowMs - movedAt[b] >= CALM_MS) movingSince[b] = 0
            background[b] = movingSince[b] != 0L && nowMs - movingSince[b] >= BACKGROUND_MS && moves
            val halted = movingSince[b] == 0L && unread.getOrNull(b) == true
            if (new == null || new[b] || halted) {
                changed++
                if (moved != null && !moves && now.hasInk(b, mask)) fresh++
            }
        }
        if (stirred >= SCREEN_BLOCKS) {
            if (!wasMoving) turns.addLast(nowMs)
            if (turns.size > BURST_TURNS) turns.removeFirst()
        }
        wasMoving = moving >= MOVING_BLOCKS
        if (wasMoving) lastMoveAt = nowMs
        val net = skips >= PinholeCalibration.GATE_RECONCILE_EVERY_SKIPS
        if (!forced && !net && changed == 0) return skip().also { if (unread.any { it }) recheckAtMs = nowMs + CALM_MS }
        if (waitingSince == 0L) waitingSince = nowMs
        // Una sola captura no dice si la pantalla está quieta.
        if (moved == null) return Look.SETTLING
        if (moving >= MOVING_BLOCKS && nowMs >= restlessUntil) {
            livelyUntil = nowMs + LIVELY_MS
            // Si no hay nada quieto que leer no se pierde nada por esperar un poco más.
            if (nowMs - waitingSince < if (fresh == 0) BACKGROUND_MS else pace.settleMs) return Look.SETTLING
            restlessUntil = nowMs + RESTLESS_MS
        }
        // Lo que se tarda entre una y otra dice cuánto hay que esperar para saber que se ha detenido.
        val rhythm = turns.zipWithNext { a, b -> b - a }.maxOrNull()
        if (turns.size == BURST_TURNS && rhythm != null && rhythm <= BURST_GAP_MS && nowMs - waitingSince < BURST_MAX_MS &&
            nowMs - lastMoveAt < rhythm + BURST_SLACK_MS
        ) return Look.SETTLING
        // Un repaso del fondo mira también lo que no para.
        if (!forced && fresh == 0) background.fill(false)
        if (!forced && !net) {
            val due = readAtMs + when {
                fresh == 0 -> maxOf(readGapMs, pace.restingReadMs)
                fresh < FRESH_BLOCKS -> maxOf(readGapMs, pace.animatedReadMs)
                idleReads < IDLE_READS || input && fresh >= SCREEN_BLOCKS -> 0
                else -> maxOf(readGapMs, pace.animatedReadMs)
            }
            if (nowMs < due) return skip().also { deadlineMs = due }
        }
        if (changed > 0) LiveStats.add(LiveStats.Stage.SETTLE, nowMs - waitingSince)
        waitingSince = 0
        return Look.READ
    }

    private fun skip(): Look {
        skips++
        waitingSince = 0
        return Look.SKIP
    }

    /** Se leyó la última captura mirada. */
    fun read(foundNew: Boolean, atMs: Long) {
        seen = last
        unread = background.copyOf()
        readAtMs = atMs
        idleReads = if (foundNew) 0 else idleReads + 1
        skips = 0
        deadlineMs = null
        recheckAtMs = if (unread.any { it }) atMs + CALM_MS else null
    }

    /** Si lo que hay en cada zona de [rects] ya no es lo de la última lectura. */
    fun goneSinceRead(rects: List<Rect>): List<Boolean> {
        val now = last
        val then = seen
        return rects.map { now != null && then != null && now.fits(then) && now.difference(then, it) > Relief.GONE }
    }

    /** Una copia de lo que se acaba de mirar, para comprobar más tarde si sigue ahí. */
    fun remember(): Relief? = last?.copy()

    fun forget() {
        seen = null
        last = null
        spare = null
        movingSince.fill(0)
        movedAt.fill(0)
        waitingSince = 0
        idleReads = 0
        skips = 0
        readAtMs = 0
        restlessUntil = 0
        livelyUntil = 0
        deadlineMs = null
        turns.clear()
        wasMoving = false
        unread = BooleanArray(0)
        recheckAtMs = null
    }

    companion object {
        /** Entre una mirada y la siguiente mientras se espera a que la pantalla se pare. */
        const val STEP_MS = 100L

        /** Lo que lleva moviéndose sin parar más que esto es el fondo del juego, no un menú que entra. */
        private const val BACKGROUND_MS = 1_600L
        /** Y deja de serlo tras este rato quieto. */
        private const val CALM_MS = 700L
        private const val RESTLESS_MS = 4_000L
        private const val LIVELY_MS = 1_000L
        /** Un cursor o un diálogo que se escribe mueven menos bloques que esto; un menú que entra, muchos más. */
        private const val MOVING_BLOCKS = 4
        /** Una palabra corta ocupa al menos estos bloques. */
        private const val FRESH_BLOCKS = 2
        /** Un diálogo o un menú ocupan al menos estos; un personaje que se para, menos. */
        private const val SCREEN_BLOCKS = 8
        /** Tres pantallas nuevas, con menos de esto entre una y otra, son alguien que va de paso. */
        private const val BURST_TURNS = 3
        private const val BURST_GAP_MS = 700L
        private const val BURST_SLACK_MS = 100L
        /** Aunque no pare, al cabo de esto se lee la que haya. */
        private const val BURST_MAX_MS = 1_500L
        /** Lecturas seguidas sin nada nuevo a partir de las que los cambios se dan por animación. */
        private const val IDLE_READS = 3
    }
}

/**
 * El relieve de una captura: cuánto cambia la luz de cada punto a su vecino, muestreado. Las letras y los bordes de
 * un menú son casi todo el relieve de una pantalla; un fundido, un desplazamiento o un texto distinto lo cambian, y
 * un fondo liso que cambia de color, no. Cuesta un par de milisegundos y unos 200 KB.
 */
internal class Relief private constructor(
    val crop: Rect, private val cols: Int, private val rows: Int, private val rowStep: Int,
    private val slope: ByteArray,
) {
    private val across = (crop.width() + BLOCK - 1) / BLOCK
    val blocks = across * ((crop.height() + BLOCK - 1) / BLOCK)

    fun fits(other: Relief) = crop == other.crop && rowStep == other.rowStep

    fun copy() = Relief(Rect(crop), cols, rows, rowStep, slope.copyOf())

    private fun block(row: Int, col: Int) = row * rowStep / BLOCK * across + col * COL_STEP / BLOCK

    /** Lo que no se mira: lo nuestro y lo excluido. Nulo si se mira todo. */
    fun mask(rects: List<Rect>): BooleanArray? {
        if (rects.isEmpty()) return null
        val out = BooleanArray(slope.size)
        for (r in rects) forEachRow(r) { from, to -> out.fill(true, from, to) }
        return out
    }

    /** Los puntos de [r], como tramos de [slope]. */
    private inline fun forEachRow(r: Rect, run: (from: Int, to: Int) -> Unit) {
        val left = ((r.left - crop.left).coerceAtLeast(0) + COL_STEP - 1) / COL_STEP
        val right = ((r.right - crop.left).coerceAtLeast(0) + COL_STEP - 1) / COL_STEP
        val top = ((r.top - crop.top).coerceAtLeast(0) + rowStep - 1) / rowStep
        val bottom = ((r.bottom - crop.top).coerceAtLeast(0) + rowStep - 1) / rowStep
        if (left >= minOf(right, cols)) return
        for (row in top until minOf(bottom, rows)) run(row * cols + left, row * cols + minOf(right, cols))
    }

    /** Los bloques cuyo relieve ya no es el de [other]. */
    fun changed(other: Relief, mask: BooleanArray?): BooleanArray {
        val diff = IntArray(blocks)
        val mine = IntArray(blocks)
        val theirs = IntArray(blocks)
        var i = 0
        for (row in 0 until rows) for (col in 0 until cols) {
            val a = slope[i].toInt()
            val c = other.slope[i].toInt()
            if ((a != 0 || c != 0) && mask?.get(i) != true) {
                val b = block(row, col)
                diff[b] += kotlin.math.abs(a - c)
                mine[b] += kotlin.math.abs(a)
                theirs[b] += kotlin.math.abs(c)
            }
            i++
        }
        return BooleanArray(blocks) { diff[it] > MIN_INK && diff[it] > CHANGED * maxOf(mine[it], theirs[it]) }
    }

    fun hasInk(b: Int, mask: BooleanArray?): Boolean {
        var ink = 0
        val top = b / across * BLOCK / rowStep
        for (row in top until minOf(top + BLOCK / rowStep + 2, rows)) {
            val from = b % across * BLOCK / COL_STEP
            for (col in from until minOf(from + BLOCK / COL_STEP, cols)) {
                val i = row * cols + col
                if (block(row, col) == b && mask?.get(i) != true) ink += kotlin.math.abs(slope[i].toInt())
            }
        }
        return ink > MIN_INK
    }

    /** De 0 (lo mismo) a 1 (otra cosa), solo dentro de [r]. */
    fun difference(other: Relief, r: Rect): Float {
        var diff = 0
        var mine = 0
        var theirs = 0
        forEachRow(r) { from, to ->
            for (i in from until to) {
                val a = slope[i].toInt()
                val c = other.slope[i].toInt()
                diff += kotlin.math.abs(a - c)
                mine += kotlin.math.abs(a)
                theirs += kotlin.math.abs(c)
            }
        }
        return if (diff <= MIN_INK) 0f else minOf(1f, diff.toFloat() / maxOf(mine, theirs))
    }

    /** Los bloques que no son idénticos salvo el temblor de la captura: solo lo demás se da por ya leído. */
    fun differing(other: Relief, mask: BooleanArray?): BooleanArray {
        val diff = IntArray(blocks)
        var i = 0
        for (row in 0 until rows) for (col in 0 until cols) {
            val d = kotlin.math.abs(slope[i] - other.slope[i])
            if (d > NOISE && mask?.get(i) != true) diff[block(row, col)] += d
            i++
        }
        return BooleanArray(blocks) { diff[it] > SAME_INK }
    }

    /** Si lo que hay en [r] deja bastante relieve como para reconocerlo por él. */
    fun vouches(r: Rect): Boolean {
        var ink = 0
        var points = 0
        forEachRow(r) { from, to ->
            points += to - from
            for (i in from until to) ink += kotlin.math.abs(slope[i].toInt())
        }
        return ink >= points * 2
    }

    /** Dónde cae el bloque [b] en la captura. */
    fun rectOf(b: Int) = Rect(0, 0, BLOCK, BLOCK).apply {
        offset(crop.left + b % across * BLOCK, crop.top + b / across * BLOCK)
        intersect(crop)
    }

    /** Pone en [rects] lo que hay en [other]: lo que tapan las cajas sigue siendo lo que se leyó antes de taparlo. */
    fun patch(other: Relief, rects: List<Rect>) {
        for (r in rects) forEachRow(r) { from, to -> other.slope.copyInto(slope, from, from, to) }
    }

    class Sampler {
        private var row = IntArray(0)

        fun sample(raw: Bitmap, crop: Rect, reuse: Relief? = null): Relief {
            val area = Rect(crop).apply { if (!intersect(0, 0, raw.width, raw.height)) setEmpty() }
            val step = maxOf(2, area.height() / ROWS)
            val cols = maxOf(0, (area.width() - REACH + COL_STEP - 1) / COL_STEP)
            val rows = (area.height() + step - 1) / step
            val slope = reuse?.takeIf { it.crop == area && it.rowStep == step }?.slope ?: ByteArray(cols * rows)
            if (row.size < area.width()) row = IntArray(area.width())
            var i = 0
            for (y in 0 until rows) {
                raw.getPixels(row, 0, area.width(), area.left, area.top + y * step, area.width(), 1)
                for (c in 0 until cols) {
                    val x = c * COL_STEP
                    val d = (luma(row[x + REACH]) - luma(row[x])) / 2
                    slope[i++] = if (d in -FLAT..FLAT) 0 else d.toByte()
                }
            }
            return Relief(area, cols, rows, step, slope)
        }
    }

    companion object {
        /** A partir de esta diferencia lo que hay en una zona es otro texto, o el mismo en otro sitio. */
        const val GONE = 0.6f

        private const val BLOCK = 32
        private const val ROWS = 216
        private const val COL_STEP = 2
        /** Entre dos puntos a esta distancia cabe el borde de un trazo, también suavizado. */
        private const val REACH = 3
        /** Medias luces: por debajo no es un trazo que se pueda leer. */
        private const val FLAT = 6
        private const val MIN_INK = 60
        private const val CHANGED = 0.35f
        private const val NOISE = 4
        private const val SAME_INK = 40
    }
}

private fun luma(p: Int) = ((p ushr 16 and 0xFF) * 77 + (p ushr 8 and 0xFF) * 150 + (p and 0xFF) * 29) ushr 8

/** Entre miradas mientras algo acaba de moverse sin dejar nada que leer (un fundido, una pantalla que carga). */
internal const val LIVELY_PACE_MS = 250L
