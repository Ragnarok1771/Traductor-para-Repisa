package com.yumikata.app.language

import java.util.Locale

/**
 * The Chinese script the user wants TARGET output (sentence translations +
 * dictionary glosses) rendered in. Deliberately orthogonal to [com.yumikata.app.Prefs.targetLang],
 * which stays the backend code `"zh"` for ALL four variants: every translation
 * and gloss producer emits Simplified, and Traditional is a render-time OpenCC
 * transform (see [com.yumikata.app.translation.ChineseScriptConverter]).
 *
 * Persisted in its own pref ([com.yumikata.app.Prefs.targetChineseVariant]) so
 * the ~dozen sites that read `targetLang` as a backend / ML Kit / pack / cache
 * code keep seeing `"zh"` and stay correct by default — only conversion and
 * display labels read this enum. The default read is the safe read.
 */
enum class ChineseScriptVariant(val code: String) {
    SIMPLIFIED("zh-Hans"),
    TRADITIONAL("zh-Hant"),
    TRADITIONAL_TW("zh-Hant-TW"),
    TRADITIONAL_HK("zh-Hant-HK"),
    ;

    companion object {
        /** The single backend / pack / cache code every variant collapses to.
         *  ML Kit, Bergamot, the `target-zh` gloss pack, the translation cache,
         *  and the same-language bypass all key on this — never on [code]. */
        const val BACKEND_CODE = "zh"

        val all: List<ChineseScriptVariant> = entries

        /** Parse a persisted [code]; unknown or null → [SIMPLIFIED]. Fail-safe:
         *  a stale or bad value shows Simplified, never crashes or mis-converts. */
        fun fromCode(code: String?): ChineseScriptVariant =
            entries.firstOrNull { it.code == code } ?: SIMPLIFIED

        /** True when [targetLang] selects Chinese — i.e. when the stored
         *  [com.yumikata.app.Prefs.targetChineseVariant] is meaningful. The only
         *  Chinese backend code is [BACKEND_CODE]. */
        fun isChineseTarget(targetLang: String): Boolean = targetLang == BACKEND_CODE

        private val TRADITIONAL_REGIONS = setOf("TW", "HK", "MO")

        /** The variant a device [locale] reads: the Hant script or a Traditional
         *  region (TW, HK, MO) picks the matching Traditional variant, anything else
         *  Simplified. The source side (`SourceLangId.fromCode`) folds the same
         *  regions onto ZH_HANT. Drives the welcome page's default target and the
         *  target picker's suggested Chinese row, so a Taiwan or Hong Kong device
         *  is not offered Simplified first. */
        fun forLocale(locale: Locale): ChineseScriptVariant {
            val region = locale.country.uppercase(Locale.ROOT)
            if (locale.script != "Hant" && region !in TRADITIONAL_REGIONS) return SIMPLIFIED
            return when (region) {
                "TW" -> TRADITIONAL_TW
                "HK", "MO" -> TRADITIONAL_HK
                else -> TRADITIONAL
            }
        }

    }
}

