package com.yumikata.app

import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.yumikata.app.diagnostics.LiveStats
import com.yumikata.app.testutil.LiveGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** Traductor abierto sin traducir no hace nada: ni captura, ni lee, ni carga modelos, ni se queda dando vueltas. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w640dp-h360dp-land-hdpi")
class RestTest {

    @Test fun `abierto y sin traducir no trabaja`() {
        LiveStats.reset()
        LiveStats.stopped("user")
        val app = RuntimeEnvironment.getApplication()
        val service = Robolectric.buildService(CaptureService::class.java).create()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, CaptureService::class.java), service.get().onBind(Intent()))
        val screen = Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val looper = shadowOf(Looper.getMainLooper())
        looper.idleFor(Duration.ofSeconds(5))
        val from = looper.nextScheduledTaskTime
        looper.idleFor(Duration.ofMinutes(2))
        assertEquals("sin capturas", 0, LiveStats.captures)
        assertEquals("sin imágenes de Android", 0, LiveStats.frames)
        assertNull("no se prepara el permiso de captura", service.get().mediaProjectionControllerIfInitialized)
        assertFalse(service.get().isLive)
        assertEquals("sin modelos", emptyList<String>(), Models.loaded(app))
        assertTrue("nada se repite solo: siguiente tarea en $from y ${looper.nextScheduledTaskTime}", looper.nextScheduledTaskTime.isZero)
        service.destroy()
        screen.stop().destroy()
    }

    @Test fun `empezar y detener veinte veces no deja nada leyendo ni en pantalla`() {
        val game = LiveGame(ApplicationProvider.getApplicationContext(), clean = false)
        game.word("Potion shop", 100, 80, Color.rgb(250, 250, 250))
        game.start()
        repeat(20) { n ->
            // Unas veces da tiempo a traducir y otras se detiene a media lectura.
            game.run(if (n % 2 == 0) 3_000 else 200)
            if (n % 2 == 0) assertEquals("vuelta $n", setOf("Potion shop"), game.shown())
            game.service.stopCaptureSession("user")
            game.run(200)
            val reads = game.reads.size
            game.run(1_500)
            assertEquals("detenida no lee, vuelta $n", reads, game.reads.size)
            assertTrue("detenida no enseña nada, vuelta $n", game.overlayTexts().isEmpty())
            assertEquals(0, game.readsNow)
            game.service.startLive()
        }
        assertEquals("nunca dos lecturas a la vez", 1, game.mostReadsAtOnce)
        game.close()
    }
}
