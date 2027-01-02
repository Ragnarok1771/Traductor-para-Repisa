package com.yumikata.app.recursos

import com.yumikata.app.language.UI_LOCALE
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.google.mlkit.nl.translate.TranslateLanguage
import com.yumikata.app.OcrManager
import com.yumikata.app.PlayTranslateApplication
import com.yumikata.app.net.NetworkConnectivity
import com.yumikata.app.Models
import com.yumikata.app.Prefs
import com.yumikata.app.R
import com.yumikata.app.language.LanguagePackCatalogLoader
import com.yumikata.app.language.PackIntegrity
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.language.SourceLanguageProfiles
import com.yumikata.app.ocr.mangaocr.MangaOcrProvisioning
import com.yumikata.app.ocr.registry.OcrModelManager
import com.yumikata.app.ocr.registry.OcrPackModelHelper
import com.yumikata.app.translation.BergamotBackend
import com.yumikata.app.translation.MlKitBackend
import com.yumikata.app.translation.MlKitModelPresence
import com.yumikata.app.translation.TranslationBackendRegistry
import com.yumikata.app.translation.bergamot.BergamotModel
import com.yumikata.app.translation.bergamot.BergamotModelManager
import com.yumikata.app.translation.gemma.GemmaE2BMnnModel
import com.yumikata.app.translation.hymt.HyMt2Model
import com.yumikata.app.translation.llm.ModelHelper
import com.yumikata.app.translation.llm.OnDeviceLlmBackend
import com.yumikata.app.translation.llm.OnDeviceLlmDownloader
import com.yumikata.app.translation.llm.localize
import com.yumikata.app.translation.qwen.Qwen35Mnn2bModel
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class Kind { TRANSLATION, OCR, ADVANCED }

/** Algo descargable. [helper] es nulo solo para los modelos de ML Kit, que gestiona su biblioteca. */
class Resource(
    val id: String,
    val kind: Kind,
    val name: String,
    val description: String,
    val sizeBytes: Long,
    val licence: String,
    internal val helper: ModelHelper?,
)

sealed interface State {
    data object NotInstalled : State
    data object Waiting : State
    /** [total] 0 = la fuente no informa del avance. */
    data class Downloading(val received: Long, val total: Long) : State
    data object Checking : State
    data class Failed(val message: String) : State
    data object Installed : State
    /** Está, pero no pasó la comprobación. */
    data object Damaged : State
}

/** Resultado de probar un par de verdad, sin red de por medio. */
class PairCheck(val ok: Boolean, val message: String)

/**
 * Modelos locales: catálogo, descarga, borrado y comprobación. Descarga de uno
 * en uno en el ámbito de la aplicación, así que cambiar de pantalla no la corta;
 * cerrar el proceso sí, y al repetirla continúa donde quedó.
 */
object ResourceManager {
    /** Tamaño orientativo que publica Google; la biblioteca no da el real. */
    private const val ML_KIT_MODEL_BYTES = 30_000_000L
    private const val SMALL_MODEL_RAM_FLOOR = 700_000_000L
    internal const val ML_KIT_PREFIX = "mlkit-"

    private val _states = MutableStateFlow<Map<String, State>>(emptyMap())
    val states: StateFlow<Map<String, State>> = _states

    private val jobs = ConcurrentHashMap<String, Job>()
    private val oneAtATime = Mutex()

    // ── Catálogo ─────────────────────────────────────────────────────────

    fun resource(ctx: Context, id: String): Resource? {
        if (id.startsWith(ML_KIT_PREFIX)) {
            val language = languageName(id.removePrefix(ML_KIT_PREFIX))
            return Resource(
                id, Kind.TRANSLATION, ctx.getString(R.string.res_mlkit_name, language),
                ctx.getString(R.string.res_mlkit_desc), ML_KIT_MODEL_BYTES, "Google ML Kit", null,
            )
        }
        val entry = LanguagePackCatalogLoader.entryForKey(ctx, id) ?: return null
        val licence = entry.licenses.orEmpty().map { it.license }.distinct().joinToString(", ")
        fun build(kind: Kind, name: String, description: Int, helper: ModelHelper) =
            Resource(id, kind, name, ctx.getString(description), helper.expectedSize(ctx), licence, helper)
        return when {
            id.startsWith(BergamotModel.PREFIX) -> {
                val (from, to) = id.removePrefix(BergamotModel.PREFIX).split('-')
                build(
                    Kind.TRANSLATION, "Bergamot: ${languageName(from)} → ${languageName(to)}",
                    R.string.res_bergamot_desc, BergamotModel("$from-$to"),
                )
            }
            id == HyMt2Model.catalogKey -> build(Kind.ADVANCED, "HY-MT2 1.8B", R.string.res_hymt2_desc, HyMt2Model)
            id == Qwen35Mnn2bModel.catalogKey ->
                build(Kind.ADVANCED, "Qwen 3.5 2B", R.string.res_qwen_desc, Qwen35Mnn2bModel)
            id == GemmaE2BMnnModel.catalogKey ->
                build(Kind.ADVANCED, "Gemma 4 E2B", R.string.res_gemma_desc, GemmaE2BMnnModel)
            id == MangaOcrProvisioning.PACK_KEY ->
                build(Kind.OCR, "MangaOCR", R.string.res_manga_desc, OcrPackModelHelper(id))
            id == "meiki-ja" -> build(Kind.OCR, "Meiki OCR", R.string.res_meiki_desc, OcrPackModelHelper(id))
            else -> build(Kind.OCR, "PaddleOCR (${entry.script})", R.string.res_paddle_desc, OcrPackModelHelper(id))
        }
    }

    /** Lo que sirve para traducir de [source] a [target]. */
    fun forPair(ctx: Context, source: SourceLangId, target: String): List<Resource> {
        val from = SourceLanguageProfiles[source].translationCode
        val ids = LinkedHashSet<String>()
        if (BergamotBackend.supportsNativeRuntime()) {
            BergamotModelManager(ctx).requiredDirections(from, target)?.mapTo(ids) { BergamotModel.PREFIX + it }
        }
        listOf(from, target, TranslateLanguage.ENGLISH).mapTo(ids) { ML_KIT_PREFIX + it }
        ids += ocrIds(ctx, source)
        ids += listOf(HyMt2Model.catalogKey, Qwen35Mnn2bModel.catalogKey, GemmaE2BMnnModel.catalogKey)
        return ids.mapNotNull { resource(ctx, it) }
    }

    private fun ocrIds(ctx: Context, source: SourceLangId): List<String> {
        val keys = OcrModelManager.availableBackends(ctx, source).flatMap { it.packKeys }.distinct()
            .filterNot { LanguagePackCatalogLoader.entryForKey(ctx, it)?.bundled == true }
        return if (source == SourceLangId.JA) keys + MangaOcrProvisioning.PACK_KEY else keys
    }

    /** Todo lo que ocupa sitio ahora, sirva o no para el par actual. */
    suspend fun installed(ctx: Context): List<Resource> {
        val packs = LanguagePackCatalogLoader.load(ctx).packs.filterValues { !it.bundled }.keys
            .mapNotNull { resource(ctx, it) }.filter { it.helper?.isInstalled(ctx) == true }
        val mlKit = MlKitModelPresence.queryDownloadedCodes().sorted().mapNotNull { resource(ctx, ML_KIT_PREFIX + it) }
        return packs + mlKit
    }

    /** Bytes en disco de los modelos, incluidas descargas a medias. */
    fun storageUsed(ctx: Context): Long =
        ctx.noBackupFilesDir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    private fun languageName(code: String) =
        Locale.forLanguageTag(code).getDisplayLanguage(UI_LOCALE).replaceFirstChar { it.uppercase() }

    // ── Estado ───────────────────────────────────────────────────────────

    /** Consulta el disco para los que no están ocupados y actualiza [states]. */
    suspend fun refresh(ctx: Context, resources: List<Resource>) {
        val mlKit = if (resources.any { it.helper == null }) MlKitModelPresence.downloadedCodes() else emptySet()
        val found = resources.associate { r ->
            val present = r.helper?.isInstalled(ctx) ?: (r.id.removePrefix(ML_KIT_PREFIX) in mlKit)
            r.id to if (present) State.Installed else State.NotInstalled
        }
        _states.update { old ->
            old + found.filter { (id, state) ->
                jobs[id]?.isActive != true && !(old[id] is State.Failed && state == State.NotInstalled) &&
                    !(old[id] is State.Damaged && state == State.Installed)
            }
        }
    }

    private fun set(id: String, state: State) = _states.update { it + (id to state) }

    /** Por qué este teléfono no puede con [r], o nulo. */
    fun incompatibility(r: Resource): String? = llmBackend(r)?.hardwareIncompatibilityReason()

    private fun llmBackend(r: Resource): OnDeviceLlmBackend? = when (r.helper) {
        HyMt2Model -> "hymt2_mnn"
        Qwen35Mnn2bModel -> "qwen35_mnn_2b"
        GemmaE2BMnnModel -> "gemma_e2b_mnn"
        else -> null
    }?.let { TranslationBackendRegistry.byId(it) as? OnDeviceLlmBackend }

    // ── Descargar y borrar ───────────────────────────────────────────────

    fun download(ctx: Context, r: Resource): Job {
        val app = ctx.applicationContext as PlayTranslateApplication
        jobs[r.id]?.takeIf { it.isActive }?.let { return it }
        set(r.id, State.Waiting)
        return app.appScope.launch {
            try {
                oneAtATime.withLock { set(r.id, fetch(app, r)) }
            } catch (e: CancellationException) {
                set(r.id, State.NotInstalled)
                throw e
            } catch (e: Exception) {
                set(r.id, State.Failed(downloadError(e, e.message.orEmpty())))
            }
        }.also { jobs[r.id] = it }
    }

    /** Qué hacer, no qué excepción saltó. El detalle técnico queda en el registro. */
    internal fun downloadError(cause: Throwable?, detail: String): String {
        val causes = generateSequence(cause) { it.cause }.take(8).toList()
        return when {
            causes.any { it is javax.net.ssl.SSLException } ->
                "Esta red no permite una conexión segura. Revisa la fecha de la consola o prueba con otra Wi-Fi."
            causes.any { "ENOSPC" in it.message.orEmpty() } -> "No queda espacio en la consola."
            causes.any { it is java.io.IOException } || cause is com.google.mlkit.common.MlKitException ->
                "Se cortó la conexión. Vuelve a intentarlo: se reanuda donde quedó."
            "mismatch" in detail -> "El archivo llegó dañado. Vuelve a descargarlo."
            else -> "No se pudo completar ($detail)."
        }
    }

    private suspend fun fetch(ctx: Context, r: Resource): State {
        val helper = r.helper ?: run {
            // Sin red, ML Kit espera callado y sin poder cancelarse, y las demás descargas detrás de él.
            if (!NetworkConnectivity.isAvailable(ctx)) return State.Failed("No hay conexión a Internet.")
            set(r.id, State.Downloading(0, 0))
            MlKitModelPresence.download(r.id.removePrefix(ML_KIT_PREFIX))
            return State.Installed
        }
        val ramFloor = llmBackend(r)?.totalMemFloorBytes ?: SMALL_MODEL_RAM_FLOOR
        val outcome = OnDeviceLlmDownloader(ctx, helper, ramFloor).run { p ->
            set(
                r.id,
                if (p is OnDeviceLlmDownloader.Progress.Downloading) State.Downloading(p.received, p.total)
                else State.Checking,
            )
        }
        return when (outcome) {
            OnDeviceLlmDownloader.Outcome.Success -> {
                if (r.kind == Kind.OCR) MangaOcrProvisioning.refresh(ctx)
                State.Installed
            }
            OnDeviceLlmDownloader.Outcome.Cancelled -> State.NotInstalled
            is OnDeviceLlmDownloader.Outcome.Refused -> State.Failed(outcome.reason.localize(ctx))
            is OnDeviceLlmDownloader.Outcome.Failed -> State.Failed(downloadError(outcome.cause, outcome.reason))
        }
    }

    /** Google no deja parar una descarga de ML Kit ya empezada. */
    fun canCancel(r: Resource) = r.helper != null || states.value[r.id] !is State.Downloading

    fun cancel(r: Resource) {
        jobs.remove(r.id)?.cancel()
    }

    suspend fun delete(ctx: Context, r: Resource) {
        cancel(r)
        Prefs(ctx).clearOfflineVerified()
        when {
            r.helper == null -> MlKitModelPresence.delete(r.id.removePrefix(ML_KIT_PREFIX))
            r.helper is BergamotModel -> BergamotModelManager(ctx).deleteDirections(setOf(r.helper.direction))
            r.id == MangaOcrProvisioning.PACK_KEY -> {
                r.helper.delete(ctx)
                MangaOcrProvisioning.refresh(ctx)
            }
            r.kind == Kind.OCR -> Models.betweenReadings { OcrModelManager.deleteOcrPack(ctx, r.id) }
            else -> {
                val prefs = Prefs(ctx)
                val backend = llmBackend(r)
                if (prefs.translationEngine == backend?.id) prefs.translationEngine = Prefs.ENGINE_AUTO
                backend?.releaseAfterChosenRun()
                r.helper.delete(ctx)
            }
        }
        set(r.id, State.NotInstalled)
    }

    // ── Comprobar ────────────────────────────────────────────────────────

    /**
     * Vuelve a calcular la huella de cada archivo instalado y la compara con el
     * catálogo. Los modelos que llegan comprimidos solo guardan la huella del
     * comprimido, ya comprobada al descargar: para ellos y para ML Kit se
     * comprueba que sigan completos.
     */
    suspend fun verify(ctx: Context, r: Resource): Boolean = intact(ctx, r).also { ok ->
        if (!ok) Prefs(ctx).clearOfflineVerified()
        set(r.id, if (ok) State.Installed else State.Damaged)
    }

    private suspend fun intact(ctx: Context, r: Resource): Boolean {
        val helper = r.helper ?: return r.id.removePrefix(ML_KIT_PREFIX) in MlKitModelPresence.queryDownloadedCodes()
        if (!helper.isInstalled(ctx)) return false
        val dir = helper.file(ctx)
        return helper.catalogEntry(ctx)?.files.orEmpty().all { expected ->
            val file = File(dir, expected.path)
            file.isFile && PackIntegrity.sha256Hex(file).equals(expected.sha256, ignoreCase = true)
        }
    }

    /** Motor local que contestaría ahora mismo para el par, o nulo si falta un modelo. */
    suspend fun localEngineFor(source: SourceLangId, target: String): String? {
        val from = SourceLanguageProfiles[source].translationCode
        return TranslationBackendRegistry.orderedBackends().firstOrNull {
            !it.requiresInternet && it.isUsable(from, target) &&
                (it.id != MlKitBackend.ID || MlKitModelPresence.hasModelsFor(from, target))
        }?.id
    }

    /** Si [engine] es un modelo avanzado que aún no se ha descargado. */
    fun modelMissingFor(engine: String): Boolean =
        (TranslationBackendRegistry.byId(engine) as? OnDeviceLlmBackend)?.isInstalled() == false

    /** Lo mínimo que hay que bajar para usar el par sin conexión. */
    suspend fun missingFor(ctx: Context, source: SourceLangId, target: String): List<Resource> {
        val hasEngine = localEngineFor(source, target) != null
        val wanted = requiredFor(ctx, source, target).filter { !hasEngine || it.kind == Kind.OCR }
        refresh(ctx, wanted)
        return wanted.filter { states.value[it.id].let { s -> s != State.Installed && s != State.Damaged } }
    }

    /** El motor recomendado para el par, con sus pasos intermedios, y el lector elegido. */
    fun requiredFor(ctx: Context, source: SourceLangId, target: String): List<Resource> {
        val all = forPair(ctx, source, target)
        val ocr = OcrModelManager.selectedBackend(ctx, source)?.packKeys.orEmpty()
        return all.filter { it.helper is BergamotModel }.ifEmpty { all.filter { it.helper == null } } + all.filter { it.id in ocr }
    }

    /**
     * La única vía para decir «listo sin conexión»: dibuja una frase en el idioma
     * de origen, la lee con el OCR elegido y traduce lo leído con el motor local.
     */
    suspend fun checkPair(ctx: Context, source: SourceLangId, target: String): PairCheck {
        val from = SourceLanguageProfiles[source].translationCode
        val prefs = Prefs(ctx)
        fun fail(message: Int, vararg args: Any): PairCheck {
            prefs.setOfflineVerified(source.code, target, 0L)
            return PairCheck(false, ctx.getString(message, *args))
        }
        val engine = localEngineFor(source, target) ?: return fail(R.string.check_no_model)
        val sample = SAMPLES.getValue(source)
        val image = render(sample)
        val text = try {
            OcrManager.instance.recognise(image, source)?.fullText.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return fail(R.string.check_ocr_failed, e.message ?: e.javaClass.simpleName)
        } finally {
            image.recycle()
        }
        if (!readsLike(sample, text)) return fail(R.string.check_ocr_failed, text.ifBlank { "—" })
        val started = System.nanoTime()
        val translated = try {
            TranslationBackendRegistry.translateWith(engine, listOf(text), from, target).single()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return fail(R.string.check_translation_failed, e.cause?.message ?: e.message ?: e.javaClass.simpleName)
        }
        val millis = (System.nanoTime() - started) / 1_000_000
        prefs.setOfflineVerified(source.code, target, System.currentTimeMillis())
        return PairCheck(
            true, ctx.getString(R.string.check_ok, translated.backend.displayName, text, translated.text, millis),
        )
    }

    /** Al menos la mitad de los caracteres de la muestra: leer basura no cuenta como leer. */
    internal fun readsLike(sample: String, read: String): Boolean {
        val expected = sample.filterNot { it.isWhitespace() }.toSet()
        return expected.count { it in read } * 2 >= expected.size
    }

    private fun render(text: String): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 64f; color = Color.WHITE }
        val bitmap = Bitmap.createBitmap(paint.measureText(text).toInt() + 160, 220, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(20, 20, 28))
            drawText(text, 80f, 130f, paint)
        }
        return bitmap
    }

    /** Una por idioma de origen; `ReadyCheckTest` avisa si falta alguna. */
    internal val SAMPLES = mapOf(
        SourceLangId.JA to "今日はいい天気ですね",
        SourceLangId.EN to "The door is locked.",
        SourceLangId.ZH to "今天天气很好",
        SourceLangId.ZH_HANT to "今天天氣很好",
        SourceLangId.KO to "오늘은 날씨가 좋네요",
        SourceLangId.FR to "La porte est fermée.",
        SourceLangId.DE to "Die Tür ist verschlossen.",
        SourceLangId.IT to "La porta è chiusa.",
        SourceLangId.PT to "A porta está trancada.",
        SourceLangId.RU to "Дверь закрыта.",
        SourceLangId.ES to "La puerta está cerrada.",
        SourceLangId.NL to "De deur is op slot.",
        SourceLangId.TR to "Kapı kilitli.",
        SourceLangId.VI to "Cửa đã bị khóa.",
        SourceLangId.ID to "Pintunya terkunci.",
        SourceLangId.SV to "Dörren är låst.",
        SourceLangId.DA to "Døren er låst.",
        SourceLangId.NO to "Døren er låst.",
        SourceLangId.FI to "Ovi on lukossa.",
        SourceLangId.HU to "Az ajtó zárva van.",
        SourceLangId.RO to "Ușa este încuiată.",
        SourceLangId.CA to "La porta està tancada.",
        SourceLangId.PL to "Drzwi są zamknięte.",
        SourceLangId.AR to "الباب مغلق",
        SourceLangId.TH to "ประตูล็อกอยู่",
        SourceLangId.HI to "दरवाज़ा बंद है",
    )
}
