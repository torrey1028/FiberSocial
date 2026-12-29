package com.myhobbyislearning.fibersocial.notifications

import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Test

class NotificationPermissionAskerTest {
    private fun asker(shows: Boolean = true) =
        NotificationPermissionAsker().also { it.attach { shows } }

    @Test
    fun `an ask with no activity attached is false at once`() = runBlocking {
        assertEquals(false, NotificationPermissionAsker().ask())
    }

    @Test
    fun `a new activity attached while an ask waits answers it`() = runBlocking {
        val first: () -> Boolean = { true }
        val asker = NotificationPermissionAsker().also { it.attach(first) }
        val answer = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }
        asker.detach(first)
        asker.attach { true }
        asker.onResult(true)
        assertEquals(true, answer.await())
    }

    @Test
    fun `the old activity detaching keeps the lambda of the new one`() = runBlocking {
        val old: () -> Boolean = { true }
        val asker = NotificationPermissionAsker().also { it.attach(old) }
        // A rotation: the new activity attaches in onCreate, then the old one's onDestroy detaches.
        asker.attach { true }
        asker.detach(old)
        val answer = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }
        asker.onResult(true)
        assertEquals(true, answer.await())
    }

    @Test
    fun `the answer of the dialog is the result`() = runBlocking {
        val asker = asker()
        val answer = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }
        asker.onResult(true)
        assertEquals(true, answer.await())
    }

    @Test
    fun `a refusal is false`() = runBlocking {
        val asker = asker()
        val answer = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }
        asker.onResult(false)
        assertEquals(false, answer.await())
    }

    @Test
    fun `a dialog that cannot show is false at once`() = runBlocking {
        assertEquals(false, asker(shows = false).ask())
    }

    @Test
    fun `a second ask while one waits is false and the first still gets its answer`() = runBlocking {
        val asker = asker()
        val first = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }
        assertEquals(false, asker.ask())
        asker.onResult(true)
        assertEquals(true, first.await())
    }

    @Test
    fun `cancel ends a waiting ask with false`() = runBlocking {
        val asker = asker()
        val answer = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }
        asker.cancel()
        assertEquals(false, answer.await())
    }

    @Test
    fun `an answer with no ask waiting does nothing and the next ask works`() = runBlocking {
        val asker = asker()
        asker.onResult(true)
        val answer = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }
        asker.onResult(false)
        assertEquals(false, answer.await())
    }
}
