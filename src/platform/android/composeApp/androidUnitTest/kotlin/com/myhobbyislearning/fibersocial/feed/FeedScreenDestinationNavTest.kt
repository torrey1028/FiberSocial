package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.events.EventDetailState
import com.myhobbyislearning.fibersocial.events.EventsState
import com.myhobbyislearning.fibersocial.featureflags.FeatureFlags
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.messages.MessagesState
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.profile.UserProfileState
import com.myhobbyislearning.fibersocial.projects.ProjectLink
import com.myhobbyislearning.fibersocial.projects.ProjectPageState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * One navigation characterisation per [FeedScreen] destination (WP9 step 3, issue #599), over
 * the real view models with only the HTTP layer faked. For each destination it pins:
 *
 * - **Back** returns to the screen that is underneath it;
 * - a **deep link** opened over it lands on the deep-link target with every overlay cleared
 *   (`clearNavigationForDeepLink` / `closeOverlaysForDeepLink`);
 * - a **recreation** (the rotation-like save and restore) keeps or drops it exactly as today.
 *
 * These tests describe what the app does now, so the sealed Screen stack (step 4) can be
 * checked against them. Where today's behaviour is a bug, the test names it in a comment that
 * points to the follow-up issue (#633).
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp")
class FeedScreenDestinationNavTest {
    // The feature flags follow DebugFlags, which each app seeds at startup; a unit test is a debug build.
    @Before
    fun debugBuildOn() = DebugFlags.initDebugBuild(true)

    @After
    fun debugBuildOff() = DebugFlags.initDebugBuild(false)

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var model: FakeFeedScreenModel
    private lateinit var restoration: StateRestorationTester
    private var deepLink by mutableStateOf<DeepLink?>(null)

    private val kalHub = Group(id = GroupId(10), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42))

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun start(
        debugPanelEnabled: Boolean = false,
        myPostsGate: CompletableDeferred<Unit>? = null,
        messagesBody: () -> String = { NAV_MESSAGES_JSON },
        messagesFailing: () -> Boolean = { false },
        messagesGate: CompletableDeferred<Unit>? = null,
        messagesEnabled: Boolean = FeatureFlags.messagesEnabled,
        requestLog: MutableList<String>? = null,
        joinFailing: () -> Boolean = { false },
        groupPageHold: () -> CompletableDeferred<Unit>? = { null },
        mossClubMember: () -> Boolean = { false },
        // Holds the first group feed page, so the feed stays Loading. Pair it with awaitFeed = false.
        groupFeedHold: () -> CompletableDeferred<Unit>? = { null },
        awaitFeed: Boolean = true,
    ) {
        model = FakeFeedScreenModel(
            navTestApiClient(myPostsGate, requestLog = requestLog, messagesBody = messagesBody,
                messagesFailing = messagesFailing, messagesGate = messagesGate, joinFailing = joinFailing,
                groupPageHold = groupPageHold, mossClubMember = mossClubMember, groupFeedHold = groupFeedHold),
            scope,
            messagesEnabled,
        )
        model.feed.load()
        restoration = StateRestorationTester(compose)
        restoration.setContent {
            FeedScreen(
                viewModel = model,
                onLogout = {},
                deepLink = deepLink,
                onDeepLinkConsumed = { deepLink = null },
                debugPanelEnabled = debugPanelEnabled,
                messagesEnabled = messagesEnabled,
            )
        }
        if (awaitFeed) compose.awaitText("Topic 100")
    }

    // ---- What is on screen -------------------------------------------------------------

    private fun assertOnFeed() {
        compose.awaitDescription("Select group")
        compose.onAllNodesWithContentDescription("Back").assertCountEquals(0)
    }

    /** A pushed screen: it has its own Back arrow and the feed's drawer button is gone. */
    private fun assertPushed() {
        compose.awaitDescription("Back")
        compose.awaitNoDescription("Select group")
    }

    private fun assertOnSettings() {
        assertPushed()
        compose.awaitText("Settings")
    }

    /** A screen opened from Settings: Settings is underneath it and not drawn. */
    private fun assertOverSettings() {
        assertPushed()
        compose.awaitNoText("Settings")
    }

    private fun assertOnMessagesList() {
        compose.awaitDescription("New message")
        compose.awaitDescription("Select group")
    }

    private fun assertOnEventsList() {
        assertPushed()
        compose.awaitText("KAL Hub events")
    }

    private fun assertOnMyPostsFeed() {
        compose.awaitDescription("Select group")
        compose.awaitState { (model.feed.state.value as? FeedState.Loaded)?.myPosts == true }
        compose.onAllNodesWithContentDescription("Back").assertCountEquals(0)
        // The Messages list has the same app bar, so check that the feed body is the one shown.
        compose.awaitNoDescription("New message")
        compose.awaitText("Topic 100")
    }

    /** Every overlay the deep link must close is closed in the view models too. */
    private fun assertOverlaysCleared() {
        compose.runOnIdle {
            assertTrue(model.groupPreview.state.value is GroupPreviewState.Hidden)
            assertTrue(model.userProfile.state.value is UserProfileState.Hidden)
            assertTrue(model.projectPage.state.value is ProjectPageState.Hidden)
            assertNull(model.messages.openThread.value)
        }
    }

    // ---- How to get there --------------------------------------------------------------

    private fun back() {
        compose.onNodeWithContentDescription("Back").performClick()
    }

    private fun systemBack() {
        compose.runOnIdle {
            compose.activity.onBackPressedDispatcher.onBackPressed()
        }
    }

    private fun openDrawer() {
        compose.onNodeWithContentDescription("Select group").performClick()
        compose.waitForIdle()
    }

    private fun openFromDrawer(label: String) {
        openDrawer()
        compose.awaitText(label)
        compose.onAllNodesWithText(label).onFirst().performClick()
    }

    private fun openTopic() {
        // After Back the feed list is briefly in the tree but not yet in the merged tree the
        // click uses, so wait for the row to be clickable instead of assuming it is.
        compose.awaitText("Topic 100")
        compose.onNodeWithText("Topic 100").performClick()
        assertPushed()
    }

    private fun openSettings() {
        openFromDrawer("Settings")
        assertOnSettings()
    }

    private fun openMessages() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        openFromDrawer("Messages")
        assertOnMessagesList()
    }

    private fun openEventsList() {
        compose.onNodeWithContentDescription("Group events").performClick()
        assertOnEventsList()
    }

    private fun openProfile() {
        compose.runOnIdle { model.userProfile.open(Username("sam")) }
        assertPushed()
        compose.awaitText("@sam")
    }

    private fun openProject() {
        compose.runOnIdle { model.projectPage.open(ProjectLink(Username("sam"), "socks")) }
        assertPushed()
        compose.awaitText("Project")
    }

    private fun openGroupPreview() {
        compose.runOnIdle { model.groupPreview.open(kalHub) }
        assertPushed()
    }

    private fun openThread() {
        openMessages()
        compose.awaitText("Hello there")
        compose.onNodeWithText("Hello there").performClick()
        assertPushed()
        compose.awaitTag("ReplyFab")
    }

    /** The event detail's title is on screen and its load has settled, so the screen is not the loading box. */
    private fun awaitEventDetail() {
        compose.awaitText("Event")
        compose.awaitState { model.eventDetail.state.value !is EventDetailState.Loading }
    }

    private fun linkTo(link: DeepLink) {
        deepLink = link
    }

    // ---- A destination: how to open it, how to see it, what Back reaches ---------------

    private inner class Dest(
        val open: () -> Unit,
        val parent: () -> Unit = ::assertOnFeed,
    )

    private val topic = Dest(open = ::openTopic)
    private val groupPreview = Dest(open = ::openGroupPreview)
    private val profile = Dest(open = ::openProfile)
    private val project = Dest(open = ::openProject)
    private val settings = Dest(open = ::openSettings)
    private val about = Dest(
        open = {
            openSettings()
            compose.awaitText("About FiberSocial")
            compose.onNodeWithText("About FiberSocial").performClick()
            compose.awaitText("Privacy Policy")
            assertOverSettings()
        },
        parent = ::assertOnSettings,
    )
    private val blockedUsers = Dest(
        open = {
            openSettings()
            compose.awaitText("Blocked users")
            compose.onNodeWithText("Blocked users").performClick()
            assertOverSettings()
        },
        parent = ::assertOnSettings,
    )
    private val feedback = Dest(
        open = {
            openFromDrawer("Send feedback")
            assertPushed()
            compose.awaitText("Send feedback")
        },
    )
    private val groupSearch = Dest(
        open = {
            openFromDrawer("Find groups")
            assertPushed()
            compose.awaitText("Find groups")
        },
    )
    private val newTopic = Dest(
        open = {
            compose.onNodeWithContentDescription("New topic").performClick()
            assertPushed()
            compose.awaitText("New topic")
        },
    )
    private val eventsList = Dest(open = ::openEventsList)
    private val newEvent = Dest(
        open = {
            openEventsList()
            // The add button shows once the group's events have loaded.
            compose.awaitDescription("Add event")
            compose.onNodeWithContentDescription("Add event").performClick()
            assertPushed()
            compose.awaitText("New event")
        },
        parent = ::assertOnEventsList,
    )
    // A deep link with a group puts that group's events list underneath the event.
    private val eventDetail = Dest(
        open = {
            linkTo(DeepLink.Event(permalink = "spring-meetup", groupId = GroupId(10)))
            assertPushed()
            awaitEventDetail()
        },
        parent = ::assertOnEventsList,
    )
    private val messagesList = Dest(open = ::openMessages)
    private val newMessage = Dest(
        open = {
            openMessages()
            compose.onNodeWithContentDescription("New message").performClick()
            assertPushed()
            compose.awaitText("New message")
        },
        parent = ::assertOnMessagesList,
    )
    private val messageThread = Dest(open = ::openThread, parent = ::assertOnMessagesList)
    private val replyComposer = Dest(
        open = {
            openThread()
            compose.onNodeWithTag("ReplyFab").performClick()
            compose.awaitText("Send")
        },
        parent = {
            compose.awaitNoText("Send")
            assertPushed()
            compose.runOnIdle { assertNotNull(model.messages.openThread.value) }
        },
    )

    private fun backReturns(dest: Dest) {
        start()
        dest.open()
        back()
        dest.parent()
    }

    private fun systemBackReturns(dest: Dest) {
        start()
        dest.open()
        systemBack()
        dest.parent()
    }

    private fun deepLinkClears(dest: Dest) {
        start()
        dest.open()
        linkTo(DeepLink.MyPosts)
        assertOnMyPostsFeed()
        assertOverlaysCleared()
    }

    // ---- Back returns to the right place -----------------------------------------------

    @Test fun `topic Back returns to the feed`() = backReturns(topic)
    @Test fun `group preview Back returns to the feed`() = backReturns(groupPreview)
    @Test fun `profile Back returns to the feed`() = backReturns(profile)
    @Test fun `project page Back returns to the feed`() = backReturns(project)
    @Test fun `settings Back returns to the feed`() = backReturns(settings)
    @Test fun `About Back returns to Settings`() = backReturns(about)
    @Test fun `blocked users Back returns to Settings`() = backReturns(blockedUsers)
    @Test fun `feedback Back returns to the feed`() = backReturns(feedback)
    @Test fun `group search Back returns to the feed`() = backReturns(groupSearch)
    @Test fun `new topic Back returns to the feed`() = backReturns(newTopic)
    @Test fun `events list Back returns to the feed`() = backReturns(eventsList)
    @Test fun `new event Back returns to the events list`() = backReturns(newEvent)
    @Test fun `event detail from a deep link Back returns to the events list`() = backReturns(eventDetail)
    @Test fun `new message Back returns to the messages list`() = backReturns(newMessage)
    @Test fun `message thread Back returns to the messages list`() = backReturns(messageThread)
    @Test fun `reply composer Back returns to the thread`() = backReturns(replyComposer)

    // ---- System Back returns to the same place as the on-screen Back -------------------

    @Test fun `group preview system Back returns to the feed`() = systemBackReturns(groupPreview)
    @Test fun `project page system Back returns to the feed`() = systemBackReturns(project)
    @Test fun `blocked users system Back returns to Settings`() = systemBackReturns(blockedUsers)
    @Test fun `feedback system Back returns to the feed`() = systemBackReturns(feedback)
    @Test fun `group search system Back returns to the feed`() = systemBackReturns(groupSearch)
    @Test fun `events list system Back returns to the feed`() = systemBackReturns(eventsList)
    @Test fun `new event system Back returns to the events list`() = systemBackReturns(newEvent)
    @Test fun `event detail system Back returns to the events list`() = systemBackReturns(eventDetail)
    @Test fun `new message system Back returns to the messages list`() = systemBackReturns(newMessage)
    @Test fun `message thread system Back returns to the messages list`() = systemBackReturns(messageThread)
    @Test fun `reply composer system Back returns to the thread`() = systemBackReturns(replyComposer)

    @Test
    fun `event detail Back twice from a deep link reaches the feed`() {
        start()
        eventDetail.open()
        back()
        assertOnEventsList()
        back()
        assertOnFeed()
    }

    @Test
    fun `system Back closes a topic`() {
        start()
        openTopic()
        systemBack()
        assertOnFeed()
        compose.awaitText("Topic 100")
    }

    @Test
    fun `system Back closes Settings`() {
        start()
        openSettings()
        systemBack()
        assertOnFeed()
    }

    @Test
    fun `system Back closes the new topic composer`() {
        start()
        newTopic.open()
        systemBack()
        assertOnFeed()
    }

    @Test
    fun `system Back from About returns to Settings`() {
        start()
        about.open()
        systemBack()
        assertOnSettings()
    }

    @Test
    fun `system Back from a profile returns to the feed`() {
        start()
        profile.open()
        systemBack()
        assertOnFeed()
        compose.runOnIdle { assertTrue(model.userProfile.state.value is UserProfileState.Hidden) }
    }

    @Test
    fun `system Back from Messages returns to the default group`() {
        start()
        openMessages()
        systemBack()
        assertOnFeed()
        compose.awaitText("Topic 100")
    }

    // ---- Layering: a screen opened over another returns to it --------------------------

    @Test
    fun `a profile opened over a topic returns to the topic`() {
        start()
        openTopic()
        compose.runOnIdle { model.userProfile.open(Username("sam")) }
        compose.awaitText("@sam")
        back()
        assertPushed()
        compose.awaitNoText("@sam")
        compose.runOnIdle { assertTrue(model.userProfile.state.value is UserProfileState.Hidden) }
        // The topic is still the open one: Back once more reaches the feed.
        back()
        assertOnFeed()
    }

    @Test
    fun `a project page opened over a topic returns to the topic`() {
        start()
        openTopic()
        compose.runOnIdle { model.projectPage.open(ProjectLink(Username("sam"), "socks")) }
        compose.awaitText("Project")
        back()
        compose.awaitNoText("Project")
        assertPushed()
        back()
        assertOnFeed()
    }

    @Test
    fun `a project page opened over a profile returns to the profile`() {
        start()
        profile.open()
        compose.runOnIdle { model.projectPage.open(ProjectLink(Username("sam"), "socks")) }
        compose.awaitText("Project")
        back()
        compose.awaitText("@sam")
        back()
        assertOnFeed()
    }

    @Test
    fun `a group preview opened from group search returns to group search`() {
        start()
        groupSearch.open()
        compose.awaitText("KAL Hub")
        compose.onAllNodesWithText("KAL Hub").onFirst().performClick()
        compose.awaitState { model.groupPreview.state.value !is GroupPreviewState.Hidden }
        back()
        compose.awaitState { model.groupPreview.state.value is GroupPreviewState.Hidden }
        compose.awaitText("Find groups")
        back()
        assertOnFeed()
    }

    @Test
    fun `a topic opened from a group preview returns to the group preview`() {
        start()
        openGroupPreview()
        compose.awaitText("Topic 100")
        compose.onNodeWithText("Topic 100").performClick()
        compose.awaitDescription("Back")
        compose.awaitState { model.topicDetail.state.value !is TopicDetailState.Loading }
        back()
        // The preview is still open underneath.
        compose.awaitText("Topic 100")
        compose.runOnIdle { assertTrue(model.groupPreview.state.value !is GroupPreviewState.Hidden) }
        back()
        assertOnFeed()
    }

    @Test
    fun `a reply composer opened from a thread returns to the thread`() {
        start()
        openThread()
        compose.onNodeWithTag("ReplyFab").performClick()
        compose.awaitText("Send")
        back()
        compose.awaitNoText("Send")
        assertPushed()
        compose.runOnIdle { assertNotNull(model.messages.openThread.value) }
        back()
        assertOnMessagesList()
    }

    // ---- A deep link opened over each destination clears the overlays ------------------

    @Test fun `a deep link over a topic lands on My Posts`() = deepLinkClears(topic)
    @Test fun `a deep link over a group preview lands on My Posts`() = deepLinkClears(groupPreview)
    @Test fun `a deep link over a profile lands on My Posts`() = deepLinkClears(profile)
    @Test fun `a deep link over a project page lands on My Posts`() = deepLinkClears(project)
    @Test fun `a deep link over Settings lands on My Posts`() = deepLinkClears(settings)
    @Test fun `a deep link over About lands on My Posts`() = deepLinkClears(about)
    @Test fun `a deep link over blocked users lands on My Posts`() = deepLinkClears(blockedUsers)
    @Test fun `a deep link over feedback lands on My Posts`() = deepLinkClears(feedback)
    @Test fun `a deep link over group search lands on My Posts`() = deepLinkClears(groupSearch)
    @Test fun `a deep link over the new topic composer lands on My Posts`() = deepLinkClears(newTopic)
    @Test fun `a deep link over the events list lands on My Posts`() = deepLinkClears(eventsList)
    @Test fun `a deep link over the new event form lands on My Posts`() = deepLinkClears(newEvent)
    @Test fun `a deep link over an event detail lands on My Posts`() = deepLinkClears(eventDetail)
    @Test fun `a deep link over the messages list lands on My Posts`() = deepLinkClears(messagesList)
    @Test fun `a deep link over the new message composer lands on My Posts`() = deepLinkClears(newMessage)
    @Test fun `a deep link over a message thread lands on My Posts`() = deepLinkClears(messageThread)
    @Test fun `a deep link over the reply composer lands on My Posts`() = deepLinkClears(replyComposer)

    @Test
    fun `a deep link over the debug panel clears the panel`() {
        start(debugPanelEnabled = true)
        openSettings()
        compose.awaitText("Debug panel")
        compose.onNodeWithText("Debug panel").performClick()
        compose.awaitText("Debug Panel")
        linkTo(DeepLink.MyPosts)
        assertOnMyPostsFeed()
        compose.awaitNoText("Debug Panel")
    }

    // The panel sits over Settings (#540), so a panel action dismisses it back to Settings.
    @Test
    fun `a debug panel action closes the panel over Settings`() {
        start(debugPanelEnabled = true)
        openSettings()
        compose.awaitText("Debug panel")
        compose.onNodeWithText("Debug panel").performClick()
        compose.awaitText("Debug Panel")
        compose.awaitText("Force Feed Error")
        compose.onNodeWithText("Force Feed Error").performClick()
        compose.awaitNoText("Debug Panel")
        assertOnSettings()
    }

    @Test
    fun `dismissing the debug panel returns to Settings and then Back reaches the feed`() {
        start(debugPanelEnabled = true)
        openSettings()
        compose.awaitText("Debug panel")
        compose.onNodeWithText("Debug panel").performClick()
        compose.awaitText("Debug Panel")
        // Robolectric's activity Back never reaches the sheet's dialog window, so this closes
        // it through its scrim, which calls the same onDismissRequest as Back does.
        compose.onNodeWithContentDescription("Close sheet").performClick()
        compose.awaitNoText("Debug Panel")
        assertOnSettings()
        back()
        assertOnFeed()
    }

    @Test
    fun `a topic deep link over Settings opens the topic and Back lands on My Posts`() {
        start()
        openSettings()
        linkTo(DeepLink.Topic(TopicId(100)))
        assertPushed()
        compose.awaitState { model.topicDetail.state.value !is TopicDetailState.Loading }
        back()
        assertOnMyPostsFeed()
    }

    // On main a parked topic link showed only under a screen the user opened meanwhile:
    // Settings stayed on top and the topic showed after Back.
    @Test
    fun `a parked topic link keeps Settings on top and shows the topic after Back`() {
        val gate = CompletableDeferred<Unit>()
        start(myPostsGate = gate)
        linkTo(DeepLink.Topic(TopicId(100)))
        // The link is consumed and parked: My Posts has no content to look the id up in.
        compose.waitUntil(timeoutMillis = 10_000) { compose.runOnIdle { deepLink == null } }
        openSettings()
        gate.complete(Unit)
        compose.awaitState { model.topicDetail.state.value !is TopicDetailState.Loading }
        // Settings is still what shows.
        assertOnSettings()
        back()
        // The parked topic is under Settings.
        assertPushed()
        compose.awaitText("Topic 100")
        back()
        assertOnMyPostsFeed()
    }

    @Test
    fun `a topic deep link over a profile opens the topic and closes the profile`() {
        start()
        profile.open()
        linkTo(DeepLink.Topic(TopicId(100)))
        compose.awaitState { model.userProfile.state.value is UserProfileState.Hidden }
        assertPushed()
        compose.awaitText("Topic 100")
        compose.awaitNoText("@sam")
        back()
        assertOnMyPostsFeed()
        assertOverlaysCleared()
    }

    @Test
    fun `a topic deep link over the new topic composer opens the topic`() {
        start()
        newTopic.open()
        linkTo(DeepLink.Topic(TopicId(100)))
        assertPushed()
        compose.awaitNoText("New topic")
        back()
        assertOnMyPostsFeed()
    }

    @Test
    fun `an event deep link over a topic shows the event with the events list underneath`() {
        start()
        openTopic()
        eventDetail.open()
        back()
        assertOnEventsList()
    }

    @Test
    fun `a message deep link over a topic shows the messages list`() {
        start()
        openMessagesAfterTopic()
        assertOnMessagesList()
    }

    private fun openMessagesAfterTopic() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        openTopic()
        linkTo(DeepLink.Message(threadRootId = 99, messageId = 99))
        assertOnMessagesList()
    }

    /**
     * The feed hands the signed-in user to the messages view model without Messages being
     * open. The load below passes no username, so a conversation opened from it knows who
     * "me" is only because [FeedScreen] set it.
     */
    @Test
    fun `the feed screen gives the signed-in user to the messages view model`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        start()
        compose.runOnIdle { model.messages.retry() }
        compose.awaitState { model.messages.state.value is MessagesState.Loaded }

        compose.runOnIdle { model.messages.openThread(7) }

        compose.runOnIdle { assertEquals(Username("yarnie"), model.messages.openThread.value?.currentUsername) }
    }

    /**
     * Pins the [DeepLinkRouter] path: with Messages off the router drops the link, so the screen
     * never parks it. It does not reach the second gate in [FeedScreen] (the parked-link effect).
     * The negative assertion runs only after the link is consumed and the screen is idle.
     */
    @Test
    fun `a message deep link with messages off makes no messages request`() {
        val requests = mutableListOf<String>()
        start(messagesEnabled = false, requestLog = requests)
        linkTo(DeepLink.Message(threadRootId = 7, messageId = 7))
        compose.waitUntil(timeoutMillis = 10_000) { compose.runOnIdle { deepLink == null } }
        assertOnFeed()
        compose.waitForIdle()
        assertTrue(requests.none { it.contains("/messages/") })
    }

    @Test
    fun `a message deep link opens that thread and Back returns to the messages list`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        start()
        openTopic()
        linkTo(DeepLink.Message(threadRootId = 7, messageId = 7))
        compose.awaitTag("ReplyFab")
        assertPushed()
        back()
        assertOnMessagesList()
    }

    @Test
    fun `a message deep link finds the thread by message id when the root differs`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        start()
        linkTo(DeepLink.Message(threadRootId = 99, messageId = 7))
        compose.awaitTag("ReplyFab")
    }

    @Test
    fun `a message deep link after an earlier messages visit opens the thread`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        start()
        openMessages()
        compose.awaitText("Hello there")
        systemBack()
        assertOnFeed()
        openTopic()
        linkTo(DeepLink.Message(threadRootId = 7, messageId = 7))
        compose.awaitTag("ReplyFab")
    }

    @Test
    fun `a message deep link while the messages list is showing finds a message that arrived since`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        var newMessageArrived = false
        start(messagesBody = { if (newMessageArrived) NAV_MESSAGES_WITH_NEW_JSON else NAV_MESSAGES_JSON })
        openMessages()
        compose.awaitText("Hello there")
        newMessageArrived = true
        linkTo(DeepLink.Message(threadRootId = 8, messageId = 8))
        compose.awaitTag("ReplyFab")
        compose.awaitText("Brand new")
    }

    @Test
    fun `a message deep link whose load fails drops the link and a retry does not open the thread`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        var failing = true
        start(messagesFailing = { failing })
        linkTo(DeepLink.Message(threadRootId = 7, messageId = 7))
        compose.awaitText("Retry")
        failing = false
        compose.onNodeWithText("Retry").performClick()
        compose.awaitText("Hello there")
        assertOnMessagesList()
        compose.onAllNodesWithTag("ReplyFab").assertCountEquals(0)
    }

    @Test
    fun `a message deep link does not open its thread after the user left messages`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        val gate = CompletableDeferred<Unit>()
        start(messagesGate = gate)
        linkTo(DeepLink.Message(threadRootId = 7, messageId = 7))
        compose.waitUntil(timeoutMillis = 10_000) { compose.runOnIdle { deepLink == null } }
        // The fetch is held open. Leave Messages and open a topic.
        systemBack()
        assertOnFeed()
        openTopic()
        gate.complete(Unit)
        compose.awaitState { model.messages.state.value !is MessagesState.Loading }
        compose.waitForIdle()
        // The topic is still the screen on top and no thread is open.
        assertPushed()
        compose.onAllNodesWithTag("ReplyFab").assertCountEquals(0)
        compose.awaitText("Topic 100")
    }

    /** Parks a message link behind a held inbox fetch and waits until the screen has consumed the link. */
    private fun parkMessageLink(gate: CompletableDeferred<Unit>, log: MutableList<String>) {
        start(messagesGate = gate, requestLog = log)
        linkTo(DeepLink.Message(threadRootId = 7, messageId = 7))
        compose.waitUntil(timeoutMillis = 10_000) { compose.runOnIdle { deepLink == null } }
    }

    private fun releaseAndAssertNoThread(gate: CompletableDeferred<Unit>, log: List<String>) {
        gate.complete(Unit)
        compose.awaitState { model.messages.state.value !is MessagesState.Loading }
        compose.waitForIdle()
        compose.runOnIdle { assertNull(model.messages.openThread.value) }
        compose.onAllNodesWithTag("ReplyFab").assertCountEquals(0)
        // The inbox list is fetched; no other messages request (a thread) is made.
        assertTrue(log.none { it.contains("/messages/") && !it.contains("/messages/list") })
    }

    @Test
    fun `a parked message link is dropped when group search opens before the fetch lands`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        val gate = CompletableDeferred<Unit>()
        val log = mutableListOf<String>()
        parkMessageLink(gate, log)
        groupSearch.open()
        releaseAndAssertNoThread(gate, log)
        compose.awaitText("Find groups")
        assertPushed()
    }

    @Test
    fun `a parked message link is dropped when the events list opens before the fetch lands`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        val gate = CompletableDeferred<Unit>()
        val log = mutableListOf<String>()
        parkMessageLink(gate, log)
        openDrawer()
        compose.awaitDescription("1 upcoming event in KAL Hub")
        compose.onNodeWithContentDescription("1 upcoming event in KAL Hub").performClick()
        assertOnEventsList()
        releaseAndAssertNoThread(gate, log)
        assertOnEventsList()
    }

    @Test
    fun `a parked message link is dropped when Settings opens before the fetch lands`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        val gate = CompletableDeferred<Unit>()
        val log = mutableListOf<String>()
        parkMessageLink(gate, log)
        openSettings()
        releaseAndAssertNoThread(gate, log)
        back()
        assertOnMessagesList()
        compose.awaitText("Hello there")
        compose.onAllNodesWithTag("ReplyFab").assertCountEquals(0)
    }

    @Test
    fun `a parked message link is dropped when Settings opens before the feed has loaded`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        val feedGate = CompletableDeferred<Unit>()
        val messagesGate = CompletableDeferred<Unit>()
        val log = mutableListOf<String>()
        // A cold start: the feed load is held, so the signed-in user is not known yet.
        start(
            messagesGate = messagesGate, requestLog = log,
            groupFeedHold = { feedGate }, awaitFeed = false,
        )
        linkTo(DeepLink.Message(threadRootId = 7, messageId = 7))
        compose.waitUntil(timeoutMillis = 10_000) { compose.runOnIdle { deepLink == null } }
        assertOnMessagesList()
        openSettings()
        feedGate.complete(Unit)
        compose.awaitState { model.feed.state.value is FeedState.Loaded }
        releaseAndAssertNoThread(messagesGate, log)
        assertOnSettings()
    }

    @Test
    fun `an identical message link after navigating starts a new park and opens the thread`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        val gate = CompletableDeferred<Unit>()
        start(messagesGate = gate)
        linkTo(DeepLink.Message(threadRootId = 7, messageId = 7))
        compose.waitUntil(timeoutMillis = 10_000) { compose.runOnIdle { deepLink == null } }
        openSettings()
        // The same link again: the router clears Settings and parks a new link.
        linkTo(DeepLink.Message(threadRootId = 7, messageId = 7))
        compose.waitUntil(timeoutMillis = 10_000) { compose.runOnIdle { deepLink == null } }
        gate.complete(Unit)
        compose.awaitTag("ReplyFab")
        assertPushed()
    }

    @Test
    fun `a parked message link is dropped when another group is selected before the fetch lands`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        val gate = CompletableDeferred<Unit>()
        val log = mutableListOf<String>()
        parkMessageLink(gate, log)
        openDrawer()
        compose.awaitText("Posts")
        compose.onAllNodesWithText("Posts").onFirst().performClick()
        compose.awaitState { (model.feed.state.value as? FeedState.Loaded)?.myPosts == true }
        releaseAndAssertNoThread(gate, log)
    }

    @Test
    fun `a message deep link opens its thread when the user returns to messages before the fetch lands`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        val gate = CompletableDeferred<Unit>()
        start(messagesGate = gate)
        linkTo(DeepLink.Message(threadRootId = 7, messageId = 7))
        compose.waitUntil(timeoutMillis = 10_000) { compose.runOnIdle { deepLink == null } }
        // The fetch is held open. Leave Messages, then open it again before the fetch lands.
        systemBack()
        assertOnFeed()
        compose.awaitNoDescription("New message")
        openMessages()
        gate.complete(Unit)
        compose.awaitTag("ReplyFab")
        assertPushed()
    }

    @Test
    fun `a messages deep link over Settings shows the messages list`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        start()
        openSettings()
        linkTo(DeepLink.Messages)
        assertOnMessagesList()
        compose.onAllNodesWithContentDescription("Back").assertCountEquals(0)
    }

    @Test
    fun `a group deep link over a topic selects that group`() {
        start()
        openTopic()
        linkTo(DeepLink.Group(GroupId(10)))
        assertOnFeed()
        compose.awaitState { (model.feed.state.value as? FeedState.Loaded)?.selectedGroup?.id == GroupId(10L) }
    }

    @Test
    fun `a deep link while the feed is loading waits and then acts`() {
        model = FakeFeedScreenModel(navTestApiClient(), scope)
        restoration = StateRestorationTester(compose)
        deepLink = DeepLink.MyPosts
        restoration.setContent {
            FeedScreen(
                viewModel = model,
                onLogout = {},
                deepLink = deepLink,
                onDeepLinkConsumed = { deepLink = null },
            )
        }
        // Nothing has been asked to load yet, so the feed-backed link has to wait.
        compose.runOnIdle { assertNotNull(deepLink) }
        compose.runOnIdle { model.feed.load() }
        assertOnMyPostsFeed()
        compose.runOnIdle { assertNull(deepLink) }
    }

    @Test
    fun `a parked topic link is dropped when an event link arrives`() {
        // Hold My Posts so the topic stays parked: the feed is loaded, the topic link is
        // consumed, but the resolver has no My Posts content to look the id up in yet.
        val gate = CompletableDeferred<Unit>()
        start(myPostsGate = gate)
        linkTo(DeepLink.Topic(TopicId(100)))
        compose.waitUntil(timeoutMillis = 10_000) { compose.runOnIdle { deepLink == null } }
        linkTo(DeepLink.Event(permalink = "spring-meetup", groupId = GroupId(10)))
        assertPushed()
        awaitEventDetail()
        // Let the event group resolver run before anything else moves.
        compose.waitForIdle()
        gate.complete(Unit)
        // The held My Posts page has landed before the check below, so the late topic had its chance.
        compose.awaitState { (model.feed.state.value as? FeedState.Loaded)?.myPosts == true }
        compose.waitForIdle()
        // The late topic must not cover the event: Back reaches the events list.
        compose.awaitNoText("Topic 100")
        back()
        assertOnEventsList()
    }

    // The user leaves My Posts while its page is held: the parked topic is dropped, so it does
    // not open later out of nowhere, for example when the user opens My Posts again.
    @Test
    fun `a parked topic link is dropped when the user selects a group before the load ends`() {
        val gate = CompletableDeferred<Unit>()
        val log = mutableListOf<String>()
        start(myPostsGate = gate, requestLog = log)
        linkTo(DeepLink.Topic(TopicId(100)))
        compose.waitUntil(timeoutMillis = 10_000) { compose.runOnIdle { deepLink == null } }
        openDrawer()
        compose.awaitText("KAL Hub")
        compose.onAllNodesWithText("KAL Hub").onFirst().performClick()
        compose.awaitState { (model.feed.state.value as? FeedState.Loaded)?.myPosts == false }
        // Selecting the group cancelled the held load. Release the gate so My Posts can load again.
        gate.complete(Unit)
        compose.waitForIdle()
        assertOnFeed()
        // Open My Posts again. The page now lists "Topic 100", so a link left parked would open it.
        openFromDrawer("Posts")
        assertOnMyPostsFeed()
        compose.waitForIdle()
        assertOnFeed()
        assertTrue(log.toString(), log.none { it.contains("/topics/100/posts") })
    }

    // ---- Recreation: today's behaviour ---------------------------------------------------

    private fun recreate() {
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
    }

    @Test
    fun `recreation keeps Settings open`() {
        start()
        openSettings()
        recreate()
        assertOnSettings()
    }

    // About is a saved stack entry over Settings, so a recreation keeps it open (#633).
    @Test
    fun `recreation keeps About open`() {
        start()
        about.open()
        recreate()
        compose.awaitText("Privacy Policy")
        assertOverSettings()
        back()
        assertOnSettings()
    }

    @Test
    fun `recreation keeps blocked users open`() {
        start()
        blockedUsers.open()
        recreate()
        assertOverSettings()
        back()
        assertOnSettings()
    }

    @Test
    fun `recreation keeps the feedback form open`() {
        start()
        feedback.open()
        recreate()
        assertPushed()
        compose.awaitText("Send feedback")
    }

    @Test
    fun `recreation keeps group search open`() {
        start()
        groupSearch.open()
        recreate()
        assertPushed()
        compose.awaitText("Find groups")
    }

    // The topic, the events list, the new event form and the event detail are saved stack
    // entries, so a recreation keeps each open and Back still lands on its parent (#633).
    @Test
    fun `recreation keeps an open topic`() {
        val log = mutableListOf<String>()
        start(requestLog = log)
        openTopic()
        compose.awaitState { model.topicDetail.state.value !is TopicDetailState.Loading }
        recreate()
        assertPushed()
        compose.awaitState { model.topicDetail.state.value !is TopicDetailState.Loading }
        compose.waitForIdle()
        // The same view model survives, so the recreation does not load the topic a second time.
        assertEquals(1, log.count { it == "GET /topics/100/posts.json" })
        back()
        assertOnFeed()
    }

    @Test
    fun `recreation keeps the events list`() {
        start()
        eventsList.open()
        recreate()
        assertOnEventsList()
        back()
        assertOnFeed()
    }

    @Test
    fun `recreation keeps the new event form`() {
        start()
        newEvent.open()
        recreate()
        assertPushed()
        compose.awaitText("New event")
        back()
        assertOnEventsList()
    }

    @Test
    fun `recreation keeps an event detail`() {
        start()
        eventDetail.open()
        recreate()
        assertPushed()
        awaitEventDetail()
        back()
        assertOnEventsList()
    }

    // The profile, the project page, the group preview and the open thread live in view
    // models, which outlive a recreation, so each one stays open.
    @Test
    fun `recreation keeps a profile open`() {
        start()
        profile.open()
        recreate()
        assertPushed()
        compose.awaitText("@sam")
    }

    @Test
    fun `recreation keeps a project page open`() {
        start()
        project.open()
        recreate()
        assertPushed()
        compose.awaitText("Project")
    }

    @Test
    fun `recreation keeps a group preview open`() {
        start()
        groupPreview.open()
        recreate()
        assertPushed()
        compose.runOnIdle { assertTrue(model.groupPreview.state.value !is GroupPreviewState.Hidden) }
    }

    @Test
    fun `recreation keeps the new message composer open`() {
        start()
        newMessage.open()
        recreate()
        assertPushed()
        compose.awaitText("New message")
    }

    @Test
    fun `recreation keeps an open message thread`() {
        start()
        messageThread.open()
        recreate()
        assertPushed()
        compose.awaitTag("ReplyFab")
        compose.runOnIdle { assertNotNull(model.messages.openThread.value) }
    }

    @Test
    fun `recreation keeps the reply composer over an open thread`() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        start()
        replyComposer.open()
        recreate()
        assertPushed()
        compose.awaitText("Send")
        compose.runOnIdle { assertNotNull(model.messages.openThread.value) }
        back()
        compose.awaitNoText("Send")
        compose.awaitTag("ReplyFab")
    }

    @Test
    fun `recreation over a debug panel closes the panel and keeps Settings`() {
        start(debugPanelEnabled = true)
        openSettings()
        compose.awaitText("Debug panel")
        compose.onNodeWithText("Debug panel").performClick()
        compose.awaitText("Debug Panel")
        recreate()
        compose.awaitNoText("Debug Panel")
        assertOnSettings()
    }

    @Test
    fun `recreation keeps the topic under a profile`() {
        // The profile is a view model overlay and survives; the topic under it is a saved
        // stack entry now, so Back from the profile lands on the topic and not on the feed.
        start()
        openTopic()
        compose.runOnIdle { model.userProfile.open(Username("sam")) }
        compose.awaitText("@sam")
        recreate()
        compose.awaitText("@sam")
        back()
        assertPushed()
        compose.awaitNoText("@sam")
        back()
        assertOnFeed()
    }

    @Test
    fun `recreation keeps the topic over a group preview`() {
        // The topic is a saved stack entry over the preview, which is a view model overlay:
        // after a recreation the topic still shows over it and Back lands on the preview.
        start()
        openGroupPreview()
        compose.awaitText("Topic 100")
        compose.onNodeWithText("Topic 100").performClick()
        compose.awaitDescription("Back")
        recreate()
        assertPushed()
        back()
        compose.runOnIdle { assertTrue(model.groupPreview.state.value !is GroupPreviewState.Hidden) }
        compose.awaitText("Topic 100")
    }

    // ---- Group screen opened from a profile (issue #538) -------------------------------

    private fun openProfileOf(username: String) {
        compose.runOnIdle { model.userProfile.open(Username(username)) }
        compose.awaitText("@$username")
    }

    /** Taps the group's row on the open profile and waits for the group screen. */
    private fun openGroupFromProfile(name: String) {
        compose.awaitText(name)
        compose.onNodeWithText(name).performClick()
        compose.awaitGroupScreen()
    }

    private fun assertOnGroupScreen() {
        compose.awaitGroupScreen()
        compose.awaitNoText("@sam")
    }

    private fun assertFeedGroupUnchanged() {
        compose.runOnIdle {
            assertEquals(GroupId(10L), (model.feed.state.value as FeedState.Loaded).selectedGroup?.id)
        }
    }

    @Test
    fun `a group tapped on a profile opens on its own screen and Back returns to the profile then the feed`() {
        start()
        openProfile()
        openGroupFromProfile("Support")
        assertOnGroupScreen()
        // The feed's group is untouched, and the profile is still open under the group screen.
        assertFeedGroupUnchanged()
        compose.runOnIdle { assertTrue(model.userProfile.state.value is UserProfileState.Loaded) }
        back()
        compose.awaitText("@sam")
        compose.awaitNoGroupScreen()
        compose.runOnIdle { assertTrue(model.groupPreview.state.value is GroupPreviewState.Hidden) }
        back()
        assertOnFeed()
        assertFeedGroupUnchanged()
    }

    @Test
    fun `system Back from a group opened from a profile returns to the profile`() {
        start()
        openProfile()
        openGroupFromProfile("Support")
        systemBack()
        compose.awaitText("@sam")
        compose.awaitNoGroupScreen()
    }

    @Test
    fun `a group opened from a profile over a topic returns to the profile then the topic then the feed`() {
        start()
        openTopic()
        openProfileOf("sam")
        openGroupFromProfile("Support")
        back()
        compose.awaitText("@sam")
        back()
        compose.awaitNoText("@sam")
        compose.awaitText("Topic 100")
        assertPushed()
        back()
        assertOnFeed()
        assertFeedGroupUnchanged()
    }

    @Test
    fun `a group opened from a profile over an event returns to the profile then the event`() {
        start()
        eventDetail.open()
        openProfileOf("sam")
        openGroupFromProfile("Support")
        back()
        compose.awaitText("@sam")
        back()
        compose.awaitNoText("@sam")
        awaitEventDetail()
        assertPushed()
        back()
        assertOnEventsList()
    }

    @Test
    fun `a group opened from a profile over a message thread returns to the profile then the thread`() {
        start()
        openThread()
        openProfileOf("sam")
        openGroupFromProfile("Support")
        // The thread is a higher layer than a plain group screen, but the group screen is over the profile.
        compose.awaitGroupScreen()
        back()
        compose.awaitText("@sam")
        back()
        compose.awaitNoText("@sam")
        compose.awaitTag("ReplyFab")
        compose.runOnIdle { assertNotNull(model.messages.openThread.value) }
    }

    @Test
    fun `a topic opened from a group opened from a profile returns to the group then the profile`() {
        start()
        openProfile()
        openGroupFromProfile("Support")
        compose.awaitText("Topic 100")
        compose.onNodeWithText("Topic 100").performClick()
        compose.awaitNoGroupScreen()
        compose.awaitDescription("Back")
        back()
        compose.awaitGroupScreen()
        back()
        compose.awaitText("@sam")
        back()
        assertOnFeed()
    }

    @Test
    fun `a member group shows Joined and no Join button`() {
        start()
        openProfile()
        compose.awaitText("Support")
        compose.onNodeWithText("Support").performClick()
        compose.awaitText("Joined")
        compose.onAllNodesWithTag("PreviewJoin").assertCountEquals(0)
    }

    @Test
    fun `a group the user has not joined shows Join and tapping it sends the join request`() {
        val log = mutableListOf<String>()
        start(requestLog = log)
        openProfileOf("pat")
        openGroupFromProfile("Moss Club")
        compose.onNodeWithTag("PreviewJoin").performClick()
        compose.awaitState { log.any { it == "POST /groups/moss-club/join" } }
        compose.awaitText("Joined")
        assertFeedGroupUnchanged()
    }

    @Test
    fun `recreation keeps the group screen over a profile opened from a topic`() {
        start()
        openTopic()
        openProfileOf("sam")
        openGroupFromProfile("Support")
        restoration.emulateSavedInstanceStateRestore()
        // A depth that came back as 0 would show the topic here instead of the group screen.
        compose.awaitGroupScreen()
        compose.awaitNoText("@sam")
        back()
        compose.awaitText("@sam")
        back()
        compose.awaitText("Topic 100")
        assertPushed()
    }

    @Test
    fun `a profile opened again from the group screen shows the profile`() {
        start()
        openProfile()
        openGroupFromProfile("Support")
        openProfileOf("pat")
        compose.awaitNoGroupScreen()
    }

    @Test
    fun `the same profile opened again from a topic in the group shows the profile`() {
        start()
        openProfile()
        openGroupFromProfile("Support")
        compose.awaitText("Topic 100")
        compose.onNodeWithText("Topic 100").performClick()
        compose.awaitNoGroupScreen()
        openProfileOf("sam")
        compose.awaitNoGroupScreen()
        compose.awaitText("@sam")
    }

    @Test
    fun `a project page opened from a topic in the group returns to the topic`() {
        start()
        openProfile()
        openGroupFromProfile("Support")
        compose.awaitText("Topic 100")
        compose.onNodeWithText("Topic 100").performClick()
        compose.awaitNoGroupScreen()
        compose.runOnIdle { model.projectPage.open(ProjectLink(Username("sam"), "socks")) }
        compose.awaitText("Project")
        back()
        compose.awaitNoText("Project")
        // The topic shows, not the profile: the group screen is still over the profile.
        compose.awaitNoText("@sam")
        compose.awaitNoGroupScreen()
        compose.awaitDescription("Back")
        back()
        compose.awaitGroupScreen()
        back()
        compose.awaitText("@sam")
    }

    @Test
    fun `a new membership reloads the events in the background and keeps the loaded events on screen`() {
        var hold: CompletableDeferred<Unit>? = null
        var member = false
        start(groupPageHold = { hold }, mossClubMember = { member })
        compose.awaitState { model.events.state.value is EventsState.Loaded }

        hold = CompletableDeferred()
        member = true
        compose.runOnIdle { model.feed.load() }
        // The new membership starts a background reload. It must not drop the events for Loading.
        compose.awaitState {
            val state = model.events.state.value
            state is EventsState.Loaded && state.refreshing
        }
        hold!!.complete(Unit)
        compose.awaitState { (model.events.state.value as? EventsState.Loaded)?.refreshing == false }
    }

    @Test
    fun `a failed join on the group screen shows the error and Join stays tappable`() {
        var failing = true
        val log = mutableListOf<String>()
        start(requestLog = log, joinFailing = { failing })
        openProfileOf("pat")
        openGroupFromProfile("Moss Club")
        compose.onNodeWithTag("PreviewJoin").performClick()
        compose.awaitText("Couldn't join Moss Club. Please try again.")
        compose.onAllNodesWithText("Joined").assertCountEquals(0)
        compose.onNodeWithTag("PreviewJoin").assertIsEnabled()
        // A second tap sends the request again, and this time it works.
        failing = false
        compose.onNodeWithTag("PreviewJoin").performClick()
        compose.awaitText("Joined")
        compose.runOnIdle { assertEquals(2, log.count { it == "POST /groups/moss-club/join" }) }
    }

    // ---- Message composer opened from a profile (issue #393) ---------------------------

    private fun openComposerFromProfile() {
        assumeTrue("Messages is turned off in this run", FeatureFlags.messagesEnabled)
        openTopic()
        compose.runOnIdle { model.userProfile.open(Username("sam")) }
        compose.awaitText("Send message")
        compose.onNodeWithText("Send message").performClick()
        compose.awaitText("New message")
    }

    @Test
    fun `Back from the composer opened from a profile returns to the profile then the topic`() {
        start()
        openComposerFromProfile()
        // The composer shows over the profile and not behind it.
        compose.onNodeWithTag("NewMessageScreen").assertIsDisplayed()
        compose.onAllNodesWithText("Send message").assertCountEquals(0)
        back()
        compose.awaitText("Send message")
        compose.awaitNoText("New message")
        back()
        compose.awaitNoText("@sam")
        compose.awaitText("Topic 100")
        compose.runOnIdle { assertTrue(model.userProfile.state.value is UserProfileState.Hidden) }
        back()
        assertOnFeed()
    }

    @Test
    fun `a draft in the composer opened from a profile asks before Back returns to the profile`() {
        start()
        openComposerFromProfile()
        compose.onNodeWithText("Message").performTextInput("half written")
        systemBack()
        compose.awaitText("Discard this message?")
        compose.onNodeWithText("Discard").performClick()
        compose.awaitText("Send message")
        compose.awaitNoText("New message")
    }

    @Test
    fun `recreation keeps the profile under the composer`() {
        start()
        openComposerFromProfile()
        recreate()
        compose.awaitText("New message")
        back()
        compose.awaitText("Send message")
    }

    @Test
    fun `sending from the composer opened from a profile returns to the profile`() {
        start()
        openComposerFromProfile()
        compose.onNodeWithTag("MessageSubjectField").performTextInput("Hi")
        compose.onNodeWithText("Message").performTextInput("hello there")
        compose.onNodeWithText("Send").performClick()
        compose.awaitNoText("New message")
        compose.awaitText("Send message")
        compose.runOnIdle { assertTrue(model.userProfile.state.value is UserProfileState.Loaded) }
    }
}
