package com.myhobbyislearning.fibersocial.chat

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.myhobbyislearning.fibersocial.feed.FakeFeedScreenModel
import com.myhobbyislearning.fibersocial.feed.awaitState
import com.myhobbyislearning.fibersocial.feed.MemoryTokens
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.routes.ChatRoute
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.moderation.ModerationViewModel
import com.myhobbyislearning.fibersocial.profile.LocalProfileOpener
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The real [ChatRoute] over the real view model and a MockEngine client, with a block store.
 * A block or unblock reaches the screen through the store's flow only: the room is not read
 * again, because a page read can post a join line to the whole room.
 */
@RunWith(RobolectricTestRunner::class)
class ChatRouteBlockedTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private class MemoryBlocked : BlockedUsersStore {
        private val state = MutableStateFlow<Set<Username>>(emptySet())
        override val blockedUsernames: StateFlow<Set<Username>> = state
        override suspend fun load() = Unit
        override suspend fun block(username: Username) { state.value = state.value + username }
        override suspend fun unblock(username: Username) { state.value = state.value - username }
    }

    private val page = """
        <html><body>
        <div class="chat__title" id="chat_title">Knit Chat</div>
        <div id="talk_messages">
        <div class="chat_message" id="chat_message_1"><div class="message">
        <span class="message_title"><div class="name">sam</div></span><div class="time"> 4:55 PM</div>
        <div class="message_body markdown"><p>Hello from sam</p></div></div></div>
        <div class="chat_message" id="chat_message_2"><div class="message">
        <span class="message_title"><div class="name">bo</div></span><div class="time"> 4:56 PM</div>
        <div class="message_body markdown"><p>Hello from bo</p></div></div></div>
        </div>
        <div id="chat_users"><ul>
        <li><a href="https://www.ravelry.com/people/sam">sam</a></li>
        <li><a href="https://www.ravelry.com/people/bo">bo</a></li>
        </ul></div>
        <script>R.chat.initialize(25058, 'x');</script>
        </body></html>
    """.trimIndent()

    @Test
    fun `a live block and unblock change the room and no page is read again`() {
        val requests = mutableListOf<String>()
        val engine = MockEngine { request ->
            requests += request.url.encodedPath
            respond(page, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()))
        }
        val api = RavelryApiClient(HttpClient(engine), MemoryTokens())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val store = MemoryBlocked()
        try {
            val model = FakeFeedScreenModel(api, scope)
            model.chat.load(25058)
            val group = Group(GroupId(1), "Knit", "knit", ForumId(1))
            compose.setContent {
                MaterialTheme {
                    CompositionLocalProvider(LocalProfileOpener provides {}) {
                        ChatRoute(model, group, 25058, onBack = {}, blockedUsersStore = store)
                    }
                }
            }
            compose.awaitState { model.chat.state.value is ChatState.Loaded }
            compose.waitForIdle()
            compose.onNodeWithText("Hello from bo").assertIsDisplayed()
            compose.onNodeWithTag("ChatHereNow").assertTextContains("2 here now")
            val reads = requests.size

            runBlocking { store.block(Username("bo")) }
            compose.waitForIdle()
            compose.onAllNodesWithText("Hello from bo").assertCountEquals(0)
            compose.onNodeWithText("Hello from sam").assertIsDisplayed()
            compose.onNodeWithTag("ChatHereNow").assertTextContains("1 here now")
            assertEquals(reads, requests.size)

            runBlocking { store.unblock(Username("bo")) }
            compose.waitForIdle()
            compose.onNodeWithText("Hello from bo").assertIsDisplayed()
            compose.onNodeWithTag("ChatHereNow").assertTextContains("2 here now")
            assertEquals(reads, requests.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `blocking from the line menu hides the line with no page read and no chip`() {
        val requests = mutableListOf<String>()
        val engine = MockEngine { request ->
            requests += request.url.encodedPath
            respond(page, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()))
        }
        val api = RavelryApiClient(HttpClient(engine), MemoryTokens())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val store = MemoryBlocked()
        try {
            val model = FakeFeedScreenModel(api, scope)
            model.chat.load(25058)
            val group = Group(GroupId(1), "Knit", "knit", ForumId(1))
            compose.setContent {
                MaterialTheme {
                    CompositionLocalProvider(LocalProfileOpener provides {}) {
                        ChatRoute(
                            model,
                            group,
                            25058,
                            onBack = {},
                            blockedUsersStore = store,
                            currentUsername = Username("sam"),
                            moderation = ModerationViewModel(scope, store),
                        )
                    }
                }
            }
            compose.awaitState { model.chat.state.value is ChatState.Loaded }
            compose.waitForIdle()
            // The user's own line (sam) has no menu; the other member's line (bo) has.
            compose.onNodeWithTag("ChatLine-1").performTouchInput { longClick() }
            compose.waitForIdle()
            compose.onAllNodesWithTag("ChatLineBlock").assertCountEquals(0)
            val reads = requests.size

            compose.onNodeWithTag("ChatLine-2").performTouchInput { longClick() }
            compose.waitForIdle()
            compose.onNodeWithTag("ChatLineBlock").performClick()
            compose.onNodeWithTag("ConfirmBlockUser").performClick()
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("Hello from bo").fetchSemanticsNodes().isEmpty()
            }

            compose.onNodeWithText("Hello from sam").assertIsDisplayed()
            compose.onAllNodesWithTag("ChatNewMessages").assertCountEquals(0)
            assertEquals(setOf(Username("bo")), store.blockedUsernames.value)
            assertEquals(reads, requests.size)
        } finally {
            scope.cancel()
        }
    }
}
