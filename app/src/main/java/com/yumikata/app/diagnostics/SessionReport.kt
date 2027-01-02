package com.yumikata.app.diagnostics

import android.content.Context
import android.util.Log
import com.playtranslate.mnn.MnnInterpreter
import com.yumikata.app.BuildConfig
import com.yumikata.app.CaptureService
import com.yumikata.app.Heat
import com.yumikata.app.Models
import com.yumikata.app.PlayTranslateApplication
import com.yumikata.app.Prefs
import com.yumikata.app.ocr.registry.OcrModelManager
import com.yumikata.app.ocr.registry.ocrLabel
import com.yumikata.app.translation.LingvaBackend
import com.yumikata.app.translation.TranslationBackendRegistry
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Las medidas de una sesión en texto, y las de las últimas, guardadas en la consola. Solo números: ni textos del juego ni imágenes. */
object SessionReport {
    const val KEEP = 5

    private fun folder(ctx: Context) = File(ctx.noBackupFilesDir, "sesiones")

    /** Las guardadas, la más reciente primero. */
    fun saved(ctx: Context): List<File> = folder(ctx).listFiles().orEmpty().sortedByDescending { it.name }

    fun name(file: File): String = "Sesión del " + SimpleDateFormat("d/M 'a las' HH:mm", Locale.ROOT).format(Date(file.nameWithoutExtension.toLongOrNull() ?: 0))

    /** Cuándo se mide la memoria que queda, ya sueltos los modelos. Las pruebas lo acortan. */
    internal var restMs = Models.REST_MS + 5_000

    /** La última guardada: detener llega por varios sitios y solo cuenta la primera vez. */
    private var savedId = 0L

    /**
     * Guarda la que acaba de terminar. El texto se hace aquí mismo, así que nada de lo que venga después lo cambia; lo que tarda, la
     * memoria, se apunta luego en su fichero y solo si no ha empezado otra sesión. En el hilo principal.
     */
    fun save(ctx: Context) {
        val id = LiveStats.startedAtMs
        // Sin una sola imagen ni un error no hubo sesión: se canceló el permiso o se paró antes de empezar.
        if (id == 0L || id == savedId || LiveStats.captures == 0 && LiveStats.errors.isEmpty()) return
        savedId = id
        val app = ctx.applicationContext as PlayTranslateApplication
        val file = File(folder(app), "$id.txt")
        val text = report(app, MEMORY)
        val before = LiveStats.memoryBefore
        fun write(atStop: Long?, after: String) = file.writeText(text.replace(MEMORY, memory(before, atStop)) + after)
        runCatching {
            file.parentFile?.mkdirs()
            write(null, "")
            saved(app).drop(KEEP).forEach { it.delete() }
        }.onFailure { Log.w("SessionReport", "no se pudo guardar la sesión", it) }
        app.appScope.launch {
            fun mine() = LiveStats.startedAtMs == id && file.exists()
            val atStop = EngineTrial.memoryMb().takeIf { mine() }
            if (atStop != null) {
                LiveStats.memoryAtStop = atStop
                write(atStop, "")
            }
            delay(restMs)
            // Borrada entre tanto, no se vuelve a crear; y si se volvió a usar, esa memoria ya no es de esta sesión.
            if (!file.exists()) return@launch
            val loaded = Models.loaded(app)
            val now = EngineTrial.memoryMb()
            write(atStop, "\nMemoria tras descansar, ya detenida: " + if (!mine()) "sin medir, empezó otra sesión antes"
                else if (loaded.isNotEmpty()) "sin medir, Traductor se volvió a usar antes" else "$now MB")
        }
    }

    /** Ocupa el sitio de lo que se mide después. */
    private const val MEMORY = "{memoria}"

    private fun memory(before: Long?, atStop: Long?) = "antes de empezar ${mb(before)} · al detener ${mb(atStop)}"

    private fun mb(n: Long?) = n?.let { "$it MB" } ?: "sin medir"

    /** Lo que la sesión hace de verdad, no solo si está encendida. */
    private fun state(): String {
        val service = CaptureService.instance
        return when {
            service?.isLive != true -> "detenida"
            service.regionEdit.value != null -> "en pausa mientras se ajusta una región"
            service.livePaused -> "en pausa por la vista previa o un aviso en pantalla"
            else -> service.liveProblem.value?.let { "no puede traducir. $it" } ?: LiveStats.doing.title
        }
    }

    /** Las medidas de la sesión en marcha, o de la última; [memoryMb], la memoria de ahora mismo. */
    fun current(ctx: Context, memoryMb: Long?): String = report(ctx, "ahora ${mb(memoryMb)} · ${memory(LiveStats.memoryBefore, LiveStats.memoryAtStop)}")

    private fun report(ctx: Context, memory: String): String = buildString {
        val prefs = Prefs(ctx)
        val clock = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
        fun at(ms: Long) = if (ms == 0L) "sin datos" else clock.format(Date(ms))
        val ocr = OcrModelManager.selectedBackend(ctx, prefs.sourceLangId)?.ocrLabel(ctx) ?: "—"
        val used = TranslationBackendRegistry.orderedBackends().firstOrNull {
            it.isUsable(com.yumikata.app.language.SourceLanguageProfiles[prefs.sourceLangId].translationCode, prefs.targetLang)
        }
        appendLine("Traductor ${BuildConfig.VERSION_NAME} · ${prefs.paceTitle} · pausa elegida ${prefs.captureIntervalMs} ms · mira cada ${prefs.lookMs} ms")
        appendLine("Traductor se abrió a las ${at(LiveStats.openedAt)} · la traducción empezó a las ${at(LiveStats.startedAtMs)} y terminó a las ${if (LiveStats.running) "—, sigue en marcha" else at(LiveStats.endedAtMs)}")
        appendLine("Antes de empezar: ${LiveStats.idleMs / 1000} s con Traductor abierto sin traducir" +
            if (LiveStats.idleMs > 0) " · procesador en ese rato: el %.1f %% de un núcleo".format(Locale.ROOT, LiveStats.idleCpuMs * 100f / LiveStats.idleMs) else "")
        appendLine("Lectura elegida: $ocr · han leído de verdad: ${LiveStats.readers}")
        appendLine("Hilos de lectura: ${MnnInterpreter.pool.takeIf { it > 0 } ?: "sin cargar todavía"}")
        appendLine("Traducción elegida: ${used?.displayName ?: "sin motor"}" + if (used?.id == LingvaBackend.ID) " (en línea)" else "")
        appendLine("Modelos en memoria: ${Models.loaded(ctx).joinToString().ifEmpty { "ninguno" }}")
        appendLine("Han traducido de verdad: ${LiveStats.engines}")
        appendLine("Temperatura según Android: ${Heat.title}${headroom(ctx)}")
        appendLine("Memoria de Traductor: $memory")
        appendLine()
        appendLine("Estado real: ${state()}")
        appendLine()
        val seconds = LiveStats.durationMs / 1000
        appendLine("Duración: ${seconds / 60} min ${seconds % 60} s")
        appendLine("Captura: ${LiveStats.captureMethod ?: "sin sesión todavía"} · ${LiveStats.frameSize.ifEmpty { "sin imágenes todavía" }}")
        appendLine("Imágenes que avisó Android: ${if (prefs.singleShots) "solo las miradas" else "${LiveStats.frames}, sin copiarlas ni analizarlas"}")
        val reading = LiveStats.total(LiveStats.Stage.OCR)
        if (!prefs.singleShots && reading > 0 && LiveStats.durationMs > reading) appendLine(
            "Imágenes por segundo recibidas de Android: %.1f durante la lectura · %.1f el resto de la sesión. No son los FPS del juego.".format(
                Locale.ROOT, LiveStats.framesReading * 1000f / reading, (LiveStats.frames - LiveStats.framesReading) * 1000f / (LiveStats.durationMs - reading)))
        appendLine("Imágenes copiadas y comparadas: ${LiveStats.captures}" + if (LiveStats.captures > 0) " · una cada ${LiveStats.durationMs / LiveStats.captures} ms de media" else "")
        appendLine("De ellas, sin leer por no traer cambios o seguir moviéndose: ${LiveStats.unchanged}")
        appendLine("Pantallas leídas enteras: ${LiveStats.fullReads} · solo en parte: ${LiveStats.partialReads} · de parte a entera: ${LiveStats.partialToFull}")
        appendLine("De ellas, con la escena en marcha: ${LiveStats.fullInMotion} enteras · ${LiveStats.partialInMotion} en parte · quieta o en menús: ${LiveStats.fullReads - LiveStats.fullInMotion} enteras · ${LiveStats.partialReads - LiveStats.partialInMotion} en parte")
        appendLine("Por minuto: ${perMinute(LiveStats.fullReads)} enteras · ${perMinute(LiveStats.withheld + LiveStats.cancelled)} traducciones que llegaron tarde")
        appendLine("Lecturas sin nada nuevo: ${LiveStats.readsNothingNew}, de ellas ${LiveStats.readsEmpty} sin ningún texto en la pantalla")
        appendLine("Qué llevó a leer, entera o en parte: ${LiveStats.readCauses}")
        appendLine("Lecturas evitadas porque solo se movía el paisaje: ${LiveStats.scenerySkips} · descanso actual entre repasos: ${LiveStats.restMs} ms")
        appendLine("Motivos de las enteras: ${LiveStats.fullReasons}")
        appendLine("Renglones cortados que se completaron sin leerlo todo: ${LiveStats.widened}")
        appendLine("Búsquedas de texto: ${LiveStats.quickSearches} rápidas · ${LiveStats.preciseSearches} a tamaño completo · ${LiveStats.zonesRepeated} zonas repasadas por letra diminuta")
        appendLine("Segundas lecturas de renglones dudosos: ${LiveStats.linesTwice} · ${LiveStats.twiceBetter} mejoraron · ${LiveStats.twiceSame} dieron lo mismo · " +
            "${LiveStats.twiceDiscarded} descartadas · ${LiveStats.twiceMs} ms en total · ${LiveStats.twiceCpuMs} ms de procesador")
        appendLine("Segundas lecturas evitadas: ${LiveStats.twiceSpared} por no parecer texto · ${LiveStats.twiceRemembered} por saberse ya el resultado")
        appendLine("Textos que se escribían, dados por completos: ${LiveStats.releasedBy}")
        appendLine("Lecturas dejadas a medias porque la pantalla ya era otra: ${LiveStats.droppedReads}")
        appendLine("Superficie leída de media: ${LiveStats.surfacePercent?.let { "$it % de la pantalla" } ?: "sin medidas todavía"}")
        appendLine("Lecturas ahorradas, por ser una pantalla ya leída: ${LiveStats.reusedReads}")
        appendLine("Líneas que no se volvieron a reconocer, por ser las mismas: ${LiveStats.linesReused}")
        appendLine("Botones y toques notados: ${LiveStats.inputs}")
        appendLine("Traducciones hechas: ${LiveStats.translated}")
        appendLine("Traducciones reutilizadas: ${LiveStats.reused} · ${LiveStats.fromGlossary} del glosario o el vocabulario")
        appendLine("Traducciones abandonadas tras leer porque el texto ya no estaba: ${LiveStats.cancelled}")
        appendLine("Traducciones no enseñadas porque su texto se movió o cambió antes: ${LiveStats.withheld}" +
            " · ${LiveStats.withheldGone} ya sin texto debajo · ${LiveStats.withheldWrong} seguían ahí al volver a leer")
        appendLine("Traducciones quitadas porque su texto cambió: ${LiveStats.lifted} · ${LiveStats.liftedWrong} sobraba quitarlas, seguían ahí al volver a leer · " +
            "${LiveStats.liftedBack} se habían ido y volvieron después")
        appendLine("Lecturas repetidas por un fallo: ${LiveStats.restarts}")
        appendLine("Cambios de regiones: ${LiveStats.regionChanges}")
        appendLine()
        val all = LiveStats.durationMs.coerceAtLeast(1)
        fun sum(stage: LiveStats.Stage) = LiveStats.total(stage).let { "%.1f s (%d %%)".format(Locale.ROOT, it / 1000f, it * 100 / all) }
        appendLine("Tiempo acumulado, sobre lo que duró la sesión: OCR ${sum(LiveStats.Stage.OCR)} · traducción ${sum(LiveStats.Stage.TRANSLATE)} · filtros ${sum(LiveStats.Stage.FILTER)}")
        appendLine("Procesador usado por Traductor: %.1f s, el %d %% de un núcleo. Es trabajo, no temperatura.".format(Locale.ROOT, LiveStats.cpuMs / 1000f, LiveStats.cpuMs * 100 / all))
        for (stage in LiveStats.Stage.entries) appendLine("${stage.title}: ${LiveStats.of(stage) ?: missing(stage)}")
        appendLine()
        fun last(event: Pair<Long, String>?) = event?.let { (at, what) -> "${clock.format(Date(at))}, $what" } ?: "nada todavía"
        appendLine("Último botón del juego notado: ${last(LiveStats.lastButton)}")
        appendLine("Lo que detuvo la sesión: ${last(LiveStats.lastStop)}")
        LiveStats.laterStop?.let { appendLine("Después, ya detenida: ${last(it)}") }
        appendLine()
        append("Errores recientes: ")
        append(LiveStats.errors.joinToString("") { (at, what) -> "\n${clock.format(Date(at))} $what" }.ifEmpty { "ninguno" })
    }

    private fun perMinute(n: Int) = "%.1f".format(Locale.ROOT, n * 60_000f / LiveStats.durationMs.coerceAtLeast(1))

    /** Cuánto le queda a la consola para empezar a frenar: 0 % está fría y 100 % frena. No todas lo dicen. */
    private fun headroom(ctx: Context): String {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return ""
        val used = ctx.getSystemService(android.os.PowerManager::class.java).getThermalHeadroom(0)
        return if (used.isNaN()) "" else " · ${(used * 100).toInt()} % del límite"
    }

    private fun missing(stage: LiveStats.Stage) =
        if (stage.name.startsWith("INPUT") && LiveStats.inputs == 0) "no disponible: Android no ha avisado de ningún botón ni toque"
        else "no disponible: no ha ocurrido en esta sesión"
}
