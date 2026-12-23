package com.yumikata.app.translation.llm

import com.yumikata.app.translation.llm.OnDeviceLlmBackend.Companion.isRunaway
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RunawayOutputTest {
    @Test fun `descarta solo las respuestas en bucle`() {
        assertTrue(isRunaway("回復薬を三つ手に入れた！", "¡".repeat(60)))
        assertTrue(isRunaway("Hello", "Hola, " + "hola, ".repeat(20)))
        assertFalse(isRunaway("うわああああああああああああああああ", "¡Aaaaaaaaaaaaaaaaaaaah!"))
        assertFalse(isRunaway("I obtained three potions...", "He conseguido tres pociones..."))
    }
}
