package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.projects.ProjectLink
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
import kotlin.test.assertEquals

/**
 * A reply typed in a topic survives a profile or project page shown over the topic. `FeedScreen`
 * returns early for those pages, so the topic leaves composition and its `rememberSaveable`
 * draft is forgotten; the draft lives in [TopicDetailViewModel] and seeds the screen again.
 * Back to the feed (and so Discard) clears it, and so does a delivered reply.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp")
class TopicReplyDraftOverlayTest {
    @Before
    fun debugBuildOn() = DebugFlags.initDebugBuild(true)

    @After
    fun debugBuildOff() = DebugFlags.initDebugBuild(false)

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var deepLink by mutableStateOf<DeepLink?>(null)
    private val model = FakeFeedScreenModel(navTestApiClient(), scope)

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun openTopicAndType(text: String) {
        model.feed.load()
        compose.setContent {
            FeedScreen(
                viewModel = model,
                onLogout = {},
                deepLink = deepLink,
                onDeepLinkConsumed = { deepLink = null },
            )
        }
        compose.awaitText("Topic 100")
        compose.onNodeWithText("Topic 100").performClick()
        compose.awaitDescription("Back")
        compose.onNode(hasSetTextAction()).performTextInput(text)
    }

    private fun assertReplyIs(text: String) {
        compose.awaitDescription("Send reply")
        compose.onNode(hasSetTextAction()).assertTextContains(text)
    }

    @Test
    fun `a typed reply survives a profile page opened over the topic`() {
        openTopicAndType("half a reply")

        compose.runOnIdle { model.userProfile.open(Username("sam")) }
        compose.awaitText("@sam")
        compose.runOnIdle { model.userProfile.dismiss() }

        assertReplyIs("half a reply")
    }

    @Test
    fun `a typed reply survives a project page opened over the topic`() {
        openTopicAndType("half a reply")

        compose.runOnIdle { model.projectPage.open(ProjectLink(Username("sam"), "socks")) }
        compose.awaitText("Project")
        compose.runOnIdle { model.projectPage.dismiss() }

        assertReplyIs("half a reply")
    }

    @Test
    fun `discard leaves the topic and the next visit starts with an empty reply`() {
        openTopicAndType("half a reply")
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag(REPLY_DISCARD_TAG).assertIsDisplayed()
        compose.onNodeWithText("Discard").performClick()
        compose.awaitDescription("Select group")

        compose.onNodeWithText("Topic 100").performClick()
        compose.awaitDescription("Send reply")

        assertEquals("", model.topicDetail.replyDraftFor(TopicId(100L)))
        compose.onNodeWithText("Write a reply…").assertIsDisplayed()
    }

    private val topic = FeedItem(
        id = TopicId(1L), groupId = GroupId(2L), groupName = "G", lastPostAt = null,
        author = RavelryUser(username = Username("tester")), title = "A topic",
        bodySummary = "", postCount = 0,
    )

    @Test
    fun `the screen starts from the stored draft and reports every change`() {
        val reported = mutableListOf<String>()
        compose.setContent {
            TopicDetailScreen(
                topic = topic,
                postsState = TopicDetailState.Loaded(emptyList()),
                onBack = {},
                onVote = { _, _ -> },
                initialReplyDraft = "kept from before",
                onReplyDraftChanged = { reported += it },
            )
        }
        compose.onNode(hasSetTextAction()).assertTextContains("kept from before")

        compose.onNode(hasSetTextAction()).performTextInput("more ")

        assertEquals(listOf("more kept from before"), reported)
    }

    @Test
    fun `a delivered reply reports an empty draft`() {
        val reported = mutableListOf<String>()
        var replyState by mutableStateOf<ReplyState>(ReplyState.Idle)
        compose.setContent {
            TopicDetailScreen(
                topic = topic,
                postsState = TopicDetailState.Loaded(emptyList()),
                replyState = replyState,
                onBack = {},
                onVote = { _, _ -> },
                initialReplyDraft = "going out",
                onReplyDraftChanged = { reported += it },
            )
        }

        replyState = ReplyState.Sent()
        compose.waitForIdle()

        assertEquals(listOf(""), reported)
    }

    @Test
    fun `a deep link out of a topic drops its typed reply`() {
        openTopicAndType("half a reply")

        compose.runOnIdle { deepLink = DeepLink.Event(permalink = "spring-meetup", groupId = null) }
        compose.awaitText("Event")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.awaitDescription("Select group")
        compose.onNodeWithText("Topic 100").performClick()
        compose.awaitDescription("Send reply")

        assertEquals("", model.topicDetail.replyDraftFor(TopicId(100L)))
        compose.onNodeWithText("Write a reply…").assertIsDisplayed()
    }

    @Test
    fun `switching to another topic starts it with an empty reply`() {
        var shown by mutableStateOf(topic)
        compose.setContent {
            TopicDetailScreen(
                topic = shown,
                postsState = TopicDetailState.Loaded(emptyList()),
                onBack = {},
                onVote = { _, _ -> },
            )
        }
        compose.onNode(hasSetTextAction()).performTextInput("half a reply")

        shown = topic.copy(id = TopicId(2L), title = "Another topic")
        compose.waitForIdle()

        compose.onNodeWithText("Write a reply…").assertIsDisplayed()
    }

    @Test
    fun `a reply restored after process death is reported to the host once`() {
        val reported = mutableListOf<String>()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            TopicDetailScreen(
                topic = topic,
                postsState = TopicDetailState.Loaded(emptyList()),
                onBack = {},
                onVote = { _, _ -> },
                initialReplyDraft = "",
                onReplyDraftChanged = { reported += it },
            )
        }
        compose.onNode(hasSetTextAction()).performTextInput("typed")
        reported.clear()

        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).assertTextContains("typed")
        assertEquals(listOf("typed"), reported)
    }
}
