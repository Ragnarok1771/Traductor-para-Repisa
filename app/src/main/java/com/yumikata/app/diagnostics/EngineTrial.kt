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

    /** [cpuMs] es el trabajo de procesador de una lectura, sumando todos los hilos: es lo que calienta. [rounds]: la mediana de cada vuelta. */
    data class Reader(
        val name: String, val loadMs: Long, val lines: List<Line>, val error: String?, val cpuMs: Long = 0, val memoryMb: Long = 0, val rounds: List<Long> = emptyList(),
    )

    /** Una imagen de la prueba: sus renglones, y cómo se dibujan. */
    private class Scene(val kind: String, val look: Look, val lines: List<String>)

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

    /** Cada motor lee dos veces todas las imágenes, la segunda vuelta en orden inverso: así el calor y el turno pesan igual sobre todos. */
    suspend fun readers(only: (String) -> Boolean = { true }, progress: (String) -> Unit): List<Reader> {
        if (source !in SENTENCES) return emptyList()
        try {
            val engines = OcrModelManager.availableBackends(ctx, source).filter { engine ->
                OcrModelManager.trialToken = engine.selectionToken
                OcrModelManager.selectedBackend(ctx, source) == engine // si no, está sin descargar
            }.flatMap { engine ->
                // Dos hilos ya se descartaron para jugar: se dejan en uno solo, como referencia.
                val threads = if (engine !is OcrBackend.Paddle) listOf(null) else if (engine.adaptive) listOf(4, 3, 2) else listOf(4, 3)
                threads.map { engine to it }
            }.filter { (engine, threads) -> only(name(engine, threads)) }
            val scenes = scenes()
            val halves = (engines + engines.asReversed()).mapIndexed { i, (engine, threads) ->
                val name = name(engine, threads)
                OcrModelManager.trialToken = engine.selectionToken
                PaddleOcrSession.trialThreads = threads
                reader(name, scenes) { progress("$name · ${i + 1} de ${engines.size * 2}") }
            }
            return engines.indices.map { i ->
                val (a, b) = halves[i] to halves[halves.size - 1 - i]
                Reader(
                    a.name, (a.loadMs + b.loadMs) / 2, a.lines + b.lines, a.error ?: b.error, (a.cpuMs + b.cpuMs) / 2, maxOf(a.memoryMb, b.memoryMb), a.rounds + b.rounds,
                )
            }
        } finally {
            OcrModelManager.trialToken = null
            PaddleOcrSession.trialThreads = null
            OcrManager.instance.releaseAll()
        }
    }

    private fun name(engine: OcrBackend, threads: Int?) = engine.ocrLabel(ctx) + (threads?.let { ", $it hilos" } ?: "")

    private fun scenes(): List<Scene> {
        val ja = source == SourceLangId.JA
        val hard = HARD.getValue(if (ja) SourceLangId.JA else SourceLangId.EN)
        return sentences.map { (kind, text) -> Scene(kind, Look.PLAIN, listOf(text)) } +
            Look.entries.filter { it.title.isNotEmpty() && (it != Look.VERTICAL || ja) }.flatMap { look ->
                val texts = if (look == Look.MENU) listOf(MENU.getValue(if (ja) SourceLangId.JA else SourceLangId.EN)) else if (look.together) listOf(hard) else hard.map(::listOf)
                texts.map { Scene(look.title, look, it) }
            }
    }

    private suspend fun reader(name: String, scenes: List<Scene>, progress: () -> Unit): Reader {
        progress()
        OcrManager.instance.releaseAll()
        val before = memoryMb()
        val lines = ArrayList<Line>()
        var cold = 0L
        var cpu = 0L
        val error = attempt {
            cold = time { read(scenes.first()) }.first
            cpu = Process.getElapsedCpuTime()
            for (scene in scenes) {
                val (ms, answer) = time { read(scene) }
                lines += Line(scene.kind, scene.lines.joinToString("\n"), answer, ms)
            }
            cpu = (Process.getElapsedCpuTime() - cpu) / scenes.size
        }
        return Reader(name, coldExtra(cold, lines), lines, error, cpu, memoryMb() - before, listOfNotNull(LiveStats.Summary.of(lines.map { it.ms })?.median))
    }

    private suspend fun read(scene: Scene): String {
        val image = draw(scene.lines, scene.look)
        try {
            return OcrManager.instance.recognise(image, source)?.groups.orEmpty().flatMap { g -> g.lines.map { it.text }.ifEmpty { listOf(g.text) } }.joinToString("\n")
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

        private fun draw(lines: List<String>, look: Look): Bitmap {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = look.size; color = Color.WHITE }
            val image = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image).apply { drawColor(Color.rgb(24, 28, 48)) }
            fun below(x: Float, y: Float) = lines.forEachIndexed { i, text -> canvas.drawText(text, x, y + i * look.size * 1.5f, paint) }
            when (look) {
                Look.PLAIN, Look.SMALL -> below(90f, 900f)
                Look.FANCY -> {
                    paint.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
                    paint.shader = LinearGradient(0f, 860f, 0f, 905f, Color.rgb(255, 236, 160), Color.rgb(200, 120, 40), Shader.TileMode.CLAMP)
                    paint.setShadowLayer(4f, 3f, 3f, Color.BLACK)
                    below(90f, 900f)
                }
                Look.RETRO -> {
                    // Un juego de 480×270 ampliado cuatro veces, sin suavizar.
                    val small = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
                    paint.isAntiAlias = false
                    Canvas(small).apply { drawColor(Color.rgb(24, 28, 48)); lines.forEach { drawText(it, 24f, 225f, paint) } }
                    canvas.drawBitmap(small, null, Rect(0, 0, 1920, 1080), null)
                    small.recycle()
                }
                Look.VERTICAL -> lines.first().forEachIndexed { i, c -> canvas.drawText(c.toString(), 960f, 200f + i * look.size * 1.1f, paint) }
                Look.MENU -> lines.forEachIndexed { i, text ->
                    if (i == 2) canvas.drawRect(100f, 210f + i / 2 * 80f, 900f, 270f + i / 2 * 80f, Paint().apply { color = Color.rgb(214, 180, 90) })
                    paint.color = if (i == 2) Color.rgb(30, 24, 16) else Color.rgb(225, 228, 235)
                    canvas.drawText(text, if (i % 2 == 0) 140f else 1040f, 250f + i / 2 * 80f, paint)
                }
                Look.GLASS -> {
                    landscape(canvas)
                    canvas.drawRect(60f, 800f, 1860f, 1000f, Paint().apply { color = Color.argb(150, 10, 12, 30) })
                    below(110f, 875f)
                }
                Look.SUBTITLE -> {
                    landscape(canvas)
                    val edge = Paint(paint).apply { style = Paint.Style.STROKE; strokeWidth = 6f; color = Color.BLACK }
                    lines.forEachIndexed { i, text -> canvas.drawText(text, 420f, 930f + i * 60f, edge) }
                    below(420f, 930f)
                }
            }
            return image
        }

        /** Un paisaje cualquiera, siempre el mismo: colinas, hierba y piedras. */
        private fun landscape(canvas: Canvas) {
            val dice = java.util.Random(7)
            canvas.drawColor(Color.rgb(120, 170, 215))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            repeat(900) {
                val y = 420f + dice.nextInt(660)
                val x = dice.nextInt(1920).toFloat()
                paint.color = Color.rgb(50 + dice.nextInt(90), 90 + dice.nextInt(100), 40 + dice.nextInt(60))
                canvas.drawOval(x, y, x + 20 + dice.nextInt(160), y + 10 + dice.nextInt(60), paint)
            }
        }

        /** [together]: todos los textos en una imagen. */
        private enum class Look(val title: String, val size: Float, val together: Boolean = false) {
            PLAIN("", 40f), SMALL("Letra pequeña", 20f, true), FANCY("Letra de fantasía", 46f), RETRO("Juego retro ampliado", 12f), VERTICAL("Vertical", 40f),
            MENU("Menú de dos columnas", 34f, true), GLASS("Cuadro transparente sobre el paisaje", 40f, true), SUBTITLE("Subtítulo sobre el paisaje", 40f, true),
        }

        private val HARD = mapOf(
            SourceLangId.EN to listOf("Weathered Iron Sword", "Do you want to equip this item?"),
            SourceLangId.JA to listOf("古びた鉄の剣", "この道具を装備しますか"),
        )

        /** De izquierda a derecha y de arriba abajo; el tercero es el elegido, con otro fondo. */
        private val MENU = mapOf(
            SourceLangId.EN to listOf("Potions", "x12", "Reaper's Scythe", "ATK 1,284", "Amatite Ore", "x3", "Ryza's Staff", "Lv. 27", "Snake Slough", "x40", "Pretty Shell", "x8"),
            SourceLangId.JA to listOf("回復薬", "x12", "死神の大鎌", "攻撃力 1284", "鉄鉱石", "x3", "ライザの杖", "Lv. 27", "蛇の抜け殻", "x40", "きれいな貝殻", "x8"),
        )

        /** Lo que un lector acertó: los signos van aparte, para que un punto perdido no tape una palabra mal leída. */
        internal data class Score(
            val lines: Int = 0, val found: Int = 0, val letters: Int = 0, val wrong: Int = 0, val words: Int = 0, val wordsRight: Int = 0,
            val signs: Int = 0, val figures: Int = 0, val figuresRight: Int = 0, val names: Int = 0, val namesRight: Int = 0,
        ) {
            operator fun plus(o: Score) = Score(
                lines + o.lines, found + o.found, letters + o.letters, wrong + o.wrong, words + o.words, wordsRight + o.wordsRight,
                signs + o.signs, figures + o.figures, figuresRight + o.figuresRight, names + o.names, namesRight + o.namesRight,
            )

            val percent get() = 100 - 100 * minOf(wrong, letters) / maxOf(letters, 1)
        }

        private val WORD = Regex("[\\p{L}\\p{N}]+")

        internal fun score(line: Line): Score = line.text.lines().map { want ->
            val got = line.answer.lines().maxByOrNull { likeness(want, it) }.orEmpty()
            val seen = likeness(want, got) >= 50
            val answer = if (seen) got else ""
            fun plain(s: String) = s.filter(Char::isLetterOrDigit)
            fun signs(s: String) = s.filterNot { it.isLetterOrDigit() || it.isWhitespace() }
            val said = WORD.findAll(want).map { it.value }.toList()
            // Sin espacios de por medio también vale: se cuentan aparte de las letras.
            val rest = StringBuilder(plain(answer))
            fun take(word: String) = rest.indexOf(word).let { at -> (at >= 0).also { if (it) rest.delete(at, at + word.length) } }
            val right = said.map(::take)
            val names = NAMES.filter { it in want }
            Score(
                1, if (seen) 1 else 0, plain(want).length, distance(plain(want), plain(answer)), said.size, right.count { it },
                if (seen) distance(signs(want), signs(answer)) else 0,
                said.count { w -> w.any(Char::isDigit) }, said.indices.count { i -> right[i] && said[i].any(Char::isDigit) }, names.size, names.count { it in answer },
            )
        }.reduce(Score::plus)

        /** Parecido de 0 a 100 sin contar espacios: 100 es una lectura perfecta. */
        internal fun likeness(expected: String, read: String): Int {
            val a = expected.filterNot(Char::isWhitespace)
            val b = read.filterNot(Char::isWhitespace)
            return 100 - 100 * distance(a, b) / maxOf(a.length, b.length, 1)
        }

        private fun distance(a: String, b: String): Int {
            var row = IntArray(b.length + 1) { it }
            for (i in a.indices) {
                val next = IntArray(b.length + 1)
                next[0] = i + 1
                for (j in b.indices) next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
                row = next
            }
            return row[b.length]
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
            else appendLine("Dos vueltas, la segunda en orden inverso. Los signos se cuentan aparte de las letras.")
            for (r in readers) {
                val scores = r.lines.map { it.kind to score(it) }
                val all = scores.fold(Score()) { sum, (_, s) -> sum + s }
                appendLine("\n${r.name}: letras bien ${all.percent} % · carga ${r.loadMs} ms · procesador ${r.cpuMs} ms por lectura · memoria +${r.memoryMb} MB · ${LiveStats.Summary.of(r.lines.map { it.ms }) ?: "sin medidas"}" +
                    if (r.rounds.size > 1) " · por vueltas ${r.rounds.joinToString(" y ")} ms" else "")
                appendLine("  Renglones hallados ${all.found} de ${all.lines} · palabras bien ${all.wordsRight} de ${all.words} · letras mal ${all.wrong} de ${all.letters} · signos mal ${all.signs}" +
                    " · cifras ${all.figuresRight} de ${all.figures} · nombres ${all.namesRight} de ${all.names}")
                appendLine("  Por tipo: " + scores.groupBy({ it.first }, { it.second }).entries.joinToString(" · ") { (kind, s) -> "$kind ${s.reduce(Score::plus).percent} %" })
                r.error?.let { appendLine("  Falló: $it") }
                r.lines.filter { l -> score(l).let { it.wrong > 0 || it.found < it.lines } }.distinctBy { it.text to it.answer }
                    .forEach { appendLine("  ${it.kind}: «${it.text.replace("\n", " / ")}» → «${it.answer.replace("\n", " / ")}»") }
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
