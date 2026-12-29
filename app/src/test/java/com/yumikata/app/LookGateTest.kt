package com.yumikata.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.view.Display
import androidx.test.core.app.ApplicationProvider
import com.yumikata.app.capture.CaptureLifecycle
import com.yumikata.app.capture.CapturedFrame
import com.yumikata.app.capture.LiveCaptureSource
import com.yumikata.app.ocr.FrameReader
import com.yumikata.app.ocr.FrameReaders
import com.yumikata.app.ocr.FrameReading
import com.yumikata.app.ocr.ReadRequest
import com.yumikata.app.ocr.ReaderAttribution
import com.yumikata.app.translation.FakeOnlineBackend
import com.yumikata.app.translation.TranslationBackendRegistry
import kotlinx.coroutines.CoroutineScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import java.time.Duration

/**
 * [LookGate] en los dos modos en vivo ([PinholeOverlayMode], [ReconcilerLiveMode]), ciclo a ciclo: una pantalla
 * que no cambia no se vuelve a leer, un cambio de texto sí, y lo que ya no está en pantalla no se enseña.
 * Las capturas y el lector son de mentira; el reconciliador va con el panel, que no pinta nada.
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE) // la caja solo se dibuja si el texto cabe: hacen falta métricas reales
class LookGateTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private var service: ServiceController<CaptureService>? = null
    private lateinit var svc: CaptureService
    private lateinit var controller: OverlayUiController
    private val source = Frames()
    private val reader = ScriptedReader()
    private var mode: LiveMode? = null

    /** A capture source that serves [screen] to every grab and counts the
     *  grabs. Its frames are a task mirror's: no system UI, none of our own
     *  windows. */
    private class Frames : LiveCaptureSource {
        lateinit var screen: Bitmap
        /** Lo que Traductor tiene pintado, que en una consola sale en la captura a través de los agujeritos. */
        var overlay: () -> Bitmap? = { null }
        var grabs = 0
        override val minCaptureIntervalMs = 500L
        override val framesIncludeSystemUi = false
        override val hasAnyLoop = false
        private fun grab(): CapturedFrame {
            grabs++
            val shot = screen.copy(Bitmap.Config.ARGB_8888, true)
            overlay()?.let { o ->
                for (y in 0 until shot.height) for (x in 0 until shot.width) {
                    val c = o.getPixel(x, y)
                    if (Color.alpha(c) == 255) shot.setPixel(x, y, androidx.core.graphics.ColorUtils.blendARGB(shot.getPixel(x, y), c, .5f))
                }
            }
            return CapturedFrame(
                shot,
                includesSystemUi = false, includesOwnOverlays = false,
            )
        }
        override suspend fun requestClean(displayId: Int, maskOwnWindows: Boolean) = grab()
        override suspend fun requestRaw(displayId: Int, onCaptured: (() -> Unit)?, maskOwnWindows: Boolean) = grab()
        override fun saveToCache(bitmap: Bitmap, displayId: Int): String? = null
        override fun destroy() {}
        override fun startLoop(
            displayId: Int,
            scope: CoroutineScope,
            onCleanFrame: (CapturedFrame) -> Unit,
            onRawFrame: (CapturedFrame) -> Unit,
        ) {}
        override fun requestCleanCapture(displayId: Int) {}
        override fun requestCleanCaptureAll() {}
        override fun stopLoop(displayId: Int) {}
        override fun stopAllLoops() {}
        override fun isLoopRunning(displayId: Int) = false
    }

    /** Finds [text] in every frame (null = no text), and counts its reads. */
    private class ScriptedReader : FrameReader {
        var text: String? = null
        var reads = 0
        private val me = ReaderAttribution("Scripted", "scripted")
        override suspend fun read(bitmap: Bitmap, request: ReadRequest): FrameReading {
            reads++
            val t = text ?: return FrameReading(null, me)
            val bounds = Rect(40, 150, 200, 170)
            val group = OcrManager.OcrGroup(
                text = t, bounds = bounds,
                lines = listOf(OcrManager.LineBox(text = t, bounds = bounds, groupIndex = 0)),
            )
            return FrameReading(
                OcrManager.OcrResult(fullText = t, segments = emptyList(), groups = listOf(group)),
                me,
            )
        }
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** One capture interval: one cycle. */
    private fun cycle() = idle(1_000)

    @Before fun setUp() {
        ctx.getSharedPreferences("yumikata_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs(ctx).captureDisplayIds = setOf(Display.DEFAULT_DISPLAY)
        TranslationCache.shared.resetForTest()
        TranslationBackendRegistry.init(listOf(FakeOnlineBackend(id = "fake", priority = 10)))
        // The tiers render through, and take their input from, the overlay
        // host: the accessibility backend's, the default one.
        val a11y = Robolectric.buildService(PlayTranslateAccessibilityService::class.java).create()
        PlayTranslateAccessibilityService.instance = a11y.get()
        controller = a11y.get().overlayUiController
        val built = Robolectric.buildService(CaptureService::class.java).create()
        service = built
        svc = built.get()
        svc.configureSaved(Display.DEFAULT_DISPLAY)
        FrameReaders.overrideForTest = reader
        source.screen = frame()
    }

    @After fun tearDown() {
        mode?.stop()
        mode = null
        FrameReaders.overrideForTest = null
        service?.destroy()
        service = null
        controller.hideAll()
        PlayTranslateAccessibilityService.instance = null
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        TranslationBackendRegistry.close()
        TranslationCache.shared.resetForTest()
        ctx.getSharedPreferences("yumikata_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    // ── Frames ─────────────────────────────────────────────────────────

    private val w = 320
    private val h = 240

    /** A game-like frame, a two-tone checker; [dot] sets one pixel white,
     *  [bar] draws a white rect (text coming up), [fill] replaces the
     *  checker. */
    private fun frame(dot: Boolean = false, bar: Boolean = false, fill: Int? = null, stroke: Int = 3): Bitmap {
        val dark = Color.rgb(40, 40, 40)
        val light = Color.rgb(200, 200, 200)
        val px = IntArray(w * h) { i ->
            fill ?: if (((i % w) / 8 + (i / w) / 8) % 2 == 0) dark else light
        }
        if (dot) px[120 * w + 160] = Color.WHITE
        if (bar) for (y in 150 until 170) for (x in 40 until 200) px[y * w + x] = if (x / stroke % 2 == 0) Color.WHITE else Color.BLACK
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        b.setPixels(px, 0, w, 0, 0, w, h)
        return b
    }

    // ── The tiers ──────────────────────────────────────────────────────

    private fun startPinhole() {
        mode = PinholeOverlayMode(svc, Display.DEFAULT_DISPLAY, streamSource = { source }).also { it.start() }
        idle(300) // dos capturas iguales: la pantalla está quieta
        assertEquals("the first look read", 1, reader.reads)
    }

    private fun startReconciler() {
        mode = ReconcilerLiveMode(
            svc, Display.DEFAULT_DISPLAY, PanelPresenter(svc, Display.DEFAULT_DISPLAY),
            streamSource = { source },
        ).also { it.start() }
        idle(300) // dos capturas iguales: la pantalla está quieta
        assertEquals("the first look read", 1, reader.reads)
    }

    /** Runs [cell] on each tier in turn, from a fresh screen and a fresh
     *  memo (a refresh forgets the last tier's). */
    private fun eachTier(cell: () -> Unit) {
        for (start in listOf(::startPinhole, ::startReconciler)) {
            start()
            cell()
            mode?.stop()
            mode = null
            idle(2_000)
            svc.refreshLiveOverlay()
            reader.reads = 0
            reader.text = null
            source.grabs = 0
            source.screen = frame()
        }
    }

    // ── Casos ─────────────────────────────────────────────────────────

    private fun shownTexts() = mode!!.getCachedState()?.boxes?.map { it.sourceText }.orEmpty()

    @Test fun `una pantalla quieta sin texto se lee una vez, y el repaso de seguridad no encuentra que leer`() = eachTier {
        val grabs = source.grabs
        repeat(PinholeCalibration.GATE_RECONCILE_EVERY_SKIPS / 2 - 2) { cycle() } // en cada pausa se mira dos veces
        assertEquals(1, reader.reads)
        assertTrue("se sigue mirando", source.grabs >= grabs + 20)
        repeat(5) { cycle() }
        assertEquals("el repaso compara y no lee", 1, reader.reads)
        val reused = com.yumikata.app.diagnostics.LiveStats.reusedReads
        repeat(40) { cycle() }
        assertTrue("y casi nunca llega a eso", com.yumikata.app.diagnostics.LiveStats.reusedReads - reused <= 2)
    }

    @Test fun `un cambio del tamano de un texto se lee, un punto suelto no`() = eachTier {
        cycle()
        source.screen = frame(dot = true)
        repeat(3) { cycle() }
        assertEquals(1, reader.reads)
        source.screen = frame(bar = true)
        repeat(3) { cycle() }
        assertEquals("se lee una vez y la nueva pasa a ser la vista", 2, reader.reads)
        source.screen = frame()
        repeat(3) { cycle() }
        assertEquals("la primera pantalla ya se leyó: se reconoce", 2, reader.reads)
    }

    @Test fun `un texto que ya esta traducido y no cambia no se vuelve a leer`() {
        startReconciler()
        reader.text = "こんにちは。"
        source.screen = frame(bar = true)
        repeat(3) { cycle() }
        assertEquals(listOf("こんにちは。"), shownTexts())
        val before = reader.reads
        repeat(10) { cycle() }
        assertEquals(before, reader.reads)
    }

    @Test fun `cambiar motor o ajustes vuelve a leer la misma pantalla`() = eachTier {
        cycle()
        mode!!.refresh()
        repeat(3) { cycle() }
        assertEquals(2, reader.reads)
    }

    @Test fun `el dialogo desaparece y el siguiente sale en cuanto se mira`() {
        for (start in listOf(::startPinhole, ::startReconciler)) {
            reader.reads = 0
            start()
            reader.text = "こんにちは"
            source.screen = frame(bar = true)
            repeat(2) { cycle() }
            assertEquals(listOf("こんにちは"), shownTexts())
            reader.text = null
            source.screen = frame()
            if (mode is PinholeOverlayMode) mode!!.dismiss()
            repeat(4) { cycle() }
            assertEquals(emptyList<String>(), shownTexts())
            reader.text = "こんにちは元気。"
            source.screen = frame(bar = true, stroke = 5)
            repeat(2) { cycle() }
            assertEquals(listOf("こんにちは元気。"), shownTexts())
            mode!!.stop()
            idle(2_000)
            source.screen = frame()
            reader.text = null
        }
    }

    /** Un traductor de tres segundos y un diálogo que avanza antes de que termine. */
    @org.robolectric.annotation.Config(qualifiers = "w320dp-h240dp-mdpi") // la pantalla mide lo que la captura
    @Test fun `la traduccion de una frase que ya no esta se abandona y sale la nueva`() {
        val done = ArrayList<String>()
        TranslationBackendRegistry.init(listOf(object : com.yumikata.app.translation.TranslationBackend {
            override val id = "lento"
            override val displayName = "Lento"
            override val priority = 1
            override val requiresInternet = false
            override val isDegradedFallback = false
            override fun isUsable(source: String, target: String) = true
            override suspend fun translate(text: String, source: String, target: String): String {
                kotlinx.coroutines.delay(3_000)
                done += text
                return "T:$text"
            }
        }))
        for (start in listOf(::startPinhole, ::startReconciler)) {
            done.clear()
            reader.reads = 0
            TranslationCache.shared.resetForTest()
            start()
            source.overlay = { if (mode is PinholeOverlayMode) controller.renderTranslationOverlayOffscreen(Display.DEFAULT_DISPLAY) else null }
            reader.text = "最初の言葉です。"
            source.screen = frame(bar = true)
            idle(1_500)
            reader.text = "次の言葉が来た。"
            source.screen = frame(fill = Color.rgb(10, 60, 120))
            idle(9_000)
            assertEquals(mode!!.javaClass.simpleName, listOf("次の言葉が来た。"), done)
            assertEquals(listOf("T:次の言葉が来た。"), mode!!.getCachedState()!!.boxes.map { it.translatedText })
            mode!!.stop()
            idle(2_000)
            source.screen = frame()
            reader.text = null
        }
    }

    // ── La decisión sola ───────────────────────────────────────────────

    private val all = Rect(0, 0, w, h)

    /** El fondo se mueve entero en cada captura; con [box], un recuadro quieto encima. */
    private fun scene(step: Int, box: Int? = null): Bitmap {
        val px = IntArray(w * h) { i -> if (((i % w + step * 11) / 16 + (i / w) / 16) % 2 == 0) Color.DKGRAY else Color.LTGRAY }
        if (box != null) for (y in 160 until 230) for (x in 0 until w)
            px[y * w + x] = if (y in 180..205 && (x / 4 * (box and 0xFF or 7)) % 11 < 4) Color.GREEN else box
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, w, 0, 0, w, h) }
    }

    /** Un minuto de juego mirado como lo mira el ciclo: enseguida mientras espera, y si no al ritmo del modo. */
    private fun readsIn(mode: Performance, seconds: Int, shotAt: (Long) -> Bitmap): List<Long> {
        val gate = LookGate()
        val reads = ArrayList<Long>()
        var now = 10_000L
        while (now < 10_000 + seconds * 1_000) {
            val look = gate.look(shotAt(now - 10_000), all, emptyList(), mode, now)
            if (look == LookGate.Look.READ) {
                reads += now - 10_000
                gate.read(foundNew = false, atMs = now)
            }
            now += if (look == LookGate.Look.SETTLING) LookGate.STEP_MS else (mode.intervalSec * 1000).toLong()
        }
        return reads
    }

    @Test fun `en una escena que no para cada modo lee menos veces de las que mira`() {
        val reads = Performance.entries.associateWith { readsIn(it, 60) { t -> scene((t / 50).toInt()) }.size }
        println("Lecturas en un minuto de escena en movimiento: $reads")
        // Solo el repaso de seguridad: en la 0.4.8 eran de 10 a 16, de 18 a 32 y de 36 a 50.
        assertTrue("$reads", reads.getValue(Performance.BATTERY) in 2..5)
        assertTrue("$reads", reads.getValue(Performance.BALANCED) in 3..7)
        assertTrue("$reads", reads.getValue(Performance.DIALOGUE) in 6..14)
    }

    @Test fun `un dialogo nuevo sobre un fondo animado se lee dentro del plazo del modo`() {
        for (mode in Performance.entries) {
            val reads = readsIn(mode, 40) { t -> scene((t / 50).toInt(), if (t < 20_300) Color.BLACK else Color.WHITE) }
            val wait = reads.first { it >= 20_300 } - 20_300
            assertTrue("$mode: $wait ms", wait <= mode.intervalSec * 2_000 + 500)
        }
    }

    @Test fun `mientras entra un menu no se lee, y al llegar se lee una vez`() {
        for (mode in Performance.entries) {
            val reads = readsIn(mode, 20) { t -> menuAt((10_000 + 700 - t).coerceIn(0, 700).toInt() / 5) }
            val after = reads.filter { it > 9_000 }
            assertEquals("$mode $reads", 1, after.size)
            assertTrue("$mode $reads", after[0] in 10_700..10_800 + (mode.intervalSec * 1000).toLong())
        }
    }

    private fun menuAt(shift: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
        eraseColor(Color.rgb(20, 20, 60))
        for (row in 0 until 5) for (x in 20 until 170) for (y in 0 until 14) {
            if ((x * 7 + row * 13) % 5 < 2 && x + shift < w) setPixel(x + shift, 20 + row * 40 + y, Color.WHITE)
        }
    }

    @Test fun `lo excluido puede moverse sin que se lea`() {
        val gate = LookGate()
        gate.look(scene(0), all, listOf(all), Performance.DIALOGUE, 0)
        gate.read(true, 0)
        repeat(10) { assertEquals(LookGate.Look.SKIP, gate.look(scene(it), all, listOf(all), Performance.DIALOGUE, 1_000L * it)) }
    }

    @Test fun `el relieve distingue otro texto del mismo con menos luz`() {
        val sampler = Relief.Sampler()
        val was = sampler.sample(menuAt(0), all)
        val rows = Rect(0, 0, w, h)
        assertTrue(sampler.sample(menuAt(3), all).difference(was, rows) > Relief.GONE)
        val dim = menuAt(0).also { b -> for (x in 0 until w) for (y in 0 until h) b.setPixel(x, y, androidx.core.graphics.ColorUtils.blendARGB(b.getPixel(x, y), Color.BLACK, .4f)) }
        assertTrue(sampler.sample(dim, all).difference(was, rows) < Relief.GONE)
        assertTrue(sampler.sample(menuAt(0), all).differing(was, null).none { it })
        assertTrue(!sampler.sample(menuAt(0).apply { for (y in 20..34) setPixel(60, y, Color.WHITE); for (y in 20..34) setPixel(62, y, Color.rgb(20, 20, 60)) }, all).differing(was, null).none { it })
    }

    @Test fun `a refresh that meets a black frame still asks about the screen that comes back`() {
        startReconciler()
        cycle()
        assertEquals(1, reader.reads)
        val screen = source.screen
        // The tier handles a black frame without a read, so the refresh's
        // question is still owed when the screen returns as it was.
        source.screen = frame(fill = Color.BLACK)
        mode!!.refresh()
        repeat(2) { cycle() }
        assertEquals("a black frame is not read", 1, reader.reads)
        source.screen = screen
        cycle()
        assertEquals(2, reader.reads)
    }
}
