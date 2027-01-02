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
 *  - La escena no para (se camina, se gira la cámara, hay un combate): lo que se mueve con ella no se lee. Se lee solo lo
 *    que lleva escrito encima ([Strokes]) y aún no se ha leído, y de tarde en tarde se repasa todo por si algo se escapó.
 *    Cuando se para, primero lo que parece letra y después, sin prisa, el paisaje.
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

    /** Lo que no se leyó en la última lectura, o se ha movido desde entonces con la escena: si se para, hay que leerlo. */
    private var unread = BooleanArray(0)

    private val strokes = Strokes()
    /** Desde cuándo no para la escena, y miradas seguidas en las que no se movió. */
    private var sceneSince = 0L
    private var sceneAt = 0L
    private var stillLooks = 0
    /** Miradas seguidas esperando a que un texto recién salido se confirme. */
    private var peeks = 0
    /** Cuándo se leyó todo por última vez, sin dejar nada de la escena por leer. */
    private var sweptAtMs = 0L
    private var tookMs = 0L
    /** Bloques leídos en una escena en marcha para nada: un personaje quieto en el centro tiene trazos que tampoco se mueven. */
    private var barren = BooleanArray(0)
    private var anchoredAt = LongArray(0)
    /** Cuándo salió de golpe otra cosa en cada bloque, con la escena en marcha. */
    private var arrivedAt = LongArray(0)
    private var lookedAt = 0L
    /** Cómo es el paisaje mientras se mueve, y cómo era la última vez que se paró y leerlo no trajo nada. */
    private var landscape = Looks(0, 0)
    private var useless = Looks(0, 0)
    /** Si se está leyendo el paisaje recién parado, y cuándo se leyó así por última vez. */
    private var halted = false
    private var haltReadAt = 0L
    private var haltBefore = -HALTS_MS
    /** Bloques que se mueven en una mirada cualquiera de esta escena. */
    private var usualSway = 0
    private var eager = false

    /** Con la escena en marcha, o recién parada y sin leer todavía, los textos ya leídos que siguen donde estaban; si no, nulo. */
    var held: BooleanArray? = null
        private set

    /** Se lee todo con la escena en marcha, por si algo se escapó. */
    var sweeping = false
        private set

    /** Qué llevó a la última lectura, para el diagnóstico y para saber qué se puede ahorrar. */
    var why = Why.CHANGE
        private set

    enum class Why(val title: String) {
        FIRST("primera imagen"), SWEEP("repaso con la escena en marcha"), START("la escena empezaba a moverse"), STOP("la escena se paró"),
        LOST("se perdió la referencia"), FORCED("comprobación pendiente"), PERIODIC("repaso del fondo"), CHANGE("pantalla nueva"), MOVING("texto con la escena en marcha"),
    }

    /** Cuántos bloques parecen letras y cuántos tienen algo dibujado: el mismo paisaje, parado o en marcha, da casi lo mismo, y un menú, no. */
    private class Looks(val sharp: Int, val inked: Int) {
        fun like(o: Looks) = o.sharp >= SCREEN_BLOCKS && sharp * 10 in o.sharp * 6..o.sharp * 16 && inked * 10 in o.inked * 8..o.inked * 12
    }

    private fun looks() = Looks(strokes.sharp.count { it }, strokes.inked)

    /** Cuándo cambió de golpe la pantalla las últimas veces, de más antigua a más nueva. */
    private val turns = ArrayDeque<Long>()
    private var wasMoving = false
    private var lastMoveAt = 0L

    private var livelyUntil = 0L

    /** Algo empezó a moverse hace un momento: la siguiente mirada no espera el intervalo entero. */
    fun lively(nowMs: Long) = nowMs < livelyUntil || eager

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
        held = null
        sweeping = false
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
        if (unread.size != now.blocks) unread = BooleanArray(now.blocks)
        if (barren.size != now.blocks) {
            barren = BooleanArray(now.blocks)
            anchoredAt = LongArray(now.blocks)
            arrivedAt = LongArray(now.blocks)
        }
        val mask = now.mask(exclude)
        val moved = before?.let { now.changed(it, mask, light = minOf(Relief.LIGHT, Math.pow(Relief.LIGHT_STEP.toDouble(), (nowMs - lookedAt) / STEP_MS.toDouble()).toFloat())) }
        val new = seen?.let { now.changed(it, mask, light = Relief.LIGHT) }
        lookedAt = nowMs
        strokes.follow(now, before, mask)
        if ((moved?.count { it } ?: 0) >= MOVING_BLOCKS) {
            // Si la pantalla se queda quieta no llegan imágenes ni hay miradas: un hueco largo es que paró.
            if (sceneSince == 0L || nowMs - sceneAt > pace.intervalSec * 1_000 + tookMs + CALM_MS) {
                sceneSince = nowMs
                usualSway = 0
            }
            sceneAt = nowMs
            stillLooks = 0
        } else if (++stillLooks >= 2) sceneSince = 0
        LiveStats.inMotion = sceneSince != 0L
        val scene = moved != null && sceneSince != 0L && nowMs - sceneSince >= pace.settleMs
        eager = sceneSince != 0L && pace != Performance.BATTERY
        if (scene) return duringScene(now, moved!!, new, pace, nowMs, forced, readGapMs)
        var moving = 0
        var stirred = 0
        var debt = 0
        var unsettled = 0
        changed = 0
        fresh = 0
        for (b in 0 until now.blocks) {
            val moves = moved?.get(b) == true
            if (moves) {
                if (movingSince[b] == 0L) movingSince[b] = nowMs
                movedAt[b] = nowMs
                if (nowMs - movingSince[b] < BACKGROUND_MS) moving++
                if (movingSince[b] == nowMs) stirred++
                // Lo que se mueve con la escena ya parada no es paisaje que quedó por leer: es algo que acaba de salir.
                if (sceneSince == 0L) unread[b] = false
            } else if (nowMs - movedAt[b] >= CALM_MS) movingSince[b] = 0
            background[b] = movingSince[b] != 0L && nowMs - movingSince[b] >= BACKGROUND_MS && moves
            val halted = movingSince[b] == 0L && unread[b]
            if (new == null || new[b] || halted) {
                changed++
                if (moved != null && !moves && now.hasInk(b, mask)) if (unread[b] && !strokes.sharp[b]) debt++ else {
                    fresh++
                    if (unread[b]) unsettled++
                }
            }
        }
        // Al pararse la escena, el paisaje también está quieto y es nuevo: lo que parece letra va antes.
        val scenery = debt >= SCREEN_BLOCKS
        // Hojas y piedras también parecen letras: si es el paisaje de antes, parado, no corre prisa.
        val halt = unsettled >= SCREEN_BLOCKS * 3 && looks().let { it.like(landscape) || it.like(useless) }
        if (halt) fresh -= unsettled
        val urgent = fresh
        if (!halt && (!scenery || fresh * 4 >= now.blocks)) fresh += debt
        if (stirred >= SCREEN_BLOCKS) {
            if (!wasMoving) turns.addLast(nowMs)
            if (turns.size > BURST_TURNS) turns.removeFirst()
        }
        wasMoving = moving >= MOVING_BLOCKS
        if (wasMoving) lastMoveAt = nowMs
        val net = skips >= PinholeCalibration.GATE_RECONCILE_EVERY_SKIPS
        if (!forced && !net && changed == 0) return skip().also {
            recheckAtMs = if (sceneSince != 0L) nowMs + STEP_MS else if (unread.any { it }) nowMs + CALM_MS else null
        }
        if (waitingSince == 0L) waitingSince = nowMs
        // Una sola captura no dice si la pantalla está quieta.
        if (moved == null) return Look.SETTLING
        if (moving >= MOVING_BLOCKS) {
            livelyUntil = nowMs + LIVELY_MS
            if (nowMs - waitingSince < pace.settleMs) return Look.SETTLING
        }
        // Lo que se tarda entre una y otra dice cuánto hay que esperar para saber que se ha detenido.
        val rhythm = turns.zipWithNext { a, b -> b - a }.maxOrNull()
        if (turns.size == BURST_TURNS && rhythm != null && rhythm <= BURST_GAP_MS && nowMs - waitingSince < BURST_MAX_MS &&
            nowMs - lastMoveAt < rhythm + BURST_SLACK_MS
        ) return Look.SETTLING
        if (halt && !forced && !net && fresh < FRESH_BLOCKS) {
            val due = haltDue(pace, readGapMs)
            return if (nowMs < due) skip().also { deadlineMs = due; recheckAtMs = nowMs + CALM_MS } else readHalt()
        }
        val rested = maxOf(sweptAtMs, readAtMs) + maxOf(readGapMs, rest(pace.animatedReadMs, pace.restingReadMs * 2))
        if ((scenery || halt) && fresh == urgent && (fresh > 0 || forced) && nowMs < rested) {
            // Lo que parece letra, ya; el paisaje se queda sin leer hasta que toque.
            val near = spread(BooleanArray(now.blocks) { !unread[it] || !halt && strokes.sharp[it] }, now)
            for (b in 0 until now.blocks) if (unread[b] && !near[b]) background[b] = true
            held = strokes.held
            if (!forced && !net && fresh < FRESH_BLOCKS) return skip().also { deadlineMs = rested }
        } else if (scenery && fresh == 0 && !forced && nowMs < rested) return skip().also { deadlineMs = rested }
        // Un repaso del fondo mira también lo que no para.
        else if (!forced && fresh == 0) background.fill(false)
        if (!forced && !net) {
            val due = readAtMs + when {
                fresh == 0 -> maxOf(readGapMs, pace.restingReadMs)
                fresh < FRESH_BLOCKS -> maxOf(readGapMs, pace.animatedReadMs)
                idleReads < IDLE_READS || input && fresh >= SCREEN_BLOCKS -> 0
                else -> maxOf(readGapMs, pace.animatedReadMs)
            }
            if (nowMs < due) return skip().also {
                deadlineMs = due
                // La última letra de un diálogo se ve moverse y ya no llega otra imagen: hay que mirar otra vez para saber que acabó.
                if (moved.any { it }) recheckAtMs = nowMs + STEP_MS
            }
        }
        if (changed > 0) LiveStats.add(LiveStats.Stage.SETTLE, nowMs - waitingSince)
        waitingSince = 0
        why = when {
            seen == null -> if (readAtMs == 0L) Why.FIRST else Why.LOST
            moving >= MOVING_BLOCKS -> Why.START
            debt >= SCREEN_BLOCKS -> Why.STOP
            forced -> Why.FORCED
            fresh == 0 -> Why.PERIODIC
            else -> Why.CHANGE
        }
        return Look.READ
    }

    /** Cuándo toca leer entero el paisaje que se acaba de parar: pararse un momento y seguir no es una pantalla nueva cada vez. */
    private fun haltDue(pace: Performance, readGapMs: Long) = haltReadAt + maxOf(readGapMs, pace.restingReadMs * if (useless.sharp > 0 || haltReadAt - haltBefore < HALTS_MS) 2 else 1)

    private fun readHalt(): Look {
        halted = true
        why = Why.STOP
        waitingSince = 0
        background.fill(false)
        return Look.READ
    }

    /** La escena no para: lo que hay que leer es lo que lleva escrito encima y aún no se ha leído. */
    private fun duringScene(now: Relief, moved: BooleanArray, new: BooleanArray?, pace: Performance, nowMs: Long, forced: Boolean, readGapMs: Long): Look {
        waitingSince = 0
        wasMoving = true
        lastMoveAt = nowMs
        turns.clear()
        val due = BooleanArray(now.blocks)
        val soon = BooleanArray(now.blocks)
        for (b in 0 until now.blocks) {
            if (moved[b]) movedAt[b] = nowMs
            // Donde no había nada que leer puede salir luego un aviso: solo cuenta mientras siga lo mismo.
            if (strokes.anchored[b]) anchoredAt[b] = nowMs else if (nowMs - anchoredAt[b] > CALM_MS) barren[b] = false
            if (strokes.held[b]) continue
            if (strokes.clearer[b]) barren[b] = false
            if (moved[b] || strokes.clearer[b]) unread[b] = true
            if (!unread[b] && new?.get(b) == false) continue
            due[b] = strokes.anchored[b]
            soon[b] = strokes.sharp[b]
        }
        now.lonely(due)
        now.lonely(soon)
        changed = due.count { it }
        for (b in strokes.replaced(now)) arrivedAt[b] = nowMs
        val sway = moved.count { it }
        if (sway * 3 >= usualSway) {
            landscape = looks()
            usualSway = if (usualSway == 0) sway else (usualSway * 3 + sway) / 4
        } else if (changed >= SCREEN_BLOCKS && !forced && seen != null && looks().like(landscape)) {
            // Medio paisaje se quedó fijo de golpe: no es texto, es que la cámara se paró.
            if (nowMs >= haltDue(pace, readGapMs)) return readHalt()
            LiveStats.scenerySkips++
            for (b in 0 until now.blocks) if (nowMs - arrivedAt[b] <= ARRIVED_MS) unread[b] = false
            return skip().also { recheckAtMs = nowMs + STEP_MS }
        }
        if (seen == null || nowMs >= sweptAtMs + maxOf(readGapMs, rest(pace.restingReadMs * SWEEP, pace.restingReadMs * SWEEP * 2))) {
            background.fill(false)
            sweeping = true
            why = if (seen == null) Why.LOST else Why.SWEEP
            return Look.READ
        }
        if (changed == 0 && !forced) {
            LiveStats.scenerySkips++
            if (soon.any { it } && ++peeks <= MAX_PEEKS) return Look.SETTLING
            if (soon.none { it }) peeks = 0
            return skip().also { recheckAtMs = nowMs + STEP_MS * 2 }
        }
        // Donde ya se leyó y no había nada solo se vuelve de tarde en tarde, aunque haya otra cosa que leer.
        if (nowMs < readAtMs + maxOf(readGapMs, rest(pace.animatedReadMs, pace.restingReadMs * 2))) for (b in due.indices) if (barren[b]) due[b] = false
        val worthy = due.count { it }
        // Y algo muy pequeño, si las últimas lecturas no trajeron nada, espera a que se haya descansado lo que costó leer.
        val soonest = if (worthy < SCREEN_BLOCKS && idleReads >= 2) readAtMs + tookMs * WORK_SHARE else 0
        if (!forced && (worthy == 0 || nowMs < soonest)) return skip().also { recheckAtMs = if (worthy == 0) nowMs + CALM_MS else maxOf(soonest, nowMs + STEP_MS) }
        // Casi todo lo que parece texto acaba de salir y aún no se sabe si está fijo: en la siguiente mirada se lee junto.
        if (!forced && soon.count { it }.let { it >= SCREEN_BLOCKS && worthy * 2 < it } && ++peeks <= MAX_PEEKS) return Look.SETTLING
        peeks = 0
        val area = spread(due, now)
        for (b in 0 until now.blocks) background[b] = !area[b]
        held = strokes.held
        why = if (forced) Why.FORCED else Why.MOVING
        return Look.READ
    }

    /**
     * Lo que se espera antes de volver a leer algo que seguramente no trae texto: más cuanto más caro es leer y más lecturas
     * seguidas no han traído nada, hasta [most]. Un texto nuevo a la vista no pasa por aquí.
     */
    private fun rest(least: Long, most: Long): Long {
        var ms = maxOf(least, tookMs * WORK_SHARE)
        repeat(idleReads) { ms += ms / 2 }
        return minOf(ms, maxOf(most, tookMs * WORK_SHARE)).also { LiveStats.restMs = it }
    }

    /** Los bloques de [from] con un poco de margen: el final de un renglón puede tener muy pocos trazos. */
    private fun spread(from: BooleanArray, now: Relief) = BooleanArray(from.size) { b -> now.around(b).any { from[it] } }

    private fun skip(): Look {
        skips++
        waitingSince = 0
        return Look.SKIP
    }

    /** Se leyó la última captura mirada, tomada en [atMs]; costó [tookMs] y ahora se sabe que hay texto en [texts], en la captura. */
    fun read(foundNew: Boolean, atMs: Long, tookMs: Long = 0, texts: List<Rect> = emptyList()) {
        seen = last
        // Un texto que ya se conocía y sigue igual no se ha dejado sin leer.
        unread = BooleanArray(background.size) { background[it] && held?.get(it) != true }
        strokes.learn(background, keep = held)
        if (background.none { it }) sweptAtMs = atMs
        // Hallar algo en un sitio no dice nada de los demás, y donde no había ni un trazo no se ha descartado nada.
        if (held != null) last?.let { now -> for (b in background.indices) if (!background[b]) barren[b] = strokes.anchored[b] && now.around(b).none { a -> texts.any { Rect.intersects(it, now.rectOf(a)) } } }
        if (halted) {
            haltBefore = haltReadAt
            haltReadAt = atMs
            useless = if (foundNew) Looks(0, 0) else looks()
        }
        halted = false
        if (tookMs > 0) this.tookMs = if (this.tookMs == 0L) tookMs else (this.tookMs * 2 + tookMs) / 3
        readAtMs = atMs
        LiveStats.readFor(why.title)
        if (!foundNew) {
            LiveStats.readsNothingNew++
            if (texts.isEmpty()) LiveStats.readsEmpty++
        }
        idleReads = if (foundNew) idleReads / 2 else minOf(idleReads + 1, MAX_IDLE)
        skips = 0
        deadlineMs = null
        recheckAtMs = if (sceneSince != 0L) atMs + tookMs + STEP_MS else if (unread.any { it }) atMs + CALM_MS else null
    }

    /**
     * Se quitaron las traducciones de [rects] porque su texto cambió: ahí queda algo por leer, y si no hay nada escrito no se lee.
     * Falso con la escena quieta: entonces hay que leer ya, que una pantalla puede cambiar un texto por otro muy parecido.
     */
    fun lifted(rects: List<Rect>): Boolean {
        val now = last ?: return false
        idleReads = minOf(idleReads, 1)
        if (sceneSince == 0L) return false
        val there = BooleanArray(now.blocks) { b -> rects.any { Rect.intersects(it, now.rectOf(b)) } }
        strokes.release(there)
        for (b in there.indices) if (there[b]) {
            unread[b] = true
            barren[b] = false
            background[b] = false
        }
        return true
    }

    /** Si la lectura que se acaba de decidir mira en [rect], al menos en la mayor parte. */
    fun looksAt(rect: Rect): Boolean {
        val now = last ?: return true
        val there = background.indices.filter { Rect.intersects(rect, now.rectOf(it)) }
        return there.count { background[it] } * 2 < there.size
    }

    /** Si lo que hay en cada zona de [rects] ya no es lo de la última lectura. */
    fun goneSinceRead(rects: List<Rect>): List<Boolean> {
        val now = last
        val then = seen
        return rects.map { now != null && then != null && now.fits(then) && now.left(then, it) }
    }

    /** Una copia de lo que se acaba de mirar, para comprobar más tarde si sigue ahí. */
    fun remember(): Relief? = last?.also { it.steady = strokes.ages() }?.copy()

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
        sceneSince = 0
        stillLooks = 0
        peeks = 0
        sweptAtMs = 0
        eager = false
        held = null
        barren = BooleanArray(0)
        landscape = Looks(0, 0)
        useless = Looks(0, 0)
        haltReadAt = 0
        haltBefore = -HALTS_MS
        strokes.forget()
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
        private const val MAX_IDLE = 6
        /** Con la escena en marcha se repasa todo cada tantas veces el descanso del modo, y hasta el doble si no trae nada. */
        private const val SWEEP = 3
        /** Lo que no trae texto nuevo se lee a razón de una parte de trabajo por cada tantas de descanso. */
        private const val WORK_SHARE = 4
        private const val MAX_PEEKS = 4
        /** Dos paradas leídas con menos de esto entre una y otra son alguien que anda a tirones. */
        private const val HALTS_MS = 15_000L
        /** Lo que salió como mucho este rato antes de pararse la escena no es paisaje. */
        private const val ARRIVED_MS = 500L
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

    fun copy() = Relief(Rect(crop), cols, rows, rowStep, slope.copyOf()).also { it.steady = steady }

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

    /** Los bloques cuyo relieve ya no es el de [other]; sin contar un cambio de luz de la pantalla entera de hasta [light] veces. */
    fun changed(other: Relief, mask: BooleanArray?, light: Float = 1f): BooleanArray {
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
        val out = BooleanArray(blocks) { diff[it] > MIN_INK && diff[it] > CHANGED * maxOf(mine[it], theirs[it]) }
        if (light <= 1f || out.none { it }) return out
        // Lo mismo con otra luz (una nube, un fundido, un menú que oscurece lo de detrás) tiene los mismos bordes, todos más fuertes
        // o más débiles a la vez. La luz se saca de los que se ven en las dos; donde quedan muy pocos, de la pantalla entera.
        val a = FloatArray(blocks)
        val c = FloatArray(blocks)
        forEachPoint(mask) { at, b, here ->
            val there = other.slope[at].toInt()
            if (here * there > 0) { a[b] += kotlin.math.abs(here).toFloat(); c[b] += kotlin.math.abs(there).toFloat() }
        }
        val whole = a.sum() / maxOf(1f, c.sum())
        // Si cambia solo una parte no es la luz: es un texto que aparece poco a poco.
        if (whole in 1 / SOME_LIGHT..SOME_LIGHT || a.sum() * 2 < mine.sum() && c.sum() * 2 < theirs.sum()) return out
        val lit = FloatArray(blocks) { if (minOf(a[it], c[it]) > MIN_INK) a[it] / c[it] else whole }
        for (b in lit.indices) if (lit[b] !in 1 / light..light) lit[b] = 1f
        val left = FloatArray(blocks)
        // Los bordes que al oscurecer quedan por debajo de lo que se mira no cuentan.
        forEachPoint(mask) { at, b, here -> if (out[b]) left[b] += maxOf(0f, kotlin.math.abs(here - other.slope[at] * lit[b]) - FLAT) }
        for (b in out.indices) if (out[b] && lit[b] != 1f) out[b] = left[b] > MIN_INK && left[b] > SAME_LIT * maxOf(mine[b].toFloat(), theirs[b] * lit[b])
        return out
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

    /** Miradas que cada punto llevaba siendo el mismo borde cuando se leyó; nulo si no se sabe. */
    var steady: ByteArray? = null

    /**
     * Si lo que había en [r] en [then] se ha ido: cambió casi todo y tampoco quedan los trazos que estaban fijos. Unas letras
     * sueltas sobre una escena en marcha cambian mucho y siguen ahí.
     */
    fun left(then: Relief, r: Rect): Boolean {
        if (difference(then, r) <= GONE) return false
        val steady = then.steady ?: return true
        var fixed = 0
        var kept = 0
        forEachRow(r) { from, to ->
            for (i in from until to) if (steady[i] >= 1) {
                fixed++
                if (slope[i] * then.slope[i] > 0 && (slope[i] <= -STROKE || slope[i] >= STROKE)) kept++
            }
        }
        return fixed < 24 || kept * 5 < fixed * 4
    }

    /** Quita de [blocks] los que no tienen otro al lado: una palabra ocupa al menos dos. */
    fun lonely(blocks: BooleanArray) {
        val was = blocks.copyOf()
        for (b in was.indices) if (was[b]) blocks[b] = (b % across > 0 && was[b - 1]) || (b % across < across - 1 && was[b + 1]) ||
            was.getOrElse(b - across) { false } || was.getOrElse(b + across) { false }
    }

    /** El bloque [b] y sus vecinos: dos a cada lado y uno arriba y abajo. */
    fun around(b: Int): Sequence<Int> = sequence {
        for (row in b / across - 1..b / across + 1) for (col in b % across - 2..b % across + 2) {
            if (col in 0 until across && row >= 0 && row * across + col < blocks) yield(row * across + col)
        }
    }

    /** Llama a [each] por cada punto que no tapa [mask], con el bloque en que cae y su relieve. */
    inline fun forEachPoint(mask: BooleanArray?, each: (i: Int, block: Int, slope: Int) -> Unit) {
        var i = 0
        for (row in 0 until rows) {
            val start = row * rowStep / BLOCK * across
            for (col in 0 until cols) {
                if (mask?.get(i) != true) each(i, start + col * COL_STEP / BLOCK, slope[i].toInt())
                i++
            }
        }
    }

    val points get() = slope.size

    fun at(i: Int) = slope[i].toInt()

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

    /**
     * Si en [r] están las mismas letras que en [other], aunque con otra tinta u otro fondo: todos los trazos en su sitio y más fuertes
     * o más flojos por igual. Se comprueba trozo a trozo, porque una cifra distinta apenas se nota en el renglón entero.
     */
    fun recoloured(other: Relief, r: Rect): Boolean {
        val pieces = maxOf(1, r.width() / PIECE)
        val both = LongArray(pieces)
        val now = LongArray(pieces)
        val then = LongArray(pieces)
        val step = maxOf(1, (r.width() / COL_STEP + pieces - 1) / pieces)
        forEachRow(r) { from, to ->
            for (i in from until to) {
                val p = minOf((i - from) / step, pieces - 1)
                val a = slope[i].toLong()
                val c = other.slope[i].toLong()
                both[p] += a * c
                now[p] += a * a
                then[p] += c * c
            }
        }
        val k = both.sum().toDouble() / maxOf(1, then.sum())
        if (kotlin.math.abs(k) !in 0.3..3.3) return false
        return (0 until pieces).all { p -> now[p] - 2 * k * both[p] + k * k * then[p] <= 0.1 * maxOf(now[p].toDouble(), k * k * then[p]) + SAME_INK }
    }

    /** Si lo que hay en el bloque [b] fuera de [mask] puede ser una letra: el borde de una barra solo sube o solo baja. */
    fun mayRead(b: Int, mask: BooleanArray?): Boolean {
        var up = 0
        var down = 0
        val top = b / across * BLOCK / rowStep
        for (row in top until minOf(top + BLOCK / rowStep + 2, rows)) for (col in b % across * BLOCK / COL_STEP until minOf((b % across + 1) * BLOCK / COL_STEP, cols)) {
            val i = row * cols + col
            if (block(row, col) == b && mask?.get(i) != true) if (slope[i] >= STROKE) up++ else if (slope[i] <= -STROKE) down++
        }
        return minOf(up, down) >= 2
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

        /** Media luz a partir de la que un punto es el borde de un trazo. */
        const val STROKE = 10

        private const val BLOCK = 32
        private const val ROWS = 216
        private const val COL_STEP = 2
        /** Entre dos puntos a esta distancia cabe el borde de un trazo, también suavizado. */
        private const val REACH = 3
        /** Medias luces: por debajo no es un trazo que se pueda leer. */
        private const val FLAT = 6
        private const val MIN_INK = 60
        private const val CHANGED = 0.35f
        /** Hasta cuántas veces más fuerte puede verse lo mismo con otra luz, y de una mirada a la siguiente: más rápido es un fundido. */
        const val LIGHT = 2.5f
        const val LIGHT_STEP = 1.25f
        private const val SOME_LIGHT = 1.08f
        /** Con la luz ya descontada tiene que coincidir mucho más: un paisaje que se corre un poco también se parece. */
        private const val SAME_LIT = 0.15f
        private const val NOISE = 4
        private const val SAME_INK = 40
        /** Lo que ocupa más o menos una letra. */
        private const val PIECE = 12
    }
}

/**
 * Los trazos que no se mueven con la escena. Al girar la cámara, el borde de un árbol o de una piedra pasa por cada punto un
 * instante; el de una letra escrita encima se queda, aunque detrás todo cambie. Una letra tiene además tantos bordes de
 * subida como de bajada, y el marco de un cuadro o el perfil de una colina, no.
 */
internal class Strokes {
    /** Miradas seguidas que cada punto lleva siendo el mismo borde, y los bordes de lo que se leyó. */
    private var age = ByteArray(0)
    private var known = ByteArray(0)
    private var blockOf: Relief? = null

    /** Bloques con letras que no se mueven. */
    var anchored = BooleanArray(0)
        private set
    /** Bloques que parecen letras en una sola imagen: bordes netos y poco más. */
    var sharp = BooleanArray(0)
        private set
    /** Bloques cuyo texto ya se leyó y sigue igual. */
    var held = BooleanArray(0)
        private set

    /** Bloques que se leyeron cuando su texto apenas asomaba, y ahora se ve bastante mejor. */
    var clearer = BooleanArray(0)
        private set

    /** Trazos de cada bloque en esta mirada y en la anterior. */
    private var ink = IntArray(0)
    private var inkBefore = IntArray(0)

    /**
     * Dónde hay otra cosa y no lo mismo un poco más allá: un cuadro o un letrero cambian de golpe la cantidad de trazos de varios
     * bloques juntos, y un paisaje que se corre apenas la cambia.
     */
    fun replaced(now: Relief): List<Int> {
        if (inkBefore.size != ink.size) return emptyList()
        val other = BooleanArray(ink.size) { kotlin.math.abs(ink[it] - inkBefore[it]) * 2 > maxOf(ink[it], inkBefore[it], POINTS * 2) }
        return other.indices.filter { b -> now.around(b).count { other[it] } >= TOGETHER }
    }

    /** Bloques con algo dibujado. */
    var inked = 0
        private set

    fun follow(now: Relief, before: Relief?, mask: BooleanArray?) {
        if (age.size != now.points || blockOf?.fits(now) == false) {
            age = ByteArray(now.points)
            known = ByteArray(now.points)
        }
        if (before == null) age.fill(0)
        blockOf = now
        // Por bloque: trazos, tinta, y subidas y bajadas de los netos, los repetidos y los asentados; lo leído, lo que queda y lo que sobra.
        val n = IntArray(now.blocks * SLOTS)
        val past = before ?: now
        now.forEachPoint(mask) { i, b, a ->
            val at = b * SLOTS
            if (a != 0) n[at + INK]++
            val k = known[i].toInt()
            if (k != 0) n[at + KNOWN]++
            val up = if (a > 0) 0 else 1
            if (a <= -Relief.STROKE || a >= Relief.STROKE) {
                n[at + STRONG]++
                val was = if (before == null) 0 else past.at(i)
                val years = if (was * a > 0 && (was <= -Relief.STROKE || was >= Relief.STROKE)) minOf(age[i] + 1, 9) else 0
                age[i] = years.toByte()
                if (years >= SETTLED) {
                    n[at + STAYED + up]++
                    if (k == 0) n[at + EXTRA]++
                }
                if (a <= -SHARP || a >= SHARP) {
                    n[at + NET + up]++
                    if (years >= 1) n[at + ONCE + up]++
                }
                if (k * a > 0) {
                    n[at + KEPT]++
                    n[at + WAS] += kotlin.math.abs(k)
                    n[at + IS] += kotlin.math.abs(a)
                }
            } else age[i] = 0
        }
        val blocks = now.blocks
        inkBefore = ink
        ink = IntArray(blocks) { n[it * SLOTS + INK] }
        inked = ink.count { it >= POINTS }
        sharp = BooleanArray(blocks) { b -> letters(n, b * SLOTS + NET, SHARP_POINTS) && share(n, b * SLOTS + NET, n[b * SLOTS + INK]) }
        anchored = BooleanArray(blocks) { b ->
            val at = b * SLOTS
            letters(n, at + STAYED, POINTS) && share(n, at + STAYED, n[at + STRONG]) || sharp[b] && letters(n, at + ONCE, POINTS) &&
                (n[at + ONCE] + n[at + ONCE + 1]) * 5 >= (n[at + NET] + n[at + NET + 1]) * 4
        }
        held = BooleanArray(blocks) { b ->
            val at = b * SLOTS
            n[at + KNOWN] >= POINTS && n[at + KEPT] * 4 >= n[at + KNOWN] * 3 && n[at + EXTRA] * 2 <= n[at + KNOWN]
        }
        clearer = BooleanArray(blocks) { b -> held[b] && n[b * SLOTS + IS] * 3 > n[b * SLOTS + WAS] * 4 }
        for (b in clearer.indices) if (clearer[b]) held[b] = false
    }

    private fun letters(n: IntArray, at: Int, least: Int) = (n[at] + n[at + 1]).let { it >= least && minOf(n[at], n[at + 1]) * 4 >= it }

    private fun share(n: IntArray, at: Int, of: Int) = (n[at] + n[at + 1]) * 20 >= of * 7

    fun ages() = age.copyOf()

    /** Se leyó todo menos [skipped]; de eso, lo de [keep] ya se conocía. */
    fun learn(skipped: BooleanArray, keep: BooleanArray?) {
        blockOf?.forEachPoint(null) { i, b, a ->
            if (!skipped[b]) known[i] = if (age[i] < 1) 0 else a.toByte()
            else if (keep?.get(b) != true) known[i] = 0
        }
    }

    /** Lo que se leyó en [blocks] ya no vale: aunque algún trazo coincida, el texto es otro. */
    fun release(blocks: BooleanArray) {
        for (b in held.indices) if (blocks[b]) held[b] = false
        blockOf?.forEachPoint(null) { i, b, _ -> if (blocks[b]) known[i] = 0 }
    }

    fun forget() {
        age = ByteArray(0)
        known = ByteArray(0)
        blockOf = null
    }

    private companion object {
        const val STRONG = 0; const val INK = 1; const val NET = 2; const val ONCE = 4; const val STAYED = 6
        const val KNOWN = 8; const val KEPT = 9; const val EXTRA = 10; const val WAS = 11; const val IS = 12; const val SLOTS = 13
        const val SETTLED = 2
        const val SHARP = 30
        const val POINTS = 6
        const val SHARP_POINTS = 8
        /** De los quince bloques de alrededor. */
        const val TOGETHER = 4
    }
}

private fun luma(p: Int) = ((p ushr 16 and 0xFF) * 77 + (p ushr 8 and 0xFF) * 150 + (p and 0xFF) * 29) ushr 8

/** Entre miradas mientras algo acaba de moverse sin dejar nada que leer (un fundido, una pantalla que carga). */
internal const val LIVELY_PACE_MS = 250L
