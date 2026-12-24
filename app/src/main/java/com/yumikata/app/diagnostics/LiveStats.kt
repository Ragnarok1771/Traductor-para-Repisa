package com.yumikata.app.diagnostics

import android.os.SystemClock

/** Medidas de la sesión actual. Solo números en memoria: ni textos ni imágenes, y se pierden al cerrar la app. */
object LiveStats {

    enum class Stage(val title: String) {
        CAPTURE("Captura"), WAIT("Espera a que el texto se complete"), READ("Lectura (OCR)"),
        TRANSLATE("Traducción"), SHOW("Dibujo"), TOTAL("Total, de la captura a la pantalla"),
    }

    private const val KEEP = 100
    private val times = HashMap<Stage, ArrayDeque<Long>>()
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
        recentErrors.clear()
        waitingSince = 0
        captures = 0
        unchanged = 0
        reused = 0
        cancelled = 0
    }

    @Synchronized fun add(stage: Stage, ms: Long) {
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

    @Synchronized fun of(stage: Stage): Summary? = Summary.of(times[stage].orEmpty())

    /** Última, media y percentil 95, en milisegundos. */
    data class Summary(val last: Long, val mean: Long, val p95: Long, val count: Int) {
        override fun toString() = "última $last ms · media $mean ms · p95 $p95 ms"

        companion object {
            fun of(ms: List<Long>): Summary? = if (ms.isEmpty()) null else Summary(
                ms.last(), ms.average().toLong(), ms.sorted()[(ms.size * 95 + 99) / 100 - 1], ms.size,
            )
        }
    }
}
