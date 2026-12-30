package com.yumikata.app

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yumikata.app.diagnostics.EngineTrial
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.recursos.ResourceManager
import com.yumikata.app.recursos.State
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Descarga lo que se le pida y lo prueba; escribe en el registro con la etiqueta COMPARATIVA.
 *
 *   -e recursos bergamot-ja-en,bergamot-en-es,meiki-ja -e origen JA -e comparar si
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

    /** La misma comparación que ofrece la app en Diagnóstico, con los motores que haya instalados. */
    @Test fun compara() = runBlocking<Unit> {
        assumeTrue(args.getString("comparar") != null)
        install()
        val trial = EngineTrial(ctx, source, "es")
        val readers = trial.readers({ name -> args.getString("lectores")?.let { Regex(it).containsMatchIn(name) } ?: true }) { log(it) }
        EngineTrial.report(trial.translators { log(it) }, readers).lines().forEach(::log)
    }

    @Test fun par() = runBlocking<Unit> {
        assumeTrue(args.getString("comparar") == null)
        install()
        val check = ResourceManager.checkPair(ctx, source, "es")
        log("par ${source.code}-es | ${check.message}")
        assertTrue(check.message, check.ok)
    }
}
