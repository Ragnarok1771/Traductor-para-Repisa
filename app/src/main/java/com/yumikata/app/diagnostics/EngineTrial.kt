package com.yumikata.app.diagnostics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Debug
import android.os.SystemClock
import com.yumikata.app.OcrManager
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.language.translationCode
import com.yumikata.app.ocr.registry.OcrModelManager
import com.yumikata.app.ocr.registry.ocrLabel
import com.yumikata.app.ocr.registry.selectionToken
import com.yumikata.app.translation.LingvaBackend
import com.yumikata.app.translation.TranslationBackendRegistry
import com.yumikata.app.translation.mnn.MnnTranslator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Compara en la propia consola los motores ya descargados: los traductores con las mismas frases, los de
 * lectura con las mismas imágenes, y cada cosa por separado. Las frases están escritas para esto; no se
 * usa nada del juego ni se guarda nada.
 */
class EngineTrial(private val ctx: Context, private val source: SourceLangId, private val target: String) {

    data class Line(val kind: String, val text: String, val answer: String, val ms: Long)

    /** [loadMs] es lo que la primera frase tardó de más respecto a repetirla. */
    data class Translator(val name: String, val loadMs: Long, val memoryMb: Long, val lines: List<Line>, val error: String?)

    data class Reader(val name: String, val loadMs: Long, val lines: List<Line>, val accuracy: Int, val error: String?)

    private val sentences = SENTENCES.getValue(if (source in SENTENCES) source else SourceLangId.EN)

    suspend fun translators(progress: (String) -> Unit): List<Translator> {
        val code = source.translationCode
        return TranslationBackendRegistry.orderedBackends()
            .filter { it.id != LingvaBackend.ID && it.isSetUpFor(code, target) }
            .map { engine ->
                progress(engine.displayName)
                MnnTranslator.getInstance(ctx).unloadModel()
                val before = memoryMb()
                val lines = ArrayList<Line>()
                var cold = 0L
                val error = attempt {
                    cold = time { engine.translate(sentences.first().second, code, target) }.first
                    for ((kind, text) in sentences) {
                        progress("${engine.displayName}: ${lines.size + 1} de ${sentences.size}")
                        val (ms, answer) = time { engine.translate(text, code, target) }
                        lines += Line(kind, text, answer, ms)
                    }
                }
                Translator(engine.displayName, coldExtra(cold, lines), memoryMb() - before, lines, error)
            }
            .also { MnnTranslator.getInstance(ctx).unloadModel() }
    }

    suspend fun readers(progress: (String) -> Unit): List<Reader> {
        if (source !in SENTENCES) return emptyList()
        try {
            return OcrModelManager.availableBackends(ctx, source).mapNotNull { engine ->
                OcrModelManager.trialToken = engine.selectionToken
                if (OcrModelManager.selectedBackend(ctx, source) != engine) return@mapNotNull null // sin descargar
                val name = engine.ocrLabel(ctx)
                progress(name)
                OcrManager.instance.releaseAll()
                val lines = ArrayList<Line>()
                var cold = 0L
                val error = attempt {
                    cold = time { read(sentences.first().second) }.first
                    for ((kind, text) in sentences) {
                        val (ms, answer) = time { read(text) }
                        lines += Line(kind, text, answer, ms)
                    }
                }
                val right = lines.sumOf { likeness(it.text, it.answer) } / lines.size.coerceAtLeast(1)
                Reader(name, coldExtra(cold, lines), lines, right, error)
            }
        } finally {
            OcrModelManager.trialToken = null
            OcrManager.instance.releaseAll()
        }
    }

    private suspend fun read(text: String): String {
        val image = draw(text)
        try {
            return OcrManager.instance.recognise(image, source)?.fullText.orEmpty()
        } finally {
            image.recycle()
        }
    }

    private suspend fun attempt(work: suspend () -> Unit): String? = try {
        withContext(Dispatchers.Default) { work() }
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: e.javaClass.simpleName
    }

    private inline fun <T> time(work: () -> T): Pair<Long, T> {
        val started = SystemClock.elapsedRealtime()
        val result = work()
        return SystemClock.elapsedRealtime() - started to result
    }

    private fun coldExtra(cold: Long, lines: List<Line>) = (cold - (lines.firstOrNull()?.ms ?: 0)).coerceAtLeast(0)

    companion object {
        fun memoryMb() = Debug.getPss() / 1024

        private fun draw(text: String): Bitmap {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f; color = Color.WHITE }
            return Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888).also {
                Canvas(it).apply { drawColor(Color.rgb(24, 28, 48)); drawText(text, 90f, 900f, paint) }
            }
        }

        /** Parecido de 0 a 100 sin contar espacios: 100 es una lectura perfecta. */
        internal fun likeness(expected: String, read: String): Int {
            val a = expected.filterNot(Char::isWhitespace)
            val b = read.filterNot(Char::isWhitespace)
            var row = IntArray(b.length + 1) { it }
            for (i in a.indices) {
                val next = IntArray(b.length + 1)
                next[0] = i + 1
                for (j in b.indices) next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
                row = next
            }
            return 100 - 100 * row[b.length] / maxOf(a.length, b.length, 1)
        }

        /** Lo que se puede comprobar sin saber el idioma: que contestó, que tradujo y que no perdió cifras ni nombres. */
        internal fun warnings(line: Line): List<String> = buildList {
            if (line.answer.isBlank()) add("no contestó")
            else {
                val numbers = Regex("\\d+")
                val lost = numbers.findAll(line.text).map { it.value }.toList() - numbers.findAll(line.answer).map { it.value }.toSet()
                if (lost.isNotEmpty()) add("perdió ${lost.joinToString()}")
                if (line.kind == NAME && NAMES.none { it in line.answer }) add("cambió el nombre")
                if (line.kind != STATS && line.answer == line.text) add("quedó sin traducir")
            }
        }

        fun report(translators: List<Translator>, readers: List<Reader>): String = buildString {
            appendLine("LECTURA (imágenes iguales para todos)")
            if (readers.isEmpty()) appendLine("Sin motores que comparar para este idioma.")
            for (r in readers) {
                appendLine("\n${r.name}: acierto ${r.accuracy} % · carga ${r.loadMs} ms · ${LiveStats.Summary.of(r.lines.map { it.ms }) ?: "sin medidas"}")
                r.error?.let { appendLine("  Falló: $it") }
                r.lines.filter { likeness(it.text, it.answer) < 100 }.forEach { appendLine("  ${it.kind}: «${it.text}» → «${it.answer}»") }
            }
            appendLine("\nTRADUCCIÓN (texto exacto, sin pasar por la lectura)")
            for (t in translators) {
                appendLine("\n${t.name}: carga ${t.loadMs} ms · memoria +${t.memoryMb} MB · ${LiveStats.Summary.of(t.lines.map { it.ms }) ?: "sin medidas"}")
                t.error?.let { appendLine("  Falló: $it") }
                for (l in t.lines) {
                    appendLine("  ${l.kind} (${l.ms} ms): ${l.text}\n    → ${l.answer}" + warnings(l).joinToString("") { "  [$it]" })
                }
            }
            append("\nUn fallo que ya aparece en LECTURA no es culpa del traductor.")
        }

        private const val NAME = "Nombre"
        private const val STATS = "Estadísticas"
        private val NAMES = listOf("Ryza", "Lent", "ライザ")

        /** Frases escritas para esta prueba, al estilo de un juego de rol. */
        val SENTENCES: Map<SourceLangId, List<Pair<String, String>>> = mapOf(
            SourceLangId.JA to listOf(
                "Diálogo" to "この扉には鍵がかかっている。",
                "Diálogo" to "村の北にある洞窟には近づかないほうがいい。",
                "Diálogo" to "お前、本当に一人で行くつもりなのか？",
                "Diálogo largo" to "錬金術で作った道具は、使い方を間違えると危ないんだ。",
                "Menú" to "装備を変更しました。",
                "Menú" to "セーブしますか？",
                NAME to "ライザは工房で待っている。",
                STATS to "HP 120/120",
                "Cifras y signos" to "回復薬を3つ手に入れた！",
            ),
            SourceLangId.EN to listOf(
                "Diálogo" to "The door is locked.",
                "Diálogo" to "Stay away from the cave north of the village.",
                "Diálogo" to "Do you really intend to go there alone?",
                "Diálogo largo" to "Tools made with alchemy are dangerous if you misuse them, so listen carefully.",
                "Menú" to "Your equipment has been changed.",
                "Menú" to "Do you want to save your progress?",
                NAME to "Ryza is waiting for you at the workshop.",
                STATS to "HP 120/120",
                "Cifras y signos" to "You obtained 3 healing potions!",
            ),
        )
    }
}
