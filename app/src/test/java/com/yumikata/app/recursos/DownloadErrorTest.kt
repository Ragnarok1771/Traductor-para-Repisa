package com.yumikata.app.recursos

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import javax.net.ssl.SSLHandshakeException

class DownloadErrorTest {
    private fun error(cause: Throwable?, detail: String = "x") = ResourceManager.downloadError(cause, detail)

    @Test fun `explica qué hacer en cada fallo`() {
        assertTrue("segura" in error(IOException("fallo", SSLHandshakeException("Trust anchor"))))
        assertTrue("espacio" in error(IOException("write failed: ENOSPC (No space left on device)")))
        assertTrue("reanuda" in error(IOException("timeout")))
        assertTrue("dañado" in error(null, "SHA-256 mismatch (got a, expected b)"))
        assertTrue("raro" in error(null, "raro"))
    }
}
