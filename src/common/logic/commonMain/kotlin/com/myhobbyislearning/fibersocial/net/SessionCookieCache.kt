package com.myhobbyislearning.fibersocial.net

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How long the image loaders reuse one read of the session cookie. */
val SESSION_COOKIE_CACHE_TTL: Duration = 30.seconds

/**
 * Keeps the last result of [load] for [ttl].
 *
 * An image-heavy thread fires dozens of concurrent image requests, and reading the token
 * store (a decrypt on Android, a Keychain read on iOS) for each one is needless repeated
 * work. The short [ttl] bounds how long a stale cookie can linger after a re-login,
 * without hooking into the login or logout flow. A null result is cached too. The first
 * call always loads.
 */
class SessionCookieCache(
    private val ttl: Duration = SESSION_COOKIE_CACHE_TTL,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val load: suspend () -> String?,
) {
    private val lock = Mutex()
    private var cached: String? = null
    private var cachedAt: TimeMark? = null

    suspend fun get(): String? = lock.withLock {
        val at = cachedAt
        if (at == null || at.elapsedNow() > ttl) {
            cached = load()
            cachedAt = timeSource.markNow()
        }
        cached
    }
}

/** True for `ravelry.com` and its subdomains, the only hosts that receive the session cookie. */
fun isRavelryHost(host: String): Boolean = host == "ravelry.com" || host.endsWith(".ravelry.com")

/**
 * Adds [sessionCookie] to an existing `Cookie` header value. Per RFC 6265 a Cookie header
 * is one semicolon-separated line, not repeated headers. Returns null when there is no
 * usable cookie to add.
 */
fun mergeCookieHeader(existing: String?, sessionCookie: String?): String? {
    if (sessionCookie.isNullOrEmpty()) return null
    return if (existing == null) sessionCookie else "$existing; $sessionCookie"
}
