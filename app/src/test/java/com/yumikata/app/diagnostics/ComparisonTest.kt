package com.yumikata.app.diagnostics

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import androidx.core.graphics.createBitmap
import com.yumikata.app.OcrManager.LineBox
import com.yumikata.app.OcrManager.OcrGroup
import com.yumikata.app.OcrManager.OcrResult
import com.yumikata.app.ui.TextBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComparisonTest {

    @Test fun `las tres imagenes salen del mismo fotograma y el informe explica lo que no se tradujo`() {
        val game = createBitmap(960, 540).apply { eraseColor(Color.rgb(40, 40, 60)) }
        // La lectura empieza en (100, 50): todo se cuenta desde ahí.
        val crop = Rect(100, 50, 900, 500)
        val word = Rect(20, 30, 180, 60)
        val icon = Rect(300, 30, 330, 60)
        fun group(text: String, r: Rect) = OcrGroup(text, r, lines = listOf(LineBox(text, r, 0)))
        val read = OcrResult("Equipment X", emptyList(), listOf(group("Equipment", word), group("X", icon)))
        val box = TextBox("Equipo", word, sourceText = "Equipment", bgColor = Color.rgb(40, 40, 60), glyphHeight = 24, freeSpace = Rect())
        val c = Comparison(game, read, listOf(box), crop, listOf(icon), listOf(Rect(0, 520, 960, 540)), "cabecera") { "icono" }
        c.compose(RuntimeEnvironment.getApplication())
        File("build/compatibilidad").apply { mkdirs() }.let { dir ->
            for ((name, image) in listOf("traducida" to c.translated, "diagnostico" to c.diagnostic)) {
                dir.resolve("comparativa-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 90, it) }
            }
        }
        assertEquals(960, c.translated.width)
        assertTrue("la leyenda va debajo, sin tapar el juego", c.translated.height > 540 && c.diagnostic.height > 540)
        // La traducción cae sobre la palabra, contando el recorte.
        val area = (120 until 280).flatMap { x -> (80 until 110).map { y -> c.translated.getPixel(x, y) } }
        assertTrue(area.any { Color.red(it) > 200 })
        assertTrue(c.report, "«Equipment» → «Equipo»" in c.report && "original 120,80 160×30" in c.report)
        assertTrue(c.report, "«X» 400,80 30×30: icono" in c.report)
    }
}
