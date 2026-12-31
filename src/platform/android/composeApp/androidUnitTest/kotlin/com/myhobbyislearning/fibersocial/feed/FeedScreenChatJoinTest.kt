package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.myhobbyislearning.fibersocial.chat.ChatJoinTexts
import com.myhobbyislearning.fibersocial.chat.ChatLiveFrame
import com.myhobbyislearning.fibersocial.chat.ChatLiveStatus
import com.myhobbyislearning.fibersocial.chat.ChatPresence
import com.myhobbyislearning.fibersocial.chat.ChatMembership
import com.myhobbyislearning.fibersocial.chat.ChatRoomFeed
import com.myhobbyislearning.fibersocial.chat.ChatViewModel
import com.myhobbyislearning.fibersocial.events.EventsState
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.NotificationSettings
import com.myhobbyislearning.fibersocial.notifications.NotificationSettingsStore
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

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
    private val requests = Collections.synchronizedList(mutableListOf<String>())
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
            compose.onAllNodes(hasTestTag("ChatDisconnected"), useUnmergedTree = true)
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
        val model = start(joined = room(), loadGate = gate)
        compose.onNodeWithTag("ChatDisconnected", useUnmergedTree = true).assertDoesNotExist()
        gate.complete(Unit)
        // Wait for the read to finish: only then is "still no mark" a statement about a joined room.
        compose.awaitState { model.chatMembership.loaded.value }
        compose.onNodeWithTag("ChatDisconnected", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `the mark shows after the read when the room is not joined`() {
        val gate = CompletableDeferred<Unit>()
        start(loadGate = gate)
        compose.onNodeWithTag("ChatDisconnected", useUnmergedTree = true).assertDoesNotExist()
        gate.complete(Unit)
        compose.awaitState {
            compose.onAllNodes(hasTestTag("ChatDisconnected"), useUnmergedTree = true)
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

    // --- the missed-lines count and the joined room's one connection (chat-7e) -----------

    private class TestFeed(override val chatId: Long) : ChatRoomFeed {
        val pushed = MutableSharedFlow<ChatLiveFrame>(extraBufferCapacity = 8)
        override val frames: SharedFlow<ChatLiveFrame> = pushed
        override val status: StateFlow<ChatLiveStatus> = MutableStateFlow(ChatLiveStatus.Live)
        override val presence: StateFlow<ChatPresence?> = MutableStateFlow(null)
    }

    private fun frame(id: Long, who: String, text: String) = ChatLiveFrame(
        eventId = "1798322000:$id",
        chatMessageId = id,
        messageHtml = """<div class="chat_message" id="chat_message_$id"><div class="message">""" +
            """<span class="message_title"><div class="name">$who</div></span>""" +
            """<div class="time"> 5:00 PM</div>""" +
            """<div class="message_body markdown"><p>$text</p></div></div></div>""",
        messageType = 0,
    )

    @Test
    fun `the chat button shows the count of missed lines while the room is joined`() {
        val model = start(joined = room())
        repeat(3) { model.chatRoomHolder.addMissed() }
        compose.awaitState {
            compose.onAllNodes(hasTestTag("ChatMissed"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("3", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Group chat, 3 missed", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("ChatDisconnected", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `a count above 99 shows as 99 plus`() {
        val model = start(joined = room())
        repeat(120) { model.chatRoomHolder.addMissed() }
        compose.awaitState {
            compose.onAllNodes(hasTestTag("ChatMissed"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("99+", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `no count shows for a room that is not joined`() {
        val model = start()
        repeat(3) { model.chatRoomHolder.addMissed() }
        compose.waitForIdle()
        compose.onNodeWithTag("ChatMissed", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("ChatDisconnected", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `opening the joined room clears the count and marks the room as shown`() {
        val model = start(joined = room())
        model.chatRoomHolder.publish(TestFeed(NAV_CHAT_ID))
        repeat(2) { model.chatRoomHolder.addMissed() }
        compose.awaitDescription("Group chat, 2 missed")
        // The button's own description carries the count, so open the room through it.
        compose.onNodeWithContentDescription("Group chat, 2 missed").performClick()
        compose.awaitText("Hello knitters")
        compose.awaitState { model.chatRoomHolder.missed.value == 0 }
        assertEquals(NAV_CHAT_ID, model.chatRoomHolder.visibleChatId.value)
    }

    @Test
    fun `the open joined room shows the lines of the service connection with no socket of its own`() {
        val model = start(joined = room())
        val feed = TestFeed(NAV_CHAT_ID)
        model.chatRoomHolder.publish(feed)
        openChat()
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Live }
        feed.pushed.tryEmit(frame(50, "sam", "Hello from the service"))
        compose.awaitText("Hello from the service")
    }

    // --- the wait for the joined room's connection (ChatRoute) --------------------------

    @Test
    fun `a joined room that expects its connection waits and opens no socket of its own`() {
        val model = start(joined = room())
        model.chatRoomHolder.setServiceExpected(true)
        openChat()
        compose.waitForIdle()
        // The idle live client of the screen reports Connecting once the screen opens a socket.
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        val feed = TestFeed(NAV_CHAT_ID)
        model.chatRoomHolder.publish(feed)
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Live }
        feed.pushed.tryEmit(frame(51, "sam", "Hello after the wait"))
        compose.awaitText("Hello after the wait")
    }

    @Test
    fun `a joined room that expects no connection opens a socket of its own`() {
        val model = start(joined = room())
        model.chatRoomHolder.setServiceExpected(false)
        openChat()
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Connecting }
    }

    @Test
    fun `a room that is not joined opens its own socket while another room expects a connection`() {
        val model = start(joined = room().copy(chatId = NAV_CHAT_ID + 1))
        model.chatRoomHolder.setServiceExpected(true)
        openChat()
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Connecting }
    }

    @Test
    fun `a refused start ends the wait and the screen offers Join room`() {
        val model = start(joined = room())
        model.chatRoomHolder.setServiceExpected(true)
        openChat()
        compose.waitForIdle()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        compose.onNodeWithText(ChatJoinTexts.LEAVE).assertExists()
        // What AndroidChatRoomLauncher does when the system refuses the start: the stored room is
        // cleared, the flag drops and the screens read the store again.
        model.joinedChats.room = null
        model.chatRoomHolder.setServiceExpected(false)
        scope.launch { model.chatMembership.refresh() }
        compose.awaitText(ChatJoinTexts.JOIN)
        compose.onNodeWithText(ChatJoinTexts.LEAVE).assertDoesNotExist()
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Connecting }
    }

    @Test
    fun `a refused start whose clear failed still ends the wait with the screen's own socket`() {
        val model = start(joined = room())
        model.chatRoomHolder.setServiceExpected(true)
        openChat()
        compose.waitForIdle()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        // The clear failed, so the room stays stored, but the flag still drops.
        model.chatRoomHolder.setServiceExpected(false)
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Connecting }
    }

    // --- a leave on the open screen ends the screen's presence -----------------------

    private fun usersRequests() = requests.filter { it == "GET /chats/$NAV_CHAT_ID/users" }

    /**
     * Lets a minute and a bit pass: a heartbeat of an open socket would have asked by now. The
     * requests are logged from the engine's threads, so a count of zero right after this is a
     * second line only: the status `Off` is the guard (a surviving socket reads `Live`).
     */
    private val connects = AtomicInteger()

    private fun passHeartbeat() {
        // The heartbeat is 60 s (ChatViewModel's internal constant).
        ShadowLooper.idleMainLooper(61, TimeUnit.SECONDS)
        compose.waitForIdle()
    }

    private fun startWithOpenSocket(restoration: StateRestorationTester? = null): FakeFeedScreenModel {
        val model = FakeFeedScreenModel(
            navTestApiClient(groupHasChat = { true }, requestLog = requests),
            scope,
            now = { clock },
            chatModel = { api, sc ->
                ChatViewModel.withOpenLiveClient(api, sc) { connects.incrementAndGet() }
            },
        )
        model.joinedChats.room = room()
        model.feed.load()
        val content: @Composable () -> Unit = {
            FeedScreen(
                viewModel = model,
                onLogout = {},
                deepLink = null,
                onDeepLinkConsumed = {},
                notificationSettingsStore = settingsStore,
                ensureNotificationPermission = { true },
                chatJoinEnabled = true,
            )
        }
        if (restoration != null) restoration.setContent(content) else compose.setContent(content)
        compose.awaitText("Topic 100")
        compose.awaitState { model.events.state.value is EventsState.Loaded }
        compose.awaitDescription("Group chat")
        model.chatRoomHolder.setServiceExpected(false)
        return model
    }

    @Test
    fun `the open socket does ask for the users after a minute (the control for the next tests)`() {
        val model = startWithOpenSocket()
        openChat()
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Live }
        passHeartbeat()
        // The request goes through the engine's own threads: wait for it to be logged.
        compose.awaitState { usersRequests().isNotEmpty() }
    }

    @Test
    fun `Leave on the open screen opens no socket and runs no presence poll`() {
        val model = startWithOpenSocket()
        openChat()
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Live }
        compose.onNodeWithText(ChatJoinTexts.LEAVE).performClick()
        compose.awaitText(ChatJoinTexts.JOIN)
        compose.awaitState { leaveRequests().size == 1 }
        compose.waitForIdle()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        passHeartbeat()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        assertEquals(0, usersRequests().size)
        // The lines on the screen stay.
        compose.onNodeWithText("Hello knitters").assertExists()
    }

    @Test
    fun `a leave that was not tapped on the screen leaves it quiet too`() {
        val model = startWithOpenSocket()
        openChat()
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Live }
        // The notification's Leave action and the 8 h expiry end in the same membership call.
        scope.launch { model.chatMembership.leave() }
        compose.awaitText(ChatJoinTexts.JOIN)
        compose.awaitState { leaveRequests().size == 1 }
        compose.waitForIdle()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        passHeartbeat()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        assertEquals(0, usersRequests().size)
    }

    @Test
    fun `a recreation of the activity after a leave keeps the screen quiet`() {
        val restoration = StateRestorationTester(compose)
        val model = startWithOpenSocket(restoration)
        openChat()
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Live }
        compose.onNodeWithText(ChatJoinTexts.LEAVE).performClick()
        compose.awaitText(ChatJoinTexts.JOIN)
        compose.awaitState { leaveRequests().size == 1 }
        compose.waitForIdle()
        restoration.emulateSavedInstanceStateRestore()
        compose.awaitText(ChatJoinTexts.JOIN)
        compose.waitForIdle()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        passHeartbeat()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        assertEquals(0, usersRequests().size)
    }

    @Test
    fun `Leave withdraws the shared feed and the screen does not open a socket in its place`() {
        val model = start(joined = room())
        val feed = TestFeed(NAV_CHAT_ID)
        model.chatRoomHolder.publish(feed)
        openChat()
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Live }
        compose.onNodeWithText(ChatJoinTexts.LEAVE).performClick()
        compose.awaitText(ChatJoinTexts.JOIN)
        model.chatRoomHolder.withdraw(feed)
        compose.waitForIdle()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
    }

    @Test
    fun `Leave while the screen waits for the service stays quiet after the wait ends`() {
        val model = startWithOpenSocket()
        model.chatRoomHolder.setServiceExpected(true)
        openChat()
        compose.waitForIdle()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        compose.onNodeWithText(ChatJoinTexts.LEAVE).performClick()
        compose.awaitText(ChatJoinTexts.JOIN)
        compose.awaitState { leaveRequests().size == 1 }
        // The leave stops the service, so the flag drops.
        model.chatRoomHolder.setServiceExpected(false)
        compose.waitForIdle()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        assertEquals(0, connects.get())
        passHeartbeat()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        assertEquals(0, usersRequests().size)
    }

    @Test
    fun `a leave by the service before the screen reads the store opens no socket at all`() {
        val model = startWithOpenSocket()
        val feed = TestFeed(NAV_CHAT_ID)
        model.chatRoomHolder.publish(feed)
        openChat()
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Live }
        // The notification's Leave in the real order: the service's own membership leaves, and
        // the service withdraws the feed and drops the flag, before the screen's membership
        // reads the store again (it still shows the room as joined).
        val serviceSide = ChatMembership(
            model.joinedChats,
            {},
            onRoomLeft = model.chatRoomHolder::roomLeft,
        )
        scope.launch { serviceSide.leave() }
        compose.awaitState { model.chatRoomHolder.lastLeft.value != null }
        model.chatRoomHolder.withdraw(feed)
        model.chatRoomHolder.setServiceExpected(false)
        compose.waitForIdle()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        assertEquals(0, connects.get())
        passHeartbeat()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        assertEquals(0, usersRequests().size)
        assertEquals(0, connects.get())
    }

    @Test
    fun `a refused start that arrives in two compositions is not a leave`() {
        val model = start(joined = room())
        model.chatRoomHolder.setServiceExpected(true)
        openChat()
        compose.waitForIdle()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
        // The flag drops first and a frame is drawn: the screen goes live for a room whose store
        // still says joined.
        model.chatRoomHolder.setServiceExpected(false)
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Connecting }
        // Then the cleared room arrives (no leave was made: nothing was ever connected).
        model.joinedChats.room = null
        scope.launch { model.chatMembership.refresh() }
        compose.awaitText(ChatJoinTexts.JOIN)
        compose.waitForIdle()
        assertEquals(ChatLiveStatus.Connecting, model.chat.liveStatus.value)
    }

    @Test
    fun `Join after Leave on the same screen opens the shared feed again`() {
        val model = start(joined = room())
        model.chatRoomHolder.setServiceExpected(false)
        openChat()
        compose.onNodeWithText(ChatJoinTexts.LEAVE).performClick()
        compose.awaitText(ChatJoinTexts.JOIN)
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Off }
        compose.onNodeWithText(ChatJoinTexts.JOIN).performClick()
        compose.awaitText(ChatJoinTexts.LEAVE)
        val feed = TestFeed(NAV_CHAT_ID)
        model.chatRoomHolder.publish(feed)
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Live }
        feed.pushed.tryEmit(frame(60, "sam", "Hello after rejoin"))
        compose.awaitText("Hello after rejoin")
    }

    @Test
    fun `a refused Join after Leave keeps the screen quiet`() {
        val model = start(joined = room(), permission = { false })
        model.chatRoomHolder.setServiceExpected(false)
        openChat()
        compose.onNodeWithText(ChatJoinTexts.LEAVE).performClick()
        compose.awaitText(ChatJoinTexts.JOIN)
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Off }
        compose.onNodeWithText(ChatJoinTexts.JOIN).performClick()
        compose.awaitText(ChatJoinTexts.PERMISSION_REFUSED)
        compose.waitForIdle()
        assertEquals(ChatLiveStatus.Off, model.chat.liveStatus.value)
    }

    @Test
    fun `opening the screen again after a leave goes live for the room that is not joined`() {
        val model = start(joined = room())
        model.chatRoomHolder.setServiceExpected(false)
        openChat()
        compose.onNodeWithText(ChatJoinTexts.LEAVE).performClick()
        compose.awaitText(ChatJoinTexts.JOIN)
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Off }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.awaitDescription("Group chat")
        openChat()
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Connecting }
    }

    @Test
    fun `opening a room that is not joined goes live`() {
        val model = start()
        openChat()
        compose.awaitState { model.chat.liveStatus.value == ChatLiveStatus.Connecting }
    }
}
