package com.yumikata.app.translation

import com.yumikata.app.diagnostics.LiveStats
import android.content.Context
import com.yumikata.app.Prefs
import com.yumikata.app.filter.GameTerms
import com.yumikata.app.filter.SessionNames
import com.yumikata.app.filter.TextFilter
import com.yumikata.app.R
import com.yumikata.app.TranslationCache
import com.yumikata.app.language.ChineseScriptVariant
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.language.SourceLanguageProfiles
import com.yumikata.app.net.NetworkConnectivity
import com.yumikata.app.ui.DegradedMessages

private const val TAG = "GroupTranslator"

/** Per-group translation triple returned by the batch / single paths.
 *  Carries the backend's display name so the results view can render
 *  "Translated by …" alongside the existing warning [note]. */
data class GroupTranslation(
    val text: String,
    val note: String?,
    val backendDisplayName: String?,
)

/**
 * One instance per surface over the process's one [TranslationCache] ([TranslationCache.shared]), so
 * a translation made on one surface serves the next, and a configuration change that clears the cache
 * clears it for all.
 *
 * It holds the cache-first batched waterfall ([translateThroughCache]), the
 * cache-write policy, the same-language bypass, the degraded note, the
 * script-variant localization, and the cached fills ([cachedTranslations]).
 *
 * The cache is thread-safe, so a surface calls from any dispatcher (the
 * service from its Main scope, the tools from Default).
 *
 */
class GroupTranslator(
    private val context: Context,
    private val cache: TranslationCache,
) {

    companion object {
        /** The settings pages' one hook for that. */
        fun clearShared() = TranslationCache.shared.clear()

        private fun file(context: Context) = java.io.File(context.noBackupFilesDir, "traducciones.cache")

        /** Lo que ocupa en la consola lo guardado de otras sesiones. */
        fun storedBytes(context: Context): Long = file(context).length()

        /** Abre o borra la caché del disco según lo elegido. Toca el disco: nunca en el hilo principal. */
        fun openStored(context: Context) {
            if (Prefs(context).keepTranslations) TranslationCache.shared.attach(file(context), com.yumikata.app.BuildConfig.VERSION_CODE.toString())
            else { TranslationCache.shared.detach(); file(context).delete() }
        }

        /** The preferred backend or a routing knob may have changed (a
         *  service added, toggled, deleted or reordered; the short-text
         *  switch): the shared cache's routing identity is reconciled now
         *  ([reconcileBackendPreference]), so an all-cached batch cannot
         *  serve the old routing's entries. Service-free for the same reason
         *  as [clearShared]. */
        fun reconcileShared(context: Context) =
            GroupTranslator(context, TranslationCache.shared).reconcileBackendPreference()
    }

    /** Immutable snapshot of the translation pair at the moment a
     *  translation request enters. Threaded through every downstream call
     *  so that a concurrent [Prefs] change mid-batch can't poison a cache
     *  entry (translated under the new pair but keyed under the old): both
     *  the cache key and the translator selection derive from the *same*
     *  target value. No secret is read here: each backend reads its own key
     *  when it is called. */
    private data class TranslationTarget(
        val source: String,
        val target: String,
        /** Chinese script choice; meaningful only when [target] == "zh". */
        val chineseVariant: ChineseScriptVariant,
        /** True when the OCR'd source is already Traditional (ZH_HANT) — so a
         *  same-language passthrough must NOT be re-run through a Simplified→
         *  Traditional pass. Only [source]/[target] feed the cache key, so these
         *  extra fields don't fragment the shared "zh" cache. */
        val sourceIsTraditional: Boolean,
        /** The resolved source-language id behind [source], for the short-text
         *  classifier's per-language segmenter. Snapshotted with the pair so a
         *  mid-batch source switch can't classify under one language and
         *  translate under another. */
        val sourceId: SourceLangId,
    ) {
        /** OpenCC converter for Traditional Chinese output, or null when no
         *  conversion applies (non-Chinese target, Simplified, or an already-
         *  Traditional source passthrough). */
        private val chineseConverter: ChineseScriptConverter?
            get() = ChineseScriptConverter.forTarget(target, chineseVariant, sourceIsTraditional)

        /** Convert a finished target-language string to the chosen Traditional
         *  variant. No-op for non-Chinese / Simplified targets. Applied strictly
         *  at read/return time — never before a cache write (the cache stores
         *  Simplified, shared across all variants). */
        fun localize(text: String): String = chineseConverter?.convert(text) ?: text
    }

    /** Capture a [TranslationTarget] from current [Prefs]. Called once at
     *  the outermost layer of each translation entry point; downstream calls
     *  thread the captured value rather than re-reading Prefs, so mid-batch
     *  changes can't create inconsistency between key-derivation and
     *  translator selection. */
    private fun snapshotTranslationTarget(): TranslationTarget {
        val prefs = Prefs(context)
        val srcId = prefs.sourceLangId
        return TranslationTarget(
            source = SourceLanguageProfiles[srcId].translationCode,
            target = prefs.targetLang,
            chineseVariant = prefs.targetChineseVariant,
            sourceIsTraditional = srcId == SourceLangId.ZH_HANT,
            sourceId = srcId,
        )
    }

    /** Called at the top of every translation call to keep the cache's
     *  preferred backend in sync with current
     *  configuration. Backends themselves are owned by
     *  [TranslationBackendRegistry] and are pair-agnostic singletons —
     *  there is no per-pair instance churn to reconcile. Pair changes are
     *  handled by the cache key itself — no explicit clear needed. */
    private fun reconcileCache(target: TranslationTarget) {
        cache.reconcilePreferredBackend(TranslationBackendRegistry.preferredOnlineId(target.source, target.target))
    }

    /** Public hook for callers (Settings UI today) to drive cache
     *  reconciliation eagerly when they know the user just changed
     *  the engine. Without this, an all-cached translate batch can serve
     *  stale entries because the waterfall (where reconciliation lives) is
     *  never invoked. Cheap: a Map-clear on transition, no-op otherwise. */
    fun reconcileBackendPreference() {
        reconcileCache(snapshotTranslationTarget())
    }

    private fun cacheKey(text: String, target: TranslationTarget): TranslationCache.Key =
        TranslationCache.Key(text, target.source, target.target)

    /** The cache's entry, with the producing backend's display name; used by [cachedTranslations]. */
    private fun cachedTranslation(sourceText: String, target: TranslationTarget): GroupTranslation? =
        cache[cacheKey(sourceText, target)]?.let { (text, backend) ->
            GroupTranslation(target.localize(text), note = null, backendDisplayName = backend)
        }

    /** Each of [groupTexts] translated, in order, cache-first; the misses go
     *  through the waterfall in one batch.
     *
     *  Not cached: a degraded fallback's result and one that stood in for an
     *  on-device LLM out of memory, so the better backend can reclaim them. */
    suspend fun translateGroupsSeparately(
        groupTexts: List<String>,
    ): List<GroupTranslation> {
        val target = snapshotTranslationTarget()
        if (target.source == target.target) {
            return groupTexts.map { GroupTranslation(target.localize(it), null, null) }
        }
        // Lo que el glosario resuelve por completo no llega a ningún motor.
        val glossary = LiveStats.timed(LiveStats.Stage.GLOSSARY) { glossary() }
        val direct = groupTexts.map { glossaryTranslation(it, glossary) }
        val asked = groupTexts.filterIndexed { i, _ -> direct[i] == null }
        if (asked.isEmpty()) return direct.filterNotNull()
        val raw = translateThroughCache(asked, target)
        // «Lent» → «Cuaresma»: para deshacerlo hay que saber qué hace el motor con el nombre solo.
        val lost = asked.indices.flatMap { TextFilter.lostNames(asked[it], raw[it].text, glossary) }.distinct()
        val known = if (lost.isEmpty()) glossary else withWrongNames(glossary, lost.zip(translateThroughCache(lost, target)).toMap())
        val answers = raw.mapIndexed { i, t -> t.copy(text = finished(asked[i], t.text, known, target.target)) }.iterator()
        return direct.map { it ?: answers.next() }
    }

    private fun finished(source: String, translated: String, glossary: List<TextFilter.Term>, target: String): String =
        (if (target == "es" && glossary.none { it.isIn(source) }) GameTerms.ofName(source, translated) else null)
            ?: TextFilter.applyGlossary(source, translated, glossary)

    private fun withWrongNames(glossary: List<TextFilter.Term>, wrong: Map<String, GroupTranslation>) = glossary.map { term ->
        val alias = wrong[term.source]?.text?.trim()?.trimEnd('.', '。')
        if (alias.isNullOrEmpty() || alias.equals(term.source, ignoreCase = true)) term else term.copy(aliases = listOf(alias))
    }

    private fun glossary(): List<TextFilter.Term> = Prefs(context).run {
        if (!textFilterEnabled) return emptyList()
        TextFilter.parseGlossary(activeGlossary).let { if (filterNames) it + SessionNames.terms(it) else it }
    }

    private fun glossaryTranslation(text: String, glossary: List<TextFilter.Term>): GroupTranslation? {
        val prefs = Prefs(context)
        if (!prefs.textFilterEnabled) return null
        return TextFilter.direct(text, glossary, prefs.targetLang)?.let { GroupTranslation(it, null, null) }
    }

    /** The cache's entries for [groupTexts], by position: what can be shown before translating. */
    fun cachedTranslations(groupTexts: List<String>): List<GroupTranslation?> {
        val target = snapshotTranslationTarget()
        if (target.source == target.target) return List(groupTexts.size) { null }
        val glossary = glossary()
        return groupTexts.map { text ->
            glossaryTranslation(text, glossary)?.let { LiveStats.fromGlossary++; return@map it }
            // Con un nombre mal traducido se espera a la traducción completa, que lo corrige.
            cachedTranslation(text, target)?.takeIf { TextFilter.lostNames(text, it.text, glossary).isEmpty() }
                ?.let { it.copy(text = finished(text, it.text, glossary, target.target)) }
        }
    }

    /** [groupTexts] translated under [target] cache-first, the misses in one
     *  batched waterfall: [translateGroupsSeparately]'s path for every position
     *  no reader names.
     *
     *  The hits are taken at the lookup and kept for the return: the cache is
     *  shared by every surface, and between the lookup and the return another
     *  surface's call (or this call's own identity reconcile after the
     *  waterfall) can clear or evict an entry, which a second read would then
     *  answer with a blank. The misses' results are cached only while the
     *  configuration and the routing the lookup saw still stand
     *  ([TranslationCache.configGeneration]): a settings clear or an identity
     *  move during the waterfall ended what they were made under, so they
     *  are returned and not written. */
    private suspend fun translateThroughCache(
        groupTexts: List<String>,
        target: TranslationTarget,
    ): List<GroupTranslation> {
        // Reconcile the cache's preferred-backend identity BEFORE the
        // cache lookup. If a fully-cached batch returns early, the
        // identity check inside translateBatch never runs, so a backend
        // toggle / cooldown enter-or-exit since the last call would
        // leave stale entries serving forever. Cheap (one Map clear on
        // transition, no-op otherwise). The generation is read AFTER it: a
        // move here is this call's own, not one its writes must yield to.
        reconcileCache(target)
        val configGeneration = cache.configGeneration

        val keys = groupTexts.map { cacheKey(it, target) }
        val hits = HashMap<TranslationCache.Key, Pair<String, String?>>()
        val uncached = keys.withIndex()
            .filter { (_, key) -> cache[key]?.also { hits[key] = it } == null }

        val freshByKey: Map<TranslationCache.Key, GroupTranslation> = if (uncached.isNotEmpty()) {
            // Single batched waterfall (one HTTP request per backend
            // pass when the backend implements BatchTranslator —
            // DeepL, Gemini, OpenAI, Lingva) instead of N parallel
            // single-text calls. Eliminates the rate-limit thrashing
            // we saw on free-tier Gemini where parallel pairs of
            // requests would each lose ~half to 429s. Non-batching
            // backends (ML Kit, on-device LLMs) keep their per-text
            // parallel fan-out inside the registry, so today's
            // structured-cancellation guarantee (children of the
            // calling capture job) is preserved end-to-end.
            val texts = uncached.map { it.value.text }
            val outcomes = translateBatch(texts, target)

            // Re-reconcile AFTER translate too. A backend may have entered
            // or left a cooldown DURING translateBatch, so preferredOnlineId
            // differs from what the pre-lookup reconcile saw. The move
            // clears the cache and ends the generation read above, so the
            // writes below are refused (TranslationCache.setIfConfigUnchanged):
            // a fallback's result made while the preferred backend cooled
            // down is never cached under the identity of a backend that
            // recovered meanwhile, and the next call asks the recovered one.
            // Without this pass the identity would move only at the next
            // call's reconcile, or never, when the cooldown ends before it,
            // and the result would pin under the wrong identity. Cheap (one
            // Map clear on a move, no-op otherwise).
            reconcileCache(target)

            uncached.zip(outcomes).forEach { (indexedKey, outcome) ->
                // Cache write policy: skip when an on-device LLM was displaced
                // by transient low memory (outcome.displacedLlmId != null).
                // Without this, a single low-memory moment freezes the
                // fallback's output in the cache, so the next call returns
                // the same lower-quality result even after memory recovers.
                // The existing note-based skip (ML Kit degraded fallback)
                // still applies in parallel.
                //
                // Online-backend cooldowns (rate-limit / quota / billing)
                // are handled at the cache-identity layer: a cooldown
                // entered or ended during this batch moved the identity in
                // the reconcile above, which ended configGeneration, so
                // these writes are refused and the results only shown.
                if (outcome.note == null && outcome.displacedLlmId == null) {
                    cache.setIfConfigUnchanged(
                        indexedKey.value, outcome.text to outcome.backendDisplayName, configGeneration,
                    )
                }
            }

            uncached.map { it.value }.zip(
                outcomes.map { GroupTranslation(it.text, it.note, it.backendDisplayName) }
            ).toMap()
        } else emptyMap()

        return keys.map { key ->
            hits[key]?.let { (text, backendDisplayName) ->
                GroupTranslation(text, note = null, backendDisplayName = backendDisplayName)
            }
                ?: freshByKey[key]
                ?: GroupTranslation("", null, null)
        }
            // Convert to the chosen Traditional variant AFTER the cache read, so
            // the shared "zh" cache keeps storing Simplified for every variant.
            .map { it.copy(text = target.localize(it.text)) }
    }

    /** Internal translation outcome. Carries the user-visible (text, note)
     *  pair plus the [WaterfallResult.displacedLlmId] cache-skip signal and
     *  the per-call [kind] used to aggregate degradation state across the
     *  groups in a batch. Internal to this class — the public methods
     *  ([translateGroupsSeparately]) flatten back to
     *  [GroupTranslation] so callers outside the cache layer don't grow a
     *  dependency on the registry's displacement type. */
    private data class TranslateOutcome(
        val text: String,
        val note: String?,
        val displacedLlmId: BackendId?,
        val backendDisplayName: String?,
    )

    /**
     * One pass of [TranslationBackendRegistry.translateBatch] over [texts].
     * [reconcileCache] runs first: skipping it would let a backend toggled
     * mid-session serve stale cache entries.
     */
    private suspend fun translateBatch(
        texts: List<String>,
        target: TranslationTarget,
    ): List<TranslateOutcome> {
        if (target.source == target.target) {
            return texts.map { TranslateOutcome(it, null, null, null) }
        }
        reconcileCache(target)
        val results = TranslationBackendRegistry.translateBatch(texts, target.source, target.target)
        return results.map { it.toOutcome(target.source, target.target) }
    }

    /** Map a [WaterfallResult] to a [TranslateOutcome] with the per-result
     *  kind + inline-note logic. */
    private fun WaterfallResult.toOutcome(
        source: String,
        target: String,
    ): TranslateOutcome {
        // Un motor local que cedió por falta de memoria lo dice; si no, explica
        // por qué falló el servicio en línea. Sin red, eso va primero.
        val note = when {
            !isDegraded -> null
            displacedLlmId != null -> context.getString(R.string.note_low_memory_fallback)
            !NetworkConnectivity.isAvailable(context) -> context.getString(R.string.note_mlkit_no_internet)
            else -> DegradedMessages.onlineFailureNote(
                context,
                TranslationBackendRegistry.earliestCooldownEnd(source, target),
            )
        }
        return TranslateOutcome(this.text, note, this.displacedLlmId, this.backend.displayName)
    }
}
