package com.yumikata.app.language

import com.google.mlkit.nl.translate.TranslateLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [SourceLangId.fromCode] and the JA entry in
 * [SourceLanguageProfiles]. Pure JUnit — no Android classes touched, no
 * Robolectric needed.
 */
class LanguageTest {

    @Test fun `fromCode accepts lowercase primary`() {
        assertEquals(SourceLangId.JA, SourceLangId.fromCode("ja"))
    }

    @Test fun `fromCode accepts uppercase`() {
        assertEquals(SourceLangId.JA, SourceLangId.fromCode("JA"))
    }

    @Test fun `fromCode strips region suffix`() {
        assertEquals(SourceLangId.JA, SourceLangId.fromCode("ja-JP"))
    }

    @Test fun `fromCode resolves EN added in Phase 3`() {
        assertEquals(SourceLangId.EN, SourceLangId.fromCode("en"))
        assertEquals(SourceLangId.EN, SourceLangId.fromCode("EN"))
        assertEquals(SourceLangId.EN, SourceLangId.fromCode("en-US"))
    }

    @Test fun `fromCode resolves ZH added in Phase 4`() {
        assertEquals(SourceLangId.ZH, SourceLangId.fromCode("zh"))
        assertEquals(SourceLangId.ZH, SourceLangId.fromCode("ZH"))
    }

    @Test fun `fromCode rejects unknown code`() {
        // "xx" is ISO 639-2 private-use; guaranteed never valid.
        assertNull(SourceLangId.fromCode("xx"))
    }

    @Test fun `fromCode resolves Arabic`() {
        assertEquals(SourceLangId.AR, SourceLangId.fromCode("ar"))
    }

    @Test fun `fromCode handles null and blank`() {
        assertNull(SourceLangId.fromCode(null))
        assertNull(SourceLangId.fromCode(""))
        assertNull(SourceLangId.fromCode("   "))
    }

    @Test fun `fromCode resolves Thai`() {
        assertEquals(SourceLangId.TH, SourceLangId.fromCode("th"))
        assertEquals(SourceLangId.TH, SourceLangId.fromCode("TH"))
        assertEquals(SourceLangId.TH, SourceLangId.fromCode("th-TH"))
    }

    @Test fun `fromCode resolves Hindi`() {
        assertEquals(SourceLangId.HI, SourceLangId.fromCode("hi"))
        assertEquals(SourceLangId.HI, SourceLangId.fromCode("HI"))
        assertEquals(SourceLangId.HI, SourceLangId.fromCode("hi-IN"))
    }

    @Test fun `fromCode resolves Polish`() {
        assertEquals(SourceLangId.PL, SourceLangId.fromCode("pl"))
        assertEquals(SourceLangId.PL, SourceLangId.fromCode("PL"))
        assertEquals(SourceLangId.PL, SourceLangId.fromCode("pl-PL"))
    }

    @Test fun `PL defaults to the ML Kit recognizer like VI and TR`() {
        assertEquals(
            OcrBackend.MLKitLatin,
            SourceLanguageProfiles[SourceLangId.PL].ocrBackends.first(),
        )
    }

    @Test fun `every SourceLangId resolves to a profile`() {
        // SourceLanguageProfiles.all is a map, not an exhaustive when — a missing
        // profile fails SILENTLY via the code lookup (scriptFor, the OCR
        // pipeline's path), so guard every enum value here.
        val missing = SourceLangId.entries.filter { SourceLanguageProfiles.scriptFor(it.code) == null }
        assertTrue("SourceLangIds with no profile: $missing", missing.isEmpty())
    }

    @Test fun `fromCode resolves zh-Hant to ZH_HANT`() {
        assertEquals(SourceLangId.ZH_HANT, SourceLangId.fromCode("zh-Hant"))
        assertEquals(SourceLangId.ZH_HANT, SourceLangId.fromCode("zh-hant"))
        assertEquals(SourceLangId.ZH, SourceLangId.fromCode("zh"))
    }

    @Test fun `fromCode maps traditional region codes to ZH_HANT`() {
        assertEquals(SourceLangId.ZH_HANT, SourceLangId.fromCode("zh-TW"))
        assertEquals(SourceLangId.ZH_HANT, SourceLangId.fromCode("zh-HK"))
        assertEquals(SourceLangId.ZH_HANT, SourceLangId.fromCode("zh-MO"))
        assertEquals(SourceLangId.ZH_HANT, SourceLangId.fromCode("zh-Hant-TW"))
    }
}
