package com.yumikata.app.net

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** Ningún cliente de red puede salir sin cifrar. */
class PtHttpTest {

    // ── HttpsOnlyInterceptor ──

    @Test fun `https-only interceptor rejects a cleartext http request`() {
        assertRejected(clientWith(HttpsOnlyInterceptor), "http://evil.example/x")
    }

    @Test fun `https-only interceptor allows an https request`() {
        assertEquals(200, code(clientWith(HttpsOnlyInterceptor), "https://good.example/x"))
    }

    // ── Factory wiring ──

    @Test fun `clientBuilder installs the https-only network interceptor`() {
        assertTrue(PtHttp.clientBuilder().build().networkInterceptors.contains(HttpsOnlyInterceptor))
    }

    // ── helpers ──

    private fun assertRejected(client: OkHttpClient, url: String) {
        try {
            client.newCall(Request.Builder().url(url).build()).execute()
            fail("expected IOException for $url")
        } catch (e: IOException) {
            // expected
        }
    }

    private fun code(client: OkHttpClient, url: String): Int =
        client.newCall(Request.Builder().url(url).build()).execute().use { it.code }

    /** [guard] in front of a canned 200 responder, so its accept/reject logic
     *  runs against a real OkHttp chain with no network. (Added as an
     *  application interceptor for the test; production installs it as
     *  a *network* interceptor, where it also covers redirect hops.) */
    private fun clientWith(guard: Interceptor): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(guard)
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody())
                    .build()
            }
            .build()
}
