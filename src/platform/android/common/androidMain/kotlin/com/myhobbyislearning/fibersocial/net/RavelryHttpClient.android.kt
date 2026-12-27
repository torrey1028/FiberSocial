package com.myhobbyislearning.fibersocial.net

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.engine.okhttp.OkHttpConfig

/**
 * The engine settings of the Android client, in one place so the app and its test build the
 * same engine.
 *
 * Ktor's OkHttp default already turns off `followRedirects` and `followSslRedirects`, which the
 * app relies on: `postWebForm` must see the 302 to the login page, and Ktor's own redirect
 * plugin decides what to follow. Do not turn either on here.
 *
 * `retryOnConnectionFailure` is off. OkHttp's default sends a request again on a new connection
 * when a pooled connection is dropped, and that includes a POST: a chat line, a forum post or a
 * message could arrive twice. With it off, the caller sees the failure and decides.
 */
internal fun HttpClientConfig<OkHttpConfig>.installRavelryEngine() {
    engine {
        config {
            retryOnConnectionFailure(false)
        }
    }
}

actual fun ravelryHttpClient(): HttpClient = HttpClient(OkHttp) {
    installRavelryEngine()
    installRavelryDefaults()
}
