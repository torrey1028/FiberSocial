package com.myhobbyislearning.fibersocial.net

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.engine.okhttp.OkHttpConfig
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpMethod
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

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
 *
 * The setting is client-wide, so it also removes OkHttp's silent retry of a GET on a pooled
 * connection that the server closed while idle. [HttpRequestRetry] gives that back for GET only:
 * one more try after an [IOException], never after a status code (the transports handle 401 and
 * 403) and never after a timeout (that would double the wait). POST, PUT and DELETE are never
 * sent again. This app assumes GET is idempotent (no GET changes state), and a retry happens
 * only when the first attempt failed before a response arrived.
 */
internal fun HttpClientConfig<OkHttpConfig>.installRavelryEngine() {
    engine {
        config { configureRavelryOkHttp() }
    }
    install(HttpRequestRetry) {
        maxRetries = 1
        retryIf { _, _ -> false }
        retryOnExceptionIf { request, cause ->
            request.method == HttpMethod.Get && cause is IOException && !cause.isTimeout()
        }
        delayMillis(respectRetryAfterHeader = false) { 0L }
    }
}

/** The OkHttp settings of [installRavelryEngine], on their own so a test can read them. */
internal fun OkHttpClient.Builder.configureRavelryOkHttp() {
    retryOnConnectionFailure(false)
    // Only the chat socket and HTTP/2 connections are pinged. OkHttp has no other use
    // for it, and the Ktor WebSockets plugin's own interval does not reach OkHttp. A
    // missing pong closes a half-open socket, so a quiet room that lost its network
    // is noticed (the socket client has no read timeout).
    pingInterval(RAVELRY_PING_INTERVAL_SECONDS, TimeUnit.SECONDS)
}

internal const val RAVELRY_PING_INTERVAL_SECONDS = 30L

private fun IOException.isTimeout(): Boolean =
    this is HttpRequestTimeoutException || this is ConnectTimeoutException ||
        this is SocketTimeoutException || this is InterruptedIOException

actual fun ravelryHttpClient(): HttpClient = HttpClient(OkHttp) {
    installRavelryEngine()
    installRavelryDefaults()
}

/** CIO and OkHttp put the status in the exception text, which the caller reads. */
actual fun isEngineHandshakeRefusal(e: Throwable): Boolean = false

/**
 * No route, a host that does not resolve, a connect that fails or times out. Keep this in step
 * with the jvm actual, except for the timeout (see below).
 *
 * The chat socket client has no read timeout (`socketTimeoutMillis` is infinite, so OkHttp's
 * read timeout is 0), so a `java.net.SocketTimeoutException` in a socket handshake can only be
 * OkHttp's connect timeout (`connectTimeoutMillis`, 10 s). OkHttp hands it on as it is: Ktor's
 * `ConnectTimeoutException` does not appear on this path. It happens before any request is sent,
 * so it says nothing about a resume id. Only [isNoNetworkFailure]'s callers (the chat loops) use
 * this, so no other request reads a timeout as "no network".
 */
actual fun isEngineNoNetwork(e: Throwable): Boolean =
    e is UnknownHostException || e is UnresolvedAddressException || e is NoRouteToHostException ||
        e is ConnectException || e is java.net.SocketTimeoutException
