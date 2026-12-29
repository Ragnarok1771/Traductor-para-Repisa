package com.yumikata.app.ui

import com.yumikata.app.diagnostics.LiveStats
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.graphics.ColorFilter
import android.graphics.BitmapShader
import android.graphics.Shader
import android.graphics.PixelFormat
import android.graphics.Matrix
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.Layout
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.isEmpty
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import com.yumikata.app.OcrManager
import com.yumikata.app.PinholeCalibration
import com.yumikata.app.Prefs
import com.yumikata.app.R
import com.yumikata.app.filter.GameTerms
import com.yumikata.app.language.TextAlignment
import com.yumikata.app.language.TextOrientation
import androidx.core.graphics.createBitmap
import java.text.BreakIterator
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The substrings of [text] between consecutive legal line-break opportunities, per
 * [BreakIterator.getLineInstance] — the runs the layout can't split across lines. Trailing
 * break-whitespace is stripped and blank runs dropped. Script-aware: words for whitespace
 * languages, single characters for CJK, dictionary segments for Thai — so a no-space sentence is
 * many small runs, never one giant token. Used to size text so an unbreakable run never overflows
 * its line. `internal` for unit testing.
 */
internal fun lineBreakRuns(text: String): List<String> {
    if (text.isBlank()) return emptyList()
    val iter = BreakIterator.getLineInstance()
    iter.setText(text)
    val runs = ArrayList<String>()
    var start = iter.first()
    var end = iter.next()
    while (end != BreakIterator.DONE) {
        val run = text.substring(start, end).trimEnd()
        if (run.isNotEmpty()) runs.add(run)
        start = end
        end = iter.next()
    }
    return runs
}

/**
 * Transparent overlay that positions auto-sizing TextViews inside bounding
 * boxes on the game screen during live mode. Each box corresponds to an OCR
 * text group and is filled with a semi-transparent background so the
 * translated text is readable over game graphics. Font size auto-scales
 * via Android's built-in [TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration].
 *
 * Cada caja llega ya traducida y se queda donde se dibujó mientras no cambie
 * ([drawn]); las que lleguen sin traducir no se dibujan.
 *
 * @param pinholeMode Fixed at construction. When true, [dispatchDraw] punches
 *   pinhole holes through all children and [rebuildChildren] forces translation-
 *   box child backgrounds to full opacity so [PinholeOverlayMode]'s change-
 *   detection math (`predicted = clean_ref * 0.5 + overlay_rendered * 0.5` at
 *   pinhole pixels) holds. Pinhole mode cannot be toggled on an existing
 *   view — creating a new view is required, which matches the lifecycle
 *   anyway since each live-mode class tears down and recreates the overlay
 *   on start/stop.
 * @param maskAlpha The per-pixel alpha byte written at pinhole positions in
 *   the DST_OUT mask bitmap. Defaults to [PinholeCalibration.MASK_ALPHA]
 *   (0x80 → 50% blend at pinhole positions when window α=1.0). On the
 *   MediaProjection backend, where the window must run at reduced α to
 *   satisfy the QTI BSP visual clamp and AOSP touch-passthrough rule,
 *   `OverlayUiController` passes a compensated value computed from the
 *   window α so the *effective* pinhole α is still 0.5 — preserving the
 *   `PinholeCheck.judge` math without changing the detection thresholds.
 */
class TranslationOverlayView(
    context: Context,
    val pinholeMode: Boolean = false,
    private val maskAlpha: Int = PinholeCalibration.MASK_ALPHA,
    /** Marks this view as the touchable one-shot variant (MediaProjection
     *  only). Tracked here so [OverlayUiController.showTranslationOverlay]'s
     *  reuse check can refuse to reuse a non-touchable live overlay for a
     *  touchable one-shot (or vice versa) — the window flags + tap listener
     *  are fixed at construction. */
    val oneShot: Boolean = false,
    /** Compensate for the MediaProjection BSP alpha clamp: when the
     *  hosting window's effective α is fixed at ~0.8 regardless of what we
     *  request, push the sampled bgColor away from the sampled textColor
     *  along the luminance axis so the text retains readable contrast
     *  against the composited overlay. False on accessibility (where α=1.0
     *  actually renders) and in any cell where the overlay composites at
     *  full opacity. */
    private val boostContrast: Boolean = false,
    /** The user settings this view renders with (target script, the grow
     *  pref, the minimum text size). Public so [OverlayUiController]'s
     *  view-reuse guard can compare it: it derives from user-mutable prefs, so
     *  a change must force a fresh view (a ctor val can't be refreshed by
     *  [setBoxes]). */
    var renderConfig: OverlayRenderConfig = OverlayRenderConfig.DEFAULT,
    /** When non-null, this overlay handles its own dismissal. ACTION_DOWN
     *  touches dismiss immediately (race-safe against the hold-release
     *  callback and second-finger taps during a hold), and TalkBack's
     *  performClick dispatches to the same path so the overlay is
     *  reachable with the screen reader on. */
    private val onDismiss: (() -> Unit)? = null,
) : FrameLayout(context) {

    // Dismisses on ACTION_DOWN (race-safe — see the [onDismiss] kdoc).
    // That's deliberately not a "click" (DOWN→UP without movement), so
    // there's nothing to route through performClick from onTouchEvent; the
    // performClick override below is the TalkBack entry point and goes
    // through the same handleDismiss().
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (onDismiss != null && event.actionMasked == MotionEvent.ACTION_DOWN) {
            handleDismiss()
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        handleDismiss()
        return true
    }

    private fun handleDismiss() {
        onDismiss?.invoke()
    }

    init {
        clipChildren = false
        clipToPadding = false
        // Every child of this view is placed in CAPTURE-BITMAP pixels mapped to the display — a
        // physical coordinate space that must never mirror. Left to inherit, it would:
        // ViewRootImpl stamps the window configuration's layout direction onto any root whose own
        // direction is INHERIT (performTraversals), so an Arabic system locale silently turns this
        // FrameLayout RTL. FrameLayout's DEFAULT_CHILD_GRAVITY is TOP|START, which resolves to
        // RIGHT there and computes childLeft as `parentRight - width` — DISCARDING leftMargin,
        // while topMargin (no relative bit) still applies. Pinning the container is deliberate
        // over per-site absolute gravity: this is a pure geometry surface with no localized
        // chrome, so one pin covers every render mode, including ones added later. Text direction
        // is NOT affected — it resolves independently from content (TEXT_DIRECTION_FIRST_STRONG),
        // so an Arabic translation still lays out as an RTL paragraph and stays right-aligned
        // inside its chip.
        layoutDirection = LAYOUT_DIRECTION_LTR
    }

    private val dp = context.resources.displayMetrics.density

    /** The autosize floor. It IS the minimum text size's default, so the
     *  setting's resting value means "overlays as they always were". */
    private val minTextSizeSp = Prefs.OVERLAY_MIN_TEXT_SP_DEFAULT
    private val maxTextSizeSp get() = renderConfig.maxTextSp
    /** Capped autosize ceiling (sp) for GROW boxes — keeps the translation a small, centred
     *  block in the tall on-source background instead of ballooning to fill the column height. */
    private val growMaxTextSizeSp = 18
    /** Small inset so text doesn't touch the edges of the background. */
    private val textMargin get() = (renderConfig.marginDp * dp).toInt()
    /** Bold paint at the legibility floor, used to measure each vertical box's minimum legible
     *  horizontal width (reused across boxes; see [computeMinWidthPx]). */
    private val minWidthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = renderConfig.typeface(context)
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, VerticalTextLayout.MIN_WIDTH_SP, context.resources.displayMetrics
        )
    }

    /** The layout-bearing configuration every translation text child gets, in
     *  one place: pass 4's measurer builds its template through here too, so
     *  what the layout certifies is what the child's autosize lays out. */
    private fun configureTranslationText(tv: android.widget.TextView) {
        tv.typeface = renderConfig.typeface(context)
        // La caja ya sobresale del texto por arriba y por abajo: ahí solo cuenta el margen de más que se elija.
        val vertical = (textMargin - (Prefs.OVERLAY_MARGIN_DEFAULT * dp).toInt()).coerceAtLeast(0)
        tv.setPadding(textMargin, vertical, textMargin, vertical)
        tv.includeFontPadding = false
    }

    private fun spToPx(sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics)

    /** Whether the minimum text size is above the autosize floor: only then
     *  does pass 4 run, and only then do [growthLimits] shape the layout. */
    private val minTextRaised: Boolean
        get() = renderConfig.minTextSp > Prefs.OVERLAY_MIN_TEXT_SP_DEFAULT

    /** Pass 4's measurer: a template child built like this view's translation
     *  children, so what it certifies is what their autosize lays out. Built
     *  once, under the configuration (locale, bold text) current then, and
     *  kept for the view's life: its memo is what makes a live rebuild cheap. */
    private var minTextMeasurer = newMeasurer()
    private fun newMeasurer() = OverlayTextMeasurer(
            OutlinedTextView(context).also(::configureTranslationText),
            stackPadPx = 3f * dp,
            multiColumnStacks = renderConfig.verticalTextTarget,
            typefaceOf = ::typefaceOf,
        )

    private fun typefaceOf(box: TextBox) = renderConfig.typeface(context, box.bold)

    /** Pass 4's inputs for this view, or null at the default minimum (the
     *  layout then stays exactly the historical one). Sizes are the px a
     *  `setTextSize(SP, n)` gives, rounded up, so the settings preview and
     *  the overlay agree. */
    private fun minTextGrowth(boxes: List<TextBox>, limits: GrowthLimits): MinTextGrowth? {
        if (!minTextRaised && boxes.none { it.glyphHeight > 0 }) return null
        return MinTextGrowth(
            targetPx = ceil(spToPx(renderConfig.minTextSp.toFloat())).toInt(),
            floorPx = ceil(spToPx(minTextSizeSp.toFloat())).toInt(),
            measurer = minTextMeasurer,
            limits = limits,
            fitFor = ::fitFor,
        )
    }

    /** Tamaño de letra, en px, con el que [box] mide lo mismo que en el juego; 0 si se desconoce. */
    private fun sourceTextPx(box: TextBox): Int {
        if (box.glyphHeight <= 0) return 0
        val ink = Rect()
        glyphPaint.typeface = typefaceOf(box)
        val sample = box.sourceText.filterNot { it.isWhitespace() }.ifEmpty { "Hg" }
        glyphPaint.getTextBounds(sample, 0, sample.length, ink)
        if (ink.height() <= 0) return 0
        return (box.glyphHeight * height.toFloat() / screenshotH * glyphPaint.textSize / ink.height()).roundToInt()
    }

    /** En automático, el tamaño original es el techo; un tamaño o un mínimo elegidos mandan. */
    private fun fitFor(box: TextBox): BoxFit {
        val chosen = if (minTextRaised) ceil(spToPx(renderConfig.minTextSp.toFloat())).toInt() else 0
        val source = if (box.orientation == TextOrientation.VERTICAL || renderConfig.maxTextSp < AUTO_MAX_SP) 0 else sourceTextPx(box)
        val target = maxOf(chosen, source)
        // Por debajo de la mitad deja de leerse; el texto que ya era diminuto cede menos.
        val floor = maxOf(target / 2, minOf(spToPx(minTextSizeSp.toFloat()).roundToInt(), target * 3 / 4))
        val start = if (box.alignment == TextAlignment.CENTER) 0 else ceil(OverlayLayout.BOX_PADDING_DP * dp - textMargin).toInt() + 3
        return BoxFit(target, floor, oneLine = box.glyphHeight > 0 && box.lineCount == 1, anywhere = minTextRaised, startPx = start)
    }

    /**
     * Los textos que en el juego miden lo mismo (fichas, filas, botones) llevan el mismo tamaño aquí:
     * el de en medio o, si alguno tuvo que encoger, el suyo, sin bajar del 80 % por culpa de otro. Encoger nunca
     * destapa nada, y lo que en el juego ya era algo más pequeño no arrastra a los demás. Las
     * que ya se veían ([fixed]) marcan el tamaño de las nuevas, pero no cambian.
     */
    private fun coherent(boxes: List<TextBox>, resolved: List<ResolvedBox>, fixed: List<Boolean>): List<ResolvedBox> {
        val sizes = resolved.map { it.floorPx }.toMutableList()
        val alike = boxes.indices.filter { sizes[it] != null && boxes[it].glyphHeight > 0 && boxes[it].lineCount == 1 }
            .map { it to fitFor(boxes[it]).targetPx }.sortedByDescending { it.second }
        var from = 0
        while (from < alike.size) {
            var to = from + 1
            // Se corta donde hay un salto, no a una distancia fija: así no depende de un píxel de más.
            while (to < alike.size && alike[to].second * 1.09f >= alike[to - 1].second && alike[to].second * 1.25f >= alike[from].second) to++
            val row = alike.subList(from, to)
            val target = row[row.size / 2].second
            val shrunk = row.mapNotNull { (i, wanted) -> sizes[i]!!.takeIf { it < wanted } }.minOrNull() ?: target
            val shared = minOf(target, maxOf((0.8f * target).toInt(), shrunk))
            for ((i, _) in row) if (!fixed[i]) sizes[i] = minOf(sizes[i]!!, shared)
            from = to
        }
        return resolved.mapIndexed { i, r -> if (r.floorPx == sizes[i]) r else r.copy(floorPx = sizes[i]) }
    }

    /** Cajas cuya traducción no se dibuja: no cabe sin tapar nada o dice lo
     *  mismo que el original. El juego se ve tal cual y el texto va al panel. */
    var undrawn: List<TextBox> = emptyList()
        private set

    private fun isUndrawn(box: TextBox, resolved: ResolvedBox): Boolean {
        if (box.translatedText.isEmpty()) return false
        fun plain(s: String) = s.trim().replace(Regex("\\s+"), " ")
        if (plain(box.translatedText).equals(plain(box.sourceText), ignoreCase = true)) return true
        return box.glyphHeight > 0 && resolved.mode == RenderMode.LEGACY_HORIZONTAL && resolved.floorPx == null
    }

    /** The caller's latest [GrowthLimits] (see [setBoxes]). */
    private var growthLimits: GrowthLimits = GrowthLimits.NONE

    private val glyphPaint = Paint().apply { textSize = 100f }

    private var boxes: List<TextBox> = emptyList()
    private var cropOffsetX = 0
    private var cropOffsetY = 0
    private var screenshotW = 1
    private var screenshotH = 1


    /** Cached full-view pinhole mask bitmap. Created on size change, recycled on detach. */
    private var pinholeMaskBitmap: Bitmap? = null

    private val dstOutPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    }

    /**
     * Show [boxes] (OCR-crop coords, offset by [cropLeft]/[cropTop] into a
     * [screenshotW] x [screenshotH] frame). [growthLimits] bounds where the
     * minimum-text-size pass may grow them. With a raised minimum they are
     * part of the content: new limits on the same boxes rebuild the layout
     * (text the game shows with no box on it, typing out where a neighbour
     * grew, pulls that growth back), and a rebuild that draws the same thing
     * is the cheap case. At the default minimum nothing grows and they are
     * ignored.
     */
    /** Traductor 0.3.0: re-style the CURRENT boxes in place (no OCR, no
     *  translation, no session restart). Used by the live style controls. */
    fun updateRenderConfig(config: OverlayRenderConfig) {
        if (config == renderConfig) return
        renderConfig = config
        drawn = emptyMap()
        minWidthPaint.typeface = config.typeface(context)
        minTextMeasurer = newMeasurer()
        if (width > 0 && height > 0) rebuildChildren()
    }

    fun setBoxes(
        all: List<TextBox>,
        cropLeft: Int, cropTop: Int,
        screenshotW: Int, screenshotH: Int,
        authoritativeBounds: Boolean = false,
        growthLimits: GrowthLimits = GrowthLimits.NONE,
    ) {
        val boxes = all.filter { it.translatedText.isNotEmpty() }
        val limitsChanged = growthLimits != this.growthLimits && (minTextRaised || boxes.any { it.glyphHeight > 0 })
        this.growthLimits = growthLimits

        // Skip everything if content is identical (avoids flash on false-positive recaptures)
        if (!limitsChanged && this.boxes == boxes && cropOffsetX == cropLeft && cropOffsetY == cropTop
            && this.screenshotW == screenshotW && this.screenshotH == screenshotH
        ) return

        val cropSame = cropOffsetX == cropLeft && cropOffsetY == cropTop
            && this.screenshotW == screenshotW && this.screenshotH == screenshotH

        // Fuzzy-match fast path: text/source/orientation/bounds all match within tolerance, so the
        // rendered children are still valid in place. But metadata that boxesMatchFuzzy
        // intentionally ignores — [TextBox.bgColor], [TextBox.textColor], [TextBox.lineCount] —
        // may have changed. Update the stored boxes list either way (so external queries see
        // current metadata), and rebuild only when a visual field actually shifted. The old
        // `dirty`-staleness motivation is gone since dirty boxes live on a separate companion
        // view; this path's boxes list contains only clean boxes. The fuzzy fast path exists for
        // callers whose bounds JITTER per re-OCR (pinhole, one-shot) — without it boxes shiver.
        // One more field defeats the fast path: the DRAWN extension beyond the matched rect
        // ([TextBox.drawBounds] minus [TextBox.bounds], per edge).
        if (!authoritativeBounds && cropSame && OverlayLayout.boxesMatchFuzzy(this.boxes, boxes)) {
            val visualChanged = this.boxes.size == boxes.size &&
                this.boxes.zip(boxes).any { (a, b) ->
                    a.bgColor != b.bgColor ||
                        a.textColor != b.textColor ||
                        a.lineCount != b.lineCount ||
                        !drawExtension(a).contentEquals(drawExtension(b))
                }
            this.boxes = boxes
            if ((visualChanged || limitsChanged) && width > 0 && height > 0) {
                rebuildChildren()
            }
            return
        }

        this.boxes = boxes
        if (!cropSame) drawn = emptyMap()
        cropOffsetX = cropLeft
        cropOffsetY = cropTop
        this.screenshotW = screenshotW
        this.screenshotH = screenshotH
        if (width > 0 && height > 0) {
            rebuildChildren()
        }
    }

    /**
     * How far the drawn rect extends past the matched one on each edge (left, top, right, bottom).
     */
    private fun drawExtension(b: TextBox): IntArray = intArrayOf(
        b.bounds.left - b.drawBounds.left,
        b.bounds.top - b.drawBounds.top,
        b.drawBounds.right - b.bounds.right,
        b.drawBounds.bottom - b.bounds.bottom,
    )

    /** Remove specific boxes by content match (text + bounds). Removes only the
     *  corresponding child views — surviving children stay in place with no rebuild. */
    fun removeBoxesByContent(toRemove: List<TextBox>) {
        if (toRemove.isEmpty()) return
        fun matches(a: TextBox, b: TextBox) = a.translatedText == b.translatedText && a.bounds == b.bounds
        for (i in (childCount - 1) downTo 0) {
            if (i < boxes.size && toRemove.any { matches(boxes[i], it) }) {
                removeViewAt(i)
            }
        }
        boxes = boxes.filter { box -> !toRemove.any { matches(box, it) } }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Avoid the full-screen ARGB allocation (display W × H × 4 bytes — tens of MB on phones,
        // per overlay) for those modes.
        pinholeMaskBitmap?.recycle()
        pinholeMaskBitmap = if (pinholeMode && w > 0 && h > 0) createPinholeMask(w, h) else null
        drawn = emptyMap()
        post { rebuildChildren() }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        pinholeMaskBitmap?.recycle()
        pinholeMaskBitmap = null
    }

    override fun dispatchDraw(canvas: Canvas) {
        val mask = pinholeMaskBitmap
        if (!pinholeMode || mask == null) {
            super.dispatchDraw(canvas)
            return
        }
        val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        super.dispatchDraw(canvas)
        canvas.drawBitmap(mask, 0f, 0f, dstOutPaint)
        canvas.restoreToCount(layer)
    }

    /** Dónde quedó cada caja la última vez: lo que ya se ve no se mueve ni cambia de letra porque llegue otra. */
    private var drawn: Map<Any, ResolvedBox> = emptyMap()

    /** Botones en los que solo cabe la forma breve de su etiqueta ([GameTerms.short]). */
    private val shortened = HashSet<Any>()

    private fun placeKey(box: TextBox): Any =
        listOf(box.sourceText, box.translatedText, box.bounds, box.drawBounds, box.angleDeg, box.lineCount)

    private fun resolve(boxes: List<TextBox>): List<ResolvedBox> {
        val kept = boxes.map { b -> drawn[placeKey(b)]?.takeUnless { isUndrawn(b, it) } }.toMutableList()
        // Sin medir el hueco libre no se sabe apartar a las nuevas de las que ya están: se recoloca todo, como siempre.
        if (kept.all { it == null } || boxes.any { it.freeSpace == null }) return coherent(boxes, place(boxes, growthLimits), kept.map { false })
        val scaleX = width.toFloat() / screenshotW
        val scaleY = height.toFloat() / screenshotH
        fun map(r: Rect) = OverlayLayout.mapRect(r, cropOffsetX, cropOffsetY, scaleX, scaleY)
        val sources = boxes.map { map(it.drawBounds) }
        val avoid = growthLimits.avoid.map(::map)
        for (i in boxes.indices) {
            val rect = kept[i]?.rect ?: continue
            // La que había crecido hasta donde ahora hay otro texto sí tiene que apartarse.
            val blocked = { r: RectF -> RectF.intersects(rect, r) && !RectF.intersects(sources[i], r) }
            if (avoid.any(blocked) || sources.indices.any { it != i && blocked(sources[it]) }) kept[i] = null
        }
        fun around(kept: List<ResolvedBox?>): List<ResolvedBox> {
            val taken = kept.filterNotNull().map { k ->
                Rect(
                    floor(k.rect.left / scaleX).toInt() - cropOffsetX, floor(k.rect.top / scaleY).toInt() - cropOffsetY,
                    ceil(k.rect.right / scaleX).toInt() - cropOffsetX, ceil(k.rect.bottom / scaleY).toInt() - cropOffsetY,
                )
            }
            val placed = place(boxes.filterIndexed { i, _ -> kept[i] == null }, growthLimits.copy(avoid = growthLimits.avoid + taken)).iterator()
            return kept.map { it ?: placed.next() }
        }
        val first = around(kept)
        // Una que ya no cabe entre sus vecinas no se pierde: ellas, que crecieron cuando había sitio, le hacen hueco.
        val squeezed = boxes.indices.filter { kept[it] == null && isUndrawn(boxes[it], first[it]) }.map { i ->
            RectF(sources[i]).apply { inset(-height() / 2, -height() / 2) }
        }
        val roomy = kept.map { k -> k?.takeIf { squeezed.none { s -> RectF.intersects(s, it.rect) } } }
        val again = if (roomy == kept) first else around(roomy)
        if (again !== first && boxes.indices.count { isUndrawn(boxes[it], again[it]) } < boxes.indices.count { isUndrawn(boxes[it], first[it]) }) {
            return coherent(boxes, again, roomy.map { it != null })
        }
        return coherent(boxes, first, kept.map { it != null })
    }

    private fun place(boxes: List<TextBox>, limits: GrowthLimits) = OverlayLayout.resolveScreenRects(
        boxes, cropOffsetX, cropOffsetY, screenshotW, screenshotH, width, height, dp,
        targetIsVerticalScript = renderConfig.verticalTextTarget,
        targetStackable = renderConfig.verticalTextStackable,
        growEnabled = renderConfig.verticalGrowEnabled,
        minText = minTextGrowth(boxes, limits),
    )

    private fun rebuildChildren() {
        removeAllViews()
        undrawn = emptyList()
        if (boxes.isEmpty()) return

        shortened.retainAll(boxes.mapTo(HashSet(), ::placeKey))
        // Measure each vertical box's min legible horizontal width at the display density.
        // Gated by rebuildChildren's content/size-change cadence (never per-frame) and cheaper
        // than the autosize pass each child already runs; horizontal boxes skip it.
        val measured = boxes.map { box ->
            if (box.orientation == TextOrientation.VERTICAL && box.translatedText.isNotEmpty())
                box.copy(minWidthPx = computeMinWidthPx(box.translatedText))
            else GameTerms.short(box.sourceText, box.translatedText)?.takeIf { placeKey(box) in shortened }?.let { box.copy(translatedText = it) } ?: box
        }

        val resolved = LiveStats.timed(LiveStats.Stage.LAYOUT) { resolve(measured) }
        val tight = boxes.indices.filter {
            isUndrawn(measured[it], resolved[it]) && GameTerms.short(measured[it].sourceText, measured[it].translatedText) != null
        }
        if (tight.isNotEmpty()) {
            tight.mapTo(shortened) { placeKey(boxes[it]) }
            return rebuildChildren()
        }
        drawn = measured.indices.associate { placeKey(measured[it]) to resolved[it] }

        val hasPlaceholders = boxes.any { it.translatedText.isEmpty() }

        // THE one rotated-pin mechanism (SOURCE_ANGLE chips + slanted ruby):
        // lay out at the oriented dims, rotate about the child's center (the
        // default pivot), center-pin on the given screen point. Shared so the
        // two rotation consumers can't drift apart.
        fun applyRotatedPin(child: View, cx: Float, cy: Float, w: Int, h: Int, angleDeg: Float) {
            child.rotation = angleDeg
            child.translationX = cx - w / 2f
            child.translationY = cy - h / 2f
        }

        val scaleX = width.toFloat() / screenshotW
        val scaleY = height.toFloat() / screenshotH

        val hidden = ArrayList<TextBox>()
        measured.zip(resolved).forEachIndexed { i, (box, resolvedBox) ->
            if (isUndrawn(box, resolvedBox)) {
                hidden += boxes[i]
                // El hueco conserva la correspondencia entre hijos y cajas.
                addView(View(context).apply { visibility = GONE })
                return@forEachIndexed
            }
            val mode = resolvedBox.mode
            // Desplazar solo mueve el texto: la caja crece y sigue tapando el original.
            val upright = mode != RenderMode.ROTATE && mode != RenderMode.SOURCE_ANGLE
            val dx = if (upright) renderConfig.offsetXDp * dp else 0f
            val dy = if (upright) renderConfig.offsetYDp * dp else 0f
            val rect = RectF(resolvedBox.rect).apply {
                union(left + dx, top + dy)
                union(right + dx, bottom + dy)
                intersect(0f, 0f, width.toFloat(), height.toFloat())
            }
            val rectW = rect.width().toInt().coerceAtLeast(1)
            val rectH = rect.height().toInt().coerceAtLeast(1)

            // Shared background fill for every child. Pinholes
            // need opaque bg (pinholes handle transparency); without
            // pinholes, native alpha (~224 = 88% opaque). When
            // [boostContrast] is on (MP backend where the BSP clamps window
            // α to ~0.8), the composited box only ends up at ~80% over the
            // game, so we push the sampled bgColor *away from* the sampled
            // textColor's luminance to preserve readability. Pinhole
            // detection math is invariant under bg colour changes because
            // overlay_rendered reflects whatever colour we actually drew —
            // so this fill is load-bearing on the vertical path too: a
            // transparent box would break renderToOffscreen's reference and
            // oscillate REMOVE.
            val boxTextColor = renderConfig.textColorOverride ?: box.textColor
            val boxBgColor = renderConfig.bgColorOverride ?: box.bgColor
            fun fill(color: Int): Int {
                val solid = when {
                    boostContrast || lacksContrast(color, boxTextColor) -> pushBgAwayFromText(color, boxTextColor)
                    pinholeMode -> color or 0xFF000000.toInt()
                    else -> color
                }
                if (renderConfig.bgOpacityPercent >= 100 || pinholeMode) return solid
                return ColorUtils.setAlphaComponent(solid, Color.alpha(solid) * renderConfig.bgOpacityPercent / 100)
            }
            val fillColor = fill(boxBgColor)
            // Del lado del fondo: un texto gris sobre negro con el contorno blanco parece otro.
            val outline = if (ColorUtils.calculateLuminance(boxTextColor) >= ColorUtils.calculateLuminance(fillColor or OPAQUE)) Color.BLACK else Color.WHITE

            // GROW boxes cap their font so the translation stays a small, centred block in the
            // tall on-source background rather than ballooning to fill the height. On top of
            // that, cap every box so the font can't grow past the point where the longest word
            // fits on one line — otherwise autosize (which maximizes against the box height)
            // breaks single words across rows in a tall, narrow column. ROTATE wraps along the
            // tall side, so its wrap width is rectH.
            val baseMax = if (mode == RenderMode.GROW_HORIZONTAL) growMaxTextSizeSp else maxTextSizeSp
            // SOURCE_ANGLE lays out at the resolved chip's dims (the
            // pre-rotation frame) — the carve may have moved/shrunk it —
            // so its wrap axis is the chip width, the same idea as ROTATE
            // wrapping along its tall side. Defensive fallback: a missing
            // chip payload derives the dims from the box, the pre-carve
            // behavior.
            val chip = resolvedBox.chip
            val angledW = (chip?.width?.toInt() ?: (box.orientedWidth * scaleX).toInt()).coerceAtLeast(1)
            val angledH = (chip?.height?.toInt() ?: (box.orientedHeight * scaleY).toInt()).coerceAtLeast(1)
            val wrapWidthPx = when (mode) {
                RenderMode.ROTATE -> rectH
                RenderMode.SOURCE_ANGLE -> angledW
                else -> rectW
            }
            val autoMax = unbreakableFitMaxSp(box.translatedText, wrapWidthPx, baseMax)

            val child: View = when {
                mode == RenderMode.STACK_UPRIGHT -> VerticalTextView(context).apply {
                    text = box.translatedText
                    textColor = boxTextColor
                    typeface = typefaceOf(box)
                    outlineColor = outline
                    outlineWidth = renderConfig.outlineDp * dp
                    background = boxBackground(fillColor, box.bgPatch.takeIf { renderConfig.bgColorOverride == null }?.map(::fill))
                }
                else -> OutlinedTextView(context).apply {
                    text = box.translatedText
                    setTextColor(boxTextColor)
                    outlineColor = outline
                    outlineWidth = renderConfig.outlineDp * dp
                    configureTranslationText(this)
                    typeface = typefaceOf(box)
                    if (dx != 0f || dy != 0f) {
                        setPadding(
                            paddingLeft + maxOf(dx, 0f).toInt(), paddingTop + maxOf(dy, 0f).toInt(),
                            paddingRight + maxOf(-dx, 0f).toInt(), paddingBottom + maxOf(-dy, 0f).toInt(),
                        )
                    }
                    if (renderConfig.shadow) setShadowLayer(3f * dp, 0f, 1.5f * dp, Color.BLACK)
                    // GROW centres the block in its tall background; otherwise keep the
                    // source group's alignment (vertical boxes classify LEFT in OcrManager,
                    // and on the ROTATE path the inner alignment maps to screen-horizontal
                    // after the 90° rotation).
                    gravity = when {
                        mode == RenderMode.GROW_HORIZONTAL || renderConfig.align == "center" -> Gravity.CENTER
                        renderConfig.align == "left" -> Gravity.CENTER_VERTICAL or Gravity.LEFT
                        renderConfig.align == "right" -> Gravity.CENTER_VERTICAL or Gravity.RIGHT
                        box.alignment == TextAlignment.CENTER -> Gravity.CENTER
                        box.alignment == TextAlignment.RIGHT -> Gravity.CENTER_VERTICAL or Gravity.RIGHT
                        // Un párrafo empieza donde empezaba el original.
                        box.lineCount > 1 && box.glyphHeight > 0 -> Gravity.TOP
                        else -> Gravity.CENTER_VERTICAL
                    }
                    background = boxBackground(fillColor, box.bgPatch.takeIf { renderConfig.bgColorOverride == null }?.map(::fill))
                    val floorPx = resolvedBox.floorPx
                    if (floorPx == null) {
                        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                            this, minTextSizeSp, autoMax, 1, TypedValue.COMPLEX_UNIT_SP
                        )
                    } else if (box.glyphHeight > 0) {
                        setTextSize(TypedValue.COMPLEX_UNIT_PX, floorPx.toFloat())
                        // Un contorno fijo se come la letra pequeña y la hace parecer negrita.
                        outlineWidth = minOf(outlineWidth, 0.08f * floorPx)
                        if (floorPx < fitFor(box).targetPx) letterSpacing = -0.02f
                        if (upright && box.lineCount == 1) startWhereTheGameDid(this, rect, OverlayLayout.mapRect(box.drawBounds, cropOffsetX, cropOffsetY, scaleX, scaleY))
                    } else {
                        // Pass 4 sized this rect for floorPx. A 1px ladder contains
                        // floorPx exactly (the sp ladder need not, under Android 14's
                        // non-linear font scaling); the caps are lifted to it, since
                        // the certified rect already fits the widest run there; the
                        // bottom stays the historical floor, so a boxed-in box's text
                        // shrinks only as far as it must.
                        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                            this,
                            spToPx(minTextSizeSp.toFloat()).roundToInt(),
                            maxOf(spToPx(autoMax.toFloat()).roundToInt(), floorPx),
                            1,
                            TypedValue.COMPLEX_UNIT_PX,
                        )
                    }
                }
            }

            child.setTag(R.id.tag_bg_color, box.bgColor)
            child.setTag(R.id.tag_text_box, box)

            if (mode == RenderMode.ROTATE) {
                // Narrow vertical box with grow off / non-stackable script: lay out with
                // swapped dimensions (width=rectH, height=rectW) so auto-sizing picks a
                // readable font, then rotate 90° CW so text reads top-to-bottom in the
                // original narrow footprint. The visual center aligns with the box center
                // (after rotation the rectH×rectW layout visually becomes rectW×rectH).
                val lp = LayoutParams(rectH, rectW)
                addView(child, lp)
                child.rotation = 90f
                child.translationX = rect.centerX() - rectH / 2f
                child.translationY = rect.centerY() - rectW / 2f
            } else if (mode == RenderMode.SOURCE_ANGLE) {
                // Slanted source: lay out at the chip's dims, rotate about the
                // child's center (the default pivot) by the chip's angle, and pin
                // on the chip's center — the resolved payload carries the carve's
                // outcome, so autosize and placement all follow it.
                // Exact only while scaleX == scaleY; unequal scales would need a
                // shear no single View rotation can express (both derive from the
                // same display, so they agree in every production caller).
                if (scaleX != 0f && kotlin.math.abs(scaleX - scaleY) > 0.01f * scaleX) {
                    android.util.Log.w(
                        "DetectionLog",
                        "[layout] SOURCE_ANGLE under non-uniform scale ($scaleX vs $scaleY) — chip angle is approximate",
                    )
                }
                addView(child, LayoutParams(angledW, angledH))
                if (chip != null) {
                    applyRotatedPin(child, chip.centerX, chip.centerY, angledW, angledH, chip.angleDeg)
                } else {
                    // Defensive: no payload — pre-carve pin on the unpadded
                    // mapped bounds center at the box's own angle.
                    val src = OverlayLayout.mapRect(box.drawBounds, cropOffsetX, cropOffsetY, scaleX, scaleY)
                    applyRotatedPin(child, src.centerX(), src.centerY(), angledW, angledH, box.angleDeg)
                }
            } else {
                // STACK_UPRIGHT / HORIZONTAL_IN_PLACE / GROW_HORIZONTAL / LEGACY_HORIZONTAL
                // fill the (possibly grown) box footprint at its rect.
                val lp = LayoutParams(rectW, rectH).apply {
                    leftMargin = rect.left.toInt()
                    topMargin = rect.top.toInt()
                }
                addView(child, lp)
            }
        }

        undrawn = hidden
    }

    /** Minimum on-screen width (px) for a legible horizontal line of [text]: the widest run that
     *  can't be split across lines, measured at the legibility floor, plus the inner text margins.
     *  See [widestUnbreakableRunPx]; the resolver's ½-screen clamp bounds the result. */
    /** La caja sobresale del texto original; con sitio de sobra, el traducido empieza (o acaba) en su misma vertical. */
    private fun startWhereTheGameDid(tv: OutlinedTextView, rect: RectF, source: RectF) {
        val spare = (rect.width() - tv.paddingLeft - tv.paddingRight - Layout.getDesiredWidth(tv.text, tv.paint)).toInt() - 2
        val horizontal = tv.gravity and Gravity.HORIZONTAL_GRAVITY_MASK
        val left = if (horizontal == Gravity.RIGHT || horizontal == Gravity.CENTER_HORIZONTAL) 0 else (source.left - rect.left).toInt() - tv.paddingLeft
        val right = if (horizontal == Gravity.RIGHT) (rect.right - source.right).toInt() - tv.paddingRight else 0
        if (spare <= 0) return
        tv.setPadding(tv.paddingLeft + left.coerceIn(0, spare), tv.paddingTop, tv.paddingRight + right.coerceIn(0, spare), tv.paddingBottom)
    }

    private fun computeMinWidthPx(text: String): Int =
        ceil(widestUnbreakableRunPx(text).toDouble()).toInt() + 2 * textMargin

    /** Floor-font width (px) of the widest run of [text] that can't be broken across lines — the
     *  widest of [lineBreakRuns], which respects script line-break rules (spaces for Latin,
     *  between-character for CJK, dictionary segmentation for Thai). 0 when [text] has no run. */
    private fun widestUnbreakableRunPx(text: String): Float =
        lineBreakRuns(text).maxOfOrNull { minWidthPaint.measureText(it) } ?: 0f

    /** Largest autosize ceiling (sp) that still fits the widest unbreakable run of [text] on one
     *  line in a [layoutWidthPx]-wide view, capped at [ceilingSp] and floored just above
     *  [minTextSizeSp]. Autosize maximizes the font subject to the box *height*, with no rule
     *  against an unbreakable run overflowing its line — so in a tall, narrow box it enlarges text
     *  until a run is force-broken mid-unit. Clamping the ceiling here prevents that. It keys off
     *  the widest *unbreakable* run, not the whole string, so no-space scripts (CJK/Thai) — whose
     *  runs are tiny — stay effectively uncapped and wrap normally; it only ever lowers the
     *  ceiling, so genuinely wide boxes are unaffected. */
    private fun unbreakableFitMaxSp(text: String, layoutWidthPx: Int, ceilingSp: Int): Int {
        val widthAtFloor = widestUnbreakableRunPx(text)
        if (widthAtFloor <= 0f) return ceilingSp
        val avail = (layoutWidthPx - 2 * textMargin).coerceAtLeast(1)
        val fit = floor(VerticalTextLayout.MIN_WIDTH_SP * avail / widthAtFloor).toInt()
        return fit.coerceIn(minTextSizeSp + 1, ceilingSp)
    }

    /**
     * Build a full-view pinhole mask. Pinhole positions have alpha
     * [maskAlpha], all other pixels are fully transparent. Drawn with DST_OUT
     * in [dispatchDraw] to punch partially-transparent holes through all
     * children.
     *
     * See [PinholeCalibration] for why the default mask alpha and spacing
     * are tightly coupled to `PinholeCheck.judge` — editing
     * them without re-tuning the detection thresholds silently breaks
     * pinhole detection. The compensated-α path used on MediaProjection
     * adjusts the per-pixel mask alpha so the *effective* pinhole α is
     * still 0.5 after the window α multiplies in (see KDoc on [maskAlpha]).
     *
     * **Scale note:** The mask is generated at VIEW resolution, with
     * pinhole positions on a fixed [PinholeCalibration.PINHOLE_SPACING]-
     * pixel grid in view coordinates. Pinhole detection assumes the mask
     * spacing is also valid in screenshot-bitmap coordinates, which
     * requires view dims == screenshot dims (identity scale). At
     * non-identity scale the sparse mask pattern is smeared by bitmap
     * downsampling and the `predicted = (ref + overlay) / 2` math no
     * longer holds. See [com.yumikata.app.FrameCoordinates] KDoc for the
     * full explanation.
     */
    private fun createPinholeMask(w: Int, h: Int): Bitmap {
        val spacing = PinholeCalibration.PINHOLE_SPACING
        val maskPixel = maskAlpha shl 24
        val pixels = IntArray(w * h) // all 0 = fully transparent
        for (y in 0 until h) {
            val rowGroup = (y / spacing) % 2
            val xOffset = if (rowGroup == 0) 0 else spacing / 2
            if (y % spacing != 0) continue
            var x = xOffset
            while (x < w) {
                pixels[y * w + x] = maskPixel
                x += spacing
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /** One rendered child's DRAWN footprint: the screen-space AABB plus the
     *  laid-out dims + rotation that produced it. Upright children report
     *  angle 0 with their layout dims. */
    data class ChildFootprint(
        val rect: Rect,
        val angleDeg: Float,
        val drawnW: Float,
        val drawnH: Float,
    )

    /**
     * The drawn footprint of every rendered child, in child order (same
     * filter and order as [getChildScreenRects] — that list is now a
     * projection of this one). The pinhole gate's exclusion consumes this
     * channel: the DRAWN truth, instead of pairing rendered rects with
     * stored box geometry whose padding/carving can diverge. A ROTATE-mode
     * child reports its 90° rotation with its swapped layout dims — exact,
     * like every other entry.
     */
    /** Cada caja dibujada, con su cuadro y el tamaño de su letra. */
    fun placed(): List<Triple<TextBox, Rect, Float>> = (0 until childCount).mapNotNull { i ->
        val child = getChildAt(i)
        val box = child.getTag(R.id.tag_text_box) as? TextBox ?: return@mapNotNull null
        val frame = RectF(0f, 0f, child.width.toFloat(), child.height.toFloat())
        Matrix(child.matrix).apply { postTranslate(child.left.toFloat(), child.top.toFloat()) }.mapRect(frame)
        Triple(box, Rect().also(frame::roundOut), (child as? android.widget.TextView)?.textSize ?: 0f)
    }

    fun getChildFootprints(): List<ChildFootprint> {
        val out = mutableListOf<ChildFootprint>()
        val location = IntArray(2)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.getTag(R.id.tag_bg_color) == null) continue
            if (child.rotation != 0f) {
                // Rotated child: visual bounds via the hit rect, which
                // accounts for rotation/translation transforms.
                val hitRect = android.graphics.Rect()
                child.getHitRect(hitRect)
                // getHitRect returns parent-relative coords; offset to screen
                getLocationOnScreen(location)
                hitRect.offset(location[0], location[1])
                out += ChildFootprint(hitRect, child.rotation, child.width.toFloat(), child.height.toFloat())
            } else {
                child.getLocationOnScreen(location)
                out += ChildFootprint(
                    Rect(location[0], location[1], location[0] + child.width, location[1] + child.height),
                    0f, child.width.toFloat(), child.height.toFloat(),
                )
            }
        }
        return out
    }

    /**
     * True iff this view AND every child currently has measured dimensions
     * and no layout pass is pending. Callers (PinholeOverlayMode) poll this
     * to defer [renderToOffscreen] until the freshly-rebuilt children have
     * actually been laid out — without this gate, pinhole detection captures
     * an empty/stale overlay bitmap on the cycle right after a teardown,
     * then over-flags every box for REMOVE on the following cycle.
     */
    fun areChildrenLaidOut(): Boolean {
        if (width <= 0 || height <= 0) return false
        if (isLayoutRequested) return false
        if (isEmpty()) return boxes.isEmpty()
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (!c.isVisible) continue
            if (c.width <= 0 || c.height <= 0) return false
            if (c.isLayoutRequested) return false
        }
        return true
    }

    /**
     * Render the overlay to an offscreen bitmap WITHOUT pinholes.
     * Returns the exact pixel-for-pixel content of the overlay (bg + text +
     * outlines), at the view's current dimensions. Used for pinhole change
     * detection — provides the overlay_rendered term in:
     *   predicted = clean_ref * 0.5 + overlay_rendered * 0.5
     * Call after layout completes.
     *
     * **Scale assumption:** the output is at **view dimensions**. Pinhole
     * detection assumes view dims == screenshot dims (identity scale).
     * See [com.yumikata.app.FrameCoordinates] KDoc and
     * [com.yumikata.app.PinholeCheck.judge] for why
     * non-identity scale is not a supported configuration; the live modes
     * fail-closed at non-identity before calling this.
     */
    fun renderToOffscreen(): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        // Draw each child directly. This deliberately sidesteps our own
        // [dispatchDraw] override (which would punch pinhole holes when
        // [pinholeMode] is true) so the resulting bitmap is the "what the
        // overlay would look like without holes" reference used by
        // [PinholeCheck.judge]. This view only ever holds
        // clean boxes — dirty boxes live on the dedicated dirty companion
        // window owned by the controller — so no clean/dirty filtering is
        // needed here. This view never uses custom z-order, disappearing-
        // child animations, or `getChildDrawingOrder`, so iterating in
        // child index order is equivalent to `super.dispatchDraw` minus
        // the mask.
        val drawingTime = drawingTime
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.isVisible) {
                drawChild(canvas, child, drawingTime)
            }
        }
        return bitmap
    }

    /** Push [bgColor]'s luminance away from [textColor]'s, keeping bgColor's
     *  hue. Light text gets a darker bg; dark text gets a lighter bg.
     *  Returned bg is always fully opaque — pinhole mode requires it. */
    private fun pushBgAwayFromText(bgColor: Int, textColor: Int): Int {
        val textLum = ColorUtils.calculateLuminance(textColor)
        val r = Color.red(bgColor)
        val g = Color.green(bgColor)
        val b = Color.blue(bgColor)
        // Strength of the shift. Tuned empirically: enough to recover
        // contrast after the ~0.8 BSP clamp, not so much that the box
        // diverges visually from the surrounding game palette.
        val k = 0.55f
        val (nr, ng, nb) = if (textLum >= 0.5) {
            // Light text → darken bg toward black.
            Triple(
                (r * (1f - k)).toInt(),
                (g * (1f - k)).toInt(),
                (b * (1f - k)).toInt(),
            )
        } else {
            // Dark text → lighten bg toward white.
            Triple(
                (r + (255 - r) * k).toInt(),
                (g + (255 - g) * k).toInt(),
                (b + (255 - b) * k).toInt(),
            )
        }
        return Color.argb(0xFF, nr.coerceIn(0, 255), ng.coerceIn(0, 255), nb.coerceIn(0, 255))
    }

    /** Con un solo color fijo, el otro lo pone el juego y pueden parecerse demasiado. */
    private fun lacksContrast(bg: Int, text: Int): Boolean =
        (renderConfig.textColorOverride == null) != (renderConfig.bgColorOverride == null) &&
            ColorUtils.calculateContrast(text or OPAQUE, bg or OPAQUE) < 3.0

    private fun boxBackground(color: Int, patch: List<Int>?): Drawable = if (patch == null) {
        GradientDrawable().apply { setColor(color); cornerRadius = renderConfig.cornerDp * dp }
    } else {
        PatchDrawable(patch, renderConfig.cornerDp * dp)
    }

    /** El fondo del juego reconstruido a partir de lo que rodeaba al texto, en transición suave. */
    private class PatchDrawable(colors: List<Int>, private val radius: Float) : Drawable() {
        private val columns = colors.size / 2
        private val shader = BitmapShader(
            Bitmap.createBitmap(colors.toIntArray(), columns, 2, Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP,
        )
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG).also { it.shader = shader }

        override fun onBoundsChange(bounds: Rect) = shader.setLocalMatrix(
            Matrix().apply { setScale(bounds.width() / columns.toFloat(), bounds.height() / 2f); postTranslate(bounds.left.toFloat(), bounds.top.toFloat()) },
        )
        override fun draw(canvas: Canvas) = canvas.drawRoundRect(RectF(bounds), radius, radius, paint)
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}

private const val OPAQUE = 0xFF shl 24
private const val AUTO_MAX_SP = 200
