package com.yumikata.app.filter

import org.junit.Assert.assertEquals
import org.junit.Test

class TextFilterTest {

    private val glossary = "Ryza=Ryza\nHP=PS\nAttacker=Atacante\nDefender=Defensor\nSupporter=Apoyo\n# comment\nLv=Lv"

    private fun action(text: String, src: String = "en") =
        TextFilter.filter(text, src, glossary, enabled = true).action

    @Test fun numbersAndPercentagesAreKept() {
        assertEquals(TextFilter.Action.KEEP, action("120"))
        assertEquals(TextFilter.Action.KEEP, action("12.5%"))
        assertEquals(TextFilter.Action.KEEP, action("120/120"))
    }

    @Test fun timeAndDateAreKept() {
        assertEquals(TextFilter.Action.KEEP, action("AM 6:00"))
        assertEquals(TextFilter.Action.KEEP, action("6:00 PM"))
        assertEquals(TextFilter.Action.KEEP, action("06:00"))
        assertEquals(TextFilter.Action.KEEP, action("2026-12-21"))
    }

    @Test fun fpsIsKept() {
        assertEquals(TextFilter.Action.KEEP, action("60 FPS"))
        assertEquals(TextFilter.Action.KEEP, action("59.94 FPS"))
    }

    @Test fun levelLabelIsKept() {
        assertEquals(TextFilter.Action.KEEP, action("Level 13"))
        assertEquals(TextFilter.Action.KEEP, action("Lv. 13"))
    }

    @Test fun hpLabelBecomesPsNeverCv() {
        val d = TextFilter.filter("HP 120/120", "en", glossary, enabled = true)
        assertEquals(TextFilter.Action.REPLACE, d.action)
        assertEquals("PS 120/120", d.text)
    }

    @Test fun protectedNameIsKeptWithoutBox() {
        val d = TextFilter.filter("Ryza", "en", glossary, enabled = true)
        assertEquals(TextFilter.Action.KEEP, d.action)
        assertEquals("glossary_name", d.reason)
    }

    @Test fun lineWithProtectedNameAndPunctuationIsKept() {
        assertEquals(TextFilter.Action.KEEP, action("Ryza: !!"))
    }

    @Test fun alreadySpanishIsKept() {
        val d = TextFilter.filter("¿Puedes ir a una aventura hoy?", "en", glossary, enabled = true)
        assertEquals(TextFilter.Action.KEEP, d.action)
        assertEquals("already_spanish", d.reason)
    }

    @Test fun englishDialogueIsTranslated() {
        assertEquals(TextFilter.Action.TRANSLATE, action("Good morning, hero."))
        assertEquals(TextFilter.Action.TRANSLATE, action("Attacker"))
        assertEquals(TextFilter.Action.TRANSLATE, action("Party status"))
    }

    @Test fun mixedLineIsTranslated() {
        assertEquals(TextFilter.Action.TRANSLATE, action("HP 120/120 Attacker ready"))
    }

    @Test fun filterDisabledAlwaysTranslates() {
        val d = TextFilter.filter("120", "en", glossary, enabled = false)
        assertEquals(TextFilter.Action.TRANSLATE, d.action)
    }

    @Test fun glossaryReplacesLeftoverEnglishTerm() {
        assertEquals(
            "Atacante listo",
            TextFilter.applyGlossary("Attacker ready", "Attacker listo", glossary),
        )
        assertEquals(
            "El Defensor ataca",
            TextFilter.applyGlossary("Defender attacks", "El Defender ataca", glossary),
        )
    }

    @Test fun glossaryLeavesOutputWithTargetAlone() {
        assertEquals(
            "Atacante listo",
            TextFilter.applyGlossary("Attacker ready", "Atacante listo", glossary),
        )
    }
}
