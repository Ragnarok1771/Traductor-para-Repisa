package com.yumikata.app.filter

import android.graphics.Rect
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
        val out = OcrFilter.apply(result(group(0, "Start game", "100", "Options"), group(5, "Quit")), decide)!!

        assertEquals(listOf("Start game", "Options", "Quit"), out.groups.map { it.text })
        assertEquals(listOf(row(0), row(2), row(5)), out.groups.map { it.bounds })
        assertEquals(listOf(row(1)), out.keptBounds)
        assertEquals(listOf(0, 1, 2), out.groups.map { it.lines.single().groupIndex })
    }

    @Test fun `en un parrafo el renglon con solo una cifra sigue en la frase`() {
        val whole = result(group(0, "You will need at least", "100", "coins to enter"))
        assertSame(whole, OcrFilter.apply(whole, decide))
    }

    @Test fun `las etiquetas del glosario apiladas van cada una en su caja`() {
        val out = OcrFilter.apply(result(group(0, "HP", "Attack")), decide)!!
        assertEquals(listOf("HP", "Attack"), out.groups.map { it.text })
        assertEquals(listOf(row(0), row(1)), out.groups.map { it.bounds })
    }

    @Test fun `si todo se conserva no queda nada que traducir`() {
        assertNull(OcrFilter.apply(result(group(0, "100"), group(3, "7")), decide))
    }
}
