package com.yumikata.app.ocr.core


/**
 * Per-call inputs every grouping strategy receives — derived once by
 * [LayoutAnalyzer.analyze] from the source language and call site, identical
 * for all strategies so columns differ only by their grouping logic.
 */
data class GroupingContext(
    val sourceLang: String,
    /** Full screenshot width in the regions' coordinate space; 0 = unknown
     *  (the default strategy then skips its menu split). Angle-cluster frames
     *  ([LayoutAnalyzer.analyze]'s deskew path) receive the SAME value: deskew
     *  is an isometry, so in-frame extents are genuine pixel lengths and the
     *  width tests stay sound — slightly conservative at steep angles, where
     *  the true room along the baseline is the diagonal. */
    val screenshotWidthInRegionSpace: Float,
    val rtl: Boolean,
    val spacedScript: Boolean,
)

/**
 * A final proposed group of regions. [parentLeft]/[parentRight] optionally pin
 * the rendered bounds to a parent block's edges (the menu split sets them so
 * per-row overlays align to the menu's column).
 */
data class ProposedGroup(
    val regions: List<RecognizedRegion>,
    val parentLeft: Int? = null,
    val parentRight: Int? = null,
    /** Non-null for an angle-cluster group ([LayoutAnalyzer.analyze]'s deskew
     *  path): the shared frame its members were grouped in, driving deskewed
     *  reading order / alignment / oriented bounds in `buildLayoutGroup`.
     *  When [frame] is non-null, [parentLeft]/[parentRight] are FRAME-SPACE
     *  u-values (the strategy that produced them saw deskewed rects); the
     *  framed assembly consumes them in the same frame, clamping the in-frame
     *  union before the back-rotation. */
    val frame: AngleFrame? = null,
)

/**
 * A grouping algorithm — the decision middle of [LayoutAnalyzer.analyze]:
 * normalized regions in, final proposed groups out. The shell around it is
 * shared and fixed (upstream text normalization; downstream reading-order
 * join, bounds, orientation vote, alignment classification), so strategies
 * differ ONLY in how lines become groups and their outputs are directly
 * comparable.
 *
 * Implementations besides [DefaultGroupingStrategy] are research instruments:
 * they live in androidTest source (the grouping harness catalog), compile only
 * into the test APK, and graduate into main source deliberately if they win.
 * Ports of other tools' grouping (EasyOCR bbox-grow, PaddleOCR's 1.2h/3h
 * band, Tesseract-style fusion — see docs/ocr-paragraph-assembly-survey.md)
 * implement this interface; mind that their unit conventions differ (their
 * line height is detector-box height, ours is glyph-tight — constants do not
 * transfer 1:1 across engines).
 */
interface GroupingStrategy {
    /** Stable identifier — becomes part of the harness cfg string. */
    val name: String

    fun group(regions: List<RecognizedRegion>, ctx: GroupingContext): List<ProposedGroup>
}

