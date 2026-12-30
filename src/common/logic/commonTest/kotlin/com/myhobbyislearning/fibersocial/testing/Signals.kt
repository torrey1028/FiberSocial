package com.myhobbyislearning.fibersocial.testing

import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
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
 * The wait runs on `Dispatchers.Default`, so [timeout] is real time. A signal can come from a
 * request that runs on another thread (a raw `MockEngine` answers on `Dispatchers.IO`, a parked
 * handler resumes where its gate completes) when `awaitChildren(...)` returns: the test
 * scheduler is idle, so under virtual time the clock jumps past [timeout] before the real
 * response arrives, and the test failed falsely. The real-time wait gives that late signal the
 * time to arrive.
 */
suspend fun <T> Flow<T>.awaitSignal(timeout: Duration = 5.seconds): T {
    var received = false
    val value = withContext(Dispatchers.Default) {
        withTimeoutOrNull(timeout) { first().also { received = true } }
    }
    if (!received) fail("Expected the flow to emit within $timeout, but it did not")
    @Suppress("UNCHECKED_CAST")
    return value as T
}

/**
 * Waits for a latch that a request handler completes on an IO thread, and fails the test if it
 * is not completed within [timeout]. A bare `await()` turns a request that never arrives into a
 * hang that ends only when `runTest` times out. The wait is in real time for the reason given at
 * [awaitSignal].
 */
suspend fun CompletableDeferred<Unit>.awaitArrival(timeout: Duration = 5.seconds) {
    val arrived = withContext(Dispatchers.Default) { withTimeoutOrNull(timeout) { await() } }
    if (arrived == null) fail("Expected the latch to be completed within $timeout, but it was not")
}
