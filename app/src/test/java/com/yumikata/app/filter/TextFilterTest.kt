package com.yumikata.app.filter

import com.yumikata.app.filter.TextFilter.Action.KEEP
import com.yumikata.app.filter.TextFilter.Action.REPLACE
import com.yumikata.app.filter.TextFilter.Action.TRANSLATE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Casos observados en Atelier Ryza y los que se rompían al arreglarlos. */
class TextFilterTest {

    /** El glosario se prepara una vez, y cualquier cambio en su texto vale en la lectura siguiente. */
    @Test fun `el glosario se guarda preparado hasta que cambia`() {
        val first = TextFilter.parseGlossary("Potion=Brebaje\nRyza")
        org.junit.Assert.assertSame(first, TextFilter.parseGlossary("Potion=Brebaje\n" + "Ryza"))
        val edited = TextFilter.parseGlossary("Potion=Pócima\nRyza")
        assertEquals("Pócima", TextFilter.direct("Potion", edited, "es"))
        assertEquals("Brebaje", TextFilter.direct("Potion", TextFilter.parseGlossary("Potion=Brebaje\nRyza"), "es"))
    }

    /** Medida de comparación en esta máquina, no de una consola. */
    @Test fun `cuanto cuesta filtrar con glosarios grandes`() {
        val screen = List(24) { "Weathered Iron Sword number $it is here" }
        for (size in listOf(31, 300, 2_000)) {
            val raw = (0 until size).joinToString("\n") { "Termino$it=Palabra$it" }
            fun ms(again: Boolean): Double {
                val began = System.nanoTime()
                repeat(5) { n -> TextFilter.parseGlossary(if (again) "$raw\n#$n" else raw).let { g -> screen.forEach { TextFilter.decide(it, g, TextFilter.Rules()) } } }
                return (System.nanoTime() - began) / 5e6
            }
            ms(false); ms(true)
            println("GLOSARIO de $size: preparándolo cada vez ${"%.2f".format(ms(true))} ms, guardado ${"%.2f".format(ms(false))} ms")
        }
    }
    private val glossary = TextFilter.parseGlossary(
        "# equipo\nRyza\nHP=PS|CV|PV\nAttacker=Atacante\nDefender=Defensor\n攻撃力=Ataque",
    )

    private fun decide(text: String, rules: TextFilter.Rules = TextFilter.Rules()) =
        TextFilter.decide(text, glossary, rules)

    @Test fun `deja intactos cifras, horas, fechas y datos del emulador`() {
        listOf(
            "Level 13", "Lv.13", "LV 7", "レベル13", "Rank S", "100%", "x3", "120/120", "1,250", "MP 40/40",
            "AM 6", "6:30 PM", "PM", "12:34:56", "2024/05/12 13:45", "May 12, 2024", "2024年5月12日",
            "60.0 FPS", "FPS: 60", "GPU 45% CPU 12%", "Speed: 100%", "16.6 ms", "...", "▼",
        ).forEach { assertEquals(it, KEEP, decide(it).action) }
    }

    @Test fun `sigue traduciendo frases que contienen esas palabras`() {
        listOf(
            "I am 6 years old", "I am", "I am ready.", "Level up!", "You may go now", "Rank", "March forward!",
            "Defeat 3 monsters", "Speed", "It's 6 PM already, let's go home", "New Game", "No",
        ).forEach { assertEquals(it, TRANSLATE, decide(it).action) }
    }

    @Test fun `resuelve el glosario sin motor y conserva las cifras`() {
        assertEquals(TextFilter.Decision(REPLACE, "PS 120/120"), decide("HP 120/120"))
        assertEquals(TextFilter.Decision(REPLACE, "Atacante"), decide("Attacker"))
        assertEquals(TextFilter.Decision(REPLACE, "Ryza PS 80"), decide("Ryza HP 80"))
        assertEquals(TextFilter.Decision(REPLACE, "Ataque 35"), decide("攻撃力35"))
        assertEquals(KEEP, decide("Ryza").action)
        assertEquals(KEEP, decide("Ryza Lv 13").action)
    }

    @Test fun `reconoce el texto que ya está en español`() {
        assertEquals(KEEP, decide("¿Quieres guardar la partida?").action)
        assertEquals(KEEP, decide("Capturando la pantalla del juego").action)
        assertFalse(TextFilter.isProbablySpanish("Ryza"))
        assertFalse(TextFilter.isProbablySpanish("No more items"))
        assertFalse(TextFilter.isProbablySpanish("Go to El Dorado"))
    }

    @Test fun `cada familia se puede desactivar`() {
        assertEquals(TRANSLATE, decide("Level 13", TextFilter.Rules(numbers = false)).action)
        assertEquals(KEEP, decide("AM 6", TextFilter.Rules(numbers = false)).action)
        assertEquals(TRANSLATE, decide("AM 6", TextFilter.Rules(times = false)).action)
        assertEquals(TRANSLATE, decide("¿Quieres guardar la partida?", TextFilter.Rules(spanish = false)).action)
    }

    @Test fun `corrige lo que el motor deforma`() {
        fun fix(source: String, out: String) = TextFilter.applyGlossary(source, out, glossary)
        assertEquals("Restaura 50 PS", fix("Restores 50 HP", "Restaura 50 CV"))
        assertEquals("Ryza, vamos", fix("Ryza, let's go", "Riza, vamos"))
        assertEquals("Hola", fix("Hello", "Hola"))
        assertEquals("El CV del héroe", fix("The hero's resume", "El CV del héroe"))
        // No confunde otro personaje de nombre parecido presente en el original.
        assertEquals("Ryzo habla", fix("Ryza meets Ryzo", "Ryzo habla"))
    }

    @Test fun `no toca palabras que solo contienen el término`() {
        assertEquals(TRANSLATE, decide("Attackers").action)
        assertTrue(TextFilter.parseGlossary("=x\n\n#a\nA=").single().isName)
    }

    @Test fun `el glosario de fábrica resuelve los menús de guardado`() {
        val menus = TextFilter.parseGlossary(com.yumikata.app.Prefs.DEFAULT_GLOSSARY)
        assertEquals("¿Quieres guardar?", TextFilter.applyGlossary("セーブしますか？", "¿Quieres ahorrar?", menus))
        assertEquals("Guardar", TextFilter.applyGlossary("セーブ", "Ahorrar", menus))
        assertEquals("Restaura 5 PS", TextFilter.applyGlossary("HP +5", "Restaura 5 cv", menus))
        assertEquals(TextFilter.Decision(REPLACE, "Guardar"), TextFilter.decide("セーブ", menus, TextFilter.Rules()))
        // «Salvar» también es salvar a alguien: en inglés no se toca.
        assertEquals("Debo salvar el mundo", TextFilter.applyGlossary("I must save the world", "Debo salvar el mundo", menus))
    }

    @Test fun `la etiqueta de nivel leida sin su cifra se conserva`() {
        for (label in listOf("LV", "Lvl", "EXP")) {
            assertEquals(TextFilter.Action.KEEP, TextFilter.decide(label, emptyList(), TextFilter.Rules()).action)
        }
        assertEquals(TextFilter.Action.TRANSLATE, TextFilter.decide("No", emptyList(), TextFilter.Rules()).action)
    }

    @Test fun `un nombre que el motor tradujo como palabra vuelve a su sitio`() {
        val names = TextFilter.parseGlossary("Lent")
        assertEquals(listOf("Lent"), TextFilter.lostNames("Lent, hurry up!", "¡Cuaresma, date prisa!", names))
        assertEquals(emptyList<String>(), TextFilter.lostNames("Silent night", "Noche silenciosa", names))
        val known = names.map { it.copy(aliases = listOf("Cuaresma")) }
        assertEquals("¡Lent, date prisa!", TextFilter.applyGlossary("Lent, hurry up!", "¡Cuaresma, date prisa!", known))
    }
}
