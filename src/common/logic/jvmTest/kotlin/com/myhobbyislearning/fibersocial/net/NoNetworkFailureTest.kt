package com.myhobbyislearning.fibersocial.net

import io.ktor.client.network.sockets.ConnectTimeoutException
import java.net.ConnectException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NoNetworkFailureTest {
    @Test
    fun `a host that does not resolve is no network`() {
        assertTrue(isNoNetworkFailure(UnknownHostException("host")))
        assertTrue(isNoNetworkFailure(UnresolvedAddressException()))
    }

    @Test
    fun `a failed or timed out connect is no network`() {
        assertTrue(isNoNetworkFailure(ConnectException("Network is unreachable")))
        assertTrue(isNoNetworkFailure(ConnectTimeoutException("connect")))
    }

    @Test
    fun `a cause of the failure is read too`() {
        assertTrue(isNoNetworkFailure(IllegalStateException("wrapped", UnknownHostException("host"))))
    }

    @Test
    fun `other failures are not no network`() {
        assertFalse(isNoNetworkFailure(IllegalStateException("unknown shape")))
        assertFalse(isNoNetworkFailure(java.net.SocketTimeoutException("read")))
    }
}
