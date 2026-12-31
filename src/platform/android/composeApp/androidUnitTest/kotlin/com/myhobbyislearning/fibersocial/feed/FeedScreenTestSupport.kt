package com.myhobbyislearning.fibersocial.feed

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.chat.ChatMembership
import com.myhobbyislearning.fibersocial.chat.ChatRoomHolder
import com.myhobbyislearning.fibersocial.chat.ChatViewModel
import com.myhobbyislearning.fibersocial.events.EventDetailViewModel
import com.myhobbyislearning.fibersocial.events.EventsViewModel
import com.myhobbyislearning.fibersocial.events.NewEventViewModel
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feedback.FeedbackViewModel
import com.myhobbyislearning.fibersocial.feedback.SupportGroup
import com.myhobbyislearning.fibersocial.messages.MessagesViewModel
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.JoinedChatsStore
import com.myhobbyislearning.fibersocial.profile.UserProfileViewModel
import com.myhobbyislearning.fibersocial.projects.ProjectPageViewModel
import com.myhobbyislearning.fibersocial.projects.ProjectPhotoPickerViewModel
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.Json

/** Shared by the FeedScreen tests: real view models over one API client, no network. */
class MemoryTokens : TokenStorage {
    private var token: AuthToken? = AuthToken("t", "r", Long.MAX_VALUE, "sess=test")
    override suspend fun save(token: AuthToken) { this.token = token }
    override suspend fun load(): AuthToken? = token
    override suspend fun clear() { token = null }
}

class MemoryOrder : GroupOrderStore {
    private var order: List<GroupId>? = null
    override suspend fun load() = order
    override suspend fun save(order: List<GroupId>) { this.order = order }
}

class MemoryLastViewed : GroupLastViewedStore {
    private var map: Map<GroupId, Long>? = null
    override suspend fun load() = map
    override suspend fun save(lastViewed: Map<GroupId, Long>) { map = lastViewed }
}

/** A joined-chats store in memory (the real one needs the account-keyed stores of a device). */
class MemoryJoinedChats : JoinedChatsStore {
    var room: JoinedChat? = null

    /** While set, [load] waits for it: the room is "not read yet". */
    var loadGate: CompletableDeferred<Unit>? = null
    override suspend fun load(): JoinedChat? {
        loadGate?.await()
        return room
    }
    override suspend fun join(chat: JoinedChat): JoinedChat? {
        val previous = room
        room = chat
        return previous?.takeIf { it.chatId != chat.chatId }
    }
    override suspend fun recordActivity(chatId: Long, at: kotlin.time.Instant) {
        room = room?.takeIf { it.chatId == chatId }?.copy(lastActivityMs = at.toEpochMilliseconds()) ?: room
    }
    override suspend fun recordFrameId(chatId: Long, frameId: String) = Unit
    override suspend fun recordLineId(chatId: Long, lineId: Long) = Unit
    override suspend fun recordSeenActivity(chatId: Long, atMs: Long) {
        room = room?.takeIf { it.chatId == chatId }?.copy(lastSeenActivityMs = atMs) ?: room
    }
    override suspend fun leave(): JoinedChat? = room.also { room = null }
}

class FakeFeedScreenModel(
    api: RavelryApiClient,
    scope: CoroutineScope,
    messagesEnabled: Boolean = true,
    val joinedChats: MemoryJoinedChats = MemoryJoinedChats(),
    now: () -> Instant = { Clock.System.now() },
    // Null: a socket that never opens. A test that needs the presence heartbeat passes a model
    // whose socket opens.
    chatModel: ((RavelryApiClient, CoroutineScope) -> ChatViewModel)? = null,
) : FeedScreenModel {
    private val repository = FeedRepository(api, messagesEnabled = messagesEnabled)
    override val feed = FeedViewModel(repository, scope, MemoryOrder(), MemoryLastViewed())
    override val groupSearch = GroupSearchViewModel(repository, scope)
    override val groupPreview = GroupPreviewViewModel(repository, scope)
    override val topicDetail = TopicDetailViewModel(api, scope)
    override val newTopic = NewTopicViewModel(api, scope)
    override val newTopicImage = ImageAttachmentViewModel(api, scope)
    override val replyImage = ImageAttachmentViewModel(api, scope)
    override val projectPicker = ProjectPhotoPickerViewModel(api, scope)
    override val projectPage = ProjectPageViewModel(api, scope)
    override val userProfile = UserProfileViewModel(api, scope)
    override val feedback = FeedbackViewModel(api, scope)
    override val feedbackImage = ImageAttachmentViewModel(api, scope)
    override val events = EventsViewModel(api, scope)
    override val eventDetail = EventDetailViewModel(api, scope)
    override val newEvent = NewEventViewModel(api, scope)
    override val messages = MessagesViewModel(api, scope)
    // A socket that never fails: no retry, and so no page read after five failures, in the test.
    override val chat = (chatModel ?: ChatViewModel::withIdleLiveClient)(api, scope)
    override val chatRoomHolder = ChatRoomHolder()
    // The "room left" signal is wired as in the real model (FeedScreenModels).
    override val chatMembership =
        ChatMembership(joinedChats, api::leaveChat, now, onRoomLeft = chatRoomHolder::roomLeft)
    override val persistenceScope: CoroutineScope = scope

    override fun attachNewTopicImage(uri: String) = Unit
    override fun attachReplyImage(uri: String) = Unit
    override fun attachFeedbackImage(uri: String) = Unit
    override suspend fun ravelrySessionCookie(): String? = null
    override fun debugForceSessionExpiry() = Unit
    override fun debugForceFeedError() = Unit
}

/** The chat id of the KAL Hub test room. */
const val NAV_CHAT_ID = 4242L

/** The chat box of the group page: the link carries [NAV_CHAT_ID]. */
const val NAV_CHAT_BOX_HTML =
    """<div class="box" id="chat"><div class="box_title">chat room</div><div class="box_contents">""" +
        """<a href="https://www.ravelry.com/chats/$NAV_CHAT_ID">chat room is empty</a></div></div>"""

/** The chat page of the KAL Hub room: a title, a join notice and one line. */
const val NAV_CHAT_PAGE_HTML =
    """<html><body><div class="chat__title" id="chat_title">KAL Hub Chat</div>""" +
        """<div id="talk_messages">""" +
        """<div class="chat_message" id="chat_message_1"><div class="status_message entry_message">""" +
        """<strong>sam</strong> has joined the chat</div></div>""" +
        """<div class="chat_message" id="chat_message_2"><div class="message">""" +
        """<span class="message_title"><div class="name">sam</div></span>""" +
        """<div class="time"> 4:55 PM</div>""" +
        """<div class="message_body markdown"><p>Hello knitters</p></div></div></div>""" +
        """</div></body></html>"""

// The ISO `sent_at` values below are deliberately unparseable (not the Ravelry wire format);
// the navigation tests do not depend on message times.
/** The message list the navigation tests start with: one thread, id 7. */
const val NAV_MESSAGES_JSON =
    """{"messages":[{"id":7,"subject":"Hello there","sender":{"id":5,"username":"pal"},""" +
        """"recipient":{"id":42,"username":"yarnie"},"sent_at":"2026-01-01T10:00:00Z",""" +
        """"read_message":true,"content_html":"<p>Hi</p>"}]}"""

/** [NAV_MESSAGES_JSON] plus a newer thread, id 8, that only a later fetch can see. */
const val NAV_MESSAGES_WITH_NEW_JSON =
    """{"messages":[{"id":8,"subject":"Brand new","sender":{"id":6,"username":"pen"},""" +
        """"recipient":{"id":42,"username":"yarnie"},"sent_at":"2026-01-02T10:00:00Z",""" +
        """"read_message":false,"content_html":"<p>New</p>"},""" +
        """{"id":7,"subject":"Hello there","sender":{"id":5,"username":"pal"},""" +
        """"recipient":{"id":42,"username":"yarnie"},"sent_at":"2026-01-01T10:00:00Z",""" +
        """"read_message":true,"content_html":"<p>Hi</p>"}]}"""

/**
 * One API client for the FeedScreen navigation tests. The mock routes by HTTP method and
 * path, never by arrival order. Everything is invented data: the user "yarnie" belongs to
 * "KAL Hub" (first, so it is the default group) and to the support group, which makes the
 * drawer offer "Send feedback". Any route not listed answers an empty JSON object.
 *
 * [myPostsGate] holds a request only when its `page_size` equals [DEFAULT_FEED_PAGE_SIZE], the
 * size the My Posts page asks for. The drawer's unread probe asks for a larger page (100) on
 * the same path, so it is never held, whatever the gate does.
 */
fun navTestApiClient(
    myPostsGate: CompletableDeferred<Unit>? = null,
    // While it returns true, every forum request answers 401: an expired session.
    sessionExpired: () -> Boolean = { false },
    // Gets "METHOD /path" of every request, so a test can count the loads a screen made.
    requestLog: MutableList<String>? = null,
    // The body of every message list request. A test swaps it to model a mailbox that gains a message.
    messagesBody: () -> String = { NAV_MESSAGES_JSON },
    // The body of a list request for the archived (Saved) folder. Empty by default.
    savedMessagesBody: String = """{"messages":[]}""",
    // While it returns true, every message list request answers 500.
    messagesFailing: () -> Boolean = { false },
    // Holds every message list request until the test completes it.
    messagesGate: CompletableDeferred<Unit>? = null,
    // Gets the URL of every message list request, so a test can check its parameters.
    messageListLog: MutableList<io.ktor.http.Url>? = null,
    // While it returns true, every group join request answers 500.
    joinFailing: () -> Boolean = { false },
    // The body of the topic posts request. Null answers the plain topic body, with no posts.
    topicPostsBody: String? = null,
    // Holds every request for a group's topic list while it returns a gate, so a test can look
    // at the screen while a feed refresh is in flight. Read per request: set it after the load.
    groupFeedHold: () -> CompletableDeferred<Unit>? = { null },
    // While it returns true, every group topic list request answers 500.
    groupFeedFailing: () -> Boolean = { false },
    // Holds every group page request (the events scrape) while it returns a gate. Read per request.
    groupPageHold: () -> CompletableDeferred<Unit>? = { null },
    // While it returns true, the signed-in user's memberships also list Moss Club.
    mossClubMember: () -> Boolean = { false },
    // While it returns true, the KAL Hub page shows a chat box (the chat id is [NAV_CHAT_ID]).
    groupHasChat: () -> Boolean = { false },
    // The status of the chat page request. Read per request.
    chatPageStatus: () -> HttpStatusCode = { HttpStatusCode.OK },
    // When true, the topic detail carries a read marker past its only post, so the topic has no
    // unread posts. By default it has none, which makes the one post unread.
    topicsRead: Boolean = false,
    // The body of a `discuss/browse` request. Null answers an empty object, which is no topic
    // table: a layout the reader does not know.
    browseBody: ((io.ktor.http.Url) -> String)? = null,
    // While it returns true, every `discuss/browse` request answers 500.
    browseFailing: () -> Boolean = { false },
    // Gets the URL of every `discuss/browse` request.
    browseLog: MutableList<io.ktor.http.Url>? = null,
): RavelryApiClient {
    val engine = MockEngine { request ->
        val path = request.url.encodedPath
        requestLog?.add("${request.method.value} $path")
        if (sessionExpired() && path.contains("/forums/")) {
            return@MockEngine respond(content = "{}", status = HttpStatusCode.Unauthorized)
        }
        // Holds the My Posts feed page until the test opens the gate. The group feed and the
        // drawer's unread probe (same path, a larger page size) are not held.
        if (path.contains("/forums/filtered_topics") &&
            request.url.parameters["page_size"] == DEFAULT_FEED_PAGE_SIZE.toString()
        ) {
            myPostsGate?.await()
        }
        if (path.contains("/messages/list")) messageListLog?.add(request.url)
        if (path.contains("/messages/list")) messagesGate?.await()
        if (path.contains("/forums/") && !path.contains("filtered_topics")) {
            groupFeedHold()?.await()
            if (groupFeedFailing()) return@MockEngine respond(content = "{}", status = HttpStatusCode.InternalServerError)
        }
        if (request.method == HttpMethod.Get && path.startsWith("/groups/") && !path.contains("/groups/search")) {
            groupPageHold()?.await()
        }
        if (messagesFailing() && path.contains("/messages/list")) {
            return@MockEngine respond(content = "{}", status = HttpStatusCode.InternalServerError)
        }
        if (joinFailing() && request.method == HttpMethod.Post && path.endsWith("/join")) {
            return@MockEngine respond(content = "{}", status = HttpStatusCode.InternalServerError)
        }
        val get = request.method == HttpMethod.Get
        if (path == "/discuss/browse") {
            browseLog?.add(request.url)
            if (browseFailing()) return@MockEngine respond(content = "{}", status = HttpStatusCode.InternalServerError)
        }
        if (get && path == "/chats/$NAV_CHAT_ID") {
            val status = chatPageStatus()
            return@MockEngine respond(
                content = if (status == HttpStatusCode.OK) NAV_CHAT_PAGE_HTML else "no",
                status = status,
                headers = headersOf("Content-Type", ContentType.Text.Html.toString()),
            )
        }
        val body = when {
            // Keyed on method and path, never on arrival order.
            request.method == HttpMethod.Post && path.endsWith("/topics/create.json") ->
                """{"topic":{"id":200,"title":"Freshly posted","forum_posts_count":1,""" +
                    """"created_by_user":{"username":"yarnie"}}}"""
            request.method == HttpMethod.Post && path.endsWith("/messages/create.json") ->
                """{"message":{"id":900,"subject":"Hi","recipient":{"username":"sam"}}}"""
            !get -> "{}"
            path.contains("/current_user") -> """{"user":{"id":42,"username":"yarnie"}}"""
            path == "/people/sam.json" -> """{"user":{"id":9,"username":"sam","first_name":"Sam"}}"""
            // The page the CSRF token is read from, so a join can post.
            path.isEmpty() || path == "/" -> """<html><head><meta name="authenticity-token" content="nav-test-token"></head></html>"""
            path == "/people/pat.json" -> """{"user":{"id":19,"username":"pat","first_name":"Pat"}}"""
            // A profile whose only group the signed-in user has not joined (issue #538).
            path == "/people/pat/groups/memberships" ->
                """<html><body><a href="https://www.ravelry.com/groups/moss-club">Moss Club</a></body></html>"""
            path.contains("memberships") ->
                """<html><body><a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a>""" +
                    """<a href="https://www.ravelry.com/groups/${SupportGroup.PERMALINK}">Support</a>""" +
                    (if (mossClubMember()) """<a href="https://www.ravelry.com/groups/moss-club">Moss Club</a>""" else "") +
                    """</body></html>"""
            // The group page the events scrape reads: the "edit" link marks a moderator, which is
            // what shows the events list's "Add event" button.
            path == "/groups/kal-hub" ->
                """<html><body><span class="breadcrumbs__tools"><a href="/groups/kal-hub/edit">Edit</a></span>""" +
                    // One upcoming event, so the drawer shows the group's events badge.
                    """<div id="upcoming_events"><div id="events"><div class="event">""" +
                    """<div class="what"><a href="https://www.ravelry.com/events/spring-meetup">Spring meetup</a></div>""" +
                    """<div class="when">July  8, 2099 @ 5:30 PM</div>""" +
                    """<div class="who"><a href="https://www.ravelry.com/events/spring-meetup/people">2 people</a></div>""" +
                    """</div></div></div>""" +
                    (if (groupHasChat()) NAV_CHAT_BOX_HTML else "") + """</body></html>"""
            path.contains("/groups/search") ->
                if (request.url.parameters["query"] == "moss club") {
                    """{"groups":[{"id":12,"name":"Moss Club","permalink":"moss-club","forum_id":44}]}"""
                } else if (request.url.parameters["query"] == SupportGroup.PERMALINK.replace("-", " ")) {
                    """{"groups":[{"id":11,"name":"Support","permalink":"${SupportGroup.PERMALINK}","forum_id":43}]}"""
                } else {
                    """{"groups":[{"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42}]}"""
                }
            path.contains("/messages/list") && request.url.parameters["folder"] == "archived" ->
                savedMessagesBody
            path.contains("/messages/list") -> messagesBody()
            topicPostsBody != null && path.endsWith("/posts.json") -> topicPostsBody
            path == "/discuss/browse" -> browseBody?.invoke(request.url) ?: "{}"
            path.contains("/forums/") ->
                """{"topics":[{"id":100,"title":"Topic 100"}]}"""
            path.contains("/topics/") ->
                """{"topic":{"id":100,"title":"Topic 100","forum_posts_count":1,""" +
                    (if (topicsRead) """"last_read":1,""" else "") +
                    """"created_by_user":{"username":"yarnie"}}}"""
            else -> "{}"
        }
        respond(
            content = body,
            status = HttpStatusCode.OK,
            headers = headersOf("Content-Type", ContentType.Application.Json.toString()),
        )
    }
    val client = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    return RavelryApiClient(client, MemoryTokens())
}

/**
 * Waits for the frame to show [text]. The wait ends on the condition, never on a sleep.
 *
 * It waits for at least one match. A following `onNodeWithText(text)` needs exactly one, so
 * where the text can show twice (a title and a drawer row) use `onAllNodesWithText(text).onFirst()`
 * for the tap instead.
 */
fun ComposeTestRule.awaitText(text: String) = waitUntil(timeoutMillis = 10_000) {
    onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
}

fun ComposeTestRule.awaitNoText(text: String) = waitUntil(timeoutMillis = 10_000) {
    onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty()
}

fun ComposeTestRule.awaitDescription(description: String) = waitUntil(timeoutMillis = 10_000) {
    onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isNotEmpty()
}

fun ComposeTestRule.awaitNoDescription(description: String) = waitUntil(timeoutMillis = 10_000) {
    onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isEmpty()
}

/** Waits for the group screen: its Join button, or "Joined" where the user is a member or has joined. */
fun ComposeTestRule.awaitGroupScreen() = waitUntil(timeoutMillis = 10_000) {
    onAllNodes(hasTestTag("PreviewJoin") or hasText("Joined")).fetchSemanticsNodes().isNotEmpty()
}

fun ComposeTestRule.awaitNoGroupScreen() = waitUntil(timeoutMillis = 10_000) {
    onAllNodes(hasTestTag("PreviewJoin") or hasText("Joined")).fetchSemanticsNodes().isEmpty()
}

fun ComposeTestRule.awaitTag(tag: String) = waitUntil(timeoutMillis = 10_000) {
    onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
}

/**
 * Waits for [condition] over view model state. It lets the main looper run between checks, so
 * results the mock engine delivers from another thread land before the next look.
 */
fun ComposeTestRule.awaitState(condition: () -> Boolean) = waitUntil(timeoutMillis = 10_000) {
    waitForIdle()
    condition()
}

/**
 * A `discuss/browse` topic table with one row per title in [titles] (ids from 7001), as the
 * page serves it, for a screen test that needs rows to show.
 */
fun browseTable(vararg titles: String): String {
    val rows = titles.withIndex().joinToString("") { (i, title) ->
        val id = 7001 + i
        """<tr class="clickable" id="topic_row_$id">
<td><a href="https://www.ravelry.com/discuss/kal-hub/topics">KAL Hub</a></td>
<td class="preferred"><a href="/discuss/kal-hub/$id/1-25">$title</a></td>
<td><a href="https://www.ravelry.com/people/sam">sam</a></td>
<td class="nowrap">July  6, 2026</td><td class="nowrap">2 days ago</td>
<td class="numeric"><strong>1</strong></td><td class="numeric">2</td>
<td class="status"><img class="icon_status o-icon--forum_status_unread" title="Unread thread"></td></tr>"""
    }
    return """<table id="newest_topics"><thead><tr><th>forum</th></tr></thead><tbody>$rows</tbody></table>"""
}
