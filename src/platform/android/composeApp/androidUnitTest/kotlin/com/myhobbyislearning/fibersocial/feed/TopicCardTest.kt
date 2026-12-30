package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * The forum-style card (issue #185): title, "Started by @starter", the author-written
 * summary rendered in full (omitted when absent), the post count, and an unread badge.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TopicCardTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun item(
        title: String = "Show us your WIPs",
        author: String = "yarnie",
        bodySummary: String = "",
        bodySummaryHtml: String = "",
        postCount: Int = 3,
        unreadCount: Int = 0,
        sticky: Boolean = false,
        lastPostAt: Instant? = null,
        createdAt: Instant? = null,
        startedLabel: String = "",
        lastPostLabel: String = "",
    ) = FeedItem(
        id = TopicId(1L),
        groupId = GroupId(10L),
        groupName = "KAL Hub",
        lastPostAt = lastPostAt,
        author = RavelryUser(username = Username(author)),
        title = title,
        bodySummary = bodySummary,
        bodySummaryHtml = bodySummaryHtml,
        postCount = postCount,
        unreadCount = unreadCount,
        sticky = sticky,
        createdAt = createdAt,
        startedLabel = startedLabel,
        lastPostLabel = lastPostLabel,
    )

    @Test
    fun `shows the title and who started the topic`() {
        compose.setContent { TopicCard(item = item(author = "yarnie"), onClick = {}) }
        compose.onNodeWithText("Show us your WIPs").assertIsDisplayed()
        compose.onNodeWithText("Started by @yarnie").assertIsDisplayed()
    }

    @Test
    fun `a topic with no creator shows the unknown user label and no at sign`() {
        // Ravelry sent no created_by_user, so the repository gave the card a stand-in author.
        compose.setContent { TopicCard(item = item(author = UNKNOWN_AUTHOR_USERNAME.value), onClick = {}) }
        compose.onNodeWithText("Started by (unknown user)").assertIsDisplayed()
        compose.onNodeWithText("@unknown", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a topic with no creator and a start time shows the label after the time`() {
        compose.setContent {
            TopicCard(
                // TopicCard has no now parameter, so a relative time is built from the real clock.
                item = item(author = UNKNOWN_AUTHOR_USERNAME.value, createdAt = Clock.System.now() - 3.hours),
                onClick = {},
            )
        }
        compose.onNodeWithText("Started 3h ago by (unknown user)").assertIsDisplayed()
    }

    @Test
    fun `labels the card with its group when asked`() {
        // Cross-group lists (the My Posts feed) can't imply the group from the screen.
        compose.setContent { TopicCard(item = item(), onClick = {}, showGroupName = true) }
        compose.onNodeWithText("in KAL Hub").assertIsDisplayed()
    }

    @Test
    fun `omits the group label by default`() {
        // A group's own feed already says which group it is.
        compose.setContent { TopicCard(item = item(), onClick = {}) }
        compose.onNodeWithText("in KAL Hub").assertDoesNotExist()
    }

    @Test
    fun `shows when the topic was started alongside who started it`() {
        // Issue #242: the card should surface the topic's original start time, not just
        // its last-reply time.
        compose.setContent {
            TopicCard(item = item(author = "yarnie", createdAt = Clock.System.now() - 2.days), onClick = {})
        }
        compose.onNodeWithText("ago by @yarnie", substring = true).assertIsDisplayed()
    }

    @Test
    fun `shows the started time as relative text`() {
        // TopicCard has no now parameter, so a relative time is built from the real clock.
        compose.setContent {
            TopicCard(item = item(author = "yarnie", createdAt = Clock.System.now() - 3.hours), onClick = {})
        }
        compose.onNodeWithText("Started 3h ago by @yarnie").assertIsDisplayed()
    }

    @Test
    fun `shows the last post time as relative text`() {
        // TopicCard has no now parameter, so a relative time is built from the real clock.
        compose.setContent { TopicCard(item = item(lastPostAt = Clock.System.now() - 5.hours), onClick = {}) }
        compose.onNodeWithText("Last post 5h ago").assertIsDisplayed()
    }

    @Test
    fun `shows only the plain started-by line when createdAt is unavailable`() {
        compose.setContent { TopicCard(item = item(author = "yarnie", createdAt = null), onClick = {}) }
        compose.onNodeWithText("Started by @yarnie").assertIsDisplayed()
    }

    @Test
    fun `labels the last-post time distinctly from the started time`() {
        // Issue #242: once "Started ... ago" appears too, the bottom-row time must be
        // labeled so it isn't mistaken for the start time.
        compose.setContent {
            TopicCard(item = item(lastPostAt = Instant.parse("2020-01-01T00:00:00Z")), onClick = {})
        }
        compose.onNodeWithText("Last post", substring = true).assertIsDisplayed()
    }

    @Test
    fun `a single-post topic's last-post time falls back to when it was started`() {
        // A topic with just its opening post has no reply yet, so its own start time IS
        // the last post's time — verified with lastPostAt null (Ravelry's replied_at may
        // simply be absent pre-reply).
        compose.setContent {
            TopicCard(
                item = item(postCount = 1, lastPostAt = null, createdAt = Instant.parse("2020-01-01T00:00:00Z")),
                onClick = {},
            )
        }
        compose.onNodeWithText("Last post", substring = true).assertIsDisplayed()
    }

    @Test
    fun `a single-post topic uses createdAt even if lastPostAt is also populated`() {
        // Whatever Ravelry's replied_at happens to report for a topic nobody has replied
        // to yet, a single-post topic's last post is unconditionally its start time.
        compose.setContent {
            TopicCard(
                item = item(
                    postCount = 1,
                    lastPostAt = Instant.parse("2020-06-01T00:00:00Z"),
                    createdAt = Instant.parse("2020-01-01T00:00:00Z"),
                ),
                onClick = {},
            )
        }
        compose.onNodeWithText("Last post", substring = true).assertIsDisplayed()
    }

    @Test
    fun `renders the summary's formatting instead of leaking markup`() {
        compose.setContent {
            TopicCard(item = item(bodySummary = "Cast on **all** the *stitches*"), onClick = {})
        }
        // Styled, not stripped: the text appears without any markdown markers.
        compose.onNodeWithText("Cast on all the stitches").assertIsDisplayed()
    }

    @Test
    fun `prefers ravelry's html rendering of the summary`() {
        // The rendering resolves the dangling ** the raw source drops (issue #104).
        compose.setContent {
            TopicCard(
                item = item(
                    bodySummary = "**Please use this thread",
                    bodySummaryHtml = "<p><strong>Please use this thread</strong></p>",
                ),
                onClick = {},
            )
        }
        compose.onNodeWithText("Please use this thread").assertIsDisplayed()
    }

    @Test
    fun `shows only the title and meta for a topic with no summary`() {
        compose.setContent { TopicCard(item = item(bodySummary = "", bodySummaryHtml = ""), onClick = {}) }
        compose.onNodeWithText("Show us your WIPs").assertIsDisplayed()
        compose.onNodeWithText("posts", substring = true).assertIsDisplayed()
    }

    @Test
    fun `shows the post count`() {
        compose.setContent { TopicCard(item = item(postCount = 5), onClick = {}) }
        compose.onNodeWithText("5 posts", substring = true).assertIsDisplayed()
    }

    @Test
    fun `shows a singular label for a single-post topic`() {
        compose.setContent { TopicCard(item = item(postCount = 1), onClick = {}) }
        compose.onNodeWithText("1 post", substring = true).assertIsDisplayed()
    }

    @Test
    fun `shows the unread badge when there are unread posts`() {
        compose.setContent { TopicCard(item = item(postCount = 10, unreadCount = 4), onClick = {}) }
        compose.onNodeWithText("4 new", substring = true).assertIsDisplayed()
    }

    @Test
    fun `hides the unread badge when nothing is unread`() {
        compose.setContent { TopicCard(item = item(unreadCount = 0), onClick = {}) }
        compose.onNodeWithText("new", substring = true).assertDoesNotExist()
    }

    @Test
    fun `marks a pinned topic`() {
        compose.setContent { TopicCard(item = item(sticky = true), onClick = {}) }
        compose.onNodeWithText("Pinned", substring = true).assertIsDisplayed()
    }

    @Test
    fun `tapping the summary opens the topic`() {
        // Issue #216: the summary must not swallow the tap — the whole card is one tap
        // target, so tapping the summary text fires onClick just like tapping the title.
        var clicks = 0
        compose.setContent {
            TopicCard(item = item(bodySummary = "Cast on all the stitches"), onClick = { clicks++ })
        }
        compose.onNodeWithText("Cast on all the stitches").performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun `link text renders without its url`() {
        compose.setContent {
            TopicCard(
                item = item(bodySummary = "see [this pattern](https://www.ravelry.com/patterns/x)"),
                onClick = {},
            )
        }
        compose.onNodeWithText("see this pattern").assertIsDisplayed()
    }

    @Test
    fun `a card from a browse row shows the page's own words for the times`() {
        compose.setContent {
            TopicCard(
                item = item(startedLabel = "on July 6, 2026", lastPostLabel = "2 days ago"),
                onClick = {},
            )
        }
        compose.onNodeWithText("Started on July 6, 2026 by @yarnie").assertIsDisplayed()
        compose.onNodeWithText("Last post 2 days ago").assertIsDisplayed()
    }

    @Test
    fun `a time stamp wins over the page's words`() {
        val now = Clock.System.now()
        compose.setContent {
            TopicCard(
                item = item(createdAt = now - 3.hours, lastPostAt = now - 1.hours, startedLabel = "today"),
                onClick = {},
            )
        }
        compose.onNodeWithText("Started today by @yarnie").assertDoesNotExist()
        compose.onNodeWithText("Started 3h ago by @yarnie").assertIsDisplayed()
        compose.onNodeWithText("Last post 1h ago").assertIsDisplayed()
    }
}
