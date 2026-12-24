package com.yumikata.app.diagnostics

import android.os.SystemClock

/** Medidas de la sesión actual. Solo números en memoria: ni textos ni imágenes, y se pierden al cerrar la app. */
object LiveStats {

    /** Las etapas de una lectura, en el orden en que ocurren; las sangradas son parte de la de encima. */
    enum class Stage(val title: String) {
        CHANGE_WAIT("Espera a que cambie la pantalla"),
        CAPTURE("Obtener la imagen"),
        CHANGES("Buscar cambios"),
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
        SHOW("Dibujo"),
        FIRST("Total hasta el primer texto"),
        TOTAL("Total hasta el último texto"),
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
    private val times = HashMap<Stage, ArrayDeque<Long>>()
    private val first = HashMap<Stage, Long>()
    private val recentErrors = ArrayDeque<Pair<Long, String>>()
    private var waitingSince = 0L

    @Volatile var captures = 0
    @Volatile var unchanged = 0
    @Volatile var reused = 0
    @Volatile var cancelled = 0

    val errors: List<Pair<Long, String>> @Synchronized get() = recentErrors.toList()

    /** Qué ocultó la traducción por última vez y qué cerró la última sesión, para distinguir una cosa de la otra. */
    @Volatile var lastHidden: Pair<Long, String>? = null
        private set
    @Volatile var lastStop: Pair<Long, String>? = null
        private set

    fun hidden(why: String) { lastHidden = System.currentTimeMillis() to why }

    fun stopped(reason: String) {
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
        lastHidden = null
        times.clear()
        first.clear()
        recentErrors.clear()
        waitingSince = 0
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
