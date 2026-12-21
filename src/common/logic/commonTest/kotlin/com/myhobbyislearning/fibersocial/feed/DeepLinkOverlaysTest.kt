package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.messages.MessagesViewModel
import com.myhobbyislearning.fibersocial.projects.ProjectLink
import com.myhobbyislearning.fibersocial.projects.ProjectPageState
import com.myhobbyislearning.fibersocial.projects.ProjectPageViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class DeepLinkOverlaysTest {

    private val lace = Group(id = GroupId(1L), name = "Lace Knitters", permalink = "lace-knitters", forumId = ForumId(11L))

    @Test
    fun `closes an open group preview so a notification tap is not swallowed`() = runTest(UnconfinedTestDispatcher()) {
        // UI-F2: the preview's early return sits above the topic and event ones.
        val client = routingApiClient { """{"topics":[],"paginator":{"page":1,"page_count":1}}""" }
        val preview = GroupPreviewViewModel(FeedRepository(client, messagesEnabled = true), this)
        val messages = MessagesViewModel(client, this)
        preview.open(lace)
        coroutineContext[Job]!!.children.toList().forEach { it.join() }
        assertIs<GroupPreviewState.Loaded>(preview.state.value)

        closeOverlaysForDeepLink(preview, messages, ProjectPageViewModel(client, this))

        assertIs<GroupPreviewState.Hidden>(preview.state.value)
        assertNull(messages.openThread.value)
    }

    @Test
    fun `closes every stacked project page so a notification tap is not covered`() = runTest(UnconfinedTestDispatcher()) {
        val client = suspendableRoutingApiClient { url ->
            val name = url.encodedPath.substringAfterLast('/').removeSuffix(".json")
            if (url.encodedPath.endsWith("/comments.json")) """{"comments":[]}"""
            else """{"project":{"id":1,"name":"$name","permalink":"$name"}}"""
        }
        val preview = GroupPreviewViewModel(FeedRepository(client, messagesEnabled = true), this)
        val messages = MessagesViewModel(client, this)
        val projectPage = ProjectPageViewModel(client, this)
        projectPage.open(ProjectLink(Username("yarnie"), "a"))
        coroutineContext[Job]!!.children.toList().forEach { it.join() }
        projectPage.open(ProjectLink(Username("yarnie"), "b"))
        coroutineContext[Job]!!.children.toList().forEach { it.join() }

        closeOverlaysForDeepLink(preview, messages, projectPage)

        assertIs<ProjectPageState.Hidden>(projectPage.state.value)
        projectPage.dismiss()
        assertIs<ProjectPageState.Hidden>(projectPage.state.value)
    }
}
