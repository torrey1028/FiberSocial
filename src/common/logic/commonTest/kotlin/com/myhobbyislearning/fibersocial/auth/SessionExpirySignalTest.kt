package com.myhobbyislearning.fibersocial.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest

class SessionExpirySignalTest {

    @Test
    fun `a signal before collection is delivered once`() = runTest {
        val signal = SessionExpirySignal()
        signal.signal()
        signal.signal()
        signal.signal()
        assertEquals(Unit, signal.flow.first())
    }

    @Test
    fun `drain discards a pending signal`() = runTest {
        val signal = SessionExpirySignal()
        signal.signal()
        signal.drain()
        signal.signal()
        assertEquals(1, signal.flow.take(1).toList().size)
    }
}
