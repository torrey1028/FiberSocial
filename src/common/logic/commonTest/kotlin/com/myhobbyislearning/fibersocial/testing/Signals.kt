package com.myhobbyislearning.fibersocial.testing

import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Waits for the next value of a signal flow such as `sessionExpired` and fails the test if none
 * arrives within [timeout]. A bare `first()` turns a missing signal into a hang that ends only
 * when `runTest` times out.
 *
 * The wait runs on `Dispatchers.Default`, so [timeout] is real time. With virtual time
 * (coroutines 1.11) the clock could jump past [timeout] before a ready value was read, and the
 * test failed falsely. Call this after `awaitChildren(...)` so the signal is already sent.
 */
suspend fun <T> Flow<T>.awaitSignal(timeout: Duration = 1.seconds): T {
    var received = false
    val value = withContext(Dispatchers.Default) { withTimeoutOrNull(timeout) { first().also { received = true } } }
    if (!received) fail("Expected the flow to emit within $timeout, but it did not")
    @Suppress("UNCHECKED_CAST")
    return value as T
}
