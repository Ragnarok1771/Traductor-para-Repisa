package com.yumikata.app

import com.yumikata.app.capture.CapturedFrame
import com.yumikata.app.ocr.ReaderAttribution
import com.yumikata.app.ui.TextBox

/**
 * The presentation strategy for [ReconcilerLiveMode] — the ONLY thing that differs between the live
 * flavors.
 *
 * ## Anchors The mode's cross-cycle state is a list of ANCHOR [TextBox]es: sourceText + the
 * OCR-region bounds the reconciler pairs against + a non-empty payload in translatedText marking
 * "presented" (empty = retry). For identity presenters (translation, panel) the anchor IS the display
 * box.
 */
interface LivePresenter {

    val flavor: OverlayFlavor

    /** False = panel-only: the mode never paints overlay windows (anchors
     *  still back hold-to-preview via [displayBoxesFor]), and the mode is
     *  stream-agnostic — a presenter that paints nothing cannot be hurt by a
     *  contaminated stream. True = overlay-painting: only valid on a CLEAN
     *  (task-scoped) stream; the cycle-start guard rebuilds if the verdict
     *  is reset mid-session (consent teardown). */
    val rendersOverlays: Boolean

    /**
     * Turn [work] (regions the reconciler wants (re)presented — RETRANSLATE
     * and NEW alike, post-hold) into their anchor boxes, those with an answer.
     * May suspend (MT, tokenizer); runs serially
     * inside the cycle, which is the loop's backpressure. [onReady] gets the
     * anchors that are already final, again with each batch that finishes; the
     * rest of the contract is [translateAsReady]'s.
     */
    suspend fun present(
        work: List<ScanlineReconciler.Region>,
        frame: CapturedFrame,
        cropLeft: Int,
        cropTop: Int,
        everyMs: Long,
        moved: suspend (pending: List<TextBox>) -> List<Boolean>,
        onReady: suspend (List<TextBox>) -> Unit,
    ): List<TextBox>?

    /** Display boxes for one anchor. Identity by default. */
    fun displayBoxesFor(anchor: TextBox): List<TextBox> = listOf(anchor)

    /** Anchors leaving the displayed set (REMOVE verdicts, resets) — drop any
     *  derived per-anchor state. */
    fun onAnchorsDropped(anchors: Collection<TextBox>) {}

    /**
     * Applied-state emission (panel policy). [ocrResult] and the two frame facts
     * ([frameIncludesSystemUi], [frameIncludesOwnOverlays]) support provenance for presenters whose panel
     * result is the product — they persist with the cached screenshot so a re-OCR re-crops the same
     * pixels and re-blacks our own chrome out of raw frames. [screenshotPath] performs a synchronous JPEG
     * write of the cycle's frame — invoke it lazily, only on paths that actually emit (a presenter that
     * ignores it, or gates on panel visibility, must not pay the write), and only during this call: the
     * frame backing it is recycled when the cycle ends. [attribution] is who read the cycle's frame (the
     * reading's [ReaderAttribution]), for the provenance's "Scanned by"; null derives it from
     * [ocrResult]'s device engine ([com.yumikata.app.ocr.DeviceFrameReader.attributionOf]).
     */
    suspend fun emitApplied(
        anchors: List<TextBox>,
        ocrResult: OcrManager.OcrResult?,
        frameIncludesSystemUi: Boolean,
        frameIncludesOwnOverlays: Boolean,
        screenshotPath: () -> String?,
        attribution: ReaderAttribution? = null,
    )

    /** The no-text outcome (panel/overlay policy). Deliberately frameless,
     *  unlike [emitApplied]: the panel's no-text status offers an OCR-switch
     *  gear, but while live mode is running the LOOP is what acts on a switch
     *  (a fresh look at the current screen), so no frame needs pinning here —
     *  see [CaptureService.emitLiveNoText]. [attribution] names who looked
     *  (the cycle's reading's); null names the device engine selected for the
     *  source language. */
    fun emitNoText(attribution: ReaderAttribution? = null)
}
