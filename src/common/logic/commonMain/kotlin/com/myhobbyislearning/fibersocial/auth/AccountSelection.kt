package com.myhobbyislearning.fibersocial.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The one lock, for the whole process, around every change of the selected account, and a
 * counter of the sign-outs. The app and the background sync build their own stores, so only a
 * process-wide object can order a select against a sign-out.
 *
 * A caller that wants to select an account reads [generation] **before** it starts the work
 * that names the account (it asks Ravelry who is signed in). It then selects with [selectIf].
 * A sign-out [endSession]s under the same lock and increases the counter. A select that
 * started before that sign-out is refused inside the lock, so it cannot select the old
 * account again after the detach.
 *
 * Not covered: a select whose caller read [generation] after the first detach of a sign-out
 * but before the token is cleared. The reset detaches before it clears the token on purpose.
 */
object AccountSelection {
    private val lock = Mutex()
    private val counter = MutableStateFlow(0L)

    /** The number of sign-outs so far in this process. Read it before the work that names the account. */
    val generation: Long get() = counter.value

    /** Runs [block] under the lock when no sign-out happened since [expected]. Returns whether it ran. */
    suspend fun selectIf(expected: Long, block: suspend () -> Unit): Boolean = lock.withLock {
        if (counter.value != expected) {
            false
        } else {
            block()
            true
        }
    }

    /** Runs [block] (a detach or an erase) under the lock, and marks every select that started earlier as stale. */
    suspend fun <T> endSession(block: suspend () -> T): T = lock.withLock {
        counter.update { it + 1 }
        block()
    }
}
