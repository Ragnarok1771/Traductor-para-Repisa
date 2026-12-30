package com.yumikata.app.ocr.registry

import android.content.Context
import android.util.Log
import com.yumikata.app.Prefs
import com.yumikata.app.R
import com.yumikata.app.language.OcrBackend
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.language.SourceLanguageProfiles
import com.yumikata.app.ocr.core.OcrEngine
import com.yumikata.app.ocr.meiki.MeikiBridge
import com.yumikata.app.ocr.paddle.PaddleOcrBridge
import com.yumikata.app.translation.llm.OnDeviceLlmDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The OCR model-pack reconciler. The on-disk pack set is a PURE function of the
 * installed source languages and their backends, expressed as two sets (see [plan]):
 * **required** (each language's SELECTED backend's packs — drives downloads) and
 * **retained** (each language's ALL backends' packs — protects from deletion). A
 * pack is reclaimed only when it falls out of `retained`, i.e. no installed language
 * can use it — so switching a language's OCR engine keeps the deselected pack on
 * disk for a free re-select; only REMOVING the language orphans it. Pack SHARING is
 * expressed solely by a shared catalog key (ja/zh/en/latin all → "paddle-rec-unified"),
 * so deletion safety is automatic set-math — no refcounts.
 *
 * Split per the lifecycle contract: [plan] is pure (JVM-testable); [applyDownloads]
 * is the suspend/IO effect (additive, safe to run anytime); [sweepOrphans] deletes
 * orphans and MUST run only at quiescence (no live session), wired in Phase 3.
 * Nothing here closes a live native session — selection only mutates Prefs, and the
 * registry resolves fresh on the next `engineFor`.
 */
object OcrModelManager {
    /** Motor que se está comparando ahora ([com.yumikata.app.diagnostics.EngineTrial]); manda sobre el elegido sin guardarse. */
    @Volatile var trialToken: String? = null


    private const val TAG = "OcrModelManager"

    /** App context pushed at startup (PlayTranslateApplication) so the registry +
     *  bridges resolve installed packs / Prefs without threading a Context through
     *  `recognise()`. */
    @Volatile var appContext: Context? = null

    /**
     * Production OCR engine for [id] paired with the backend that produced it:
     * the resolved backend if its pack is installed, else null → the registry's
     * ML Kit floor. Returning the backend (not just the engine) lets the registry
     * report what actually ran without re-deriving the resolution rule. Selection
     * only mutates Prefs, so this resolves fresh each call (no stale cached
     * engine); the native session is owned + cached by the bridge (closed only at
     * quiescent teardown).
     *
     * Takes the EXACT source language, never a translation code: ZH and ZH_HANT
     * both OCR as "zh", and rebuilding the language from that code read
     * Simplified's selection for a Traditional user (2026-10-06). [scope] picks
     * the stored selection the way every label, picker and guard does
     * ([selectedBackend]), so what runs is what the UI names. [isInstalled] and
     * [build] are seams for the JVM test that pins the id flowing through; the
     * native bridges cannot load there.
     */
    fun engineForSelected(
        id: SourceLangId,
        isInstalled: ((packKey: String) -> Boolean)? = null,
        build: ((OcrBackend) -> OcrEngine?)? = null,
    ): Pair<OcrBackend, OcrEngine>? {
        val ctx = appContext ?: return null
        val installed = isInstalled ?: { key -> OcrPackModelHelper(key).isInstalled(ctx) }
        val chosen = selectedBackend(ctx, id, installed) ?: return null
        // The ML Kit floor has no pack and is built by the registry.
        if (chosen.packKeys.isEmpty() || !chosen.packKeys.all(installed)) return null
        val engine = (build ?: { backend -> buildEngine(ctx, backend) })(chosen) ?: return null
        return chosen to engine
    }

    /** The bridge-owned engine for a pack-backed [backend]; null for the pack-less
     *  kinds, which the registry builds. */
    private fun buildEngine(ctx: Context, backend: OcrBackend): OcrEngine? = when (backend) {
        is OcrBackend.Meiki -> MeikiBridge.engine(ctx, backend.packKey)
        is OcrBackend.Paddle -> PaddleOcrBridge.engine(ctx, backend.recPackKey, backend.fast, backend.adaptive, backend.hybrid)
        else -> null
    }

    private fun helper(packKey: String) = OcrPackModelHelper(packKey)

    /** Pure runtime-compatibility gate (no I/O, so JVM-testable): an MNN-backed OCR
     *  engine (Meiki/Paddle) runs only on the arm64 MNN native runtime, so it is
     *  unavailable on a 32-bit process even when its pack is shippable. The app
     *  ships an armeabi-v7a slice (installs on 32-bit) but `:mnn` is arm64-only, so
     *  without this gate setup could default/download Meiki/Paddle and Settings
     *  could select them, only for engine creation to fail and silently drop to ML
     *  Kit — after burning the pack download. [mnnAvailable] mirrors
     *  `OnDeviceLlmBackend.supportsRequiredAbi()` ([android.os.Process.is64Bit]);
     *  pass it explicitly in tests. */
    /** MNN-backed OCR requires a 64-bit process (the :mnn module ships arm64-only). The
     *  single source for that ABI gate — mirrors OnDeviceLlmBackend.supportsRequiredAbi().
     *  Also used by the manga-ocr refiner gate + settings cell. */
    fun isMnnAvailable(): Boolean =
        android.os.Process.is64Bit()

    fun isRuntimeCompatible(
        backend: OcrBackend,
        mnnAvailable: Boolean = isMnnAvailable(),
    ): Boolean = !backend.requiresMnn || mnnAvailable

    /** A backend is offerable iff its native runtime is compatible AND every pack it
     *  needs has a shippable catalog entry. ML Kit (no packs) is always available; a
     *  recognizer pack with a missing or placeholder catalog entry makes its
     *  backend unavailable until it ships; an MNN engine on a 32-bit device is
     *  unavailable (see [isRuntimeCompatible]). Gating here is the single chokepoint:
     *  [availableBackends] (the picker), [downloadDefaultForSource], and
     *  [selectedBackend] all flow through it, and the [selectedBackend] fallback is
     *  always the pack-less ML Kit floor — so a 32-bit device never downloads or
     *  selects an engine it can't load. */
    fun isBackendAvailable(ctx: Context, backend: OcrBackend): Boolean =
        isRuntimeCompatible(backend) && backend.packKeys.all { OcrPackModelHelper(it).isShippable(ctx) }

    /** [id]'s priority list filtered to currently-deliverable engines (always keeps
     *  the ML Kit floor). */
    fun availableBackends(ctx: Context, id: SourceLangId): List<OcrBackend> =
        SourceLanguageProfiles[id].ocrBackends.filter { isBackendAvailable(ctx, it) }

    /** The backend [id] resolves to under [scope]: the stored selection if still
     *  deliverable, else the best deliverable backend whose packs are on disk, else
     *  the ML Kit floor, else — for a no-floor language (Cyrillic) — its single
     *  deliverable recognizer. NULL only when nothing is deliverable on this device
     *  (a no-floor language on a 32-bit process). See [resolveSelectedBackend] for
     *  the rule. This is the ONE resolution: the engine ([engineForSelected]), the
     *  Settings rows, the pickers, the labels and the delete guards all read it, so
     *  none can name a backend another one runs. [scope] resolves a tool's own
     *  selection, inheriting the global one until set ([Prefs.ocrBackendToken]). */
    fun selectedBackend(
        ctx: Context,
        id: SourceLangId,
        isInstalled: (packKey: String) -> Boolean = { OcrPackModelHelper(it).isInstalled(ctx) },
    ): OcrBackend? {
        return resolveSelectedBackend(
            available = availableBackends(ctx, id),
            token = trialToken ?: Prefs(ctx).ocrBackendToken(id),
            mlKitFloor = SourceLanguageProfiles[id].mlKitFloor,
            isInstalled = isInstalled,
        )
    }

    /** PURE selection rule (JVM-testable): the [token]'s backend if it's in
     *  [available]; else the first [available] backend whose packs are all on disk
     *  ([isInstalled]), which is the language's default once its recognizer is
     *  present, and the pack-less ML Kit floor where that floor is listed first
     *  (Vietnamese, Turkish, Polish); else [mlKitFloor]; else the top [available]
     *  backend. An unset token therefore MEANS "the default": nothing seeds a token
     *  at setup, at launch or on a language switch, so a language reached by a path
     *  that skips those (the icon's Simplified/Traditional toggle) runs the same
     *  default as one reached through the picker. A stored token is an explicit
     *  choice, an ML Kit pick included. The final fallback keeps the token
     *  non-load-bearing for no-floor languages (Cyrillic, where [mlKitFloor] is
     *  null): a missing/stale token resolves to the backend the installed pack
     *  already represents, so [engineForSelected] never drops to the empty engine
     *  over a bookkeeping gap. Returns null only when [available] is empty and
     *  there is no floor (a no-floor language with no deliverable recognizer on
     *  this device). */
    fun resolveSelectedBackend(
        available: List<OcrBackend>,
        token: String?,
        mlKitFloor: OcrBackend?,
        isInstalled: (packKey: String) -> Boolean,
    ): OcrBackend? =
        available.firstOrNull { it.selectionToken == token }
            ?: available.firstOrNull { it.packKeys.all(isInstalled) }
            ?: mlKitFloor
            ?: available.firstOrNull()

    /** The engine the slow-OCR rescue prompt offers when [selected] is dragging.
     *  Floored languages keep the ML Kit [mlKitFloor]: its latency is flat with
     *  text density — the right property for the text-heavy captures that trip
     *  the slow threshold, where the glyph-count-bound MNN engines converge with
     *  or fall behind it. No-floor languages (Cyrillic/Arabic/Thai) get the
     *  Paddle FAST tier instead — the only faster option they have; it shares
     *  the selected accurate tier's pack files, so whenever accurate is running
     *  (a slow pass just proved it is), fast is installed by construction.
     *  Null when there is nothing faster to offer: the selection already IS the
     *  rescue engine, or no fast tier exists in [available]. PURE. */
    fun slowOcrRescue(
        available: List<OcrBackend>,
        selected: OcrBackend,
        mlKitFloor: OcrBackend?,
    ): OcrBackend? {
        val rescue = mlKitFloor
            ?: available.firstOrNull { (it as? OcrBackend.Paddle)?.fast == true }
            ?: return null
        return rescue.takeIf { it.selectionToken != selected.selectionToken }
    }

    /** Borra un paquete OCR descargado. Si algún idioma lo tenía elegido, vuelve
     *  a su motor por defecto. */
    fun deleteOcrPack(ctx: Context, packKey: String) {
        val prefs = Prefs(ctx)
        for (id in SourceLangId.entries) {
            val token = prefs.ocrBackendToken(id) ?: continue
            val named = SourceLanguageProfiles[id].ocrBackends.firstOrNull { it.selectionToken == token }
            if (named != null && packKey in named.packKeys) prefs.clearOcrBackendToken(id)
        }
        MeikiBridge.close(packKey)
        PaddleOcrBridge.close(packKey)
        helper(packKey).delete(ctx)
    }

    /** Los lectores nativos cargados, por su nombre. */
    fun loaded(ctx: Context): List<String> = PaddleOcrBridge.loaded().map { it.ocrLabel(ctx) } + MeikiBridge.loaded().map { "Meiki" }

    fun close(backend: OcrBackend) {
        when (backend) {
            is OcrBackend.Meiki -> MeikiBridge.close(backend.packKey)
            is OcrBackend.Paddle -> PaddleOcrBridge.close(backend)
            else -> Unit
        }
    }

    /** Quiescent teardown: close every bridge session + engine cache. Caller must
     *  guarantee no in-flight OCR (wired from OcrManager.releaseAll at TRIM_MEMORY). */
    fun closeAll() {
        MeikiBridge.close(); PaddleOcrBridge.close()
    }
}

/** Coarse selection tag persisted in Prefs; unique within a language's
 *  `ocrBackends`. Meiki / ML Kit appear at most once per language; PaddleOCR
 *  appears as several speed tiers — "paddle" is the accurate tier AND the legacy
 *  token, so selections stored before tiers existed keep meaning exactly what
 *  they meant. */
val OcrBackend.selectionToken: String
    get() = when (this) {
        is OcrBackend.Meiki -> "meiki"
        is OcrBackend.Paddle -> if (fast) "paddle-fast" else if (adaptive) "paddle-adaptive" else if (hybrid) "paddle-hybrid" else "paddle"
        else -> "mlkit"
    }

/** Human-facing engine name for the OCR pickers. Engine names are proper nouns
 *  (never translated); the PaddleOCR speed-tier qualifier is a localizable
 *  resource, hence the [ctx]. */
fun OcrBackend.ocrLabel(ctx: Context): String = when (this) {
    is OcrBackend.Meiki -> "Meiki"
    is OcrBackend.Paddle -> ctx.getString(
        if (fast) R.string.ocr_label_paddle_fast
        else if (adaptive) R.string.ocr_label_paddle_adaptive
        else if (hybrid) R.string.ocr_label_paddle_hybrid
        else R.string.ocr_label_paddle_accurate,
    )
    is OcrBackend.Tesseract -> "Tesseract"
    else -> "ML Kit"
}

/** Para qué sirve cada lector, en una frase. */
fun OcrBackend.ocrSummary(): String? = when (this) {
    is OcrBackend.Meiki -> "Hecho para japonés de videojuegos en horizontal."
    is OcrBackend.Paddle ->
        if (fast) "El más ágil y el que menos trabajo da a la consola."
        else if (adaptive) "Lee rápido y repasa con más cuidado lo dudoso. Gasta más."
        else if (hybrid) "Experimental: combina dos lectores para comparar resultados."
        else "El más minucioso y el más lento. Para letra difícil o «Una captura»."
    is OcrBackend.Tesseract -> null
    else -> "Alternativa ligera, siempre disponible."
}
