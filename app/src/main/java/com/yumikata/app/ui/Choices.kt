package com.yumikata.app.ui

import com.yumikata.app.language.UI_LOCALE
import android.content.Context
import android.hardware.display.DisplayManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.yumikata.app.CaptureService
import com.yumikata.app.Prefs
import com.yumikata.app.language.ChineseScriptVariant
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.ocr.registry.OcrModelManager
import com.yumikata.app.ocr.registry.ocrLabel
import com.yumikata.app.ocr.registry.selectionToken
import com.yumikata.app.reachableDisplays
import com.yumikata.app.translation.GroupTranslator
import com.yumikata.app.translation.MlKitBackend
import com.yumikata.app.translation.OnlineServiceMutations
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

    fun setOcrEngine(token: String) {
        prefs.setOcrBackendToken(prefs.sourceLangId, token)
        service?.refreshLiveOverlay()
    }

    fun setTranslationEngine(id: String) {
        prefs.translationEngine = id
        OnlineServiceMutations.applyOnlineOrder(ctx)
        GroupTranslator.clearShared()
        GroupTranslator.reconcileShared(ctx)
        service?.refreshLiveOverlay()
    }

    fun glossaryChanged() {
        GroupTranslator.clearShared()
        service?.refreshLiveOverlay()
    }

    // ── Pantalla y presentación ──────────────────────────────────────────

    fun displays(): List<Pair<Int, String>> =
        ctx.getSystemService(DisplayManager::class.java).reachableDisplays().map { d ->
            d.displayId to if (d.displayId == 0) "Pantalla principal (superior)" else "Pantalla ${d.displayId} (${d.name})"
        }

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

    fun setRegion(id: String) {
        prefs.setSelectedRegionIdForDisplay(display, id)
        service?.regionsChanged(display)
        service?.refreshLiveOverlay()
    }

    val region: String get() = prefs.selectedRegionIdForDisplay(display).ifEmpty { Prefs.DEFAULT_REGION_LIST[0].id }

    fun regions(): List<Pair<String, String>> = prefs.getRegionList()
        .filter { !it.id.startsWith("propia-") || it.id == "propia-$display" }
        .map { it.id to if (it.id.startsWith("propia-")) "Mi zona dibujada" else it.displayName(ctx) }

    companion object {
        private const val ZH_HANT = "zh-Hant"
        private val FIRST_SOURCES = listOf(SourceLangId.JA, SourceLangId.EN)
        private val FIRST_TARGETS = listOf(TranslateLanguage.SPANISH, TranslateLanguage.ENGLISH)

        val ENGINES = listOf(
            Prefs.ENGINE_AUTO to "Automático",
            "bergamot" to "Bergamot (sin conexión)",
            MlKitBackend.ID to "ML Kit (sin conexión)",
            "hymt2_mnn" to "HY-MT2 1.8B (avanzado)",
            "qwen35_mnn_2b" to "Qwen 3.5 2B (avanzado)",
            "gemma_e2b_mnn" to "Gemma 4 E2B (avanzado)",
        )

        fun languageName(code: String): String =
            Locale.forLanguageTag(code).getDisplayLanguage(UI_LOCALE).replaceFirstChar { it.uppercase() }
    }
}
