package com.yumikata.app

import android.graphics.Color
import android.graphics.Rect
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import com.yumikata.app.diagnostics.LiveStats
import com.yumikata.app.testutil.LiveGame
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Regiones con la traducción en marcha. No basta con que nada se cierre: tras cada cambio la sesión
 * tiene que volver a leer y a traducir lo que le toca, aunque el juego esté quieto.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w640dp-h360dp-land-hdpi")
class RegionsWhileLiveTest(@Suppress("unused") private val stream: String, clean: Boolean) {

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun streams() = listOf(arrayOf<Any>("pantalla entera", false), arrayOf<Any>("una aplicacion", true))
    }

    private val game = LiveGame(ApplicationProvider.getApplicationContext(), clean)
    private val top = Rect(0, 40, 960, 180)
    private val bottom = Rect(0, 360, 960, 540)
    private val all = setOf("Potion shop", "Old sword", "Press the button")

    @Before fun start() {
        game.word("Potion shop", 100, 80, Color.rgb(250, 250, 250))
        game.word("Old sword", 500, 250, Color.rgb(250, 240, 10))
        game.word("Press the button", 100, 440, Color.rgb(10, 250, 240), w = 300)
        game.start()
        game.run(6000)
        assertEquals("se lee toda la pantalla", all, game.shown())
    }

    @After fun stop() = game.close()

    private fun save(zones: List<RegionEntry> = emptyList(), excluded: List<RegionEntry> = emptyList()) {
        game.prefs.setTranslationZones(0, zones)
        game.prefs.setExclusionZones(0, excluded)
        game.choices.regionsChanged()
    }

    private val screen = Rect(0, 0, 960, 540)
    private val service get() = game.service

    /** Lo que se ve después de dar tiempo a leer; nunca con dos lecturas a la vez. */
    private fun expect(what: String, vararg texts: String, ms: Long = 5000) {
        game.run(ms)
        assertEquals(what, texts.toSet(), game.shown())
        assertEquals("$what: los textos no se repiten", game.shown().size, game.overlayTexts().size)
        assertEquals("$what: una lectura a la vez", 1, game.mostReadsAtOnce)
        assertTrue(service.isLive)
    }

    private fun expectAll(what: String) = expect(what, *all.toTypedArray())

    private fun open(at: Rect, id: String = "nueva", excluded: Boolean = false) =
        assertTrue(service.editRegion(0, game.zone(at, id), excluded))

    private val box get() = game.ui.regionController.dragView

    private fun drag(fromX: Int, fromY: Int, toX: Int, toY: Int) {
        fun touch(action: Int, x: Int, y: Int) =
            MotionEvent.obtain(0, 0, action, x.toFloat(), y.toFloat(), 0).let { box!!.dispatchTouchEvent(it); it.recycle() }
        touch(MotionEvent.ACTION_DOWN, fromX, fromY)
        for (i in 1..4) touch(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * i / 4, fromY + (toY - fromY) * i / 4)
        touch(MotionEvent.ACTION_UP, toX, toY)
    }

    private fun edited() = service.regionEdit.value!!.zone.toRect(screen.width(), screen.height())

    private fun ids(zones: List<RegionEntry>) = zones.map { it.id }

    // ── Editor ───────────────────────────────────────────────────────────

    @Test fun `editar oculta las traducciones sin cerrar la sesión y al confirmar se vuelve a traducir solo`() {
        open(top)
        game.run(3000)
        assertTrue("sin traducciones debajo del recuadro", game.shown().isEmpty())
        assertTrue(service.isLive)
        val reads = game.reads.size
        game.run(5000)
        assertEquals("no se lee mientras se edita", reads, game.reads.size)
        assertTrue("nada se guarda antes de confirmar", game.prefs.translationZones(0).isEmpty())
        service.finishRegionEdit(save = true)
        assertNull(box)
        expect("solo la región", "Potion shop")
        assertEquals(listOf("nueva"), ids(game.prefs.activeZones(0)))
    }

    @Test fun `cancelar deja todo exactamente como estaba`() {
        save(listOf(game.zone(top, "a")), listOf(game.zone(bottom, "x")))
        expect("antes", "Potion shop")
        val before = game.prefs.translationZones(0) to game.prefs.exclusionZones(0)
        open(top, "a")
        drag(480, 110, 480, 300)
        service.finishRegionEdit(save = false)
        assertEquals(before, game.prefs.translationZones(0) to game.prefs.exclusionZones(0))
        expect("después", "Potion shop")
    }

    @Test fun `mover y redimensionar una región activa vale solo al confirmar`() {
        save(listOf(game.zone(top, "a")))
        expect("arriba", "Potion shop")
        open(top, "a")
        game.run(200)
        drag(480, 110, 480, 520) // por dentro: se mueve hasta el borde de abajo
        assertEquals(Rect(0, 400, 960, 540), edited())
        assertEquals("sin confirmar no cambia", top, game.prefs.activeZones(0).single().toRect(960, 540))
        service.finishRegionEdit(save = true)
        expect("abajo", "Press the button")
        open(edited0(), "a")
        game.run(200)
        drag(480, 400, 480, 200) // por el borde de arriba: crece
        assertEquals(200f, edited().top.toFloat(), 1f)
        assertEquals(540, edited().bottom)
        service.finishRegionEdit(save = true)
        expect("más alta", "Old sword", "Press the button")
    }

    private fun edited0() = game.prefs.activeZones(0).single().toRect(960, 540)

    @Test fun `el recuadro no se sale de la pantalla ni se encoge hasta desaparecer`() {
        open(Rect(200, 200, 500, 400))
        game.run(200)
        drag(350, 300, 3000, 3000)
        assertEquals(Rect(660, 340, 960, 540), edited())
        drag(960, 440, 0, 440)
        assertTrue("queda un mínimo", edited().width() >= 24)
        service.finishRegionEdit(save = false)
    }

    @Test fun `una exclusión nueva gana a la región y eliminarla recupera su sitio en seguida`() {
        save(listOf(game.zone(screen, "a")))
        expectAll("todo")
        open(bottom, "x", excluded = true)
        service.finishRegionEdit(save = true)
        expect("sin lo excluido", "Potion shop", "Old sword")
        save(listOf(game.zone(screen, "a")))
        expectAll("la recupera")
    }

    @Test fun `editar durante una lectura o una traducción pendientes`() {
        game.ocrMs = 900
        game.translateMs = 1500
        for (wait in listOf(100L, 600L, 1100L, 1800L)) {
            com.yumikata.app.translation.GroupTranslator.clearShared()
            save()
            game.run(wait)
            open(top, "a")
            game.run(4000)
            assertTrue("lo pendiente no se dibuja sobre el editor", game.shown().isEmpty())
            service.finishRegionEdit(save = true)
            expect("tras esperar $wait ms", "Potion shop", ms = 9000)
        }
    }

    @Test fun `detener durante la edición lo cierra todo y se puede volver a empezar`() {
        open(top)
        service.stopCaptureSession("prueba")
        assertNull(box)
        assertNull(service.regionEdit.value)
        assertFalse(service.isLive)
        val reads = game.reads.size
        game.run(3000)
        assertEquals("detenida no lee", reads, game.reads.size)
        assertTrue(game.prefs.translationZones(0).isEmpty())
        service.startLive()
        expectAll("de nuevo")
    }

    @Test fun `el editor también se abre con la traducción detenida, y no la arranca`() {
        service.stopCaptureSession("prueba")
        open(top)
        service.finishRegionEdit(save = true)
        game.run(3000)
        assertFalse(service.isLive)
        assertTrue(game.shown().isEmpty())
        service.startLive()
        expect("empieza con la región", "Potion shop")
    }

    @Test fun `si el editor no se puede abrir la sesión sigue como estaba y queda anotado`() {
        LiveStats.reset()
        assertFalse(service.editRegion(77, game.zone(top, "a"), false))
        assertNull(service.regionEdit.value)
        assertTrue(LiveStats.errors.last().second.contains("editor de regiones"))
        expectAll("sigue")
    }

    // ── Lista ────────────────────────────────────────────────────────────

    @Test fun `varias regiones, juntas y de una en una, hasta quedarse sin ninguna`() {
        val a = game.zone(top, "a")
        val b = game.zone(bottom, "b")
        save(listOf(a, b))
        expect("las dos", "Potion shop", "Press the button")
        save(listOf(b))
        expect("eliminada una", "Press the button")
        save()
        expectAll("eliminada la última activa: pantalla completa")
        save(listOf(a, b), listOf(game.zone(top, "x")))
        expect("combinadas con una exclusión", "Press the button")
        save()
        expectAll("eliminadas todas")
    }

    @Test fun `desactivar vuelve a pantalla completa y reactivar vuelve a la región`() {
        val a = game.zone(top, "a")
        repeat(3) {
            save(listOf(a))
            expect("activa", "Potion shop")
            save(listOf(a.copy(enabled = false)))
            expectAll("desactivada")
        }
    }

    @Test fun `si las exclusiones lo tapan todo se dice, y al quitarlas se traduce otra vez`() {
        save(excluded = listOf(game.zone(Rect(0, 0, 960, 300), "x"), game.zone(Rect(0, 300, 960, 540), "y")))
        expect("nada que leer")
        assertTrue(service.liveProblem.value!!.contains("excluidas"))
        val reads = game.reads.size
        game.run(5000)
        assertEquals("tapada no gasta en leer", reads, game.reads.size)
        save()
        expectAll("de vuelta")
        assertNull(service.liveProblem.value)
        save(listOf(game.zone(top, "a")), listOf(game.zone(Rect(0, 0, 960, 200), "x")))
        game.run(1000)
        assertTrue("tapa la única región", service.liveProblem.value!!.contains("excluidas"))
    }

    @Test fun `cambiar de juego trae sus regiones y sigue traduciendo`() {
        game.choices.setGame("Uno")
        save(listOf(game.zone(top, "a")))
        expect("las de Uno", "Potion shop")
        open(bottom, "b")
        game.choices.setGame("")
        assertNull("cambiar de juego cierra el editor sin guardar", box)
        expectAll("sin juego no hay regiones")
        game.choices.setGame("Uno")
        expect("vuelven", "Potion shop")
        assertEquals(listOf("a"), ids(game.prefs.translationZones(0)))
    }

    @Test fun `cambios muy seguidos con el juego en movimiento acaban en lo último pedido`() {
        game.ocrMs = 300
        game.translateMs = 400
        val a = game.zone(top, "a")
        val b = game.zone(bottom, "b")
        val states = listOf(listOf(a), listOf(b), listOf(a, b), emptyList())
        repeat(24) { i ->
            game.background = Color.rgb(20 + i % 5 * 8, 32, 60)
            save(states[i % 4], if (i % 3 == 0) listOf(a) else emptyList())
            if (i % 5 == 0) { open(top, "c"); game.run(100); service.finishRegionEdit(save = false) }
            game.run(listOf(0L, 50L, 250L, 700L)[i / 4 % 4])
        }
        save(listOf(b))
        expect("la última", "Press the button", ms = 9000)
        save()
        expect("y completa", *all.toTypedArray(), ms = 9000)
    }

    @Test fun `cada cambio provoca una sola lectura nueva con el juego quieto`() {
        val reads = game.reads.size
        save(listOf(game.zone(top, "a")))
        expect("la región", "Potion shop")
        assertTrue("${game.reads.size - reads} lecturas", game.reads.size - reads <= 2)
    }

    // ── Recuperación ─────────────────────────────────────────────────────

    @Test fun `una cancelación ajena o un fallo del motor no dejan la sesión muerta`() {
        for (failure in listOf(CancellationException("cliente cerrado"), IllegalStateException("motor"), OutOfMemoryError("prueba"))) {
            for (inReader in listOf(true, false)) {
                com.yumikata.app.translation.GroupTranslator.clearShared()
                if (inReader) game.failReads = List(2) { failure } else game.failTranslations = List(3) { failure }
                save()
                expect("tras $failure, lectura=$inReader", *all.toTypedArray(), ms = 12_000)
            }
        }
        assertTrue("queda dicho dónde falló: ${LiveStats.errors}", LiveStats.errors.any { "runCycle:" in it.second })
    }

    @Test fun `si falla una y otra vez se dice por qué, y cuando se arregla se recupera sola`() {
        game.failReads = List(6) { IllegalStateException("motor") }
        save()
        game.run(8000)
        assertTrue(service.liveProblem.value.orEmpty(), service.liveProblem.value.orEmpty().contains("falla"))
        expect("recuperada", *all.toTypedArray(), ms = 60_000)
        assertNull(service.liveProblem.value)
    }

    @Test fun `una lectura que no termina no bloquea el cambio de regiones`() {
        game.hangReads = 1
        save()
        game.run(500)
        save(listOf(game.zone(top, "a")))
        game.run(9000)
        assertEquals(setOf("Potion shop"), game.shown())
    }

    @Test fun `una región entera bajo la barra de estado no rompe la sesión`() {
        save(listOf(game.zone(Rect(0, 0, 960, service.getStatusBarHeightForDisplay(0).coerceIn(12, 24)), "a")))
        expect("ahí no hay nada que leer")
        assertNull("no es un fallo", service.liveProblem.value)
        save()
        expectAll("sin ella")
    }

    @Test fun `cerrar y volver a abrir la pantalla de regiones no toca la sesión`() {
        save(listOf(game.zone(top, "a")))
        expect("con región", "Potion shop")
        repeat(2) {
            org.robolectric.Robolectric.buildActivity(com.yumikata.app.ui.RegionsActivity::class.java).setup().pause().stop().destroy()
            expect("abierta y cerrada", "Potion shop")
        }
        assertEquals(listOf("a"), ids(game.prefs.activeZones(0)))
    }
}
