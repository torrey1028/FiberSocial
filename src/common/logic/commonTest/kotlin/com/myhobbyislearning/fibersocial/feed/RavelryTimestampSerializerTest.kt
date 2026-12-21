package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.Topic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.serialization.json.Json

class RavelryTimestampSerializerTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun createdAtOf(raw: String): Instant? =
        json.decodeFromString<Post>("""{"id":1,"created_at":$raw}""").createdAt

    @Test
    fun `utc timestamp decodes`() {
        assertEquals(Instant.parse("2026-07-03T10:00:00Z"), createdAtOf("\"2026/07/03 10:00:00 +0000\""))
    }

    @Test
    fun `negative offset is normalized to utc`() {
        assertEquals(Instant.parse("2026-07-09T00:30:00Z"), createdAtOf("\"2026/07/08 17:30:00 -0700\""))
    }

    @Test
    fun `positive offset is normalized to utc`() {
        assertEquals(Instant.parse("2026-07-03T08:15:00Z"), createdAtOf("\"2026/07/03 10:00:00 +0145\""))
    }

    @Test
    fun `json null decodes to null`() {
        assertNull(createdAtOf("null"))
    }

    @Test
    fun `missing key decodes to null`() {
        assertNull(json.decodeFromString<Post>("""{"id":1}""").createdAt)
    }

    @Test
    fun `blank string decodes to null`() {
        assertNull(createdAtOf("\"\""))
        assertNull(createdAtOf("\"   \""))
    }

    @Test
    fun `garbage and other formats decode to null without throwing`() {
        assertNull(createdAtOf("\"not a date\""))
        assertNull(createdAtOf("\"2024-01-15T10:00:00Z\""))
        assertNull(createdAtOf("\"2026/13/45 10:00:00 +0000\""))
    }

    @Test
    fun `one bad timestamp does not fail the other fields`() {
        val topic = json.decodeFromString<Topic>(
            """{"id":5,"title":"t","replied_at":"junk","created_at":"2026/07/03 10:00:00 +0000"}""",
        )
        assertNull(topic.repliedAt)
        assertEquals(Instant.parse("2026-07-03T10:00:00Z"), topic.createdAt)
    }

    @Test
    fun `encoding round trips in utc`() {
        val post = Post(id = 1, createdAt = Instant.parse("2026-07-03T10:00:00Z"))
        val text = json.encodeToString(Post.serializer(), post)
        assertEquals(true, text.contains("\"created_at\":\"2026/07/03 10:00:00 +0000\""), text)
        assertEquals(post.createdAt, json.decodeFromString<Post>(text).createdAt)
    }

    @Test
    fun `a parsed wire string renders its age and an unparseable one renders empty`() {
        val now = Instant.parse("2026-07-03T12:30:00Z")
        mapOf(
            "2026/07/03 12:25:00 +0000" to "5m ago",
            "2026/07/03 07:00:00 +0000" to "5h ago",
            "2026/06/20 12:30:00 +0000" to "1w ago",
            "junk" to "",
        ).forEach { (raw, expected) ->
            assertEquals(expected, relativeTimeOf(parseRavelryTimestamp(raw), now), raw)
        }
        assertEquals("", relativeTimeOf(null, now))
    }
}
