package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.net.ParseDispatcher
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/** The group ids [ids], in order. Shortens the many `listOf(GroupId(1L), GroupId(2L))` in tests. */
fun groupIds(vararg ids: Long): List<GroupId> = ids.map(::GroupId)

/**
 * In-memory [GroupOrderStore]; [stored] exposes what the code under test persisted and
 * [saveCount] how many times it saved, also a save of the same order.
 */
class FakeGroupOrderStore(initial: List<GroupId>? = null) : GroupOrderStore {
    var stored: List<GroupId>? = initial
        private set
    var saveCount = 0
        private set

    override suspend fun load(): List<GroupId>? = stored
    override suspend fun save(order: List<GroupId>) {
        saveCount++
        stored = order
    }
}

/** In-memory [GroupLastViewedStore]; [stored] exposes what the code under test persisted. */
class FakeGroupLastViewedStore(initial: Map<GroupId, Long>? = null) : GroupLastViewedStore {
    var stored: Map<GroupId, Long>? = initial
        private set

    override suspend fun load(): Map<GroupId, Long>? = stored
    override suspend fun save(lastViewed: Map<GroupId, Long>) { stored = lastViewed }
}

/** In-memory [LastDestinationStore]; [stored] exposes what the code under test persisted. */
class FakeLastDestinationStore(initial: LastDestination? = null) : LastDestinationStore {
    var stored: LastDestination? = initial
        private set

    override suspend fun load(): LastDestination? = stored
    override suspend fun save(destination: LastDestination) { stored = destination }
}

/**
 * In-memory [TokenStorage]. Mutex-guarded (issue #299). A raw [MockEngine] dispatches request
 * handling on `Dispatchers.IO`, and a handler that suspends (`delay`, a gate) can resume on
 * another thread, so [load] and [save] can run on different threads. A plain unsynchronized
 * `var` has no visibility guarantee under the JVM memory model, which reproduces as CI-only
 * flakiness that is near-impossible to hit locally on a mostly-idle machine. The engines of
 * [inlineMockEngine] answer on the calling thread, but a handler that suspends still can
 * resume elsewhere, so the guard stays.
 */
class FakeFeedTokenStorage(
    initial: AuthToken? = AuthToken("test-token", "test-refresh", Long.MAX_VALUE, "sess=test"),
) : TokenStorage {
    private val mutex = Mutex()
    private var stored: AuthToken? = initial
    override suspend fun save(token: AuthToken) = mutex.withLock { stored = token }
    override suspend fun load(): AuthToken? = mutex.withLock { stored }
    override suspend fun clear() = mutex.withLock { stored = null }
}

fun routingApiClient(
    storage: TokenStorage = FakeFeedTokenStorage(),
    status: (path: String) -> HttpStatusCode = { HttpStatusCode.OK },
    groupMap: com.myhobbyislearning.fibersocial.groups.GroupMapStore? = null,
    groupMemberships: com.myhobbyislearning.fibersocial.groups.GroupMembershipsStore? = null,
    route: (path: String) -> String,
): RavelryApiClient {
    val engine = inlineMockEngine { request ->
        respond(
            content = route(request.url.encodedPath),
            status = status(request.url.encodedPath),
            headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
        )
    }
    val client = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    return RavelryApiClient(client, storage, groupMap = groupMap, groupMemberships = groupMemberships)
}

/**
 * Like [routingApiClient], but [route] may suspend — lets a test gate a specific request
 * (e.g. by `url.parameters["page"]`) on a [kotlinx.coroutines.CompletableDeferred] to
 * deterministically construct an in-flight-request race window.
 *
 * Give [dispatcher] a dispatcher on the test's scheduler when two coroutines of the code
 * under test wait on requests at the same time (see `pinToTestScheduler`, which also pins
 * `ParseDispatcher`; this function leaves `ParseDispatcher` alone then). Without it, the
 * engine answers on the calling thread and `ParseDispatcher` is set to `Unconfined`, as
 * [inlineMockEngine] does. A suspended handler can then resume on another thread, at the same
 * time as the test. The app runs these coroutines on one main thread.
 */
fun suspendableRoutingApiClient(
    storage: TokenStorage = FakeFeedTokenStorage(),
    dispatcher: CoroutineDispatcher? = null,
    groupMap: com.myhobbyislearning.fibersocial.groups.GroupMapStore? = null,
    groupMemberships: com.myhobbyislearning.fibersocial.groups.GroupMembershipsStore? = null,
    route: suspend (url: io.ktor.http.Url) -> String,
): RavelryApiClient {
    if (dispatcher == null) ParseDispatcher.dispatcher = Dispatchers.Unconfined
    val engine = MockEngine(
        MockEngineConfig().apply {
            this.dispatcher = dispatcher ?: Dispatchers.Unconfined
            addHandler { request ->
                respond(
                    content = route(request.url),
                    status = HttpStatusCode.OK,
                    headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
        },
    )
    val client = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    return RavelryApiClient(client, storage, groupMap = groupMap, groupMemberships = groupMemberships)
}

fun routingApiClientCapturing(
    storage: TokenStorage = FakeFeedTokenStorage(),
    onRequest: (io.ktor.http.Url) -> Unit,
    route: (path: String) -> String,
): RavelryApiClient {
    val engine = inlineMockEngine { request ->
        onRequest(request.url)
        respond(
            content = route(request.url.encodedPath),
            status = HttpStatusCode.OK,
            headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
        )
    }
    val client = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    return RavelryApiClient(client, storage)
}

fun errorApiClient(storage: TokenStorage = FakeFeedTokenStorage()): RavelryApiClient {
    val engine = inlineMockEngine { error("Simulated network error") }
    val client = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    return RavelryApiClient(client, storage)
}

fun sessionExpiredApiClient(storage: TokenStorage = FakeFeedTokenStorage()): RavelryApiClient {
    val engine = inlineMockEngine { throw SessionExpiredException("Token expired") }
    val client = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    return RavelryApiClient(client, storage)
}

fun nullMessageApiClient(storage: TokenStorage = FakeFeedTokenStorage()): RavelryApiClient {
    val engine = inlineMockEngine { throw RuntimeException() }
    val client = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    return RavelryApiClient(client, storage)
}

// Minimal fixture JSONs shared across test classes
const val CURRENT_USER_JSON = """{"user":{"id":42,"username":"yarnie","small_photo_url":"https://example.com/a.jpg"}}"""
const val GROUPS_JSON = """{"groups":[{"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42}]}"""
const val MEMBERSHIPS_HTML = """<html><body>
<a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>
</body></html>"""
fun topicsJson(vararg ids: Long) = """{"topics":[${
    ids.joinToString(",") { """{"id":$it,"title":"Topic $it"}""" }
}]}"""
fun postsJson(vararg ids: Long) = """{"posts":[${
    ids.joinToString(",") { id ->
        """{"id":$id,"body_html":"<p>Reply $id</p>","body":"Reply $id","editable":true,"created_at":"2024/01/15 10:00:00 +0000","user":{"username":"user$id"}}"""
    }
}]}"""

/** Like [postsJson] but carrying a paginator, so load-more pagination can be exercised. */
fun postsPageJson(page: Int, pageCount: Int, vararg ids: Long) = """{"posts":[${
    ids.joinToString(",") { id ->
        """{"id":$id,"body_html":"<p>Reply $id</p>","body":"Reply $id","editable":true,"created_at":"2024/01/15 10:00:00 +0000","user":{"username":"user$id"}}"""
    }
}],"paginator":{"page":$page,"page_count":$pageCount}}"""

fun voteResponseJson(type: String, count: Int, userVoted: Boolean) = """{
    "vote_totals":{"$type":$count},
    "user_votes":[${if (userVoted) "\"$type\"" else ""}]
}"""

fun topicDetailJson(
    id: Long,
    imagesCount: Int = 0,
    sticky: Boolean = false,
    repliedAt: String? = "2024/01/${(id % 28 + 1).toString().padStart(2, '0')} 00:00:00 +0000",
    createdAt: String? = null,
    summary: String? = "Summary for topic $id",
    postsCount: Int = 2,
    summaryHtml: String? = null,
    lastRead: Int = 0,
    starter: String = "yarnie",
) = """{
  "topic":{
    "id":$id,"title":"Topic $id",
    "forum_images_count":$imagesCount,
    "sticky":$sticky,
    "forum_posts_count":$postsCount,
    "replied_at":${if (repliedAt != null) "\"$repliedAt\"" else "null"},
    "created_at":${if (createdAt != null) "\"$createdAt\"" else "null"},
    "created_by_user":{"username":"$starter"},
    "summary":${if (summary != null) "\"$summary\"" else "null"},
    "summary_html":${if (summaryHtml != null) "\"$summaryHtml\"" else "null"},
    "last_read":$lastRead
  }
}"""

fun topicCreateResponseJson(
    id: Long = 7001L,
    title: String = "My new topic",
    username: String = "yarnie",
) = """{"topic":{"id":$id,"title":"$title","forum_id":123,"forum_posts_count":1,
    "created_at":"2026/07/03 10:00:00 +0000","created_by_user":{"username":"$username"},
    "summary":"Opening post"},
    "forum_post":{"id":9001,"body_html":"<p>Opening post</p>","created_at":"2026/07/03 10:00:00 +0000","user":{"username":"$username"}}}"""

fun replyResponseJson(
    id: Long = 99L,
    username: String = "yarnie",
    bodyHtml: String = "<p>My new reply</p>",
) = """{"forum_post":{"id":$id,"body_html":"$bodyHtml","created_at":"2024/01/17 10:00:00 +0000","user":{"username":"$username"}}}"""

const val TOKEN_PAGE_HTML = """<html><head>
<meta id="authenticity-token" name="csrf-token" content="tok-abc123"/>
</head><body>home</body></html>"""

fun forumPostJson(
    id: Long = 1L,
    body: String = "edited body",
    bodyHtml: String = "<p>edited body</p>",
) = """{"forum_post":{"id":$id,"body":"$body","body_html":"$bodyHtml","editable":true,"user":{"username":"user$id"}}}"""

/** In-memory [com.myhobbyislearning.fibersocial.groups.GroupMapStore]; [stored] is what was saved. */
class FakeGroupMapStore(
    initial: Map<String, com.myhobbyislearning.fibersocial.groups.SavedGroup> = emptyMap(),
) : com.myhobbyislearning.fibersocial.groups.GroupMapStore {
    var stored: Map<String, com.myhobbyislearning.fibersocial.groups.SavedGroup> = initial
        private set

    override suspend fun load() = stored
    override suspend fun save(map: Map<String, com.myhobbyislearning.fibersocial.groups.SavedGroup>) { stored = map }

    /** Sets the check time (and optionally the name) of the entry [permalink], which must exist. */
    fun seed(permalink: String, checkedAt: Long, name: String? = null) {
        val entry = stored.getValue(permalink)
        stored = stored + (permalink to entry.copy(
            group = if (name == null) entry.group else entry.group.copy(name = name),
            checkedAtMs = checkedAt,
        ))
    }
}

/** In-memory [com.myhobbyislearning.fibersocial.groups.GroupMembershipsStore]; [stored] is what was saved. */
class FakeGroupMembershipsStore(
    initial: List<String>? = null,
) : com.myhobbyislearning.fibersocial.groups.GroupMembershipsStore {
    var stored: List<String>? = initial
        private set

    override suspend fun load() = stored
    override suspend fun save(permalinks: List<String>) { stored = permalinks }
}
