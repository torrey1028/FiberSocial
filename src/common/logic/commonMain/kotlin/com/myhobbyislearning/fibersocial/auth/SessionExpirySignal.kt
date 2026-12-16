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
 *
 * Call every member on the main thread. [generation] is a plain field with no lock.
 */
class SessionExpirySignal {
    private val channel = Channel<Unit>(Channel.CONFLATED)

    val flow: Flow<Unit> = channel.receiveAsFlow()

    private var generation = 0

    /**
     * Proof of which session a request started under. Take it with [token] BEFORE the
     * request starts, and hand it to [signal] when the request fails with
     * [SessionExpiredException].
     */
    @kotlin.jvm.JvmInline
    value class Token internal constructor(internal val generation: Int)

    /** Captures the current session. Call it when the operation starts, not when it fails. */
    fun token(): Token = Token(generation)

    /**
     * Discards a pending signal and ends the current session for every [Token] taken so
     * far. Call on logout so a request that failed just before it cannot log the user out
     * again right after the next login, and a request that is still running cannot do it
     * later either.
     */
    fun drain() {
        generation++
        channel.tryReceive()
    }

    /**
     * Notifies collectors of [flow], unless [token] is stale: a [drain] ran after it was
     * taken, so the request belongs to an earlier login and must not end the new one.
     */
    fun signal(token: Token) {
        if (token.generation == generation) channel.trySend(Unit)
    }

    /**
     * Notifies collectors of [flow] without a session check. This is the legacy overload.
     * It stays only until the follow-up issue moves its callers to [signal] with a [Token].
     * Do not use it in new code.
     */
    fun signal() {
        channel.trySend(Unit)
    }
}
