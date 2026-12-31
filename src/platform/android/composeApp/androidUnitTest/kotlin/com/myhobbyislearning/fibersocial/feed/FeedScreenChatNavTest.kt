package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.events.EventsState
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The entry to a group's chat on the group screen: shown only when the group page showed a
 * chat box, opens the room's history, and Back returns to the group screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp")
class FeedScreenChatNavTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // The page's "4:55 PM" is a Ravelry-zone clock time; the screen shows it in the device zone.
    // Pacific is always 3 hours behind that zone, summer and winter alike.
    private val savedZone = java.util.TimeZone.getDefault()

    @Before
    fun setZone() {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Los_Angeles"))
    }

    @After
    fun tearDown() {
        java.util.TimeZone.setDefault(savedZone)
        scope.cancel()
    }

    private fun start(hasChat: Boolean, chatStatus: () -> HttpStatusCode = { HttpStatusCode.OK }) {
        val model = FakeFeedScreenModel(
            navTestApiClient(groupHasChat = { hasChat }, chatPageStatus = chatStatus),
            scope,
        )
        model.feed.load()
        compose.setContent {
            FeedScreen(viewModel = model, onLogout = {}, deepLink = null, onDeepLinkConsumed = {})
        }
        compose.awaitText("Topic 100")
        // The group page is scraped once for the events; the chat entry reads that same result.
        compose.awaitState { model.events.state.value is EventsState.Loaded }
    }

    @Test
    fun `a group whose page shows a chat box has the chat entry`() {
        start(hasChat = true)
        compose.awaitDescription("Group chat")
    }

    @Test
    fun `a group whose page shows no chat box has no chat entry`() {
        start(hasChat = false)
        compose.awaitDescription("Group events")
        compose.onNodeWithContentDescription("Group chat").assertDoesNotExist()
    }

    @Test
    fun `the entry opens the room and Back returns to the group screen`() {
        start(hasChat = true)
        compose.awaitDescription("Group chat")
        compose.onNodeWithContentDescription("Group chat").performClick()
        compose.awaitText("KAL Hub Chat")
        compose.awaitText("Hello knitters")
        compose.awaitText("1:55 PM")
        compose.awaitText("sam has joined the chat")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.awaitDescription("Select group")
        compose.awaitText("Topic 100")
    }

    @Test
    fun `an unavailable room shows the error and Retry loads it`() {
        var status = HttpStatusCode.NotFound
        start(hasChat = true, chatStatus = { status })
        compose.awaitDescription("Group chat")
        compose.onNodeWithContentDescription("Group chat").performClick()
        compose.awaitText("Chat isn't available right now")
        status = HttpStatusCode.OK
        compose.onNodeWithText("Retry").performClick()
        compose.awaitText("Hello knitters")
    }
}
