package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.feed.html.PostBlock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatLiveFrameTest {

    @Test
    fun `the fixture frame loses its header and keeps the id and the line`() {
        val frame = assertNotNull(ChatLiveFrameParser.parse(CHAT_NCHAN_FRAME))
        assertEquals("1798322158:0", frame.eventId)
        assertEquals(1798322158L, frame.epochSeconds)
        assertEquals(17076844L, frame.chatMessageId)
        assertEquals(0, frame.messageType)
        assertTrue(frame.messageHtml.contains("chat_message_17076844"))
    }

    @Test
    fun `a frame without the content-type line is read the same way`() {
        val raw = "id: 12:3\n\n" + CHAT_NCHAN_FRAME.substringAfter("\n\n")
        val frame = assertNotNull(ChatLiveFrameParser.parse(raw))
        assertEquals("12:3", frame.eventId)
        assertEquals(17076844L, frame.chatMessageId)
    }

    @Test
    fun `the options string is a second JSON document and a broken one only drops the type`() {
        val broken = "id: 1:0\n\n{\"chatMessageId\":5,\"message\":\"<div></div>\",\"options\":\"{not json\"}"
        val frame = assertNotNull(ChatLiveFrameParser.parse(broken))
        assertNull(frame.messageType)
        val notice = "id: 1:0\n\n{\"chatMessageId\":5,\"message\":\"<div></div>\"," +
            "\"options\":\"{\\\"messageType\\\":1}\"}"
        assertEquals(1, assertNotNull(ChatLiveFrameParser.parse(notice)).messageType)
    }

    @Test
    fun `a frame that is not a chat frame is skipped`() {
        // A raw frame is not JSON: the header is what makes it readable.
        assertNull(ChatLiveFrameParser.parse(CHAT_NCHAN_FRAME.substringAfter("\n\n")))
        assertNull(ChatLiveFrameParser.parse("id: 1:0\n\nnot json"))
        assertNull(ChatLiveFrameParser.parse("id: 1:0\n\n[1,2]"))
        assertNull(ChatLiveFrameParser.parse("id: 1:0\n\n{\"chatMessageId\":\"x\",\"message\":\"m\"}"))
        assertNull(ChatLiveFrameParser.parse("id: 1:0\n\n{\"chatMessageId\":1}"))
        assertNull(ChatLiveFrameParser.parse(""))
        // The header must start the frame.
        assertNull(ChatLiveFrameParser.parse("x\n" + CHAT_NCHAN_FRAME))
    }

    @Test
    fun `the shape of a frame never holds its text`() {
        val shape = ChatLiveFrameParser.describeShape(CHAT_NCHAN_FRAME)
        assertFalse(shape.contains("QA"))
        assertTrue(shape.contains("header=true"))
        assertTrue(ChatLiveFrameParser.describeShape("junk").contains("header=false"))
    }

    @Test
    fun `a live line has the id of its markup and the time of its frame`() {
        val frame = assertNotNull(ChatLiveFrameParser.parse(CHAT_NCHAN_FRAME))
        val line = assertNotNull(ChatPageParser.parseLiveLine(frame))
        assertEquals(17076844L, line.id)
        assertEquals(ChatMessageKind.Message, line.kind)
        assertEquals("4:55 PM", line.timeText)
        assertEquals(1798322158L, line.sentAtEpochSeconds)
        assertTrue(line.body.blocks.filterIsInstance<PostBlock.Paragraph>().isNotEmpty())
    }

    @Test
    fun `a fragment without a line gives no line`() {
        assertNull(ChatPageParser.parseLiveLine(ChatLiveFrame("1:0", 1, "<p>hi</p>", null)))
    }

    private fun line(id: Long, sentAt: Long? = null) = assertNotNull(
        ChatPageParser.parseLiveLine(ChatLiveFrame("1:0", id, liveHtml(id), null)),
    ).copy(sentAtEpochSeconds = sentAt)

    @Test
    fun `merging adds a new line by id and keeps one copy of a known line`() {
        val base = listOf(line(1), line(3))
        assertEquals(listOf(1L, 2L, 3L), mergeChatMessages(base, listOf(line(2), line(3))).map { it.id })
        assertEquals(base, mergeChatMessages(base, emptyList()))
    }

    @Test
    fun `merging gives a known line the send time of the live copy`() {
        val merged = mergeChatMessages(listOf(line(1)), listOf(line(1, sentAt = 99)))
        assertEquals(99L, merged.single().sentAtEpochSeconds)
        // A time read from the page is replaced by the exact live one; a copy with none changes nothing.
        assertEquals(99L, mergeChatMessages(listOf(line(1, 5)), listOf(line(1, 99))).single().sentAtEpochSeconds)
        assertEquals(5L, mergeChatMessages(listOf(line(1, 5)), listOf(line(1))).single().sentAtEpochSeconds)
    }
}

/** The HTML fragment of one live line, shaped like the fixture. */
internal fun liveHtml(id: Long, text: String = "hello") =
    "<div class=\"chat_message\" id=\"chat_message_$id\"><div class=\"message\">" +
        "<div class=\"name\">[REDACTED]</div><div class=\"time\"> 5:00 PM</div>" +
        "<div class=\"message_body markdown\"><p>$text</p></div></div></div>"

/** One raw frame with a header, as the socket delivers it. */
internal fun liveFrameText(id: Long, eventId: String = "${1798322000 + id % 1000}:0", text: String = "hello"): String =
    "id: $eventId\ncontent-type: application/x-www-form-urlencoded\n\n" +
        "{\"timestamp\":\"0-x\",\"chatMessageId\":$id,\"message\":\"" +
        liveHtml(id, text).replace("\"", "\\\"") + "\",\"options\":\"{\\\"messageType\\\":0}\"}"
