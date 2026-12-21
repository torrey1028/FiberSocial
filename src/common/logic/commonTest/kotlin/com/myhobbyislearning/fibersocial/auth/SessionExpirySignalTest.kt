package com.myhobbyislearning.fibersocial.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull

class SessionExpirySignalTest {

    @Test
    fun `signals before collection collapse into one`() = runTest {
        val signal = SessionExpirySignal()
        signal.signal(signal.token())
        signal.signal(signal.token())
        signal.signal(signal.token())
        assertEquals(Unit, signal.flow.first())
        // A buffered channel would still hold two more signals here.
        assertNull(withTimeoutOrNull(100) { signal.flow.first() })
    }

    @Test
    fun `drain discards a pending signal`() = runTest {
        val signal = SessionExpirySignal()
        signal.signal(signal.token())
        signal.drain()
        assertNull(withTimeoutOrNull(100) { signal.flow.first() })
    }

    @Test
    fun `a signal after drain is still delivered`() = runTest {
        val signal = SessionExpirySignal()
        signal.signal(signal.token())
        signal.drain()
        signal.signal(signal.token())
        assertEquals(Unit, signal.flow.first())
    }

    @Test
    fun `a fresh token fires the signal`() = runTest {
        val signal = SessionExpirySignal()
        signal.signal(signal.token())
        assertEquals(Unit, signal.flow.first())
    }

    @Test
    fun `a stale token is ignored`() = runTest {
        val signal = SessionExpirySignal()
        val stale = signal.token()
        signal.drain()
        signal.signal(stale)
        assertNull(withTimeoutOrNull(100) { signal.flow.first() })
    }

    @Test
    fun `a token taken after drain fires the signal`() = runTest {
        val signal = SessionExpirySignal()
        signal.drain()
        signal.signal(signal.token())
        assertEquals(Unit, signal.flow.first())
    }
}
