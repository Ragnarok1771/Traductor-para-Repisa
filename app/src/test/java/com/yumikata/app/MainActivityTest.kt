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

    private fun android.app.Activity.find(text: String) = texts(window.decorView).first { it.text.contains(text) }

    private fun android.app.Activity.snapshot(name: String) {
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

    @Test fun `el editor de regiones guarda lo dibujado con el dedo`() {
        prefs.setTranslationZones(0, listOf(RegionEntry("Diálogo", .7f, .95f, .1f, .9f, "d")))
        prefs.setExclusionZones(0, listOf(RegionEntry("FPS", 0f, .12f, 0f, .2f, "f")))
        val activity = Robolectric.buildActivity(com.yumikata.app.ui.RegionsActivity::class.java).setup().get()
        fun zones(v: View): com.yumikata.app.ui.ZonesView? = v as? com.yumikata.app.ui.ZonesView
            ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { zones(g.getChildAt(it)) } }
        activity.snapshot("regiones")
        val view = zones(activity.window.decorView)!!
        fun touch(action: Int, x: Float, y: Float) = view.dispatchTouchEvent(
            android.view.MotionEvent.obtain(0, 0, action, x * view.width, y * view.height, 0),
        )
        touch(0, .5f, .3f); touch(2, .8f, .5f); touch(1, .8f, .5f)
        assertEquals(listOf("Diálogo", "Región 1"), prefs.activeZones(0).map { it.label })
        assertEquals(.8f, prefs.activeZones(0)[1].right, .01f)
        activity.find("Volver a pantalla completa").let { (it.parent.parent as View).performClick() }
        assertTrue(prefs.activeZones(0).isEmpty())
        assertEquals(2, prefs.translationZones(0).size)
    }

    @Test fun `los recursos se ordenan por idioma y cada uno explica sus dos sentidos`() {
        prefs.setTarget("es")
        val list = Robolectric.buildActivity(com.yumikata.app.ui.ResourcesActivity::class.java).setup().get()
        waitFor { texts(list.window.decorView).any { it.text == "Japonés" } }
        list.snapshot("idiomas")
        val names = texts(list.window.decorView).map { it.text.toString() }
        val order = listOf("Inglés", "Japonés", "Francés", "Alemán", "Italiano", "Coreano", "Chino (simplificado)", "Chino (tradicional)")
        assertEquals(order, names.filter { it in order })
        assertTrue(names[names.indexOf("Japonés") + 1].matches(Regex("Al español: descarga pendiente \\(91 MB\\)\nDesde el español: descarga pendiente .*")))
        val one = Robolectric.buildActivity(
            com.yumikata.app.ui.ResourcesActivity::class.java,
            android.content.Intent().putExtra("language", "ja").putExtra("target", "es"),
        ).setup().get()
        waitFor { texts(one.window.decorView).any { it.text.contains("Descargar y probar") } }
        one.snapshot("idioma-ja")
    }

    private fun waitFor(ready: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!ready() && System.currentTimeMillis() < end) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertTrue(ready())
    }

    @Test fun `la palabra pulsada es la entera`() {
        assertEquals("Lent", MainActivity.wordAt("Hey, Lent! Run", 7))
        assertEquals("Lent", MainActivity.wordAt("Hey, Lent! Run", 9))
        assertEquals("", MainActivity.wordAt("…", 0))
    }

    @Test fun `un termino del juego manda sobre el general y sustituye al anterior`() {
        prefs.setGameGlossary("Atelier", "")
        prefs.switchGame("Atelier")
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
