package com.myhobbyislearning.fibersocial.testing

import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Waits for the next value of a signal flow such as `sessionExpired` and fails the test if none
 * arrives within [timeout]. A bare `first()` turns a missing signal into a hang that ends only
 * when `runTest` times out.
 *
 * Rule: call this after `awaitChildren(...)`. Inside `runTest` the timeout is virtual time, so
 * it fails at once when the signal is missing. But if a MockEngine request is still running on
 * `Dispatchers.IO`, the scheduler is idle and the virtual clock jumps past [timeout] before the
 * real response arrives. The test then fails falsely.
 */
suspend fun <T> Flow<T>.awaitSignal(timeout: Duration = 1.seconds): T {
    var received = false
    val value = withTimeoutOrNull(timeout) { first().also { received = true } }
    if (!received) fail("Expected the flow to emit within $timeout, but it did not")
    @Suppress("UNCHECKED_CAST")
    return value as T
}
