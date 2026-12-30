package com.yumikata.app

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Un lector nativo cerrado a media lectura cierra la app: soltar espera, también a una lectura que está suspendida. */
@RunWith(RobolectricTestRunner::class)
class ModelsTest {

    @Test fun `soltar los modelos espera a que acabe la lectura en marcha`() = runBlocking {
        val go = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val closed = AtomicBoolean()
        val reading = launch(Dispatchers.IO) {
            Models.reading {
                started.complete(Unit)
                go.await()
                assertFalse("cerrado a media lectura", closed.get())
            }
        }
        started.await()
        val release = launch(Dispatchers.IO) { Models.betweenReadings { closed.set(true) } }
        delay(100)
        assertFalse(closed.get())
        go.complete(Unit)
        withTimeout(5_000) { reading.join(); release.join() }
        assertTrue(closed.get())
    }

    @Test fun `una lectura cancelada o que falla no deja nada esperando`() = runBlocking {
        repeat(20) {
            val job = launch(Dispatchers.IO) { Models.reading { delay(10_000) } }
            delay(2)
            job.cancel()
            runCatching { Models.reading { error("fallo") } }
        }
        withTimeout(5_000) { Models.betweenReadings { } }
    }

    @Test fun `leer y soltar a la vez, cien veces`() = runBlocking {
        var open = 0
        val seen = (1..100).map { i ->
            async(Dispatchers.IO) {
                if (i % 3 == 0) Models.betweenReadings { open } else Models.reading { open++; delay(1); open--; 0 }
            }
        }.awaitAll()
        assertEquals("nada abierto al soltar", 0, seen.max())
    }
}
