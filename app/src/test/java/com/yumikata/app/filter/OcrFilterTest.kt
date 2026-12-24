package com.yumikata.app.filter

import android.graphics.Rect
import com.yumikata.app.OcrManager.ElementBox
import com.yumikata.app.OcrManager.LineBox
import com.yumikata.app.OcrManager.OcrGroup
import com.yumikata.app.OcrManager.OcrResult
import com.yumikata.app.filter.TextFilter.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Lo que se conserva desaparece del resultado, y lo demás sigue en su sitio. */
@RunWith(RobolectricTestRunner::class)
class OcrFilterTest {

    private fun row(i: Int) = Rect(10, i * 40, 300, i * 40 + 30)

    /** Un grupo con un renglón por texto, desde la fila [first]. */
    private fun group(first: Int, vararg texts: String) = OcrGroup(
        text = texts.joinToString(" "),
        bounds = Rect(row(first)).apply { union(row(first + texts.size - 1)) },
        lines = texts.mapIndexed { i, t -> LineBox(t, row(first + i), 0) },
    )

    private fun result(vararg groups: OcrGroup) =
        OcrResult(groups.joinToString(" ") { it.text }, emptyList(), groups.toList())

    private val decide = { text: String ->
        when {
            text.all { it.isDigit() } -> Action.KEEP
            text == "HP" -> Action.REPLACE
            else -> Action.TRANSLATE
        }
    }

    @Test fun `una cifra suelta se conserva y cada caja queda sobre su texto`() {
        val out = OcrFilter.apply(result(group(0, "Start game", "100", "Options"), group(5, "Quit")), decide = decide)!!

        assertEquals(listOf("Start game", "Options", "Quit"), out.groups.map { it.text })
        assertEquals(listOf(row(0), row(2), row(5)), out.groups.map { it.bounds })
        assertEquals(listOf(row(1)), out.keptBounds)
        assertEquals(listOf(0, 1, 2), out.groups.map { it.lines.single().groupIndex })
    }

    @Test fun `en un parrafo el renglon con solo una cifra sigue en la frase`() {
        val whole = result(group(0, "You will need at least", "100", "coins to enter"))
        assertSame(whole, OcrFilter.apply(whole, decide = decide))
    }

    @Test fun `las etiquetas del glosario apiladas van cada una en su caja`() {
        val out = OcrFilter.apply(result(group(0, "HP", "Attack")), decide = decide)!!
        assertEquals(listOf("HP", "Attack"), out.groups.map { it.text })
        assertEquals(listOf(row(0), row(1)), out.groups.map { it.bounds })
    }

    @Test fun `si todo se conserva no queda nada que traducir`() {
        assertNull(OcrFilter.apply(result(group(0, "100"), group(3, "7")), decide = decide))
    }

    /** Un renglón con las palabras dadas, cada una con su caja, como las da ML Kit. */
    private fun words(vararg parts: Pair<String, Rect>): OcrResult {
        val text = parts.joinToString(" ") { it.first }
        val bounds = Rect(parts[0].second).apply { parts.forEach { union(it.second) } }
        val line = LineBox(text, bounds, 0, elements = parts.map { ElementBox(it.first, it.second) })
        return result(OcrGroup(text, bounds, lines = listOf(line)))
    }

    private fun filtered(raw: OcrResult, glossary: String): OcrResult? {
        val terms = TextFilter.parseGlossary(glossary)
        return OcrFilter.apply(raw, { text -> terms.any { it.isName && it.source.equals(text, true) } }) {
            TextFilter.decide(it, terms, TextFilter.Rules()).action
        }
    }

    @Test fun `las espadas leidas como X no entran en el nombre`() {
        val swords = Rect(10, 10, 40, 40)
        val name = Rect(50, 10, 130, 40)
        // Nombre protegido: el renglón entero se deja como está.
        assertNull(filtered(words("X" to swords, "Ryza" to name), "Ryza"))
        // Sin proteger, pero con el dibujo separado del texto.
        val far = filtered(words("X" to Rect(10, 10, 40, 40), "Klaudia" to Rect(80, 10, 200, 40)), "")!!
        assertEquals("Klaudia", far.groups.single().text)
        assertEquals(Rect(80, 10, 200, 40), far.groups.single().bounds)
    }

    @Test fun `el icono de una etiqueta conocida queda fuera de su caja`() {
        for (label in listOf("Attacker", "Defender", "Supporter")) {
            val out = filtered(words("T" to Rect(10, 10, 40, 40), label to Rect(50, 10, 200, 40)), "$label=Rol")!!
            assertEquals(label, out.groups.single().text)
            assertEquals(Rect(50, 10, 200, 40), out.groups.single().bounds)
            assertEquals(listOf(Rect(10, 10, 50, 40)), out.keptBounds)
        }
    }

    @Test fun `una letra que es palabra se queda en la frase`() {
        val raw = words("A" to Rect(10, 10, 30, 40), "sword" to Rect(38, 10, 120, 40))
        assertSame(raw, filtered(raw, "Ryza"))
        val button = words("Press" to Rect(10, 10, 90, 40), "X" to Rect(98, 10, 118, 40), "now" to Rect(126, 10, 180, 40))
        assertSame(button, filtered(button, "Ryza"))
    }
}
