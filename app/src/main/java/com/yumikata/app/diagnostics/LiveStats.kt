package com.yumikata.app.diagnostics

import android.os.SystemClock

/** Medidas de la sesión actual. Solo números en memoria: ni textos ni imágenes, y se pierden al cerrar la app. */
object LiveStats {

    /** Las etapas de una lectura, en el orden en que ocurren; las sangradas son parte de la de encima. */
    enum class Stage(val title: String) {
        CHANGE_WAIT("Espera a que cambie la pantalla"),
        CAPTURE("Obtener la imagen"),
        CHANGES("Buscar cambios"),
        SETTLE("Espera a que la pantalla se quede quieta"),
        READ("Lectura completa"),
        PREPARE("  Preparar la imagen y las regiones"),
        OCR("  Reconocer el texto (OCR)"),
        LANGUAGE("  Idioma automático"),
        CLASSIFY("  Agrupar y clasificar"),
        FILTER("  Filtros"),
        WAIT("Espera a que el texto se complete"),
        COLORS("Colores y medidas del original"),
        TRANSLATE("Traducción"),
        GLOSSARY("  Glosario y nombres"),
        LAYOUT("Posiciones y tamaños"),
        VERIFY("Comprobar que el texto sigue ahí"),
        SHOW("Dibujo"),
        INPUT_LOOK("Botón o toque → primera mirada"),
        INPUT_READ("Botón o toque → imagen que se leyó"),
        INPUT_FIRST("Botón o toque → primer texto a la vista"),
        INPUT_TOTAL("Botón o toque → traducción completa"),
        BLIND("Margen: el cambio pudo empezar hasta tanto antes de verse"),
        FIRST("Cambio detectado → primer texto a la vista"),
        TOTAL("Cambio detectado → traducción completa"),
        AUTO_FIRST("  Sin tocar nada: hasta el primer texto"),
        AUTO_TOTAL("  Sin tocar nada: hasta la traducción completa"),
    }

    /** Qué hace el ciclo en este momento. */
    enum class Doing(val title: String) {
        WAITING("esperando cambios en la pantalla"), READING("leyendo"), TRANSLATING("traduciendo"), FAILING("recuperándose de un fallo"),
    }

    @Volatile var doing = Doing.WAITING
    @Volatile var reads = 0
    @Volatile var translated = 0
    @Volatile var restarts = 0
    @Volatile var regionChanges = 0

    private const val KEEP = 100
    /** Un cambio que llega después de esto ya no se le atribuye al botón. */
    private const val INPUT_REACH_MS = 2_500L
    private val times = HashMap<Stage, ArrayDeque<Long>>()
    private val first = HashMap<Stage, Long>()
    private val recentErrors = ArrayDeque<Pair<Long, String>>()
    private var waitingSince = 0L

    /** Imágenes que Android entregó, las haya mirado alguien o no: es lo que cuesta tener la captura abierta. */
    @Volatile var frames = 0
    @Volatile var frameSize = ""
    @Volatile var captures = 0
    @Volatile var unchanged = 0
    @Volatile var reused = 0
    @Volatile var cancelled = 0

    /** Traducciones quitadas porque el texto cambió, no enseñadas porque ya no estaba, y pantallas conocidas sin releer. */
    @Volatile var lifted = 0
    @Volatile var withheld = 0
    /** De las no enseñadas, las que ya no tenían texto debajo y las que la lectura siguiente encontró en el mismo sitio. */
    @Volatile var withheldGone = 0
    @Volatile var withheldWrong = 0
    @Volatile var reusedReads = 0
    /** Lecturas de solo una parte, y lo que sumaron todas en superficie: 1 es la pantalla entera. */
    @Volatile var partialReads = 0
    @Volatile var linesReused = 0
    @Volatile var inputs = 0

    /** De las reutilizadas, las que resolvió el glosario o el vocabulario sin motor. */
    @Volatile var fromGlossary = 0
    /** Qué motores contestaron de verdad y cuántas veces. */
    private val answered = LinkedHashMap<String, Int>()

    @Synchronized fun answeredBy(engine: String?) {
        answered.merge(engine ?: "glosario", 1, Int::plus)
    }

    val engines: String @Synchronized get() = answered.entries.joinToString { "${it.key} (${it.value})" }.ifEmpty { "ninguno todavía" }

    private var startedAt = 0L
    private var endedAt = 0L
    /** Lo que lleva la sesión, o lo que duró. */
    val durationMs: Long get() = if (startedAt == 0L) 0 else (if (endedAt != 0L) endedAt else SystemClock.elapsedRealtime()) - startedAt

    fun captured(width: Int, height: Int) {
        captures++
        frameSize = "$width×$height"
    }

    private var screens = 0
    private var surface = 0.0

    @Synchronized fun surface(part: Float) {
        screens++
        surface += part
    }

    /** Qué parte de la pantalla se lee de media, contando como cero lo que se reconoció sin leer. */
    val surfacePercent: Int? @Synchronized get() = if (screens == 0) null else (surface * 100 / screens).toInt()

    // ── El cambio de pantalla en curso ───────────────────────────────────

    private var inputAt = 0L
    private var inputLooked = false
    private var changeAt = 0L
    private var byInput = false
    private var lookedAt = 0L

    /** Una ráfaga de botones cuenta desde el primero. */
    fun input(now: Long) {
        inputs++
        if (inputAt == 0L || changeAt == 0L && now - inputAt > INPUT_REACH_MS) {
            inputAt = now
            inputLooked = false
        }
    }

    fun looked(takenAt: Long, changed: Boolean) {
        if (inputAt != 0L && !inputLooked && takenAt >= inputAt) {
            inputLooked = true
            add(Stage.INPUT_LOOK, takenAt - inputAt)
        }
        if (changed && changeAt == 0L) {
            if (lookedAt != 0L) add(Stage.BLIND, takenAt - lookedAt)
            changeAt = takenAt
            byInput = inputAt != 0L && takenAt - inputAt in 0..INPUT_REACH_MS
        }
        lookedAt = takenAt
    }

    fun readFrom(takenAt: Long) {
        if (changeAt != 0L && byInput) add(Stage.INPUT_READ, takenAt - inputAt)
    }

    fun shown(now: Long, complete: Boolean) {
        if (changeAt == 0L) return
        add(if (complete) Stage.TOTAL else Stage.FIRST, now - changeAt)
        if (byInput) add(if (complete) Stage.INPUT_TOTAL else Stage.INPUT_FIRST, now - inputAt)
        else add(if (complete) Stage.AUTO_TOTAL else Stage.AUTO_FIRST, now - changeAt)
        if (complete) changeOver()
    }

    /** El cambio se leyó entero, trajera texto nuevo o no. */
    fun changeOver() {
        changeAt = 0
        inputAt = 0
        byInput = false
    }

    val errors: List<Pair<Long, String>> @Synchronized get() = recentErrors.toList()

    /** Qué ocultó la traducción por última vez y qué cerró la última sesión, para distinguir una cosa de la otra. */
    @Volatile var lastHidden: Pair<Long, String>? = null
        private set
    @Volatile var lastStop: Pair<Long, String>? = null
        private set

    fun hidden(why: String) { lastHidden = System.currentTimeMillis() to why }

    fun stopped(reason: String) {
        if (endedAt == 0L) endedAt = SystemClock.elapsedRealtime()
        lastStop = System.currentTimeMillis() to when (reason) {
            "projection_lost" -> "Android cerró el permiso de captura"
            "screen_off" -> "se apagó o bloqueó la pantalla"
            "display_disconnected" -> "se desconectó la pantalla del juego"
            "sin_notificacion" -> "faltaba la notificación"
            "task_removed", "service_destroyed" -> "se cerró Traductor"
            "backend_changed" -> "cambió la forma de capturar"
            "free_memory" -> "se liberó la memoria"
            else -> "se pulsó Detener"
        }
    }

    @Synchronized fun reset() {
        startedAt = SystemClock.elapsedRealtime()
        endedAt = 0
        lookedAt = 0
        frames = 0
        withheldGone = 0
        withheldWrong = 0
        fromGlossary = 0
        answered.clear()
        lastHidden = null
        times.clear()
        first.clear()
        recentErrors.clear()
        waitingSince = 0
        changeOver()
        lifted = 0
        withheld = 0
        reusedReads = 0
        partialReads = 0
        screens = 0
        surface = 0.0
        linesReused = 0
        inputs = 0
        captures = 0
        unchanged = 0
        reused = 0
        cancelled = 0
        reads = 0
        translated = 0
        restarts = 0
        regionChanges = 0
    }

    /** La primera medida va aparte: paga la carga de los modelos y falsearía las demás. */
    @Synchronized fun add(stage: Stage, ms: Long) {
        if (first.putIfAbsent(stage, ms) == null) return
        val list = times.getOrPut(stage) { ArrayDeque() }
        if (list.size == KEEP) list.removeFirst()
        list += ms
    }

    inline fun <T> timed(stage: Stage, work: () -> T): T {
        val started = SystemClock.uptimeMillis()
        return work().also { add(stage, SystemClock.uptimeMillis() - started) }
    }

    /** [open] mientras haya un texto a medio escribir que se está esperando. */
    fun waiting(open: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (open && waitingSince == 0L) waitingSince = now
        if (!open && waitingSince != 0L) {
            add(Stage.WAIT, now - waitingSince)
            waitingSince = 0
        }
    }

    @Synchronized fun error(message: String) {
        if (recentErrors.lastOrNull()?.second == message) recentErrors.removeLast()
        if (recentErrors.size == 10) recentErrors.removeFirst()
        recentErrors += System.currentTimeMillis() to message
    }

    /** «primera» es la lectura en frío; lo demás resume las siguientes. */
    @Synchronized fun of(stage: Stage): String? = first[stage]?.let { cold ->
        "primera $cold ms" + (Summary.of(times[stage].orEmpty())?.let { " · $it (${it.count})" } ?: "")
    }

    /** Última, mediana y percentil 95, en milisegundos. */
    data class Summary(val last: Long, val median: Long, val p95: Long, val count: Int) {
        override fun toString() = "última $last ms · mediana $median ms · p95 $p95 ms"

        companion object {
            fun of(ms: List<Long>): Summary? = if (ms.isEmpty()) null else Summary(
                ms.last(), ms.sorted()[(ms.size - 1) / 2], ms.sorted()[(ms.size * 95 + 99) / 100 - 1], ms.size,
            )
        }
    }
}
