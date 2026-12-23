package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.moderation.reportMessageEmailUri
import io.ktor.http.decodeURLQueryComponent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

/** Pure-function tests for [reportMessageEmailUri]; no Android runtime involved. */
class ReportMessageEmailUriTest {

    private val message = Message(
        id = 9_876,
        subject = "Yarn & more",
        sentAt = Instant.parse("2026-07-03T10:00:00Z"),
        contentHtml = "<p>secret text</p>",
    )

    private fun body(uri: String) = uri.substringAfter("body=").decodeURLQueryComponent()

    @Test
    fun `mailto targets the developer address with a subject naming the message`() {
        val uri = reportMessageEmailUri(message, Username("friend"))

        assertTrue(uri.startsWith("mailto:myhobbyislearning@gmail.com?"))
        val subject = uri.substringAfter("subject=").substringBefore("&body=")
        assertEquals("FiberSocial message report: Yarn & more", subject.decodeURLQueryComponent())
    }

    @Test
    fun `body identifies the sender and the message`() {
        val body = body(reportMessageEmailUri(message, Username("friend")))

        assertTrue(body.contains("Sender: @friend"))
        assertTrue(body.contains("Subject: Yarn & more"))
        assertTrue(body.contains("Message ID: 9876"))
        assertTrue(body.contains("Sent: 2026-07-03T10:00:00Z"))
    }

    @Test
    fun `body does not quote the message text`() {
        assertFalse(body(reportMessageEmailUri(message, Username("friend"))).contains("secret"))
    }

    @Test
    fun `an unknown sender and send time degrade gracefully`() {
        val body = body(reportMessageEmailUri(message.copy(sentAt = null), sender = null))

        assertTrue(body.contains("Sender: unknown"))
        assertFalse(body.contains("Sent:"))
    }

    @Test
    fun `a blank subject shows as no subject in the email`() {
        val uri = reportMessageEmailUri(message.copy(subject = "  "), Username("friend"))

        val subject = uri.substringAfter("subject=").substringBefore("&body=")
        assertEquals(
            "FiberSocial message report: (no subject)",
            subject.decodeURLQueryComponent(),
        )
        assertTrue(body(uri).contains("Subject: (no subject)"))
    }
}
