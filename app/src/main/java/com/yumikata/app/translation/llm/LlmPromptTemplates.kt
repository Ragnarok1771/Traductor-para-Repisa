package com.yumikata.app.translation.llm

import androidx.annotation.VisibleForTesting
import com.yumikata.app.Prefs
import java.util.Locale

/** Las dos instrucciones que se pueden editar para los modelos avanzados. */
enum class PromptKind(
    val default: String,
    private val readPref: (Prefs) -> String?,
    private val writePref: (Prefs, String?) -> Unit,
) {
    SYSTEM(LlmPromptTemplates.DEFAULT_SYSTEM, { it.llmSystemPrompt }, { p, v -> p.llmSystemPrompt = v }),
    TRANSLATION(LlmPromptTemplates.DEFAULT_TRANSLATION, { it.llmTranslationPrompt }, { p, v -> p.llmTranslationPrompt = v });

    fun read(prefs: Prefs): String? = readPref(prefs)

    /** Vacío o igual al de fábrica vuelve al de fábrica. Falso, sin guardar, si se
     *  perdería el texto que hay que traducir. */
    fun write(prefs: Prefs, value: String): Boolean {
        val text = value.trim()
        if (text.isEmpty() || text == default) writePref(prefs, null)
        else if (this == TRANSLATION && LlmPromptTemplates.TOKEN_TEXT !in text) return false
        else writePref(prefs, text)
        return true
    }
}

/**
 * Texto de las instrucciones de Qwen y Gemma: los valores de fábrica y la
 * sustitución de `{palabras}`. Las plantillas de cada modelo solo añaden su
 * envoltorio. HY-MT2 no pasa por aquí: su ficha fija el formato exacto.
 * Van en inglés a propósito: los modelos se afinaron en ese idioma.
 */
object LlmPromptTemplates {

    const val TOKEN_SOURCE = "{source}"
    const val TOKEN_TARGET = "{target}"
    const val TOKEN_SOURCE_CODE = "{source_code}"
    const val TOKEN_TARGET_CODE = "{target_code}"
    const val TOKEN_TEXT = "{text}"

    const val DEFAULT_SYSTEM =
        "You are a professional {source} ({source_code}) to {target} ({target_code}) translator. " +
            "Your goal is to accurately convey the meaning and nuances of the original {source} text " +
            "while adhering to {target} grammar, vocabulary, and cultural sensitivities.\n\n" +
            "Produce only the {target} translation, without any additional explanations or commentary."

    const val DEFAULT_TRANSLATION = "Please translate the following {source} text into {target}:\n\n{text}"

    private val TOKEN_REGEX = Regex(
        listOf(TOKEN_SOURCE_CODE, TOKEN_TARGET_CODE, TOKEN_SOURCE, TOKEN_TARGET, TOKEN_TEXT)
            .joinToString("|") { Regex.escape(it) },
    )

    /** Lo editado por la persona; lo instala la aplicación al arrancar. */
    @Volatile
    var overrideProvider: (PromptKind) -> String? = { null }

    @VisibleForTesting
    fun resetOverrides() {
        overrideProvider = { null }
    }

    fun effectiveTemplate(kind: PromptKind): String = overrideProvider(kind) ?: kind.default

    fun systemPrompt(source: String, target: String): String =
        substitute(effectiveTemplate(PromptKind.SYSTEM), languageValues(source, target))

    fun translationUserMessage(text: String, source: String, target: String): String =
        substitute(effectiveTemplate(PromptKind.TRANSLATION), languageValues(source, target) + (TOKEN_TEXT to text))

    private fun languageValues(source: String, target: String): Map<String, String> {
        val src = source.lowercase(Locale.ROOT)
        val tgt = target.lowercase(Locale.ROOT)
        return mapOf(
            TOKEN_SOURCE to languageDisplayName(src),
            TOKEN_TARGET to languageDisplayName(tgt),
            TOKEN_SOURCE_CODE to src,
            TOKEN_TARGET_CODE to tgt,
        )
    }

    /** En una pasada y con función: el texto del juego puede llevar `$` o hasta
     *  una de estas palabras, y ninguna de las dos cosas debe interpretarse. */
    private fun substitute(template: String, values: Map<String, String>): String =
        TOKEN_REGEX.replace(template) { match -> values[match.value] ?: match.value }
}
