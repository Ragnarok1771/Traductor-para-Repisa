package com.yumikata.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.recursos.ResourceManager
import com.yumikata.app.recursos.State
import com.yumikata.app.translation.TranslationBackendRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Descarga un motor, traduce las mismas frases y deja en el registro (etiqueta
 * COMPARATIVA) la traducción, el tiempo por frase y la memoria nativa.
 *
 *   -e recursos bergamot-ja-en,bergamot-en-es -e motor bergamot -e origen JA
 *   -e recursos meiki-ja -e ocr meiki-ja -e origen JA
 */
@RunWith(AndroidJUnit4::class)
class EngineComparisonTest {

    private val args = InstrumentationRegistry.getArguments()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val source = SourceLangId.valueOf(args.getString("origen") ?: "JA")

    private fun log(text: String) = Log.i("COMPARATIVA", text)

    private suspend fun install() {
        for (id in args.getString("recursos").orEmpty().split(',').filter { it.isNotBlank() }) {
            val resource = checkNotNull(ResourceManager.resource(ctx, id)) { "no existe $id" }
            ResourceManager.refresh(ctx, listOf(resource))
            if (ResourceManager.states.value[id] != State.Installed) ResourceManager.download(ctx, resource).join()
            assertTrue("$id: ${ResourceManager.states.value[id]}", ResourceManager.states.value[id] == State.Installed)
            assertTrue("$id: huella", ResourceManager.verify(ctx, resource))
        }
    }

    private fun nativeMb() = Debug.getNativeHeapAllocatedSize() / 1_048_576

    @Test fun traduce() = runBlocking<Unit> {
        val engine = args.getString("motor")
        assumeTrue(engine != null)
        install()
        val before = nativeMb()
        for (text in SENTENCES.getValue(source)) {
            val started = System.nanoTime()
            val out = TranslationBackendRegistry.translateWith(engine!!, listOf(text), source.code, "es").single()
            log("$engine | ${(System.nanoTime() - started) / 1_000_000} ms | $text | ${out.text}")
        }
        log("$engine | memoria nativa: $before → ${nativeMb()} MB")
    }

    @Test fun lee() = runBlocking<Unit> {
        val engine = args.getString("ocr")
        assumeTrue(engine != null)
        install()
        Prefs(ctx).setOcrBackendToken(source, engine!!)
        for (text in SENTENCES.getValue(source)) {
            val image = draw(text)
            val started = System.nanoTime()
            val read = OcrManager.instance.recognise(image, source)?.fullText
            log("ocr $engine | ${(System.nanoTime() - started) / 1_000_000} ms | $text | $read")
        }
        log("ocr $engine | memoria nativa: ${nativeMb()} MB")
    }

    @Test fun par() = runBlocking<Unit> {
        assumeTrue(args.getString("motor") == null && args.getString("ocr") == null)
        install()
        val check = ResourceManager.checkPair(ctx, source, "es")
        log("par ${source.code}-es | ${check.message}")
        assertTrue(check.message, check.ok)
    }

    private fun draw(text: String): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 40f; color = Color.WHITE }
        return Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888).also {
            Canvas(it).apply { drawColor(Color.rgb(24, 28, 48)); drawText(text, 60f, 600f, paint) }
        }
    }

    private companion object {
        /** Frases escritas para esta prueba, al estilo de un juego de rol. */
        val SENTENCES = mapOf(
            SourceLangId.JA to listOf(
                "今日はいい天気ですね。",
                "この扉には鍵がかかっている。",
                "回復薬を三つ手に入れた！",
                "村の北にある洞窟には近づかないほうがいい。",
                "お前、本当に一人で行くつもりなのか？",
                "錬金術で作った道具は、使い方を間違えると危ないんだ。",
                "セーブしますか？",
                "装備を変更しました。",
            ),
            SourceLangId.EN to listOf(
                "The door is locked.",
                "I am the last guardian of this forest.",
                "You obtained three healing potions!",
                "Stay away from the cave north of the village.",
                "Do you really intend to go there alone?",
                "Tools made with alchemy are dangerous if you misuse them.",
                "Do you want to save your progress?",
                "Your equipment has been changed.",
            ),
        )
    }
}
