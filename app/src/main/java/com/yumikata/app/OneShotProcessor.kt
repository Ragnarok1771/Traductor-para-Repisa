package com.yumikata.app

import android.graphics.Bitmap
import com.yumikata.app.translation.GroupTranslation
import com.yumikata.app.ui.TextBox

/** Builds color-matched translation overlay boxes. The first paint is the
 *  shimmer placeholders with the cache's entries ([atOnce], by group)
 *  already filled in; [translateFn] translates the groups' texts. */
internal class TranslationOneShotProcessor(
    private val atOnce: List<GroupTranslation?>,
    private val translateFn: suspend (List<String>) -> List<GroupTranslation>,
) {
    suspend fun buildBoxes(
        ocrResult: OcrManager.OcrResult,
        raw: Bitmap,
        cropLeft: Int, cropTop: Int,
        screenshotW: Int, screenshotH: Int,
        showOverlay: (List<TextBox>) -> Unit
    ): List<TextBox> {
        // Show shimmer placeholders while translating, what can be shown at
        // once already in place
        val groups = ocrResult.groups
        val placeholders = OverlayToolkit.buildPlaceholderBoxes(
            groups.map { it.text }, groups.map { it.bounds }, groups.map { it.lines.size }, raw, cropLeft, cropTop,
            groups.map { it.orientation }, groups.map { it.alignment },
            slants = groups.map { Triple(it.angleDeg, it.orientedWidth, it.orientedHeight) },
            drawBounds = groups.map { it.drawBounds },
        )
        showOverlay(placeholders.filledFrom(atOnce))

        val perGroup = translateFn(ocrResult.groups.map { it.text })

        // Build final boxes with translated text
        return if (ocrResult.groups.size == perGroup.size) {
            perGroup.zip(placeholders).map { (tr, ph) ->
                ph.copy(translatedText = tr.text)
            }
        } else placeholders
    }
}
