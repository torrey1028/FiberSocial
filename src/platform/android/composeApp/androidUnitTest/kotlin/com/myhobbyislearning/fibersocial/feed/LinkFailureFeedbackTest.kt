package com.myhobbyislearning.fibersocial.feed

import android.content.ActivityNotFoundException
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.ui.LocalLinkFailureNotifier
import com.myhobbyislearning.fibersocial.ui.UiStrings
import kotlin.test.assertEquals
import kotlin.test.assertTrue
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
 * The mailto sites open a draft the person must send. When no mail app exists the tap must
 * say so, not look like it worked. These tests drive the real [FeedScreen] with a URI handler
 * that throws, as Android does when no app can handle the link.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp")
class LinkFailureFeedbackTest {
    @Before
    fun debugBuildOn() = DebugFlags.initDebugBuild(true)

    @After
    fun debugBuildOff() = DebugFlags.initDebugBuild(false)

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val opened = mutableListOf<String>()
    private val messages = mutableListOf<String>()
    private val throwingHandler = object : UriHandler {
        override fun openUri(uri: String) {
            opened += uri
            throw ActivityNotFoundException("No app can open $uri")
        }
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun start(model: FakeFeedScreenModel) {
        model.feed.load()
        compose.setContent {
            CompositionLocalProvider(
                LocalUriHandler provides throwingHandler,
                LocalLinkFailureNotifier provides { messages += it },
            ) {
                FeedScreen(viewModel = model, onLogout = {})
            }
        }
        compose.awaitText("Topic 100")
    }

    private fun assertToldNoApp(mailPrefix: String) {
        compose.waitForIdle()
        assertEquals(1, opened.size, "one open attempt")
        assertTrue(opened.single().startsWith(mailPrefix), opened.single())
        assertEquals(listOf(UiStrings.NO_APP_FOR_LINK_MESSAGE), messages)
    }

    private fun topicWithPostBySam(): FakeFeedScreenModel = FakeFeedScreenModel(
        navTestApiClient(
            topicPostsBody = """{"posts":[{"id":1,"body_html":"<p>hello</p>","user":{"username":"sam"}}]}""",
        ),
        scope,
    )

    private fun openFirstPostMenu(item: String) {
        compose.onNodeWithText("Topic 100").performClick()
        compose.awaitText("hello")
        compose.onNodeWithContentDescription("More post options").performClick()
        compose.onNodeWithText(item).performClick()
    }

    @Test
    fun `block and notify the developer says so when no mail app exists`() {
        start(topicWithPostBySam())
        openFirstPostMenu("Block user")
        compose.onNodeWithText("Also notify the developer").performClick()
        compose.onNodeWithTag("ConfirmBlockUser").performClick()
        assertToldNoApp("mailto:")
    }

    @Test
    fun `report to the developer says so when no mail app exists`() {
        start(topicWithPostBySam())
        openFirstPostMenu("Report post")
        compose.awaitText("Report to app developer instead")
        compose.onNodeWithText("Report to app developer instead").performClick()
        assertToldNoApp("mailto:")
    }

    @Test
    fun `block and notify the developer from a profile says so when no mail app exists`() {
        val model = FakeFeedScreenModel(navTestApiClient(), scope)
        start(model)
        compose.runOnIdle { model.userProfile.open(Username("sam")) }
        // Not awaitText("@sam"): the title shows while the profile still loads, and the mock
        // engine answers off the main thread, so idling does not wait for it. The action
        // shows only on the loaded profile.
        compose.awaitTag("BlockUserAction")
        compose.onNodeWithTag("BlockUserAction").performClick()
        compose.onNodeWithText("Also notify the developer").performClick()
        compose.onNodeWithTag("ConfirmBlockUser").performClick()
        assertToldNoApp("mailto:")
    }

    @Test
    fun `the child safety report says so when no mail app exists`() {
        start(FakeFeedScreenModel(navTestApiClient(), scope))
        compose.onNodeWithContentDescription("Select group").performClick()
        compose.awaitText("Settings")
        compose.onNodeWithText("Settings").performClick()
        compose.awaitText("About FiberSocial")
        compose.onNodeWithText("About FiberSocial").performClick()
        compose.awaitText("Report a child safety concern")
        compose.onNodeWithText("Report a child safety concern").performScrollTo().performClick()
        assertToldNoApp("mailto:")
    }

    @Test
    fun `a link that opens tells no one`() {
        val model = FakeFeedScreenModel(navTestApiClient(), scope)
        model.feed.load()
        compose.setContent {
            CompositionLocalProvider(
                LocalUriHandler provides object : UriHandler {
                    override fun openUri(uri: String) {
                        opened += uri
                    }
                },
                LocalLinkFailureNotifier provides { messages += it },
            ) {
                FeedScreen(viewModel = model, onLogout = {})
            }
        }
        compose.awaitText("Topic 100")
        compose.onNodeWithContentDescription("Select group").performClick()
        compose.awaitText("Settings")
        compose.onNodeWithText("Settings").performClick()
        compose.awaitText("About FiberSocial")
        compose.onNodeWithText("About FiberSocial").performClick()
        compose.awaitText("Report a child safety concern")
        compose.onNodeWithText("Report a child safety concern").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, opened.size)
        assertEquals(emptyList(), messages)
    }
}
