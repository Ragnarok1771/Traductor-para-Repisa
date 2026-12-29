package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.yumikata.app.diagnostics.LiveStats
import com.yumikata.app.model.TextSegments
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Qué zonas se leen cuando cambia parte de la pantalla, y que un renglón cortado no obligue a leerla entera. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReadMemoryTest {

    private val w = 1920
    private val h = 1080
    private val all = Rect(0, 0, w, h)
    private val memory = ReadMemory()
    private val rows = LinkedHashMap<String, Rect>()
    private val asked = ArrayList<List<Rect>?>()

    @Before fun clean() = LiveStats.reset()

    private fun screen(): Relief {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.rgb(20, 24, 50)) }
        for ((text, at) in rows) {
            val strokes = java.util.Random(text.hashCode().toLong())
            for (x in at.left until at.right - 6 step 6) if (strokes.nextInt(3) > 0) {
                canvas.drawRect(Rect(x, at.top, x + 3, at.bottom), Paint().apply { color = Color.WHITE })
            }
        }
        return Relief.Sampler().sample(bitmap, all)
    }

    /** Un lector que solo ve lo que cae dentro de cada zona, y corta lo que se sale. */
    private fun read(areas: List<Rect>?): OverlayToolkit.OcrPipelineRead {
        asked += areas
        val groups = (areas ?: listOf(all)).flatMap { a ->
            rows.mapNotNull { (text, at) ->
                val seen = Rect(at)
                if (!seen.intersect(a) || seen.width() < 12 || seen.height() < at.height() / 2) null
                else (if (seen == at) text else "trozo de $text").let { OcrManager.OcrGroup(it, seen, lines = listOf(OcrManager.LineBox(it, seen, 0))) }
            }
        }
        if (groups.isEmpty()) return OverlayToolkit.OcrPipelineRead(null, null)
        val result = OcrManager.OcrResult(groups.joinToString(" ") { it.text }, TextSegments.ofGroupTexts(groups.map { it.text }), groups)
        return OverlayToolkit.OcrPipelineRead(OverlayToolkit.OcrPipelineResult(result, "", 0, 0, w, h, w, h), null)
    }

    private fun look(): Set<String> = runBlocking {
        asked.clear()
        val now = screen()
        memory.read(now, emptyList(), emptyList(), BooleanArray(now.blocks), null) { areas, _ -> read(areas) }
            .result?.ocrResult?.groups.orEmpty().map { it.text }.toSet()
    }

    private fun list(n: Int, name: String = "fila", from: Int = 0) {
        for (i in from until n) rows["$name $i"] = Rect(100, 40 + i * 80, 700, 76 + i * 80)
    }

    @Test fun `una descripcion que cambia se lee sola`() {
        list(12)
        rows["vieja"] = Rect(1100, 900, 1700, 936)
        assertEquals(rows.keys, look())
        assertNull(asked.single())
        rows.remove("vieja"); rows["nueva"] = Rect(1100, 900, 1650, 936)
        assertEquals(rows.keys, look())
        assertTrue("$asked", asked.single()!!.single().height() < 200)
    }

    /** El texto nuevo se sale de donde cambió la imagen: antes esto costaba otra lectura entera. */
    @Test fun `un renglon cortado se completa sin leer toda la pantalla`() {
        list(10)
        look()
        // Lo que crece tan flojo que la comparación no lo nota: el lector sí lo corta.
        rows["frase larga"] = Rect(1000, 500, 1400, 536)
        val now = screen()
        rows["frase larga"] = Rect(1000, 500, 1800, 536)
        asked.clear()
        val found = runBlocking {
            memory.read(now, emptyList(), emptyList(), BooleanArray(now.blocks), null) { areas, _ -> read(areas) }
        }.result!!.ocrResult.groups.map { it.text }.toSet()
        assertEquals(rows.keys, found)
        assertTrue("nunca entera: $asked", asked.none { it == null })
        assertTrue("${LiveStats.widened}", LiveStats.widened in 1..2)
        assertEquals(0, LiveStats.partialToFull)
        assertEquals("solo el renglón", true, asked.drop(1).all { z -> z!!.sumOf { it.width() * it.height() } < w * h / 5 })
    }

    @Test fun `una lista entera que cambia se lee entera, y dice por que`() {
        list(12)
        for (i in 0 until 12) rows["derecha $i"] = Rect(1100, 40 + i * 80, 1800, 76 + i * 80)
        look()
        rows.clear()
        list(12, "otra"); for (i in 0 until 12) rows["otra derecha $i"] = Rect(1100, 40 + i * 80, 1800, 76 + i * 80)
        assertEquals(rows.keys, look())
        assertNull(asked.single())
        assertEquals("primera pantalla (1), había cambiado casi todo (1)", LiveStats.fullReasons)
    }

    /** Un poco por encima del límite fijo que había (55 %), con la mitad de los renglones fuera de lo que cambia. */
    @Test fun `algo mas de media pantalla con pocos renglones sigue siendo una lectura parcial`() {
        list(13)
        rows["una"] = Rect(800, 60, 1880, 100); rows["dos"] = Rect(800, 980, 1880, 1020)
        look()
        rows.remove("una"); rows.remove("dos")
        rows["media"] = Rect(780, 70, 1880, 1000)
        assertEquals(rows.keys, look())
        val part = asked.single()!!.sumOf { it.width() * it.height() } * 100 / (w * h)
        assertTrue("$part %", part in 51..80)
        assertNotNull(LiveStats.surfacePercent)
    }

    @Test fun `volver a una pantalla conocida no lee nada`() {
        list(6); val a = LinkedHashMap(rows); look()
        rows.clear(); list(9, "b"); look()
        rows.clear(); rows += a
        assertEquals(a.keys, look())
        assertTrue("$asked", asked.isEmpty())
        assertEquals(1, LiveStats.reusedReads)
    }
}
