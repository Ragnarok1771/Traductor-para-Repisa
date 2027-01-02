package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.util.Random

/** Lo que se ve por los agujeritos de una caja opaca: mitad juego, mitad caja. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PinholeCheckTest {

    private val w = 300
    private val h = 48
    private val box = Rect(0, 0, w, h)

    private fun image(at: (x: Int, y: Int) -> Int) =
        Bitmap.createBitmap(IntArray(w * h) { at(it % w, it / w).coerceIn(0, 255).let { v -> Color.rgb(v, v, v) } }, w, h, Bitmap.Config.ARGB_8888)

    /** Trazos de 4 px, distintos por texto. */
    private fun strokes(seed: Int): (Int, Int) -> Boolean {
        val on = BooleanArray(w / 4 + 1) { Random(seed * 1000L + it).nextInt(10) < 4 }
        return { x, y -> y in 10..36 && on[x / 4] }
    }

    private val caption = image { x, y -> if (strokes(99)(x, y)) 250 else 20 }

    private fun judge(before: (Int, Int) -> Int, ink: Int? = null, now: (Int, Int) -> Int): PinholeResult {
        val seen = image { x, y -> (now(x, y).coerceIn(0, 255) + Color.red(caption.getPixel(x, y))) / 2 }
        return PinholeCheck.judge(seen, image(before), caption, box, emptyList(), ink?.let { Color.rgb(it, it, it) })
    }

    @Test fun `quieto se queda y sin sus letras se va, con cualquier contraste`() {
        val text = strokes(1)
        for (contrast in listOf(12, 25, 60, 120, 200, -30, -150)) {
            val base = if (contrast > 0) 20 else 220
            val on = { x: Int, y: Int -> base + if (text(x, y)) contrast else 0 }
            assertEquals("$contrast", PinholeResult.KEEP, judge(on, now = on))
            assertEquals("$contrast", PinholeResult.GONE, judge(on) { _, _ -> base })
            assertNotEquals("$contrast, otro texto", PinholeResult.KEEP, judge(on) { x, y -> base + if (strokes(2)(x, y)) contrast else 0 })
        }
    }

    @Test fun `un degradado, menos luz o ruido no son otro texto`() {
        val text = strokes(3)
        val slope = { x: Int, y: Int -> 40 + x / 3 + if (text(x, y)) 40 else 0 }
        assertEquals(PinholeResult.KEEP, judge(slope, now = slope))
        assertEquals(PinholeResult.GONE, judge(slope) { x, _ -> 40 + x / 3 })
        assertEquals("algo más oscuro", PinholeResult.KEEP, judge(slope) { x, y -> slope(x, y) * 8 / 10 })
        val noise = Random(5)
        assertEquals("ruido", PinholeResult.KEEP, judge(slope) { x, y -> slope(x, y) + noise.nextInt(21) - 10 })
    }

    @Test fun `una palabra que cambia dentro de una fila de poco contraste se nota`() {
        val a = strokes(7)
        val b = strokes(8)
        val before = { x: Int, y: Int -> 60 + if (a(x, y)) 30 else 0 }
        assertEquals(PinholeResult.REMOVE, judge(before) { x, y -> 60 + if (if (x < 200) a(x, y) else b(x, y)) 30 else 0 })
    }

    @Test fun `sin dibujo que reconocer se duda, no se da por bueno`() {
        assertEquals(PinholeResult.DOUBT, judge({ _, _ -> 90 }) { _, _ -> 92 })
    }

    @Test fun `unas letras sueltas sobre una escena que se mueve siguen ahi, y al irse o cambiar se nota`() {
        val scene = { seed: Int -> { x: Int, y: Int -> Random(seed * 7919L + (x + seed * 11) / 9 * 31 + y / 7).nextInt(200) } }
        fun over(text: Int, s: Int) = { x: Int, y: Int -> if (strokes(text)(x, y)) 245 else scene(s)(x, y) }
        for (s in 2..9) {
            assertEquals("escena $s", PinholeResult.KEEP, judge(over(1, 1), 245, over(1, s)))
            assertNotEquals("se fue, escena $s", PinholeResult.KEEP, judge(over(1, 1), 245, scene(s)))
            assertNotEquals("otro texto, escena $s", PinholeResult.KEEP, judge(over(1, 1), 245, over(2, s)))
            // Un solo número distinto al final del renglón.
            val end = { x: Int, y: Int -> if (x < 264) over(1, s)(x, y) else over(3, s)(x, y) }
            assertNotEquals("otro final, escena $s", PinholeResult.KEEP, judge(over(1, 1), 245, end))
        }
    }

    /** El nombre de un enemigo bajo una traducción más larga que él: casi todo lo que se ve es paisaje. */
    @Test fun `un nombre corto en un cuadro mayor que el sigue ahi, y al irse o cambiar se nota`() {
        val scene = { seed: Int -> { x: Int, y: Int -> Random(seed * 7919L + (x + seed * 11) / 9 * 31 + y / 7).nextInt(200) } }
        fun over(text: Int, s: Int) = { x: Int, y: Int -> if (x < 64 && y in 14..28 && strokes(text)(x, y)) 245 else scene(s)(x, y) }
        for (s in 2..9) {
            assertEquals("escena $s", PinholeResult.KEEP, judge(over(1, 1), 245, over(1, s)))
            assertEquals("se fue, escena $s", PinholeResult.GONE, judge(over(1, 1), 245, scene(s)))
            assertNotEquals("otro nombre, escena $s", PinholeResult.KEEP, judge(over(1, 1), 245, over(2, s)))
        }
    }
}
