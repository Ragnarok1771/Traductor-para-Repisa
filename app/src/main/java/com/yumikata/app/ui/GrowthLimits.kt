package com.yumikata.app.ui

import android.graphics.Rect

/**
 * Where a translation box may grow to reach the minimum text size
 * ([com.yumikata.app.Prefs.overlayMinTextSp]), in the same space as
 * [TextBox.bounds] (OCR-crop px). The view maps both like the boxes.
 *
 * @property bounds the capture region: growth never claims pixels outside it (a box whose own rect
 * already reaches past it keeps that much).
 */
data class GrowthLimits(
    val bounds: Rect? = null,
    val avoid: List<Rect> = emptyList(),
) {
    companion object {
        val NONE = GrowthLimits()

        /** The rects of [text] (the drawn rects of the groups a look read)
         *  that none of [boxes] covers (centre outside every box's drawn
         *  source): text on screen with no box on it, held while it types
         *  out, deferred, or dropped because its translation came back blank.
         *  A box's own text, read again a few px off, is covered, so it never
         *  walls its own box in. */
        fun unboxedText(text: List<Rect>, boxes: List<TextBox>): List<Rect> =
            text.filter { t ->
                boxes.none { it.drawBounds.contains(t.centerX(), t.centerY()) }
            }
    }
}
