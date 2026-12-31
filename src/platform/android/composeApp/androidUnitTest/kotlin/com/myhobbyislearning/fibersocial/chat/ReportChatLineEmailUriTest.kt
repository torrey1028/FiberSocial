package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.moderation.reportChatLineEmailUri
import io.ktor.http.decodeURLQueryComponent
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Pure-function tests for [reportChatLineEmailUri]; no Android runtime involved. */
class ReportChatLineEmailUriTest {

    private val line = ChatMessage(
        id = 9_876,
        kind = ChatMessageKind.Message,
        authorUsername = Username("sam"),
        avatarUrl = null,
        timeText = "4:55 PM",
        sentAtEpochSeconds = null,
        body = HtmlPostParser.parse("<p>secret words</p>"),
    )

    private fun subject(uri: String) =
        uri.substringAfter("subject=").substringBefore("&body=").decodeURLQueryComponent()

    private fun body(uri: String) = uri.substringAfter("body=").decodeURLQueryComponent()

    @Test
    fun `mailto targets the developer address with a subject naming the group`() {
        val uri = reportChatLineEmailUri("Knit & Purl", 25058, line)

        assertTrue(uri.startsWith("mailto:myhobbyislearning@gmail.com?"))
        assertEquals("FiberSocial chat report: Knit & Purl", subject(uri))
    }

    @Test
    fun `body names the group the chat link the line the author and the time`() {
        val body = body(reportChatLineEmailUri("Knit & Purl", 25058, line))

        assertTrue(body.contains("Group: Knit & Purl"))
        assertTrue(body.contains("Chat link: https://www.ravelry.com/chats/25058"))
        assertTrue(body.contains("Line ID: 9876"))
        assertTrue(body.contains("Author: @sam"))
        assertTrue(body.contains("Time: 4:55 PM (page time, the Ravelry zone)"))
    }

    @Test
    fun `body does not quote the text of the line`() {
        val uri = reportChatLineEmailUri("Knit", 1, line)

        assertFalse(body(uri).contains("secret"))
        assertFalse(uri.contains("secret"))
    }

    @Test
    fun `the fields are url encoded so an ampersand in the group name cannot split them`() {
        val uri = reportChatLineEmailUri("A&B=C", 1, line)

        // One subject and one body parameter, and the raw ampersand and equals sign are escaped.
        assertEquals(2, uri.substringAfter("?").split("&").size)
        assertFalse(uri.substringAfter("subject=").substringBefore("&body=").contains("&"))
        assertTrue(uri.contains("A%26B%3DC"))
    }

    @Test
    fun `an unknown author and a blank time degrade gracefully`() {
        val body = body(reportChatLineEmailUri("Knit", 1, line.copy(authorUsername = null, timeText = " ")))

        assertTrue(body.contains("Author: unknown"))
        assertFalse(body.contains("Time:"))
    }

    @Test
    fun `a line with a send time shows the time in the given zone and names the zone`() {
        val live = line.copy(sentAtEpochSeconds = 1_798_322_158L)

        val la = body(reportChatLineEmailUri("Knit", 1, live, TimeZone.of("America/Los_Angeles")))
        val tokyo = body(reportChatLineEmailUri("Knit", 1, live, TimeZone.of("Asia/Tokyo")))

        assertTrue(la.contains("Time: about 1:55 PM (shown in America/Los_Angeles)"))
        assertTrue(tokyo.contains("Time: about 6:55 AM (shown in Asia/Tokyo)"))
        assertFalse(la.contains("4:55 PM"))
    }
}
