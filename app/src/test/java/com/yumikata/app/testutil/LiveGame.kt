package com.yumikata.app.testutil

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import androidx.core.view.children
import com.yumikata.app.CaptureService
import com.yumikata.app.MainActivity
import com.yumikata.app.OcrManager
import com.yumikata.app.OverlayUiController
import com.yumikata.app.Prefs
import com.yumikata.app.RegionEntry
import com.yumikata.app.capture.CaptureBackend
import com.yumikata.app.capture.CaptureBackendResolver
import com.yumikata.app.capture.CaptureSource
import com.yumikata.app.capture.CapturedFrame
import com.yumikata.app.capture.DeliverySignal
import com.yumikata.app.capture.LiveCaptureSource
import com.yumikata.app.capture.StreamKind
import com.yumikata.app.model.TextSegments
import com.yumikata.app.ocr.FrameReader
import com.yumikata.app.ocr.FrameReaders
import com.yumikata.app.ocr.FrameReading
import com.yumikata.app.ocr.ReadRequest
import com.yumikata.app.ocr.core.StillThere
import com.yumikata.app.overlay.OverlayHost
import com.yumikata.app.translation.TranslationBackend
import com.yumikata.app.translation.TranslationBackendRegistry
import com.yumikata.app.ui.Choices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import java.time.Duration

/**
 * Una sesión continua completa sobre un juego dibujado aquí: servicio, ciclo, regiones, caché y ventanas
 * son los de verdad; solo la pantalla, el OCR y el motor de traducción son de mentira. Cada texto del
 * juego es un bloque de un color único y se lee si queda a la vista, así que lo tapado o excluido no se lee.
 *
 * [clean]: el flujo de una sola aplicación, sin nuestras ventanas. Si no, la pantalla entera con ellas.
 */
class LiveGame(private val ctx: Context, private val clean: Boolean) {

    class Word(val text: String, var at: Rect, val color: Int, /** El color entre trazo y trazo; transparente, letras sueltas sobre lo que haya detrás. */ val gap: Int = Color.BLACK)

    /** Una captura con mínimo entre imágenes, como la de accesibilidad; la de proyección casi no lo tiene. */
    var floorMs = 250L

    /** Falso: fotos sueltas, sin nadie que avise de que la pantalla cambió. */
    var signals = true
    var grouped = false

    /** Lo que se dibuja en cada imagen además de las palabras: un fondo animado. */
    var scenery: (Canvas) -> Unit = {}

    private var input: () -> Unit = {}
    fun press() = input()

    val prefs = Prefs(ctx)
    val choices = Choices(ctx)
    val words = ArrayList<Word>()
    var background = Color.rgb(24, 32, 60)
    /** Lo que tarda cada lectura y cada traducción, en el reloj simulado. */
    var ocrMs = 0L
    var translateMs = 0L
    /** Una lectura tarda según lo que mira, como las de verdad; si no, siempre [ocrMs]. */
    var ocrByArea = false

    /** El sistema deja de entregar imágenes. */
    var captureLost = false

    /** Fallos por venir, uno por llamada, y lecturas que se quedan colgadas aunque se cancelen. */
    var failReads = emptyList<Throwable>()
    var failTranslations = emptyList<Throwable>()
    var hangReads = 0

    val reads = ArrayList<List<String>>()
    /** Qué parte de la pantalla miró cada lectura. */
    val surfaces = ArrayList<Float>()
    /** Trabajo de OCR, en lecturas enteras de ocho renglones: buscar va con la superficie y reconocer, con los renglones. */
    var work = 0.0
    var readsNow = 0
    var mostReadsAtOnce = 0
    val translated = ArrayList<String>()

    val host = OverlayHost(ctx, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
    val ui = OverlayUiController(ctx, host)
    private lateinit var controller: ServiceController<CaptureService>
    val service: CaptureService get() = controller.get()

    val width get() = ctx.resources.displayMetrics.widthPixels
    val height get() = ctx.resources.displayMetrics.heightPixels

    fun word(text: String, left: Int, top: Int, color: Int, w: Int = 200, h: Int = 24) =
        Word(text, Rect(left, top, left + w, top + h), color).also { words += it }

    // ── Pantalla ─────────────────────────────────────────────────────────

    /** Un bloque de su color con huecos propios de cada texto, como los trazos de las letras. */
    private fun draw(canvas: Canvas, w: Word) {
        val ink = Paint().apply { color = w.color }
        val gap = Paint().apply { color = w.gap }
        val strokes = java.util.Random(w.text.hashCode().toLong())
        if (w.gap == Color.TRANSPARENT) {
            // Trazos sueltos con su contorno oscuro, como un subtítulo.
            val edge = Paint().apply { color = Color.argb(Color.alpha(w.color), 12, 12, 14) }
            for (pass in 0..1) for (x in w.at.left until w.at.right - 3 step 8) {
                val tall = java.util.Random(w.text.hashCode() * 31L + x - w.at.left).nextInt(3)
                val r = Rect(x, w.at.top + if (tall == 1) 6 else 0, x + 3, w.at.bottom - if (tall == 2) 6 else 0)
                if (x == w.at.left) r.set(x, w.at.top, x + 3, w.at.bottom)
                if (x + 8 >= w.at.right - 3) r.right = w.at.right
                if (pass == 0) canvas.drawRect(Rect(r).apply { inset(-2, -2) }, edge) else canvas.drawRect(r, ink)
            }
            return
        }
        canvas.drawRect(w.at, ink)
        var x = w.at.left + 4
        while (x < w.at.right - 8) {
            if (strokes.nextBoolean()) canvas.drawRect(Rect(x, w.at.top + 2, x + 3, w.at.bottom - 2), gap)
            x += 5
        }
    }

    private var composed = 0

    private fun compose(withOverlays: Boolean): Bitmap {
        // Cada pantalla son 8 MB que la máquina virtual no ve: sin esto no los suelta a tiempo.
        if (++composed % 60 == 0) System.gc()
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(background)
        scenery(canvas)
        for (w in words) draw(canvas, w)
        if (withOverlays) ui.translationOverlayForDisplay(0)?.let { if (it.width > 0) it.draw(canvas) }
        return out
    }

    /** Lo último que el sistema entregó: como en un aparato, una pantalla quieta no entrega nada nuevo. */
    private var latched: Bitmap? = null
    private val seq = MutableStateFlow(0L)
    private val main = Handler(Looper.getMainLooper())
    private val vsync = object : Runnable {
        override fun run() {
            val now = compose(withOverlays = !clean)
            if (latched?.sameAs(now) != true) {
                latched = now
                seq.value++
            }
            main.postDelayed(this, 50)
        }
    }

    val source = object : LiveCaptureSource {
        override val framesIncludeSystemUi get() = !clean
        override val minCaptureIntervalMs get() = floorMs
        override val deliverySignal get() = feed.takeIf { signals }
        private val feed = object : DeliverySignal {
            override fun seqNow() = seq.value
            override var lastServedSeq = 0L
            override suspend fun awaitSeqAfter(seq: Long) { this@LiveGame.seq.first { it > seq } }
        }
        override suspend fun requestRaw(displayId: Int, onCaptured: (() -> Unit)?, maskOwnWindows: Boolean): CapturedFrame? {
            val frame = latched?.takeUnless { captureLost } ?: return null
            feed.lastServedSeq = seq.value
            onCaptured?.invoke()
            return CapturedFrame(frame.copy(Bitmap.Config.ARGB_8888, true), !clean, !clean)
        }
        override suspend fun requestClean(displayId: Int, maskOwnWindows: Boolean) =
            CapturedFrame(compose(withOverlays = false), !clean, false)
        override fun saveToCache(bitmap: Bitmap, displayId: Int): String? = null
        override fun startLoop(displayId: Int, scope: CoroutineScope, onCleanFrame: (CapturedFrame) -> Unit, onRawFrame: (CapturedFrame) -> Unit) = Unit
        override fun requestCleanCapture(displayId: Int) = Unit
        override fun requestCleanCaptureAll() = Unit
        override fun stopLoop(displayId: Int) = Unit
        override fun stopAllLoops() = Unit
        override fun isLoopRunning(displayId: Int) = false
        override val hasAnyLoop = false
        override fun destroy() = Unit
    }

    private val backend = object : CaptureBackend {
        override val captureSource: CaptureSource get() = source
        override val canCaptureWithoutPrompting = true
        override val overlayHost get() = host
        override val overlayUi get() = ui
        override val supportsLiveMode = true
        override val requiresAccessibilityService = false
        override fun canCapture(context: Context, displayId: Int) = displayId == Display.DEFAULT_DISPLAY
        override val fallbackDisplay = Display.DEFAULT_DISPLAY
        override fun startInputMonitoring(displayId: Int, onGameInput: () -> Unit) { input = onGameInput }
        override fun stopInputMonitoring(displayId: Int) = Unit
    }

    // ── OCR y traducción ─────────────────────────────────────────────────

    private val reader = object : FrameReader {
        override suspend fun read(bitmap: Bitmap, request: ReadRequest): FrameReading {
            readsNow++
            mostReadsAtOnce = maxOf(mostReadsAtOnce, readsNow)
            try {
                failReads.firstOrNull()?.let { failReads = failReads.drop(1); throw it }
                if (hangReads > 0) {
                    hangReads--
                    withContext(NonCancellable) { awaitCancellation() }
                }
                // Lo que hay en la imagen es lo que había al hacerla, no al acabar de leerla.
                val words = words.toList()
                // La mitad es buscar el texto y la otra, reconocerlo; en medio se pregunta si sigue ahí.
                val part = bitmap.width * bitmap.height / (width * height).toFloat()
                val ocrMs = if (ocrByArea) (ocrMs * (0.2f + 0.8f * part)).toLong() else ocrMs
                delay(ocrMs / 2)
                work += 0.55 * bitmap.width * bitmap.height / (width * height)
                StillThere.check(words.mapNotNull { find(bitmap, it.color) })
                delay(ocrMs - ocrMs / 2)
                check(!bitmap.isRecycled) { "la imagen se liberó mientras se leía" }
                val single = words.mapNotNull { w ->
                    val at = find(bitmap, w.color) ?: return@mapNotNull null
                    if (at.width() < w.at.width() * 0.8 || at.height() < w.at.height() * 0.8) null
                    else OcrManager.OcrGroup(w.text, at, lines = listOf(OcrManager.LineBox(w.text, at, 0)))
                }
                val groups = if (!grouped) single else com.yumikata.app.ocr.core.FlowGraphStrategy().group(single.map { g ->
                    val box = com.yumikata.app.ocr.core.OcrBox.upright(g.bounds)
                    com.yumikata.app.ocr.core.RecognizedRegion(text = g.text, box = box, orientation = com.yumikata.app.language.TextOrientation.HORIZONTAL, confidence = 0.9f,
                        lines = listOf(com.yumikata.app.ocr.core.RecognizedLine(g.text, box, com.yumikata.app.language.TextOrientation.HORIZONTAL)), origin = com.yumikata.app.ocr.core.RegionOrigin.LINE)
                }, com.yumikata.app.ocr.core.GroupingContext("en", width.toFloat(), false, true)).map { p ->
                    val ls = p.regions.map { r -> single.first { it.text == r.text } }
                    val b = Rect(ls[0].bounds).also { x -> ls.forEach { x.union(it.bounds) } }
                    OcrManager.OcrGroup(ls.joinToString(" ") { it.text }, b, lines = ls.map { OcrManager.LineBox(it.text, it.bounds, 0) })
                }
                reads += groups.map { it.text }
                work += 0.45 * groups.size / 8
                surfaces += bitmap.width * bitmap.height / (width * height).toFloat()
                if (groups.isEmpty()) return FrameReading(null, null)
                return FrameReading(
                    OcrManager.OcrResult(groups.joinToString(" ") { it.text }, TextSegments.ofGroupTexts(groups.map { it.text }), groups), null,
                )
            } finally {
                readsNow--
            }
        }
    }

    private fun find(bitmap: Bitmap, color: Int): Rect? {
        val row = IntArray(bitmap.width)
        val at = Rect(Int.MAX_VALUE, Int.MAX_VALUE, -1, -1)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            val from = row.indexOf(color)
            if (from < 0) continue
            at.set(minOf(at.left, from), minOf(at.top, y), maxOf(at.right, row.lastIndexOf(color) + 1), y + 1)
        }
        return at.takeIf { it.right > 0 }
    }

    private val engine = object : TranslationBackend {
        override val id = "prueba"
        override val displayName = "prueba"
        override val priority = 0
        override val requiresInternet = false
        override val isDegradedFallback = false
        override fun isUsable(source: String, target: String) = true
        override suspend fun translate(text: String, source: String, target: String): String {
            failTranslations.firstOrNull()?.let { failTranslations = failTranslations.drop(1); throw it }
            delay(translateMs)
            translated += text
            return "es:$text"
        }
    }

    // ── Sesión ───────────────────────────────────────────────────────────

    fun start() {
        ctx.setTheme(androidx.appcompat.R.style.Theme_AppCompat)
        prefs.sourceLang = "en"
        prefs.setTarget("es")
        prefs.autoDetectLang = false
        prefs.textFilterEnabled = false
        CaptureBackendResolver.overrideForTest = backend
        FrameReaders.overrideForTest = reader
        TranslationBackendRegistry.init(listOf(engine))
        com.yumikata.app.translation.GroupTranslator.clearShared()
        MainActivity::class.java.getDeclaredField("isInForeground").apply { isAccessible = true }.setBoolean(null, true)
        controller = Robolectric.buildService(CaptureService::class.java).create()
        val projection = service.mediaProjectionController
        projection.javaClass.getDeclaredField("streamKind").apply { isAccessible = true }
            .set(projection, if (clean) StreamKind.CLEAN else StreamKind.CONTAMINATED)
        vsync.run()
        service.startLive()
        check(service.isLive)
    }

    fun close() {
        main.removeCallbacks(vsync)
        service.stopCaptureSession("fin")
        controller.destroy()
        ui.hideAll()
        CaptureBackendResolver.overrideForTest = null
        FrameReaders.overrideForTest = null
        TranslationBackendRegistry.close()
        run(2000)
        ctx.getSharedPreferences("yumikata_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** Deja pasar [ms] del reloj simulado, con tiempo real para los hilos de fondo. */
    fun run(ms: Long) {
        repeat((ms / 50).toInt()) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            // El reloj es simulado y los hilos de fondo no: se les espera, o en una máquina cargada su trabajo contaría como tardanza.
            var turns = 0
            do Thread.sleep(1) while (busy() && ++turns < 200)
        }
    }

    /** Las traducciones que se ven ahora sobre el juego, sin el prefijo del motor. */
    fun shown(): Set<String> = overlayTexts().map { it.removePrefix("es:") }.toSet()

    fun overlayTexts(): List<String> =
        (ui.translationOverlayForDisplay(0) as? ViewGroup)?.children.orEmpty()
            .filterIsInstance<TextView>().map { it.text.toString() }.filter { it.isNotBlank() }.toList()

    fun zone(r: Rect, label: String = "", id: String = label) = RegionEntry(
        label, r.top.toFloat() / height, r.bottom.toFloat() / height, r.left.toFloat() / width, r.right.toFloat() / width, id,
    )

    private val threads = arrayOfNulls<Thread>(256)

    private fun busy(): Boolean {
        val n = generateSequence(Thread.currentThread().threadGroup) { it.parent }.last().enumerate(threads)
        return (0 until n).any { threads[it]!!.state == Thread.State.RUNNABLE && threads[it]!!.name.let { t -> t.startsWith("DefaultDispatcher") || t.startsWith("lector") || t.startsWith("bergamot") } }
    }
}
