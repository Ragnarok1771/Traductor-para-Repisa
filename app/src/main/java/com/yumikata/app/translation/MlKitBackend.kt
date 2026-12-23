package com.yumikata.app.translation

import com.yumikata.app.language.TranslationManagerProvider
import com.yumikata.app.ui.Choices

/**
 * Traducción local de ML Kit, el último recurso de la cascada.
 *
 * Nunca descarga por su cuenta: sin los modelos del par lanza
 * [MissingOfflineModelException] y la descarga queda en manos de la persona
 * (`recursos.ResourceManager`).
 */
class MlKitBackend(private val isFallback: () -> Boolean = { true }) : TranslationBackend {

    companion object { const val ID: BackendId = "mlkit" }

    override val id: BackendId = ID
    override val displayName: String = "ML Kit"
    override val priority: Int = 30
    override val requiresInternet: Boolean = false
    override val isDegradedFallback: Boolean get() = isFallback()
    override val qualityStars: StarRating = 1.0f
    override val speedStars: StarRating = 5.0f

    override fun isUsable(source: String, target: String): Boolean = true

    override suspend fun translate(text: String, source: String, target: String): String {
        if (!MlKitModelPresence.hasModelsFor(source, target)) throw MissingOfflineModelException(source, target)
        val manager = TranslationManagerProvider.getOrCreate(source, target)
        manager.ensureModelReady()
        return manager.translate(text)
    }
}

/** No hay ningún motor capaz de traducir el par: ni en línea ni descargado. */
class MissingOfflineModelException(source: String, target: String) :
    IllegalStateException(
        "Falta descargar el traductor sin conexión de ${Choices.languageName(source)} a ${Choices.languageName(target)}. Está en Ajustes → Descargas.",
    )
