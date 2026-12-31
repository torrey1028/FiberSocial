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
import platform.Foundation.NSURLErrorNotConnectedToInternet

actual fun ravelryHttpClient(): HttpClient = HttpClient(Darwin) {
    installRavelryDefaults()
}

/**
 * `NSURLSessionWebSocketTask` ends a handshake that answers anything but 101 with
 * `NSURLErrorBadServerResponse` (-1011), and Ktor wraps it in a [DarwinHttpRequestException]
 * with no status (only a 401 becomes a response). As read from the Ktor 3.6.3 klib (unverified on
 * a device): the Darwin engine reads the task's `NSHTTPURLResponse` status only to complete a 401
 * response; for any other non-101 answer it fails with the `NSError` alone. So a 5xx cannot be
 * told from a 4xx, a 403 or a redirect to the login page here: all of them are a refused
 * handshake with no status.
 */
actual fun isEngineHandshakeRefusal(e: Throwable): Boolean =
    e is DarwinHttpRequestException && isBadServerResponse(e.origin)

internal fun isBadServerResponse(error: NSError): Boolean =
    error.domain == NSURLErrorDomain && error.code == NSURLErrorBadServerResponse

/**
 * The device has no network: [isNoNetworkError] on the `NSError` of a [DarwinHttpRequestException].
 *
 * The list holds only codes for a failure before the request reached the server.
 * `NSURLErrorNetworkConnectionLost` (-1005) and `NSURLErrorTimedOut` (-1001) are left out: a
 * server or proxy that closes or never answers a handshake gives them too, and that would keep a
 * refused resume id for ever. A radio lost mid-handshake counts as one try; the tries after it
 * get -1009 at once and are not counted. (Code meanings are Apple's documented ones; unverified
 * on a device.)
 */
actual fun isEngineNoNetwork(e: Throwable): Boolean =
    e is DarwinHttpRequestException && isNoNetworkError(e.origin)

private val NO_NETWORK_CODES = setOf(
    NSURLErrorNotConnectedToInternet,
    NSURLErrorCannotFindHost,
    NSURLErrorCannotConnectToHost,
    NSURLErrorDNSLookupFailed,
    NSURLErrorDataNotAllowed,
    NSURLErrorInternationalRoamingOff,
)

internal fun isNoNetworkError(error: NSError): Boolean =
    error.domain == NSURLErrorDomain && error.code in NO_NETWORK_CODES
