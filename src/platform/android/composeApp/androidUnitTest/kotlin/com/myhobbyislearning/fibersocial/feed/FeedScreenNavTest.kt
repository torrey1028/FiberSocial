package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Drives the real [FeedScreen] over the real view models, with only the HTTP layer faked, to
 * pin the navigation behaviour the route split (WP9 step 2) must not change: opening a topic
 * and backing out, a deep link winning over an open destination, and a rotation-like
 * recreation keeping an open destination.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp")
class FeedScreenNavTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun apiClient(): RavelryApiClient {
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val body = when {
                path.contains("/current_user") -> """{"user":{"id":42,"username":"yarnie"}}"""
                path.contains("memberships") ->
                    """<html><body><a href="https://www.ravelry.com/groups/kal-hub">KAL Hub</a></body></html>"""
                path.contains("/groups/search") ->
                    """{"groups":[{"id":10,"name":"KAL Hub","permalink":"kal-hub","forum_id":42}]}"""
                path.contains("/forums/") ->
                    """{"topics":[{"id":100,"title":"Topic 100"}]}"""
                path.contains("/topics/") ->
                    """{"topic":{"id":100,"title":"Topic 100","forum_posts_count":1,"created_by_user":{"username":"yarnie"}}}"""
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

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithTextCount(text) > 0
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextCount(text: String): Int =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size

    private fun waitForDescription(description: String) {
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(description))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitUntilGone(description: String) {
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(description))
                .fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun `opening a topic then Back returns to the feed`() {
        val model = FakeFeedScreenModel(apiClient(), scope)
        model.feed.load()
        compose.setContent { FeedScreen(viewModel = model, onLogout = {}) }

        waitForText("Topic 100")
        compose.onNodeWithText("Topic 100").performClick()
        // The topic page has its own back arrow; the feed's drawer button is gone.
        waitForDescription("Back")
        compose.onAllNodesWithContentDescription("Select group").assertCountEquals(0)

        compose.onNodeWithContentDescription("Back").performClick()
        waitForDescription("Select group")
        compose.onNodeWithText("Topic 100").assertIsDisplayed()
    }

    @Test
    fun `a deep link over an open topic shows the deep link target`() {
        val model = FakeFeedScreenModel(apiClient(), scope)
        model.feed.load()
        var deepLink by mutableStateOf<DeepLink?>(null)
        compose.setContent {
            FeedScreen(viewModel = model, onLogout = {}, deepLink = deepLink, onDeepLinkConsumed = { deepLink = null })
        }

        waitForText("Topic 100")
        compose.onNodeWithText("Topic 100").performClick()
        waitForDescription("Back")

        // A reminder-style event link carries no group, so back would go straight to the feed.
        deepLink = DeepLink.Event(permalink = "spring-meetup", groupId = null)
        waitForText("Event")
        compose.onNodeWithText("Event").assertIsDisplayed()
        // The open topic was cleared, so the feed is what is under the event.
        compose.onNodeWithContentDescription("Back").performClick()
        waitForDescription("Select group")
    }

    @Test
    fun `a rotation like recreation keeps the open destination`() {
        val model = FakeFeedScreenModel(apiClient(), scope)
        model.feed.load()
        val restoration = StateRestorationTester(compose)
        restoration.setContent { FeedScreen(viewModel = model, onLogout = {}) }

        waitForDescription("New topic")
        compose.onNodeWithContentDescription("New topic").performClick()
        waitForText("New topic")
        waitForDescription("Back")

        restoration.emulateSavedInstanceStateRestore()

        // Still on the composer after recreation, not back on the feed.
        waitForDescription("Back")
        compose.onNodeWithText("New topic").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Select group").assertCountEquals(0)
    }
}

