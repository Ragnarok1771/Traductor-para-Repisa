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
}
