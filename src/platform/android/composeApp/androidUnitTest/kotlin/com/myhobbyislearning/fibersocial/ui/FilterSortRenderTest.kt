package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.myhobbyislearning.fibersocial.feed.FeedTopBar
import com.myhobbyislearning.fibersocial.feed.feedFilterSort
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.myPostsFilterSort
import com.myhobbyislearning.fibersocial.settings.ThemeMode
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
            val state = feedFilterSort(showUnreadOnly = unread)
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
            show = feedFilterSort(showUnreadOnly = true).show,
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
            val state = if (before) feedFilterSort(false) else myPostsFilterSort(false, sort)
            FeedTopBar(title = "Posts", selectedGroup = null, onOpenDrawer = {}, filterSort = state)
            FilterSortChips(state, onClear = { _, _ -> })
        }
    }

    private fun myPostsSheet(sort: String?, before: Boolean) = @Composable {
        FilterSortSheetContent(
            if (before) feedFilterSort(false) else myPostsFilterSort(false, sort),
        ) { _, _ -> }
    }

    @Test fun `my posts bar before`() = render("myposts-bar-before", ThemeMode.LIGHT, myPostsBar(null, true))
    @Test fun `my posts bar after default`() = render("myposts-bar-after-default", ThemeMode.LIGHT, myPostsBar(null, false))
    @Test fun `my posts bar after started`() = render("myposts-bar-after-started", ThemeMode.LIGHT, myPostsBar("started", false))
    @Test fun `my posts bar after started dark`() = render("myposts-bar-after-started-dark", ThemeMode.DARK, myPostsBar("started", false))
    @Test fun `my posts sheet before`() = render("myposts-sheet-before", ThemeMode.LIGHT, myPostsSheet(null, true))
    @Test fun `my posts sheet after`() = render("myposts-sheet-after", ThemeMode.LIGHT, myPostsSheet("started_oldest", false))
    @Test fun `my posts sheet after dark`() = render("myposts-sheet-after-dark", ThemeMode.DARK, myPostsSheet("started_oldest", false))
}
