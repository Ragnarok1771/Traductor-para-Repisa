package com.yumikata.app

import com.yumikata.app.ocr.core.StillThere
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlin.coroutines.EmptyCoroutineContext
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import com.yumikata.app.translation.GroupTranslation
import com.yumikata.app.diagnostics.LiveStats
import com.yumikata.app.language.TextAlignment
import com.yumikata.app.language.TextOrientation
import com.yumikata.app.model.TextSegments
import com.yumikata.app.language.SourceLanguageProfiles
import com.yumikata.app.ocr.FrameReader
import com.yumikata.app.ocr.FrameReading
import com.yumikata.app.ocr.ReadRequest
import com.yumikata.app.ocr.ReaderAttribution
import com.yumikata.app.ui.TextBox
import androidx.core.graphics.createBitmap

/**
 * Pure, stateless functions for building overlay boxes, sampling colors, and
 * dedup comparison. No Android Service dependency — all inputs as parameters.
 */
object OverlayToolkit {

    // ── Constants ─────────────────────────────────────────────────────────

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

    // ── Color sampling ────────────────────────────────────────────────────

    /** Lo que el juego pinta detrás y delante de un texto. [patch]: el fondo no es liso y así cambia
     *  alrededor, en dos filas (encima y debajo) de [PATCH_COLUMNS] colores. */
    data class Ink(val background: Int, val text: Int, val patch: List<Int>? = null, val scenery: Boolean = false)

    const val PATCH_COLUMNS = 8

    /**
     * Los colores de cada texto, leídos a tamaño real justo en el borde de su caja: un anillo más
     * ancho mezclaría el botón con lo que tiene al lado y el recuadro quedaría de otro color.
     */
    fun sampleGroupColors(raw: Bitmap, groupBounds: List<Rect>, cropLeft: Int, cropTop: Int): List<Ink> = groupBounds.map { bounds ->
        val area = Rect(bounds).apply { offset(cropLeft, cropTop) }
        if (!area.intersect(0, 0, raw.width, raw.height)) return@map Ink(Color.BLACK, Color.WHITE)
        val edge = Rect(area).apply { inset(-3, -3); intersect(0, 0, raw.width, raw.height) }
        val w = edge.width()
        val px = IntArray(w * edge.height()).also { raw.getPixels(it, 0, w, edge.left, edge.top, w, edge.height()) }
        val band = ArrayList<Int>()
        val inner = ArrayList<Int>()
        val step = maxOf(1, kotlin.math.sqrt(px.size / 4096.0).toInt())
        for (y in 0 until edge.height()) for (x in 0 until w) {
            val outside = y < 5 || x < 5 || y >= edge.height() - 5 || x >= w - 5
            if (outside && (x + y) % 2 == 0) band += px[y * w + x]
            else if (!outside && x % step == 0 && y % step == 0) inner += px[y * w + x]
        }
        val common = dominant(band)
        val flat = common != null
        if (!flat) {
            // Sobre el escenario, el color que más se repite dentro de la caja es el relleno de la letra
            // (el contorno ocupa menos); el fondo se oscurece o aclara lo justo para que se lea.
            val fill = average(largestBin(inner.ifEmpty { band }))
            val mean = average(band)
            val away = if (colorLuminance(fill) > 110) Color.BLACK else Color.WHITE
            val back = (0..8).map { androidx.core.graphics.ColorUtils.blendARGB(mean, away, it / 10f) }
                .let { tones -> tones.firstOrNull { contrastRatio(fill, it) >= 4.5 } ?: tones.last() }
            return@map Ink(back, fill, null, scenery = true)
        }
        val background = common!!
        // La letra: el cuarto de píxeles que más se aleja del fondo.
        val far = (inner.ifEmpty { band }).sortedByDescending { colorDistance(it, background) }
        val ink = far.take((far.size / 4).coerceAtLeast(1)).filter { colorDistance(it, background) >= 55 }
        val plain = if (colorLuminance(background) > 140) Color.BLACK else Color.WHITE
        val text = if (ink.isEmpty()) plain else average(ink).takeIf { contrastRatio(it, background) >= 3.0 } ?: plain
        Ink(background, text, patchAround(px, w, edge.height(), background, text))
    }

    private fun largestBin(px: List<Int>): List<Int> =
        px.groupBy { (it shr 20 and 0xF shl 8) or (it shr 12 and 0xF shl 4) or (it shr 4 and 0xF) }.values.maxByOrNull { it.size }.orEmpty()

    /** El color de fondo que ocupa la mayor parte de [px], o nulo si el fondo tiene dibujo. */
    private fun dominant(px: List<Int>): Int? {
        val seed = average(largestBin(px))
        val near = px.filter { colorDistance(it, seed) < 40 }
        return if (near.size >= 0.45f * px.size) average(near) else null
    }

    /** Los colores de encima y de debajo del texto, por tramos; nulo si son uno solo o estorbarían al leer. */
    private fun patchAround(px: IntArray, w: Int, h: Int, background: Int, text: Int): List<Int>? {
        if (w < 2 * PATCH_COLUMNS || h < 8) return null
        val colors = listOf(0, h - 4).flatMap { top ->
            (0 until PATCH_COLUMNS).map { c ->
                val cell = (top until top + 4).flatMap { y -> (c * w / PATCH_COLUMNS until (c + 1) * w / PATCH_COLUMNS).map { px[y * w + it] } }
                val own = cell.filter { colorDistance(it, background) < 60 }
                if (own.size < cell.size / 4) background else average(own)
            }
        }
        val changes = colors.maxOf { colorDistance(it, background) }
        return colors.takeIf { changes > 10 && it.all { c -> contrastRatio(c, text) >= 2.5 } }
    }

    private fun average(px: Collection<Int>): Int {
        var r = 0L; var g = 0L; var b = 0L
        for (p in px) { r += Color.red(p); g += Color.green(p); b += Color.blue(p) }
        val n = px.size.coerceAtLeast(1)
        return Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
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

    data class OcrPipelineResult(
        val ocrResult: OcrManager.OcrResult,
        val dedupKey: String,
        val cropLeft: Int, val cropTop: Int,
        val screenshotW: Int, val screenshotH: Int,
        /** The OCR crop's size ([computeOcrCrop]), so an overlay can keep its
         *  boxes' growth inside the region that was read. Appended after the
         *  fields callers destructure positionally. */
        val cropWidth: Int, val cropHeight: Int,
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
        /** El aviso de inicio tapaba parte de la pantalla: queda por leer lo que hubiera debajo. */
        val underCard: Boolean = false,
    ) {
        /** Dónde hay texto, también el que no se traduce, en la captura de la que se recortó [crop]. */
        fun textsAt(crop: Rect): List<Rect> = result?.ocrResult?.let { r -> r.groups.map { it.bounds } + r.keptBounds }.orEmpty()
            .map { Rect(it).apply { offset(crop.left, crop.top) } }
    }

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
        // Una región entera bajo la barra de estado se queda sin alto, no del revés.
        val bottom = maxOf((rawHeight * activeRegion.bottom).toInt(), top)
        val right  = (rawWidth  * activeRegion.right).toInt()
        return Rect(left, top, right, bottom)
    }

    /**
     * Crop to active region, read it with [reader], filter source-lang chars.
     * The returned [OcrPipelineRead]'s result is null if no text detected; its
     * attribution names who read the frame either way. Does NOT do dedup,
     * translation, or display.
     *
     * Raw frames of contaminated sources contain that chrome: the icon's compact chevron OCRs as a
     * ‹-class glyph (observed producing overlay boxes, 2026-07-16), and a pill's message is real words.
     * Frames that structurally cannot contain it (clean captures, CLEAN task mirrors) must pass an empty
     * list: filling those rects would eat real game text under them. Pixel fill rather than result-space
     * exclusion so the chrome can never merge into an adjacent real text line and take it down with it.
     *
     * [excludeRect], when non-null (screen coordinates), drops every
     * recognized group whose bounds intersect it — the live-start status
     * card may be inside the captured frame (whole-display mirrors,
     * accessibility screenshots), and the app must never OCR its own
     * chrome. Frames are display-sized on both capture paths, so screen →
     * cropped-bitmap mapping is the crop offset alone.
     */
    suspend fun runOcrPipeline(
        raw: Bitmap,
        activeRegion: RegionEntry,
        statusBarHeight: Int,
        reader: FrameReader,
        request: ReadRequest,
        excludeRect: Rect? = null,
        blackoutRects: List<Rect> = emptyList(),
        /** Regiones activas y excluidas, en coordenadas de [raw]. */
        zones: List<Rect> = emptyList(),
        excluded: List<Rect> = emptyList(),
        /** Leer solo estas zonas de [raw]; nulo, todo. */
        only: List<Rect>? = null,
    ): OcrPipelineRead {
        val started = SystemClock.uptimeMillis()
        val crop = computeOcrCrop(raw.width, raw.height, activeRegion, statusBarHeight)
        val hidden = blackoutRects + excluded + Zones.outside(zones, crop)
        val needsCrop = crop.top > 0 || crop.left > 0 || crop.bottom < raw.height || crop.right < raw.width
        var bitmap = if (needsCrop)
            Bitmap.createBitmap(raw, crop.left, crop.top, (crop.right - crop.left).coerceAtLeast(1), (crop.bottom - crop.top).coerceAtLeast(1))
        else raw
        if (hidden.isNotEmpty()) {
            // In-place only into the pipeline-owned crop copy. When the crop
            // was a no-op, `bitmap` IS the caller-owned frame — reused after
            // this call as the untouched screen image — so the fill must land
            // on a copy no matter how mutable the frame is.
            val blacked = blackoutRects(
                bitmap, crop.left, crop.top, hidden,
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
        LiveStats.add(LiveStats.Stage.PREPARE, SystemClock.uptimeMillis() - started)
        try {
            val inCrop = zones.map { Rect(it).apply { offset(-crop.left, -crop.top) } }
                .filter { it.intersect(0, 0, bitmap.width, bitmap.height) }
            val reading = withContext(currentCoroutineContext()[StillThere]?.at(crop.left, crop.top) ?: EmptyCoroutineContext) {
                readZones(bitmap, only?.map { Rect(it).apply { offset(-crop.left, -crop.top) } }, inCrop, reader, request)
            }

            var ocrResult = reading.ocr
            if (exCropped != null && ocrResult != null) {
                ocrResult = dropGroupsIntersecting(ocrResult, exCropped)
            }
            val sourceLang = SourceLanguageProfiles[request.sourceLangId].translationCode
            ocrResult = ocrResult?.let {
                // Un recuadro tampoco puede crecer encima de lo excluido.
                val excludedInCrop = excluded.map { r -> Rect(r).apply { offset(-crop.left, -crop.top) } }
                it.copy(groups = SourceLayout.align(it.groups, bitmap), keptBounds = it.keptBounds + excludedInCrop)
            }
            val dedupKey = ocrResult?.fullText
                ?.filter { c -> OcrManager.isSourceLangChar(c, sourceLang) }
                .orEmpty()
            if (ocrResult == null || dedupKey.isEmpty()) {
                return OcrPipelineRead(result = null, reading.attribution)
            }
            val result = OcrPipelineResult(
                ocrResult, dedupKey, crop.left, crop.top, raw.width, raw.height,
                cropWidth = crop.width(), cropHeight = crop.height(),
            )
            return OcrPipelineRead(result, reading.attribution)
        } finally {
            // Always clean up the crop (NOT raw — caller manages that)
            if (bitmap !== raw && !bitmap.isRecycled) bitmap.recycle()
        }
    }

    /** Una lectura, o una por cada grupo de regiones alejadas ([Zones.reads]). */
    private suspend fun readZones(
        bitmap: Bitmap, only: List<Rect>?, zones: List<Rect>, reader: FrameReader, request: ReadRequest,
    ): FrameReading {
        val reads = only ?: Zones.reads(zones)
        if (only == null && reads.size < 2) return reader.read(bitmap, request)
        val parts = ArrayList<Pair<Rect, OcrManager.OcrResult>>()
        var attribution: ReaderAttribution? = null
        for (at in reads) {
            val piece = Bitmap.createBitmap(bitmap, at.left, at.top, at.width(), at.height())
            try {
                val reading = withContext(currentCoroutineContext()[StillThere]?.at(at.left, at.top) ?: EmptyCoroutineContext) { reader.read(piece, request) }
                attribution = attribution ?: reading.attribution
                reading.ocr?.let { parts += at to it }
            } finally {
                piece.recycle()
            }
        }
        return FrameReading(Zones.merge(parts), attribution)
    }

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
     * Shared by every mode that paints. Service-free by design (pure box
     * building).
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
        val started = SystemClock.uptimeMillis()
        val colors = sampleGroupColors(raw, bounds, left, top)
        return bounds.mapIndexed { idx, rect ->
            val (bg, tc, patch, scenery) = colors[idx]
            val orient = orientations.getOrElse(idx) { TextOrientation.HORIZONTAL }
            val align = alignments.getOrElse(idx) { TextAlignment.LEFT }
            val (cMin, cMean) = confidences.getOrElse(idx) { -1f to -1f }
            val (ang, ow, oh) = slants.getOrElse(idx) { Triple(0f, 0f, 0f) }
            TextBox("", rect, bg, tc, lineCounts.getOrElse(idx) { 1 },
                sourceText = texts.getOrElse(idx) { "" }, orientation = orient, alignment = align,
                angleDeg = ang, orientedWidth = ow, orientedHeight = oh,
                sourceConfMin = cMin, sourceConfMean = cMean,
                drawBounds = drawBounds.getOrElse(idx) { rect }, bgPatch = patch)
                .measuredOn(raw, left, top, scenery)
        }.also { LiveStats.add(LiveStats.Stage.COLORS, SystemClock.uptimeMillis() - started) }
    }

    /** La caja con las medidas de las letras originales y el sitio libre a su alrededor. */
    private fun TextBox.measuredOn(raw: Bitmap, left: Int, top: Int, scenery: Boolean): TextBox {
        if (orientation == TextOrientation.VERTICAL || angleDeg != 0f) return this
        val area = Rect(drawBounds).apply { offset(left, top) }
        val text = Rect(bounds).apply { offset(left, top) }
        // Sobre el escenario no hay fondo liso que medir: se deja crecer un poco hacia los lados.
        val free = if (scenery) maxOf(area.width() / 5, area.height() * 3 / 2).let { Rect(it, 0, it, 0) }
        else SourceLayout.freeSpace(raw, area, bgColor, Rect(0, 0, raw.width, raw.height))
        // Lo que estaba centrado crece igual hacia los dos lados.
        if (alignment == TextAlignment.CENTER) minOf(free.left, free.right).let { free.left = it; free.right = it }
        val glyph = SourceLayout.glyphs(raw, text, lineCount, bgColor, textColor)
        return copy(glyphHeight = glyph.height, bold = glyph.bold, freeSpace = free)
    }

    /** [placeholders] ya traducidas; ver [translateAsReady]. Solo lo que no está en la caché llega al motor. */
    internal suspend fun translatePlaceholders(
        service: CaptureService, placeholders: List<TextBox>,
        everyMs: Long, moved: suspend (List<TextBox>) -> List<Boolean>, show: suspend (List<TextBox>) -> Unit,
    ): List<TextBox>? = translateAsReady(
        placeholders, service.cachedTranslations(placeholders.map { it.sourceText }),
        translate = { service.translator.translateGroupsSeparately(listOf(it)).single() },
        everyMs, moved, show,
    )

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
