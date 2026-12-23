package com.yumikata.app.language

import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Traductor 0.3.0: on-device language identification over ALREADY recognized
 * OCR text (ML Kit Language ID, bundled model, works offline).
 *
 * It is deliberately conservative: numbers, acronyms, very short lines and
 * low confidence answer [Result.indeterminate] instead of changing the
 * language of the whole screen.
 */
object LanguageDetector {

    data class Result(
        val code: String?,
        val confidence: Float,
        val indeterminate: Boolean,
    )

    private val client by lazy {
        LanguageIdentification.getClient(
            LanguageIdentificationOptions.Builder()
                .setConfidenceThreshold(0.5f)
                .build()
        )
    }

    /** Cheap pre-filter: a scene with only digits/punctuation or <3 letters
     *  cannot identify a language with confidence. */
    fun isInformative(text: String): Boolean {
        val letters = text.count { it.isLetter() }
        val words = Regex("[\\p{L}]{2,}").findAll(text).count()
        return letters >= 3 && words >= 1
    }

    /** Map an ML Kit language tag to a supported source id (null if none). */
    fun toSourceLangId(tag: String): SourceLangId? =
        SourceLangId.entries.firstOrNull { it.code.equals(tag, ignoreCase = true) }
            ?: when (tag.lowercase()) {
                "zh", "zh-cn", "zh-hans" -> SourceLangId.ZH
                "zh-tw", "zh-hk", "zh-hant" -> SourceLangId.ZH_HANT
                else -> null
            }

    suspend fun detect(text: String): Result {
        val trimmed = text.trim()
        if (!isInformative(trimmed)) return Result(null, 0f, true)
        val languages = try {
            suspendCancellableCoroutine<List<com.google.mlkit.nl.languageid.IdentifiedLanguage>> { cont ->
                client.identifyPossibleLanguages(trimmed)
                    .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(emptyList()) }
            }
        } catch (e: Exception) {
            emptyList()
        }
        val best = languages.firstOrNull()
            ?: return Result(code = null, confidence = 0f, indeterminate = true)
        val reliable = best.languageTag != "und" &&
            best.confidence >= 0.55f &&
            toSourceLangId(best.languageTag) != null
        return if (reliable) {
            Result(best.languageTag, best.confidence, false)
        } else {
            Result(best.languageTag, best.confidence, true)
        }
    }

    /** Combine a per-block result with the recent context: a short block that
     *  disagrees with a confident previous context is treated as ambiguous. */
    fun resolve(block: Result, recentCode: String?): String? {
        if (block.indeterminate) return recentCode
        val code = block.code ?: return recentCode
        if (recentCode != null && recentCode != code && block.confidence < 0.75f) return recentCode
        return code
    }
}
