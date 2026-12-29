package com.yumikata.app

import com.yumikata.app.model.OcrProvenance
import com.yumikata.app.model.TranslationResult

/**
 * Background result-stream state — covers live mode, hold-to-preview,
 * and service-level "Idle" signals. The service exposes a single
 * `panelState: StateFlow<PanelState>`; producers update it; the
 * activity observes it once. STOP→START reattach replays the
 * StateFlow's current value, but the VM dedupes service-emitted
 * results separately from local updates (drag-sentence) so the
 * replay can't displace whatever the VM is now showing.
 *
 * Distinct from the per-cycle [CaptureSession] used for a single
 * user-initiated one-shot capture: a [CaptureSession]'s state has
 * terminal entries (Done/NoText/Failed) and dies with the cycle,
 * while the panel state is continuous and lives for the service's
 * lifetime.
 */
sealed class PanelState {
    /** No background activity has produced anything, or the panel
     *  was just invalidated (e.g. region change). */
    object Idle : PanelState()

    /** Live mode is STARTING — it has been asked to run but no cycle has
     *  landed yet, so nothing is known about the screen. A cycle that does
     *  run and finds nothing lands on [NoText] instead: "we haven't looked
     *  yet" and "we looked and there was nothing" are different facts and
     *  the panel says different things about them. */
    object Searching : PanelState()

    /** The most recent live (or hold-to-preview) cycle found no
     *  source-language text. Renders as the same status the one-shot's
     *  [CaptureState.NoText] does — source-language name tappable to change
     *  it, OCR-switch gear — but carries no pinned screenshot: while live
     *  mode runs, a gear tap is acted on by the LOOP (next look, new engine)
     *  rather than by re-reading a frozen frame. See
     *  [CaptureService.emitLiveNoText]. */
    data class NoText(
        val message: String,
        val ocrProvenance: OcrProvenance? = null,
    ) : PanelState()

    /** Algo que la persona ha de saber y que no es un fallo: Android cerró la captura. */
    data class Notice(val message: String) : PanelState()

    /** Most recent successful background result. */
    data class Result(val result: TranslationResult) : PanelState()

    /** Most recent background cycle failed. Live mode keeps running
     *  — the next cycle may produce [Result] or [NoText]. */
    data class Error(val message: String) : PanelState()
}
