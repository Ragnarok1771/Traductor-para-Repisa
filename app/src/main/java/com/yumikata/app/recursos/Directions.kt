package com.yumikata.app.recursos

import android.content.Context
import com.google.mlkit.nl.translate.TranslateLanguage
import com.yumikata.app.Prefs
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.language.SourceLanguageProfiles
import com.yumikata.app.ocr.registry.OcrModelManager
import com.yumikata.app.translation.bergamot.BergamotModel
import com.yumikata.app.translation.bergamot.BergamotModelManager
import java.io.File

enum class Readiness(val label: String) {
    READY("Listo sin conexión"),
    UNTESTED("Instalado, sin probar"),
    PENDING("Descarga pendiente"),
    INCOMPLETE("Descarga incompleta"),
    DAMAGED("Recurso dañado"),
    NO_READER("Idioma no compatible"),
    NO_DIRECTION("Dirección de traducción no disponible"),
}

/** Leer [source] y traducirlo a [target]. Cada sentido es aparte: tener inglés → español
 *  no sirve para español → inglés. */
class Direction(
    val source: SourceLangId,
    val target: String,
    val readiness: Readiness,
    /** Lo que falta por bajar; lo que ya está no se vuelve a contar. */
    val missing: List<Resource>,
)

/** Qué sentidos se pueden traducir y cuáles dejan de poderse al borrar algo. */
object Directions {

    suspend fun of(ctx: Context, source: SourceLangId, target: String): Direction {
        val from = SourceLanguageProfiles[source].translationCode
        val readable = OcrModelManager.availableBackends(ctx, source).isNotEmpty()
        val possible = from != target && (
            ResourceManager.localEngineFor(source, target) != null ||
                BergamotModelManager(ctx).supportsPair(from, target) ||
                TranslateLanguage.getAllLanguages().containsAll(listOf(from, target))
            )
        if (!readable || !possible) {
            return Direction(source, target, if (readable) Readiness.NO_DIRECTION else Readiness.NO_READER, emptyList())
        }
        val missing = ResourceManager.missingFor(ctx, source, target)
        val states = ResourceManager.states.value
        return Direction(
            source, target,
            when {
                ResourceManager.requiredFor(ctx, source, target).any { states[it.id] is State.Damaged } -> Readiness.DAMAGED
                missing.any { states[it.id] is State.Failed || halfDone(ctx, it) } -> Readiness.INCOMPLETE
                missing.isNotEmpty() -> Readiness.PENDING
                Prefs(ctx).offlineVerifiedAt(source.code, target) > 0 -> Readiness.READY
                else -> Readiness.UNTESTED
            },
            missing,
        )
    }

    /** Los modelos de varios archivos se van juntando en una carpeta vecina `.tmp`. */
    private fun halfDone(ctx: Context, r: Resource): Boolean {
        val file = r.helper?.file(ctx) ?: return false
        return r.helper.partialFile(ctx).exists() || File(file.parentFile, "${file.name}.tmp").exists()
    }

    /** Pares «origen a destino» que hoy funcionan y dejarían de hacerlo sin [r]. */
    suspend fun lostWithout(ctx: Context, r: Resource): List<Pair<String, String>> {
        if (r.kind != Kind.TRANSLATION) return emptyList()
        val installed = ResourceManager.installed(ctx).map { it.id }.toSet()
        val manager = BergamotModelManager(ctx)
        fun works(from: String, to: String, ids: Set<String>): Boolean =
            manager.requiredDirections(from, to)?.all { BergamotModel.PREFIX + it in ids } == true ||
                listOf(from, to, TranslateLanguage.ENGLISH).all { ResourceManager.ML_KIT_PREFIX + it in ids }
        val sources = SourceLangId.entries.map { SourceLanguageProfiles[it].translationCode }.distinct()
        return sources.flatMap { from -> TranslateLanguage.getAllLanguages().map { from to it } }
            .filter { (from, to) -> from != to && works(from, to, installed) && !works(from, to, installed - r.id) }
    }
}
