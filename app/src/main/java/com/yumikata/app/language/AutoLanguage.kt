package com.yumikata.app.language

import com.yumikata.app.diagnostics.LiveStats
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.yumikata.app.Prefs
import com.yumikata.app.filter.TextFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/**
 * Detección automática del idioma del juego. Lee una muestra de la pantalla con
 * el reconocedor japonés de ML Kit (que también lee alfabeto latino, así que
 * sirve aunque el motor activo sea de otro idioma) y vota: solo cambia el
 * idioma cuando dos muestras seguidas coinciden, o una sola con mucho texto.
 * Una palabra suelta, un nombre o unas cifras no votan.
 *
 * shortcut: no distingue coreano, cirílico ni chino sin kana; esos se eligen a
 * mano. Añadir sus reconocedores si alguien los necesita en automático.
 */
class AutoLanguage(private val context: Context) {

    private var recognizer: TextRecognizer? = null
    private var lastProbeAt = 0L
    private var pending: SourceLangId? = null

    /** Cuándo toca confirmar un idioma visto una sola vez, en el reloj de [SystemClock.uptimeMillis]. */
    val confirmAtMs: Long?
        get() = if (pending == null) null
            else SystemClock.uptimeMillis() + lastProbeAt + PROBE_INTERVAL_MS - SystemClock.elapsedRealtime()

    fun reset() {
        recognizer?.close()
        recognizer = null
        lastProbeAt = 0L
        pending = null
    }

    /** Llamar antes de leer [frame]; puede cambiar `sourceLang`. */
    suspend fun probe(frame: Bitmap) {
        val prefs = Prefs(context)
        if (!prefs.autoDetectLang) return
        val now = SystemClock.elapsedRealtime()
        if (lastProbeAt != 0L && now - lastProbeAt < PROBE_INTERVAL_MS) return
        lastProbeAt = now
        val vote = LiveStats.timed(LiveStats.Stage.LANGUAGE) {
            val lines = withContext(Dispatchers.Default) { read(frame) }
            vote(lines) { LanguageDetector.detect(it).takeUnless { r -> r.indeterminate }?.code }
        } ?: return
        val current = prefs.sourceLangId
        if (vote.language == current) {
            pending = null
            return
        }
        if (vote.strong || pending == vote.language) {
            Log.i(TAG, "auto language: ${current.code} -> ${vote.language.code}")
            pending = null
            prefs.sourceLang = vote.language.code
        } else {
            pending = vote.language
            lastProbeAt = now - PROBE_INTERVAL_MS + CONFIRM_INTERVAL_MS
        }
    }

    private suspend fun read(frame: Bitmap): List<String> = try {
        val reader = recognizer ?: TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build()).also { recognizer = it }
        reader.process(InputImage.fromBitmap(frame, 0)).awaitUninterrupted()
            .textBlocks.flatMap { b -> b.lines.map { it.text } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "auto language read failed: ${e.javaClass.simpleName}")
        emptyList()
    }

    data class Vote(val language: SourceLangId, val strong: Boolean)

    companion object {
        private const val TAG = "AutoLanguage"
        private const val PROBE_INTERVAL_MS = 10_000L
        private const val CONFIRM_INTERVAL_MS = 1_500L

        internal suspend fun vote(lines: List<String>, identify: suspend (String) -> String?): Vote? {
            val useful = lines.filter {
                TextFilter.decide(it, emptyList(), TextFilter.Rules()).action == TextFilter.Action.TRANSLATE
            }
            val text = useful.joinToString(" ")
            val kana = text.count { it.code in 0x3041..0x30fa }
            val latin = text.count { it.isLetter() && it.code < 0x250 }
            // En pantallas mixtas manda el japonés: los menús japoneses llevan
            // palabras en inglés, pero no al revés.
            if (kana >= 4 && kana * 6 >= latin) return Vote(SourceLangId.JA, strong = kana >= 15)
            val words = text.split(' ').count { w -> w.count { it.isLetter() && it.code < 0x250 } >= 2 }
            if (latin < 12 || words < 3) return null
            val id = identify(text)?.let(LanguageDetector::toSourceLangId) ?: return null
            if (id == SourceLangId.JA) return null
            return Vote(id, strong = words >= 10)
        }
    }
}
