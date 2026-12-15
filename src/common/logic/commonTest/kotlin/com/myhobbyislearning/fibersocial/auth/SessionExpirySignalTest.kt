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
        signal.signal()
        signal.signal()
        signal.signal()
        assertEquals(Unit, signal.flow.first())
        // A buffered channel would still hold two more signals here.
        assertNull(withTimeoutOrNull(100) { signal.flow.first() })
    }

    @Test
    fun `drain discards a pending signal`() = runTest {
        val signal = SessionExpirySignal()
        signal.signal()
        signal.drain()
        assertNull(withTimeoutOrNull(100) { signal.flow.first() })
    }

    @Test
    fun `a signal after drain is still delivered`() = runTest {
        val signal = SessionExpirySignal()
        signal.signal()
        signal.drain()
        signal.signal()
        assertEquals(Unit, signal.flow.first())
    }
}
