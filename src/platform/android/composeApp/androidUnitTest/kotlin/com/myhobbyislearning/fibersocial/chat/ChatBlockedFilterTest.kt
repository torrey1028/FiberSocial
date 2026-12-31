package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** The block filter of the chat screen: lines, notices, names, and the rows built after it. */
class ChatBlockedFilterTest {

    private fun line(id: Long, who: String?) = ChatMessage(
        id = id,
        kind = ChatMessageKind.Message,
        authorUsername = who?.let(::Username),
        avatarUrl = null,
        timeText = "4:55 PM",
        sentAtEpochSeconds = null,
        body = HtmlPostParser.parse("<p>Line $id</p>"),
    )

    private fun joined(id: Long, who: String) = ChatMessage(
        id = id,
        kind = ChatMessageKind.Presence,
        authorUsername = Username(who),
        avatarUrl = null,
        timeText = "",
        sentAtEpochSeconds = null,
        body = HtmlPostParser.parse("<p><strong>$who</strong> has joined the chat</p>"),
    )

    private val blocked = setOf(Username("bo"))

    @Test
    fun `a blocked author's lines are removed and the others stay in order`() {
        val all = listOf(line(1, "sam"), line(2, "bo"), line(3, "sam"))
        assertEquals(listOf(1L, 3L), filterBlockedChatMessages(all, blocked).map { it.id })
    }

    @Test
    fun `a blocked user's join and leave notices are removed too`() {
        val all = listOf(joined(1, "bo"), joined(2, "sam"), joined(3, "bo"))
        assertEquals(listOf(2L), filterBlockedChatMessages(all, blocked).map { it.id })
    }

    @Test
    fun `the match ignores case like the block store`() {
        val all = listOf(line(1, "BO"), line(2, "Bo"), line(3, "sam"))
        assertEquals(listOf(3L), filterBlockedChatMessages(all, setOf(Username("bO"))).map { it.id })
    }

    @Test
    fun `a line with no author name is never removed`() {
        val all = listOf(line(1, null))
        assertEquals(all, filterBlockedChatMessages(all, blocked))
    }

    @Test
    fun `a line that only names a blocked user is not removed`() {
        val mention = line(1, "sam").copy(body = HtmlPostParser.parse("<p>@bo hello</p>"))
        assertEquals(listOf(mention), filterBlockedChatMessages(listOf(mention), blocked))
    }

    @Test
    fun `an empty block list returns the same list`() {
        val all = listOf(line(1, "bo"))
        assertSame(all, filterBlockedChatMessages(all, emptySet()))
    }

    @Test
    fun `a run of notices broken only by a blocked line is one run after the filter`() {
        val all = listOf(joined(1, "sam"), line(2, "bo"), joined(3, "sam"))
        // Unfiltered the blocked line splits the run into two rows.
        assertEquals(3, groupChatRows(all).size)
        val rows = groupChatRows(filterBlockedChatMessages(all, blocked))
        assertEquals(1, rows.size)
        assertEquals(2, (rows.single() as ChatRow.Notice).count)
    }

    @Test
    fun `a blocked user's notices do not add to the count of a run`() {
        val all = listOf(joined(1, "sam"), joined(2, "bo"), joined(3, "sam"), joined(4, "bo"))
        val rows = groupChatRows(filterBlockedChatMessages(all, blocked))
        assertEquals(2, (rows.single() as ChatRow.Notice).count)
    }

    @Test
    fun `here now names drop the blocked ones and the input list is not changed`() {
        val users = listOf(Username("sam"), Username("Bo"), Username("kit"))
        assertEquals(listOf(Username("sam"), Username("kit")), filterBlockedPresenceUsers(users, blocked))
        assertEquals(listOf(Username("sam"), Username("Bo"), Username("kit")), users)
    }

    @Test
    fun `here now names stay when nobody is blocked`() {
        val users = listOf(Username("sam"))
        assertSame(users, filterBlockedPresenceUsers(users, emptySet()))
    }
}
