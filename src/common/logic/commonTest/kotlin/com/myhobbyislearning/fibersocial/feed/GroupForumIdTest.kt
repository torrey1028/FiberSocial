package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.net.RavelryEndpoints
import com.myhobbyislearning.fibersocial.notifications.KnownGroupPosts
import com.myhobbyislearning.fibersocial.notifications.NotificationState
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * [GroupId] and [ForumId] are value classes that must read and write the bare number: the Ravelry
 * JSON and every stored value predate them and must decode and re-encode byte-identical.
 */
class GroupForumIdTest {
    private val json = Json

    private inline fun <reified T> roundTrip(serializer: kotlinx.serialization.KSerializer<T>, saved: String) {
        assertEquals(saved, json.encodeToString(serializer, json.decodeFromString(serializer, saved)))
    }

    @Test
    fun `saved group order decodes and re-encodes byte-identical`() =
        roundTrip(ListSerializer(GroupId.serializer()), "[30,10,20]")

    @Test
    fun `saved last-viewed map keeps its string keys`() =
        roundTrip(MapSerializer(GroupId.serializer(), Long.serializer()), """{"3":5,"7":9}""")

    @Test
    fun `saved subscribed groups decode and re-encode byte-identical`() =
        roundTrip(SetSerializer(GroupId.serializer()), "[10,20]")

    @Test
    fun `saved notification state decodes and re-encodes byte-identical`() {
        val saved = """{"knownGroups":{"1":{"latestActivityMs":123,"lastSeenMs":456}},"unseededEventGroups":[7]}"""
        roundTrip(NotificationState.serializer(), saved)
        val state = json.decodeFromString(NotificationState.serializer(), saved)
        assertEquals(KnownGroupPosts(123L, 456L), state.knownGroups[GroupId(1L)])
        assertEquals(setOf(GroupId(7L)), state.unseededEventGroups)
    }

    @Test
    fun `saved last destination decodes and re-encodes byte-identical`() =
        roundTrip(LastDestination.serializer(), """{"type":"group","id":5}""")

    @Test
    fun `Ravelry group JSON keeps plain numbers for id and forum_id`() {
        val saved = """{"id":1,"name":"G","permalink":"g","forum_id":42}"""
        val group = json.decodeFromString(Group.serializer(), saved)
        assertEquals(GroupId(1L), group.id)
        assertEquals(ForumId(42L), group.forumId)
        assertEquals(saved, json.encodeToString(Group.serializer(), group))
    }

    @Test
    fun `a group id and a forum id with the same number are different values`() {
        assertNotEquals<Any>(GroupId(5L), ForumId(5L))
        assertEquals("5", GroupId(5L).toString())
        assertEquals("5", ForumId(5L).toString())
    }

    @Test
    fun `the forum id and not the group id builds the forum topics path`() = runTest {
        val group = Group(id = GroupId(10L), name = "G", permalink = "g", forumId = ForumId(77L))
        var path: String? = null
        val engine = inlineMockEngine { request ->
            path = request.url.encodedPath
            respond(
                content = """{"topics":[]}""",
                status = HttpStatusCode.OK,
                headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val httpClient = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        // getGroupTopics takes a ForumId, so passing group.id here does not compile.
        RavelryApiClient(httpClient, FakeFeedTokenStorage()).getGroupTopics(group.forumId)
        assertEquals(RavelryEndpoints.forumTopics(ForumId(77L)), path)
        assertEquals("/forums/77/topics.json", path)
    }
}
