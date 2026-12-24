package com.yumikata.app

import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import com.yumikata.app.testutil.LiveGame
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

/**
 * Lo que ve quien juega: cuándo aparece cada traducción y si después se mueve. Los tiempos son del reloj
 * simulado, con una lectura y un motor de duración fija: sirven para comparar versiones, no son de una consola.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi")
class LivePresentationTest(private val name: String, clean: Boolean) {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun streams() = listOf(arrayOf<Any>("pantalla entera", false), arrayOf<Any>("una aplicacion", true))
    }

    private val game = LiveGame(ApplicationProvider.getApplicationContext(), clean)

    @After fun stop() = game.close()

    private class Seen(val text: String, val at: Rect, val px: Float)

    private fun seen(): List<Seen> = (game.ui.translationOverlayForDisplay(0) as? ViewGroup)?.children.orEmpty()
        .filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE && it.isLaidOut }
        .map { Seen(it.text.toString(), Rect(it.left, it.top, it.right, it.bottom), it.textSize) }.toList()

    private inner class Watch {
        var firstMs = -1L
        var allMs = -1L
        /** Recuadros sin traducir, textos que se movieron o cambiaron de letra, y veces que uno se fue y volvió. */
        var empty = 0
        var moved = 0
        var blinks = 0
        private val last = HashMap<String, Seen>()
        private var before = emptySet<String>()

        fun run(ms: Long, expected: Int) = apply {
            for (at in 50..ms step 50) {
                game.run(50)
                val now = seen()
                if (now.any { it.text.isBlank() }) empty++
                val real = now.filter { it.text.isNotBlank() }
                for (s in real) {
                    last[s.text]?.let { if (it.at != s.at || it.px != s.px) moved++ }
                    if (s.text in last && s.text !in before) blinks++
                    last[s.text] = s
                }
                before = real.map { it.text }.toSet()
                if (firstMs < 0 && real.isNotEmpty()) firstMs = at
                if (allMs < 0 && real.size >= expected) allMs = at
            }
        }

        override fun toString() = "primero $firstMs ms · todos $allMs ms · recuadros vacíos $empty · recolocados $moved · parpadeos $blinks"
    }

    private val colors = (0 until 12).map { Color.rgb(250 - it * 7, 120 + it * 11, 40 + it * 17) }

    private fun report(what: String, watch: Watch, reads: Int) = println("MEDIDA [$name] $what: $watch · lecturas $reads · traducciones ${game.translated.size}")

    @Test fun `cada texto aparece una vez, ya en su sitio, y lo nuevo no mueve lo que estaba`() {
        val menu = listOf("Items", "Equipment", "Skills", "Settings")
        menu.forEachIndexed { i, t -> game.word(t, 100, 80 + i * 60, colors[i]) }
        game.ocrMs = 150
        game.translateMs = 400
        game.start()
        val first = Watch().run(8_000, 4)
        report("menú de 4", first, game.reads.size)
        assertEquals(menu.toSet(), game.shown())
        assertEquals("sin recuadros vacíos", 0, first.empty)
        assertEquals("nada se recoloca", 0, first.moved)
        assertEquals("nada parpadea", 0, first.blinks)

        val before = seen().associateBy { it.text }
        val reads = game.reads.size
        game.word("A new line of dialogue", 420, 430, colors[5], w = 400)
        val second = Watch().run(6_000, 5)
        report("diálogo nuevo", second, game.reads.size - reads)
        val after = seen().associateBy { it.text }
        assertEquals(5, after.size)
        for ((text, was) in before) assertEquals(text, was.at to was.px, after.getValue(text).let { it.at to it.px })
        assertEquals("sin recuadros vacíos", 0, second.empty)
        assertEquals("nada se recoloca", 0, second.moved)

        val quiet = game.reads.size
        game.run(60_000)
        println("MEDIDA [$name] un minuto con la pantalla quieta: lecturas ${game.reads.size - quiet}")
        assertTrue(game.reads.size - quiet <= 2)
    }

    @Test fun `lo que ya se tradujo vuelve al momento y sin otra traducción`() {
        val line = game.word("Welcome back, traveler", 100, 400, colors[0], w = 400)
        game.ocrMs = 150
        game.translateMs = 400
        game.start()
        game.run(5_000)
        val done = game.translated.size
        game.words -= line
        game.run(4_000)
        assertTrue(game.shown().isEmpty())
        game.words += line
        val again = Watch().run(4_000, 1)
        report("texto ya conocido", again, 0)
        assertEquals(setOf(line.text), game.shown())
        assertEquals(done, game.translated.size)
        assertEquals(0, again.empty + again.moved)
    }
}
