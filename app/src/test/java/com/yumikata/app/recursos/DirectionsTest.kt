package com.yumikata.app.recursos

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.yumikata.app.Prefs
import com.yumikata.app.language.SourceLangId
import com.yumikata.app.translation.bergamot.BergamotModel
import com.yumikata.app.translation.llm.MultiFileSha
import com.yumikata.app.ui.Choices
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Cada sentido se prepara por separado, sin bajar dos veces lo compartido. */
@RunWith(RobolectricTestRunner::class)
class DirectionsTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = Prefs(ctx)

    @Before @After fun clean() {
        File(ctx.noBackupFilesDir, "models").deleteRecursively()
        prefs.clearOfflineVerified()
    }

    private fun install(direction: String) {
        val model = BergamotModel(direction)
        val dir = model.file(ctx).apply { mkdirs() }
        val files = model.catalogEntry(ctx)!!.files!!
        files.forEach { File(dir, it.path).writeText("x") }
        File(dir, ".sentinel").writeText(MultiFileSha.aggregate(files))
        assertTrue(model.isInstalled(ctx))
    }

    private fun of(source: SourceLangId, target: String) = runBlocking { Directions.of(ctx, source, target) }

    @Test fun `japones a español pasa por el ingles y no repite lo instalado`() {
        assertEquals(listOf("bergamot-ja-en", "bergamot-en-es"), of(SourceLangId.JA, "es").missing.map { it.id })
        install("en-es")
        assertEquals(listOf("bergamot-ja-en"), of(SourceLangId.JA, "es").missing.map { it.id })
        assertEquals(Readiness.PENDING, of(SourceLangId.JA, "es").readiness)
    }

    @Test fun `un solo sentido no deja listo el idioma y sin prueba no esta listo`() {
        install("en-es")
        assertEquals(Readiness.UNTESTED, of(SourceLangId.EN, "es").readiness)
        prefs.setOfflineVerified("en", "es", 1L)
        assertEquals(Readiness.READY, of(SourceLangId.EN, "es").readiness)
        assertEquals(Readiness.PENDING, of(SourceLangId.ES, "en").readiness)
    }

    @Test fun `a medias, dañado y sentido imposible se distinguen`() {
        File(ctx.noBackupFilesDir, "models/bergamot-en-es.tmp").mkdirs()
        assertEquals(Readiness.INCOMPLETE, of(SourceLangId.EN, "es").readiness)
        install("fr-en")
        val broken = ResourceManager.resource(ctx, "bergamot-fr-en")!!
        runBlocking { assertEquals(false, ResourceManager.verify(ctx, broken)) }
        assertEquals(Readiness.DAMAGED, of(SourceLangId.FR, "en").readiness)
        assertEquals(Readiness.NO_DIRECTION, of(SourceLangId.EN, "xx").readiness)
    }

    @Test fun `borrar un modelo compartido dice a quien deja sin traduccion`() {
        install("en-es"); install("ja-en"); install("fr-en")
        val lost = runBlocking { Directions.lostWithout(ctx, ResourceManager.resource(ctx, "bergamot-en-es")!!) }
        assertEquals(setOf("en" to "es", "ja" to "es", "fr" to "es"), lost.toSet())
        assertEquals("Español", Choices.languageName("es"))
    }

    @Test fun `al actualizar se olvidan las claves de servicios retirados y nada mas`() {
        val sp = ctx.getSharedPreferences("yumikata_prefs", 0)
        sp.edit().putString("deepl_api_key", "x").putString("online_service_instances", "[]").commit()
        prefs.textGlossary = "HP=PS"
        prefs.forgetOldServices()
        assertTrue(sp.all.keys.none { it.startsWith("deepl") || it.startsWith("online_") })
        assertEquals("HP=PS", prefs.textGlossary)
    }
}
