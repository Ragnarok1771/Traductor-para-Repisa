package com.yumikata.app.translation

import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.yumikata.app.language.TranslationManagerProvider
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

import android.os.SystemClock
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Qué modelos de traducción de ML Kit están ya en el teléfono, sin provocar
 * nunca una descarga. ML Kit pasa todos los pares por el inglés, así que un par
 * necesita {origen, destino, inglés}.
 *
 * El «sí» se recuerda por par; el «no» se vuelve a preguntar cada minuto.
 * [invalidate] descarta además el resultado de una consulta ya en curso.
 */
internal object MlKitModelPresence {
    private const val PROBE_TTL_MS = 60_000L
    private const val PROBE_TIMEOUT_MS = 3_000L

    private val readyPairs = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val mutex = Mutex()
    @Volatile private var generation = 0L
    @Volatile private var cachedCodes: Set<String>? = null
    @Volatile private var cachedAtMs: Long = 0L

    /** Test seams: injectable probe + clock. */
    internal var probeOverrideForTest: (suspend () -> Set<String>)? = null
    internal var clockOverrideForTest: (() -> Long)? = null

    suspend fun hasModelsFor(source: String, target: String): Boolean {
        val pair = "$source>$target"
        if (pair in readyPairs) return true
        val startedGen = generation
        val needed = setOf(source, target, TranslateLanguage.ENGLISH)
        // ONE downloadedCodes() call per check — `all { it in downloadedCodes() }`
        // would probe per language code and let a re-probe after an
        // invalidate republish the very set the invalidate targeted.
        val downloaded = downloadedCodes()
        val ready = needed.all { it in downloaded }
        // Stick the positive only if no invalidate landed while probing — a
        // stale in-flight probe must not re-create the verdict a delete just
        // killed. The RETURN may still be one-shot stale (this cycle routes to
        // ML Kit against a just-deleted model → at worst one re-download);
        // stickiness is the part that must not survive.
        if (ready && generation == startedGen) readyPairs.add(pair)
        return ready
    }

    /** Olvida lo sabido; llamar tras descargar y antes y después de borrar. */
    fun invalidate() {
        generation++
        readyPairs.clear()
        cachedCodes = null
    }

    private suspend fun downloadedCodes(): Set<String> = mutex.withLock {
        val now = clockOverrideForTest?.invoke() ?: SystemClock.elapsedRealtime()
        cachedCodes?.takeIf { now - cachedAtMs < PROBE_TTL_MS }?.let { return@withLock it }
        val startedGen = generation
        val probed = probeOverrideForTest?.invoke()
            ?: withTimeoutOrNull(PROBE_TIMEOUT_MS) { queryDownloadedCodes() }
            ?: emptySet()
        // Publish only if no invalidate landed while the probe was in flight —
        // a stale set republished after a delete would resurrect the verdict
        // the invalidate just killed.
        if (generation == startedGen) {
            cachedCodes = probed
            cachedAtMs = now
        }
        probed
    }

    /** Descarga el modelo de [code]. ML Kit no informa del avance. */
    suspend fun download(code: String) {
        val model = TranslateRemoteModel.Builder(code).build()
        RemoteModelManager.getInstance().download(model, DownloadConditions.Builder().build()).await()
        invalidate()
    }

    suspend fun delete(code: String) {
        invalidate()
        TranslationManagerProvider.evictLanguage(code)
        try {
            RemoteModelManager.getInstance()
                .deleteDownloadedModel(TranslateRemoteModel.Builder(code).build()).await()
        } finally {
            invalidate()
        }
    }

    suspend fun queryDownloadedCodes(): Set<String> = try {
        RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java)
            .await().map { it.language }.toSet()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("MlKitModelPresence", "No se pudo consultar los modelos de ML Kit", e)
        emptySet()
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }.addOnFailureListener { cont.resumeWithException(it) }
    }
}
