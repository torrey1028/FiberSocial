package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.auth.RateLimitedException
import io.ktor.http.fromHttpToGmtDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

/** The longest pause after a 429, whatever `Retry-After` asks for. */
internal const val RATE_LIMIT_MAX_PAUSE_MS = 60_000L

/** The pause after a first 429 that has no readable `Retry-After`. It doubles on each next 429. */
internal const val RATE_LIMIT_FIRST_PAUSE_MS = 2_000L

/**
 * The shared pause after Ravelry answers 429. One instance belongs to one client (both
 * transports share it), so every read of that client waits for the same pause: a fan-out that has hit the limit stops
 * sending at once, and the requests that were queued behind its permits start only after the
 * pause.
 *
 * The pause is the `Retry-After` of the response (see [parseRetryAfterMs]), or a growing delay
 * when there is none: [RATE_LIMIT_FIRST_PAUSE_MS], doubled for each 429 in a row. Both are
 * capped at [RATE_LIMIT_MAX_PAUSE_MS]. A request that succeeds ends the run of 429s. A 429 that
 * arrives while a pause is still running belongs to the same burst and does not count as a
 * next one in a row.
 *
 * @param now The clock, in epoch milliseconds. A test sets its own.
 * @param pause How to wait. The default is [delay], so a test with virtual time never sleeps.
 */
internal class RateLimitBackoff(
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val lock = Mutex()
    private var blockedUntilMs = 0L
    private var consecutive = 0

    /**
     * Waits until the pause that a 429 set is over. Returns at once when there is none. A later
     * 429 can extend the pause while this waits, so it checks again after each wait.
     */
    suspend fun awaitClear() {
        while (true) {
            val wait = remainingMs()
            if (wait <= 0) return
            pause(wait)
        }
    }

    /** The time left of the running pause in milliseconds, or 0 or less when there is none. */
    suspend fun remainingMs(): Long = lock.withLock { blockedUntilMs - now() }

    /** Records a 429 and returns the pause it sets, in milliseconds. */
    suspend fun recordRateLimited(retryAfterMs: Long?): Long = lock.withLock {
        // One burst is one step: a 429 that arrives inside the running pause is not a next one.
        if (now() >= blockedUntilMs) consecutive++
        val growing = (RATE_LIMIT_FIRST_PAUSE_MS shl (consecutive - 1).coerceIn(0, 10))
        val wait = (retryAfterMs ?: growing).coerceIn(0L, RATE_LIMIT_MAX_PAUSE_MS)
        // A later 429 never shortens a pause that is already running.
        blockedUntilMs = maxOf(blockedUntilMs, now() + wait)
        wait
    }

    /** A request succeeded: the next 429 starts the growing delay again. */
    suspend fun recordSuccess() {
        lock.withLock { consecutive = 0 }
    }
}

/** A 429 as the exception callers see: [header] is the response's `Retry-After`, or `null`. */
internal fun rateLimited(header: String?, nowMs: Long): RateLimitedException =
    RateLimitedException(parseRetryAfterMs(header, nowMs))

/**
 * The wait that a `Retry-After` header asks for, in milliseconds: a number of seconds, or an
 * HTTP date (counted from [nowMs]; a date in the past gives 0). `null` when the header is
 * missing, negative or not readable.
 */
internal fun parseRetryAfterMs(header: String?, nowMs: Long): Long? {
    val value = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    value.toLongOrNull()?.let { return if (it < 0) null else it.coerceAtMost(Long.MAX_VALUE / 1000) * 1000 }
    val date = try {
        value.fromHttpToGmtDate().timestamp
    } catch (_: Exception) {
        return null
    }
    return (date - nowMs).coerceAtLeast(0L)
}
