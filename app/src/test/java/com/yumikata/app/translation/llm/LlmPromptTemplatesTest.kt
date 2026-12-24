package com.yumikata.app.translation.llm

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Las instrucciones de fábrica, letra por letra, y una sustitución que nunca reinterpreta el texto del juego. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class LlmPromptTemplatesTest {

    @After
    fun tearDown() {
        LlmPromptTemplates.resetOverrides()
    }

    // ── Default fidelity ────────────────────────────────────────────────

    @Test
    fun `default system prompt matches pre-refactor text for ja-en`() {
        val expected = "You are a professional Japanese (ja) to English (en) translator. " +
            "Your goal is to accurately convey the meaning and nuances of the original Japanese text " +
            "while adhering to English grammar, vocabulary, and cultural sensitivities.\n\n" +
            "Produce only the English translation, without any additional explanations or commentary."
        assertEquals(expected, LlmPromptTemplates.systemPrompt("ja", "en"))
    }

    @Test
    fun `default translation prompt matches pre-refactor text`() {
        assertEquals(
            "Please translate the following Japanese text into English:\n\nこんにちは",
            LlmPromptTemplates.translationUserMessage("こんにちは", "ja", "en"),
        )
    }

    // ── {context} seam ──────────────────────────────────────────────────

    // ── The on-screen half of {context} ─────────────────────────────────
    //
    // A test-only Translation prompt throughout: what is pinned is where the
    // screen text stands and what it is made of, never how a prompt reads.

    @Test
    fun `language codes are lowercased before lookup`() {
        val prompt = LlmPromptTemplates.systemPrompt("JA", "EN")
        assertTrue(prompt.contains("Japanese (ja)"))
        assertTrue(prompt.contains("English (en)"))
    }

    // ── Substitution semantics ──────────────────────────────────────────

    @Test
    fun `injected text with backslashes and dollar signs survives literally`() {
        val text = "costs \$100 \\ path C:\\tmp \$1"
        val out = LlmPromptTemplates.translationUserMessage(text, "ja", "en")
        assertTrue(out.endsWith(":\n\n$text"))
    }

    @Test
    fun `tokens inside injected values are not re-scanned`() {
        val out = LlmPromptTemplates.translationUserMessage("literal {target} here", "ja", "en")
        assertTrue(out.contains("literal {target} here"))
    }

    @Test
    fun `unknown braces pass through untouched`() {
        LlmPromptTemplates.overrideProvider = { kind ->
            if (kind == PromptKind.TRANSLATION) "{foo} {text} {bar}" else null
        }
        assertEquals(
            "{foo} hello {bar}",
            LlmPromptTemplates.translationUserMessage("hello", "ja", "en"),
        )
    }

    @Test
    fun `tokens foreign to a prompt stay literal`() {
        LlmPromptTemplates.overrideProvider = { kind ->
            if (kind == PromptKind.SYSTEM) "Translate {text} from {source}." else null
        }
        // {text} is not filled on the SYSTEM prompt — sent as-is.
        assertEquals(
            "Translate {text} from Japanese.",
            LlmPromptTemplates.systemPrompt("ja", "en"),
        )
    }

    @Test
    fun `question token in a translation template passes through unchanged`() {
        // No translation builder gives {question} a value, so an edited
        // translation template that contains it sends it as written.
        LlmPromptTemplates.overrideProvider = { kind ->
            if (kind == PromptKind.TRANSLATION) "{question} Translate {text} into {target}." else null
        }
        assertEquals(
            "{question} Translate 猫 into English.",
            LlmPromptTemplates.translationUserMessage("猫", "ja", "en"),
        )
    }

    // ── Override resolution ─────────────────────────────────────────────

    @Test
    fun `override replaces only its own kind`() {
        LlmPromptTemplates.overrideProvider = { kind ->
            if (kind == PromptKind.SYSTEM) "Be terse. {source}→{target}." else null
        }
        assertEquals("Be terse. Japanese→English.", LlmPromptTemplates.systemPrompt("ja", "en"))
        assertEquals(
            PromptKind.TRANSLATION.default,
            LlmPromptTemplates.effectiveTemplate(PromptKind.TRANSLATION),
        )
    }

    @Test
    fun `an edit is saved trimmed, the default is not, and losing the text is refused`() {
        val prefs = com.yumikata.app.Prefs(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        assertTrue(PromptKind.TRANSLATION.write(prefs, "  Just {text}  "))
        assertEquals("Just {text}", PromptKind.TRANSLATION.read(prefs))
        assertFalse(PromptKind.TRANSLATION.write(prefs, "no text"))
        assertEquals("Just {text}", PromptKind.TRANSLATION.read(prefs))
        assertTrue(PromptKind.TRANSLATION.write(prefs, PromptKind.TRANSLATION.default))
        assertNull(PromptKind.TRANSLATION.read(prefs))
    }
}
