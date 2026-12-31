package com.myhobbyislearning.fibersocial.net

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/**
 * Identifies FiberSocial's traffic to Ravelry (and any HTTP intermediary watching it) as a
 * good-faith registered app rather than anonymous/bot traffic, with a way to reach the developer.
 * No cross-platform app-version constant is exposed to commonMain today, so this is a fixed
 * string rather than embedding a version number.
 */
internal const val RAVELRY_USER_AGENT =
    "FiberSocial (unofficial Ravelry client; +https://github.com/torrey1028/FiberSocial)"

/** Shared config for every Ravelry HTTP client: lenient JSON decoding, generous timeouts. */
internal fun HttpClientConfig<*>.installRavelryDefaults() {
    install(UserAgent) {
        agent = RAVELRY_USER_AGENT
    }
    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true })
    }
    install(RequestTimingPlugin)
    install(HttpTimeout) {
        requestTimeoutMillis = 30_000
        connectTimeoutMillis = 10_000
        socketTimeoutMillis = 30_000
    }
}

/** A [HttpClient] configured for calling the Ravelry API, using the platform's engine. */
expect fun ravelryHttpClient(): HttpClient

/**
 * Whether [e] is this engine's report of a WebSocket handshake that the server answered with an
 * error but whose status the exception does not carry. The text of the other engines' failures
 * is read in `KtorChatLiveClient`; Darwin gives an `NSError` and no status.
 */
expect fun isEngineHandshakeRefusal(e: Throwable): Boolean

/**
 * Whether [e] is this engine's report that the device has no network (no route, a host that does
 * not resolve, a connect that fails or times out). Only a failure before the request reached the
 * server counts: a lost connection or a timeout that can follow a sent request does not. Darwin
 * gives an `NSError`; the JVM engines give `java.net` and `java.nio` exceptions.
 */
expect fun isEngineNoNetwork(e: Throwable): Boolean

/**
 * Whether [e], or a cause of it, shows that the request never reached the server because the
 * device has no network: a failure that says nothing about the request, so it is not held against
 * a resume id. A refusal by the server is checked on its own (see [isEngineHandshakeRefusal]
 * and the chat loops), and wins over this.
 */
internal fun isNoNetworkFailure(e: Throwable): Boolean {
    var cause: Throwable? = e
    var depth = 0
    while (cause != null && depth++ < MAX_CAUSE_DEPTH) {
        if (cause is ConnectTimeoutException || isEngineNoNetwork(cause)) return true
        cause = cause.cause
    }
    return false
}

private const val MAX_CAUSE_DEPTH = 10
