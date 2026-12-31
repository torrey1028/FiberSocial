package com.myhobbyislearning.fibersocial.net

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException

/**
 * Exists only so the jvm() target (used by `:common:jvmTest`, never shipped) satisfies
 * the `expect`. The Android app always gets the OkHttp-engine actual.
 */
actual fun ravelryHttpClient(): HttpClient = HttpClient(CIO) {
    installRavelryDefaults()
}

/** CIO and OkHttp put the status in the exception text, which the caller reads. */
actual fun isEngineHandshakeRefusal(e: Throwable): Boolean = false

/**
 * No route, a host that does not resolve, a connect that fails. CIO's connect timeout is mapped
 * by Ktor to `ConnectTimeoutException`, which [isNoNetworkFailure] reads, so a plain
 * `java.net.SocketTimeoutException` (a read timeout on an open connection) is not counted here.
 * The Android actual also accepts it, because OkHttp does not map its connect timeout. Keep the
 * rest of the two in step.
 */
actual fun isEngineNoNetwork(e: Throwable): Boolean =
    e is UnknownHostException || e is UnresolvedAddressException || e is NoRouteToHostException ||
        e is ConnectException
