package com.yumikata.app.translationlog

import android.content.Context
import android.graphics.Rect
import android.util.Log
import com.yumikata.app.Prefs
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.language.SourceLanguageProfiles
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val TAG = "TranslationLogRecorder"

/**
 * The shared recording backend for Text History and LLM context: one
 * session-scoped consumer of the "shown" translation stream (source +
 * translation + rect co-located at every tap seam), gated once by
 * [LogWriteGate], feeding two independent sinks:
 *
 *  - [TranslationHistoryStore] when [Prefs.translationHistoryEnabled] —
 *    durable, user-managed;
 *  - [ContextRing] when [Prefs.llmContextEnabled] — ephemeral pairs read
 *    by [com.yumikata.app.translation.llm.LlmPromptTemplates.contextProvider]
 *    ([contextBlockFor]) and by DeepL ([recentSourceLinesFor]).
 *
 * Passive by design (no thread, no run-gate): the pipeline seams call in.
 * All mutating entry points are MAIN-THREAD ONLY (every seam already runs
 * on Main), which keeps the gate and the row-id map lock-free — and it is
 * also the CLEAR-ORDERING INVARIANT: because every history write launches
 * from Main and the store runs one FIFO dispatcher, a Clear tapped after a
 * commit always lands after that commit's insert; no pre-clear write can
 * resurrect cleared history. A future non-Main caller would break that
 * guarantee and would need a write-generation barrier here;
 * [contextBlockFor] and [recentSourceLinesFor] are the cross-thread reads
 * and are safe via the ring's snapshot semantics and live pref reads. Every entry point
 * swallows its own failures — a recorder bug must never reach a capture
 * loop (the LogTraceRecorder contract).
 *
 * Two different lifetimes, on purpose — don't "unify" them:
 *  - [sessionId] is a row-grouping LABEL, re-minted at construction, on
 *    [onLiveStarted], and on a language-pair change.
 *  - DEDUPE lifetime (gate seen/near-dup/region-mute state, tracked rows)
 *    is the recorder's lifetime within one language pair. Live stop/start
 *    deliberately does NOT reset it: a restart in the same scene re-OCRs
 *    the whole visible screen, and a reset would re-log every line as
 *    fresh and force muted UI regions to re-earn their mutes after every
 *    toggle. Dedupe resets ONLY on a pair change or an explicit history
 *    clear/delete. (Long-range dedupe is a deliberate improvement over
 *    LunaTranslator's consecutive-only and GSM's 2-second window.)
 * [onLiveStopped] clears the ring — the DB persists across sessions,
 * LLM context never does.
 */
class TranslationLogRecorder(
    private val appContext: Context,
    private val sink: HistorySink = StoreSink(appContext),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) {

    /** Store operations the recorder needs — seam for tests. */
    interface HistorySink {
        suspend fun insert(
            atMs: Long, sourceText: String, translation: String?, sourceLang: String,
            sourceLangId: SourceLangId, targetLang: String, provenance: String, sessionId: String,
            normKey: String, rect: Rect?, backendDisplayName: String?,
        ): Long

        suspend fun update(rowId: Long, sourceText: String, translation: String?, normKey: String)

        suspend fun attachByKey(
            normKey: String, translation: String,
            sourceLang: String, sourceLangId: SourceLangId, targetLang: String, backendDisplayName: String?,
        ): Int

        suspend fun attachById(rowId: Long, translation: String, backendDisplayName: String?)

        suspend fun attachCaptureTranslation(
            sessionId: String, normKey: String, translation: String,
            sourceLang: String, targetLang: String, backendDisplayName: String?,
        ): TranslationHistoryStore.CaptureAttachOutcome
    }

    private class StoreSink(private val ctx: Context) : HistorySink {
        override suspend fun insert(
            atMs: Long, sourceText: String, translation: String?, sourceLang: String,
            sourceLangId: SourceLangId, targetLang: String, provenance: String, sessionId: String,
            normKey: String, rect: Rect?, backendDisplayName: String?,
        ): Long = TranslationHistoryStore.insert(
            ctx, atMs, sourceText, translation, sourceLang, sourceLangId, targetLang,
            provenance, sessionId, normKey, rect, backendDisplayName,
        )

        override suspend fun update(rowId: Long, sourceText: String, translation: String?, normKey: String) =
            TranslationHistoryStore.update(ctx, rowId, sourceText, translation, normKey)

        override suspend fun attachByKey(
            normKey: String, translation: String,
            sourceLang: String, sourceLangId: SourceLangId, targetLang: String, backendDisplayName: String?,
        ): Int = TranslationHistoryStore.attachTranslationByKey(
            ctx, normKey, translation, sourceLang, sourceLangId, targetLang, backendDisplayName,
        )

        override suspend fun attachById(rowId: Long, translation: String, backendDisplayName: String?) =
            TranslationHistoryStore.attachTranslationById(ctx, rowId, translation, backendDisplayName)

        override suspend fun attachCaptureTranslation(
            sessionId: String, normKey: String, translation: String,
            sourceLang: String, targetLang: String, backendDisplayName: String?,
        ): TranslationHistoryStore.CaptureAttachOutcome =
            TranslationHistoryStore.attachCaptureTranslation(
                ctx, sessionId, normKey, translation, sourceLang, targetLang, backendDisplayName,
            )
    }

    private val prefs = Prefs(appContext)
    private val ring = ContextRing()

    private var gate: LogWriteGate? = null

    /** The FULL language pair the current session state was built under.
     *  Pair identity is state identity: gate dedupe memory, tracked rows,
     *  ring pairs, and the session id are all meaningless across a pair
     *  change — source OR target (the target-blind version of this let a
     *  re-read line die as an old-target "duplicate" and a supersession
     *  update cross pairs). The source is the EXACT language, not its pair
     *  code: ZH and ZH_HANT share "zh", and a code-keyed session let a
     *  Traditional re-read supersede a Simplified row in place, leaving the
     *  row tagged with the wrong variant (Codex adversarial, 2026-10-06). */
    private var gateSourceLangId: SourceLangId? = null
    private var gateTargetLang: String? = null

    @Volatile
    private var sessionId: String = UUID.randomUUID().toString()

    /** A tracked pending row: its (async) id plus the language pair it was
     *  RECORDED under — late attaches must match that pair or record fresh
     *  (a target-language switch mid-flight must never write a new-pair
     *  translation onto an old-pair row). */
    private class PendingRow(
        val id: CompletableDeferred<Long>,
        val sourceLangId: SourceLangId,
        val targetLang: String,
    )

    /** normKey → pending/known row for the gate's supersession window.
     *  Deferred ids, because inserts are async: a Replace awaits its
     *  Append's row id, and the store's single-thread dispatcher keeps the
     *  UPDATE strictly after the INSERT. Access-ordered, hard-capped. */
    private val rowIds = object : LinkedHashMap<String, PendingRow>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PendingRow>?) =
            size > ROW_ID_CAP
    }

    /** The pair code rows are matched and the gate is keyed by. */
    private fun SourceLangId.recordCode(): String = SourceLanguageProfiles[this].translationCode

    /** AUTO-provenance stream (live modes): full gate policy. Main only. */
    fun onShown(
        source: String,
        translation: String,
        bounds: Rect,
        sourceLangId: SourceLangId,
        targetLang: String,
        backendDisplayName: String? = null,
    ) = guarded {
        if (source.isBlank()) return@guarded
        val historyOn = prefs.translationHistoryEnabled
        val contextOn = prefs.llmContextEnabled
        if (!historyOn && !contextOn) return@guarded
        val sourceLang = sourceLangId.recordCode()
        val gate = ensureGate(sourceLangId, targetLang)
        val now = System.currentTimeMillis()
        apply(
            gate.offer(source, bounds, now, cycle = 0),
            source, translation, bounds, sourceLangId, sourceLang, targetLang,
            TranslationHistoryStore.PROVENANCE_AUTO, backendDisplayName, historyOn, contextOn, now,
        )
    }

    /**
     * One deliberate capture episode (a shutter press, a screen capture
     * invocation): the grouping unit for History's capture cards, and the
     * scope of capture dedupe. A capture is a complete record by contract —
     * re-capturing the same scene yields a full new session, so dedupe
     * lives HERE (per token), never in the shared [LogWriteGate.seen].
     * Main-thread confined like every recorder entry point.
     */
    class CaptureSessionToken internal constructor(val sessionId: String) {
        /** normKeys already recorded this episode — suppresses the re-runs
         *  a crop/settings change triggers on the same frozen frame. */
        internal val seen = HashSet<String>()

        /** One image per episode, saved with the first appended row. */
        internal var imageSaved = false
    }

    /** Mint a capture episode. The "cap:" prefix marks new-semantics
     *  sessions so the History UI never card-groups legacy one_shot rows
     *  (which share construction-era session ids across captures). */
    fun beginCaptureSession(): CaptureSessionToken =
        CaptureSessionToken(TranslationHistoryStore.CAPTURE_SESSION_PREFIX + UUID.randomUUID())

    /**
     * Record one OCR group of a capture episode. Deliberately bypasses the
     * shared gate: no [rowIds] tracking, no cross-feature dedupe, no seeding
     * of the auto stream's seen state. A capture normally carries its
     * complete translation; a DEFERRED capture (translation section hidden)
     * records `translation = null` and attaches later via
     * [onCaptureTranslated] — by key at the store, never through [rowIds].
     * [captureImage] is saved once per token, on the first appended row,
     * only when the user opted into [Prefs.captureImageHistoryEnabled] — so
     * a no-text capture never stores an image. Main only.
     */
    fun onCaptureShown(
        token: CaptureSessionToken,
        source: String,
        translation: String?,
        bounds: Rect?,
        sourceLangId: SourceLangId,
        targetLang: String,
        provenance: String,
        backendDisplayName: String? = null,
        captureImage: HistoryImageStore.Source? = null,
    ) = guarded {
        if (source.isBlank()) return@guarded
        val historyOn = prefs.translationHistoryEnabled
        val contextOn = prefs.llmContextEnabled
        if (!historyOn && !contextOn) return@guarded
        val sourceLang = sourceLangId.recordCode()
        val key = LogWriteGate.normalizedKey(source, sourceLang)
        if (key.isEmpty()) return@guarded
        if (!token.seen.add(key)) return@guarded
        val now = System.currentTimeMillis()
        if (historyOn) {
            scope.launch {
                runCatching {
                    sink.insert(
                        now, source, translation, sourceLang, sourceLangId, targetLang,
                        provenance, token.sessionId, key, bounds, backendDisplayName,
                    )
                }.onFailure { Log.w(TAG, "capture insert failed: ${it.message}") }
            }
            if (!token.imageSaved && captureImage != null && prefs.captureImageHistoryEnabled) {
                token.imageSaved = true
                HistoryImageStore.save(appContext, token.sessionId, captureImage)
            }
        }
        if (contextOn && !translation.isNullOrBlank()) {
            ring.push(ContextRing.ContextPair(source, translation, now, key, sourceLang, targetLang))
        }
    }

    /** The recent-lines block for [LlmPromptTemplates.contextProvider].
     *  Called from translation-backend threads — thread-safe. [screenText]
     *  is the screen text the same call carries, or null: a recent line it
     *  already holds is left out ([ContextRing.block]), compared as the
     *  lines' own keys are ([LogWriteGate.normalizedKey]). */
    fun contextBlockFor(sourceLang: String, targetLang: String, screenText: String? = null): String {
        return try {
            if (!prefs.llmContextEnabled) ""
            else ring.block(
                sourceLang, targetLang, System.currentTimeMillis(),
                onScreenKey = screenText?.let { LogWriteGate.normalizedKey(it, sourceLang) },
            )
        } catch (e: Exception) {
            Log.w(TAG, "contextBlockFor failed: ${e.message}")
            ""
        }
    }

    /** [contextBlockFor]'s lines as their source texts alone, oldest first
     *  ([ContextRing.sourceLines]), for the service that sends context as
     *  plain text of the source language
     *  ([com.yumikata.app.translation.DeepLBackend]). The same switch, the
     *  same ring, the same skip of what [screenText] holds; empty where
     *  [contextBlockFor] is "". Thread-safe, as that is. */
    fun recentSourceLinesFor(sourceLang: String, targetLang: String, screenText: String? = null): List<String> {
        return try {
            if (!prefs.llmContextEnabled) emptyList()
            else ring.sourceLines(
                sourceLang, targetLang, System.currentTimeMillis(),
                onScreenKey = screenText?.let { LogWriteGate.normalizedKey(it, sourceLang) },
            )
        } catch (e: Exception) {
            Log.w(TAG, "recentSourceLinesFor failed: ${e.message}")
            emptyList()
        }
    }

    /** New live session: fresh grouping label ONLY. Deliberately does not
     *  touch the gate/tracked rows — see the class doc's two-lifetimes
     *  contract before "fixing" that. */
    fun onLiveStarted() = guarded {
        sessionId = UUID.randomUUID().toString()
    }

    fun onLiveStopped() = guarded {
        // Session over: context must not leak into the next play session.
        ring.clear()
    }

    /** The user cleared History: reset every dedupe memory so lines can
     *  record again (the store is empty — nothing is a duplicate of it).
     *  The context ring is deliberately untouched: independent contract. */
    fun onHistoryCleared() = guarded { resetDedupeState() }

    /** History flipped ON mid-session: any seen-state accumulated during
     *  context-only use marked lines as duplicates while nothing was
     *  persisted — re-sightings must be recordable now. Ring untouched:
     *  context continuity is unaffected by the history switch (the
     *  independence contract cuts both ways). */
    fun onHistoryEnabled() = guarded { resetDedupeState() }

    private fun resetDedupeState() {
        gate = null
        gateSourceLangId = null
        gateTargetLang = null
        rowIds.clear()
    }

    /** One entry deleted from History: its next sighting must record again. */
    fun onEntryDeleted(normKey: String) = guarded {
        gate?.forget(normKey)
        rowIds.remove(normKey)
    }

    private fun apply(
        decision: LogWriteGate.Decision,
        source: String,
        translation: String?,
        bounds: Rect?,
        sourceLangId: SourceLangId,
        sourceLang: String,
        targetLang: String,
        provenance: String,
        backendDisplayName: String?,
        historyOn: Boolean,
        contextOn: Boolean,
        now: Long,
    ) {
        when (decision) {
            is LogWriteGate.Decision.Append -> {
                if (historyOn) {
                    val deferred = CompletableDeferred<Long>()
                    rowIds[decision.entry.key] = PendingRow(deferred, sourceLangId, targetLang)
                    val session = sessionId
                    scope.launch {
                        runCatching {
                            deferred.complete(
                                sink.insert(
                                    now, source, translation, sourceLang, sourceLangId, targetLang,
                                    provenance, session, decision.entry.key, bounds, backendDisplayName,
                                )
                            )
                        }.onFailure {
                            deferred.completeExceptionally(it)
                            Log.w(TAG, "history insert failed: ${it.message}")
                        }
                    }
                }
                if (contextOn && !translation.isNullOrBlank()) {
                    ring.push(ContextRing.ContextPair(source, translation, now, decision.entry.key, sourceLang, targetLang))
                }
            }
            is LogWriteGate.Decision.Replace -> {
                if (historyOn) {
                    val prev = rowIds.remove(decision.previous.key)
                    if (prev != null) rowIds[decision.entry.key] = prev
                    scope.launch {
                        runCatching {
                            val rowId = prev?.id?.await()
                            if (rowId != null) {
                                // Supersession keeps the row's original at_ms
                                // (same sentence, fuller read — see store kdoc).
                                sink.update(rowId, source, translation, decision.entry.key)
                            } else {
                                sink.insert(
                                    now, source, translation, sourceLang, sourceLangId, targetLang,
                                    provenance, sessionId, decision.entry.key, bounds, backendDisplayName,
                                )
                            }
                        }.onFailure { Log.w(TAG, "history replace failed: ${it.message}") }
                    }
                }
                if (contextOn && !translation.isNullOrBlank()) {
                    ring.replaceByKey(
                        decision.previous.key,
                        ContextRing.ContextPair(source, translation, now, decision.entry.key, sourceLang, targetLang),
                    )
                }
            }
            is LogWriteGate.Decision.Suppress -> Unit
        }
    }

    /** Language-PAIR switch = new session: fresh gate state, cleared
     *  tracked rows, empty ring, new session id — cross-pair state must
     *  never dedupe, supersede, or contextualize across the switch (the
     *  LunaTranslator failure mode, and the pair-blind supersession bug). */
    private fun ensureGate(sourceLangId: SourceLangId, targetLang: String): LogWriteGate {
        val existing = gate
        if (existing != null && gateSourceLangId == sourceLangId && gateTargetLang == targetLang) {
            return existing
        }
        // The gate itself is script-level (content characters, sentence
        // metrics), so it takes the pair code; the identity above does not.
        val fresh = LogWriteGate(sourceLangId.recordCode())
        gate = fresh
        gateSourceLangId = sourceLangId
        gateTargetLang = targetLang
        ring.clear()
        rowIds.clear()
        sessionId = UUID.randomUUID().toString()
        return fresh
    }

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            // Never let a recorder failure reach a capture loop.
            Log.w(TAG, "recorder call failed: ${e.message}")
        }
    }

    private companion object {
        const val ROW_ID_CAP = 64
    }
}
