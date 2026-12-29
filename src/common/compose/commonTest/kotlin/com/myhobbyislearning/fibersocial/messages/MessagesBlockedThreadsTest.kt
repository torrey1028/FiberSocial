package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** A blocked counterpart stays hidden in every list, also one the server filtered (#410). */
class MessagesBlockedThreadsTest {
    private fun thread(id: Long, counterpart: String) = MessageThread(
        rootId = id,
        messages = emptyList(),
        subject = "Subject $id",
        counterpart = RavelryUser(Username(counterpart)),
        lastActivityAt = id,
        hasUnread = true,
    )

    private val unreadList = MessagesState.Loaded(
        threads = listOf(thread(1, "pal"), thread(2, "friend")),
        view = MessageListView.INBOX,
        hasMore = false,
        loadingMore = false,
        refreshing = false,
    )

    @Test
    fun `a blocked sender stays hidden in an unread list`() {
        val shown = withoutBlockedThreads(unreadList, setOf(Username("pal")))

        assertEquals(listOf(2L), assertIs<MessagesState.Loaded>(shown).threads.map { it.rootId })
    }

    @Test
    fun `an unrelated block hides nothing`() {
        val shown = withoutBlockedThreads(unreadList, setOf(Username("someoneElse")))

        assertEquals(2, assertIs<MessagesState.Loaded>(shown).threads.size)
    }
}
