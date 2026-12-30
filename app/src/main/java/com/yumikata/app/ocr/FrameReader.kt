package com.yumikata.app.ocr

import com.yumikata.app.Models
import com.yumikata.app.diagnostics.LiveStats
import android.content.Context
import android.graphics.Bitmap
import com.yumikata.app.OcrManager
import com.yumikata.app.Prefs
import com.yumikata.app.SourceLayout
import com.yumikata.app.filter.OcrFilter
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.ocr.core.RegionPreFilter
import com.yumikata.app.ocr.registry.OcrModelManager
import com.yumikata.app.ocr.registry.ocrLabel
import com.yumikata.app.ocr.registry.selectionToken

private const val TAG = "FrameReader"

/** Who read the frame, for OcrProvenance ("Scanned by …" + the gear's picker key). */
data class ReaderAttribution(val label: String, val token: String)

/**
 * One read of one frame: what was recognized, and who recognized it.
 */
class FrameReading(
    /** The recognized groups, in the read bitmap's coordinates; null = no text found. */
    val ocr: OcrManager.OcrResult?,
    /** Null = no engine identity (the empty engine), which leaves the result's
     *  provenance null as it always has. Set for a no-text read too, naming who looked. */
    val attribution: ReaderAttribution?,
)

/**
 * What a read needs besides the pixels. [screenshotWidth] is the full frame's
 * width (the grouping's menu-split heuristic reads it); [frameId] names the
 * read in a reader's own logs and requests.
 *
 * A reader with no device engine never calls it.
 */
data class ReadRequest(
    val sourceLangId: SourceLangId,
    val screenshotWidth: Int,
    val targetLang: String,
    val frameId: String,
    val regionPreFilter: RegionPreFilter? = null,
    /** Recibe lo leído antes de filtrarlo; solo lo pide la captura comparativa. */
    val onUnfiltered: ((OcrManager.OcrResult) -> Unit)? = null,
    val beforeDeviceOcr: (suspend () -> Unit)? = null,
    /** Textos de la misma pantalla que no se vuelven a leer: también dicen de qué trata. */
    val around: List<String> = emptyList(),
)

/**
 * The seam between a capture and whatever reads its pixels: the on-device OCR engines.
 */
interface FrameReader {
    /** Reads [bitmap] (the OCR input crop, in whose coordinates the result's boxes are). */
    suspend fun read(bitmap: Bitmap, request: ReadRequest): FrameReading
}

/**
 * The on-device reader: [OcrManager.recognise] with the engine selected for the
 * request's language. It only reads; translation is the caller's waterfall.
 *
 * The whole read runs on the reading thread ([Models]). One hop here keeps both off the UI thread for every
 * device read.
 */
class DeviceFrameReader(
    private val ocrManager: OcrManager,
    private val context: Context,
) : FrameReader {

    override suspend fun read(bitmap: Bitmap, request: ReadRequest): FrameReading {
        request.beforeDeviceOcr?.invoke()
        return Models.reading {
            val prefs = Prefs(context)
            val ocr = ocrManager.recognise(
                bitmap, request.sourceLangId, screenshotWidth = request.screenshotWidth,
                regionPreFilter = request.regionPreFilter,
                strategy = prefs.grouping.strategy,
            )?.let { read ->
                val framed = read.copy(groups = SourceLayout.splitByFrames(read.groups, bitmap))
                request.onUnfiltered?.invoke(framed)
                LiveStats.timed(LiveStats.Stage.FILTER) { OcrFilter.apply(framed, prefs, request.around) }
            }
            // Text found: the engine that produced it (null for the empty engine, which
            // keeps today's null provenance). Nothing found: the engine that looked.
            val attribution = if (ocr != null) attributionOf(ocr, context)
                else noTextAttribution(context, request.sourceLangId)
            attribution?.let { LiveStats.readBy(it.label) }
            FrameReading(ocr, attribution)
        }
    }

    companion object {
        /** The attribution of a device OCR result: its [OcrManager.OcrResult.engineBackend]'s
         *  label and selection token. Null when the result carries no engine identity (the
         *  empty engine); the result's provenance then stays null, which suppresses the
         *  source OCR row and re-OCR. Public because the live tiers' panel provenance
         *  derives from their own device results with it. */
        fun attributionOf(ocr: OcrManager.OcrResult, ctx: Context): ReaderAttribution? {
            val backend = ocr.engineBackend ?: return null
            // MangaOCR is a refinement layer over the base engine, not a selectable
            // backend: extend the display label only ("Scanned by ML Kit + MangaOCR",
            // proper nouns untranslated like ocrLabel) and keep the selection token on
            // the base engine so the re-OCR gear still keys the picker correctly.
            val label =
                if (ocr.mangaOcrUsed) "${backend.ocrLabel(ctx)} + MangaOCR" else backend.ocrLabel(ctx)
            return ReaderAttribution(label, backend.selectionToken)
        }

        /** The attribution of a device read that found NO text, where there is no
         *  [OcrManager.OcrResult] to read the engine from: the engine that WAS selected
         *  (and ran, finding nothing) for [srcId] under [scope], so the "switch OCR
         *  tool" gear can re-OCR the capture with another one. Null when no OCR
         *  backend is available (a no-floor language on a 32-bit device). Public
         *  because the live tiers' no-text panel state derives from it. */
        fun noTextAttribution(
            ctx: Context,
            srcId: SourceLangId,
        ): ReaderAttribution? {
            val backend = OcrModelManager.selectedBackend(ctx, srcId) ?: return null
            return ReaderAttribution(backend.ocrLabel(ctx), backend.selectionToken)
        }
    }
}
