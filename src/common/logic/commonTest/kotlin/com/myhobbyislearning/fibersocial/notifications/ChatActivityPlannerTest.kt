package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.chat.ChatBoxActivity
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** The rule that turns the chat box into "New activity" (chat-7g). */
class ChatActivityPlannerTest {
    private val now = Instant.parse("2026-12-29T12:00:00Z")
    private val nowMs = now.toEpochMilliseconds()
    private val joinedMs = nowMs - 3.hours.inWholeMilliseconds

    private fun room(lastSeen: Long? = null, lastActivity: Long = joinedMs, name: String = "FiberSocial App Test Group") =
        JoinedChat(25058L, GroupId(1L), name, joinedMs, lastActivity, lastSeenActivityMs = lastSeen)

    private fun minutesAgo(n: Long) = ChatBoxActivity.Ago(n.minutes, 1.minutes)

    @Test
    fun `an event after the join notifies with the group name and no text`() {
        val plan = ChatActivityPlanner.plan(room(), 25058L, minutesAgo(10), now)
        val notification = assertNotNull(plan.notification)
        assertEquals("New activity in #FiberSocial App Test Group", notification.title)
        assertEquals("", notification.body)
        assertEquals(DeepLink.Chat(25058L, GroupId(1L)), notification.deepLink)
        assertEquals(chatGroupKey(25058L), notification.groupKey)
        assertEquals(nowMs - 10.minutes.inWholeMilliseconds, plan.seenAtMs)
    }

    @Test
    fun `an event before the join does not notify`() {
        val plan = ChatActivityPlanner.plan(room(), 25058L, ChatBoxActivity.Ago(5.hours, 1.hours), now)
        assertEquals(ChatActivityPlan.NONE, plan)
    }

    @Test
    fun `an event within one resolution of the baseline does not notify`() {
        // The join was 3 hours ago. "about 3 hours" has a resolution of 1 hour: 3 h ago is not later.
        assertEquals(ChatActivityPlan.NONE, ChatActivityPlanner.plan(room(), 25058L, ChatBoxActivity.Ago(2.hours + 30.minutes, 1.hours), now))
        // 2 h ago with a resolution of 1 hour is later than the join by 1 hour: not by more.
        assertEquals(ChatActivityPlan.NONE, ChatActivityPlanner.plan(room(), 25058L, ChatBoxActivity.Ago(2.hours, 1.hours), now))
        // 1 hour 59 minutes ago is later by more than the resolution.
        assertNotNull(ChatActivityPlanner.plan(room(), 25058L, ChatBoxActivity.Ago(119.minutes, 1.hours), now).notification)
    }

    @Test
    fun `the same event read again does not notify twice`() {
        val first = ChatActivityPlanner.plan(room(), 25058L, minutesAgo(10), now)
        val seen = room(lastSeen = first.seenAtMs)
        // Ten minutes later the same event reads "20 minutes".
        val later = now + 10.minutes
        assertEquals(ChatActivityPlan.NONE, ChatActivityPlanner.plan(seen, 25058L, minutesAgo(20), later))
        // And an hour on it reads "about 1 hour" (45 minutes of resolution), still the same event.
        val muchLater = now + 50.minutes
        assertEquals(
            ChatActivityPlan.NONE,
            ChatActivityPlanner.plan(seen, 25058L, ChatBoxActivity.Ago(60.minutes, 45.minutes), muchLater),
        )
    }

    @Test
    fun `a newer event after a recorded one notifies`() {
        val seen = room(lastSeen = nowMs - 30.minutes.inWholeMilliseconds)
        val plan = ChatActivityPlanner.plan(seen, 25058L, minutesAgo(5), now)
        assertNotNull(plan.notification)
        assertEquals(nowMs - 5.minutes.inWholeMilliseconds, plan.seenAtMs)
    }

    @Test
    fun `a visit to the room or a line of the user after the last seen event hides it`() {
        // The user opened the room 8 minutes ago; the last event was 10 minutes ago: seen on the screen.
        val visited = room(lastSeen = null, lastActivity = nowMs - 8.minutes.inWholeMilliseconds)
        assertEquals(ChatActivityPlan.NONE, ChatActivityPlanner.plan(visited, 25058L, minutesAgo(10), now))
        // An event after the visit still notifies.
        assertNotNull(ChatActivityPlanner.plan(visited, 25058L, minutesAgo(5), now).notification)
    }

    @Test
    fun `an empty room and an unknown text notify nothing`() {
        assertEquals(ChatActivityPlan.NONE, ChatActivityPlanner.plan(room(), 25058L, ChatBoxActivity.Empty, now))
        assertEquals(ChatActivityPlan.NONE, ChatActivityPlanner.plan(room(), 25058L, ChatBoxActivity.Unknown, now))
    }

    @Test
    fun `a page of another chat room or none notifies nothing`() {
        assertEquals(ChatActivityPlan.NONE, ChatActivityPlanner.plan(room(), 99L, minutesAgo(1), now))
        assertEquals(ChatActivityPlan.NONE, ChatActivityPlanner.plan(room(), null, minutesAgo(1), now))
    }

    @Test
    fun `a room without a stored group name has a title without it`() {
        assertEquals("New activity in your chat room", ChatActivityPlanner.title(""))
        val plan = ChatActivityPlanner.plan(room(name = ""), 25058L, minutesAgo(1), now)
        assertEquals("New activity in your chat room", plan.notification?.title)
        assertNull(ChatActivityPlan.NONE.seenAtMs)
    }
}
