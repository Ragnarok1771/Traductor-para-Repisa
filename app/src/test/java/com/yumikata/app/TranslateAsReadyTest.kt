package com.yumikata.app

import android.graphics.Rect
import com.yumikata.app.translation.GroupTranslation
import com.yumikata.app.ui.TextBox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import java.time.Duration

/** Cada texto aparece una sola vez, ya traducido, y con los de su grupo. */
@RunWith(RobolectricTestRunner::class)
class TranslateAsReadyTest {

    private fun box(text: String, left: Int, top: Int, w: Int = 200, h: Int = 30) =
        TextBox("", Rect(left, top, left + w, top + h), sourceText = text)

    // Un menú de dos columnas, y un diálogo grande lejos de él.
    private val menu = listOf(box("a1", 0, 0), box("a2", 600, 0), box("b1", 0, 50), box("b2", 600, 50))
    private val talk = box("talk", 100, 800, 900, 90)

    private val shows = ArrayList<List<String>>()

    /** [ms] que tarda cada texto; negativo, falla. */
    private fun run(
        boxes: List<TextBox>, ms: Map<String, Long>, known: Map<String, String> = emptyMap(),
        everyMs: Long = Long.MAX_VALUE, moved: (List<TextBox>) -> List<Boolean> = { it.map { false } },
    ): List<String>? {
        val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.Main.immediate)
        val work = scope.async {
            runCatching {
                translateAsReady(
                    boxes, boxes.map { b -> known[b.sourceText]?.let { GroupTranslation(it, null, "") } },
                    translate = { text ->
                        val wait = ms.getValue(text)
                        delay(kotlin.math.abs(wait))
                        if (wait < 0) throw if (text == "a1") CancellationException("ajena") else IllegalStateException(text)
                        GroupTranslation("es:$text", null, "")
                    },
                    everyMs, { moved(it) },
                ) { ready -> shows += ready.map { it.translatedText } }
            }
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
        return runBlocking { work.await() }.getOrThrow()?.map { it.translatedText }
    }

    @Test fun `un grupo sale entero y no espera al mas lento de la pantalla`() {
        run(menu + talk, mapOf("a1" to 100, "a2" to 300, "b1" to 200, "b2" to 400, "talk" to 5000))
        assertEquals(listOf(4, 5), shows.map { it.size })
        assertTrue(shows.flatten().none { it.isEmpty() })
    }

    @Test fun `lo que se sabia sale al momento y sin moverse de su sitio en la lista`() {
        run(menu, mapOf("a1" to 100, "b1" to 100, "b2" to 100), known = mapOf("a2" to "ya"))
        assertEquals(listOf(listOf("ya"), listOf("es:a1", "ya", "es:b1", "es:b2")), shows)
    }

    @Test fun `un grupo lento se enseña por partes, sin repetir ninguna`() {
        run(menu, mapOf("a1" to 1000, "a2" to 4000, "b1" to 7000, "b2" to 10000))
        assertEquals(listOf(1, 2, 3, 4), shows.map { it.size })
    }

    @Test fun `el que falla no se enseña ni estropea a los demas, aunque sea una cancelacion ajena`() {
        assertEquals(listOf("es:a2", "es:b1"), run(menu, mapOf("a1" to -100, "a2" to 100, "b1" to 100, "b2" to -100)))
        assertThrows(IllegalStateException::class.java) { run(menu.drop(1), mapOf("a2" to -1, "b1" to -1, "b2" to -1)) }
    }

    @Test fun `lo que ya no esta en pantalla no se enseña, y su grupo tampoco`() {
        // Un texto del menú se movió: el menú entero espera a la lectura siguiente y el diálogo sale.
        val ms = mapOf("a1" to 1L, "a2" to 1L, "b1" to 1L, "b2" to 1L, "talk" to 1L)
        assertEquals(listOf("es:talk"), run(menu + talk, ms, moved = { p -> p.map { it.sourceText == "b1" } }))
        assertEquals(listOf(listOf("es:talk")), shows)
        shows.clear()
        assertNull(run(menu, ms, moved = { p -> p.map { true } }))
        assertTrue(shows.isEmpty())
    }

    @Test fun `una traduccion lenta se abandona en cuanto su texto se va`() {
        val asked = ArrayList<List<String>>()
        val out = run(
            menu + talk, mapOf("a1" to 1, "a2" to 1, "b1" to 1, "b2" to 1, "talk" to 9000), everyMs = 500,
            moved = { pending -> asked += pending.map { it.sourceText }; pending.map { asked.size == 4 } },
        )
        assertEquals("el menú ya enseñado se queda", listOf("es:a1", "es:a2", "es:b1", "es:b2"), out)
        assertEquals(List(3) { listOf("talk") }, asked.drop(1))
        assertEquals(1, shows.size)
    }
}
