package com.myhobbyislearning.fibersocial.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.time.Instant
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

    private fun historyLine(readAt: Instant): ChatMessage {
        val history = assertNotNull(
            ChatPageParser.parseHistory(25058L, "<html><body>$CHAT_PAGE_HISTORY_HTML</body></html>", readAt),
        )
        return history.messages.first { it.kind == ChatMessageKind.Message }
    }

    @Test
    fun `a history line and the same line live show the same time in a non-Eastern zone`() {
        val live = liveLine()
        // The page was read two minutes after the line was sent (21:55:58 UTC).
        val history = historyLine(Instant.fromEpochSeconds(1798322158L + 120))
        val los = TimeZone.of("America/Los_Angeles")
        assertEquals("1:55 PM", live.displayTime(los))
        assertEquals(live.displayTime(los), history.displayTime(los))
        assertEquals(live.displayTime(TimeZone.of("Asia/Tokyo")), history.displayTime(TimeZone.of("Asia/Tokyo")))
        assertEquals(live.displayTime(TimeZone.UTC), history.displayTime(TimeZone.UTC))
    }

    @Test
    fun `a history line from the evening before takes the day before`() {
        // Read at 2026-12-27 05:00 UTC (00:00 Eastern): "4:55 PM" is the evening of the 26th.
        val line = historyLine(Instant.fromEpochSeconds(1798347600L))
        assertEquals(1798322100L, line.sentAtEpochSeconds)
    }

    @Test
    fun `history lines that cross midnight get the right days`() {
        val html = historyPage("11:50 PM" to 1L, "12:10 AM" to 2L, "12:20 AM" to 3L)
        val history = assertNotNull(
            ChatPageParser.parseHistory(25058L, html, Instant.fromEpochSeconds(1798347600L + 3600)),
        )
        val stamps = history.messages.map { assertNotNull(it.sentAtEpochSeconds) }
        // 2026-12-26 23:50, 2026-12-27 00:10 and 00:20 Eastern
        assertEquals(listOf(1798347000L, 1798348200L, 1798348800L), stamps)
    }

    @Test
    fun `a history line with a time that cannot be read keeps its text`() {
        val html = historyPage("yesterday" to 1L)
        val line = assertNotNull(
            ChatPageParser.parseHistory(25058L, html, Instant.fromEpochSeconds(1798347600L)),
        ).messages.single()
        assertEquals(null, line.sentAtEpochSeconds)
        assertEquals("yesterday", line.displayTime(TimeZone.UTC))
    }

    @Test
    fun `a history read without a read time keeps the page text`() {
        val history = assertNotNull(ChatPageParser.parseHistory(25058L, "<html><body>$CHAT_PAGE_HISTORY_HTML</body></html>"))
        val line = history.messages.first { it.kind == ChatMessageKind.Message }
        assertEquals(null, line.sentAtEpochSeconds)
        assertEquals("4:55 PM", line.displayTime(TimeZone.of("Asia/Tokyo")))
    }

    private fun historyPage(vararg lines: Pair<String, Long>): String {
        val body = lines.joinToString("\n") { (time, id) ->
            """<div class="chat_message" id="chat_message_$id"><div class="message">""" +
                """<div class="name">a</div><div class="time">$time</div>""" +
                """<div class="message_body markdown"><p>x</p></div></div></div>"""
        }
        return "<html><body><div id=\"talk_messages\">$body</div></body></html>"
    }

    @Test
    fun `a notice has no time`() {
        val notice = assertNotNull(
            ChatPageParser.parseHistory(25058L, "<html><body>$CHAT_PAGE_HISTORY_HTML</body></html>"),
        ).messages.first { it.kind == ChatMessageKind.Presence }
        assertEquals("", notice.displayTime(TimeZone.UTC))
    }
}
