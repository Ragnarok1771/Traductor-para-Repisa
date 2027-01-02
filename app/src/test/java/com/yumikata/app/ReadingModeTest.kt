package com.yumikata.app

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ReadingModeTest {

    private val prefs = Prefs(RuntimeEnvironment.getApplication())

    @Test fun `sin tocar nada el modo es automatico y cada modo se reconoce`() {
        assertEquals(ReadingMode.AUTO, ReadingMode.of(prefs))
        for (mode in ReadingMode.entries - ReadingMode.CUSTOM) {
            mode.apply(prefs)
            assertEquals(mode, ReadingMode.of(prefs))
        }
    }

    @Test fun `los ajustes propios vuelven al elegir Personalizado`() {
        prefs.overlayOutlineDp = 4
        assertEquals(ReadingMode.CUSTOM, ReadingMode.of(prefs))
        ReadingMode.SUBTITLES.apply(prefs)
        assertEquals(2, prefs.overlayOutlineDp)
        ReadingMode.CUSTOM.apply(prefs)
        assertEquals(4, prefs.overlayOutlineDp)
    }

    @Test fun `cada juego recuerda su modo`() {
        ReadingMode.RETRO.apply(prefs)
        prefs.switchGame("otro")
        ReadingMode.MENUS.apply(prefs)
        prefs.switchGame("")
        assertEquals(ReadingMode.RETRO, ReadingMode.of(prefs))
        prefs.switchGame("otro")
        assertEquals(ReadingMode.MENUS, ReadingMode.of(prefs))
    }

    @Test fun `la combinacion de captura de pantalla no cuenta como jugar`() {
        for (key in listOf(KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_SYSRQ)) assertTrue(isSystemKey(key))
        for (key in 0..KeyEvent.getMaxKeyCode()) if (KeyEvent.isMediaSessionKey(key)) assertTrue("$key", isSystemKey(key))
        for (key in listOf(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BUTTON_L1)) assertFalse(isSystemKey(key))
    }
}
