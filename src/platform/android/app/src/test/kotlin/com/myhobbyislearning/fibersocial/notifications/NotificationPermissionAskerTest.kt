package com.myhobbyislearning.fibersocial.notifications

import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Test

class NotificationPermissionAskerTest {
    @Test
    fun `the answer of the dialog is the result`() = runBlocking {
        val asker = NotificationPermissionAsker { true }
        val answer = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }
        asker.onResult(true)
        assertEquals(true, answer.await())
    }

    @Test
    fun `a refusal is false`() = runBlocking {
        val asker = NotificationPermissionAsker { true }
        val answer = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }
        asker.onResult(false)
        assertEquals(false, answer.await())
    }

    @Test
    fun `a dialog that cannot show is false at once`() = runBlocking {
        assertEquals(false, NotificationPermissionAsker { false }.ask())
    }

    @Test
    fun `a second ask while one waits is false and the first still gets its answer`() = runBlocking {
        val asker = NotificationPermissionAsker { true }
        val first = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }
        assertEquals(false, asker.ask())
        asker.onResult(true)
        assertEquals(true, first.await())
    }

    @Test
    fun `cancel ends a waiting ask with false`() = runBlocking {
        val asker = NotificationPermissionAsker { true }
        val answer = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }
        asker.cancel()
        assertEquals(false, answer.await())
    }

    @Test
    fun `an answer with no ask waiting does nothing and the next ask works`() = runBlocking {
        val asker = NotificationPermissionAsker { true }
        asker.onResult(true)
        val answer = async(start = CoroutineStart.UNDISPATCHED) { asker.ask() }
        asker.onResult(false)
        assertEquals(false, answer.await())
    }
}
