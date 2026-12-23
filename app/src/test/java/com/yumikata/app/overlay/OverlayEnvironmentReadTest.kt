package com.yumikata.app.overlay

import android.graphics.Insets
import android.graphics.Rect
import android.view.DisplayCutout
import android.view.Surface
import android.view.WindowInsets
import android.view.WindowMetrics
import com.yumikata.app.DisplayGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * [OverlayEnvironment.from]: what the environment takes from one
 * window-metrics answer, run against the platform's own objects. A 1604x720
 * phone in landscape whose camera is a 72 px stretch of one side edge, 84 px
 * deep, which the platform reports twice over: as a safe inset of 84 px the
 * length of that edge, and as the rectangle the camera is in. The query
 * behind the answer is not run here: this JVM's window manager reports no
 * cutout.
 */
@RunWith(RobolectricTestRunner::class)
class OverlayEnvironmentReadTest {

    private val width = 1604
    private val height = 720

    /** The answer for a display with [cutout], whose safe insets are [safe],
     *  under an app that shows the bars [bars]. */
    private fun metrics(cutout: DisplayCutout?, safe: Insets = Insets.NONE, bars: Insets = Insets.NONE): WindowMetrics {
        val insets = WindowInsets.Builder()
            .setDisplayCutout(cutout)
            .setInsets(WindowInsets.Type.displayCutout(), safe)
            .setInsets(WindowInsets.Type.navigationBars(), bars)
            .setInsetsIgnoringVisibility(WindowInsets.Type.navigationBars(), bars)
            .build()
        return WindowMetrics(Rect(0, 0, width, height), insets, 1f)
    }

    private fun read(metrics: WindowMetrics, belowBars: Boolean = false) =
        OverlayEnvironment.from(metrics, Surface.ROTATION_90, belowBars)!!

    @Test fun `an answer with no size is no environment`() {
        val empty = WindowMetrics(Rect(0, 0, 0, 0), WindowInsets.Builder().build(), 1f)
        assertNull(OverlayEnvironment.from(empty, Surface.ROTATION_0, belowBars = false))
    }
}
