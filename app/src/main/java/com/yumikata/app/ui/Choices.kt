package com.yumikata.app.ui

import com.yumikata.app.language.UI_LOCALE
import android.content.Context
import android.hardware.display.DisplayManager
import com.google.mlkit.nl.translate.TranslateLanguage
import androidx.appcompat.app.AppCompatActivity
import com.yumikata.app.CaptureService
import com.yumikata.app.capture.CaptureBackendResolver
import com.yumikata.app.Prefs
import com.yumikata.app.ReadingMode
import com.yumikata.app.language.ChineseScriptVariant
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.ocr.registry.OcrModelManager
import com.yumikata.app.ocr.registry.ocrLabel
import com.yumikata.app.ocr.registry.ocrSummary
import com.yumikata.app.ocr.registry.selectionToken
import com.yumikata.app.reachableDisplays
import com.yumikata.app.translation.GroupTranslator
import com.yumikata.app.translation.LingvaBackend
import com.yumikata.app.translation.MlKitBackend
import com.yumikata.app.translation.TranslationBackendRegistry
import com.yumikata.app.translation.TranslationErrors
import java.util.Locale

/** Las elecciones que comparten la pantalla principal y los ajustes: qué se
 *  puede elegir y qué hay que avisar al cambiarlo con la traducción en marcha. */
class Choices(private val ctx: Context) {

    private val prefs = Prefs(ctx)
    private val service get() = CaptureService.instance

    // ── Idiomas ──────────────────────────────────────────────────────────

    fun sources(): List<Pair<SourceLangId, String>> =
        FIRST_SOURCES.map { it to it.displayName() } +
            (SourceLangId.entries - FIRST_SOURCES.toSet()).map { it to it.displayName() }.sortedBy { it.second }

    fun targets(): List<Pair<String, String>> =
        (FIRST_TARGETS + (TranslateLanguage.getAllLanguages() - FIRST_TARGETS.toSet()).sortedBy(::languageName))
            .flatMap { code ->
                if (code == TranslateLanguage.CHINESE) {
                    listOf(code to "Chino simplificado", ZH_HANT to "Chino tradicional")
                } else {
                    listOf(code to languageName(code))
                }
            }

    val target: String
        get() = if (prefs.targetLang == TranslateLanguage.CHINESE &&
            prefs.targetChineseVariant == ChineseScriptVariant.TRADITIONAL
        ) ZH_HANT else prefs.targetLang

    fun setSource(id: SourceLangId) {
        prefs.sourceLang = id.code
        languagesChanged()
    }

    fun setTarget(code: String) {
        if (code == ZH_HANT) prefs.setTarget(TranslateLanguage.CHINESE, ChineseScriptVariant.TRADITIONAL)
        else prefs.setTarget(code)
        languagesChanged()
    }

    /** Falso si el destino actual no se puede leer en pantalla. */
    fun swap(): Boolean {
        val newSource = SourceLangId.fromCode(target) ?: return false
        val newTarget = if (prefs.sourceLangId == SourceLangId.ZH_HANT) ZH_HANT
            else com.yumikata.app.language.SourceLanguageProfiles[prefs.sourceLangId].translationCode
        prefs.sourceLang = newSource.code
        setTarget(newTarget)
        return true
    }

    private fun languagesChanged() {
        GroupTranslator.reconcileShared(ctx)
        service?.refreshLiveOverlay()
    }

    // ── Motores ──────────────────────────────────────────────────────────

    fun ocrEngines(): List<Pair<String, String>> =
        OcrModelManager.availableBackends(ctx, prefs.sourceLangId).map { it.selectionToken to it.ocrLabel(ctx) }

    val ocrEngine: String?
        get() = OcrModelManager.selectedBackend(ctx, prefs.sourceLangId)?.selectionToken

    fun ocrSummary(token: String): String? =
        OcrModelManager.availableBackends(ctx, prefs.sourceLangId).firstOrNull { it.selectionToken == token }?.ocrSummary()

    fun setOcrEngine(token: String) {
        prefs.setOcrBackendToken(prefs.sourceLangId, token)
        service?.refreshLiveOverlay()
    }

    fun setTranslationEngine(id: String) {
        prefs.translationEngine = id
        engineChanged()
        service?.refreshLiveOverlay()
    }

    /** Elegir el motor en línea es también el permiso para enviar el texto; por eso se pregunta. */
    fun pickEngine(activity: AppCompatActivity, then: () -> Unit) {
        val set = { id: String -> setTranslationEngine(id); then() }
        activity.pick("Motor de traducción", ENGINES, prefs.translationEngine, ::engineSummary) { id ->
            if (id != LingvaBackend.ID) set(id)
            else activity.confirm(
                "¿Traducir en línea?",
                "El texto que se lea del juego se enviará a Google; las imágenes, nunca. Es un servicio gratuito no oficial y " +
                    "puede dejar de funcionar: si falla, traduce un motor local. Con cualquier otro motor no se envía nada.",
                "Activar",
            ) { set(id) }
        }
    }

    private fun engineChanged() {
        TranslationBackendRegistry.setOrder(listOf(prefs.translationEngine))
        TranslationBackendRegistry.resetCooldown(LingvaBackend.ID)
        TranslationErrors.forget(LingvaBackend.ID)
        GroupTranslator.clearShared()
        GroupTranslator.reconcileShared(ctx)
    }

    /** La caché guarda lo que dijo el motor y el glosario se aplica después: no hay nada que tirar. */
    fun glossaryChanged() {
        service?.refreshLiveOverlay()
    }

    // ── Pantalla y presentación ──────────────────────────────────────────

    fun displays(): List<Pair<Int, String>> =
        ctx.getSystemService(DisplayManager::class.java).reachableDisplays().map { d ->
            d.displayId to if (d.displayId == 0) "Pantalla principal (superior)" else "Pantalla ${d.displayId}"
        }

    fun displaySummary(id: Int): String? =
        if (id == 0) "Donde se muestra el juego en las consolas de dos pantallas." else ctx.getSystemService(DisplayManager::class.java).getDisplay(id)?.name

    val display: Int get() = prefs.captureDisplayIds.first()

    fun setDisplay(id: Int) {
        prefs.captureDisplayIds = setOf(id)
        val service = service ?: return
        val live = service.isLive || service.isLiveStartPending
        if (live) service.stopLive()
        service.configureSaved(setOf(id), id)
        if (live) service.startLive()
    }

    fun setPanelOnly(on: Boolean) {
        prefs.hideGameOverlays = on
        service?.onHideGameOverlaysChanged()
    }

    fun setMode(mode: ReadingMode) {
        mode.apply(prefs)
        CaptureBackendResolver.activeOverlayUi?.refreshTranslationStyle()
        service?.refreshLiveOverlay()
    }

    /** La pantalla cuyas regiones cuentan: la que de verdad se captura, que puede no ser la elegida si se desconectó. */
    val regionDisplay: Int
        get() = CaptureBackendResolver.active().capturableTargets(ctx, prefs.captureDisplayIds).firstOrNull() ?: display

    fun regionsChanged() {
        service?.regionsChanged(regionDisplay)
    }

    val regionSummary: String
        get() {
            val read = prefs.activeZones(regionDisplay).size
            val skipped = prefs.activeExclusions(regionDisplay).size
            return when (read) {
                0 -> "Pantalla completa"
                1 -> "1 región"
                else -> "$read regiones"
            } + when (skipped) {
                0 -> ""
                1 -> " · 1 excluida"
                else -> " · $skipped excluidas"
            }
        }

    // ── Perfil del juego ─────────────────────────────────────────────────

    fun setGame(game: String) {
        prefs.switchGame(game)
        engineChanged()
        CaptureBackendResolver.activeOverlayUi?.refreshTranslationStyle()
        regionsChanged()
    }

    /** Elegir, crear o quitar el juego activo; [then] corre después de cada cambio. */
    fun pickGame(activity: AppCompatActivity, then: () -> Unit) = activity.pick(
        "Juego", listOf("" to "Ninguno") + prefs.gameProfiles.map { it to it } + (NEW_GAME to "Añadir un juego…"),
        prefs.gameProfile,
    ) { game ->
        if (game == NEW_GAME) activity.askText("Nombre del juego", "") { typed ->
            val name = typed.trim().ifEmpty { return@askText }
            if (name !in prefs.gameProfiles) prefs.setGameGlossary(name, "")
            setGame(name)
            then()
        } else {
            setGame(game)
            then()
        }
    }

    companion object {
        private const val NEW_GAME = "nuevo juego…"
        private const val ZH_HANT = "zh-Hant"
        private val FIRST_SOURCES = listOf(SourceLangId.JA, SourceLangId.EN)
        private val FIRST_TARGETS = listOf(TranslateLanguage.SPANISH, TranslateLanguage.ENGLISH)

        val PRESENTATIONS = listOf(false to "Sobre el juego", true to "Solo en este panel")

        fun presentationSummary(panelOnly: Boolean): String =
            if (panelOnly) "El juego queda limpio y la traducción se lee en este panel." else "La traducción tapa el texto original, en su mismo sitio."

        val ENGINES = listOf(
            Prefs.ENGINE_AUTO to "Recomendado",
            "bergamot" to "Bergamot",
            MlKitBackend.ID to "ML Kit",
            "hymt2_mnn" to "HY-MT2 1.8B",
            "qwen35_mnn_2b" to "Qwen 3.5 2B",
            "gemma_e2b_mnn" to "Gemma 4 E2B",
            LingvaBackend.ID to "Google (en línea)",
        )

        fun engineSummary(id: String): String = when (id) {
            Prefs.ENGINE_AUTO -> "Sin conexión. Usa Bergamot y, si no conoce tus idiomas, ML Kit."
            "bergamot" -> "Sin conexión. Frases naturales y rápidas."
            MlKitBackend.ID -> "Sin conexión. Muy ligero y con más idiomas; traduce de forma más literal."
            LingvaBackend.ID -> "Gratuito, no oficial. Envía a Google el texto leído; nunca las imágenes."
            else -> "Sin conexión, avanzado. Más natural, pero lento y con mucha memoria: para «Una captura»."
        }

        fun languageName(code: String): String =
            Locale.forLanguageTag(code).getDisplayLanguage(UI_LOCALE).replaceFirstChar { it.uppercase() }
    }
}
