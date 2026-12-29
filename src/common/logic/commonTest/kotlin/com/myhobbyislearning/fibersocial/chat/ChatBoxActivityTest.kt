package com.myhobbyislearning.fibersocial.chat

import com.fleeksoft.ksoup.Ksoup
import com.myhobbyislearning.fibersocial.events.GroupEventsParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** The chat box of a group page: its texts and what they say about activity (chat-7g). */
class ChatBoxActivityTest {

    private fun box(state: String? = "1 person here", last: String? = null) = ChatBoxTexts(state, last)

    private fun age(last: String?) = ChatBoxActivity.from(box(last = last))

    @Test
    fun `the saved page keeps the state text and the last message text`() {
        val texts = ChatPageParser.parseChatBox(Ksoup.parse(GROUP_PAGE_CHAT_BOX_HTML))
        assertEquals(ChatBoxTexts("chat room is empty", "about 5 hours ago"), texts)
    }

    @Test
    fun `a page without a chat box has no texts`() {
        assertNull(ChatPageParser.parseChatBox(Ksoup.parse("<html><body><div id=\"events\"></div></body></html>")))
        assertEquals(ChatBoxActivity.Unknown, ChatBoxActivity.from(null))
    }

    @Test
    fun `the group page info carries the chat box texts`() {
        val html = "<html><body>${groupPageChatBox("2 people here", "16 minutes")}</body></html>"
        val info = GroupEventsParser.parsePage(html)
        assertEquals(25058L, info.chatId)
        assertEquals(ChatBoxTexts("2 people here", "16 minutes ago"), info.chatBox)
    }

    @Test
    fun `a box with a link and no last message line has a state only`() {
        val html = "<html><body>${groupPageChatBox("chat room is empty", null)}</body></html>"
        assertEquals(ChatBoxTexts("chat room is empty", null), GroupEventsParser.parsePage(html).chatBox)
    }

    @Test
    fun `a box without a link to the room has no state text`() {
        val html = "<div id=\"chat\"><a href=\"/other\">x</a><div class=\"last_message\">last message: 3 minutes ago</div></div>"
        assertEquals(ChatBoxTexts(null, "3 minutes ago"), ChatPageParser.parseChatBox(Ksoup.parse(html)))
    }

    @Test
    fun `a last message label with no text counts as no text`() {
        val html = "<div id=\"chat\"><a href=\"/chats/9\">here</a><div class=\"last_message\">last message:</div></div>"
        assertEquals(ChatBoxTexts("here", null), ChatPageParser.parseChatBox(Ksoup.parse(html)))
    }

    @Test
    fun `the measured wordings give their age and resolution`() {
        // Check A3, 2026-12-29: 15.5 min, 30 min, 45 and 60 min, 90 min after the last event.
        assertEquals(ChatBoxActivity.Ago(16.minutes, 1.minutes), age("16 minutes ago"))
        assertEquals(ChatBoxActivity.Ago(30.minutes, 1.minutes), age("30 minutes ago"))
        assertEquals(ChatBoxActivity.Ago(60.minutes, 45.minutes), age("about 1 hour ago"))
        assertEquals(ChatBoxActivity.Ago(2.hours, 1.hours), age("about 2 hours ago"))
    }

    @Test
    fun `the other forms of the Rails ladder give their age and resolution`() {
        assertEquals(ChatBoxActivity.Ago(Duration.ZERO, 1.minutes), age("less than a minute ago"))
        assertEquals(ChatBoxActivity.Ago(1.minutes, 1.minutes), age("1 minute ago"))
        assertEquals(ChatBoxActivity.Ago(5.hours, 1.hours), age("about 5 hours ago"))
        assertEquals(ChatBoxActivity.Ago(1.days, 1.days), age("1 day ago"))
        assertEquals(ChatBoxActivity.Ago(3.days, 1.days), age("3 days ago"))
    }

    @Test
    fun `the text is read without regard to case and extra space`() {
        assertEquals(ChatBoxActivity.Ago(2.hours, 1.hours), age("  About 2   Hours  Ago "))
        // The label "ago" is optional: the parser strips it, not the page markup.
        assertEquals(ChatBoxActivity.Ago(7.minutes, 1.minutes), age("7 minutes"))
    }

    @Test
    fun `the empty room is its own outcome whatever the last message says`() {
        assertEquals(ChatBoxActivity.Empty, ChatBoxActivity.from(box(state = "chat room is empty")))
        assertEquals(
            ChatBoxActivity.Empty,
            ChatBoxActivity.from(box(state = "Chat room is empty", last = "about 5 hours ago")),
        )
    }

    @Test
    fun `a missing or unknown text is its own outcome`() {
        assertEquals(ChatBoxActivity.Unknown, age(null))
        assertEquals(ChatBoxActivity.Unknown, age("about 1 month ago"))
        assertEquals(ChatBoxActivity.Unknown, age("over 2 years ago"))
        assertEquals(ChatBoxActivity.Unknown, age("a while ago"))
        assertEquals(ChatBoxActivity.Unknown, age(""))
    }
}
