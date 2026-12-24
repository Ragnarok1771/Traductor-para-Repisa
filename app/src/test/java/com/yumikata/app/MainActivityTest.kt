package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** El panel de resultados y el glosario desde la pantalla inferior. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w413dp-h360dp-xhdpi")
class MainActivityTest {

    private val prefs = Prefs(RuntimeEnvironment.getApplication())

    // Sin onResume: Robolectric no asocia la actividad a una pantalla y Context.display falla.
    private fun open() = Robolectric.buildActivity(MainActivity::class.java).create().start().visible().get().also {
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
    }

    /** El servicio de captura no se enlaza en estas pruebas. */
    @org.junit.Before fun withoutService() {
        org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication())
            .declareComponentUnbindable(android.content.ComponentName(RuntimeEnvironment.getApplication(), CaptureService::class.java))
    }

    private fun texts(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun MainActivity.find(text: String) = texts(window.decorView).first { it.text.contains(text) }

    private fun MainActivity.snapshot(name: String) {
        val root = window.decorView
        val out = Bitmap.createBitmap(root.width.coerceAtLeast(1), root.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        root.draw(Canvas(out))
        File("build/sintetico").apply { mkdirs() }.resolve("$name.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun `el panel empieza recogido sobre el juego, abierto solo aqui, y se recuerda`() {
        val activity = open()
        activity.snapshot("principal")
        val hint = "Aquí aparece la traducción completa."
        assertTrue(texts(activity.window.decorView).none { it.text.contains(hint) && it.isShown })
        activity.find("Mostrar resultados").performClick()
        assertTrue(activity.find(hint).isShown)
        assertTrue(prefs.resultsOpen)
        assertTrue("se recuerda", open().find(hint).isShown)
        prefs.hideGameOverlays = true
        assertTrue("como destino principal, abierto", open().find("Ocultar resultados").isShown)
        prefs.hideGameOverlays = false
    }

    @Test fun `la palabra pulsada es la entera`() {
        assertEquals("Lent", MainActivity.wordAt("Hey, Lent! Run", 7))
        assertEquals("Lent", MainActivity.wordAt("Hey, Lent! Run", 9))
        assertEquals("", MainActivity.wordAt("…", 0))
    }

    @Test fun `un termino del juego manda sobre el general y sustituye al anterior`() {
        prefs.setGameGlossary("Atelier", "")
        prefs.gameProfile = "Atelier"
        prefs.textGlossary = "Lent=Cuaresma\nHP=PS"
        prefs.addTerm("Lent", "", toGame = true)
        prefs.addTerm(" Lent ", null, toGame = true)
        assertEquals("Lent", prefs.gameGlossary("Atelier"))
        val terms = com.yumikata.app.filter.TextFilter.parseGlossary(prefs.activeGlossary)
        assertTrue(terms.single { it.source == "Lent" }.isName)
        prefs.addTerm("HP", "PV=x", toGame = false)
        assertEquals("HP=PV x\nLent=Cuaresma", prefs.textGlossary)
        assertFalse(prefs.textGlossary.contains("HP=PS"))
    }
}
