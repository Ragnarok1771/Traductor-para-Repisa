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

    /** Aquí no hay pantalla de verdad y la actividad no llega a reanudarse: se le pide lo que hace entonces. */
    private fun MainActivity.filled() = apply { MainActivity::class.java.getDeclaredMethod("refresh").apply { isAccessible = true }.invoke(this) }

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

    @Test fun `la pagina de regiones deja editar y eliminar a la vista, y cada categoria va por su lado`() {
        prefs.setTranslationZones(0, listOf(RegionEntry("Diálogo", .7f, .95f, .1f, .9f, "d"), RegionEntry("Menú", 0f, .5f, id = "m")))
        prefs.setExclusionZones(0, listOf(RegionEntry("FPS", 0f, .12f, 0f, .2f, "f")))
        val activity = Robolectric.buildActivity(com.yumikata.app.ui.RegionsActivity::class.java).setup().get()
        activity.snapshot("regiones")
        fun all() = texts(activity.window.decorView)
        fun tap(row: String) = (activity.find(row).parent.parent as View).performClick()
        assertEquals("los tres botones, en cada región", 9, all().count { it.text.toString() in listOf("Editar", "Renombrar", "Eliminar") && it.isShown })
        tap("Volver a pantalla completa")
        assertTrue(prefs.activeZones(0).isEmpty())
        assertEquals("se conservan", 2, prefs.translationZones(0).size)
        all().first { it.contentDescription == "Eliminar «Diálogo»" }.performClick()
        assertEquals(listOf("m"), prefs.translationZones(0).map { it.id })
        tap("Eliminar todas las regiones de traducción")
        assertEquals("pide confirmación", 1, prefs.translationZones(0).size)
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue(prefs.translationZones(0).isEmpty())
        assertEquals("la otra categoría no se toca", listOf("f"), prefs.exclusionZones(0).map { it.id })
    }

    /** La pantalla inferior de la Thor, con la letra normal y con la más grande de Android. */
    @Test fun `los selectores separan sus opciones y dicen cual esta activa`() {
        // Con el mando, no con los dedos.
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        for (scale in listOf(1f, 1.3f)) {
            org.robolectric.RuntimeEnvironment.setFontScale(scale)
            val activity = open().filled()
            for (tile in listOf("Rendimiento", "Modo de lectura", "Lectura (OCR)", "Traducción", "Pantalla", "Se muestra")) {
                var row = texts(activity.window.decorView).first { it.text.startsWith("$tile\n") } as View
                while (!row.isClickable) row = row.parent as View
                row.performClick()
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
                val decor = dialog.window!!.decorView
                fun cards(v: View): List<View> = when {
                    v is TextView -> emptyList()
                    v.isClickable && v is android.widget.LinearLayout -> listOf(v)
                    v is ViewGroup -> (0 until v.childCount).flatMap { cards(v.getChildAt(it)) }
                    else -> emptyList()
                }
                val options = cards(decor)
                assertTrue(tile, options.isNotEmpty())
                assertEquals("una sola activa en $tile", 1, options.count { it.createAccessibilityNodeInfo().isChecked })
                assertTrue("el foco empieza en la activa de $tile", options.single { it.createAccessibilityNodeInfo().isChecked }.isFocused)
                assertTrue("se pueden tocar en $tile", options.all { it.height >= 48 * activity.resources.displayMetrics.density && it.width <= decor.width })
                assertTrue("separadas en $tile", options.zipWithNext().all { (a, b) -> b.top - a.bottom >= 6 * activity.resources.displayMetrics.density })
                if (scale == 1f) Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888).let { image ->
                    decor.draw(Canvas(image))
                    File("build/sintetico").apply { mkdirs() }.resolve("selector-$tile.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 90, it) }
                }
                dialog.dismiss()
            }
        }
        org.robolectric.RuntimeEnvironment.setFontScale(1f)
        val activity = open().filled()
        var row = activity.find("Rendimiento\n") as View
        while (!row.isClickable) row = row.parent as View
        row.performClick()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        var option = texts(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView).first { it.text.toString() == "Ahorro de batería" } as View
        while (!option.isClickable) option = option.parent as View
        option.performClick()
        assertEquals(Performance.BATTERY, prefs.performance)
        prefs.performance = Performance.BALANCED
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

    @Test fun `el modo de rendimiento y el diagnostico se alcanzan desde la pantalla inferior`() {
        prefs.performance = Performance.DIALOGUE
        val home = open()
        home.onConfigurationChanged(home.resources.configuration) // rellena los botones sin pasar por onResume
        home.snapshot("principal-modos")
        assertTrue(home.find("Rendimiento").text.contains("Diálogos rápidos"))
        val page = Robolectric.buildActivity(
            com.yumikata.app.ui.SettingsActivity::class.java,
            android.content.Intent().putExtra("category", "PERFORMANCE"),
        ).setup().get()
        page.snapshot("rendimiento")
        val diagnosis = Robolectric.buildActivity(com.yumikata.app.ui.DiagnosticsActivity::class.java).setup().get()
        waitFor { texts(diagnosis.window.decorView).any { it.text.contains("Imágenes copiadas y comparadas") } }
        diagnosis.snapshot("diagnostico")
        assertTrue(diagnosis.find("Comparar ahora").isShown)
    }

    @Test fun `el historial ensena mas de doscientas entradas`() = kotlinx.coroutines.runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val store = com.yumikata.app.translationlog.TranslationHistoryStore
        repeat(450) {
            store.insert(
                app, 1_000L * it, "texto $it", "traducción $it", "ja", com.yumikata.app.language.SourceLangId.JA, "es",
                store.PROVENANCE_AUTO, "s", "k$it", android.graphics.Rect(0, 0, 1, 1), "Prueba",
            )
        }
        val activity = Robolectric.buildActivity(com.yumikata.app.ui.HistoryActivity::class.java).setup().get()
        fun shown() = texts(activity.window.decorView).count { it.text.startsWith("traducción ") }
        waitFor { shown() == 200 }
        activity.find("Ver más antiguas").performClick()
        waitFor { shown() == 400 }
        activity.find("Ver más antiguas").performClick()
        waitFor { shown() == 450 }
        assertTrue(texts(activity.window.decorView).none { it.text.contains("Ver más antiguas") })
        store.resetForTest(app)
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
