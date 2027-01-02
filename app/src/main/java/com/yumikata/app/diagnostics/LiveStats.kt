package com.yumikata.app.diagnostics

import android.os.Process
import android.os.SystemClock
import com.yumikata.app.ocr.core.StaleRead

/** Medidas de la sesión actual. Solo números: ni textos ni imágenes. Al detenerla las guarda [SessionReport]. */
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
        DETECT("    Buscar dónde hay texto"),
        TINY("      De ello, repasar letra diminuta"),
        RECOGNIZE("    Reconocer las letras"),
        LANGUAGE("  Idioma automático"),
        CLASSIFY("  Agrupar y clasificar"),
        FILTER("  Filtros"),
        WAIT("Texto que se está escribiendo, desde la primera letra"),
        COMPLETE("  De ello, desde que ya estaba completo"),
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

    private const val KEEP = 300
    /** Un cambio que llega después de esto ya no se le atribuye al botón. */
    private const val INPUT_REACH_MS = 2_500L
    private val times = HashMap<Stage, ArrayDeque<Long>>()
    private val first = HashMap<Stage, Long>()
    /** Lo que suma cada etapa en toda la sesión, también la primera vez. */
    private val sums = HashMap<Stage, Long>()
    private val recentErrors = ArrayDeque<Pair<Long, String>>()
    private var waitingSince = 0L

    /** Imágenes que Android entregó, las haya mirado alguien o no: es lo que cuesta tener la captura abierta. */
    @Volatile var frames = 0
        private set
    /** De ellas, las que llegaron mientras se leía: frente a las demás dicen si leer frena al juego. */
    @Volatile var framesReading = 0
        private set
    @Volatile var recognizing = false

    fun frame() {
        frames++
        if (recognizing) framesReading++
    }
    @Volatile var frameSize = ""
    @Volatile var captures = 0
    @Volatile var unchanged = 0
    @Volatile var reused = 0
    @Volatile var cancelled = 0

    /** Traducciones quitadas porque el texto cambió, no enseñadas porque ya no estaba, y pantallas conocidas sin releer. */
    @Volatile var lifted = 0
    /** De las quitadas, las que volvieron iguales a su sitio en unos segundos: no había que quitarlas. */
    @Volatile var liftedWrong = 0
    /** Y las que volvieron después de que una lectura viera que se habían ido: el mismo menú u otro objeto igual. */
    @Volatile var liftedBack = 0
    @Volatile var withheld = 0
    /** De las no enseñadas, las que ya no tenían texto debajo y las que la lectura siguiente encontró en el mismo sitio. */
    @Volatile var withheldGone = 0
    @Volatile var withheldWrong = 0
    @Volatile var reusedReads = 0
    /** Lecturas de solo una parte, y lo que sumaron todas en superficie: 1 es la pantalla entera. */
    @Volatile var partialReads = 0
    @Volatile var linesReused = 0
    /** Renglones con alguna letra dudosa que se leyeron una segunda vez. */
    @Volatile var linesTwice = 0
    /** De ellos: los que cambiaron a mejor, los que dieron lo mismo y los que dieron otra cosa menos segura. */
    @Volatile var twiceBetter = 0
    @Volatile var twiceSame = 0
    @Volatile var twiceDiscarded = 0
    /** Los dudosos que no se repitieron: por no parecer texto, y por saberse ya qué daba la segunda lectura. */
    @Volatile var twiceSpared = 0
    @Volatile var twiceRemembered = 0
    @Volatile var twiceMs = 0L
    @Volatile var twiceCpuMs = 0L
    /** Renglones cortados por el borde de una zona que se volvieron a leer alargándola, y las veces que no bastó. */
    @Volatile var widened = 0
    @Volatile var partialToFull = 0
    @Volatile var fullReads = 0
        private set
    /** De las lecturas, las hechas con la escena en marcha; [inMotion] lo dice el último vistazo. */
    @Volatile var inMotion = false
    @Volatile var fullInMotion = 0
        private set
    @Volatile var partialInMotion = 0
        private set
    /** Lecturas que no trajeron nada nuevo, y de ellas las que no hallaron ningún texto. */
    @Volatile var readsEmpty = 0
    @Volatile var readsNothingNew = 0
    /** Por qué hizo falta cada lectura entera. */
    private val reasons = LinkedHashMap<String, Int>()

    /** Qué llevó a cada lectura terminada, entera o en parte. */
    private val causes = LinkedHashMap<String, Int>()

    @Synchronized fun readFor(why: String) { causes.merge(why, 1, Int::plus) }

    val readCauses: String @Synchronized get() = causes.entries.sortedByDescending { it.value }.joinToString { "${it.key} (${it.value})" }.ifEmpty { "ninguna" }

    @Synchronized fun fullRead(why: String) {
        fullReads++
        if (inMotion) fullInMotion++
        reasons.merge(why, 1, Int::plus)
    }

    fun partialRead() {
        partialReads++
        if (inMotion) partialInMotion++
    }

    /** Por qué se dio por completo cada texto que se escribía. */
    private val releases = LinkedHashMap<String, Int>()

    @Synchronized fun released(why: String) { releases.merge(why, 1, Int::plus) }

    val releasedBy: String @Synchronized get() = releases.entries.sortedByDescending { it.value }.joinToString { "${it.key} (${it.value})" }.ifEmpty { "ninguno" }

    /** Con qué se ha capturado en la sesión, en orden; se conserva al detenerla. */
    private val methods = LinkedHashSet<String>()

    val captureMethod: String? @Synchronized get() = methods.joinToString(" → ").ifEmpty { null }

    val fullReasons: String @Synchronized get() = reasons.entries.sortedByDescending { it.value }.joinToString { "${it.key} (${it.value})" }.ifEmpty { "ninguna" }

    /** Búsquedas de texto en pequeño y a tamaño completo, y las zonas que se repasaron a tamaño completo por traer letra diminuta. */
    @Volatile var quickSearches = 0
    @Volatile var preciseSearches = 0
    @Volatile var zonesRepeated = 0
    /** Lecturas dejadas a medias, antes de reconocer, porque la pantalla ya era otra. */
    @Volatile var droppedReads = 0
    /** Miradas en las que solo se movía la escena, y lo que se descansa ahora mismo antes de leer algo sin texto nuevo a la vista. */
    @Volatile var scenerySkips = 0
    @Volatile var restMs = 0L

    /** Procesador usado por toda la app, sumando todos los núcleos: es trabajo, no tiempo de espera ni grados. */
    private var cpuStart = 0L
    private var cpuEnd = 0L
    val cpuMs: Long get() = if (startedAt == 0L) 0 else (if (endedAt != 0L) cpuEnd else Process.getElapsedCpuTime()) - cpuStart

    /** Lo que ha sumado [stage] en la sesión, en milisegundos de reloj. */
    @Synchronized fun total(stage: Stage): Long = sums[stage] ?: 0
    @Volatile var inputs = 0

    /** De las reutilizadas, las que resolvió el glosario o el vocabulario sin motor. */
    @Volatile var fromGlossary = 0
    /** Qué motores contestaron de verdad y cuántas veces. */
    private val answered = LinkedHashMap<String, Int>()

    @Synchronized fun answeredBy(engine: String?) {
        answered.merge(engine ?: "glosario", 1, Int::plus)
    }

    val engines: String @Synchronized get() = answered.entries.joinToString { "${it.key} (${it.value})" }.ifEmpty { "ninguno todavía" }

    /** Qué lectores leyeron de verdad y cuántas veces. */
    private val readBy = LinkedHashMap<String, Int>()

    @Synchronized fun readBy(reader: String) { readBy.merge(reader, 1, Int::plus) }

    val readers: String @Synchronized get() = readBy.entries.joinToString { "${it.key} (${it.value})" }.ifEmpty { "ninguno todavía" }

    private var startedAt = 0L
    private var endedAt = 0L
    /** Horas de reloj: cuándo se abrió la pantalla de Traductor, y cuándo empezó y acabó la traducción. */
    var openedAt = 0L
        private set
    /** También identifica la sesión: no hay dos iguales, aunque el reloj se atrase. */
    @Volatile var startedAtMs = 0L
        private set
    var endedAtMs = 0L
        private set
    val running: Boolean get() = startedAt != 0L && endedAt == 0L

    /** Lo que Traductor llevaba abierto sin traducir, y lo que trabajó el procesador en ese rato. */
    var idleMs = 0L
        private set
    var idleCpuMs = 0L
        private set
    private var idleFrom = 0L
    private var idleCpuFrom = 0L

    @Volatile var memoryBefore: Long? = null
    @Volatile var memoryAtStop: Long? = null

    fun opened() {
        openedAt = System.currentTimeMillis()
        idleFrom = SystemClock.elapsedRealtime()
        idleCpuFrom = Process.getElapsedCpuTime()
    }
    /** Lo que lleva la sesión, o lo que duró. */
    val durationMs: Long get() = if (startedAt == 0L) 0 else (if (endedAt != 0L) endedAt else SystemClock.elapsedRealtime()) - startedAt

    @Synchronized fun captured(width: Int, height: Int, continuous: Boolean) {
        captures++
        methods += if (continuous) "continua (permiso de captura)" else "fotos sueltas (accesibilidad)"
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

    /** El último botón del juego. No oculta nada: solo adelanta la siguiente mirada. */
    @Volatile var lastButton: Pair<Long, String>? = null
        private set
    /** Lo primero que acabó con la sesión; lo que se cierra después es consecuencia o ya no importa, y va en [laterStop]. */
    @Volatile var lastStop: Pair<Long, String>? = null
        private set
    @Volatile var laterStop: Pair<Long, String>? = null
        private set

    fun button(name: String) { if (endedAt == 0L) lastButton = System.currentTimeMillis() to name }

    @Synchronized fun stopped(reason: String) {
        val event = System.currentTimeMillis() to when (reason) {
            "projection_lost" -> "la captura se cerró desde Android: el aviso de la barra de estado, el bloqueo o el propio sistema"
            "screen_off" -> "se apagó o bloqueó la pantalla"
            "display_disconnected" -> "se desconectó la pantalla del juego"
            "sin_notificacion" -> "faltaba la notificación"
            "task_removed", "service_destroyed" -> "se cerró Traductor"
            "denied" -> "no se dio el permiso de captura"
            "backend_changed" -> "cambió la forma de capturar"
            "paused" -> "se pausó la traducción, o se cambió de idioma o de pantalla"
            "free_memory" -> "se liberó la memoria"
            else -> "se pulsó Detener"
        }
        if (endedAt == 0L) {
            cpuEnd = Process.getElapsedCpuTime()
            endedAt = SystemClock.elapsedRealtime()
            endedAtMs = System.currentTimeMillis()
            idleFrom = endedAt
            idleCpuFrom = cpuEnd
            lastStop = event
        } else laterStop = event
    }

    @Synchronized fun reset() {
        startedAt = SystemClock.elapsedRealtime()
        endedAt = 0
        cpuStart = Process.getElapsedCpuTime()
        startedAtMs = maxOf(System.currentTimeMillis(), startedAtMs + 1)
        endedAtMs = 0
        idleMs = if (idleFrom == 0L) 0 else startedAt - idleFrom
        idleCpuMs = if (idleFrom == 0L) 0 else cpuStart - idleCpuFrom
        memoryBefore = null
        memoryAtStop = null
        framesReading = 0
        readBy.clear()
        lastStop = null
        laterStop = null
        sums.clear()
        reasons.clear()
        fullReads = 0
        widened = 0
        partialToFull = 0
        quickSearches = 0
        preciseSearches = 0
        zonesRepeated = 0
        droppedReads = 0
        scenerySkips = 0
        restMs = 0
        lookedAt = 0
        frames = 0
        withheldGone = 0
        withheldWrong = 0
        liftedWrong = 0
        liftedBack = 0
        causes.clear()
        fromGlossary = 0
        answered.clear()
        lastButton = null
        inMotion = false
        fullInMotion = 0
        partialInMotion = 0
        readsEmpty = 0
        readsNothingNew = 0
        releases.clear()
        methods.clear()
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
        linesTwice = 0
        twiceBetter = 0
        twiceSame = 0
        twiceDiscarded = 0
        twiceSpared = 0
        twiceRemembered = 0
        twiceMs = 0
        twiceCpuMs = 0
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
    @Synchronized fun spent(stage: Stage, ms: Long) { sums.merge(stage, ms, Long::plus) }

    @Synchronized fun add(stage: Stage, ms: Long) {
        spent(stage, ms)
        if (first.putIfAbsent(stage, ms) == null) return
        val list = times.getOrPut(stage) { ArrayDeque() }
        if (list.size == KEEP) list.removeFirst()
        list += ms
    }

    inline fun <T> timed(stage: Stage, work: () -> T): T {
        val started = SystemClock.uptimeMillis()
        val session = startedAtMs
        val done = try {
            work()
        } catch (e: StaleRead) {
            // Una lectura a medias no dice cuánto tarda una entera, pero ese trabajo se hizo.
            if (session == startedAtMs) spent(stage, SystemClock.uptimeMillis() - started)
            throw e
        }
        // Lo que acaba después de empezar otra sesión no es de ninguna de las dos.
        if (session == startedAtMs) add(stage, SystemClock.uptimeMillis() - started)
        return done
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
