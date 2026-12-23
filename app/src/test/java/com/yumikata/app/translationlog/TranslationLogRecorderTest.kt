package com.yumikata.app.translationlog

import android.content.Context
import android.graphics.Rect
import com.yumikata.app.language.SourceLangId
import androidx.test.core.app.ApplicationProvider
import com.yumikata.app.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Pins the recorder's decision→sink mapping and the two-feature
 * independence contract: Append inserts (history) / pushes (ring);
 * Replace updates the SAME row (awaiting the async insert's id) and
 * replaces in the ring; Suppress touches nothing; both-prefs-off is a
 * no-op; a language switch recreates the gate and clears the ring.
 * Uses a fake sink + Unconfined scope so async paths run synchronously.
 */
@RunWith(RobolectricTestRunner::class)
class TranslationLogRecorderTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val box = Rect(100, 800, 1800, 1000)

    private class FakeSink : TranslationLogRecorder.HistorySink {
        data class Row(
            var sourceText: String,
            var translation: String?,
            val provenance: String,
            val sessionId: String,
            var normKey: String,
            val sourceLang: String,
            val sourceLangId: SourceLangId,
            val targetLang: String,
            var backend: String? = null,
        )

        val rows = LinkedHashMap<Long, Row>()
        private var nextId = 1L

        override suspend fun insert(
            atMs: Long, sourceText: String, translation: String?, sourceLang: String,
            sourceLangId: SourceLangId, targetLang: String, provenance: String, sessionId: String,
            normKey: String, rect: Rect?, backendDisplayName: String?,
        ): Long {
            val id = nextId++
            rows[id] = Row(
                sourceText, translation, provenance, sessionId, normKey,
                sourceLang, sourceLangId, targetLang, backendDisplayName,
            )
            return id
        }

        override suspend fun update(rowId: Long, sourceText: String, translation: String?, normKey: String) {
            val row = rows.getValue(rowId)
            row.sourceText = sourceText
            row.translation = translation
            row.normKey = normKey
        }

        override suspend fun attachByKey(
            normKey: String, translation: String,
            sourceLang: String, sourceLangId: SourceLangId, targetLang: String, backendDisplayName: String?,
        ): Int {
            // Mirrors the store's match: pair code, exact language, target.
            val target = rows.entries.lastOrNull {
                it.value.normKey == normKey && it.value.translation.isNullOrEmpty() &&
                    it.value.sourceLang == sourceLang && it.value.sourceLangId == sourceLangId &&
                    it.value.targetLang == targetLang
            } ?: return 0
            target.value.translation = translation
            return 1
        }

        override suspend fun attachById(rowId: Long, translation: String, backendDisplayName: String?) {
            rows.getValue(rowId).apply {
                this.translation = translation
                if (backendDisplayName != null) backend = backendDisplayName
            }
        }

        override suspend fun attachCaptureTranslation(
            sessionId: String, normKey: String, translation: String,
            sourceLang: String, targetLang: String, backendDisplayName: String?,
        ): TranslationHistoryStore.CaptureAttachOutcome {
            // Mirror of the store's session-scoped, ATTACH-ONLY decision.
            val match = rows.entries.lastOrNull {
                it.value.sessionId == sessionId && it.value.normKey == normKey &&
                    it.value.sourceLang == sourceLang && it.value.targetLang == targetLang
            } ?: return TranslationHistoryStore.CaptureAttachOutcome.NONE
            return if (match.value.translation.isNullOrEmpty()) {
                match.value.translation = translation
                if (backendDisplayName != null) match.value.backend = backendDisplayName
                TranslationHistoryStore.CaptureAttachOutcome.ATTACHED
            } else {
                TranslationHistoryStore.CaptureAttachOutcome.ALREADY
            }
        }
    }

    private lateinit var sink: FakeSink
    private lateinit var recorder: TranslationLogRecorder

    @Before
    fun setUp() {
        Prefs(ctx).translationHistoryEnabled = true
        Prefs(ctx).llmContextEnabled = true
        // The active pair: the context ring admits a late translation only
        // while its pair is still this one.
        Prefs(ctx).sourceLang = "ja"
        Prefs(ctx).setTarget("en")
        sink = FakeSink()
        recorder = TranslationLogRecorder(
            ctx, sink, CoroutineScope(Dispatchers.Unconfined),
        )
    }

    @Test
    fun appendInsertsRowAndPushesContextPair() {
        recorder.onShown("こんにちは、世界のみなさん。", "Hello, everyone.", box, SourceLangId.JA, "en")
        assertEquals(1, sink.rows.size)
        val row = sink.rows.getValue(1L)
        assertEquals("こんにちは、世界のみなさん。", row.sourceText)
        assertEquals(TranslationHistoryStore.PROVENANCE_AUTO, row.provenance)
        val block = recorder.contextBlockFor("ja", "en")
        assertTrue(block.contains("こんにちは、世界のみなさん。 → Hello, everyone."))
        assertTrue(block.endsWith("\n\n"))
    }

    @Test
    fun aRecentLineTheCallsScreenTextHoldsIsLeftOutOfTheBlock() {
        recorder.onShown("こんにちは、世界のみなさん。", "Hello, everyone.", box, SourceLangId.JA, "en")
        assertTrue(recorder.contextBlockFor("ja", "en").isNotEmpty())
        // The line as one group of a screen, among others. Compared as the
        // lines' own keys are, so the line break and the spacing around it
        // do not hide it.
        assertEquals(
            "",
            recorder.contextBlockFor("ja", "en", screenText = "アリス\nこんにちは、世界のみなさん。 それから？"),
        )
        // Another screen's text holds nothing of it.
        assertTrue(recorder.contextBlockFor("ja", "en", screenText = "別の画面の文章です。").isNotEmpty())
    }

    @Test
    fun theSourceLinesFollowTheSameSwitchAndTheSameScreenSkipAsTheBlock() {
        recorder.onShown("こんにちは、世界のみなさん。", "Hello, everyone.", box, SourceLangId.JA, "en")
        assertEquals(listOf("こんにちは、世界のみなさん。"), recorder.recentSourceLinesFor("ja", "en"))
        // On the call's screen: left out, as the block leaves it out.
        assertEquals(
            emptyList<String>(),
            recorder.recentSourceLinesFor("ja", "en", screenText = "アリス\nこんにちは、世界のみなさん。 それから？"),
        )
        // The switch off: none, with the line still in the ring.
        Prefs(ctx).llmContextEnabled = false
        assertEquals(emptyList<String>(), recorder.recentSourceLinesFor("ja", "en"))
        assertEquals("", recorder.contextBlockFor("ja", "en"))
        Prefs(ctx).llmContextEnabled = true
        assertEquals(listOf("こんにちは、世界のみなさん。"), recorder.recentSourceLinesFor("ja", "en"))
    }

    @Test
    fun replaceUpdatesTheSameRowAndTheRing() {
        recorder.onShown("こんにちは、世界", "Hello, world", box, SourceLangId.JA, "en")
        recorder.onShown("こんにちは、世界のみなさん。", "Hello, everyone in the world.", box, SourceLangId.JA, "en")
        // Typewriter growth: still ONE row, holding the fullest read.
        assertEquals(1, sink.rows.size)
        assertEquals("こんにちは、世界のみなさん。", sink.rows.getValue(1L).sourceText)
        val block = recorder.contextBlockFor("ja", "en")
        assertTrue(block.contains("Hello, everyone in the world."))
        assertTrue(!block.contains("Hello, world\n"))
    }

    @Test
    fun suppressedCommitsTouchNothing() {
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en")
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en") // dup
        recorder.onShown("12:41", "12:41", box, SourceLangId.JA, "en") // noise
        assertEquals(1, sink.rows.size)
    }

    @Test
    fun bothPrefsOffIsANoOp() {
        Prefs(ctx).translationHistoryEnabled = false
        Prefs(ctx).llmContextEnabled = false
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en")
        assertEquals(0, sink.rows.size)
        assertEquals("", recorder.contextBlockFor("ja", "en"))
    }

    @Test
    fun historyOffContextOnStillFeedsTheRing() {
        Prefs(ctx).translationHistoryEnabled = false
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en")
        assertEquals(0, sink.rows.size)
        assertTrue(recorder.contextBlockFor("ja", "en").isNotEmpty())
    }

    @Test
    fun targetSwitchStartsFreshState_reReadLineRecordsUnderNewPair() {
        // Codex regression: target-blind session state let a re-read line
        // die as an old-target duplicate and let a typewriter supersession
        // update the old-pair row with a new-pair translation.
        recorder.onShown("こんにちは、世界", "Hello, world", box, SourceLangId.JA, "en")
        recorder.onShown("こんにちは、世界", "Bonjour le monde", box, SourceLangId.JA, "fr")
        // New pair ⇒ new row, not a duplicate of the (ja,en) entry.
        assertEquals(2, sink.rows.size)
        assertEquals("en", sink.rows.getValue(1L).targetLang)
        assertEquals("fr", sink.rows.getValue(2L).targetLang)
        assertTrue(sink.rows.getValue(1L).sessionId != sink.rows.getValue(2L).sessionId)
        // Old-pair context cleared; new pair present.
        assertEquals("", recorder.contextBlockFor("ja", "en"))
        assertTrue(recorder.contextBlockFor("ja", "fr").contains("Bonjour"))
    }

    @Test
    fun typewriterGrowthNeverSupersedesAcrossATargetSwitch() {
        recorder.onShown("こんにちは、世界", "Hello, world", box, SourceLangId.JA, "en")
        // The grown read arrives under a NEW target: must append its own
        // row — the (ja,en) row keeps its original text and translation.
        recorder.onShown("こんにちは、世界のみなさん。", "Bonjour tout le monde.", box, SourceLangId.JA, "fr")
        assertEquals(2, sink.rows.size)
        assertEquals("こんにちは、世界", sink.rows.getValue(1L).sourceText)
        assertEquals("Hello, world", sink.rows.getValue(1L).translation)
        assertEquals("fr", sink.rows.getValue(2L).targetLang)
    }

    @Test
    fun languageSwitchClearsRingAndStartsNewSession() {
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en")
        val firstSession = sink.rows.getValue(1L).sessionId
        recorder.onShown("Bonjour tout le monde, mes amis.", "Hello everyone.", box, SourceLangId.FR, "en")
        // Old-language pair must not leak into the new language's context.
        assertEquals("", recorder.contextBlockFor("ja", "en"))
        assertTrue(recorder.contextBlockFor("fr", "en").isNotEmpty())
        assertTrue(sink.rows.getValue(2L).sessionId != firstSession)
    }

    @Test
    fun liveStopClearsContextButHistoryPersists() {
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en")
        recorder.onLiveStopped()
        assertEquals("", recorder.contextBlockFor("ja", "en"))
        assertEquals(1, sink.rows.size)
    }

    @Test
    fun contextOnlyUseDoesNotBlockPersistenceAfterHistoryEnables() {
        // Codex regression: with history off / context on, the gate marks
        // lines seen while nothing persists; flipping history on must let
        // re-sightings record.
        Prefs(ctx).translationHistoryEnabled = false
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en")
        assertEquals(0, sink.rows.size)
        assertTrue(recorder.contextBlockFor("ja", "en").isNotEmpty())

        Prefs(ctx).translationHistoryEnabled = true
        recorder.onHistoryEnabled()
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en")
        assertEquals(1, sink.rows.size)
        // Ring continuity survived the flip (independence both ways).
        assertTrue(recorder.contextBlockFor("ja", "en").isNotEmpty())
    }

    @Test
    fun clearHistoryResetsDedupe_sameLineRecordsAgain() {
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en")
        assertEquals(1, sink.rows.size)
        recorder.onHistoryCleared()
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en")
        assertEquals(2, sink.rows.size)
    }

    @Test
    fun deleteEntryResetsItsDedupe_sameLineRecordsAgain() {
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en")
        val key = sink.rows.getValue(1L).normKey
        recorder.onEntryDeleted(key)
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en")
        assertEquals(2, sink.rows.size)
        // An untouched line still dedupes.
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en")
        assertEquals(2, sink.rows.size)
    }

    @Test
    fun contextBlockRespectsLanguagePair() {
        recorder.onShown("こんにちは、世界のみなさん。", "Hello.", box, SourceLangId.JA, "en")
        assertEquals("", recorder.contextBlockFor("ja", "fr"))
    }

    // ── Deferred captures: null rows at capture, onCaptureTranslated later ──

    /** A Simplified/Traditional switch is a NEW session, like any other pair
     *  change: the two share the pair code "zh", and a session keyed by that
     *  code let a Traditional re-read supersede a Simplified row in place,
     *  leaving the row tagged with the wrong variant for History's Add to
     *  Anki (Codex adversarial, 2026-10-06). */
    @Test
    fun switchingChineseVariantStartsANewSessionAndTagsRowsExactly() {
        recorder.onShown("這是一個很長的句子，大家好。", "Hello.", box, SourceLangId.ZH, "en")
        assertEquals(1, sink.rows.size)
        assertEquals(SourceLangId.ZH, sink.rows.getValue(1L).sourceLangId)
        // The same text under the sibling variant is not a duplicate of the
        // Simplified session: a fresh row, tagged Traditional.
        recorder.onShown("這是一個很長的句子，大家好。", "Hello.", box, SourceLangId.ZH_HANT, "en")
        assertEquals(2, sink.rows.size)
        assertEquals(SourceLangId.ZH_HANT, sink.rows.getValue(2L).sourceLangId)
        // A fuller read under the other variant never supersedes in place.
        recorder.onShown("這是一個很長的句子，大家好。再見。", "Hello. Bye.", box, SourceLangId.ZH, "en")
        assertEquals(3, sink.rows.size)
        assertEquals(SourceLangId.ZH, sink.rows.getValue(3L).sourceLangId)
        assertEquals("這是一個很長的句子，大家好。", sink.rows.getValue(2L).sourceText)
        // Within one variant, supersession still updates in place.
        recorder.onShown("這是一個很長的句子，大家好。再見。明天見。", "Hello. Bye. See you.", box, SourceLangId.ZH, "en")
        assertEquals(3, sink.rows.size)
        assertEquals("這是一個很長的句子，大家好。再見。明天見。", sink.rows.getValue(3L).sourceText)
    }

}
