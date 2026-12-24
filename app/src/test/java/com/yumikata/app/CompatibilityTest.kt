package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.view.View.MeasureSpec
import android.widget.TextView
import com.yumikata.app.filter.OcrFilter
import com.yumikata.app.filter.TextFilter
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.language.TextAlignment
import com.yumikata.app.language.TextOrientation
import com.yumikata.app.ocr.OcrPipeline
import com.yumikata.app.ocr.composites.DetectThenRecognize
import com.yumikata.app.ocr.core.DetectedRegion
import com.yumikata.app.ocr.core.OcrCapabilities
import com.yumikata.app.ocr.core.OcrImage
import com.yumikata.app.ocr.core.OcrOrientationSupport
import com.yumikata.app.ocr.core.OrientedBoxGeometry
import com.yumikata.app.ocr.core.RecognizedLine
import com.yumikata.app.ocr.core.RecognizedRegion
import com.yumikata.app.ocr.core.ResolvedOcr
import com.yumikata.app.ocr.core.TextDetector
import com.yumikata.app.ocr.core.TextRecognizer
import com.yumikata.app.ocr.paddle.PaddleOcrSession
import com.yumikata.app.ocr.paddle.PaddleRecognizer
import com.yumikata.app.ocr.paddle.synthesizeCharBoxes
import com.yumikata.app.ui.GrowthLimits
import com.yumikata.app.ui.OverlayRenderConfig
import com.yumikata.app.ui.TranslationOverlayView
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/**
 * Pantallas de juego inventadas, dibujadas y leídas con PaddleOCR por
 * `scripts/compatibilidad/escenas.py`. Aquí pasan por el agrupado, el filtro y el dibujo de la
 * app, con un traductor que contesta siempre lo mismo (y mal en los nombres: «Lent» → «Cuaresma»).
 * Deja en `app/build/compatibilidad` una imagen por escenario y `resultados.md`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w640dp-h360dp-land-xxhdpi")
class CompatibilityTest {

    private val ctx = RuntimeEnvironment.getApplication()

    @Before fun setUp() = ctx.setTheme(androidx.appcompat.R.style.Theme_AppCompat_Light)

    private class Truth(val text: String, val spanish: String, val role: String, val box: Rect)

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONArray.rect() = Rect(getInt(0), getInt(1), getInt(2), getInt(3))
    private fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** El motor de lectura del escenario: contesta lo que PaddleOCR leyó al generarlo. */
    private fun engine(reading: List<JSONObject>): DetectThenRecognize {
        val caps = OcrCapabilities(
            orientation = OcrOrientationSupport.BOTH, emitsCharBoxes = true, emitsElementBoxes = false,
            wholeRegionInput = false, threadSafe = true, selfPreprocesses = true, emitsSubLineBoxes = true,
        )
        val regions = reading.map { r ->
            val box = r.getJSONArray("b").rect()
            val quad = r.getJSONArray("q").let { q ->
                (0 until 4).map { PointF(q.getJSONArray(it).getDouble(0).toFloat(), q.getJSONArray(it).getDouble(1).toFloat()) }
            }
            val orientation = if (box.height() > box.width() * 1.5) TextOrientation.VERTICAL else TextOrientation.HORIZONTAL
            DetectedRegion(OrientedBoxGeometry.boxFor(box, quad, orientation, maxSlantDeg = 45f), quad, orientation, r.getDouble("s").toFloat())
        }
        return DetectThenRecognize(
            object : TextDetector {
                override val capabilities = caps
                override suspend fun detect(image: OcrImage) = regions
                override fun close() = Unit
            },
            object : TextRecognizer {
                override val capabilities = caps
                override suspend fun recognize(image: OcrImage, region: DetectedRegion): RecognizedRegion? {
                    val r = reading[regions.indexOfFirst { it === region }]
                    val confidence = r.getDouble("c").toFloat()
                    if (!PaddleRecognizer.passesDropScore(confidence)) return null
                    val text = r.getString("t")
                    val chars = r.getJSONArray("f").let { f ->
                        (0 until f.length()).map { i ->
                            val at = f.getJSONArray(i).getInt(0)
                            PaddleOcrSession.DecodedChar(text.substring(at, at + 1), at, f.getJSONArray(i).getDouble(1).toFloat())
                        }
                    }
                    val line = RecognizedLine(text, region.box, region.orientation, chars = synthesizeCharBoxes(chars, region.box, r.getBoolean("v")))
                    return RecognizedRegion(text, region.box, region.orientation, confidence, listOf(line))
                }
                override fun close() = Unit
            },
        )
    }

    /** Lo que contestaría un motor: la traducción del texto más parecido de la escena, sin saber de nombres. */
    private fun translate(text: String, truths: List<Truth>): String {
        val asked = plain(text)
        truths.firstOrNull { plain(it.text) == asked }?.let { return it.spanish }
        val inside = truths.filter { plain(it.text).length > 1 && plain(it.text) in asked }
        if (inside.isNotEmpty()) return inside.joinToString(" ") { it.spanish }
        val whole = truths.firstOrNull { asked.length > 3 && asked in plain(it.text) }
        return whole?.let { "«${it.spanish.take(max(4, it.spanish.length * asked.length / plain(it.text).length))}»" } ?: "«$text»"
    }

    private inner class Outcome(val number: Int, val title: String, val held: Boolean) {
        val faults = ArrayList<String>()
        var translated = 0
        var expected = 0
        var kept = 0
        var toKeep = 0
        val sizes = ArrayList<Float>()
        val score get() = "$translated/$expected"
    }

    private fun run(file: File): Outcome {
        val scene = JSONObject(file.readText())
        val out = Outcome(scene.getInt("n"), scene.getString("titulo"), scene.getBoolean("reserva"))
        val game = BitmapFactory.decodeFile(file.path.replace(".json", ".jpg")).copy(Bitmap.Config.ARGB_8888, true)
        val glossary = TextFilter.parseGlossary(Prefs(ctx).activeGlossary)
        val truths = scene.getJSONArray("textos").objects().map {
            Truth(it.getString("t"), TextFilter.direct(it.getString("t"), glossary, "es") ?: it.optString("es").takeIf { s -> !it.isNull("es") } ?: it.getString("t"), it.getString("rol"), it.getJSONArray("b").rect())
        }
        val icons = scene.getJSONArray("iconos").objects().map { it.getString("k") to it.getJSONArray("b").rect() }
        val zones = scene.getJSONArray("zonas").let { z -> (0 until z.length()).map { z.getJSONArray(it).rect() } }
        // La app pinta de negro lo excluido antes de leer: aquí se quita de la lectura.
        val reading = scene.getJSONArray("lectura").objects().filter { r -> zones.none { it.contains(r.getJSONArray("b").rect()) } }
        val lang = SourceLangId.fromCode(scene.getString("idioma"))!!
        Prefs(ctx).sourceLang = lang.code

        val ocr = runBlocking {
            val piped = OcrPipeline.run(
                engineProvider = { ResolvedOcr(engine(reading), null) }, bitmap = game, sourceLang = lang.code,
                screenshotWidth = game.width, recipe = OcrPreprocessingRecipe.Default, darkBackgroundProvider = { false },
                filterRuby = lang == SourceLangId.JA,
            )
            piped?.let { OcrManager.instance.buildOcrResult(it.groups, it.scaleFactor, false) }
                ?.let { OcrFilter.apply(it.copy(groups = SourceLayout.splitByFrames(it.groups, game)), Prefs(ctx)) }
        }
        if (System.getenv("ESCENA") == "${out.number}") ocr?.groups?.forEach { g -> println("GRUPO ${g.lines.map { "${it.text} ${it.bounds}" }}") }
        val groups = SourceLayout.align(ocr?.groups.orEmpty(), game)
        val boxes = OverlayToolkit.buildPlaceholderBoxes(
            groups.map { it.text }, groups.map { it.bounds }, groups.map { it.lines.size }, game, 0, 0,
            orientations = groups.map { it.orientation }, alignments = groups.map { it.alignment },
            slants = groups.map { Triple(it.angleDeg, it.orientedWidth, it.orientedHeight) },
        ).map { box ->
            box.copy(translatedText = TextFilter.direct(box.sourceText, glossary, "es") ?: translate(box.sourceText, truths))
        }
        val view = TranslationOverlayView(ctx, renderConfig = OverlayRenderConfig.from(Prefs(ctx)))
        fun layOut() {
            view.measure(MeasureSpec.makeMeasureSpec(game.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(game.height, MeasureSpec.EXACTLY))
            view.layout(0, 0, game.width, game.height)
        }
        layOut()
        view.setBoxes(boxes, 0, 0, game.width, game.height, growthLimits = GrowthLimits(Rect(0, 0, game.width, game.height), ocr?.keptBounds.orEmpty() + zones))
        layOut()
        save(out, game, view)
        judge(out, truths, icons, zones, boxes.mapIndexed { i, b -> b to view.getChildAt(i) }.filter { it.second.visibility == android.view.View.VISIBLE }, game)
        return out
    }

    private fun judge(
        out: Outcome, truths: List<Truth>, icons: List<Pair<String, Rect>>, zones: List<Rect>,
        drawn: List<Pair<com.yumikata.app.ui.TextBox, android.view.View>>, game: Bitmap,
    ) {
        fun frame(v: android.view.View) = Rect().also { r ->
            RectF(0f, 0f, v.width.toFloat(), v.height.toFloat()).apply { v.matrix.mapRect(this) }.round(r)
            r.offset(v.left, v.top)
        }
        /** Cuánto de [r] queda debajo de [cover]. */
        fun covered(r: Rect, cover: Rect) = Rect(r).let { if (it.intersect(cover)) it.width().toFloat() * it.height() / (r.width() * r.height()) else 0f }
        for (t in truths) {
            val over = drawn.filter { covered(t.box, frame(it.second)) > 0.3f }
            val text = over.joinToString(" ") { it.first.translatedText }
            when (t.role) {
                "traducir" -> {
                    out.expected++
                    val same = plain(t.text) == plain(t.spanish)
                    when {
                        same && over.isEmpty() || plain(text) == plain(t.spanish) -> out.translated++
                        over.isEmpty() -> out.faults += "sin traducir «${t.text}»"
                        else -> out.faults += "«${t.text}» sale como «$text»"
                    }
                    val box = over.singleOrNull()
                    val view = box?.second as? TextView
                    if (view != null && box.first.angleDeg == 0f && box.first.orientation == TextOrientation.HORIZONTAL && box.first.glyphHeight > 0) {
                        val ink = Rect()
                        Paint(view.paint).getTextBounds(t.text, 0, t.text.length, ink)
                        val lines = box.first.lineCount
                        out.sizes += ink.height() / (if (lines == 1) t.box.height().toFloat() else box.first.glyphHeight.toFloat())
                    }
                }
                else -> {
                    out.toKeep++
                    if (over.isEmpty() || plain(text) == plain(t.text) || plain(text) == plain(t.spanish) && (t.role == "cifra" || t.text[0].code >= 0x3000)) out.kept++
                    else out.faults += "${t.role} «${t.text}» tapado por «$text»"
                }
            }
        }
        for ((kind, r) in icons) {
            // Un retrato o un marco grandes no se pierden por un roce: cuentan los que se tapan de verdad.
            drawn.firstOrNull { covered(r, frame(it.second)) > 0.15f }?.let { out.faults += "icono $kind tapado por «${it.first.translatedText}»" }
        }
        for (z in zones) if (drawn.any { Rect.intersects(z, frame(it.second)) }) out.faults += "zona excluida tapada"
        for (i in drawn.indices) for (j in i + 1 until drawn.size) {
            val a = frame(drawn[i].second)
            val b = frame(drawn[j].second)
            if (drawn[i].first.angleDeg == 0f && drawn[j].first.angleDeg == 0f && Rect.intersects(a, b)) {
                out.faults += "«${drawn[i].first.translatedText}» pisa «${drawn[j].first.translatedText}»"
            }
        }
        for ((box, view) in drawn) {
            if (truths.none { Rect.intersects(it.box, box.bounds) }) out.faults += "lectura falsa «${box.sourceText}»"
            if (box.lineCount == 1 && box.alignment == TextAlignment.CENTER && box.angleDeg == 0f &&
                abs(frame(view).exactCenterX() - box.bounds.exactCenterX()) > 0.4f * box.bounds.height()
            ) out.faults += "«${box.translatedText}» descentrado"
            if (view is TextView && view.layout != null && view.layout.height > view.height + 2) out.faults += "«${box.translatedText}» cortado"
        }
        if (game.width == 0) out.faults += "sin imagen"
    }

    private fun save(out: Outcome, game: Bitmap, view: TranslationOverlayView) {
        val shot = game.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(shot).apply {
            for (i in 0 until view.childCount) view.getChildAt(i).takeIf { it.visibility == android.view.View.VISIBLE }?.let {
                save(); concat(it.matrix); translate(it.left.toFloat(), it.top.toFloat()); it.draw(this); restore()
            }
        }
        dir.resolve("%02d.png".format(out.number)).outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private val dir = File("build/compatibilidad").apply { mkdirs() }

    @Test fun `los escenarios de compatibilidad`() {
        val files = File(javaClass.getResource("/escenas")!!.toURI()).listFiles { f -> f.extension == "json" }!!.sorted()
        val results = files.map(::run)
        val report = buildString {
            appendLine("| N.º | Escenario | Traducido bien | Conservado | Tamaño frente al original | Fallos |")
            appendLine("|---|---|---|---|---|---|")
            for (r in results) {
                val size = if (r.sizes.isEmpty()) "—" else "%.0f–%.0f %%".format(r.sizes.min() * 100, r.sizes.max() * 100)
                appendLine("| ${r.number} | ${r.title} | ${r.score} | ${r.kept}/${r.toKeep} | $size | ${r.faults.joinToString("; ").ifEmpty { "ninguno" }} |")
            }
        }
        dir.resolve("resultados.md").writeText(report)
        println(report)
        assertTrue(results.size >= 26)
    }
}
