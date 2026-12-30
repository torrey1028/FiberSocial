package com.myhobbyislearning.fibersocial.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

private class HolderFeed(override val chatId: Long) : ChatRoomFeed {
    override val frames: SharedFlow<ChatLiveFrame> = MutableSharedFlow()
    override val status: StateFlow<ChatLiveStatus> = MutableStateFlow(ChatLiveStatus.Live)
    override val presence: StateFlow<ChatPresence?> = MutableStateFlow(null)
}

/** What the service and the screens share in one process. */
class ChatRoomHolderTest {
    private val holder = ChatRoomHolder()

    @Test
    fun `a published connection is the active one and a withdraw of it clears it`() {
        val feed = HolderFeed(7L)
        holder.publish(feed)
        assertSame(feed, holder.active.value)
        holder.withdraw(feed)
        assertNull(holder.active.value)
    }

    @Test
    fun `withdrawing a connection that is not the active one changes nothing`() {
        val first = HolderFeed(7L)
        val second = HolderFeed(7L)
        holder.publish(second)
        holder.addMissed()
        holder.withdraw(first)
        assertSame(second, holder.active.value)
        assertEquals(1, holder.missed.value)
    }

    @Test
    fun `publishing and withdrawing reset the missed count`() {
        holder.addMissed()
        holder.addMissed()
        val feed = HolderFeed(7L)
        holder.publish(feed)
        assertEquals(0, holder.missed.value)
        holder.addMissed()
        holder.withdraw(feed)
        assertEquals(0, holder.missed.value)
    }

    @Test
    fun `missed lines add up until the room is opened`() {
        repeat(3) { holder.addMissed() }
        assertEquals(3, holder.missed.value)
        holder.clearMissed()
        assertEquals(0, holder.missed.value)
    }

    @Test
    fun `the room on screen and the expected service are remembered`() {
        assertNull(holder.visibleChatId.value)
        holder.setVisible(7L)
        assertEquals(7L, holder.visibleChatId.value)
        holder.setVisible(null)
        assertNull(holder.visibleChatId.value)
        assertEquals(false, holder.serviceExpected.value)
        holder.setServiceExpected(true)
        assertEquals(true, holder.serviceExpected.value)
    }

    @Test
    fun `each leave is a new signal for the room that was left`() {
        assertNull(holder.lastLeft.value)
        holder.roomLeft(7L)
        assertEquals(RoomLeft(7L, 1L), holder.lastLeft.value)
        holder.roomLeft(7L)
        assertEquals(RoomLeft(7L, 2L), holder.lastLeft.value)
        holder.roomLeft(9L)
        assertEquals(RoomLeft(9L, 3L), holder.lastLeft.value)
    }

    @Test
    fun `the launcher that does nothing does nothing`() {
        ChatRoomLauncher.None.start(com.myhobbyislearning.fibersocial.notifications.JoinedChat(7L, com.myhobbyislearning.fibersocial.feed.models.GroupId(1L)))
        ChatRoomLauncher.None.stop()
    }
}
