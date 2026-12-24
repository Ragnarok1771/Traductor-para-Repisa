package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.View.MeasureSpec
import android.widget.TextView
import com.yumikata.app.OcrManager.LineBox
import com.yumikata.app.OcrManager.OcrGroup
import com.yumikata.app.language.TextAlignment
import com.yumikata.app.ui.GrowthLimits
import com.yumikata.app.ui.OverlayRenderConfig
import com.yumikata.app.ui.TextBox
import com.yumikata.app.ui.TranslationOverlayView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Un juego dibujado a mano, con métricas de letra reales: la traducción debe
 *  medir lo mismo que el original, quedarse en su sitio y no tapar a nadie. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w640dp-h360dp-land-xxhdpi")
class SyntheticGameTest {

    private val ctx = RuntimeEnvironment.getApplication()
    private val game = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(game).apply { drawColor(Color.rgb(24, 32, 60)) }
    private val kept = ArrayList<Rect>()

    private fun ink(size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = Color.WHITE }

    /** Escribe [text] y devuelve la caja que daría un OCR ajustado. */
    private fun write(text: String, x: Int, baseline: Int, size: Float = 40f, color: Int = Color.WHITE): Rect {
        val paint = ink(size).apply { this.color = color }
        canvas.drawText(text, x.toFloat(), baseline.toFloat(), paint)
        return Rect().also { paint.getTextBounds(text, 0, text.length, it); it.offset(x, baseline) }
    }

    private fun panel(r: Rect, color: Int) = canvas.drawRect(r, Paint().apply { this.color = color })

    private fun group(text: String, vararg lines: Rect) = OcrGroup(
        text, Rect(lines[0]).apply { lines.forEach { union(it) } }, lines = lines.map { LineBox(text, it, 0) },
    )

    private fun show(name: String, vararg texts: Pair<OcrGroup, String>): TranslationOverlayView {
        val groups = SourceLayout.align(texts.map { it.first }, game)
        val boxes = OverlayToolkit.buildPlaceholderBoxes(
            groups.map { it.text }, groups.map { it.bounds }, groups.map { it.lines.size }, game, 0, 0,
            alignments = groups.map { it.alignment },
        ).zip(texts) { box, (_, spanish) -> box.copy(translatedText = spanish) }
        ctx.setTheme(androidx.appcompat.R.style.Theme_AppCompat_Light)
        val view = TranslationOverlayView(ctx, renderConfig = OverlayRenderConfig())
        fun layOut() {
            view.measure(MeasureSpec.makeMeasureSpec(1920, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY))
            view.layout(0, 0, 1920, 1080)
        }
        layOut()
        view.setBoxes(boxes, 0, 0, 1920, 1080, growthLimits = GrowthLimits(Rect(0, 0, 1920, 1080), kept))
        layOut()
        // Para revisar a ojo: app/build/sintetico/<nombre>.png
        val out = game.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(out).drawBitmap(view.renderToOffscreen()!!, 0f, 0f, null)
        File("build/sintetico").apply { mkdirs() }.resolve("$name.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 90, it) }
        return view
    }

    private fun TranslationOverlayView.child(i: Int) = getChildAt(i) as TextView
    private fun TextView.frame() = Rect(left, top, right, bottom)
    private fun near(expected: Float, actual: Float, tolerance: Float) =
        assertTrue("esperado $expected, es $actual", kotlin.math.abs(expected - actual) <= tolerance)

    @Test fun `una traduccion corta conserva el tamano original`() {
        val v = show("corta", group("Equipment", write("Equipment", 200, 300)) to "Equipo")
        near(40f, v.child(0).textSize, 4f)
    }

    @Test fun `una traduccion larga usa el fondo libre en un solo renglon`() {
        val v = show("larga", group("Save", write("Save", 200, 300)) to "Guardar la partida actual")
        assertEquals(1, v.child(0).lineCount)
        near(40f, v.child(0).textSize, 4f)
    }

    @Test fun `la etiqueta del nivel no tapa la cifra`() {
        val label = write("LV", 200, 300)
        val number = write("13", label.right + 14, 300)
        kept += number
        val v = show("nivel", group("LV", label) to "NV")
        assertFalse(Rect.intersects(v.child(0).frame(), number))
    }

    @Test fun `sin sitio encoge, y si ni asi cabe deja el original`() {
        val text = write("Item", 230, 300)
        panel(Rect(150, 260, 218, 310), Color.RED)
        panel(Rect(text.right + 12, 260, text.right + 90, 310), Color.GREEN)
        panel(Rect(150, 200, 420, 252), Color.YELLOW)
        panel(Rect(150, 318, 420, 370), Color.CYAN)
        val group = group("Item", text)
        val small = show("encogida", group to "Objetos")
        assertTrue(small.child(0).textSize < 38f)
        assertTrue(small.child(0).right <= text.right + 12)
        assertEquals(1, small.child(0).lineCount)
        val none = show("no cabe", group to "Objetos de recuperación del grupo")
        assertEquals(1, none.undrawn.size)
        assertEquals(0, none.getChildFootprints().size)
    }

    @Test fun `el texto centrado en su boton sigue centrado`() {
        val button = Rect(600, 400, 1100, 480)
        panel(button, Color.rgb(120, 60, 160))
        val width = ink(40f).measureText("Continue").toInt()
        val g = group("Continue", write("Continue", 850 - width / 2, 454))
        assertEquals(TextAlignment.CENTER, SourceLayout.align(listOf(g), game).single().alignment)
        val v = show("boton", g to "Continuar la partida")
        near(850f, v.child(0).frame().exactCenterX(), 6f)
        assertTrue(button.contains(v.child(0).frame()))
    }

    @Test fun `las columnas de un menu mandan sobre la alineacion`() {
        val left = listOf("Items", "Equipment", "Skills").mapIndexed { i, t -> group(t, write(t, 200, 300 + i * 70)) }
        assertTrue(SourceLayout.align(left, game).all { it.alignment == TextAlignment.LEFT })
        val right = listOf("Items", "Equipment", "Skills").mapIndexed { i, t ->
            group(t, write(t, 1500 - ink(40f).measureText(t).toInt(), 300 + i * 70))
        }
        assertTrue(SourceLayout.align(right, game).all { it.alignment == TextAlignment.RIGHT })
        val v = show("menus", *(left + right).zip(listOf("Objetos", "Equipamiento", "Habilidades", "Objetos", "Equipamiento", "Habilidades")).toTypedArray())
        (0 until 5).forEach { i -> assertFalse(Rect.intersects(v.child(i).frame(), v.child(i + 1).frame())) }
    }

    @Test fun `un dialogo usa varios renglones dentro de su cuadro`() {
        val bubble = Rect(200, 760, 1720, 1020)
        panel(bubble, Color.rgb(245, 240, 225))
        val lines = arrayOf(
            write("Hey, we should head back before it gets dark.", 260, 840, 44f, Color.rgb(50, 40, 30)),
            write("The forest is dangerous at night.", 260, 900, 44f, Color.rgb(50, 40, 30)),
        )
        val v = show(
            "dialogo",
            group("Hey, we should head back before it gets dark. The forest is dangerous at night.", *lines) to
                "Oye, deberíamos volver antes de que oscurezca del todo. El bosque es muy peligroso de noche, ya lo sabes.",
        )
        val child = v.child(0)
        assertTrue(bubble.contains(child.frame()))
        assertTrue("legible: ${child.textSize}", child.textSize >= 36f)
        assertTrue("completo", child.layout.height <= child.height)
    }

    @Test fun `un icono junto a la palabra queda a la vista, tambien sobre degradado`() {
        canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 1920f, 0f, Color.rgb(20, 20, 40), Color.rgb(120, 60, 60), Shader.TileMode.CLAMP) })
        val word = write("Attacker", 300, 300)
        val icon = Rect(word.left - 50, 265, word.left - 10, 305)
        canvas.drawOval(RectF(icon), ink(1f).apply { color = Color.YELLOW })
        val v = show("icono", group("Attacker", word) to "Atacante principal")
        assertFalse(Rect.intersects(v.child(0).frame(), icon))
        near(40f, v.child(0).textSize, 5f)
    }

    @Test fun `lo que no cambia no se dibuja`() {
        val v = show("igual", group("Ryza", write("Ryza", 300, 300)) to "Ryza")
        assertEquals(listOf("Ryza"), v.undrawn.map(TextBox::sourceText))
    }

    @Test fun `en un menu de ajustes todo empieza donde el original, mide lo mismo y no lo encoge una nota mas pequena`() {
        val rows = listOf("Difficulty" to "Dificultad", "Battle speed" to "Velocidad de batalla", "Camera" to "Restablecer la cámara")
        val groups = rows.mapIndexed { i, (t, _) -> group(t, write(t, 200, 300 + i * 90)) }
        val note = group("Changes how quickly things happen.", write("Changes how quickly things happen.", 200, 800, size = 34f))
        val v = show("ajustes", *(groups.zip(rows.map { it.second }) + (note to "Cambia lo rápido que pasa todo.")).toTypedArray())
        val texts = (0 until 4).map { v.child(it) }
        for (t in texts) near(200f, (t.left + t.paddingLeft).toFloat(), 6f)
        texts.take(3).map { it.textSize }.let { assertTrue("$it", it.max() <= 1.08f * it.min()) }
        assertTrue("${texts.map { it.textSize }}", texts[0].textSize > texts[3].textSize)
    }

    @Test fun `el contorno de un texto gris sobre fondo oscuro es oscuro`() {
        val v = show("gris", group("Network", write("Network", 300, 300, color = Color.rgb(170, 170, 190))) to "Red")
        assertEquals(Color.BLACK, (v.child(0) as com.yumikata.app.ui.OutlinedTextView).outlineColor)
    }
}
