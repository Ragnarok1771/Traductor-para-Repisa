package com.yumikata.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.view.WindowManager
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.yumikata.app.CaptureService
import com.yumikata.app.Prefs
import com.yumikata.app.R
import com.yumikata.app.diagnostics.EngineTrial
import com.yumikata.app.diagnostics.SessionReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Medidas de la sesión y comparación de motores. Solo se mira mientras está abierta. */
class DiagnosticsActivity : PageActivity() {

    override val pageTitle = "Diagnóstico"

    private val prefs by lazy { Prefs(this) }
    private var numbers: TextView? = null
    private var trial: Job? = null
    private var progress = ""
    private var result: String? = null

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    // Medir la memoria recorre todo el proceso: con el juego en marcha, de tarde en tarde.
                    val memory = withContext(Dispatchers.Default) { EngineTrial.memoryMb() }
                    repeat(5) {
                        numbers?.text = SessionReport.current(this@DiagnosticsActivity, memory)
                        delay(2_000)
                    }
                }
            }
        }
    }

    override fun content(page: Page) = with(page) {
        section("Esta sesión")
        numbers = label(SessionReport.current(this@DiagnosticsActivity, null), 13.5f, R.attr.ptText).apply {
            setLineSpacing(0f, 1.25f)
            setTextIsSelectable(true)
        }.also { add(it, top = 4) }
        note("Son solo números: ni textos ni imágenes. Empiezan de cero con cada sesión.")
        button("Copiar las medidas", primary = false) { copy(numbers?.text.toString()) }

        val saved = SessionReport.saved(this@DiagnosticsActivity)
        if (saved.isNotEmpty()) {
            section("Sesiones guardadas")
            for (file in saved) {
                val name = SessionReport.name(file)
                row(name, file.useLines { lines -> lines.firstOrNull { it.startsWith("Duración") } })
                actions("Copiar" to { copy(file.readText()) }, "Borrar" to { file.delete(); redraw() }, about = name)
            }
            button("Borrar todas las sesiones", primary = false) { saved.forEach { it.delete() }; redraw() }
            note("Se guardan las últimas ${SessionReport.KEEP} en la consola, y no salen de ella.")
        }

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

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Traductor", text))
        toast("Copiado")
    }
}
