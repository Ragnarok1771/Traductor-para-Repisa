package com.yumikata.app.recursos

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.yumikata.app.Prefs
import com.yumikata.app.language.SourceLangId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** «Listo sin conexión» solo puede salir tras leer de verdad una muestra. */
@RunWith(RobolectricTestRunner::class)
class ReadyCheckTest {

    @Test fun `cada idioma de origen tiene su muestra`() {
        assertEquals(emptySet<SourceLangId>(), SourceLangId.entries.toSet() - ResourceManager.SAMPLES.keys)
    }

    @Test fun `una lectura parecida vale y la basura o el vacio no`() {
        val sample = ResourceManager.SAMPLES.getValue(SourceLangId.RU)
        assertTrue(ResourceManager.readsLike(sample, "Дверь закрьта"))
        assertFalse(ResourceManager.readsLike(sample, ""))
        assertFalse(ResourceManager.readsLike(sample, "1"))
        assertFalse(ResourceManager.readsLike(sample, "ABepb 3akpbITa."))
    }

    @Test fun `cambiar de lector borra el resultado anterior`() {
        val prefs = Prefs(ApplicationProvider.getApplicationContext<Context>())
        prefs.setOfflineVerified("ja", "es", 123L)
        prefs.setOcrBackendToken(SourceLangId.JA, "paddle")
        assertEquals(0L, prefs.offlineVerifiedAt("ja", "es"))
    }
}
