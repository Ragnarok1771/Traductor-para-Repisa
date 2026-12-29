package com.yumikata.app

import android.os.PowerManager
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Cuando Android frena el aparato por calor, Traductor también; al enfriarse vuelve lo elegido. */
@RunWith(RobolectricTestRunner::class)
class HeatTest {

    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun `con calor grave va al ritmo de ahorro y despues vuelve`() {
        val prefs = Prefs(ctx).apply { performance = Performance.DIALOGUE }
        val power = shadowOf(ctx.getSystemService(PowerManager::class.java))
        Heat.watch(ctx)
        try {
            power.setCurrentThermalStatus(PowerManager.THERMAL_STATUS_MODERATE)
            assertEquals("Caliente no cambia el modo", Performance.DIALOGUE to 500L, prefs.pace to prefs.captureIntervalMs)
            assertEquals("solo espacia las escenas que no paran", 4_000L, prefs.readGapMs)
            power.setCurrentThermalStatus(PowerManager.THERMAL_STATUS_SEVERE)
            assertEquals(Performance.BATTERY to 2_000L, prefs.pace to prefs.captureIntervalMs)
            assertEquals("Lo elegido no se toca", Performance.DIALOGUE, prefs.performance)
        } finally {
            power.setCurrentThermalStatus(PowerManager.THERMAL_STATUS_NONE)
            // Baja escalón a escalón: grave, caliente, algo caliente y normal.
            val steps = List(4) { Heat.level.also { SystemClock.sleep(30_000) } }
            assertEquals(listOf(3, 2, 1, 0), steps)
            Heat.unwatch(ctx)
        }
        assertEquals(Performance.DIALOGUE to 500L, prefs.pace to prefs.captureIntervalMs)
        assertEquals(0L, prefs.readGapMs)
    }
}
