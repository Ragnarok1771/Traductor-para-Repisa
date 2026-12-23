package com.yumikata.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import com.yumikata.app.capture.CaptureLifecycle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowDisplayManager
import java.time.Duration

/**
 * [CaptureService.primaryGameDisplayId] passes over a display that no
 * longer exists. With auto-translate off nothing repairs the remembered
 * display when one is removed (the display listener runs only while live),
 * and the capture hotkey used to take the dead display to the full-screen
 * result page. On [ChangeGameLanguageHotkeyTest]'s footing; that test has
 * the game-language hotkey's case.
 */
@RunWith(RobolectricTestRunner::class)
class PrimaryGameDisplayTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val prefs = Prefs(ctx)
    private var service: ServiceController<CaptureService>? = null
    private var a11y: ServiceController<PlayTranslateAccessibilityService>? = null

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

    private fun clearPrefs() {
        ctx.getSharedPreferences("yumikata_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Before fun setUp() {
        clearPrefs()
        prefs.captureDisplayIds = setOf(Display.DEFAULT_DISPLAY)
        val built = Robolectric.buildService(PlayTranslateAccessibilityService::class.java).create()
        a11y = built
        PlayTranslateAccessibilityService.instance = built.get()
        settle()
        val svc = Robolectric.buildService(CaptureService::class.java).create()
        service = svc
        svc.get().gameDisplayIds = setOf(Display.DEFAULT_DISPLAY)
        built.get().registerHotkeyCallbacks()
        settle()
    }

    @After fun tearDown() {
        service?.destroy()
        service = null
        a11y?.get()?.overlayUiController?.hideAll()
        PlayTranslateAccessibilityService.instance = null
        a11y = null
        // Let the churn gate finish every removal inside this test.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        clearPrefs()
    }

    private fun svc() = service!!.get()

    private fun addDisplay(): Int = ShadowDisplayManager.addDisplay("w640dp-h480dp")

    @Test fun `the last display touched is the primary while it exists`() {
        val second = addDisplay()
        val third = addDisplay()
        svc().gameDisplayIds = linkedSetOf(second, third)
        svc().lastInteractedDisplayId = third
        assertEquals(third, svc().primaryGameDisplayId())
    }

    @Test fun `a removed last-touched display gives way to the first game display that exists`() {
        val second = addDisplay()
        val third = addDisplay()
        svc().gameDisplayIds = linkedSetOf(second, third)
        svc().lastInteractedDisplayId = second

        ShadowDisplayManager.removeDisplay(second)

        assertEquals(third, svc().primaryGameDisplayId())
    }

    @Test fun `a removed first game display gives way to the next`() {
        val second = addDisplay()
        val third = addDisplay()
        svc().gameDisplayIds = linkedSetOf(second, third)
        svc().lastInteractedDisplayId = null

        ShadowDisplayManager.removeDisplay(second)

        assertEquals(third, svc().primaryGameDisplayId())
    }

    @Test fun `a private display is passed over like a missing one`() {
        // This app's own projection display, still connected: takeScreenshot
        // refuses it, and an existence test would have made it the primary.
        val dm = ctx.getSystemService(android.hardware.display.DisplayManager::class.java)
        val projection = addDisplay()
        shadowOf(dm.getDisplay(projection)).setFlags(Display.FLAG_PRIVATE or Display.FLAG_PRESENTATION)
        val second = addDisplay()
        svc().gameDisplayIds = linkedSetOf(projection, second)
        svc().lastInteractedDisplayId = projection
        assertEquals(second, svc().primaryGameDisplayId())

        svc().gameDisplayIds = setOf(projection)
        assertEquals(Display.DEFAULT_DISPLAY, svc().primaryGameDisplayId())
    }

    @Test fun `with every game display gone the primary is the default display`() {
        val second = addDisplay()
        svc().gameDisplayIds = setOf(second)
        svc().lastInteractedDisplayId = second

        ShadowDisplayManager.removeDisplay(second)

        assertEquals(Display.DEFAULT_DISPLAY, svc().primaryGameDisplayId())
    }

}
