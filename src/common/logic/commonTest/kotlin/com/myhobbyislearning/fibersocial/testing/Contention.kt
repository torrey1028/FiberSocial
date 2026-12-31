package com.myhobbyislearning.fibersocial.testing

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Holds every caller of [await] until [expected] callers have arrived, then lets them all go.
 * A handler that calls it parks each request, so a test can make several requests reach the
 * handler before any of them is answered. The inline engine runs a request that does not park
 * to its end before the next one starts, so without this the race under test never happens.
 */
class Barrier(private val expected: Int) {
    private val gate = CompletableDeferred<Unit>()
    private val lock = Mutex()
    private var arrived = 0

    suspend fun await() {
        lock.withLock { if (++arrived == expected) gate.complete(Unit) }
        gate.await()
    }
}

/**
 * Keeps a token refresh in flight for 50 ms of real time, so a second caller that has its 401
 * meanwhile reaches the refresh while the first one is still running. A virtual-time or
 * `yield()` window could end before that. Real time costs 50 ms and never fails correct code:
 * with the refresh lock in place the window length does not matter. Without it, a second
 * caller still sees the old token and refreshes again.
 */
suspend fun slowRefreshWindow() = withContext(Dispatchers.Default) { delay(50) }
