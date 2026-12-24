package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.ocr.FrameReader
import com.yumikata.app.ocr.FrameReading
import com.yumikata.app.ocr.ReadRequest
import com.yumikata.app.ui.ZonesView.Gesture
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Regiones simultáneas, exclusiones y ajustes por juego. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class ZonesTest {

    private val prefs = Prefs(RuntimeEnvironment.getApplication())

    /** Lee un texto por cada mancha blanca de 20×10 que vea entera. */
    private class SpotReader(private val spots: Map<String, Rect>, private val raw: Bitmap) : FrameReader {
        val sizes = ArrayList<Pair<Int, Int>>()
        override suspend fun read(bitmap: Bitmap, request: ReadRequest): FrameReading {
            sizes += bitmap.width to bitmap.height
            val groups = ArrayList<OcrManager.OcrGroup>()
            for (y in 0..bitmap.height - 10) for (x in 0..bitmap.width - 20) {
                val color = bitmap.getPixel(x, y)
                val (text, at) = spots.entries.firstOrNull { raw.getPixel(it.value.left, it.value.top) == color } ?: continue
                if (x > 0 && bitmap.getPixel(x - 1, y) == color || y > 0 && bitmap.getPixel(x, y - 1) == color) continue
                val r = Rect(x, y, x + at.width(), y + at.height())
                groups += OcrManager.OcrGroup(text, r, lines = listOf(OcrManager.LineBox(text, r, 0)))
            }
            if (groups.isEmpty()) return FrameReading(null, null)
            return FrameReading(OcrManager.OcrResult(groups.joinToString(" ") { it.text }, emptyList(), groups), null)
        }
    }

    private fun entry(r: Rect) = RegionEntry("", r.top / 400f, r.bottom / 400f, r.left / 400f, r.right / 400f)

    private fun read(zones: List<Rect>, excluded: List<Rect>): Pair<SpotReader, OcrManager.OcrResult?> {
        val spots = mapOf(
            "arriba" to Rect(20, 20, 40, 30), "centro" to Rect(200, 200, 220, 210), "abajo" to Rect(300, 370, 320, 380),
        )
        val raw = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        spots.values.forEachIndexed { i, r ->
            for (y in r.top until r.bottom) for (x in r.left until r.right) raw.setPixel(x, y, Color.rgb(200 + i, 255, 255))
        }
        val reader = SpotReader(spots, raw)
        val surface = Zones.union(zones.map(::entry)) ?: RegionEntry("", 0f, 1f)
        val out = runBlocking {
            OverlayToolkit.runOcrPipeline(
                raw, surface, 0, reader, ReadRequest(SourceLangId.EN, 400, "es", "prueba"), zones = zones, excluded = excluded,
            )
        }.result
        // En coordenadas de la pantalla, vengan de donde vengan.
        out?.ocrResult?.groups?.forEach { g ->
            assertEquals(g.text, spots[g.text], Rect(g.bounds).apply { offset(out.cropLeft, out.cropTop) })
        }
        return reader to out?.ocrResult
    }

    @Test fun `solo se lee dentro de las regiones, y cada texto una vez`() {
        val (far, both) = read(listOf(Rect(0, 0, 400, 60), Rect(0, 340, 400, 400)), emptyList())
        assertEquals(listOf("arriba", "abajo"), both!!.groups.map { it.text })
        assertEquals("alejadas: dos lecturas pequeñas", listOf(400 to 60, 400 to 60), far.sizes)
        val (near, one) = read(listOf(Rect(0, 0, 230, 230), Rect(190, 190, 400, 400)), emptyList())
        assertEquals(listOf("arriba", "centro", "abajo"), one!!.groups.map { it.text })
        assertEquals("se pisan: una sola", listOf(400 to 400), near.sizes)
    }

    @Test fun `la exclusion manda sobre la region y ningun recuadro la cubre`() {
        val hole = Rect(190, 190, 240, 230)
        val (_, result) = read(listOf(Rect(0, 0, 400, 400)), listOf(hole))
        assertEquals(listOf("arriba", "abajo"), result!!.groups.map { it.text })
        assertTrue(hole in result.keptBounds)
        assertNull(read(emptyList(), listOf(Rect(0, 0, 400, 400))).second)
    }

    @Test fun `lo de fuera cubre exactamente lo que no es region`() {
        val within = Rect(0, 0, 100, 100)
        val zones = listOf(Rect(10, 10, 50, 50), Rect(40, 40, 90, 95))
        val outside = Zones.outside(zones, within)
        for (x in 0 until 100) for (y in 0 until 100) {
            assertEquals("$x,$y", if (zones.any { it.contains(x, y) }) 0 else 1, outside.count { it.contains(x, y) })
        }
        assertTrue(Zones.outside(emptyList(), within).isEmpty())
    }

    @Test fun `la zona de una version anterior se conserva y desactivar vuelve a pantalla completa`() {
        val sp = RuntimeEnvironment.getApplication().getSharedPreferences(Prefs.FILE, 0)
        sp.edit().putString("selected_region_by_display", """{"0":"default_bottom_33"}""").commit()
        assertEquals("Tercio inferior", prefs.activeZones(0).single().label)
        prefs.setTranslationZones(0, prefs.translationZones(0).map { it.copy(enabled = false) })
        assertTrue(prefs.activeZones(0).isEmpty())
        assertEquals(1, Prefs(RuntimeEnvironment.getApplication()).translationZones(0).size)
    }

    @Test fun `cada juego recupera lo suyo, tipos incluidos`() {
        prefs.sourceLang = "en"
        prefs.overlayBold = false
        prefs.captureIntervalSec = 2f
        prefs.switchGame("Atelier")
        assertEquals("un juego nuevo hereda", "en", prefs.sourceLang)
        prefs.sourceLang = "ja"
        prefs.overlayBold = true
        prefs.overlayMarginDp = 7
        prefs.setExclusionZones(0, listOf(RegionEntry("FPS", 0f, .1f)))
        prefs.switchGame("")
        assertEquals("en", prefs.sourceLang)
        assertEquals(false, prefs.overlayBold)
        assertEquals(2f, prefs.captureIntervalSec)
        assertTrue(prefs.exclusionZones(0).isEmpty())
        prefs.switchGame("Atelier")
        assertEquals("ja", prefs.sourceLang)
        assertEquals(7, prefs.overlayMarginDp)
        assertEquals("FPS", prefs.exclusionZones(0).single().label)
        prefs.deleteGame("Atelier")
        assertEquals("", prefs.gameProfile)
        assertEquals("en", prefs.sourceLang)
    }

    @Test fun `el dedo dibuja, mueve sin salirse y ajusta por la esquina`() {
        val zone = RegionEntry("a", .2f, .6f, .2f, .6f)
        fun drag(x: Float, y: Float, toX: Float, toY: Float) =
            Gesture.start(listOf(zone), x, y, .03f, .03f).apply { move(toX, toY) }
        fun RegionEntry.edges() = listOf(left, top, right, bottom).map { Math.round(it * 100) }
        assertEquals(listOf(60, 60, 100, 100), drag(.4f, .4f, .95f, .95f).zone.edges())
        assertEquals(listOf(20, 20, 80, 70), drag(.6f, .6f, .8f, .7f).zone.edges())
        assertEquals("cruzar el borde opuesto no invierte la región", listOf(10, 20, 20, 60), drag(.6f, .4f, .1f, .4f).zone.edges())
        val new = drag(.9f, .9f, .7f, .8f)
        assertTrue(new.isNew)
        assertEquals(listOf(70, 80, 90, 90), new.zone.edges())
        assertFalse(drag(.4f, .4f, .401f, .4f).moved)
    }
}
