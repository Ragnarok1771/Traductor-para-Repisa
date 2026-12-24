package com.yumikata.app.diagnostics

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.provider.MediaStore
import android.view.ContextThemeWrapper
import android.view.View.MeasureSpec
import androidx.core.graphics.createBitmap
import com.yumikata.app.OcrManager
import com.yumikata.app.Prefs
import com.yumikata.app.ui.GrowthLimits
import com.yumikata.app.ui.OverlayRenderConfig
import com.yumikata.app.ui.TextBox
import com.yumikata.app.ui.TranslationOverlayView
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Captura comparativa: el mismo fotograma original, traducido y con lo que Traductor vio en él. Solo se
 * hace al pedirla, y se queda en Descargas/Traductor, a la vista de quien la pidió. La imagen traducida
 * se compone aquí con el mismo dibujo que se usa sobre el juego; no es una captura de la pantalla.
 */
class Comparison(
    private val original: Bitmap,
    /** Lo leído antes de filtrar. */
    private val read: OcrManager.OcrResult?,
    private val boxes: List<TextBox>,
    /** Lo que se leyó, en coordenadas de la imagen; las demás medidas parten de su esquina. */
    private val crop: Rect,
    private val kept: List<Rect>,
    private val excluded: List<Rect>,
    /** Motores, idioma y ajustes, para la cabecera del informe. */
    private val header: String,
    /** Por qué no se traduce un texto. */
    private val why: (String) -> String,
) {
    private class Drawn(val box: TextBox, val frame: Rect?, val textPx: Float)

    lateinit var translated: Bitmap private set
    lateinit var diagnostic: Bitmap private set
    lateinit var report: String private set

    fun onScreen(r: Rect) = Rect(r).apply { offset(crop.left, crop.top) }

    /** En el hilo principal: usa la misma vista que se pinta sobre el juego. */
    fun compose(display: Context) {
        val view = TranslationOverlayView(
            ContextThemeWrapper(display, android.R.style.Theme_DeviceDefault), renderConfig = OverlayRenderConfig.from(Prefs(display)),
        )
        fun layOut() {
            view.measure(MeasureSpec.makeMeasureSpec(original.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(original.height, MeasureSpec.EXACTLY))
            view.layout(0, 0, original.width, original.height)
        }
        layOut()
        view.setBoxes(boxes, crop.left, crop.top, original.width, original.height, growthLimits = GrowthLimits(Rect(0, 0, crop.width(), crop.height()), kept))
        layOut()
        translated = withCaption(listOf(Color.WHITE to "Imagen reconstruida por Traductor con su propio dibujo: no es una captura de la pantalla.")) { canvas ->
            view.renderToOffscreen()?.let { canvas.drawBitmap(it, 0f, 0f, null); it.recycle() }
        }
        val drawn = view.placed().map { (box, frame, px) -> Drawn(box, frame, px) } + view.undrawn.map { Drawn(it, null, 0f) }
        diagnostic = diagnose(drawn.mapNotNull { it.frame })
        report = describe(drawn)
    }

    private val lines = read?.groups.orEmpty().flatMap { g -> g.lines.map { it.text to it.bounds } }
    private val discarded = lines.filter { (_, r) -> boxes.none { Rect.intersects(it.bounds, r) } }

    private fun overlaps(frames: List<Rect>): List<Rect> {
        val out = ArrayList<Rect>()
        val fixed = kept.map(::onScreen)
        frames.forEachIndexed { i, a ->
            for (b in fixed + frames.drop(i + 1)) Rect().takeIf { it.setIntersect(a, b) && it.width() > 1 && it.height() > 1 }?.let(out::add)
        }
        return out
    }

    private fun diagnose(frames: List<Rect>) = withCaption(
        listOf(
            READ to "Leído por el OCR", BLOCK to "Texto que se traduce", FRAME to "Cuadro de la traducción", KEPT to "Protegido: icono, dato, nombre o control",
            DISCARDED to "Leído y no traducido", EXCLUDED to "Fuera de las regiones o excluido", OVERLAP to "Posible superposición",
        ),
    ) { canvas ->
        canvas.drawColor(Color.argb(110, 0, 0, 0))
        val fill = Paint().apply { color = EXCLUDED; alpha = 90 }
        excluded.forEach { canvas.drawRect(it, fill) }
        canvas.save()
        canvas.clipOutRect(crop)
        canvas.drawPaint(fill)
        canvas.restore()
        val stroke = Paint().apply { style = Paint.Style.STROKE; strokeWidth = maxOf(2f, original.height / 540f) }
        fun outline(color: Int, rects: List<Rect>, grow: Int = 0) {
            stroke.color = color
            rects.forEach { canvas.drawRect(RectF(it).apply { inset(-grow.toFloat(), -grow.toFloat()) }, stroke) }
        }
        outline(READ, lines.map { onScreen(it.second) })
        outline(DISCARDED, discarded.map { onScreen(it.second) }, 2)
        outline(BLOCK, boxes.map { onScreen(it.bounds) }, 3)
        outline(KEPT, kept.map(::onScreen), 4)
        outline(FRAME, frames)
        fill.color = OVERLAP
        overlaps(frames).forEach { canvas.drawRect(it, fill) }
    }

    /** El original con [draw] encima y, debajo, una franja con la leyenda. */
    private fun withCaption(legend: List<Pair<Int, String>>, draw: (Canvas) -> Unit): Bitmap {
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = maxOf(14f, original.height / 50f) }
        val row = text.textSize * 1.6f
        val rows = ArrayList<ArrayList<Pair<Int, String>>>()
        var x = Float.MAX_VALUE
        for (entry in legend) {
            val width = text.measureText(entry.second) + 3 * row
            if (x + width > original.width) { rows += ArrayList<Pair<Int, String>>(); x = 0f }
            rows.last() += entry
            x += width
        }
        val out = createBitmap(original.width, original.height + ((rows.size + 0.5f) * row).toInt())
        val canvas = Canvas(out)
        canvas.drawColor(Color.rgb(20, 20, 24))
        canvas.drawBitmap(original, 0f, 0f, null)
        canvas.save()
        canvas.clipRect(0, 0, original.width, original.height)
        draw(canvas)
        canvas.restore()
        rows.forEachIndexed { i, entries ->
            var left = row / 2
            val base = original.height + (i + 1.1f) * row
            for ((color, label) in entries) {
                text.color = color
                canvas.drawRect(left, base - text.textSize * 0.7f, left + text.textSize * 0.7f, base, text)
                text.color = Color.WHITE
                canvas.drawText(label, left + text.textSize, base, text)
                left += text.measureText(label) + 3 * row
            }
        }
        return out
    }

    private fun describe(drawn: List<Drawn>): String = buildString {
        fun Rect.text() = "$left,$top ${width()}×${height()}"
        appendLine(header)
        appendLine("Imagen: ${original.width}×${original.height}. Las medidas son píxeles: izquierda,arriba ancho×alto.")
        appendLine("\nTEXTOS TRADUCIDOS (${drawn.size})")
        for (d in drawn) {
            appendLine("\n«${d.box.sourceText}» → «${d.box.translatedText}»")
            appendLine("  original ${onScreen(d.box.bounds).text()} · letra ${d.box.glyphHeight} · ${d.box.lineCount} renglón(es) · ${d.box.alignment}")
            appendLine(
                if (d.frame == null) "  no se dibuja: es igual al original o no cabe; está en el panel"
                else "  cuadro ${d.frame.text()} · tamaño de letra ${"%.0f".format(Locale.ROOT, d.textPx)}",
            )
        }
        appendLine("\nLEÍDO Y NO TRADUCIDO (${discarded.size})")
        for ((text, r) in discarded) appendLine("«$text» ${onScreen(r).text()}: ${why(text)}")
        appendLine("\nZONAS PROTEGIDAS (${kept.size})")
        for (r in kept) appendLine(onScreen(r).text())
        val overlaps = overlaps(drawn.mapNotNull { it.frame })
        appendLine("\nPOSIBLES SUPERPOSICIONES (${overlaps.size})")
        for (r in overlaps) appendLine(r.text())
    }

    /** Guarda los cuatro archivos y devuelve la carpeta. Lanza [IOException] si no puede. */
    fun save(ctx: Context): String {
        val folder = "Download/Traductor/" + SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.ROOT).format(Date())
        val written = ArrayList<Uri>()
        fun file(name: String, mime: String, write: (OutputStream) -> Unit) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("sin sitio para $name")
            written += uri
            (ctx.contentResolver.openOutputStream(uri) ?: throw IOException("no se puede escribir $name")).use(write)
        }
        try {
            for ((name, image) in listOf("1 original" to original, "2 traducida" to translated, "3 diagnostico" to diagnostic)) {
                file("$name.png", "image/png") { if (!image.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("no se pudo guardar $name") }
            }
            file("4 informe.txt", "text/plain") { it.write(report.toByteArray()) }
        } catch (e: Exception) {
            // Nunca una comparación a medias.
            written.forEach { runCatching { ctx.contentResolver.delete(it, null, null) } }
            throw e
        }
        return folder
    }

    private companion object {
        val READ = Color.rgb(150, 150, 160)
        val BLOCK = Color.rgb(70, 220, 120)
        val FRAME = Color.WHITE
        val KEPT = Color.rgb(80, 170, 255)
        val DISCARDED = Color.rgb(255, 190, 60)
        val EXCLUDED = Color.rgb(170, 90, 230)
        val OVERLAP = Color.rgb(255, 50, 60)
    }
}
