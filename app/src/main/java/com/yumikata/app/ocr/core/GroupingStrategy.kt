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

/** A final proposed group of regions. */
data class ProposedGroup(
    val regions: List<RecognizedRegion>,
    /** Non-null for an angle-cluster group ([LayoutAnalyzer.analyze]'s deskew
     *  path): the shared frame its members were grouped in, driving deskewed
     *  reading order / alignment / oriented bounds in `buildLayoutGroup`. */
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

