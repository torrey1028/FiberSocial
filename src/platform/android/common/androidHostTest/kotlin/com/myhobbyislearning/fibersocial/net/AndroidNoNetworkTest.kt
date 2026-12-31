package com.myhobbyislearning.fibersocial.net

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The Android actual of `isEngineNoNetwork`, which the jvm test does not reach. */
class AndroidNoNetworkTest {
    @Test
    fun `a host that does not resolve or a failed connect is no network`() {
        assertTrue(isEngineNoNetwork(UnknownHostException("host")))
        assertTrue(isEngineNoNetwork(UnresolvedAddressException()))
        assertTrue(isEngineNoNetwork(NoRouteToHostException("route")))
        assertTrue(isEngineNoNetwork(ConnectException("Network is unreachable")))
    }

    @Test
    fun `an OkHttp connect timeout is no network because the socket has no read timeout`() {
        assertTrue(isEngineNoNetwork(SocketTimeoutException("failed to connect after 10000ms")))
    }

    @Test
    fun `other failures are not no network`() {
        assertFalse(isEngineNoNetwork(IllegalStateException("unknown shape")))
        assertFalse(isEngineNoNetwork(java.io.EOFException("unexpected end of stream")))
    }
}
