package com.yumikata.app.diagnostics

import com.yumikata.app.Performance
import com.yumikata.app.Prefs
import com.yumikata.app.language.SourceLangId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class DiagnosticsTest {

    @Test fun `una lectura dejada a medias suma su trabajo pero no cuenta como medida`() {
        LiveStats.reset()
        runCatching {
            LiveStats.timed(LiveStats.Stage.OCR) { android.os.SystemClock.sleep(120); throw com.yumikata.app.ocr.core.StaleRead() }
        }
        assertEquals(120L, LiveStats.total(LiveStats.Stage.OCR))
        assertNull(LiveStats.of(LiveStats.Stage.OCR))
    }

    /** El 28 de diciembre un botón pulsado un minuto después de parar aparecía como lo último que ocultó los cuadros. */
    @Test fun `manda el primer motivo de parada, y despues de parar no se oculta nada`() {
        LiveStats.reset()
        assertNull(LiveStats.lastStop)
        LiveStats.stopped("projection_lost")
        LiveStats.stopped("service_destroyed")
        LiveStats.button("BUTTON_A")
        assertTrue(LiveStats.lastStop!!.second, LiveStats.lastStop!!.second.startsWith("la captura se cerró desde Android"))
        assertEquals("se cerró Traductor", LiveStats.laterStop!!.second)
        assertNull(LiveStats.lastButton)
        LiveStats.reset()
        assertNull(LiveStats.lastStop)
        assertNull(LiveStats.laterStop)
        LiveStats.stopped("user")
        assertEquals("se pulsó Detener", LiveStats.lastStop!!.second)
        LiveStats.reset()
    }

    private val ctx get() = RuntimeEnvironment.getApplication()

    /** Una sesión con [reads] lecturas; devuelve su identificador. */
    private fun session(reads: Int): Long {
        LiveStats.reset()
        LiveStats.captured(1920, 1080, continuous = true)
        repeat(reads) { LiveStats.readBy("PaddleOCR (Rápido)") }
        return LiveStats.startedAtMs
    }

    private fun stop() { LiveStats.stopped("user"); SessionReport.save(ctx) }

    private fun saved(id: Long) = SessionReport.saved(ctx).single { it.name == "$id.txt" }.readText()

    private fun await(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!done()) { assertTrue(what, System.nanoTime() < end); Thread.sleep(10) }
    }

    /** Guardadas en la consola, las últimas nada más, y sin nada de lo que se leyó. */
    @Test fun `cada sesion se guarda al detenerla y solo quedan las ultimas`() {
        SessionReport.saved(ctx).forEach { it.delete() }
        // Sin esperar entre una y otra: el identificador no se repite aunque caigan en el mismo milisegundo.
        val ids = (1..SessionReport.KEEP + 2).map { n -> session(n).also { stop(); stop() } }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals("la más reciente primero", ids.takeLast(SessionReport.KEEP).reversed().map { "$it.txt" }, SessionReport.saved(ctx).map { it.name })
        for ((i, id) in ids.withIndex().drop(2)) saved(id).let { assertTrue(it, "han leído de verdad: PaddleOCR (Rápido) (${i + 1})" in it && "se pulsó Detener" in it) }
        SessionReport.saved(ctx).forEach { it.delete() }
    }

    @Test fun `iniciar y detener dos veces en el primer minuto no mezcla nada`() {
        SessionReport.saved(ctx).forEach { it.delete() }
        SessionReport.restMs = 400
        try {
            val a = session(3)
            LiveStats.memoryBefore = 11
            stop()
            val late = LiveStats.startedAtMs
            // La segunda empieza antes de que se mida nada de la primera.
            val b = session(8)
            assertTrue(b > late)
            LiveStats.memoryBefore = 22
            await("la primera cierra su medida") { "Memoria tras descansar" in saved(a) }
            saved(a).let { assertTrue(it, "(3)" in it && "(8)" !in it && "antes de empezar 11 MB" in it && "sin medir, empezó otra sesión antes" in it) }
            stop()
            // Lo que llega después de detener ya no cambia lo guardado.
            LiveStats.readBy("PaddleOCR (Rápido)")
            await("la segunda mide la suya") { "Memoria tras descansar" in saved(b) }
            saved(b).let { assertTrue(it, "(8)" in it && "antes de empezar 22 MB" in it && it.lines().last().matches(Regex("Memoria tras descansar, ya detenida: \\d+ MB")) && "{memoria}" !in it) }
            assertEquals(1, saved(b).lines().count { "tras descansar" in it })
            // Borrada a mano, no reaparece al medir.
            val c = session(1)
            stop()
            SessionReport.saved(ctx).first().delete()
            Thread.sleep(900)
            assertTrue(SessionReport.saved(ctx).none { it.name == "$c.txt" })
        } finally {
            SessionReport.restMs = com.yumikata.app.Models.REST_MS + 5_000
            SessionReport.saved(ctx).forEach { it.delete() }
            LiveStats.reset()
        }
    }

    @Test fun `un permiso cancelado no deja una sesion vacia, y lo que acaba tarde no cuenta en la siguiente`() {
        SessionReport.saved(ctx).forEach { it.delete() }
        LiveStats.reset()
        LiveStats.stopped("denied")
        SessionReport.save(ctx)
        assertTrue(SessionReport.saved(ctx).isEmpty())
        LiveStats.timed(LiveStats.Stage.OCR) { android.os.SystemClock.sleep(50); LiveStats.reset() }
        assertEquals(0L, LiveStats.total(LiveStats.Stage.OCR))
    }

    @Test fun `media y percentil 95`() {
        assertNull(LiveStats.Summary.of(emptyList()))
        val s = LiveStats.Summary.of((1L..100L).toList())!!
        assertEquals(LiveStats.Summary(last = 100, median = 50, p95 = 95, count = 100), s)
        assertEquals(7L, LiveStats.Summary.of(listOf(7L))!!.p95)
    }

    @Test fun `las medidas y los errores no crecen sin limite y se reinician`() {
        LiveStats.reset()
        repeat(500) { LiveStats.add(LiveStats.Stage.READ, it.toLong()); LiveStats.error("fallo $it") }
        assertTrue(LiveStats.of(LiveStats.Stage.READ)!!, LiveStats.of(LiveStats.Stage.READ)!!.startsWith("primera 0 ms · última 499 ms"))
        assertTrue("solo las últimas", LiveStats.of(LiveStats.Stage.READ)!!.endsWith("(300)"))
        assertEquals("lo acumulado sí las cuenta todas", (0L..499L).sum(), LiveStats.total(LiveStats.Stage.READ))
        assertEquals(10, LiveStats.errors.size)
        LiveStats.reset()
        assertNull(LiveStats.of(LiveStats.Stage.READ))
        assertTrue(LiveStats.errors.isEmpty())
    }

    @Test fun `el informe separa lo que falla al leer de lo que falla al traducir`() {
        assertEquals(100, EngineTrial.likeness("HP 120/120", "HP120/120"))
        assertEquals(75, EngineTrial.likeness("Lent", "Lemt"))
        assertEquals(0, EngineTrial.likeness("Lent", ""))
        fun line(kind: String, text: String, answer: String) = EngineTrial.Line(kind, text, answer, 40)
        assertEquals(listOf("cambió el nombre"), EngineTrial.warnings(line("Nombre", "Ryza is here.", "Raíz está aquí.")))
        assertEquals(listOf("perdió 3"), EngineTrial.warnings(line("Cifras", "You got 3 potions", "Tienes pociones")))
        assertTrue(EngineTrial.warnings(line("Estadísticas", "HP 120/120", "HP 120/120")).isEmpty())
        val report = EngineTrial.report(
            listOf(EngineTrial.Translator("Uno", 900, 60, listOf(line("Menú", "Save?", "¿Guardar?")), null)),
            listOf(EngineTrial.Reader("Lector", 300, listOf(line("Menú", "Save?", "Sove?"), line("Diálogo", "It is done.", "It is done")), null)),
        )
        assertTrue(report, "letras bien 92 %" in report && "signos mal 1" in report && "palabras bien 3 de 4" in report && "It is done" !in report && "«Save?» → «Sove?»" in report && "→ ¿Guardar?" in report && "memoria +60 MB" in report)
        val menu = EngineTrial.score(line("Menú", "Ryza's Staff\nATK 1,284\nx12", "ATK 1,234\nRyza'sStaff"))
        assertEquals(EngineTrial.Companion.Score(3, 2, 20, 4, 7, 5, 0, 3, 1, 1, 1), menu)
        assertTrue(EngineTrial.SENTENCES.keys.containsAll(listOf(SourceLangId.JA, SourceLangId.EN)))
    }

    @Test fun `el modo se guarda con su pausa, por juego, y sin elegir es Equilibrado`() {
        val prefs = Prefs(RuntimeEnvironment.getApplication())
        assertEquals(Performance.BALANCED, prefs.performance)
        prefs.setGameGlossary("Atelier", "")
        prefs.switchGame("Atelier")
        prefs.performance = Performance.DIALOGUE
        assertEquals(500L, prefs.captureIntervalMs)
        prefs.switchGame("")
        assertEquals(Performance.BALANCED, prefs.performance)
        assertEquals(1000L, prefs.captureIntervalMs)
        prefs.switchGame("Atelier")
        assertEquals(Performance.DIALOGUE, prefs.performance)
    }

    @Test fun `cambiar la pausa es Personalizado y elegir el modo la repone`() {
        val prefs = Prefs(RuntimeEnvironment.getApplication())
        prefs.captureIntervalSec = 3f
        assertEquals("Personalizado", prefs.paceTitle)
        assertEquals("Mirar no espera la pausa larga", 500L, prefs.lookMs)
        assertEquals(3000L, prefs.readGapMs)
        prefs.performance = prefs.performance
        assertEquals("Equilibrado", prefs.paceTitle)
        assertEquals(0L, prefs.readGapMs)
    }

    /** La aplicación ya lo corrigió al arrancar esta prueba. */
    private fun forgetFix() = RuntimeEnvironment.getApplication().getSharedPreferences(Prefs.FILE, 0).edit().remove("pace_fixed_047").commit()

    @Test fun `la pausa de nueve segundos heredada se corrige una vez, se avisa y se puede recuperar`() {
        val prefs = Prefs(RuntimeEnvironment.getApplication())
        prefs.setGameGlossary("Otro", "")
        prefs.switchGame("Otro")
        prefs.captureIntervalSec = 4f
        prefs.switchGame("")
        prefs.captureIntervalSec = 9f
        prefs.overlayMarginDp = 7
        forgetFix()
        prefs.fixOldPace()
        assertEquals(1f to 9f, prefs.captureIntervalSec to prefs.intervalBeforeFix)
        assertEquals(7, prefs.overlayMarginDp)
        prefs.closeIntervalFix(restore = true)
        assertEquals(9f to null, prefs.captureIntervalSec to prefs.intervalBeforeFix)
        prefs.fixOldPace()
        assertEquals("Lo recuperado a propósito se respeta", 9f, prefs.captureIntervalSec)
        prefs.switchGame("Otro")
        assertEquals("Los otros juegos no se tocan", 4f, prefs.captureIntervalSec)
    }

    @Test fun `una pausa que es la de otro modo no se corrige`() {
        val prefs = Prefs(RuntimeEnvironment.getApplication())
        prefs.captureIntervalSec = 1.5f
        forgetFix()
        prefs.fixOldPace()
        assertEquals(1.5f to null, prefs.captureIntervalSec to prefs.intervalBeforeFix)
    }
}
