package com.yumikata.app.language

import com.yumikata.app.language.AutoLanguage.Vote
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** El voto que puede cambiar el idioma del juego en mitad de una partida. */
class AutoLanguageTest {

    private fun vote(vararg lines: String, id: String? = "en") = runBlocking {
        AutoLanguage.vote(lines.toList()) { id }
    }

    @Test fun `poco texto no vota`() {
        assertNull(vote("Continue"))
        assertNull(vote("12:45", "HP 100"))
        assertNull(vote())
    }

    @Test fun `el japones manda aunque haya palabras en ingles`() {
        assertEquals(Vote(SourceLangId.JA, strong = false), vote("はじめから", "Load Game"))
        assertEquals(Vote(SourceLangId.JA, strong = true), vote("きょうはとてもいいてんきですね、でかけましょう"))
    }

    @Test fun `una frase corta vota debil y una larga fuerte`() {
        assertEquals(Vote(SourceLangId.EN, strong = false), vote("Where are you going"))
        assertEquals(
            Vote(SourceLangId.EN, strong = true),
            vote("Where are you going at this hour of the night, my old friend?"),
        )
    }

    @Test fun `sin identificar, o si dice japones sin kana, no vota`() {
        assertNull(vote("Where are you going", id = null))
        assertNull(vote("Where are you going", id = "ja"))
    }
}
