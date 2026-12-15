package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.messages.MessagesViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class DeepLinkOverlaysTest {

    private val lace = Group(id = 1L, name = "Lace Knitters", permalink = "lace-knitters", forumId = 11L)

    @Test
    fun `closes an open group preview so a notification tap is not swallowed`() = runTest(UnconfinedTestDispatcher()) {
        // UI-F2: the preview's early return sits above the topic and event ones.
        val client = routingApiClient { """{"topics":[],"paginator":{"page":1,"page_count":1}}""" }
        val preview = GroupPreviewViewModel(FeedRepository(client), this)
        val messages = MessagesViewModel(client, this)
        preview.open(lace)
        coroutineContext[Job]!!.children.toList().forEach { it.join() }
        assertIs<GroupPreviewState.Loaded>(preview.state.value)

        closeOverlaysForDeepLink(preview, messages)

        assertIs<GroupPreviewState.Hidden>(preview.state.value)
        assertNull(messages.openThread.value)
    }
}
