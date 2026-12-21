package com.myhobbyislearning.fibersocial.testing

import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals

/**
 * Makes a unit test fail when the code under test starts a network connection. It installs a
 * recording [ProxySelector] whose only proxy is a dead one, so a client that uses the default
 * selector cannot reach a real host, and it asserts after the test that no lookup was recorded.
 * It restores the earlier selector afterwards.
 */
class NoNetworkRule : TestRule {
    private val selected = CopyOnWriteArrayList<URI>()

    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val previous = ProxySelector.getDefault()
            selected.clear()
            ProxySelector.setDefault(
                object : ProxySelector() {
                    override fun select(uri: URI): List<Proxy> {
                        selected.add(uri)
                        return listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(DEAD_HOST, 1)))
                    }

                    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
                },
            )
            try {
                base.evaluate()
                assertEquals(emptyList(), selected.toList(), "the test started a network connection")
            } finally {
                ProxySelector.setDefault(previous)
            }
        }
    }

    private companion object {
        /** `.invalid` never resolves (RFC 2606). */
        const val DEAD_HOST = "dead-proxy.invalid"
    }
}
