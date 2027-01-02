package com.yumikata.app

import android.graphics.Rect
import com.yumikata.app.diagnostics.LiveStats
import com.yumikata.app.ui.TextBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Cuándo se quita una traducción, y qué cuenta como haberla quitado de más. */
@RunWith(RobolectricTestRunner::class)
class PresenceTest {

    private val at = Rect(40, 300, 240, 322)
    private val box = TextBox("Arena cenicienta", at, sourceText = "Ashen Sand")
    private val there = listOf("Ashen Sand" to Rect(at))
    private val presence = Presence()

    @Before fun clean() = LiveStats.reset()

    private fun lift(ms: Long) = presence.lifted(listOf(box), ms)
    private fun read(ms: Long, texts: List<Pair<String, Rect>> = there, looked: Boolean = true) = presence.read(texts, ms) { looked }
    private fun may(seen: PinholeResult, ms: Long) = presence.mayLift(box, seen, ms, input = false)

    @Test fun `una retirada equivocada cuenta una sola vez aunque se lea muchas`() {
        lift(1_000)
        for (ms in 1_200L..6_000L step 200) read(ms)
        assertEquals(1, LiveStats.liftedWrong)
        assertEquals(0, LiveStats.liftedBack)
    }

    @Test fun `tras una falsa alarma se va con calma, y si las letras se van se quita igual`() {
        assertTrue(may(PinholeResult.REMOVE, 900))
        lift(1_000)
        read(1_300)
        assertEquals(1, LiveStats.liftedWrong)
        assertFalse(may(PinholeResult.REMOVE, 1_600))
        assertTrue(may(PinholeResult.REMOVE, 4_100))
        assertTrue("sus letras ya no están", may(PinholeResult.GONE, 1_600))
    }

    @Test fun `recoger dos objetos iguales, volver a un menu o repetir una frase no penaliza`() {
        for (i in 0L..9L) {
            lift(1_000 + i * 2_000)
            read(1_300 + i * 2_000, emptyList())
            read(1_900 + i * 2_000)
        }
        assertEquals(0, LiveStats.liftedWrong)
        assertEquals(10, LiveStats.liftedBack)
        assertTrue(may(PinholeResult.REMOVE, 21_050))
    }

    @Test fun `si no se miro ahi aun no se sabe, y pasado un rato ya no se juzga`() {
        lift(1_000)
        read(1_200, emptyList(), looked = false)
        assertEquals(0, LiveStats.liftedWrong)
        read(1_500)
        assertEquals("seguía ahí", 1, LiveStats.liftedWrong)
        lift(2_000)
        read(2_200, emptyList(), looked = false)
        read(9_000)
        assertEquals("cinco segundos después puede ser otra cosa", 1, LiveStats.liftedWrong)
    }

    @Test fun `una duda no deja nunca una traduccion mas de doce segundos`() {
        var ms = 0L
        for (wrong in 0..12) {
            assertFalse(may(PinholeResult.DOUBT, ms))
            val limit = minOf(3_000L shl wrong, 12_000L)
            assertFalse("$wrong", may(PinholeResult.DOUBT, ms + limit - 1))
            assertTrue("$wrong", may(PinholeResult.DOUBT, ms + limit))
            lift(ms + limit)
            read(ms + limit + 200)
            ms += limit + 1_000
        }
    }

    @Test fun `lo que se ve bien no se quita, y la duda empieza de cero`() {
        assertFalse(may(PinholeResult.DOUBT, 0))
        assertFalse(may(PinholeResult.KEEP, 2_900))
        assertFalse(may(PinholeResult.DOUBT, 3_000))
        assertTrue(may(PinholeResult.DOUBT, 6_000))
    }
}
