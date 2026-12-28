package com.yumikata.app.ocr.paddle

import android.graphics.Rect
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.core.Point
import org.robolectric.RobolectricTestRunner

/** Cuándo la búsqueda rápida no basta y hay que buscar texto a tamaño completo. */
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
        assertFalse(PaddleOcrSession.doubtful(emptyList(), emptyList()))
        assertFalse(PaddleOcrSession.doubtful(listOf(line(100, 40), line(200, 24)), emptyList()))
    }

    @Test fun `letra pequena o algo descartado fuera de los textos pide la completa`() {
        assertTrue(PaddleOcrSession.doubtful(listOf(line(100, 40), line(200, 18)), emptyList()))
        assertTrue(PaddleOcrSession.doubtful(listOf(line(100, 40)), listOf(Point(900.0, 1000.0))))
    }

    @Test fun `una columna vertical cuenta por su ancho, y el hueco de una letra no es otro texto`() {
        assertFalse(PaddleOcrSession.doubtful(listOf(line(100, 600, width = 36)), listOf(Point(110.0, 300.0))))
        assertTrue(PaddleOcrSession.doubtful(listOf(line(100, 600, width = 18)), emptyList()))
    }
}
