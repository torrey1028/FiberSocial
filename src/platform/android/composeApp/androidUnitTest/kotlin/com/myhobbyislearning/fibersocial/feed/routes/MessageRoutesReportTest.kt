package com.myhobbyislearning.fibersocial.feed.routes

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.myhobbyislearning.fibersocial.feed.FakeFeedScreenModel
import com.myhobbyislearning.fibersocial.feed.awaitState
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.navTestApiClient
import com.myhobbyislearning.fibersocial.messages.MessagesState
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.moderation.ModerationViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The blocked list in memory only. */
private class MemoryBlockedUsers : BlockedUsersStore {
    override val blockedUsernames = MutableStateFlow<Set<Username>>(emptySet())
    override suspend fun load() = Unit
    override suspend fun block(username: Username) {
        blockedUsernames.value += username
    }
    override suspend fun unblock(username: Username) {
        blockedUsernames.value -= username
    }
}

/**
 * A conversation with "pal": message 7 arrived without a sender (Ravelry named nobody),
 * and message 9 is the signed-in user's reply to pal.
 */
private const val NO_SENDER_MESSAGES_JSON =
    """{"messages":[{"id":7,"subject":"Hello there",""" +
        """"recipient":{"id":42,"username":"yarnie"},"read_message":true,""" +
        """"content_html":"<p>Hi</p>"},""" +
        """{"id":9,"subject":"Re: Hello there","sender":{"id":42,"username":"yarnie"},""" +
        """"recipient":{"id":5,"username":"pal"},"read_message":true,""" +
        """"parent_message_id":7,"content_html":"<p>Hello</p>"}]}"""

/** Report's block option, as the open conversation wires it (MessageThreadRoute). */
@RunWith(RobolectricTestRunner::class)
class MessageRoutesReportTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `blocking from Report blocks the counterpart of a message without a sender`() {
        val api = navTestApiClient(messagesBody = { NO_SENDER_MESSAGES_JSON })
        val model = FakeFeedScreenModel(api, scope)
        val blocked = MemoryBlockedUsers()
        val moderation = ModerationViewModel(scope, blockedUsersStore = blocked)
        model.messages.load(Username("yarnie"))
        compose.awaitState { model.messages.state.value is MessagesState.Loaded }
        compose.runOnIdle { model.messages.openThread(7) }
        compose.awaitState { model.messages.openThread.value != null }
        val thread = model.messages.openThread.value!!.thread

        val report = openThreadActions(model, thread, moderation).report
        assertNotNull(report)
        assertEquals(7L, report!!.message.id)
        assertEquals(Username("pal"), report.sender)
        compose.runOnIdle { report.onBlockSender() }

        compose.awaitState { blocked.blockedUsernames.value == setOf(Username("pal")) }
        // A blocked person's conversation is hidden at once, so the open one closes.
        compose.awaitState { model.messages.openThread.value == null }
    }
}
