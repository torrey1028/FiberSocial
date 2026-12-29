package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.myhobbyislearning.fibersocial.chat.ChatJoinTexts
import com.myhobbyislearning.fibersocial.events.EventsState
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.NotificationSettings
import com.myhobbyislearning.fibersocial.notifications.NotificationSettingsStore
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Join room and Leave chat on the chat screen, and the "disconnected" mark on the group's chat
 * button (chat-7d): shown only with the feature switch, the permission ask on Join, the
 * settings-off note, the leave request, and the 8 h auto-leave on open.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp")
class FeedScreenChatJoinTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val requests = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val settingsStore = FakeSettings()

    private class FakeSettings(var settings: NotificationSettings = NotificationSettings()) :
        NotificationSettingsStore {
        override suspend fun load() = settings
        override suspend fun save(settings: NotificationSettings) {
            this.settings = settings
        }
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private val t0 = Instant.fromEpochMilliseconds(1_800_000_000_000L)
    private var clock = t0

    private fun leaveRequests() = requests.filter { it == "GET /chats/$NAV_CHAT_ID/leave_onunload" }

    private fun start(
        joinEnabled: Boolean = true,
        permission: suspend () -> Boolean = { true },
        joined: JoinedChat? = null,
        loadGate: CompletableDeferred<Unit>? = null,
    ): FakeFeedScreenModel {
        val model = FakeFeedScreenModel(
            navTestApiClient(groupHasChat = { true }, requestLog = requests),
            scope,
            now = { clock },
        )
        model.joinedChats.room = joined
        model.joinedChats.loadGate = loadGate
        model.feed.load()
        compose.setContent {
            FeedScreen(
                viewModel = model,
                onLogout = {},
                deepLink = null,
                onDeepLinkConsumed = {},
                notificationSettingsStore = settingsStore,
                ensureNotificationPermission = permission,
                chatJoinEnabled = joinEnabled,
            )
        }
        compose.awaitText("Topic 100")
        compose.awaitState { model.events.state.value is EventsState.Loaded }
        compose.awaitDescription("Group chat")
        return model
    }

    private fun openChat() {
        compose.onNodeWithContentDescription("Group chat").performClick()
        compose.awaitText("Hello knitters")
    }

    private fun room(lastActivity: Instant = t0) = JoinedChat(
        chatId = NAV_CHAT_ID,
        groupId = GroupId(10),
        groupName = "KAL Hub",
        joinedAtMs = t0.toEpochMilliseconds(),
        lastActivityMs = lastActivity.toEpochMilliseconds(),
    )

    // --- the chat button's mark ------------------------------------------------------

    @Test
    fun `the chat button shows the disconnected mark when the room is not joined`() {
        start()
        compose.onNodeWithTag("ChatDisconnected", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Not joined", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `the chat button has no mark when the room is joined`() {
        start(joined = room())
        compose.waitUntil(10_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasTestTag("ChatDisconnected"), useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun `the chat button shows the mark when another room is joined`() {
        start(joined = room().copy(chatId = NAV_CHAT_ID + 1))
        compose.onNodeWithTag("ChatDisconnected", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `the chat button has no mark until the stored room is read`() {
        val gate = CompletableDeferred<Unit>()
        start(joined = room(), loadGate = gate)
        compose.onNodeWithTag("ChatDisconnected", useUnmergedTree = true).assertDoesNotExist()
        gate.complete(Unit)
        // The read is done and the room is joined: still no mark.
        compose.waitForIdle()
        compose.onNodeWithTag("ChatDisconnected", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `the mark shows after the read when the room is not joined`() {
        val gate = CompletableDeferred<Unit>()
        start(loadGate = gate)
        compose.onNodeWithTag("ChatDisconnected", useUnmergedTree = true).assertDoesNotExist()
        gate.complete(Unit)
        compose.awaitState {
            compose.onAllNodes(androidx.compose.ui.test.hasTestTag("ChatDisconnected"), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `the chat button has no mark with the switch off`() {
        start(joinEnabled = false)
        compose.onNodeWithTag("ChatDisconnected", useUnmergedTree = true).assertDoesNotExist()
    }

    // --- the screen ------------------------------------------------------------------

    @Test
    fun `with the switch off the chat screen has neither Join nor Leave`() {
        start(joinEnabled = false)
        openChat()
        compose.onNodeWithText(ChatJoinTexts.JOIN).assertDoesNotExist()
        compose.onNodeWithText(ChatJoinTexts.LEAVE).assertDoesNotExist()
    }

    @Test
    fun `a room not joined shows Join room and no Leave`() {
        start()
        openChat()
        compose.onNodeWithText(ChatJoinTexts.JOIN).assertIsEnabled()
        compose.onNodeWithText(ChatJoinTexts.LEAVE).assertDoesNotExist()
    }

    @Test
    fun `Join stores the room and shows Leave chat and makes no leave request`() {
        val model = start()
        openChat()
        compose.onNodeWithText(ChatJoinTexts.JOIN).performClick()
        compose.awaitText(ChatJoinTexts.LEAVE)
        val stored = model.joinedChats.room
        assertEquals(NAV_CHAT_ID, stored?.chatId)
        assertEquals("KAL Hub", stored?.groupName)
        assertEquals(t0.toEpochMilliseconds(), stored?.joinedAtMs)
        assertEquals(0, leaveRequests().size)
        compose.onNodeWithText(ChatJoinTexts.JOIN).assertDoesNotExist()
    }

    @Test
    fun `Join asks for the permission and does not join when it is refused`() {
        var asked = 0
        val model = start(permission = {
            asked++
            false
        })
        openChat()
        compose.onNodeWithText(ChatJoinTexts.JOIN).performClick()
        compose.awaitText(ChatJoinTexts.PERMISSION_REFUSED)
        assertEquals(1, asked)
        assertNull(model.joinedChats.room)
        compose.onNodeWithText(ChatJoinTexts.JOIN).assertIsEnabled()
        compose.onNodeWithText(ChatJoinTexts.LEAVE).assertDoesNotExist()
    }

    @Test
    fun `a granted permission joins without a note`() {
        start()
        openChat()
        compose.onNodeWithText(ChatJoinTexts.JOIN).performClick()
        compose.awaitText(ChatJoinTexts.LEAVE)
        compose.onNodeWithTag("ChatJoinNotice").assertDoesNotExist()
    }

    @Test
    fun `Join with chat messages off in Settings joins and shows the note`() {
        settingsStore.settings = NotificationSettings(chatMessagesEnabled = false)
        val model = start()
        openChat()
        compose.onNodeWithText(ChatJoinTexts.JOIN).performClick()
        compose.awaitText(ChatJoinTexts.CHAT_MESSAGES_OFF)
        compose.awaitText(ChatJoinTexts.LEAVE)
        assertEquals(NAV_CHAT_ID, model.joinedChats.room?.chatId)
    }

    @Test
    fun `the button does nothing while the permission answer is pending`() {
        val answer = CompletableDeferred<Boolean>()
        var asked = 0
        start(permission = {
            asked++
            answer.await()
        })
        openChat()
        compose.onNodeWithText(ChatJoinTexts.JOIN).performClick()
        compose.awaitState { asked == 1 }
        compose.onNodeWithText(ChatJoinTexts.JOIN).assertIsNotEnabled()
        answer.complete(true)
        compose.awaitText(ChatJoinTexts.LEAVE)
        assertEquals(1, asked)
    }

    @Test
    fun `a joined room shows Leave chat and Leave clears it and makes one leave request`() {
        val model = start(joined = room())
        openChat()
        compose.awaitText(ChatJoinTexts.LEAVE)
        compose.onNodeWithText(ChatJoinTexts.JOIN).assertDoesNotExist()
        compose.onNodeWithText(ChatJoinTexts.LEAVE).performClick()
        compose.awaitText(ChatJoinTexts.JOIN)
        assertNull(model.joinedChats.room)
        compose.awaitState { leaveRequests().size == 1 }
        assertEquals(1, leaveRequests().size)
    }

    @Test
    fun `going Back from a joined room makes no leave request and keeps the room`() {
        val model = start(joined = room())
        openChat()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.awaitDescription("Select group")
        assertEquals(NAV_CHAT_ID, model.joinedChats.room?.chatId)
        assertEquals(0, leaveRequests().size)
    }

    @Test
    fun `opening the joined room counts as activity`() {
        clock = t0 + 3.hours
        val model = start(joined = room())
        openChat()
        compose.awaitState { model.joinedChats.room?.lastActivityMs == clock.toEpochMilliseconds() }
    }

    @Test
    fun `sending a line counts as activity`() {
        clock = t0 + 1.hours
        val model = start(joined = room())
        openChat()
        compose.awaitState { model.joinedChats.room?.lastActivityMs == clock.toEpochMilliseconds() }
        clock = t0 + 3.hours
        compose.onNodeWithTag("ChatInput").performTextInput("Hi all")
        compose.onNodeWithContentDescription("Send message").performClick()
        compose.awaitState { model.joinedChats.room?.lastActivityMs == clock.toEpochMilliseconds() }
    }

    @Test
    fun `opening a joined room after 8 hours with no activity leaves it and shows Join room`() {
        clock = t0 + 9.hours
        val model = start(joined = room())
        openChat()
        compose.awaitText(ChatJoinTexts.JOIN)
        compose.awaitText(ChatJoinTexts.AUTO_LEFT)
        assertNull(model.joinedChats.room)
        compose.awaitState { leaveRequests().size == 1 }
    }

    @Test
    fun `with the switch off an old stored room is left alone`() {
        clock = t0 + 9.hours
        val model = start(joinEnabled = false, joined = room())
        openChat()
        assertEquals(NAV_CHAT_ID, model.joinedChats.room?.chatId)
        assertEquals(0, leaveRequests().size)
    }
}
