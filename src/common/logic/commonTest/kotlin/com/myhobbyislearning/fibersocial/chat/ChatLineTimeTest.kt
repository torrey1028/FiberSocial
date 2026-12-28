package com.myhobbyislearning.fibersocial.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.datetime.TimeZone

/**
 * The time beside a chat line. The fixture frame id 1798322158 is 2026-12-26 21:55:58 UTC, and
 * the fixture markup says "4:55 PM" (the Ravelry account's zone, UTC-5).
 */
class ChatLineTimeTest {
    private fun liveLine(): ChatMessage {
        val frame = assertNotNull(ChatLiveFrameParser.parse(CHAT_NCHAN_FRAME))
        return assertNotNull(ChatPageParser.parseLiveLine(frame))
    }

    @Test
    fun `a live line shows its frame time in the zone given`() {
        val line = liveLine()
        assertEquals("1:55 PM", line.displayTime(TimeZone.of("America/Los_Angeles")))
        assertEquals("6:55 AM", line.displayTime(TimeZone.of("Asia/Tokyo")))
        assertEquals("9:55 PM", line.displayTime(TimeZone.UTC))
    }

    @Test
    fun `midnight and noon show as 12`() {
        val base = liveLine()
        // 2026-12-27 00:05:00 UTC and 12:05:00 UTC
        assertEquals("12:05 AM", base.copy(sentAtEpochSeconds = 1798329900L).displayTime(TimeZone.UTC))
        assertEquals("12:05 PM", base.copy(sentAtEpochSeconds = 1798373100L).displayTime(TimeZone.UTC))
    }

    @Test
    fun `a history line keeps the clock time of the page in every zone`() {
        val history = assertNotNull(ChatPageParser.parseHistory(25058L, "<html><body>$CHAT_PAGE_HISTORY_HTML</body></html>"))
        val line = history.messages.first { it.kind == ChatMessageKind.Message }
        assertEquals(null, line.sentAtEpochSeconds)
        assertEquals("4:55 PM", line.displayTime(TimeZone.of("America/Los_Angeles")))
        assertEquals("4:55 PM", line.displayTime(TimeZone.of("Asia/Tokyo")))
    }

    @Test
    fun `a notice has no time`() {
        val notice = assertNotNull(
            ChatPageParser.parseHistory(25058L, "<html><body>$CHAT_PAGE_HISTORY_HTML</body></html>"),
        ).messages.first { it.kind == ChatMessageKind.Presence }
        assertEquals("", notice.displayTime(TimeZone.UTC))
    }
}
