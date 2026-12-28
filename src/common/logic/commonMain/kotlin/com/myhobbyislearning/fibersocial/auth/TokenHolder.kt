package com.myhobbyislearning.fibersocial.auth

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps the decoded login token in memory so a request does not decrypt it from secure
 * storage every time (an Android Keystore decrypt, an iOS Keychain read).
 *
 * One instance, [process], is shared by every `KeyValueTokenStorage` of the app (feed, auth,
 * image loader, sync worker), so a token written through one is seen by all of them.
 *
 * Rules:
 * - Only a non-null token is held. A `null` read from the store is never remembered: the store
 *   returns `null` both for a value it cannot decrypt (and removes) and for a Keystore that is
 *   busy right now (the value stays). Remembering it would log the user out until the process
 *   ends. A miss always reads the store again.
 * - [save] refills the holder after the store write succeeded. [clear] empties it even when
 *   the store write fails, so a signed-out token is never served.
 * - One lock orders reads and writes, so a slow read cannot refill the holder with a token
 *   that a [save] or [clear] replaced meanwhile. The lock is held across the store read, so a
 *   slow Keystore read delays a [save] or [clear] (it suspends, it does not block a thread).
 */
class TokenHolder {
    private val lock = Mutex()
    private var token: AuthToken? = null

    /** Returns the held token, or reads it with [read] and holds it when it is not `null`. */
    internal suspend fun load(read: suspend () -> AuthToken?): AuthToken? = lock.withLock {
        token ?: read()?.also { token = it }
    }

    /** Runs [write], then holds [value]. A failed [write] leaves the held token unchanged. */
    internal suspend fun save(value: AuthToken, write: suspend () -> Unit) = lock.withLock {
        write()
        token = value
    }

    /** Empties the holder, then runs [remove]. */
    internal suspend fun clear(remove: suspend () -> Unit) = lock.withLock {
        token = null
        remove()
    }

    /** Empties the holder without touching storage. For tests that reset a shared holder. */
    suspend fun reset() = lock.withLock { token = null }

    companion object {
        /** The holder every app `KeyValueTokenStorage` uses. */
        val process = TokenHolder()
    }
}
