package com.yumikata.app.diagnostics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import com.yumikata.app.OcrManager
import com.yumikata.app.language.OcrBackend
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.language.translationCode
import com.yumikata.app.ocr.paddle.PaddleOcrSession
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

    /** [cpuMs] es el trabajo de procesador de una lectura, sumando todos los hilos: es lo que calienta. */
    data class Reader(
        val name: String, val loadMs: Long, val lines: List<Line>, val accuracy: Int, val error: String?, val cpuMs: Long = 0, val memoryMb: Long = 0,
    )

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
                // Con menos hilos cada lectura tarda más, pero puede gastar menos.
                if (engine is OcrBackend.Paddle) listOf(PaddleOcrSession.THREADS, 2).map { n ->
                    PaddleOcrSession.threads = n
                    reader("$name, $n hilos", progress)
                } else listOf(reader(name, progress))
            }.flatten()
        } finally {
            OcrModelManager.trialToken = null
            PaddleOcrSession.threads = PaddleOcrSession.THREADS
            OcrManager.instance.releaseAll()
        }
    }

    private suspend fun reader(name: String, progress: (String) -> Unit): Reader {
        progress(name)
        OcrManager.instance.releaseAll()
        val before = memoryMb()
        val scenes = sentences.map { it to Look.PLAIN } + Look.entries.drop(1).filter { it != Look.VERTICAL || source == SourceLangId.JA }
            .flatMap { look -> HARD.getValue(if (source == SourceLangId.JA) source else SourceLangId.EN).map { (look.title to it) to look } }
        val lines = ArrayList<Line>()
        var cold = 0L
        var cpu = 0L
        val error = attempt {
            cold = time { read(scenes.first().first.second, Look.PLAIN) }.first
            cpu = Process.getElapsedCpuTime()
            for ((scene, look) in scenes) {
                val (ms, answer) = time { read(scene.second, look) }
                lines += Line(scene.first, scene.second, answer, ms)
            }
            cpu = (Process.getElapsedCpuTime() - cpu) / scenes.size
        }
        val right = lines.sumOf { likeness(it.text, it.answer) } / lines.size.coerceAtLeast(1)
        return Reader(name, coldExtra(cold, lines), lines, right, error, cpu, memoryMb() - before)
    }

    private suspend fun read(text: String, look: Look): String {
        val image = draw(text, look)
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

        private fun draw(text: String, look: Look): Bitmap {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = look.size; color = Color.WHITE }
            val image = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image).apply { drawColor(Color.rgb(24, 28, 48)) }
            when (look) {
                Look.PLAIN, Look.SMALL -> canvas.drawText(text, 90f, 900f, paint)
                Look.FANCY -> {
                    paint.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
                    paint.shader = LinearGradient(0f, 860f, 0f, 905f, Color.rgb(255, 236, 160), Color.rgb(200, 120, 40), Shader.TileMode.CLAMP)
                    paint.setShadowLayer(4f, 3f, 3f, Color.BLACK)
                    canvas.drawText(text, 90f, 900f, paint)
                }
                Look.RETRO -> {
                    // Un juego de 480×270 ampliado cuatro veces, sin suavizar.
                    val small = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
                    paint.isAntiAlias = false
                    Canvas(small).apply { drawColor(Color.rgb(24, 28, 48)); drawText(text, 24f, 225f, paint) }
                    canvas.drawBitmap(small, null, Rect(0, 0, 1920, 1080), null)
                    small.recycle()
                }
                Look.VERTICAL -> text.forEachIndexed { i, c -> canvas.drawText(c.toString(), 960f, 200f + i * look.size * 1.1f, paint) }
            }
            return image
        }

        private enum class Look(val title: String, val size: Float) {
            PLAIN("", 40f), SMALL("Letra pequeña", 20f), FANCY("Letra de fantasía", 46f), RETRO("Juego retro ampliado", 12f), VERTICAL("Vertical", 40f),
        }

        private val HARD = mapOf(
            SourceLangId.EN to listOf("Weathered Iron Sword", "Do you want to equip this item?"),
            SourceLangId.JA to listOf("古びた鉄の剣", "この道具を装備しますか"),
        )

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
                appendLine("\n${r.name}: acierto ${r.accuracy} % · carga ${r.loadMs} ms · procesador ${r.cpuMs} ms por lectura · memoria +${r.memoryMb} MB · ${LiveStats.Summary.of(r.lines.map { it.ms }) ?: "sin medidas"}")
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
