package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Dibuja los selectores con el Android del aparato, tal como están en la ventana, y los guarda en la carpeta de la app. */
@RunWith(AndroidJUnit4::class)
class SelectorShotsTest {
    private val tests = InstrumentationRegistry.getInstrumentation()

    private fun texts(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun shot(name: String) = tests.runOnMainSync {
        val roots = WindowInspector.getGlobalWindowViews().filter { it.isShown }
        val back = roots.maxBy { it.width * it.height }
        val image = Bitmap.createBitmap(back.width, back.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        for (root in roots.sortedByDescending { it.width * it.height }) {
            val at = IntArray(2).also(root::getLocationOnScreen)
            if (root !== back) canvas.drawColor(Color.argb(150, 0, 0, 0))
            canvas.save(); canvas.translate(at[0].toFloat(), at[1].toFloat()); root.draw(canvas); canvas.restore()
        }
        File(tests.targetContext.filesDir, "selectores").apply { mkdirs() }.resolve("$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun capturas() {
        tests.setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            tests.waitForIdleSync()
            shot("principal")
            for ((i, tile) in listOf("Rendimiento", "Modo de lectura", "Lectura (OCR)", "Traducción", "Pantalla", "Se muestra").withIndex()) {
                var found = false
                scenario.onActivity { activity ->
                    var row = texts(activity.window.decorView).firstOrNull { it.text.startsWith("$tile\n") } as View?
                    while (row != null && !row.isClickable) row = row.parent as? View
                    found = row?.performClick() == true
                }
                assertTrue(tile, found)
                Thread.sleep(1_500)
                tests.waitForIdleSync()
                shot("$i-abierto")
                tests.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                tests.waitForIdleSync()
                shot("$i-mando")
                tests.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                Thread.sleep(1_000)
            }
        }
    }
}
