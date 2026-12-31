package com.myhobbyislearning.fibersocial.net

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.engine.darwin.DarwinHttpRequestException
import platform.Foundation.NSError
import platform.Foundation.NSURLErrorBadServerResponse
import platform.Foundation.NSURLErrorCannotConnectToHost
import platform.Foundation.NSURLErrorCannotFindHost
import platform.Foundation.NSURLErrorDNSLookupFailed
import platform.Foundation.NSURLErrorDataNotAllowed
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLErrorInternationalRoamingOff
import platform.Foundation.NSURLErrorNetworkConnectionLost
import platform.Foundation.NSURLErrorNotConnectedToInternet
import platform.Foundation.NSURLErrorTimedOut

actual fun ravelryHttpClient(): HttpClient = HttpClient(Darwin) {
    installRavelryDefaults()
}

/**
 * `NSURLSessionWebSocketTask` ends a handshake that answers anything but 101 with
 * `NSURLErrorBadServerResponse` (-1011), and Ktor wraps it in a [DarwinHttpRequestException]
 * with no status (only a 401 becomes a response). Ktor's Darwin engine reads the task's
 * `NSHTTPURLResponse` status only to complete a 401 response; for any other non-101 answer it
 * fails with the `NSError` alone. So a 5xx cannot be told from a 4xx, a 403 or a redirect to the
 * login page here: all of them are a refused handshake with no status.
 */
actual fun isEngineHandshakeRefusal(e: Throwable): Boolean =
    e is DarwinHttpRequestException && isBadServerResponse(e.origin)

internal fun isBadServerResponse(error: NSError): Boolean =
    error.domain == NSURLErrorDomain && error.code == NSURLErrorBadServerResponse

/** The device has no network: [isNoNetworkError] on the `NSError` of a [DarwinHttpRequestException]. */
actual fun isEngineNoNetwork(e: Throwable): Boolean =
    e is DarwinHttpRequestException && isNoNetworkError(e.origin)

private val NO_NETWORK_CODES = setOf(
    NSURLErrorNotConnectedToInternet,
    NSURLErrorNetworkConnectionLost,
    NSURLErrorCannotFindHost,
    NSURLErrorCannotConnectToHost,
    NSURLErrorDNSLookupFailed,
    NSURLErrorTimedOut,
    NSURLErrorDataNotAllowed,
    NSURLErrorInternationalRoamingOff,
)

internal fun isNoNetworkError(error: NSError): Boolean =
    error.domain == NSURLErrorDomain && error.code in NO_NETWORK_CODES
