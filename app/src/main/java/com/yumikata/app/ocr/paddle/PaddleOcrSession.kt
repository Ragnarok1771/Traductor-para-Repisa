package com.yumikata.app.ocr.paddle

import android.graphics.Bitmap
import android.util.LruCache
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
        if (!adaptive || max(bitmap.width, bitmap.height) <= QUICK_SIDE) return detect(bitmap, detLimitSide, null)
        // Buscar en pequeño cuesta la cuarta parte, pero pierde la letra diminuta sin avisar. Si aparece letra pequeña o
        // algo que podría serlo, se busca a tamaño completo, y se sigue así hasta que deje de haberla.
        if (!smallText) {
            val rejected = ArrayList<Point>()
            val boxes = detect(bitmap, QUICK_SIDE, rejected)
            if (!doubtful(boxes, rejected)) return boxes
        }
        return detect(bitmap, detLimitSide, null).also { smallText = doubtful(it, emptyList()) }
    }

    private var smallText = false

    private fun detect(bitmap: Bitmap, side: Int, rejected: MutableList<Point>?): List<DbNet.Box> {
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
        val crop = DbNet.warpCrop(srcMat, quad, Cfg.REC_HEIGHT) ?: return null
        return try {
            // Stamp the axis the CTC firing fractions run along with warpCrop's OWN
            // rotation decision (same quad), so the recognizer's char-box geometry can't
            // transpose against the strip it actually read.
            recognizeMat(crop).copy(stripVertical = DbNet.isVerticalQuad(quad))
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
        val px = IntArray(rw * rh)
        scaled.getPixels(px, 0, rw, 0, 0, rw, rh)
        if (scaled != bitmap) scaled.recycle()

        // NCHW, RGB, normalized as (v/255 - mean) / std
        val out = FloatArray(3 * rw * rh)
        val plane = rw * rh
        for (i in 0 until plane) {
            val p = px[i]
            val r = ((p ushr 16) and 0xff) / 255f
            val g = ((p ushr 8) and 0xff) / 255f
            val b = (p and 0xff) / 255f
            out[i] = (r - Cfg.DET_MEAN[0]) / Cfg.DET_STD[0]
            out[plane + i] = (g - Cfg.DET_MEAN[1]) / Cfg.DET_STD[1]
            out[2 * plane + i] = (b - Cfg.DET_MEAN[2]) / Cfg.DET_STD[2]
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
        const val THREADS = 4
        private const val QUICK_SIDE = 960
        /** Letra de unos 20 px en la captura: por debajo, buscar en pequeño empieza a fallar. */
        private const val SMALL_PX = 24

        internal fun doubtful(boxes: List<DbNet.Box>, rejected: List<Point>) = boxes.any { it.thickness < SMALL_PX } ||
            rejected.any { p -> boxes.none { it.aabb.contains(p.x.toInt(), p.y.toInt()) } }

        /** Solo la comparación de motores lo cambia, y vale para las sesiones que se abran después. */
        @Volatile var threads = THREADS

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
            var probCount = 0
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
                }
                prev = best
            }
            val conf = if (probCount > 0) probSum / probCount else 0f
            return CropResult(sb.toString(), conf, chars)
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
            numThread: Int = threads,
            precision: Int = 0,
            recPrecision: Int = precision,
            detLimitSide: Int = Cfg.DET_LIMIT_SIDE,
            adaptive: Boolean = false,
        ): PaddleOcrSession {
            ensureOpenCv()
            val keys = File(keysPath).readLines()
            val det = MnnInterpreter.fromFile(detModelPath, numThread, precision)
            val rec = MnnInterpreter.fromFile(recModelPath, numThread, recPrecision)
            Log.i(TAG, "PaddleOcrSession: det=$detModelPath rec=$recModelPath keys=${keys.size}")
            return PaddleOcrSession(det, rec, keys, detLimitSide, adaptive)
        }
    }
}
