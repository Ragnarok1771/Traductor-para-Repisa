package com.yumikata.app.recursos

import android.content.Context
import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class OfflineDownloadTest {
    @Test fun `sin red, ML Kit lo dice en vez de quedarse descargando`() = runBlocking<Unit> {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(ctx.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        withTimeout(5_000) { ResourceManager.download(ctx, checkNotNull(ResourceManager.resource(ctx, "mlkit-es"))).join() }
        assertEquals(State.Failed("No hay conexión a Internet."), ResourceManager.states.value["mlkit-es"])
    }
}
