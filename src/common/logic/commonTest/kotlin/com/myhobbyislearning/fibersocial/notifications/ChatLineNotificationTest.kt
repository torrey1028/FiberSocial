package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.chat.ChatMessage
import com.myhobbyislearning.fibersocial.chat.ChatMessageKind
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The content of a chat line notification and the lines that must never notify. */
class ChatLineNotificationTest {

    private fun line(
        id: Long = 100L,
        who: String? = "Ann",
        html: String = "<p>hello there</p>",
        kind: ChatMessageKind = ChatMessageKind.Message,
    ) = ChatMessage(
        id = id,
        kind = kind,
        authorUsername = who?.let(::Username),
        avatarUrl = null,
        timeText = "",
        sentAtEpochSeconds = null,
        body = HtmlPostParser.parse(html),
    )

    private fun notify(
        line: ChatMessage,
        me: String? = "Me",
        blocked: Set<Username> = emptySet(),
        visible: Long? = null,
        seen: Long? = null,
    ) = chatLineNotification(
        line = line,
        chatId = 7L,
        groupId = GroupId(3L),
        groupName = "Knitters",
        currentUsername = me?.let(::Username),
        blockedUsernames = blocked,
        visibleChatId = visible,
        newestSeenLineId = seen,
    )

    @Test
    fun `a line gives the title the body the group key and the link`() {
        val n = assertNotNull(notify(line()))
        assertEquals("Ann in #Knitters", n.title)
        assertEquals("hello there", n.body)
        assertEquals("chat_7", n.groupKey)
        assertEquals(DeepLink.Chat(7L, GroupId(3L)), n.deepLink)
        assertEquals(100L, n.lineId)
    }

    @Test
    fun `lines of one room share a group key and rooms differ`() {
        assertEquals(chatGroupKey(7L), chatGroupKey(7L))
        assertNotEquals(chatGroupKey(7L), chatGroupKey(8L))
    }

    @Test
    fun `a long line is cut to 140 characters with an ellipsis`() {
        val n = assertNotNull(notify(line(html = "<p>${"a".repeat(300)}</p>")))
        assertEquals(PREVIEW_MAX_CHARS, n.body.length)
        assertEquals("a".repeat(PREVIEW_MAX_CHARS - 1) + "…", n.body)
    }

    @Test
    fun `a line of exactly 140 characters is not cut`() {
        val n = assertNotNull(notify(line(html = "<p>${"b".repeat(PREVIEW_MAX_CHARS)}</p>")))
        assertEquals("b".repeat(PREVIEW_MAX_CHARS), n.body)
    }

    @Test
    fun `a line with a link emoji and formatting is flattened to plain text`() {
        val html = """<p>See <a href="https://example.com/x">this</a> <strong>now</strong> """ +
            """<img class="emo" src="https://example.com/s.png" alt=":heart:"/></p>"""
        assertEquals("See this now :heart:", assertNotNull(notify(line(html = html))).body)
    }

    @Test
    fun `a line of the signed in user does not notify in any case`() {
        assertNull(notify(line(who = "Me")))
        assertNull(notify(line(who = "ME")))
    }

    @Test
    fun `a line does not notify when nobody is signed in`() {
        assertNull(notify(line(), me = null))
    }

    @Test
    fun `a line of a blocked user does not notify`() {
        assertNull(notify(line(who = "Ann"), blocked = setOf(Username("ann"))))
        assertNotNull(notify(line(who = "Ann"), blocked = setOf(Username("Bob"))))
    }

    @Test
    fun `a join or leave notice does not notify`() {
        assertNull(notify(line(kind = ChatMessageKind.Presence, html = "<p>Ann has joined the chat</p>")))
    }

    @Test
    fun `a line of the room on screen does not notify but another room does`() {
        assertNull(notify(line(), visible = 7L))
        assertNotNull(notify(line(), visible = 8L))
    }

    @Test
    fun `a replayed line at or below the newest seen id does not notify`() {
        assertNull(notify(line(id = 100L), seen = 100L))
        assertNull(notify(line(id = 99L), seen = 100L))
    }

    @Test
    fun `a line just above the newest seen id notifies`() {
        assertNotNull(notify(line(id = 101L), seen = 100L))
    }

    @Test
    fun `a line without an author does not notify`() {
        assertNull(notify(line(who = null)))
    }

    @Test
    fun `a line with no text still notifies with an empty body`() {
        val n = assertNotNull(notify(line(html = "<p></p>")))
        assertEquals("", n.body)
    }

    @Test
    fun `cutPreview keeps short text and trims before the ellipsis`() {
        assertEquals("short", cutPreview("short"))
        assertEquals("a".repeat(138) + "…", cutPreview("a".repeat(138) + " " + "b".repeat(50)))
    }
}
