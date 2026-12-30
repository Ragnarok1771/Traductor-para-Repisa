package com.yumikata.app

import android.content.Context
import android.os.Process
import com.yumikata.app.ocr.registry.OcrModelManager
import com.yumikata.app.translation.bergamot.BergamotTranslator
import com.yumikata.app.translation.mnn.MnnTranslator
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * Dónde trabajan los modelos y cuándo se sueltan. Se lee y se cierra en un solo hilo, así que cerrar un lector
 * nunca puede cruzarse con una lectura a medias.
 */
object Models {
    /** Por debajo del juego cuando los dos quieren el mismo núcleo, y sin llegar a 10, que en Android aparta el hilo a los núcleos lentos. */
    private const val YIELDING = 5
    internal const val REST_MS = 60_000L

    private val lector = worker("lector")
    private var readings = 0
    private var resting: Job? = null

    /** Un hilo que cede el paso al juego. Los hilos que abra el motor nativo heredan su prioridad. */
    fun worker(name: String): ExecutorCoroutineDispatcher = Executors.newSingleThreadExecutor { work ->
        Thread({
            Process.setThreadPriority(YIELDING)
            work.run()
        }, name).apply { isDaemon = true }
    }.asCoroutineDispatcher()

    suspend fun <T> reading(block: suspend () -> T): T = withContext(lector) {
        readings++
        try { block() } finally { readings-- }
    }

    /** [block] sin ninguna lectura a medias. No se puede llamar desde dentro de una. */
    suspend fun <T> betweenReadings(block: suspend () -> T): T = withContext(lector) {
        while (readings > 0) delay(10)
        block()
    }

    /** Al dejar de usarse, los modelos esperan un rato por si se vuelve a empezar enseguida, y luego se sueltan. */
    fun inUse(ctx: Context, on: Boolean) {
        resting?.cancel()
        val app = ctx.applicationContext as? PlayTranslateApplication ?: return
        resting = if (on) null else app.appScope.launch {
            delay(REST_MS)
            release(app)
        }
    }

    /** Lo que hay cargado ahora mismo. */
    fun loaded(ctx: Context): List<String> =
        OcrModelManager.loaded(ctx) + BergamotTranslator.getInstance(ctx).loaded + listOfNotNull("modelo avanzado".takeIf { MnnTranslator.getInstance(ctx).isLoaded })

    /** Suelta todo lo que ocupa memoria. Lo que haga falta después se vuelve a cargar solo. */
    suspend fun release(ctx: Context) {
        OcrManager.instance.releaseAll()
        BergamotTranslator.getInstance(ctx).release()
        MnnTranslator.getInstance(ctx).unloadModel()
    }
}
