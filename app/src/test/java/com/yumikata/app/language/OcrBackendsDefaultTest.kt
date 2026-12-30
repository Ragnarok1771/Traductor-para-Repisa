package com.yumikata.app.language

import com.yumikata.app.ocr.registry.OcrModelManager
import com.yumikata.app.ocr.registry.selectionToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locks in the per-language default OCR backend (= first in the priority list).
 * Headline cases: Vietnamese and Turkish default to ML Kit (not the Paddle latin
 * recognizer), while still offering Paddle as a secondary option.
 */
class OcrBackendsDefaultTest {

    private fun backends(id: SourceLangId) = SourceLanguageProfiles[id].ocrBackends

    @Test fun vietnameseDefaultsToMlKitButStillOffersPaddle() {
        val vi = backends(SourceLangId.VI)
        assertEquals("ML Kit is Vietnamese's default", OcrBackend.MLKitLatin, vi.first())
        assertTrue(
            "PaddleOCR stays available as a secondary option for Vietnamese",
            vi.any { it is OcrBackend.Paddle && it.recPackKey == "paddle-rec-unified" },
        )
    }

    @Test fun turkishDefaultsToMlKitButStillOffersPaddle() {
        val tr = backends(SourceLangId.TR)
        assertEquals("ML Kit is Turkish's default", OcrBackend.MLKitLatin, tr.first())
        assertTrue(
            "PaddleOCR stays available as a secondary option for Turkish",
            tr.any { it is OcrBackend.Paddle && it.recPackKey == "paddle-rec-unified" },
        )
    }

    @Test fun otherLatinLanguagesStillDefaultToPaddle() {
        // Control: only VI/TR flipped — other Latin scripts keep Paddle first.
        assertEquals("paddle", backends(SourceLangId.FR).first().selectionToken)
        assertEquals("paddle", backends(SourceLangId.ES).first().selectionToken)
    }

    @Test fun japaneseDefaultsToPaddleAndOffersMeiki() {
        assertTrue(backends(SourceLangId.JA).any { it.selectionToken == "meiki" })
        // Solo donde se ha medido que no pierde texto frente al preciso, que sigue en la lista.
        for ((id, default) in listOf(SourceLangId.JA to "paddle-adaptive", SourceLangId.EN to "paddle-fast")) {
            assertEquals(default, backends(id).first().selectionToken)
            assertTrue(backends(id).any { it.selectionToken == "paddle" })
        }
    }

    // ── Paddle speed tiers ────────────────────────────────────────────────
    // Every Paddle recognizer is offered as accurate + fast over the SAME pack:
    // the tier is runtime configuration, not a second download. The accurate
    // tier keeps the legacy "paddle" token so pre-tier selections are unchanged.

    @Test fun paddleLanguagesOfferEveryTierOverOneSharedPack() {
        for (id in listOf(SourceLangId.FR, SourceLangId.ZH, SourceLangId.KO, SourceLangId.AR)) {
            val paddles = backends(id).filterIsInstance<OcrBackend.Paddle>()
            assertEquals("$id offers exactly four Paddle tiers", 4, paddles.size)
            assertFalse("$id: accurate tier first", paddles[0].fast)
            assertTrue("$id: fast tier second", paddles[1].fast)
            assertTrue("$id: adaptive tier third", paddles[2].adaptive)
            assertEquals("$id: el de pruebas, el último", "paddle-hybrid", paddles[3].selectionToken)
            assertEquals("$id: tiers share one pack", 1, paddles.map { it.recPackKey }.toSet().size)
        }
    }

    @Test fun tierTokensAreDistinctAndAccurateKeepsTheLegacyToken() {
        assertEquals("paddle", OcrBackend.Paddle("paddle-rec-unified").selectionToken)
        assertEquals("paddle-fast", OcrBackend.Paddle("paddle-rec-unified", fast = true).selectionToken)
        // Tokens stay unique within a language's list (the picker's identity key).
        val fr = backends(SourceLangId.FR)
        assertEquals(fr.size, fr.map { it.selectionToken }.toSet().size)
    }

    // ── Native-runtime (arm64/MNN) gate ──────────────────────────────────
    // The app ships an armeabi-v7a slice (installs on 32-bit) but :mnn is
    // arm64-only, so the MNN-backed OCR engines must be runtime-incompatible on
    // a 32-bit process — otherwise setup/Settings would offer, download, and
    // select an engine that can't load and silently drops to ML Kit.

    @Test fun mnnBackedEnginesDeclareTheNativeRequirement() {
        assertTrue(OcrBackend.Meiki("meiki-ja").requiresMnn)
        assertTrue(OcrBackend.Paddle("paddle-rec-unified").requiresMnn)
        // ML Kit + Tesseract don't touch the MNN runtime.
        assertFalse(OcrBackend.MLKitJapanese.requiresMnn)
        assertFalse(OcrBackend.MLKitLatin.requiresMnn)
        assertFalse(OcrBackend.Tesseract("ara").requiresMnn)
    }

    @Test fun on32BitOnlyMlKitEnginesAreRuntimeCompatible() {
        assertFalse(OcrModelManager.isRuntimeCompatible(OcrBackend.Meiki("meiki-ja"), mnnAvailable = false))
        assertFalse(OcrModelManager.isRuntimeCompatible(OcrBackend.Paddle("paddle-rec-unified"), mnnAvailable = false))
        assertTrue(OcrModelManager.isRuntimeCompatible(OcrBackend.MLKitJapanese, mnnAvailable = false))
        assertTrue(OcrModelManager.isRuntimeCompatible(OcrBackend.MLKitLatin, mnnAvailable = false))
    }

    @Test fun on64BitMnnBackedEnginesAreRuntimeCompatible() {
        assertTrue(OcrModelManager.isRuntimeCompatible(OcrBackend.Meiki("meiki-ja"), mnnAvailable = true))
        assertTrue(OcrModelManager.isRuntimeCompatible(OcrBackend.Paddle("paddle-rec-unified"), mnnAvailable = true))
    }
}
