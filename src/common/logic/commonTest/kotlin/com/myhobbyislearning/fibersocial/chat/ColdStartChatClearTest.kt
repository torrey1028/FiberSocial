package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.KeyValueJoinedChatsStore
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

/** The cold-start clear: a stored room with no service is what a process death leaves behind. */
class ColdStartChatClearTest {
    private val store = KeyValueJoinedChatsStore(FakeKeyValueStore())
    private val holder = ChatRoomHolder()
    private val clear = ColdStartChatClear(store, holder)
    private val room = JoinedChat(7L, GroupId(3L), "Knitters", 1L, 1L)

    @Test
    fun `a stored room with no service is cleared at the first account selection`() = runTest {
        store.join(room)
        assertEquals(room, clear.onAccountSelected("42"))
        assertNull(store.load())
    }

    @Test
    fun `a stored room is kept while the service is expected`() = runTest {
        store.join(room)
        holder.setServiceExpected(true)
        assertNull(clear.onAccountSelected("42"))
        assertEquals(7L, store.load()?.chatId)
    }

    @Test
    fun `a stored room is kept while a connection is published`() = runTest {
        store.join(room)
        holder.publish(PushFeedForClear())
        assertNull(clear.onAccountSelected("42"))
        assertEquals(7L, store.load()?.chatId)
    }

    @Test
    fun `a skipped clear is tried again at the next selection`() = runTest {
        store.join(room)
        holder.setServiceExpected(true)
        assertNull(clear.onAccountSelected("42"))
        // The service stopped (a sign-out of the first account): the next selection clears.
        holder.setServiceExpected(false)
        assertEquals(room, clear.onAccountSelected("42"))
        assertNull(store.load())
    }

    @Test
    fun `a second selection of the same account clears nothing`() = runTest {
        clear.onAccountSelected("42")
        // The user joins after the start; a later feed refresh selects the same account again.
        store.join(room)
        assertNull(clear.onAccountSelected("42"))
        assertEquals(7L, store.load()?.chatId)
    }

    @Test
    fun `another account clears again once the first one's service has stopped`() = runTest {
        clear.onAccountSelected("42")
        store.join(room)
        assertEquals(room, clear.onAccountSelected("43"))
        assertNull(store.load())
    }

    @Test
    fun `nothing stored clears nothing`() = runTest {
        assertNull(clear.onAccountSelected("42"))
    }
}

private class PushFeedForClear : ChatRoomFeed {
    override val chatId = 7L
    override val frames = kotlinx.coroutines.flow.MutableSharedFlow<ChatLiveFrame>()
    override val status = kotlinx.coroutines.flow.MutableStateFlow(ChatLiveStatus.Live)
    override val presence = kotlinx.coroutines.flow.MutableStateFlow<ChatPresence?>(null)
}
