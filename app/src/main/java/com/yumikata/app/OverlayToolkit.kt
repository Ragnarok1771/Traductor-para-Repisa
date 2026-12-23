package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.text.TextPaint
import android.util.Log
import com.yumikata.app.translation.GroupTranslation
import com.yumikata.app.language.hintAnnotations
import com.yumikata.app.language.withFrontierHeld
import com.yumikata.app.language.TextAlignment
import com.yumikata.app.language.TextOrientation
import com.yumikata.app.model.TextSegments
import com.yumikata.app.language.SourceLanguageProfiles
import com.yumikata.app.ocr.FrameReader
import com.yumikata.app.ocr.FrameReading
import com.yumikata.app.ocr.NoTextMemo
import com.yumikata.app.ocr.ReadRequest
import com.yumikata.app.ocr.ReaderAttribution
import com.yumikata.app.ocr.ReaderTranslations
import com.yumikata.app.ui.TextBox
import androidx.core.graphics.get
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale

/**
 * Pure, stateless functions for building overlay boxes, sampling colors, and
 * dedup comparison. No Android Service dependency — all inputs as parameters.
 */
object OverlayToolkit {

    // ── Constants ─────────────────────────────────────────────────────────

    const val FILL_PADDING = 30
    const val LIVE_DEDUP_TOLERANCE = 3
    const val LIVE_DEDUP_PCT_THRESHOLD = 0.3f

    // ── Dedup ─────────────────────────────────────────────────────────────

    /** Is the text change significant enough to warrant re-processing? */
    fun isSignificantChange(a: String, b: String): Boolean {
        if (a == b) return false
        val freqA = a.groupingBy { it }.eachCount()
        val freqB = b.groupingBy { it }.eachCount()
        var diff = 0
        for (c in (freqA.keys + freqB.keys).toSet()) {
            diff += kotlin.math.abs((freqA[c] ?: 0) - (freqB[c] ?: 0))
            if (diff > LIVE_DEDUP_TOLERANCE) return true
        }
        val maxLen = maxOf(a.length, b.length)
        if (maxLen > 0 && diff.toFloat() / maxLen > LIVE_DEDUP_PCT_THRESHOLD) return true
        return false
    }

    /** Max bag-of-chars difference (as a fraction of the compared prefix) for
     *  [isEvolvingText]'s prefix match — ≈ the 85%-similarity gate GSM's
     *  evolving-text detector converged on. */
    private const val EVOLVING_PREFIX_MAX_DIFF = 0.15f

    /**
     * Is [new] a growing-prefix extension of [old] — the typewriter
     * signature? True when [new] is strictly longer and its prefix of
     * [old]'s length matches [old] within [EVOLVING_PREFIX_MAX_DIFF]
     * bag-of-chars difference, retried with up to `min(2, old.length / 4)`
     * trailing chars of [old] trimmed — the newest glyphs of a mid-render
     * line often rasterize/OCR wrong (GSM's tail tolerance). Used by
     * [TypewriterGate] to scope its typewriter policy: a CHANGED region
     * whose new text merely EXTENDS the displayed text is still being
     * revealed; anything else is a real content change.
     */
    fun isEvolvingText(old: String, new: String): Boolean {
        if (old.isEmpty() || new.length <= old.length) return false
        if (prefixSimilar(old, new)) return true
        val trim = minOf(2, old.length / 4)
        if (trim == 0) return false
        return prefixSimilar(old.substring(0, old.length - trim), new)
    }

    /** Bag-of-chars comparison of [old] against the aligned prefix of [new]. */
    private fun prefixSimilar(old: String, new: String): Boolean {
        val prefix = new.substring(0, old.length)
        val freqA = old.groupingBy { it }.eachCount()
        val freqB = prefix.groupingBy { it }.eachCount()
        var diff = 0
        for (c in freqA.keys + freqB.keys) {
            diff += kotlin.math.abs((freqA[c] ?: 0) - (freqB[c] ?: 0))
        }
        return diff.toFloat() / old.length <= EVOLVING_PREFIX_MAX_DIFF
    }

    /** Anchors in panel reading order: the current OCR's group order (the
     *  layout engine's reading order — correct for vertical/RTL scripts)
     *  when available, else geometric top-then-left. The live mode maintains
     *  anchors as kept-then-new, which scrambles panel text when a new line
     *  appears above an unchanged one (round-25 review finding). Stable
     *  sort: unmatched anchors keep their incoming order at the tail. */
    fun panelReadingOrder(
        anchors: List<TextBox>,
        ocrResult: OcrManager.OcrResult?,
    ): List<TextBox> {
        val groups = ocrResult?.groups
        if (groups.isNullOrEmpty()) {
            return anchors.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        }
        return anchors.sortedBy { a ->
            val i = groups.indexOfFirst { Rect.intersects(it.bounds, a.bounds) }
            if (i >= 0) i else Int.MAX_VALUE
        }
    }

    /** The panel-facing text triple built from displayed boxes — ONE shape
     *  for every live tier's panel sync ([CaptureService.emitPanelResult]).
     *  Extracted because three hand-kept copies of the filter/join rules had
     *  already diverged once (provenance). */
    class PanelTexts(
        val originalText: String,
        val translatedText: String,
        val segments: List<com.yumikata.app.model.TextSegment>,
        /** The boxes' source texts, one per box that has one: the texts
         *  [translatedText] was made from
         *  ([com.yumikata.app.model.TranslationResult.groupTexts]). Null
         *  where the texts were not built from boxes. */
        val unitTexts: List<String>? = null,
    )

    /** Build the panel texts from [ordered] boxes (the caller's chosen panel
     *  order — [panelReadingOrder] for the reconciler tier, cachedBoxes
     *  verbatim for the pinhole tier). */
    fun panelTexts(ordered: List<TextBox>): PanelTexts {
        val sources = ordered.filter { it.sourceText.isNotEmpty() }.map { it.sourceText }
        return PanelTexts(
            originalText = sources.joinToString("\n"),
            translatedText = ordered.filter { it.translatedText.isNotEmpty() }
                .joinToString("\n\n") { it.translatedText },
            segments = com.yumikata.app.model.TextSegments.ofLines(ordered.map { it.sourceText }),
            unitTexts = sources,
        )
    }

    /** The single "Translated by …" attribution for a panel emission, or null
     *  to suppress the label. A live panel result aggregates boxes translated
     *  across cycles (kept + fresh, cache hits + MT), so one label is only
     *  honest when every translated box names the same backend — any
     *  disagreement, or a translated box with unknown provenance (the
     *  same-language OCR bypass), suppresses it. NOTE: short-text offline
     *  routing makes mixed provenance the COMMON case on menu-heavy screens
     *  (shorts by Bergamot/ML Kit, sentences by the online tier) — the label
     *  going quiet there is accepted behavior, not a bug. */
    fun panelBackendLabel(boxes: List<TextBox>): String? =
        boxes.filter { it.translatedText.isNotEmpty() }
            .map { it.backendDisplayName }
            .distinct()
            .singleOrNull()

    /** Does detected text have significant additions over existing? */
    fun hasSignificantAdditions(existing: String, detected: String): Boolean {
        val bag = existing.groupingBy { it }.eachCount().toMutableMap()
        var added = 0
        for (c in detected) {
            val count = bag[c] ?: 0
            if (count > 0) {
                bag[c] = count - 1
            } else {
                added++
                if (added > 1) return true
            }
        }
        return false
    }

    // ── Color sampling ────────────────────────────────────────────────────

    /**
     * Sample background and text colors for each group bound from a scaled-down
     * reference bitmap. Returns (bgColor, textColor) per group.
     */
    fun sampleGroupColors(
        colorRef: Bitmap,
        groupBounds: List<Rect>,
        cropLeft: Int, cropTop: Int,
        colorScale: Int,
        adaptBg: Boolean = true,
        adaptText: Boolean = true,
    ): List<Pair<Int, Int>> {
        val buffer = 10 / colorScale
        return groupBounds.map { bounds ->
            val sl = ((bounds.left + cropLeft) / colorScale).coerceIn(0, colorRef.width - 1)
            val st = ((bounds.top + cropTop) / colorScale).coerceIn(0, colorRef.height - 1)
            val sr = ((bounds.right + cropLeft) / colorScale).coerceIn(sl + 1, colorRef.width)
            val sb = ((bounds.bottom + cropTop) / colorScale).coerceIn(st + 1, colorRef.height)
            // 1. Ring around the text block: safe estimate of the local backdrop.
            val ring = averageColor(colorRef,
                sl - buffer, st - buffer, sr + buffer, sb + buffer,
                excludeInner = Rect(sl, st, sr, sb))

            // 2. Inside the block, separate background pixels from glyph pixels.
            //    Used for an opaque cover and for estimating the text color.
            val innerW = (sr - sl).coerceAtLeast(1)
            val innerH = (sb - st).coerceAtLeast(1)
            val step = (minOf(innerW, innerH) / 24).coerceAtLeast(1)
            val samples = ArrayList<Int>(256)
            var y = st
            while (y < sb) {
                var x = sl
                while (x < sr) {
                    samples.add(colorRef[x, y])
                    x += step
                }
                y += step
            }
            val bgEstimate: Int
            val textEstimate: Int
            if (samples.isEmpty()) {
                bgEstimate = ring
                textEstimate = if (colorLuminance(ring) > 128) Color.BLACK else Color.WHITE
            } else {
                // Background: pixels close to the ring color (or the ring itself
                // when the interior is all glyphs, e.g. a tight box).
                var bgR = 0L; var bgG = 0L; var bgB = 0L; var bgN = 0
                for (p in samples) {
                    if (colorDistance(p, ring) < 70) {
                        bgR += Color.red(p); bgG += Color.green(p); bgB += Color.blue(p); bgN++
                    }
                }
                bgEstimate = if (bgN >= (samples.size / 8).coerceAtLeast(3)) {
                    Color.rgb((bgR / bgN).toInt(), (bgG / bgN).toInt(), (bgB / bgN).toInt())
                } else {
                    Color.rgb(Color.red(ring), Color.green(ring), Color.blue(ring))
                }
                // Text: average of the pixels farthest from the background
                // (top quarter by color distance). This keeps yellow-on-black,
                // white-on-blue or black-on-beige combinations.
                val sorted = samples.sortedByDescending { colorDistance(it, bgEstimate) }
                val take = (sorted.size / 4).coerceAtLeast(1)
                var tR = 0L; var tG = 0L; var tB = 0L; var tN = 0
                for (i in 0 until take) {
                    val p = sorted[i]
                    if (colorDistance(p, bgEstimate) < 55) continue
                    tR += Color.red(p); tG += Color.green(p); tB += Color.blue(p); tN++
                }
                val candidate = if (tN > 0) {
                    Color.rgb((tR / tN).toInt(), (tG / tN).toInt(), (tB / tN).toInt())
                } else {
                    if (colorLuminance(bgEstimate) > 140) Color.BLACK else Color.WHITE
                }
                // Safe fallback: if the pair lacks contrast, use black or white.
                textEstimate = if (contrastRatio(candidate, bgEstimate) >= 3.0) {
                    candidate
                } else {
                    if (colorLuminance(bgEstimate) > 140) Color.BLACK else Color.WHITE
                }
            }

            val bgColor = if (adaptBg) {
                // Fully opaque cover so the original glyphs do not bleed through.
                Color.argb(255, Color.red(bgEstimate), Color.green(bgEstimate), Color.blue(bgEstimate))
            } else {
                Color.argb(255, 16, 18, 22)
            }
            val textColor = if (adaptText) {
                textEstimate
            } else {
                if (colorLuminance(bgColor) > 140) Color.BLACK else Color.WHITE
            }
            Pair(bgColor, textColor)
        }
    }

    private fun colorDistance(a: Int, b: Int): Int {
        val dr = Color.red(a) - Color.red(b)
        val dg = Color.green(a) - Color.green(b)
        val db = Color.blue(a) - Color.blue(b)
        return kotlin.math.sqrt((dr * dr + dg * dg + db * db).toDouble()).toInt()
    }

    /** WCAG relative-luminance contrast ratio, in [1.0, 21.0]. */
    private fun contrastRatio(a: Int, b: Int): Double {
        fun rel(c: Int): Double {
            fun lin(v: Int): Double {
                val s = v / 255.0
                return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
            }
            return 0.2126 * lin(Color.red(c)) + 0.7152 * lin(Color.green(c)) + 0.0722 * lin(Color.blue(c))
        }
        val l1 = rel(a); val l2 = rel(b)
        val hi = kotlin.math.max(l1, l2); val lo = kotlin.math.min(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun colorLuminance(color: Int): Double {
        return 0.299 * Color.red(color) +
            0.587 * Color.green(color) +
            0.114 * Color.blue(color)
    }

    private fun averageColor(
        bitmap: Bitmap, l: Int, t: Int, r: Int, b: Int,
        excludeInner: Rect? = null
    ): Int {
        val left = l.coerceIn(0, bitmap.width - 1)
        val top = t.coerceIn(0, bitmap.height - 1)
        val right = r.coerceIn(left + 1, bitmap.width)
        val bottom = b.coerceIn(top + 1, bitmap.height)
        var rSum = 0L; var gSum = 0L; var bSum = 0L; var count = 0
        for (y in top until bottom step 4) {
            for (x in left until right step 4) {
                if (excludeInner != null && excludeInner.contains(x, y)) continue
                val pixel = bitmap[x, y]
                rSum += Color.red(pixel)
                gSum += Color.green(pixel)
                bSum += Color.blue(pixel)
                count++
            }
        }
        if (count == 0) return Color.argb(224, 0, 0, 0)
        return Color.argb(224,
            (rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
    }

    data class OcrPipelineResult(
        val ocrResult: OcrManager.OcrResult,
        val dedupKey: String,
        val cropLeft: Int, val cropTop: Int,
        val screenshotW: Int, val screenshotH: Int,
        /** The OCR crop's size ([computeOcrCrop]), so an overlay can keep its
         *  boxes' growth inside the region that was read. Appended after the
         *  fields callers destructure positionally. */
        val cropWidth: Int, val cropHeight: Int,
        /** The reader's translations of [ocrResult]'s groups, keyed by group
         *  index ([FrameReading.translations]); null when the reader only
         *  reads, as the device reader does. Whoever drops a non-null one
         *  without awaiting it cancels it. */
        val translations: ReaderTranslations? = null,
    ) {
        /** The capture region in the boxes' own (crop) coordinates. */
        val cropBounds: android.graphics.Rect get() = android.graphics.Rect(0, 0, cropWidth, cropHeight)
    }

    /** What [runOcrPipeline] made of one read: the [result] (null = no text for the
     *  caller to translate) and who read the frame, as the reader reported it
     *  ([FrameReading.attribution]; null when the reader has no engine identity).
     *  The one place the pipeline hands the attribution back, outside [result]
     *  so a read that found no text still names who looked, for the panel's
     *  no-text state. */
    data class OcrPipelineRead(
        val result: OcrPipelineResult?,
        val attribution: ReaderAttribution?,
    )

    /**
     * Compute the OCR input crop bounds for a raw screenshot. Single source of
     * truth for the status-bar clamp — both [runOcrPipeline] (production) and
     * [PlayTranslateAccessibilityService.runDebugCapture] (debug overlay) call
     * this so they exclude the same pixel rows from ML Kit. Callers do their
     * own [createBitmap] afterward to keep recycle ownership local.
     */
    fun computeOcrCrop(
        rawWidth: Int,
        rawHeight: Int,
        activeRegion: RegionEntry,
        statusBarHeight: Int,
    ): Rect {
        val top    = maxOf((rawHeight * activeRegion.top).toInt(), statusBarHeight)
        val left   = (rawWidth  * activeRegion.left).toInt()
        val bottom = (rawHeight * activeRegion.bottom).toInt()
        val right  = (rawWidth  * activeRegion.right).toInt()
        return Rect(left, top, right, bottom)
    }

    /**
     * Crop to active region, read it with [reader], filter source-lang chars.
     * The returned [OcrPipelineRead]'s result is null if no text detected; its
     * attribution names who read the frame either way. Does NOT do dedup,
     * translation, or display; a reader's translations ride along in the
     * result for the caller, and are cancelled here whenever no result
     * carries them.
     *
     * [blackoutRects] (screen coordinates) are filled black in the OCR
     * input after the crop — this app's own chrome on the display (the
     * floating icon, the transient pill, the translation-error pills:
     * [OverlayUiController.ownChromeRects]), resolved by the caller from the
     * frame's stamped [com.yumikata.app.capture.CapturedFrame.includesOwnOverlays]
     * fact. Raw frames of contaminated sources contain that chrome: the
     * icon's compact chevron OCRs as a ‹-class glyph (observed producing
     * overlay boxes, 2026-07-16), and a pill's message is real words. Frames
     * that structurally cannot contain it (clean captures, CLEAN task
     * mirrors) must pass an empty list: filling those rects would eat real
     * game text under them. Pixel fill rather than result-space exclusion so
     * the chrome can never merge into an adjacent real text line and take
     * it down with it.
     *
     * [seedWriter], when non-null, is invoked after [FrameReader.read]
     * with the bitmap that was actually fed to OCR and the result (possibly
     * null) — before the bitmap is recycled. Used to wire [OcrSeedWriter]
     * into the pinhole / live OCR path so we can capture the exact filled
     * bitmap a failing repro produced, including the "recognise returned
     * null" case that wouldn't otherwise be recoverable from a manual
     * capture (manual capture operates on the raw screen with no overlay
     * fills applied). The seed always carries the UNFILTERED result — the
     * engine's true output for that bitmap; [excludeRect] is applied after.
     *
     * [excludeRect], when non-null (screen coordinates), drops every
     * recognized group whose bounds intersect it — the live-start status
     * card may be inside the captured frame (whole-display mirrors,
     * accessibility screenshots), and the app must never OCR its own
     * chrome. Frames are display-sized on both capture paths, so screen →
     * cropped-bitmap mapping is the crop offset alone.
     *
     * [noTextMemo], when non-null, is asked before the read and told after
     * it ([NoTextMemo]): an OCR input identical, byte for byte, to the one
     * the last read of this memo found nothing in, asked the same question,
     * returns that read's answer and never reaches [reader]. The live tiers'
     * reads pass their display's; a one-shot read passes none.
     */
    suspend fun runOcrPipeline(
        raw: Bitmap,
        activeRegion: RegionEntry,
        statusBarHeight: Int,
        reader: FrameReader,
        request: ReadRequest,
        seedWriter: ((Bitmap, OcrManager.OcrResult?) -> Unit)? = null,
        excludeRect: Rect? = null,
        blackoutRects: List<Rect> = emptyList(),
        noTextMemo: NoTextMemo? = null,
    ): OcrPipelineRead {
        val crop = computeOcrCrop(raw.width, raw.height, activeRegion, statusBarHeight)
        val needsCrop = crop.top > 0 || crop.left > 0 || crop.bottom < raw.height || crop.right < raw.width
        var bitmap = if (needsCrop)
            Bitmap.createBitmap(raw, crop.left, crop.top, (crop.right - crop.left).coerceAtLeast(1), (crop.bottom - crop.top).coerceAtLeast(1))
        else raw
        if (blackoutRects.isNotEmpty()) {
            // In-place only into the pipeline-owned crop copy. When the crop
            // was a no-op, `bitmap` IS the caller-owned frame — reused after
            // this call as the untouched screen image — so the fill must land
            // on a copy no matter how mutable the frame is.
            val blacked = blackoutRects(
                bitmap, crop.left, crop.top, blackoutRects,
                allowInPlace = bitmap !== raw,
            )
            if (blacked !== bitmap) {
                // The helper copied. Retire the superseded crop copy; never
                // the caller-owned raw.
                if (bitmap !== raw) bitmap.recycle()
                bitmap = blacked
            }
        }

        val exCropped = excludeRect?.let { Rect(it).apply { offset(-crop.left, -crop.top) } }
        val asked = NoTextMemo.Asked.of(reader, request, exCropped)
        try {
            // The same input, asked the same question, already came back
            // with nothing: that answer again, and no read.
            noTextMemo?.recall(bitmap, asked)?.let { return OcrPipelineRead(result = null, it) }
            val reading = reader.read(bitmap, request)
            seedWriter?.invoke(bitmap, reading.ocr)

            var ocrResult = reading.ocr
            var translations = reading.translations
            if (exCropped != null && ocrResult != null) {
                val kept = dropGroupsIntersecting(ocrResult, exCropped)
                // Dropping groups re-indexes the rest, so translations keyed by the
                // reader's group ids no longer line up with them: the caller
                // translates locally instead. The live startup card is the only
                // source of excludeRect, so this is a read made through the cloud
                // while the card was up: a reconciler-tier or pinhole-tier cycle,
                // or a press-and-hold during a live session.
                if (kept !== ocrResult && translations != null) {
                    translations.cancel()
                    translations = null
                }
                ocrResult = kept
            }
            val sourceLang = SourceLanguageProfiles[request.sourceLangId].translationCode
            val dedupKey = ocrResult?.fullText
                ?.filter { c -> OcrManager.isSourceLangChar(c, sourceLang) }
                .orEmpty()
            if (ocrResult == null || dedupKey.isEmpty()) {
                // Nothing for the caller to translate: the translations have no taker.
                translations?.cancel()
                // Remembered only as the answer of the reader that was asked,
                // by a reader that looked: a fallback's reading is another
                // reader's (the cloud is asked again next time), and a
                // reading with no attribution is the empty engine's, which
                // read nothing.
                val answeredBy = reading.attribution
                if (answeredBy != null && !reading.fromFallback) {
                    noTextMemo?.remember(bitmap, asked, answeredBy)
                }
                return OcrPipelineRead(result = null, reading.attribution)
            }
            // Text: nothing to remember, and what was remembered is not
            // this display's last read any more.
            noTextMemo?.forget()

            val result = OcrPipelineResult(
                ocrResult, dedupKey, crop.left, crop.top, raw.width, raw.height,
                cropWidth = crop.width(), cropHeight = crop.height(),
                translations = translations,
            )
            return OcrPipelineRead(result, reading.attribution)
        } finally {
            // Always clean up the crop (NOT raw — caller manages that)
            if (bitmap !== raw && !bitmap.isRecycled) bitmap.recycle()
        }
    }

    /** Opaque fill for the floating icon's window rect in OCR input — a
     *  solid rect produces no recognizer output, unlike the chevron glyph. */
    private val iconBlackoutPaint = Paint().apply { color = Color.BLACK }

    /**
     * Black out [iconRect] (screen coordinates) in [bitmap], whose (0,0)
     * sits at ([cropLeft], [cropTop]) in screen space. Returns [bitmap]
     * untouched when the rect misses it entirely; otherwise a bitmap with
     * the region filled black.
     *
     * [allowInPlace] is the OWNERSHIP declaration, not an optimization
     * flag: pass true only for a bitmap the call site owns outright and
     * discards after OCR (a crop copy, a pre-fill copy). Pass false for
     * anything that outlives the OCR call — above all a captured frame,
     * which downstream code reuses as the untouched screen image (cache
     * saves, cleanRef baselines, pinhole checks; 2026-07-16 adversarial
     * finding: both capture backends serve MUTABLE frames, so a
     * mutability test alone draws straight into them on no-op crops).
     * With false — or an immutable bitmap — the fill lands on a mutable
     * copy. NEVER recycles the input, even when it copies: the caller
     * owns both bitmaps and reconciles (the original 7ad22ff5 helper
     * recycled inside, which entangled ownership with the crop logic).
     */
    fun blackoutFloatingIcon(
        bitmap: Bitmap,
        cropLeft: Int,
        cropTop: Int,
        iconRect: Rect,
        allowInPlace: Boolean,
    ): Bitmap {
        val left = (iconRect.left - cropLeft).coerceAtLeast(0)
        val top = (iconRect.top - cropTop).coerceAtLeast(0)
        val right = (iconRect.right - cropLeft).coerceAtMost(bitmap.width)
        val bottom = (iconRect.bottom - cropTop).coerceAtMost(bitmap.height)
        if (left >= right || top >= bottom) return bitmap
        val out = if (allowInPlace && bitmap.isMutable) bitmap
            else bitmap.copy(bitmap.config ?: Bitmap.Config.ARGB_8888, true)
        Canvas(out).drawRect(
            left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(),
            iconBlackoutPaint,
        )
        return out
    }

    /**
     * [blackoutFloatingIcon] for every rect in [rects], with the same
     * ownership contract: [allowInPlace] declares the caller owns [bitmap]
     * outright, and holds for the FIRST draw only; once the helper has
     * copied, the copy is ours and later rects draw into it. Returns
     * [bitmap] itself when no rect touches it. Never recycles anything.
     */
    fun blackoutRects(
        bitmap: Bitmap,
        cropLeft: Int,
        cropTop: Int,
        rects: List<Rect>,
        allowInPlace: Boolean,
    ): Bitmap {
        var out = bitmap
        var inPlace = allowInPlace
        for (rect in rects) {
            val next = blackoutFloatingIcon(out, cropLeft, cropTop, rect, allowInPlace = inPlace)
            if (next !== out) {
                out = next
                inPlace = true
            }
        }
        return out
    }

    /**
     * A copy of [result] without the groups whose TEXT intersects [exclude]
     * (cropped-bitmap coordinates), or null when nothing survives. The
     * intersection is judged per LINE, not on the group's bounding box: a
     * full-width dialogue group whose bbox merely passes under the excluded
     * rect must not be discarded when none of its actual lines touches it
     * (review finding — bbox-level exclusion over-drops real game text).
     * Groups without line detail fall back to the bbox test. The derived
     * projections are rebuilt the way [OcrManager] builds them —
     * [OcrManager.OcrResult.fullText] as the space-joined group texts,
     * segments via [TextSegments.ofGroupTexts] — and every surviving line's
     * baked-in groupIndex is re-pointed at its group's new position.
     * debugBoxes are left untouched: showing the dropped region's boxes in
     * the debug overlay is a feature, not a leak.
     */
    private fun dropGroupsIntersecting(
        result: OcrManager.OcrResult,
        exclude: Rect,
    ): OcrManager.OcrResult? {
        val kept = result.groups.filter { group ->
            val hit = if (group.lines.isNotEmpty()) {
                group.lines.any { Rect.intersects(it.bounds, exclude) }
            } else {
                Rect.intersects(group.bounds, exclude)
            }
            !hit
        }
        if (kept.size == result.groups.size) return result
        if (kept.isEmpty()) return null
        val reindexed = kept.mapIndexed { gi, group ->
            group.copy(lines = group.lines.map { it.copy(groupIndex = gi) })
        }
        return result.copy(
            fullText = reindexed.joinToString(" ") { it.text }.trim(),
            segments = TextSegments.ofGroupTexts(reindexed.map { it.text }),
            groups = reindexed,
        )
    }

    // ── Placeholder boxes + translation (shared by live overlay modes) ─────

    /**
     * Build placeholder [TextBox]es with empty [TextBox.translatedText]
     * (skeleton indicators). Instant, no network — background/text colors are
     * sampled from [raw] at each group's bounds (offset by [left]/[top] crop).
     *
     * Used by [ReconcilerLiveMode]; [PinholeOverlayMode] keeps its own
     * private copy so the legacy tier stays byte-identical. Service-free by
     * design (pure box building).
     */
    internal fun buildPlaceholderBoxes(
        texts: List<String>, bounds: List<Rect>, lineCounts: List<Int>,
        raw: Bitmap, left: Int, top: Int,
        orientations: List<TextOrientation> = emptyList(),
        alignments: List<TextAlignment> = emptyList(),
        confidences: List<Pair<Float, Float>> = emptyList(),
        /** Per-box (angleDeg, orientedWidth, orientedHeight); zeros when upright. */
        slants: List<Triple<Float, Float, Float>> = emptyList(),
        /** Per-box drawn rect ([TextBox.drawBounds]); the matched rect when absent. */
        drawBounds: List<Rect> = emptyList(),
    ): List<TextBox> {
        val colorScale = 4
        val colorRef = raw.scale(raw.width / colorScale, raw.height / colorScale, false)
        val colors: List<Pair<Int, Int>>
        try {
            colors = sampleGroupColors(colorRef, bounds, left, top, colorScale)
        } finally {
            colorRef.recycle()
        }
        return bounds.mapIndexed { idx, rect ->
            val (bg, tc) = colors.getOrElse(idx) { Pair(Color.argb(224, 0, 0, 0), Color.WHITE) }
            val orient = orientations.getOrElse(idx) { TextOrientation.HORIZONTAL }
            val align = alignments.getOrElse(idx) { TextAlignment.LEFT }
            val (cMin, cMean) = confidences.getOrElse(idx) { -1f to -1f }
            val (ang, ow, oh) = slants.getOrElse(idx) { Triple(0f, 0f, 0f) }
            TextBox("", rect, bg, tc, lineCounts.getOrElse(idx) { 1 },
                sourceText = texts.getOrElse(idx) { "" }, orientation = orient, alignment = align,
                angleDeg = ang, orientedWidth = ow, orientedHeight = oh,
                sourceConfMin = cMin, sourceConfMean = cMean,
                drawBounds = drawBounds.getOrElse(idx) { rect })
        }
    }

    /**
     * Translate [texts] (cache-first) and return [placeholders] with filled
     * [TextBox.translatedText]. Only cache misses hit [service]'s translator.
     *
     * [reader]: a reader's translations keyed by position in [texts]
     * ([readerForRegions] on the reconciler tier, [readerForFarGroups] on the
     * pinhole tier), handed to one [CaptureService.translateGroupsSeparately]
     * call, which waits for them only when a position the cache has no entry
     * for can still take one: a position the reader names takes its text
     * over a cache entry, and every position it does not name (a typewriter
     * prefix, a pinhole far group coalesced from two groups, a group the
     * reader left untranslated, one the call did not wait for) goes through
     * the cache and the waterfall in the same call.
     *
     * [onProgress] gets each delivery the reader makes while it is awaited:
     * [shown] (what the caller has on screen for these positions, the bare
     * [placeholders] by default) with each position the delivery names
     * replaced by its placeholder filled with the reader's text, a cache fill
     * included. Never called without a wait, nor for the final boxes, which
     * this returns.
     */
    internal suspend fun translatePlaceholders(
        service: CaptureService, placeholders: List<TextBox>, texts: List<String>,
        reader: ReaderTranslations? = null,
        shown: List<TextBox> = placeholders,
        onProgress: (suspend (List<TextBox>) -> Unit)? = null,
    ): List<TextBox> {
        val translations = service.translateGroupsSeparately(
            texts, reader = reader,
            onProgress = onProgress?.let { report ->
                { delivered ->
                    val filled = placeholders.filledFrom(delivered)
                    report(shown.mapIndexed { i, box -> if (delivered.getOrNull(i) != null) filled[i] else box })
                }
            },
        )
        return placeholders.filledFrom(translations)
    }

    // ── Factory ───────────────────────────────────────────────────────────

}

/** Rellena cada caja con su traducción por posición; la lista conserva siempre
 *  su tamaño, porque los modos en vivo emparejan cajas y grupos por índice. */
internal fun List<TextBox>.filledFrom(known: List<GroupTranslation?>): List<TextBox> =
    mapIndexed { i, box ->
        known.getOrNull(i)
            ?.let { box.copy(translatedText = it.text, backendDisplayName = it.backendDisplayName) }
            ?: box
    }
