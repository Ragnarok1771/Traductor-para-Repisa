package com.yumikata.app.translation

import org.junit.Assert.assertEquals
import org.junit.Test

class BackendIsUsableTest {

    @Test fun `Lingva is usable when enabled`() {
        val backend = LingvaBackend(enabledProvider = { true })
        assertEquals(true, backend.isUsable("ja", "en"))
    }

    @Test fun `Lingva is not usable when disabled`() {
        val backend = LingvaBackend(enabledProvider = { false })
        assertEquals(false, backend.isUsable("ja", "en"))
    }

    @Test fun `Lingva enabledProvider is read live each call`() {
        var enabled = true
        val backend = LingvaBackend(enabledProvider = { enabled })
        assertEquals(true, backend.isUsable("ja", "en"))

        enabled = false
        assertEquals(false, backend.isUsable("ja", "en"))
    }
}
