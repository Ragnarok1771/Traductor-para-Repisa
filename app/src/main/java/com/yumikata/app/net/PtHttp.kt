package com.yumikata.app.net

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException

/**
 * Único sitio donde se crean los clientes de red: todos llevan [HttpsOnlyInterceptor], así que ninguno puede salir sin
 * cifrar. `PtHttpEnforcementTest` falla si alguien crea uno por su cuenta.
 */
object PtHttp {
    /** El filtro va en la red, así que cubre también las redirecciones. */
    fun clientBuilder(): OkHttpClient.Builder =
        OkHttpClient.Builder().addNetworkInterceptor(HttpsOnlyInterceptor)
}

/**
 * Rejects any non-https request. Installed by [PtHttp.clientBuilder]; runs per
 * hop (incl. redirect targets), so it blocks a plain http request and an
 * https→http downgrade before the request is sent. Throws [IOException] so it
 * surfaces through the normal call-failure path.
 */
object HttpsOnlyInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (!url.isHttps) {
            throw IOException("blocked cleartext (non-https) request to $url")
        }
        return chain.proceed(chain.request())
    }
}
