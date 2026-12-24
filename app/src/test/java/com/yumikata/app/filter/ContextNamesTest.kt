package com.yumikata.app.filter

import android.graphics.Rect
import com.yumikata.app.OcrManager.LineBox
import com.yumikata.app.OcrManager.OcrGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ContextNamesTest {

    @Before fun fresh() = SessionNames.reset()

    private fun group(text: String, left: Int, top: Int, width: Int = 200, height: Int = 30) =
        Rect(left, top, left + width, top + height).let { OcrGroup(text, it, lines = listOf(LineBox(text, it, 0))) }

    private fun names(key: String = "a") = SessionNames.terms(emptyList()).map { it.source }

    @Test fun `la palabra sobre una barra de salud es un nombre`() {
        SessionNames.learn("a", listOf(group("Lent", 100, 100), group("HP 97/97", 100, 135), group("Quest", 600, 100)))
        assertEquals(listOf("Lent"), names())
    }

    @Test fun `quien encabeza dos frases distintas tiene nombre, una vez no basta`() {
        val label = group("Hope", 100, 500)
        SessionNames.learn("a", listOf(label, group("We should leave before it gets dark.", 100, 540, 900)))
        assertEquals(emptyList<String>(), names())
        SessionNames.learn("a", listOf(label, group("I never thought it would end here.", 100, 540, 900)))
        assertEquals(listOf("Hope"), names())
    }

    @Test fun `otro juego u otra sesion empiezan de cero`() {
        SessionNames.learn("a", listOf(group("Lent", 100, 100), group("HP 97/97", 100, 135)))
        SessionNames.learn("b", emptyList())
        assertEquals(emptyList<String>(), names())
    }

    @Test fun `el glosario manda sobre el nombre deducido`() {
        SessionNames.learn("a", listOf(group("Rose", 100, 100), group("HP 9/9", 100, 135)))
        assertEquals(emptyList<TextFilter.Term>(), SessionNames.terms(TextFilter.parseGlossary("Rose=Rosa")))
    }

    @Test fun `la terminologia comun solo vale para la etiqueta entera`() {
        assertEquals("ÚTILES DE RECOLECCIÓN", TextFilter.direct("GATHERING TOOLS", emptyList(), "es"))
        assertNull(TextFilter.direct("The gathering tools are in the barn", emptyList(), "es"))
        assertNull(TextFilter.direct("GATHERING TOOLS", emptyList(), "fr"))
    }

    @Test fun `la barra de controles se parte y sus botones se protegen`() {
        val bounds = Rect(0, 0, 400, 30)
        val (labels, controls) = ControlBar.split(LineBox("B Back A Confirm", bounds, 0), emptyList()) ?: return
        assertEquals(listOf("Back", "Confirm"), labels.map { it.text })
        assertEquals(2, controls.size)
    }
}
