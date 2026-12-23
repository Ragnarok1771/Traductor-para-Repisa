package com.yumikata.app

import android.graphics.Bitmap
import com.yumikata.app.translation.GroupTranslation
import com.yumikata.app.ui.TextBox
import androidx.core.graphics.scale

/** Builds color-matched translation overlay boxes. The first paint is the
 *  shimmer placeholders with [atOnce] (what can be shown before any wait, by
 *  group: the reader's translations that arrived with its OCR, else the
 *  cache's entries; null where neither) already filled in. [translateFn]
 *  translates the groups' texts and reports each translation a reader
 *  delivers on the way (by group, null = not yet), which repaints on top of
 *  the first paint, so a box a delivery does not name keeps what the first
 *  paint gave it. Without a reader it reports nothing: a device read paints
 *  the first paint (skeletons, and the cached groups translated) and then the
 *  final boxes. */
internal class TranslationOneShotProcessor(
    private val atOnce: List<GroupTranslation?>,
    private val translateFn: suspend (
        List<String>,
        suspend (List<GroupTranslation?>) -> Unit,
    ) -> List<GroupTranslation>,
) {
    suspend fun buildBoxes(
        ocrResult: OcrManager.OcrResult,
        raw: Bitmap,
        cropLeft: Int, cropTop: Int,
        screenshotW: Int, screenshotH: Int,
        showOverlay: (List<TextBox>) -> Unit
    ): List<TextBox> {
        // Color sample from scaled reference
        val colorScale = 4
        val colorRef = raw.scale(raw.width / colorScale, raw.height / colorScale, false)
        val colors: List<Pair<Int, Int>>
        try {
            colors = OverlayToolkit.sampleGroupColors(
                colorRef, ocrResult.groups.map { it.bounds }, cropLeft, cropTop, colorScale
            )
        } finally {
            colorRef.recycle()
        }

        // Show shimmer placeholders while translating, what can be shown at
        // once already in place
        val placeholders = ocrResult.groups.mapIndexed { idx, g ->
            val (bgColor, textColor) = colors.getOrElse(idx) {
                Pair(android.graphics.Color.argb(200, 0, 0, 0), android.graphics.Color.WHITE)
            }
            TextBox(
                "", g.bounds, bgColor, textColor, g.lines.size,
                orientation = g.orientation, alignment = g.alignment,
                angleDeg = g.angleDeg, orientedWidth = g.orientedWidth, orientedHeight = g.orientedHeight,
                drawBounds = g.drawBounds,
            )
        }
        val firstPaint = placeholders.filledFrom(atOnce)
        showOverlay(firstPaint)

        // Translate, repainting on top of the first paint as the reader delivers
        val perGroup = translateFn(ocrResult.groups.map { it.text }) { delivered ->
            showOverlay(firstPaint.filledFrom(delivered))
        }

        // Build final boxes with translated text
        return if (ocrResult.groups.size == perGroup.size) {
            perGroup.zip(placeholders).map { (tr, ph) ->
                ph.copy(translatedText = tr.text)
            }
        } else placeholders
    }
}
