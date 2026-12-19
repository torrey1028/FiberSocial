package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.testing.awaitChildren
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull

/** The two [launchSubmit] isCurrent guards that the view model tests do not reach. */
@OptIn(ExperimentalCoroutinesApi::class)
class TopicSubmitTest {
    @Test
    fun `a generic failure is dropped when isCurrent turns false during the request`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            var current = true
            val calls = mutableListOf<String>()
            launchSubmit(
                expirySignal = SessionExpirySignal(),
                isCurrent = { current },
                request = {
                    gate.await()
                    throw IllegalStateException("HTTP 500")
                },
                onSuccess = { calls += "success" },
                onSessionExpired = { calls += "expired" },
                onError = { calls += "error" },
            )
            current = false
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(emptyList(), calls)
        }

    @Test
    fun `a session expiry is dropped and not signalled when isCurrent turns false`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            var current = true
            val calls = mutableListOf<String>()
            val signal = SessionExpirySignal()
            launchSubmit(
                expirySignal = signal,
                isCurrent = { current },
                request = {
                    gate.await()
                    throw SessionExpiredException("401")
                },
                onSuccess = { calls += "success" },
                onSessionExpired = { calls += "expired" },
                onError = { calls += "error" },
            )
            current = false
            gate.complete(Unit)
            awaitChildren(coroutineContext[Job]!!)
            assertEquals(emptyList(), calls)
            // The token is still valid here, so only the isCurrent guard keeps the signal silent.
            assertNull(withTimeoutOrNull(100) { signal.flow.first() })
        }
}
