package com.yumikata.app.overlay

import com.yumikata.app.testutil.testEnvironment
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What each policy keeps a window clear of, per backend. Below the bars
 * (MediaProjection) a shown bar covers our windows; above them
 * (accessibility) nothing does, and only the cutout and the bars' room for
 * the pills count.
 */
class OverlayEnvironmentTest {

    private val cutout = Sides(0, 90, 0, 0)
    private val shown = Sides(0, 60, 0, 0)
    private val reserved = Sides(0, 60, 0, 84)

    private fun env(belowBars: Boolean) =
        testEnvironment(1080, 2400, belowBars = belowBars, cutout = cutout, shownBars = shown, reservedBars = reserved)

    @Test fun `the bar room counts every bar shown or not on both backends`() {
        assertEquals(Sides(0, 90, 0, 84), env(belowBars = true).barRoom)
        assertEquals(Sides(0, 90, 0, 84), env(belowBars = false).barRoom)
    }

    @Test fun `a bar shown below the bars moves covered, and shown and hidden are different environments`() {
        val hidden = testEnvironment(1080, 2400, shownBars = Sides.NONE, reservedBars = reserved)
        val visible = testEnvironment(1080, 2400, shownBars = Sides(0, 0, 0, 84), reservedBars = reserved)
        assertEquals(0, hidden.covered.bottom)
        assertEquals(84, visible.covered.bottom)
        assert(hidden != visible)
    }

    // ── The icon's dock lines ───────────────────────────────────────────
    // A phone in landscape, 1604x720: its camera is a stretch of a side
    // edge, 84 px deep, and its safe inset is a strip of that depth the
    // length of the edge.

    private val camera = CutoutArea(top = 324, bottom = 396, depth = 84)

    @Test fun `an environment made from an area alone has the safe inset a display would report for it`() {
        val e = testEnvironment(1604, 720, belowBars = false, waterfall = Sides(0, 12, 0, 0), cutoutRight = camera)
        assertEquals(Sides(0, 12, 84, 0), e.covered)
    }

    @Test fun `windows hear the bars below them from R, and above them only on Android 11`() {
        val q = android.os.Build.VERSION_CODES.Q
        val r = android.os.Build.VERSION_CODES.R
        val s = android.os.Build.VERSION_CODES.S
        assertEquals(false, OverlayEnvironment.hearsBars(belowBars = true, sdk = q))
        assertEquals(true, OverlayEnvironment.hearsBars(belowBars = true, sdk = r))
        assertEquals(true, OverlayEnvironment.hearsBars(belowBars = true, sdk = s))
        assertEquals(false, OverlayEnvironment.hearsBars(belowBars = false, sdk = q))
        assertEquals(true, OverlayEnvironment.hearsBars(belowBars = false, sdk = r))
        assertEquals(false, OverlayEnvironment.hearsBars(belowBars = false, sdk = s))
    }
}
