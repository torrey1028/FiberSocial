package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.myhobbyislearning.fibersocial.feed.FeedTopBar
import com.myhobbyislearning.fibersocial.feed.groupFeedFilterSort
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.myPostsFilterSort
import com.myhobbyislearning.fibersocial.messages.Message
import com.myhobbyislearning.fibersocial.messages.MessageListView
import com.myhobbyislearning.fibersocial.messages.MessageThread
import com.myhobbyislearning.fibersocial.messages.MessagesFilter
import com.myhobbyislearning.fibersocial.messages.MessagesScreen
import com.myhobbyislearning.fibersocial.messages.MessagesState
import com.myhobbyislearning.fibersocial.messages.messagesFilterSort
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.settings.ThemeMode
import kotlin.time.Instant
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the feed top bar with its chip row, and the sheet's sections, to PNG files for the
 * images in a PR. Does nothing unless FIBERSOCIAL_RENDER_DIR is set. Run this class alone
 * (`--tests '*FilterSortRenderTest'`): native graphics hangs when mixed with other SDKs.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
class FilterSortRenderTest {

    companion object {
        // Checked once for the class, before the rule below launches an activity: without the
        // variable every test reports skipped and no activity starts.
        @BeforeClass
        @JvmStatic
        fun renderDirIsSet() = assumeTrue(System.getenv("FIBERSOCIAL_RENDER_DIR") != null)
    }

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val group =
        Group(id = GroupId(10), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42))

    private fun render(name: String, mode: ThemeMode, content: @Composable () -> Unit) {
        val dir = System.getenv("FIBERSOCIAL_RENDER_DIR") ?: return
        compose.setContent { FiberSocialTheme(mode) { Surface { content() } } }
        compose.waitForIdle()
        // captureToImage() waits for a PixelCopy that never completes under Robolectric here.
        val view = compose.activity.window.decorView
        val img = android.graphics.Bitmap.createBitmap(
            view.width.coerceAtLeast(1), view.height.coerceAtLeast(1),
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        view.draw(android.graphics.Canvas(img))
        File(dir).mkdirs()
        val bi = java.awt.image.BufferedImage(
            img.width, img.height, java.awt.image.BufferedImage.TYPE_INT_ARGB,
        )
        val px = IntArray(img.width * img.height)
        img.getPixels(px, 0, img.width, 0, 0, img.width, img.height)
        bi.setRGB(0, 0, img.width, img.height, px, 0, img.width)
        ImageIO.write(bi, "png", File(dir, "$name.png"))
    }

    private fun bar(unread: Boolean) = @Composable {
        Column {
            val state = groupFeedFilterSort(if (unread) "unread" else null, null)
            FeedTopBar(
                title = "KAL Hub", selectedGroup = group, onOpenDrawer = {}, filterSort = state,
            )
            FilterSortChips(state, onClear = { _, _ -> })
        }
    }

    private val sheet = @Composable {
        val state = FilterSortState(
            sort = ChoiceGroup(
                "sort", UiStrings.SORT,
                listOf(
                    ChoiceOption("a", UiStrings.NEWEST_ACTIVITY),
                    ChoiceOption("s", UiStrings.NEWEST_STARTED),
                ),
                selectedId = "a", defaultId = "a",
            ),
            show = groupFeedFilterSort("unread", null).show,
        )
        FilterSortSheetContent(state) { _, _ -> }
    }

    @Test fun `light bar`() = render("bar-light", ThemeMode.LIGHT, bar(true))
    @Test fun `dark bar`() = render("bar-dark", ThemeMode.DARK, bar(true))
    @Test fun `light bar default`() = render("bar-default-light", ThemeMode.LIGHT, bar(false))
    @Test fun `light sheet`() = render("sheet-light", ThemeMode.LIGHT, sheet)
    @Test fun `dark sheet`() = render("sheet-dark", ThemeMode.DARK, sheet)

    // My Posts (step 3): "before" is what main shows (a Show section only, no sort chip).
    private fun myPostsBar(sort: String?, before: Boolean) = @Composable {
        Column {
            val state = if (before) groupFeedFilterSort(null, null) else myPostsFilterSort(null, null, sort, listOf(group))
            FeedTopBar(title = "Posts", selectedGroup = null, onOpenDrawer = {}, filterSort = state)
            FilterSortChips(state, onClear = { _, _ -> })
        }
    }

    private fun myPostsSheet(sort: String?, before: Boolean) = @Composable {
        FilterSortSheetContent(
            if (before) groupFeedFilterSort(null, null) else myPostsFilterSort(null, null, sort, listOf(group)),
        ) { _, _ -> }
    }

    @Test fun `my posts bar before`() = render("myposts-bar-before", ThemeMode.LIGHT, myPostsBar(null, true))
    @Test fun `my posts bar after default`() = render("myposts-bar-after-default", ThemeMode.LIGHT, myPostsBar(null, false))
    @Test fun `my posts bar after started`() = render("myposts-bar-after-started", ThemeMode.LIGHT, myPostsBar("started", false))
    @Test fun `my posts bar after started dark`() = render("myposts-bar-after-started-dark", ThemeMode.DARK, myPostsBar("started", false))
    @Test fun `my posts sheet before`() = render("myposts-sheet-before", ThemeMode.LIGHT, myPostsSheet(null, true))
    @Test fun `my posts sheet after`() = render("myposts-sheet-after", ThemeMode.LIGHT, myPostsSheet("started_oldest", false))
    @Test fun `my posts sheet after dark`() = render("myposts-sheet-after-dark", ThemeMode.DARK, myPostsSheet("started_oldest", false))

    // Messages (step 4): "before" is main, which hides the filter icon on Messages.
    private val friend = RavelryUser(username = Username("friend"))

    private fun sock(id: Long, subject: String, unread: Boolean) = MessageThread(
        rootId = id,
        messages = listOf(
            Message(
                id = id, subject = subject, sender = friend,
                recipient = RavelryUser(username = Username("yarnie")),
                sentAt = Instant.parse("2026-07-03T10:00:00Z"), readMessage = !unread,
                contentHtml = "<p>Do you have any merino left?</p>",
            ),
        ),
        subject = subject, counterpart = friend, lastActivityAt = 1_780_000_000_000,
        hasUnread = unread,
    )

    private fun messagesScreen(
        filter: MessagesFilter?,
        threads: List<MessageThread>,
        sheet: Boolean = false,
    ) = @Composable {
        val state = filter?.let { messagesFilterSort(it, MessageListView.INBOX) }
        Column {
            FeedTopBar(
                title = "Messages", selectedGroup = null, onOpenDrawer = {},
                filterSort = state ?: FilterSortState(), showFilter = state != null,
            )
            if (state != null) FilterSortChips(state, onClear = { _, _ -> })
            if (sheet && state != null) {
                FilterSortSheetContent(state) { _, _ -> }
            } else {
                MessagesScreen(
                    state = MessagesState.Loaded(threads = threads),
                    onRefresh = {}, onRetry = {}, onLoadMore = {}, onThreadClick = {},
                    onViewChange = {}, filter = filter ?: MessagesFilter(),
                )
            }
        }
    }

    private val inboxThreads = listOf(
        sock(1, "Merino left?", unread = true), sock(2, "Sock pattern", unread = false),
    )
    private val unreadFilter = MessagesFilter(unreadOnly = true)
    private val searchFilter = MessagesFilter(searchText = "socks", query = "socks")

    @Test fun `messages before`() =
        render("messages-before", ThemeMode.LIGHT, messagesScreen(null, inboxThreads))
    @Test fun `messages default`() =
        render("messages-default", ThemeMode.LIGHT, messagesScreen(MessagesFilter(), inboxThreads))
    @Test fun `messages sheet`() = render(
        "messages-sheet-light", ThemeMode.LIGHT,
        messagesScreen(MessagesFilter(), inboxThreads, sheet = true),
    )
    @Test fun `messages sheet dark`() = render(
        "messages-sheet-dark", ThemeMode.DARK,
        messagesScreen(MessagesFilter(), inboxThreads, sheet = true),
    )
    @Test fun `messages sheet unread and search`() = render(
        "messages-sheet-active-light", ThemeMode.LIGHT,
        messagesScreen(MessagesFilter(true, "socks", "socks"), inboxThreads, sheet = true),
    )
    @Test fun `messages unread`() = render(
        "messages-unread-light", ThemeMode.LIGHT,
        messagesScreen(unreadFilter, inboxThreads.take(1)),
    )
    @Test fun `messages unread dark`() = render(
        "messages-unread-dark", ThemeMode.DARK, messagesScreen(unreadFilter, inboxThreads.take(1)),
    )
    @Test fun `messages unread none`() = render(
        "messages-unread-none-light", ThemeMode.LIGHT, messagesScreen(unreadFilter, emptyList()),
    )
    @Test fun `messages search`() = render(
        "messages-search-light", ThemeMode.LIGHT, messagesScreen(searchFilter, inboxThreads.drop(1)),
    )
    @Test fun `messages search dark`() = render(
        "messages-search-dark", ThemeMode.DARK, messagesScreen(searchFilter, inboxThreads.drop(1)),
    )
    @Test fun `messages unread and search`() = render(
        "messages-both-light", ThemeMode.LIGHT,
        messagesScreen(MessagesFilter(true, "socks", "socks"), inboxThreads.take(1)),
    )
}
