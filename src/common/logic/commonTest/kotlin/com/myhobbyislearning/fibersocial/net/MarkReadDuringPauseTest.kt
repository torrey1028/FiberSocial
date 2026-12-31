package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.auth.RateLimitedException
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.forum.ForumApi
import com.myhobbyislearning.fibersocial.messages.MessagesApi
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import io.ktor.client.HttpClient
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest

/**
 * The automatic mark-read calls wait for a running 429 pause so the topic or message still
 * ends up read. A user action (mark unread) fails at once instead.
 */
class MarkReadDuringPauseTest {

    private class Rig {
        var clock = 5_000L
        val waits = mutableListOf<Long>()
        val paths = mutableListOf<String>()
        private var calls = 0
        val backoff = RateLimitBackoff(now = { clock }, pause = { waits += it; clock += it })
        val http = HttpClient(
            inlineMockEngine { request ->
                paths += request.url.encodedPath
                if (calls++ == 0) {
                    respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "9"))
                } else {
                    respond("{}", HttpStatusCode.OK)
                }
            },
        )
        val json = RavelryJsonTransport(http, FakeFeedTokenStorage(), backoff = backoff)

        suspend fun startPause() {
            assertFailsWith<RateLimitedException> { json.get("/x.json") }
        }
    }

    @Test
    fun `markTopicRead waits for a running pause and then sends`() = runTest {
        val rig = Rig()
        rig.startPause()

        ForumApi(rig.json, RavelryWebTransport(rig.http, FakeFeedTokenStorage(), rig.backoff))
            .markTopicRead(TopicId(100L), 7)

        assertEquals(listOf(9_000L), rig.waits)
        assertEquals(listOf("/x.json", "/topics/100/read.json"), rig.paths)
    }

    @Test
    fun `markMessageRead waits for a running pause and then sends`() = runTest {
        val rig = Rig()
        rig.startPause()

        MessagesApi(rig.json).markMessageRead(1001L)

        assertEquals(listOf(9_000L), rig.waits)
        assertEquals(listOf("/x.json", "/messages/1001/mark_read.json"), rig.paths)
    }

    @Test
    fun `markMessageUnread still fails at once during a pause`() = runTest {
        val rig = Rig()
        rig.startPause()

        assertFailsWith<RateLimitedException> { MessagesApi(rig.json).markMessageUnread(1001L) }

        assertEquals(emptyList(), rig.waits)
        assertEquals(listOf("/x.json"), rig.paths)
    }
}
