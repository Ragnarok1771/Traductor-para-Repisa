package com.yumikata.app.ocr.paddle

import android.graphics.Bitmap
import android.os.Process
import android.os.SystemClock
import android.util.LruCache
import com.yumikata.app.Zones
import com.yumikata.app.diagnostics.LiveStats
import androidx.core.graphics.scale
import android.graphics.Rect
import android.util.Log
import com.playtranslate.mnn.MnnInterpreter
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.imgproc.Imgproc
import java.io.Closeable
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

//
// PaddleOCR PP-OCRv5 pipeline driver. Backs production via the composable
// detect() + recognizeQuad() halves (PaddleDetector/PaddleRecognizer); the
// detectAndRecognize()/recognizeCrops() entry points below are the original
// spike configs (androidTest).
//
// Wraps two MnnInterpreter sessions: the DBNet detector and the CRNN/SVTR
// recognizer (.mnn files converted from official PaddlePaddle weights, staged
// in the app external files dir). All image pre/post-processing lives here in
// Kotlin; the native MNN shim only runs float tensors. OpenCV supplies the
// DBNet geometry (contours, min-area-rect, perspective-warp) in DbNet.kt.
//
// Two entry points, matching the spike config matrix (paddleocr-spike-scope):
//   - detectAndRecognize: full pipeline (PP detector + PP recognizer), configs
//     2/3. Loses ML Kit symbol boxes (region-level only).
//   - recognizeCrops: recognizer only, over caller-supplied boxes (ML Kit line
//     rects), configs 4/5 hybrid. Detection comes from ML Kit upstream.
//
// Not thread-safe (one MNN Session each); the harness runs configs serially.
//
// Preprocessing constants in Cfg are the canonical PP-OCRv5 inference values,
// verified against each model inference.yml on 2026-05-31:
//   det:  DetResizeForTest resize_long 960; NormalizeImage ImageNet mean/std,
//         scale 1/255; DBPostProcess thresh 0.3 / box_thresh 0.6 / unclip 1.5.
//   rec:  image_shape 3x48xW; CTCLabelDecode; charset index 0 is blank.
//
class PaddleOcrSession private constructor(
    private val det: MnnInterpreter,
    private val rec: MnnInterpreter,
    private val keys: List<String>,
    private val detLimitSide: Int,
    private val adaptive: Boolean,
) : Closeable {

    /** One recognized region: box in ORIGINAL-bitmap coords, text, confidence. */
    data class Region(val box: Rect, val text: String, val confidence: Float)

    /** Full-pipeline result. regions in reading order; fullText joined. */
    data class Result(
        val regions: List<Region>,
        val fullText: String,
        val detMs: Long,
        val recMs: Long,
    )

    /** One decoded character plus the fraction along the recognition strip's reading
     *  axis at which its CTC run *fires* (the run's leading edge — see [decodeCtc]).
     *  [charOffset] is the UTF-16 index of the character's start in the decoded text.
     *  The recognizer maps these to [com.yumikata.app.ocr.core.CharBox]es. */
    data class DecodedChar(val text: String, val charOffset: Int, val firingFraction: Float)

    /** Recognizer result for one crop. [chars] are CTC-derived per-character positions
     *  (empty unless populated by [decodeCtc]); [stripVertical] is warpCrop's rotation
     *  decision — the ground-truth axis the firing fractions run along (set by
     *  [recognizeQuad]; false for the un-rotated rect crops of [recognizeCrops]). */
    data class CropResult(
        val text: String,
        val confidence: Float,
        val chars: List<DecodedChar> = emptyList(),
        val stripVertical: Boolean = false,
        /** La letra menos segura: en un renglón largo la media la esconde. */
        val weakest: Float = 1f,
        /** Cuántas letras no llegan a [DOUBTFUL]. */
        val doubtful: Int = 0,
    )

    // ── Config 2/3: full PaddleOCR pipeline ──────────────────────────────────

    // ── Config 4/5: recognizer only, over caller (ML Kit) boxes ──────────────

    // ── Detect / recognize halves (composable for DetectThenRecognize) ───────

    /** Detection half: run DBNet on [bitmap] and return text-region boxes — each
     *  with its 4-point deskew [DbNet.Box.points] quad + axis-aligned
     *  [DbNet.Box.aabb], in ORIGINAL-bitmap coords. Same pre/post-processing as
     *  [detectAndRecognize]; exposed so the engine layer can compose detection
     *  with a separate recognizer. */
    internal fun detect(bitmap: Bitmap): List<DbNet.Box> {
        val size = bitmap.width * bitmap.height
        if (!adaptive || size < QUICK_FROM || tinyLeft > 0 && size == tinySize) {
            if (size == tinySize && tinyLeft > 0) tinyLeft--
            if (detLimitSide < Cfg.DET_LIMIT_SIDE) LiveStats.quickSearches++ else LiveStats.preciseSearches++
            return detect(bitmap, detLimitSide, null)
        }
        // Buscar a dos tercios cuesta menos de la mitad y casi no pierde nada; a la mitad se escapa la letra diminuta sin dejar rastro.
        // Lo que sale tan pequeño que se leería mal, o no llega a parecer texto, se busca otra vez a tamaño completo, y solo eso.
        val rejected = ArrayList<Rect>()
        val quick = detect(bitmap, min(max(bitmap.width, bitmap.height), detLimitSide) * 2 / 3, rejected)
        LiveStats.quickSearches++
        val zones = doubts(quick, rejected, bitmap.width, bitmap.height)
        if (zones.isEmpty()) return quick
        if (zones.sumOf { it.width() * it.height() } > size * TINY_SHARE) {
            // Casi todo es letra diminuta: las siguientes de esta pantalla van directas a tamaño completo.
            tinySize = size
            tinyLeft = TINY_READS
            LiveStats.preciseSearches++
            return detect(bitmap, detLimitSide, null)
        }
        LiveStats.zonesRepeated += zones.size
        return refined(quick, LiveStats.timed(LiveStats.Stage.TINY) { zones.flatMap { z ->
            val piece = Bitmap.createBitmap(bitmap, z.left, z.top, z.width(), z.height())
            try {
                detect(piece, detLimitSide, null).map { it.movedBy(z.left, z.top) }
            } finally {
                piece.recycle()
            }
        } })
    }

    private var tinySize = 0
    private var tinyLeft = 0

    private fun detect(bitmap: Bitmap, side: Int, rejected: MutableList<Rect>?): List<DbNet.Box> {
        val dp = detPreprocess(bitmap, side)
        val detOut = det.run(dp.data, intArrayOf(1, 3, dp.resizedH, dp.resizedW))
        val (probH, probW) = probMapHW(detOut.shape, dp.resizedH, dp.resizedW)
        return DbNet.boxesFromProbMap(
            prob = detOut.data, h = probH, w = probW,
            scaleX = dp.resizedW.toFloat() / bitmap.width,
            scaleY = dp.resizedH.toFloat() / bitmap.height,
            origW = bitmap.width, origH = bitmap.height, rejected,
        )
    }

    /** Recognition half: perspective-warp the 4-point [quad] (ORIGINAL-bitmap
     *  coords) out of [srcMat] into a height-REC_HEIGHT strip — preserving the
     *  deskew exactly like [detectAndRecognize], NOT the rect-only crop
     *  [recognizeCrops] uses — and recognize it. Returns null on a degenerate
     *  quad. [srcMat] is an RGBA Mat (Utils.bitmapToMat); the caller owns it. */
    internal fun recognizeQuad(srcMat: Mat, quad: Array<Point>): CropResult? {
        // El detector ajusta la caja a la tinta y la última letra o el punto se quedaban en el borde: «Pretty Shel».
        val vertical = DbNet.isVerticalQuad(quad)
        val ends = if (vertical) COLUMN_ENDS else LINE_ENDS
        val once = recognizeStrip(srcMat, quad, ends, 0.0) ?: return null
        if (once.weakest >= DOUBTFUL) return once
        if (!worthAgain(once)) {
            LiveStats.twiceSpared++
            return once
        }
        // Con el fondo en marcha los píxeles cambian y el renglón es el mismo: lo que dio la segunda lectura sigue valiendo.
        val key = once.text to (Math.hypot(quad[1].x - quad[0].x, quad[1].y - quad[0].y) / Math.hypot(quad[3].x - quad[0].x, quad[3].y - quad[0].y) * 2).roundToInt()
        settled.get(key)?.let {
            LiveStats.twiceRemembered++
            return if (it.confidence > once.confidence) it else once
        }
        LiveStats.linesTwice++
        val clock = SystemClock.uptimeMillis()
        val cpu = Process.getElapsedCpuTime()
        val again = recognizeStrip(srcMat, quad, LINE_ENDS, SIDES)
        LiveStats.twiceMs += SystemClock.uptimeMillis() - clock
        LiveStats.twiceCpuMs += Process.getElapsedCpuTime() - cpu
        val best = if (again != null && isBetter(again, once)) again else once
        when {
            best.text != once.text -> LiveStats.twiceBetter++
            again?.text == once.text -> LiveStats.twiceSame++
            else -> LiveStats.twiceDiscarded++
        }
        settled.put(key, best)
        return best
    }

    /** Lo que quedó de cada renglón que ya se leyó dos veces, por su texto y su forma. */
    private val settled = LruCache<Pair<String, Int>, CropResult>(256)

    /** [quad] recortado con esos márgenes y leído. */
    private fun recognizeStrip(srcMat: Mat, quad: Array<Point>, ends: Double, sides: Double): CropResult? {
        val crop = DbNet.warpCrop(srcMat, quad, Cfg.REC_HEIGHT, ends, sides) ?: return null
        return try {
            // Sin el margen, para que cada letra caiga en su sitio de la caja: el alto de la tira es el grosor más los lados.
            val margin = ends * Cfg.REC_HEIGHT / (1 + 2 * sides) / crop.cols()
            // Stamp the axis the CTC firing fractions run along with warpCrop's OWN
            // rotation decision (same quad), so the recognizer's char-box geometry can't
            // transpose against the strip it actually read.
            recognizeMat(crop).let { r ->
                r.copy(
                    stripVertical = DbNet.isVerticalQuad(quad),
                    chars = r.chars.map { it.copy(firingFraction = ((it.firingFraction - margin) / (1 - 2 * margin)).toFloat().coerceIn(0f, 1f)) },
                )
            }
        } finally {
            crop.release()
        }
    }

    // ── Recognizer: one already-cropped, height-48 Mat → text + confidence ───

    /** Soft unsharp-mask kernel, identical to the Vietnamese diacritics recipe
     *  (DiacriticsOcrPreprocessing): `v = (6·center − 4·neighbours) / 2`. Boosts
     *  thin-stroke edges (dakuten/handakuten) without halo overshoot. Applied
     *  per-channel via filter2D so COLOR is preserved (no grayscale) — PP's rec
     *  model wants RGB. No upscale/contrast/invert: just the sharpen, so region
     *  coordinates are untouched and nothing downstream needs rescaling. */
    private val sharpenKernel: Mat by lazy {
        Mat(3, 3, CvType.CV_32F).apply {
            put(0, 0,
                0.0, -0.5, 0.0,
                -0.5, 3.0, -0.5,
                0.0, -0.5, 0.0)
        }
    }

    /** Renglones ya leídos, por sus píxeles exactos: el mismo recorte da siempre el mismo texto. */
    private val known = LruCache<Long, CropResult>(128)

    private fun recognizeMat(crop: Mat): CropResult {
        val key = fingerprint(ByteArray(crop.cols() * crop.rows() * crop.channels()).also { crop.get(0, 0, it) }, crop.cols())
        known.get(key)?.let { LiveStats.linesReused++; return it }
        return readMat(crop).also { known.put(key, it) }
    }

    private fun readMat(crop: Mat): CropResult {
        // Sharpen in place (in-channel) before normalization to preserve fine
        // diacritic detail through the height-48 resample.
        Imgproc.filter2D(crop, crop, -1, sharpenKernel)
        val w = crop.cols()
        val input = recPreprocess(crop, w)
        val out = rec.run(input, intArrayOf(1, 3, Cfg.REC_HEIGHT, w))
        return ctcDecode(out.data, out.shape)
    }

    // ── Detector preprocessing ───────────────────────────────────────────────

    private var pixels = IntArray(0)
    private var input = FloatArray(0)

    private class DetInput(val data: FloatArray, val resizedW: Int, val resizedH: Int)

    /** Resize so the longest side stays within [detLimitSide], both dims
     *  rounded to a multiple of 32, then normalize (RGB, ImageNet mean/std,
     *  NCHW). */
    private fun detPreprocess(bitmap: Bitmap, detLimitSide: Int): DetInput {
        val ow = bitmap.width; val oh = bitmap.height
        var ratio = 1f
        val longest = max(ow, oh)
        if (longest > detLimitSide) ratio = detLimitSide.toFloat() / longest
        fun round32(v: Int): Int = max(32, (v / 32.0).roundToInt() * 32)
        val rw = round32((ow * ratio).roundToInt())
        val rh = round32((oh * ratio).roundToInt())

        val scaled = bitmap.scale(rw, rh)
        // Una pantalla entera son 32 MB entre los dos: se guardan para la siguiente del mismo tamaño.
        if (pixels.size != rw * rh) {
            pixels = IntArray(rw * rh)
            input = FloatArray(3 * rw * rh)
        }
        val px = pixels
        scaled.getPixels(px, 0, rw, 0, 0, rw, rh)
        if (scaled != bitmap) scaled.recycle()

        // NCHW, RGB, normalized as (v/255 - mean) / std
        val out = input
        val plane = rw * rh
        for (i in 0 until plane) {
            val p = px[i]
            out[i] = RED[p ushr 16 and 0xff]
            out[plane + i] = GREEN[p ushr 8 and 0xff]
            out[2 * plane + i] = BLUE[p and 0xff]
        }
        return DetInput(out, rw, rh)
    }

    /** Detector output is single-channel. Pick the two largest dims as H,W in
     *  order; fall back to the resized det dims if the shape is ambiguous. */
    private fun probMapHW(shape: IntArray, fallbackH: Int, fallbackW: Int): Pair<Int, Int> {
        val dims = shape.filter { it > 1 }
        return when {
            dims.size >= 2 -> dims[dims.size - 2] to dims[dims.size - 1]
            else -> fallbackH to fallbackW
        }
    }

    // ── Recognizer preprocessing ─────────────────────────────────────────────

    /** crop is an RGBA Mat already at height Cfg.REC_HEIGHT. Produce NCHW RGB
     *  float normalized to [-1,1], i.e. (v/255 - 0.5) / 0.5. This is correct
     *  for PP-OCRv5 rec: the inference.yml lists NO NormalizeImage op — the
     *  normalization is baked into PaddleOCR's RecResizeImg operator, whose
     *  `resize_norm_img` does exactly `img/255; img -= 0.5; img /= 0.5`. (A
     *  plain v/255 mapping was tried and reverted — it feeds the model a range
     *  it wasn't trained on. The det model is the one with explicit ImageNet
     *  mean/std; rec is [-1,1].) */
    private fun recPreprocess(crop: Mat, w: Int): FloatArray {
        val h = Cfg.REC_HEIGHT
        val ch = crop.channels()
        val buf = ByteArray(w * h * ch)
        crop.get(0, 0, buf)
        val out = FloatArray(3 * w * h)
        val plane = w * h
        for (i in 0 until plane) {
            val base = i * ch
            // Utils.bitmapToMat yields RGBA; extract R,G,B explicitly.
            val r = (buf[base].toInt() and 0xff) / 255f
            val g = (buf[base + 1].toInt() and 0xff) / 255f
            val b = (buf[base + 2].toInt() and 0xff) / 255f
            out[i] = (r - 0.5f) / 0.5f
            out[plane + i] = (g - 0.5f) / 0.5f
            out[2 * plane + i] = (b - 0.5f) / 0.5f
        }
        return out
    }

    // ── CTC greedy decode ────────────────────────────────────────────────────

    /** Resolve the label table for this output width, then run the pure [decodeCtc]. */
    private fun ctcDecode(logits: FloatArray, shape: IntArray): CropResult =
        decodeCtc(logits, shape, labelsFor(shape.filter { it >= 1 }.last()))

    /** Build the label table for recognizer output dimension c. PP-OCR puts
     *  blank at index 0; remaining indices map to the charset, optionally with a
     *  trailing space (use_space_char). Robust to off-by-one around keys.size. */
    private var cachedLabels: List<String>? = null
    private fun labelsFor(c: Int): List<String> {
        cachedLabels?.let { if (it.size == c) return it }
        val out = ArrayList<String>(c)
        out += ""                       // 0 = blank
        for (i in 1 until c) {
            out += keys.getOrElse(i - 1) {
                if (i - 1 == keys.size) " " else ""   // trailing space slot
            }
        }
        cachedLabels = out
        return out
    }

    // ── Reading order ────────────────────────────────────────────────────────

    override fun close() {
        det.close(); rec.close()
    }

    // Canonical PP-OCRv5 inference constants. Verified against inference.yml.
    private object Cfg {
        // Longest-side cap for the detector input (default; per-session override
        // via create()'s detLimitSide). PP's default is 960; raised to 1920 during
        // the JA small-kana experiment (27ef092f) so 1080p frames reach the
        // detector unscaled. The experiment then FALSIFIED the raise — no effect
        // on the kana symptom (docs/paddleocr-kana-research.md empirical table;
        // "detection resolution wasn't the bottleneck") — and the cap never
        // touched recognition detail anyway: rec crops are warped from the
        // ORIGINAL bitmap, so this only changes which boxes are FOUND, at ~4×
        // det compute vs 960 on a 1080p frame (det is the latency sink).
        // Kept at 1920 pending a det-recall A/B across the Paddle languages
        // (OcrAbHarnessTest "detcap-paddle" sweeps 960/1280/1920).
        // Rounded to a multiple of 32 in detPreprocess regardless.
        const val DET_LIMIT_SIDE = 1920
        // NormalizeImage (det): ImageNet mean/std, scale 1/255, RGB order.
        val DET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        val DET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)
        // Recognizer fixed input height (rec image_shape 3 x 48 x W).
        const val REC_HEIGHT = 48
    }

    companion object {
        /** FNV-1a de 64 bits: entre los 128 renglones que se guardan, dos distintos no coinciden en la práctica. */
        internal fun fingerprint(pixels: ByteArray, width: Int): Long =
            pixels.fold(-0x340d631b7bdddcdbL xor width.toLong()) { h, b -> (h xor (b.toLong() and 0xff)) * 0x100000001b3L }

        private const val TAG = "PaddleOcrSession"
        /** (v/255 - media) / desviación, ya calculado para cada nivel de color. */
        private val levels = List(3) { c -> FloatArray(256) { (it / 255f - Cfg.DET_MEAN[c]) / Cfg.DET_STD[c] } }
        private val RED = levels[0]
        private val GREEN = levels[1]
        private val BLUE = levels[2]

        /** Una zona más pequeña que esto se busca siempre a tamaño completo: cuesta muy poco. */
        private const val QUICK_FROM = 300_000
        /** Letra de unos 13 px en la captura: por debajo, buscar a dos tercios la recorta mal. */
        private const val SMALL_PX = 15
        private const val TINY_SHARE = 0.4
        private const val TINY_READS = 10
        private const val AROUND_PX = 24

        /** Dónde hay que mirar otra vez a tamaño completo: letra diminuta, y lo descartado que no es parte de otro texto. */
        internal fun doubts(boxes: List<DbNet.Box>, rejected: List<Rect>, w: Int, h: Int): List<Rect> = Zones.reads(
            (boxes.filter { it.thickness < SMALL_PX }.map { it.aabb } + rejected.filter { r -> boxes.none { it.aabb.contains(r.centerX(), r.centerY()) } })
                .map { Rect(it).apply { inset(-AROUND_PX, -AROUND_PX); intersect(0, 0, w, h) } },
        )

        /** [quick] con lo [found] a tamaño completo en lugar de su letra diminuta. Lo que ya estaba bien no se toca ni se repite. */
        internal fun refined(quick: List<DbNet.Box>, found: List<DbNet.Box>): List<DbNet.Box> {
            fun Rect.holds(r: Rect) = contains(r.centerX(), r.centerY())
            val (small, good) = quick.partition { it.thickness < SMALL_PX }
            val new = found.filter { n -> good.none { it.aabb.holds(n.aabb) || n.aabb.holds(it.aabb) } }
            return good + small.filter { s -> new.none { it.aabb.holds(s.aabb) } } + new
        }

        /** Márgenes de la lectura, medidos en docs/0.4.9/INFORME_TECNICO.md. */
        private const val LINE_ENDS = 0.15
        private const val COLUMN_ENDS = 0.3
        private const val SIDES = 0.1
        /** Con una letra menos segura que esto el renglón se lee otra vez, con otro recorte y una sola vez. */
        private const val DOUBTFUL = 0.8f

        /** Por debajo de esto no es un renglón con una letra dudosa: son piedras, ramas o adornos, y releerlos no los convierte en texto. */
        private const val PROMISING = 0.6f

        /** Si una segunda lectura puede servir: parece texto de verdad, con letras que traducir, y solo falla una parte. */
        internal fun worthAgain(once: CropResult): Boolean {
            val letters = once.text.count { it.isLetter() }
            return letters >= 2 && once.confidence >= PROMISING && once.doubtful * 2 <= once.chars.size
        }

        /** La segunda lectura solo vale si es más segura en todo y no ha perdido letras. */
        internal fun isBetter(again: CropResult, once: CropResult) =
            again.confidence > once.confidence && again.weakest > once.weakest && again.text.length >= once.text.length

        /** Pure CTC greedy decode (no session state; [labels] is the resolved table,
         *  index 0 = blank). [logits] is shape 1,T,C (softmax already applied for
         *  mobile; argmax is invariant). Per-timestep argmax, collapse repeats, drop
         *  blank. Emission fires on `best != prev` — the FIRST timestep of a glyph's
         *  run — so each [DecodedChar.firingFraction] = (ti+0.5)/t is the run's LEADING
         *  edge, not its center (peaky CTC usually makes runs length-1, so the bias is
         *  ~one stride). [DecodedChar.charOffset] is the UTF-16 index of the character
         *  in the decoded text. Confidence is the mean max-prob over kept timesteps.
         *  Unit-pinned by PaddleCtcDecodeTest. */
        internal fun decodeCtc(logits: FloatArray, shape: IntArray, labels: List<String>): CropResult {
            val dims = shape.filter { it >= 1 }
            val c = dims.last()
            val t = if (dims.size >= 2) dims[dims.size - 2] else if (c > 0) logits.size / c else 0

            val sb = StringBuilder()
            val chars = ArrayList<DecodedChar>()
            var prev = -1
            var probSum = 0f
            var weakest = 1f
            var probCount = 0
            var doubtful = 0
            for (ti in 0 until t) {
                val off = ti * c
                var best = 0; var bestV = logits[off]
                for (ci in 1 until c) {
                    val v = logits[off + ci]
                    if (v > bestV) { bestV = v; best = ci }
                }
                if (best != 0 && best != prev) {
                    val label = labels[best]
                    chars += DecodedChar(text = label, charOffset = sb.length, firingFraction = (ti + 0.5f) / t)
                    sb.append(label)
                    probSum += bestV; probCount++
                    weakest = minOf(weakest, bestV)
                    if (bestV < DOUBTFUL) doubtful++
                }
                prev = best
            }
            val conf = if (probCount > 0) probSum / probCount else 0f
            return CropResult(sb.toString(), conf, chars, weakest = weakest, doubtful = doubtful)
        }

        @Volatile private var cvLoaded = false
        private fun ensureOpenCv() {
            if (!cvLoaded) synchronized(this) {
                if (!cvLoaded) {
                    check(OpenCVLoader.initLocal()) { "OpenCV initLocal() failed" }
                    cvLoaded = true
                    Log.i(TAG, "OpenCV initialized: ${Core.VERSION}")
                }
            }
        }

        /**
         * @param precision MnnInterpreter precision flag for the DETECTOR (and the
         *   recognizer's default): 0 Normal/fp32, 1 High, 2 Low-fp16.
         * @param recPrecision recognizer override. Mixed precision (det 2, rec 0)
         *   targets the det stage — Paddle's latency sink — while keeping CTC
         *   recognition at fp32, where precision loss shows up as changed readings.
         * @param detLimitSide longest-side cap for the detector input (see
         *   [Cfg.DET_LIMIT_SIDE]); non-default values are for the A/B harness.
         */
        fun create(
            detModelPath: String,
            recModelPath: String,
            keysPath: String,
            precision: Int = 0,
            recPrecision: Int = precision,
            detLimitSide: Int = Cfg.DET_LIMIT_SIDE,
            adaptive: Boolean = false,
        ): PaddleOcrSession {
            ensureOpenCv()
            val keys = File(keysPath).readLines()
            val det = MnnInterpreter.fromFile(detModelPath, precision = precision)
            val rec = MnnInterpreter.fromFile(recModelPath, precision = recPrecision)
            Log.i(TAG, "PaddleOcrSession: det=$detModelPath rec=$recModelPath keys=${keys.size}")
            return PaddleOcrSession(det, rec, keys, detLimitSide, adaptive)
        }
    }
}
