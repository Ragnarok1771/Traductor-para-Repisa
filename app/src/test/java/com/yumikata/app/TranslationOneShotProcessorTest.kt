package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Rect
import com.yumikata.app.ui.TextBox
import com.yumikata.app.translation.GroupTranslation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * [TranslationOneShotProcessor]'s paint sequence for the press-and-hold
 * overlay: the first paint is the placeholders with what can be shown at once (the cache's entries). It paints once, its cached
 * groups translated and the rest skeletons, and returns the final boxes.
 *
 * Robolectric with legacy graphics for the color sampling's bitmap; the
 * translation is a fake that reports what a test scripts.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class TranslationOneShotProcessorTest {

    private val raw: Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

    private val ocr = OcrManager.OcrResult(
        fullText = "一 二",
        segments = emptyList(),
        groups = listOf(
            OcrManager.OcrGroup(text = "一", bounds = Rect(4, 4, 40, 20)),
            OcrManager.OcrGroup(text = "二", bounds = Rect(4, 28, 40, 44)),
        ),
    )

    private fun tr(text: String, backend: String = "Cloud") = GroupTranslation(text, null, backend)

    private fun build(
        atOnce: List<GroupTranslation?>,
        final: List<GroupTranslation>,
    ): Pair<List<List<String>>, List<String>> = runBlocking {
        val paints = mutableListOf<List<String>>()
        var askedFor: List<String>? = null
        val processor = TranslationOneShotProcessor(atOnce) { texts ->
            askedFor = texts
            final
        }
        val boxes = processor.buildBoxes(ocr, raw, 0, 0, 64, 64) { paints += it.map(TextBox::translatedText) }
        assertEquals(listOf("一", "二"), askedFor)
        paints to boxes.map(TextBox::translatedText)
    }

    @Test fun `a device read paints the skeletons once, then the final boxes`() {
        val (paints, final) = build(
            atOnce = listOf(null, null),
            final = listOf(tr("one", "Fake"), tr("two", "Fake")),
        )
        assertEquals(listOf(listOf("", "")), paints)
        assertEquals(listOf("one", "two"), final)
    }

    @Test fun `a device read with a cached group paints it at once and the rest as skeletons, then the final boxes`() {
        val (paints, final) = build(
            atOnce = listOf(tr("one", "Fake"), null),
            final = listOf(tr("one", "Fake"), tr("two", "Fake")),
        )
        assertEquals(listOf(listOf("one", "")), paints)
        assertEquals(listOf("one", "two"), final)
    }

}
