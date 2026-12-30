package com.yumikata.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.view.WindowManager
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.yumikata.app.CaptureService
import com.yumikata.app.BuildConfig
import com.yumikata.app.Heat
import com.yumikata.app.Prefs
import com.yumikata.app.R
import com.yumikata.app.diagnostics.EngineTrial
import com.yumikata.app.diagnostics.LiveStats
import com.yumikata.app.translation.LingvaBackend
import com.yumikata.app.translation.TranslationBackendRegistry
import com.yumikata.app.translation.mnn.MnnTranslator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Medidas de la sesión y comparación de motores. Solo se mira mientras está abierta. */
class DiagnosticsActivity : PageActivity() {

    override val pageTitle = "Diagnóstico"

    private val prefs by lazy { Prefs(this) }
    private val choices by lazy { Choices(this) }
    private var numbers: TextView? = null
    private var trial: Job? = null
    private var progress = ""
    private var result: String? = null

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    val memory = withContext(Dispatchers.Default) { EngineTrial.memoryMb() }
                    numbers?.text = session(memory)
                    delay(2_000)
                }
            }
        }
    }

    override fun content(page: Page) = with(page) {
        section("Esta sesión")
        numbers = label(session(null), 13.5f, R.attr.ptText).apply {
            setLineSpacing(0f, 1.25f)
            setTextIsSelectable(true)
        }.also { add(it, top = 4) }
        note("Son solo números: ni textos ni imágenes. Empiezan de cero con cada sesión y se pierden al cerrar Traductor.")
        button("Copiar las medidas", primary = false) { copy(numbers?.text.toString()) }

        section("Comparar motores")
        note(
            "Prueba en esta consola los motores ya descargados para ${prefs.sourceLangId.displayName()} → " +
                "${Choices.languageName(prefs.targetLang)}, con frases escritas para la prueba. Con los avanzados puede tardar varios " +
                "minutos y calentar la consola. Deja el juego abierto en la otra pantalla si quieres ver cuánto le afecta.",
        )
        when {
            trial?.isActive == true -> {
                note("Probando $progress…", R.attr.ptAccent)
                button("Cancelar", primary = false) { trial?.cancel(); trial = null; redraw() }
            }
            CaptureService.instance?.isLive == true -> note("Detén la traducción antes de comparar.", R.attr.ptWarning)
            else -> button("Comparar ahora", onClick = ::compare)
        }
        result?.let { text ->
            button("Copiar el resultado", primary = false) { copy(text) }
            add(label(text, 13f, R.attr.ptText).apply { setTextIsSelectable(true) })
        }
        Unit
    }

    private fun compare() {
        result = null
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val step = { name: String -> runOnUiThread { progress = name; redraw() } }
        trial = lifecycleScope.launch {
            val run = EngineTrial(applicationContext, prefs.sourceLangId, prefs.targetLang)
            val readers = run.readers(progress = step)
            result = EngineTrial.report(run.translators(step), readers)
        }.also { job ->
            job.invokeOnCompletion {
                runOnUiThread {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    if (trial === job) trial = null
                    if (!isDestroyed) redraw()
                }
            }
        }
    }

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

    private fun session(memoryMb: Long?): String = buildString {
        val ocr = choices.ocrEngines().firstOrNull { it.first == choices.ocrEngine }?.second ?: "—"
        val used = TranslationBackendRegistry.orderedBackends().firstOrNull {
            it.isUsable(com.yumikata.app.language.SourceLanguageProfiles[prefs.sourceLangId].translationCode, prefs.targetLang)
        }
        appendLine("Traductor ${BuildConfig.VERSION_NAME} · ${prefs.paceTitle} · pausa elegida ${prefs.captureIntervalMs} ms · mira cada ${prefs.lookMs} ms")
        appendLine("Lectura: $ocr")
        appendLine("Traducción elegida: ${used?.displayName ?: "sin motor"}" + if (used?.id == LingvaBackend.ID) " (en línea)" else "")
        appendLine("Modelo avanzado: " + if (MnnTranslator.getInstance(applicationContext).isLoaded) "cargado" else "sin cargar")
        appendLine("Han traducido de verdad: ${LiveStats.engines}")
        appendLine("Temperatura según Android: ${Heat.title}${headroom()}")
        appendLine("Memoria de Traductor: ${memoryMb?.let { "$it MB" } ?: "…"}")
        appendLine()
        appendLine("Estado real: ${state()}")
        appendLine()
        val seconds = LiveStats.durationMs / 1000
        appendLine("Duración: ${seconds / 60} min ${seconds % 60} s")
        appendLine("Captura: ${LiveStats.captureMethod ?: "sin sesión todavía"} · ${LiveStats.frameSize.ifEmpty { "sin imágenes todavía" }}")
        appendLine("Imágenes que avisó Android: ${if (prefs.singleShots) "solo las miradas" else "${LiveStats.frames}, sin copiarlas ni analizarlas"}")
        appendLine("Imágenes copiadas y comparadas: ${LiveStats.captures}" + if (LiveStats.captures > 0) " · una cada ${LiveStats.durationMs / LiveStats.captures} ms de media" else "")
        appendLine("De ellas, sin leer por no traer cambios o seguir moviéndose: ${LiveStats.unchanged}")
        appendLine("Pantallas leídas enteras: ${LiveStats.fullReads} · solo en parte: ${LiveStats.partialReads} · de parte a entera: ${LiveStats.partialToFull}")
        appendLine("De ellas, con la escena en marcha: ${LiveStats.fullInMotion} enteras · ${LiveStats.partialInMotion} en parte · quieta o en menús: ${LiveStats.fullReads - LiveStats.fullInMotion} enteras · ${LiveStats.partialReads - LiveStats.partialInMotion} en parte")
        appendLine("Por minuto: ${perMinute(LiveStats.fullReads)} enteras · ${perMinute(LiveStats.withheld + LiveStats.cancelled)} traducciones que llegaron tarde")
        appendLine("Lecturas sin ningún texto: ${LiveStats.readsEmpty} · sin nada nuevo: ${LiveStats.readsNothingNew}")
        appendLine("Lecturas evitadas porque solo se movía el paisaje: ${LiveStats.scenerySkips} · descanso actual entre repasos: ${LiveStats.restMs} ms")
        appendLine("Motivos de las enteras: ${LiveStats.fullReasons}")
        appendLine("Renglones cortados que se completaron sin leerlo todo: ${LiveStats.widened}")
        appendLine("Búsquedas de texto: ${LiveStats.quickSearches} rápidas · ${LiveStats.preciseSearches} a tamaño completo · ${LiveStats.zonesRepeated} zonas repasadas por letra diminuta")
        appendLine("Renglones leídos dos veces por alguna letra dudosa: ${LiveStats.linesTwice}")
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
        appendLine("Traducciones quitadas porque su texto cambió: ${LiveStats.lifted}")
        appendLine("Lecturas repetidas por un fallo: ${LiveStats.restarts}")
        appendLine("Cambios de regiones: ${LiveStats.regionChanges}")
        appendLine()
        val all = LiveStats.durationMs.coerceAtLeast(1)
        fun sum(stage: LiveStats.Stage) = LiveStats.total(stage).let { "%.1f s (%d %%)".format(Locale.ROOT, it / 1000f, it * 100 / all) }
        appendLine("Tiempo acumulado, sobre lo que duró la sesión: OCR ${sum(LiveStats.Stage.OCR)} · traducción ${sum(LiveStats.Stage.TRANSLATE)} · filtros ${sum(LiveStats.Stage.FILTER)}")
        appendLine("Procesador usado por Traductor: %.1f s, el %d %% de un núcleo. Es trabajo, no temperatura.".format(Locale.ROOT, LiveStats.cpuMs / 1000f, LiveStats.cpuMs * 100 / all))
        for (stage in LiveStats.Stage.entries) appendLine("${stage.title}: ${LiveStats.of(stage) ?: missing(stage)}")
        appendLine()
        val clock = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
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
    private fun headroom(): String {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return ""
        val used = getSystemService(android.os.PowerManager::class.java).getThermalHeadroom(0)
        return if (used.isNaN()) "" else " · ${(used * 100).toInt()} % del límite"
    }

    private fun missing(stage: LiveStats.Stage) =
        if (stage.name.startsWith("INPUT") && LiveStats.inputs == 0) "no disponible: Android no ha avisado de ningún botón ni toque"
        else "no disponible: no ha ocurrido en esta sesión"

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Traductor", text))
        toast("Copiado")
    }
}
