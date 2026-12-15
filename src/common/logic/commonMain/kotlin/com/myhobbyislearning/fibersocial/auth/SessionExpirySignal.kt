package com.myhobbyislearning.fibersocial.auth

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * A one-shot "the session just expired" signal (issue #270). Several ViewModels
 * (`NewTopicViewModel`, `TopicDetailViewModel`, ...) each independently caught
 * [SessionExpiredException] and hand-rolled an identical `Channel<Unit>(Channel.CONFLATED)` +
 * `receiveAsFlow()` pair to notify the host screen to navigate to login; this collects that
 * boilerplate into one reusable type.
 *
 * @property flow Emits [Unit] on each [signal] call. Each emission is consumed exactly
 *   once — no replay on re-subscription. Repeated signals before collection collapse
 *   into one. Collect it to navigate to login.
 */
class SessionExpirySignal {
    private val channel = Channel<Unit>(Channel.CONFLATED)

    val flow: Flow<Unit> = channel.receiveAsFlow()

    /**
     * Discards a pending signal. Call on logout so a request that failed just before it
     * cannot log the user out again right after the next login.
     */
    fun drain() {
        channel.tryReceive()
    }

    /** Call from a caught [SessionExpiredException] to notify collectors of [flow]. */
    fun signal() {
        channel.trySend(Unit)
    }
}
