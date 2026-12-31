package com.myhobbyislearning.fibersocial.net

import io.ktor.client.engine.darwin.DarwinHttpRequestException
import platform.Foundation.NSError
import platform.Foundation.NSURLErrorBadServerResponse
import platform.Foundation.NSURLErrorCannotFindHost
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLErrorNetworkConnectionLost
import platform.Foundation.NSURLErrorNotConnectedToInternet
import platform.Foundation.NSURLErrorTimedOut
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DarwinHandshakeRefusalTest {
    private fun darwin(domain: String?, code: Long) =
        DarwinHttpRequestException(NSError.errorWithDomain(domain.orEmpty(), code, null))

    @Test
    fun `a bad server response is a refused handshake`() {
        assertTrue(isEngineHandshakeRefusal(darwin(NSURLErrorDomain, NSURLErrorBadServerResponse)))
    }

    @Test
    fun `a timeout is not a refused handshake`() {
        assertFalse(isEngineHandshakeRefusal(darwin(NSURLErrorDomain, NSURLErrorTimedOut)))
    }

    @Test
    fun `the same code in another domain is not a refused handshake`() {
        assertFalse(isEngineHandshakeRefusal(darwin("OtherDomain", NSURLErrorBadServerResponse)))
    }

    @Test
    fun `an exception that is not from Darwin is not a refused handshake`() {
        assertFalse(isEngineHandshakeRefusal(IllegalStateException("x")))
    }

    @Test
    fun `no internet and an unknown host are no network`() {
        listOf(
            NSURLErrorNotConnectedToInternet,
            NSURLErrorCannotFindHost,
        ).forEach { assertTrue(isEngineNoNetwork(darwin(NSURLErrorDomain, it))) }
    }

    @Test
    fun `a lost connection or a timeout can follow a sent request so it is not no network`() {
        assertFalse(isEngineNoNetwork(darwin(NSURLErrorDomain, NSURLErrorNetworkConnectionLost)))
        assertFalse(isEngineNoNetwork(darwin(NSURLErrorDomain, NSURLErrorTimedOut)))
    }

    @Test
    fun `a bad server response or another domain is not no network`() {
        assertFalse(isEngineNoNetwork(darwin(NSURLErrorDomain, NSURLErrorBadServerResponse)))
        assertFalse(isEngineNoNetwork(darwin("OtherDomain", NSURLErrorNotConnectedToInternet)))
        assertFalse(isEngineNoNetwork(IllegalStateException("x")))
    }
}
