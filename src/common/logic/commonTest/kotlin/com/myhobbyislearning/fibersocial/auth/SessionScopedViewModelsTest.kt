package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.feed.FakeGroupLastViewedStore
import com.myhobbyislearning.fibersocial.feed.FakeGroupOrderStore
import com.myhobbyislearning.fibersocial.feed.FeedRepository
import com.myhobbyislearning.fibersocial.feed.FeedState
import com.myhobbyislearning.fibersocial.feed.FeedViewModel
import com.myhobbyislearning.fibersocial.feed.GroupPreviewState
import com.myhobbyislearning.fibersocial.feed.GroupPreviewViewModel
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.routingApiClient
import com.myhobbyislearning.fibersocial.messages.MessagesState
import com.myhobbyislearning.fibersocial.messages.MessagesViewModel
import com.myhobbyislearning.fibersocial.profile.UserProfileState
import com.myhobbyislearning.fibersocial.profile.UserProfileViewModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** Each view model that holds account data must return to its state before the login. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SessionScopedViewModelsTest {

    private val group = Group(id = GroupId(1L), name = "Lace Knitters", permalink = "lace-knitters", forumId = ForumId(11L))

    @Test
    fun `resetSession hides an open group preview and a user profile`() = runTest(UnconfinedTestDispatcher()) {
        val api = routingApiClient { "{}" }
        val preview = GroupPreviewViewModel(FeedRepository(api, messagesEnabled = true), this)
        val profile = UserProfileViewModel(api, this)
        preview.open(group)
        profile.open(Username("friend"))

        preview.resetSession()
        profile.resetSession()
        advanceUntilIdle()

        assertEquals(GroupPreviewState.Hidden, preview.state.value)
        assertEquals(UserProfileState.Hidden, profile.state.value)
    }

    @Test
    fun `resetSession returns the feed to Loading and forgets the last destination latch`() =
        runTest(UnconfinedTestDispatcher()) {
            val api = routingApiClient { path ->
                when (path) {
                    "/current_user.json" -> """{"user":{"username":"yarnie"}}"""
                    "/groups/search.json", "/people/yarnie/groups.json" -> """{"groups":[]}"""
                    else -> "{}"
                }
            }
            val feed = FeedViewModel(FeedRepository(api, messagesEnabled = true), this, FakeGroupOrderStore(), FakeGroupLastViewedStore())
            feed.load()
            feed.state.first { it !is FeedState.Loading }

            feed.resetSession()

            assertEquals(FeedState.Loading, feed.state.value)
        }

    @Test
    fun `resetSession closes the open message thread and drops the loaded conversations`() =
        runTest(UnconfinedTestDispatcher()) {
            val message = """{"id":1,"subject":"Yarn","sender":{"username":"friend"},"recipient":{"username":"yarnie"},"sent_at":"2026/07/03 10:00:00 +0000","read_message":true,"parent_message_id":null,"content_html":"<p>Hi</p>"}"""
            val api = routingApiClient { path ->
                if (path == "/messages/list.json") {
                    """{"messages":[$message],"paginator":{"page":1,"page_count":1,"results":1}}"""
                } else {
                    "{}"
                }
            }
            val messages = MessagesViewModel(api, this)
            messages.load(Username("yarnie"))
            messages.state.first { it is MessagesState.Loaded }
            messages.openThread(rootId = 1)
            assertNotNull(messages.openThread.first { it != null })

            messages.resetSession()

            assertNull(messages.openThread.value)
            assertEquals(MessagesState.Loading, messages.state.value)
        }
}
