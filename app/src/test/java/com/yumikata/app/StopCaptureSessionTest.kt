package com.yumikata.app

import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Looper
import android.provider.Settings
import android.view.Display
import androidx.test.core.app.ApplicationProvider
import com.yumikata.app.capture.AccessibilityCaptureBackend
import com.yumikata.app.capture.CaptureBackendResolver
import com.yumikata.app.capture.CaptureLifecycle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.shadows.ShadowLog
import java.time.Duration

/** Detener es detener, y sin notificación visible no se empieza. */
@RunWith(RobolectricTestRunner::class)
class StopCaptureSessionTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val prefs = Prefs(ctx)
    private val dm: DisplayManager = ctx.getSystemService(DisplayManager::class.java)
    private var service: ServiceController<CaptureService>? = null
    private var a11y: ServiceController<PlayTranslateAccessibilityService>? = null
    private val first = Display.DEFAULT_DISPLAY

    private fun clearPrefs() {
        ctx.getSharedPreferences("yumikata_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

    private fun appVisible(on: Boolean) {
        MainActivity::class.java.getDeclaredField("isInForeground").apply { isAccessible = true }.setBoolean(null, on)
    }

    private fun svc(): CaptureService = service!!.get()

    @Suppress("UNCHECKED_CAST")
    private fun liveDisplays(): Set<Int> =
        (CaptureService::class.java.getDeclaredField("liveModes").apply { isAccessible = true }
            .get(svc()) as Map<Int, *>).keys

    private fun addDisplay(): Int = ShadowDisplayManager.addDisplay("w640dp-h480dp")

    /** The selection as the app holds it: the pref, the service's raw set,
     *  and the floating icons placed for it. The icons matter: a live
     *  session with no icon showing and the app in the background stops
     *  itself for want of a visible surface (updateForegroundState). */
    private fun select(vararg displayIds: Int) {
        prefs.captureDisplayIds = displayIds.toSet()
        svc().gameDisplayIds = displayIds.toSet()
        settle()
    }

    @Before fun setUp() {
        clearPrefs()
        // The resolver flag is process-global: a class that ran before this
        // one may have left MediaProjection active, whose live start waits
        // for a consent prompt. Resolve into accessibility first.
        Settings.Secure.putString(
            ctx.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ComponentName(ctx, PlayTranslateAccessibilityService::class.java).flattenToString(),
        )
        CaptureBackendResolver.reresolve(ctx)
        assertTrue(CaptureBackendResolver.active().requiresAccessibilityService)
        // «Solo aquí» no pide proyección, así que el arranque es síncrono.
        // Hace falta una segunda pantalla para que exista ese modo.
        addDisplay()
        prefs.hideGameOverlays = true
        appVisible(true)
        val built = Robolectric.buildService(PlayTranslateAccessibilityService::class.java).create()
        a11y = built
        PlayTranslateAccessibilityService.instance = built.get()
        service = Robolectric.buildService(CaptureService::class.java).create()
    }

    @After fun tearDown() {
        svc().stopLive()
        appVisible(false)
        service?.destroy()
        service = null
        a11y?.get()?.overlayUiController?.hideAll()
        PlayTranslateAccessibilityService.instance = null
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        clearPrefs()
    }

    private fun projection() = svc().mediaProjectionController

    @Test fun `detener deja la sesion sin captura, sin permiso y sin estado activo`() {
        select(first)
        svc().startLive()
        settle()
        projection().onConsentResult(Activity.RESULT_OK, Intent())
        assertTrue(svc().isLive)
        assertTrue(projection().hasConsent)

        svc().stopCaptureSession("test")
        settle()

        assertFalse(svc().isLive)
        assertFalse(svc().isLiveStartPending)
        assertEquals(emptySet<Int>(), liveDisplays())
        assertFalse("el permiso de captura se suelta", projection().hasConsent)
        assertEquals(CaptureService.SessionState.STOPPED, svc().sessionState.value)
    }

    @Test fun `veinte arranques y paradas seguidos no dejan nada detras`() {
        select(first)
        repeat(20) { round ->
            svc().startLive()
            // Uno de cada tres se detiene sin haber llegado a arrancar.
            if (round % 3 != 0) settle()
            svc().stopCaptureSession("test")
            settle()
            assertFalse("vuelta $round", svc().isLive || svc().isLiveStartPending || projection().hasConsent)
            assertEquals(CaptureService.SessionState.STOPPED, svc().sessionState.value)
        }
        svc().startLive()
        settle()
        assertTrue("y sigue pudiendo empezar", svc().isLive)
    }

    @Test fun `con las notificaciones apagadas no arranca nada`() {
        select(first)
        shadowOf(ctx.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        try {
            svc().startLive()
            svc().translateNow()
            svc().hotkeyHoldStart()
            settle()
            assertFalse(svc().isLive)
            assertFalse(svc().isLiveStartPending)
            assertEquals(CaptureService.SessionState.STOPPED, svc().sessionState.value)
        } finally {
            shadowOf(ctx.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(true)
        }
    }
}
