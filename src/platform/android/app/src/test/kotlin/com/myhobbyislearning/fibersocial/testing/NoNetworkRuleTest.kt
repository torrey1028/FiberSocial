package com.myhobbyislearning.fibersocial.testing

import org.junit.Test
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.io.IOException
import java.net.ProxySelector
import java.net.URL
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class NoNetworkRuleTest {
    @Test
    fun `the rule fails a test that starts a connection`() {
        val connecting = object : Statement() {
            override fun evaluate() {
                try {
                    URL("https://example.invalid").openConnection().connect()
                } catch (_: IOException) {
                    // The dead proxy refuses the connection. The rule must still have recorded it.
                }
            }
        }
        assertFailsWith<AssertionError> {
            NoNetworkRule().apply(connecting, Description.EMPTY).evaluate()
        }
    }

    @Test
    fun `the rule passes a test that starts no connection`() {
        val idle = object : Statement() {
            override fun evaluate() = Unit
        }
        NoNetworkRule().apply(idle, Description.EMPTY).evaluate()
    }

    @Test
    fun `the rule restores the earlier proxy selector after a passing test`() {
        val before = ProxySelector.getDefault()
        val idle = object : Statement() {
            override fun evaluate() = Unit
        }
        NoNetworkRule().apply(idle, Description.EMPTY).evaluate()
        assertSame(before, ProxySelector.getDefault())
    }

    @Test
    fun `the rule restores the earlier proxy selector after a failing test`() {
        val before = ProxySelector.getDefault()
        val connecting = object : Statement() {
            override fun evaluate() {
                try {
                    URL("https://example.invalid").openConnection().connect()
                } catch (_: IOException) {
                    // The rule records the lookup; the failure comes from its assertion.
                }
            }
        }
        assertFailsWith<AssertionError> {
            NoNetworkRule().apply(connecting, Description.EMPTY).evaluate()
        }
        assertSame(before, ProxySelector.getDefault())
    }
}
