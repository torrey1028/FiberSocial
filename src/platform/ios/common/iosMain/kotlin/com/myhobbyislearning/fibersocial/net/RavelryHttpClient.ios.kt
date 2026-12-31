package com.myhobbyislearning.fibersocial.net

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.engine.darwin.DarwinHttpRequestException
import platform.Foundation.NSError
import platform.Foundation.NSURLErrorBadServerResponse
import platform.Foundation.NSURLErrorDomain

actual fun ravelryHttpClient(): HttpClient = HttpClient(Darwin) {
    installRavelryDefaults()
}

/**
 * `NSURLSessionWebSocketTask` ends a handshake that answers anything but 101 with
 * `NSURLErrorBadServerResponse` (-1011), and Ktor wraps it in a [DarwinHttpRequestException]
 * with no status (only a 401 becomes a response).
 */
actual fun isEngineHandshakeRefusal(e: Throwable): Boolean =
    e is DarwinHttpRequestException && isBadServerResponse(e.origin)

internal fun isBadServerResponse(error: NSError): Boolean =
    error.domain == NSURLErrorDomain && error.code == NSURLErrorBadServerResponse
