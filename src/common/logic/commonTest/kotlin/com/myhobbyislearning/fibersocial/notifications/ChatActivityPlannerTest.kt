package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.chat.ChatBoxActivity
import com.myhobbyislearning.fibersocial.chat.ChatBoxTexts
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import kotlin.math.roundToLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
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
        // And an hour on it reads "about 1 hour" (1 hour of resolution), still the same event.
        val muchLater = now + 50.minutes
        assertEquals(
            ChatActivityPlan.NONE,
            ChatActivityPlanner.plan(seen, 25058L, ChatBoxActivity.Ago(60.minutes, 1.hours), muchLater),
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

    /** The text Rails `distance_of_time_in_words` shows for [ageMs] (minutes rounded, 45 to 89 is an hour). */
    private fun railsText(ageMs: Long): String {
        val minutes = (ageMs / 60_000.0).roundToLong()
        return when {
            minutes == 0L -> "less than a minute"
            minutes == 1L -> "1 minute"
            minutes < 45 -> "$minutes minutes"
            minutes < 90 -> "about 1 hour"
            minutes < 1440 -> "about ${(minutes / 60.0).roundToLong()} hours"
            minutes < 2520 -> "1 day"
            else -> "${(minutes / 1440.0).roundToLong()} days"
        }
    }

    private fun activityAt(ageMs: Long) =
        ChatBoxActivity.from(ChatBoxTexts("1 person here", railsText(ageMs)))

    @Test
    fun `one event read twice at any ages does not notify twice`() {
        val eventMs = nowMs
        val thirtySeconds = 30_000L
        // Every age where the text changes, and one step each side of it.
        // 15 s steps up to 2 days, then 60 s steps up to 6 days: the "N days" texts from 3 days up
        // change at half minutes (the age is rounded to minutes), so the coarse points sit on
        // half minutes and each edge has a read on the old text, and the suite's slowest test
        // stays short.
        val twoDays = 2 * 24 * 240L
        val fine = (0L..twoDays).map { it * thirtySeconds / 2 }
        val coarse = (1L..(4 * 24 * 60)).map { fine.last() + it * 60_000L - 30_000L }
        val grid = fine + coarse
        val edges = grid.filterIndexed { i, age -> i > 0 && railsText(age) != railsText(grid[i - 1]) }
            .flatMap { listOf(it - thirtySeconds / 2, it, it + thirtySeconds / 2) }
        assertTrue(edges.size > 50)
        val texts = edges.map { railsText(it) }.toSet()
        assertTrue("3 days" in texts && "5 days" in texts, "the grid reaches $texts")
        var checked = 0
        for (first in edges) {
            val firstNow = Instant.fromEpochMilliseconds(eventMs + first)
            val plan = ChatActivityPlanner.plan(
                room(lastActivity = 0L), 25058L, activityAt(first), firstNow,
            )
            val seen = room(lastActivity = 0L, lastSeen = plan.seenAtMs)
            for (second in grid.filter { it >= first }) {
                val secondNow = Instant.fromEpochMilliseconds(eventMs + second)
                assertNull(
                    ChatActivityPlanner.plan(seen, 25058L, activityAt(second), secondNow).notification,
                    "read at ${first / 1000} s then at ${second / 1000} s",
                )
                checked++
            }
        }
        assertTrue(checked > 100_000)
    }

    @Test
    fun `the about 1 hour step keeps a margin over the 45 minutes it spans`() {
        // Rails shows "about 1 hour" from 44.5 to 89.5 minutes: reads 45 minutes apart.
        val eventMs = nowMs
        val early = 44 * 60_000L + 31_000L
        val late = 89 * 60_000L + 29_000L
        assertEquals("about 1 hour", railsText(early))
        assertEquals("about 1 hour", railsText(late))
        val first = ChatActivityPlanner.plan(room(lastActivity = 0L), 25058L, activityAt(early), Instant.fromEpochMilliseconds(eventMs + early))
        val seen = room(lastActivity = 0L, lastSeen = first.seenAtMs)
        // Ten seconds of request time on top of the span still reads as the same event.
        val lateNow = Instant.fromEpochMilliseconds(eventMs + late + 10_000L)
        assertNull(ChatActivityPlanner.plan(seen, 25058L, activityAt(late), lateNow).notification)
    }
}
