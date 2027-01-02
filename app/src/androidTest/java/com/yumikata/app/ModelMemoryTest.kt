package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yumikata.app.diagnostics.EngineTrial
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.language.SourceLanguageProfiles
import com.yumikata.app.ocr.registry.selectionToken
import com.playtranslate.mnn.MnnInterpreter
import com.yumikata.app.translation.LingvaBackend
import com.yumikata.app.translation.MlKitBackend
import com.yumikata.app.translation.MlKitModelPresence
import com.yumikata.app.translation.TranslationBackendRegistry
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Memoria con los modelos de verdad: al leer, al cambiar de lector, al soltar mientras se lee y al acabar. Etiqueta MEMORIA. */
@RunWith(AndroidJUnit4::class)
class ModelMemoryTest {
    private val args = InstrumentationRegistry.getArguments()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val source = SourceLangId.valueOf(args.getString("origen") ?: "EN")
    private val prefs = Prefs(ctx)

    private fun log(what: String) = Log.i("MEMORIA", "$what: ${EngineTrial.memoryMb()} MB · ${Models.loaded(ctx)} · hilos ${MnnInterpreter.pool}")

    private suspend fun read(): String {
        val image = Bitmap.createBitmap(320, 96, Bitmap.Config.ARGB_8888)
        Canvas(image).apply { drawColor(Color.rgb(20, 24, 40)); drawText(if (source == SourceLangId.JA) "古代の森の門" else "Ancient Forest Gate", 16f, 60f, Paint().apply { color = Color.WHITE; textSize = 28f; isAntiAlias = true }) }
        val from = SystemClock.elapsedRealtime()
        val text = OcrManager.instance.recognise(image, source)?.groups.orEmpty().joinToString(" ") { it.text }
        Log.i("MEMORIA", "  «$text» en ${SystemClock.elapsedRealtime() - from} ms")
        return text
    }

    @Test fun cambiaDeLector() = runBlocking {
        val before = prefs.ocrBackendToken(source)
        try {
            log("sin cargar nada")
            assertEquals(emptyList<String>(), Models.loaded(ctx))
            val tokens = args.getString("lectores")?.split(',') ?: SourceLanguageProfiles[source].ocrBackends.map { it.selectionToken }
            repeat((args.getString("vueltas") ?: "2").toInt()) { round ->
                for (token in tokens) {
                    prefs.setOcrBackendToken(source, token)
                    assertTrue(token, read().isNotBlank())
                    log("vuelta $round, $token")
                }
            }
            // Soltar mientras se lee: ha de esperar, y lo siguiente se vuelve a cargar solo.
            val reading = async { read() }
            launch { Models.release(ctx) }
            assertTrue(reading.await().isNotBlank())
            assertTrue("después de soltar", read().isNotBlank())
            Models.release(ctx)
            delay(3_000)
            log("todo soltado")
            assertEquals(emptyList<String>(), Models.loaded(ctx))
        } finally {
            if (before == null) prefs.clearOcrBackendToken(source) else prefs.setOcrBackendToken(source, before)
        }
    }

    /**
     * Parar y volver dentro del minuto no recarga nada, volver justo al soltar tampoco rompe nada, cambiar de traductor no deja el
     * anterior duplicado, y al final no queda ninguno.
     */
    @Test fun paraVuelveYCambiaDeTraductor() = runBlocking {
        val before = prefs.ocrBackendToken(source)
        try {
            val code = SourceLanguageProfiles[source].translationCode
            args.getString("lector")?.let { prefs.setOcrBackendToken(source, it) }
            val mlKitReady = MlKitModelPresence.hasModelsFor("ja", "es")
            val engines = TranslationBackendRegistry.orderedBackends()
                .filter { it.id != LingvaBackend.ID && it.isSetUpFor(code, "es") }
                // ML Kit se ofrece siempre, como último recurso, aunque no esté descargado.
                .filter { it.id != MlKitBackend.ID || mlKitReady }
            val pairs = listOf(SourceLangId.EN, SourceLangId.JA).map { SourceLanguageProfiles[it].translationCode }
            log("sin cargar nada, traductores descargados: ${engines.map { it.displayName }}")
            repeat((args.getString("sesiones") ?: "6").toInt()) { round ->
                Models.inUse(ctx, true)
                assertTrue(read().isNotBlank())
                for (engine in engines) for (from in pairs) if (engine.isSetUpFor(from, "es")) {
                    val out = engine.translate(if (from == "ja") "森の門を開ける。" else "Open the forest gate $round.", from, "es")
                    assertTrue(engine.displayName, out.isNotBlank())
                }
                val held = Models.loaded(ctx)
                assertEquals("nada por duplicado", held.toSet().size, held.size)
                Models.inUse(ctx, false)
                delay(1_000)
                assertEquals("dentro del minuto sigue cargado", held, Models.loaded(ctx))
                // Una de cada dos veces se suelta y se empieza otra vez mientras se suelta.
                if (round % 2 == 1) { launch { Models.release(ctx) }; Models.inUse(ctx, true); assertTrue(read().isNotBlank()) }
                log("sesión $round")
            }
            Models.inUse(ctx, false)
            delay(Models.REST_MS + 8_000)
            log("un minuto después de parar")
            assertEquals(emptyList<String>(), Models.loaded(ctx))
        } finally {
            Models.inUse(ctx, false)
            Models.release(ctx)
            if (before == null) prefs.clearOcrBackendToken(source) else prefs.setOcrBackendToken(source, before)
        }
    }
}
