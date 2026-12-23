package com.yumikata.app

import android.graphics.Rect
import com.yumikata.app.ocr.core.GroupingContext
import com.yumikata.app.ocr.core.GroupingRecipe
import com.yumikata.app.ocr.core.LayoutAnalyzer
import com.yumikata.app.ocr.core.OcrBox
import com.yumikata.app.ocr.core.RecognizedLine
import com.yumikata.app.ocr.core.RecognizedRegion
import com.yumikata.app.ocr.core.RegionOrigin
import com.yumikata.app.language.TextOrientation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Unit tests for [LayoutAnalyzer.groupBoxesOnePass] — the index-level
 * grouping pass that powers `OcrManager.groupLinesOnePass`. Tests use plain
 * [Rect]s so they don't need to fabricate ML Kit [Text.Line] objects; the
 * companion-level function is the same algorithm the production wrapper
 * runs after extracting boxes/align-lefts from Text.Lines.
 *
 * The "user case" test mirrors the coordinates from the Vietnamese Wikipedia
 * capture that motivated the multi-group walk fix (a right-column sidebar
 * entry interleaving in top-Y sort order between two body lines of the
 * same paragraph) — the body lines must still cluster into one group, with
 * the sidebar landing in its own group.
 */
@RunWith(RobolectricTestRunner::class)
class OcrGroupingTest {

    private fun box(left: Int, top: Int, right: Int, bottom: Int) =
        Rect(left, top, right, bottom)

    // ── shape / edge cases ───────────────────────────────────────────────

    // ── single-paragraph baselines ───────────────────────────────────────

    // ── multi-column / interleaving (the bug we fixed) ───────────────────

    // ── orientation ──────────────────────────────────────────────────────

    // ── tie-breaking on multi-group walk ─────────────────────────────────

    // ── log toggle doesn't affect grouping output ────────────────────────

    // ── wouldGroup: per-line normalization invariants ────────────────────

    @Test
    fun wouldGroup_horizontal_positiveRectSmallerThanLineCount_keepsSizeGuard() {
        // Degenerate-looking input: positive height but smaller than the
        // reported lineCount. Integer division would collapse per-line
        // height to 0 and the `lo <= 0 → compatible` short-circuit in the
        // block check would silently bypass the size-ratio guard. The
        // coerce-to-1 invariant keeps the guard active so a tiny rect
        // doesn't group with a much larger aligned neighbor.
        val tiny = Rect(0, 0, 200, 3)        // h=3
        val normal = Rect(0, 10, 200, 60)    // h=50, dy=7 from tiny.bottom
        assertFalse(
            "positive multi-line rect of height 3 must not group with a 50px neighbor",
            LayoutAnalyzer.wouldGroup(
                tiny, normal, TextOrientation.HORIZONTAL,
                aLineCount = 4, bLineCount = 1,
            ),
        )
    }

    @Test
    fun wouldGroup_vertical_positiveRectSmallerThanLineCount_keepsSizeGuard() {
        // Mirror of the horizontal case for vertical text (column-count
        // normalization on the width axis).
        val tiny = Rect(0, 0, 3, 200)        // w=3
        val normal = Rect(10, 0, 60, 200)    // w=50, dx=7 from tiny.right
        assertFalse(
            "positive multi-column rect of width 3 must not group with a 50px neighbor",
            LayoutAnalyzer.wouldGroup(
                tiny, normal, TextOrientation.VERTICAL,
                aLineCount = 4, bLineCount = 1,
            ),
        )
    }

    // ── shortAboveLongBlock: the 1/3 width/height guard ──────────────────

    @Test
    fun shortAboveLongBlock_overlappingRects_returnsNull() {
        // Rule only fires when rects are cleanly separated on the reading
        // axis. Any overlap defers to the existing geometry (inline path /
        // block path) so we don't double-judge.
        val a = Rect(0, 0, 50, 30)
        val b = Rect(0, 25, 200, 60)   // vertical overlap 25..30
        assertNull(LayoutAnalyzer.shortAboveLongBlock(a, b, TextOrientation.HORIZONTAL))
    }

    @Test
    fun shortAboveLongBlock_longAboveShort_returnsNull() {
        // Asymmetric: earlier=long, later=short → rule must not fire.
        val long = Rect(0, 0, 200, 30)
        val short = Rect(0, 50, 50, 80)
        assertNull(LayoutAnalyzer.shortAboveLongBlock(long, short, TextOrientation.HORIZONTAL))
    }

    @Test
    fun shortAboveLongBlock_horizontal_argOrderIndependent() {
        // Caller may pass rects in either order. The rule determines
        // earlier/later from spatial position, not argument position.
        val above = Rect(100, 0, 200, 50)         // w=100
        val below = Rect(100, 80, 1000, 130)      // w=900
        assertTrue(LayoutAnalyzer.shortAboveLongBlock(above, below, TextOrientation.HORIZONTAL) != null)
        assertTrue(LayoutAnalyzer.shortAboveLongBlock(below, above, TextOrientation.HORIZONTAL) != null)
    }

    @Test
    fun shortAboveLongBlock_vertical_returnsNull() {
        // Vertical text is exempt from the size guard: a short rightward column
        // never blocks grouping with a long leftward one on size alone (the
        // height ratio would have fired before this change).
        val rightColumn = Rect(200, 0, 250, 50)   // h=50
        val leftColumn = Rect(140, 0, 190, 500)   // h=500 → 50*3 < 500
        assertNull(LayoutAnalyzer.shortAboveLongBlock(rightColumn, leftColumn, TextOrientation.VERTICAL))
        assertNull(LayoutAnalyzer.shortAboveLongBlock(leftColumn, rightColumn, TextOrientation.VERTICAL))
    }

    // ── blockGap: generous-leading paragraphs ───────────────────────────

    // ── same-pass extras: pitch-lock / gap band / text cues / indent ─────
    // (2026-07-01 group-aware evidence layer — see samePassBlockExtras)

    // ── splitMenuGroups: row-based counting (vs raw regions) ─────────────

    @Test
    fun rowBands_inlinePairCollapsesToOneRow() {
        // Arctic Gale card body: title / body line / (label + inline value).
        // 4 OCR boxes but 3 visual rows — the inline "4 (every…)" joins the
        // "Gust Area Damage:" row instead of counting as a 4th menu item.
        val boxes = listOf(
            Rect(557, 505, 752, 532),    // ARCTIC GALE         (row 0)
            Rect(557, 540, 1090, 563),   // Your Casts also…    (row 1)
            Rect(558, 573, 761, 599),    // Gust Area Damage:   (row 2)
            Rect(956, 574, 1142, 596),   // 4 (every 0.25 Sec.) inline on row 2
        )
        val rows = LayoutAnalyzer.rowBands(boxes, TextOrientation.HORIZONTAL)
        assertEquals(3, rows.size)
        assertEquals(listOf(2, 3), rows[2])   // inline pair shares row 2
    }

    @Test
    fun rowBands_distinctLines_eachOwnRow() {
        val boxes = listOf(
            Rect(0, 0, 100, 20),
            Rect(0, 30, 100, 50),
            Rect(0, 60, 100, 80),
        )
        assertEquals(3, LayoutAnalyzer.rowBands(boxes, TextOrientation.HORIZONTAL).size)
    }

    @Test
    fun rowBands_vertical_bandsByColumn() {
        // Vertical text bands on the X axis (columns). Boxes 0 and 2 x-overlap →
        // same column; box 1 is a separate column.
        val boxes = listOf(
            Rect(200, 0, 250, 400),   // right column
            Rect(100, 0, 150, 400),   // left column
            Rect(210, 0, 240, 200),   // x-overlaps box 0 → joins its column
        )
        assertEquals(2, LayoutAnalyzer.rowBands(boxes, TextOrientation.VERTICAL).size)
    }

    // ── readingOrderIndices: inline order robust to top jitter ───────────

    @Test
    fun readingOrderIndices_inlinePair_leftOrderDespiteTopJitter() {
        // Same-line label + inline value, but OCR gave the right-hand value a
        // slightly SMALLER top than the label. A pure top-sort would emit the
        // value first; reading order must keep the label first (left within row).
        val boxes = listOf(
            Rect(558, 574, 761, 599),    // "Gust Area Damage:"   label (top 574)
            Rect(956, 573, 1142, 596),   // "4 (every 0.25 Sec.)" value (top 573, jittered up)
        )
        assertEquals(listOf(0, 1), LayoutAnalyzer.readingOrderIndices(boxes, TextOrientation.HORIZONTAL))
    }

    @Test
    fun readingOrderIndices_multiRow_rowsTopToBottom_leftWithinRow() {
        val boxes = listOf(
            Rect(100, 0, 400, 20),       // row 0
            Rect(300, 30, 450, 52),      // row 1, value (right), top 30
            Rect(100, 31, 280, 50),      // row 1, label (left), top 31 (jittered down)
        )
        assertEquals(listOf(0, 2, 1), LayoutAnalyzer.readingOrderIndices(boxes, TextOrientation.HORIZONTAL))
    }

    // ── document-pitch prior (file-import documents) ─────────────────────
    //
    // Geometry lifted verbatim from the Thor japanese-test.pdf DetectionLog
    // (2026-07-19): a chapter heading over two paragraphs of airy
    // (line-height 2) body text. Ink gaps run ~1.0× the glyph-tight line
    // height — inside the corroborated band — and bare CJK line endings
    // give no continuation cue, so without the prior the opening pair of
    // every paragraph starves on pitch=n/a and the page shatters line by
    // line.

    private val pageHeading = box(191, 250, 842, 315)          // 第一章…
    private val pagePara1 = listOf(
        box(192, 441, 1589, 483),    // むかしむかし、…名前は
        box(188, 525, 1587, 568),    // 健太といい、…夢見て
        box(194, 614, 374, 650),     // いました。(narrow tail)
    )
    private val pagePara2 = listOf(
        box(196, 737, 1611, 779),    // ある朝、村の長老が…
        box(193, 825, 1281, 865),    // っているという。…
    )
    private val documentPage = listOf(pageHeading) + pagePara1 + pagePara2

    // ── interposition guard: a merge may not reach across a line ─────────
    //
    // The multi-group walk's reach-back exists so a foreign-COLUMN line can't
    // break a paragraph (the Vietnamese sidebar cases above). These pin the
    // bound on it: a line standing between the two IN THE SAME COLUMN stops
    // the merge, because an edge-to-edge ink gap cannot distinguish a one-row
    // advance from a two-row skip.

    // ── caps-heading veto: cased scripts only ────────────────────────────

    // ── menu split: horizontal only ──────────────────────────────────────

    private fun region(r: Rect, orientation: TextOrientation) = RecognizedRegion(
        text = "x",
        box = OcrBox.upright(r),
        orientation = orientation,
        confidence = 0.9f,
        lines = listOf(RecognizedLine("x", OcrBox.upright(r), orientation)),
        origin = RegionOrigin.LINE,
    )

    // ── char-class normalization in the scale gate ───────────────────────
    //
    // The text_sample geometry: a descender line (h=157) above a same-font
    // ascender-only line (h=120) measures raw ratio 0.31 — over the bare cap
    // purely from CONTENT. CharClassCoverage predicts 1.0 vs 0.75 em, and the
    // normalized ratio is ~0.02.

    private val descenderLine = box(100, 100, 500, 257)   // "This is a text sample"
    private val ascenderLine = box(100, 297, 400, 417)    // "for translation"

}
