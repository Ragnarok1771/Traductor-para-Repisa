package com.yumikata.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.yumikata.app.translation.BackendFailure
import com.yumikata.app.translation.BackendFailureKind
import com.yumikata.app.translation.TranslationError
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The pill's words for every [TranslationError], through the real string
 * resources: a format string with a broken placeholder would throw or
 * print the wrong thing only here, at render time.
 */
@RunWith(RobolectricTestRunner::class)
class TranslationErrorMessagesTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun service(kind: BackendFailureKind, code: Int? = null, name: String = "Gemini") =
        TranslationErrorMessages.text(
            ctx, TranslationError.Service("id", name, BackendFailure(kind, code)),
        )

    @Test fun `the connection error names no service`() {
        assertEquals("Error de conexión", TranslationErrorMessages.text(ctx, TranslationError.Connection))
    }

    @Test fun `a rejection shows its status code when there is one`() {
        assertEquals("OpenAI: solicitud rechazada (HTTP 404)", service(BackendFailureKind.REJECTED, 404, "OpenAI"))
    }

    @Test fun `only a rejection shows the code`() {
        assertEquals("Gemini: error del servidor", service(BackendFailureKind.SERVER_ERROR, 503))
    }

}
