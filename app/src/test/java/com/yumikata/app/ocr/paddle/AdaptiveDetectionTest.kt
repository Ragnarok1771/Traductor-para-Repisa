package com.yumikata.app.ocr.paddle

import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.core.Point
import org.robolectric.RobolectricTestRunner

/** Qué zonas de una búsqueda a dos tercios hay que mirar otra vez a tamaño completo, y cómo se juntan las dos. */
@RunWith(RobolectricTestRunner::class)
class AdaptiveDetectionTest {

    private fun line(top: Int, height: Int, left: Int = 100, width: Int = 400) = DbNet.Box(
        arrayOf(
            Point(left.toDouble(), top.toDouble()), Point(left + width.toDouble(), top.toDouble()),
            Point(left + width.toDouble(), top + height.toDouble()), Point(left.toDouble(), top + height.toDouble()),
        ),
        Rect(left, top, left + width, top + height), 0.9f,
    )

    @Test fun `letra grande y nada dudoso basta con la rapida`() {
        assertEquals(emptyList<Rect>(), doubts())
        assertEquals(emptyList<Rect>(), doubts(line(100, 40), line(200, 24)))
    }

    @Test fun `letra pequena o algo descartado fuera de los textos se mira otra vez, y solo eso`() {
        assertEquals(listOf(Rect(76, 176, 524, 236)), doubts(line(100, 40), line(200, 12)))
        assertEquals(listOf(Rect(876, 976, 964, 1034)), doubts(line(100, 40), rejected = listOf(Rect(900, 1000, 940, 1010))))
    }

    @Test fun `una columna vertical cuenta por su ancho, y el hueco de una letra no es otro texto`() {
        assertEquals(emptyList<Rect>(), doubts(line(100, 600, width = 36), rejected = listOf(Rect(108, 298, 112, 302))))
        assertEquals(1, doubts(line(100, 600, width = 12)).size)
    }

    @Test fun `lo que se busca otra vez sustituye a la letra diminuta y no repite lo que ya estaba`() {
        val big = line(100, 40)
        val tiny = line(200, 12, width = 90)
        val lost = line(300, 12)
        val whole = line(199, 14, width = 420)
        val again = line(101, 40)
        assertEquals(listOf(big, lost, whole), PaddleOcrSession.refined(listOf(big, tiny, lost), listOf(whole, again)))
    }

    private fun doubts(vararg boxes: DbNet.Box, rejected: List<Rect> = emptyList()) = PaddleOcrSession.doubts(boxes.toList(), rejected, 1920, 1080)
}
