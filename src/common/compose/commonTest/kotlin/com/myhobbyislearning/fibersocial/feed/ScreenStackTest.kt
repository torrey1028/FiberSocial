package com.myhobbyislearning.fibersocial.feed

import androidx.compose.runtime.saveable.SaverScope
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.UserSearchResult
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class ScreenStackTest {
    private val group = Group(id = GroupId(10), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42), badgeUrl = "b", shortDescription = null)
    private val item = FeedItem(
        id = TopicId(100), groupId = GroupId(10), groupName = "KAL Hub", lastPostAt = Instant.parse("2026-07-09T00:30:00Z"),
        author = RavelryUser(username = Username("yarnie"), avatarUrl = null, id = 42), title = "Topic 100",
        bodySummary = "s", bodySummaryHtml = "<p>s</p>", postCount = 3, unreadCount = 2,
        firstUnreadPostNumber = 2, sticky = true, createdAt = null,
    )

    private fun roundTrip(stack: ScreenStack): ScreenStack = with(ScreenStack.saver) {
        restore(SaverScope { true }.save(stack)!!)!!
    }

    @Test
    fun `an empty stack has no top`() {
        assertNull(ScreenStack().top)
    }

    @Test
    fun `pushBelowHigher goes on top when no screen draws over it`() {
        val stack = ScreenStack(listOf(Screen.GroupSearch))
        stack.pushBelowHigher(Screen.Topic(item))
        assertEquals(listOf(Screen.GroupSearch, Screen.Topic(item)), stack.entries)
    }

    @Test
    fun `pushBelowHigher goes under a screen that draws over it`() {
        val stack = ScreenStack(listOf(Screen.Settings, Screen.About))
        stack.pushBelowHigher(Screen.Topic(item))
        assertEquals(listOf(Screen.Topic(item), Screen.Settings, Screen.About), stack.entries)
        assertEquals(Screen.About, stack.top)
    }

    @Test
    fun `saved state restores a topic with both timestamps`() {
        val timed = item.copy(createdAt = Instant.parse("2026-07-01T08:15:30Z"))
        assertEquals(listOf(Screen.Topic(timed)), roundTrip(ScreenStack(listOf(Screen.Topic(timed)))).entries)
    }

    @Test
    fun `saved state restores a topic with no timestamps`() {
        val untimed = item.copy(lastPostAt = null, createdAt = null)
        assertEquals(listOf(Screen.Topic(untimed)), roundTrip(ScreenStack(listOf(Screen.Topic(untimed)))).entries)
    }

    @Test
    fun `pushBelowHigher ignores a screen already on the stack`() {
        val stack = ScreenStack(listOf(Screen.Topic(item), Screen.Settings))
        stack.pushBelowHigher(Screen.Topic(item))
        assertEquals(listOf(Screen.Topic(item), Screen.Settings), stack.entries)
    }

    @Test
    fun `pushing the top screen again is ignored`() {
        val stack = ScreenStack()
        stack.push(Screen.Settings)
        stack.push(Screen.Settings)
        assertEquals(listOf<Screen>(Screen.Settings), stack.entries)
    }

    @Test
    fun `remove takes the screen out from under the top`() {
        val stack = ScreenStack(listOf(Screen.Settings, Screen.About))
        stack.remove(Screen.Settings)
        assertEquals(listOf<Screen>(Screen.About), stack.entries)
    }

    @Test
    fun `remove of a missing screen changes nothing`() {
        val stack = ScreenStack(listOf(Screen.Settings))
        stack.remove(Screen.About)
        assertEquals(listOf<Screen>(Screen.Settings), stack.entries)
    }

    @Test
    fun `removeAll drops every match`() {
        val stack = ScreenStack(listOf(Screen.Topic(item), Screen.Settings, Screen.Topic(item.copy(id = TopicId(7)))))
        stack.removeAll { it is Screen.Topic }
        assertEquals(listOf<Screen>(Screen.Settings), stack.entries)
    }

    @Test
    fun `replace swaps in place`() {
        val stack = ScreenStack(listOf(Screen.Settings, Screen.NewTopic))
        stack.replace(Screen.NewTopic, Screen.Topic(item))
        assertEquals(listOf(Screen.Settings, Screen.Topic(item)), stack.entries)
    }

    @Test
    fun `insertBelow puts a screen under the given one`() {
        val detail = Screen.EventDetail("spring-meetup")
        val stack = ScreenStack(listOf(detail))
        stack.insertBelow(detail, Screen.Events(group))
        assertEquals(listOf(Screen.Events(group), detail), stack.entries)
    }

    @Test
    fun `clear empties the stack`() {
        val stack = ScreenStack(listOf(Screen.Settings, Screen.About))
        stack.clear()
        assertTrue(stack.entries.isEmpty())
    }

    @Test
    fun `every screen survives a save and restore`() {
        val all = listOf(
            Screen.Feedback,
            Screen.DeleteAccount("https://example.com/people/yarnie/edit", Username("yarnie")),
            Screen.DeleteAccount("https://example.com/people/edit", null),
            Screen.About,
            Screen.BlockedUsers,
            Screen.Settings,
            Screen.NewMessage(null),
            Screen.NewMessage(UserSearchResult(id = 9, username = Username("sam"), displayName = "Sam", avatarUrl = "a")),
            Screen.NewMessage(UserSearchResult(id = null, username = Username("sam"), displayName = "sam", avatarUrl = null)),
            Screen.ReplyMessage(77),
            Screen.Topic(item),
            Screen.Topic(item.copy(firstUnreadPostNumber = null, author = RavelryUser(Username("p")), sticky = false)),
            Screen.GroupSearch,
            Screen.NewTopic,
            Screen.EventDetail("spring-meetup"),
            Screen.NewEvent(group),
            Screen.Events(group.copy(badgeUrl = null, shortDescription = "d")),
            Screen.Chat(group, 25058),
        )
        assertEquals(all, roundTrip(ScreenStack(all)).entries)
    }

    @Test
    fun `an unreadable entry is dropped and the rest is kept`() = with(ScreenStack.saver) {
        val saved: List<List<Any?>> = listOf(listOf("settings"), listOf("from the future"), listOf("reply", "not a number"), listOf("about"))
        val restored = restore(saved)!!
        assertEquals(listOf<Screen>(Screen.Settings, Screen.About), restored.entries)
    }
}
