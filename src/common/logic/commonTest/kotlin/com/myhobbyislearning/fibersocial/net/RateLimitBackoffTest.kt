package com.myhobbyislearning.fibersocial.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

/** [RateLimitBackoff] and [parseRetryAfterMs], with a test clock and a recorded wait. */
class RateLimitBackoffTest {
    private var clock = 1_000_000L
    private val waits = mutableListOf<Long>()

    private fun backoff() = RateLimitBackoff(now = { clock }, pause = { waits += it; clock += it })

    @Test
    fun `no 429 means no wait`() = runTest {
        backoff().awaitClear()
        assertEquals(emptyList(), waits)
    }

    @Test
    fun `a Retry-After sets the wait of the next request`() = runTest {
        val b = backoff()
        assertEquals(7_000L, b.recordRateLimited(7_000L))
        b.awaitClear()
        assertEquals(listOf(7_000L), waits)
    }

    @Test
    fun `the wait shrinks as the clock moves and ends at the deadline`() = runTest {
        val b = backoff()
        b.recordRateLimited(7_000L)
        clock += 5_000L
        b.awaitClear()
        clock += 2_000L
        b.awaitClear()
        assertEquals(listOf(2_000L), waits)
    }

    @Test
    fun `without a Retry-After the wait doubles on each 429 in a row up to the cap`() = runTest {
        val b = backoff()
        // Each 429 comes after the running pause, so each is the next one in a row.
        val pauses = (1..8).map { b.recordRateLimited(null).also { clock += it } }
        assertEquals(
            listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L, 60_000L),
            pauses,
        )
    }

    @Test
    fun `a burst of 429s inside one pause is one step`() = runTest {
        val b = backoff()
        val pauses = (1..3).map { b.recordRateLimited(null) }
        assertEquals(listOf(2_000L, 2_000L, 2_000L), pauses)
        b.awaitClear()
        assertEquals(listOf(2_000L), waits)
    }

    @Test
    fun `a 429 after the pause ended is the next step`() = runTest {
        val b = backoff()
        b.recordRateLimited(null)
        clock += 2_000L
        assertEquals(4_000L, b.recordRateLimited(null))
    }

    @Test
    fun `a waiter keeps waiting when a later 429 extends the pause`() = runTest {
        var extended = false
        lateinit var b: RateLimitBackoff
        b = RateLimitBackoff(
            now = { clock },
            pause = {
                waits += it
                clock += it
                if (!extended) {
                    extended = true
                    b.recordRateLimited(5_000L)
                }
            },
        )
        b.recordRateLimited(2_000L)
        b.awaitClear()
        assertEquals(listOf(2_000L, 5_000L), waits)
        assertEquals(0L, b.remainingMs())
    }

    @Test
    fun `a Retry-After above the cap is cut to the cap`() = runTest {
        assertEquals(RATE_LIMIT_MAX_PAUSE_MS, backoff().recordRateLimited(3_600_000L))
    }

    @Test
    fun `a success starts the growing wait again`() = runTest {
        val b = backoff()
        clock += b.recordRateLimited(null)
        clock += b.recordRateLimited(null)
        b.recordSuccess()
        assertEquals(RATE_LIMIT_FIRST_PAUSE_MS, b.recordRateLimited(null))
    }

    @Test
    fun `a shorter later 429 does not shorten a running wait`() = runTest {
        val b = backoff()
        b.recordRateLimited(30_000L)
        b.recordRateLimited(1_000L)
        b.awaitClear()
        assertEquals(listOf(30_000L), waits)
    }

    @Test
    fun `Retry-After in seconds`() {
        assertEquals(120_000L, parseRetryAfterMs("120", 0L))
        assertEquals(0L, parseRetryAfterMs(" 0 ", 0L))
    }

    @Test
    fun `Retry-After as an HTTP date counts from now and never goes below zero`() {
        // Sun, 06 Nov 1994 08:49:37 GMT is 784111777000 ms after the epoch.
        val date = "Sun, 06 Nov 1994 08:49:37 GMT"
        assertEquals(30_000L, parseRetryAfterMs(date, 784_111_747_000L))
        assertEquals(0L, parseRetryAfterMs(date, 784_111_800_000L))
    }

    @Test
    fun `a missing or unreadable Retry-After is null`() {
        assertNull(parseRetryAfterMs(null, 0L))
        assertNull(parseRetryAfterMs("", 0L))
        assertNull(parseRetryAfterMs("-5", 0L))
        assertNull(parseRetryAfterMs("soon", 0L))
    }
}
