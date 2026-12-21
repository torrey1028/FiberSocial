package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.myhobbyislearning.fibersocial.events.AttendButton
import com.myhobbyislearning.fibersocial.feed.GroupDrawer
import com.myhobbyislearning.fibersocial.feed.GroupEventsBadge
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.Username
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Older phones often run a large system font or a small, low-density display. Text in sp then
 * outgrows fixed-dp containers. These tests set the font scale and check that the group letter
 * stays inside its tile and the calendar icon stays inside its button (issue: old Android UI).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 28, 30, 32], qualifiers = "w320dp-h640dp-ldpi")
class FontScaleFitTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun group(name: String) =
        Group(id = GroupId(10), name = name, permalink = "g", forumId = ForumId(42), badgeUrl = null)

    private fun withScale(scale: Float, content: @Composable () -> Unit) {
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, scale)) {
                MaterialTheme { content() }
            }
        }
    }

    private fun inside(inner: DpRect, outer: DpRect) =
        inner.left >= outer.left && inner.top >= outer.top &&
            inner.right <= outer.right && inner.bottom <= outer.bottom

    private fun monogramFits(scale: Float, size: Int, name: String) {
        withScale(scale) { GroupBadge(group(name), size = size.dp) }
        val tile = compose.onNodeWithTag("GroupBadgeMonogram").getBoundsInRoot()
        // The Text node's own bounds are clamped to the tile, so read the text style that was
        // laid out. Legacy graphics mode has no real font metrics, so compare the font size
        // and line height (resolved with the font scale) instead of measured glyph pixels.
        val node = compose.onNodeWithText(monogramOf(name)).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        val input = results.single().layoutInput
        val fontSize = with(input.density) { input.style.fontSize.toDp() }
        val lineHeight = with(input.density) {
            if (input.style.lineHeight.isSpecified) input.style.lineHeight.toDp() else fontSize
        }
        assertTrue(
            "font $fontSize / line $lineHeight does not fit tile ${tile.width}x${tile.height} at scale $scale",
            fontSize <= tile.width && lineHeight <= tile.height,
        )
    }

    @Test fun `monogram fits a 28dp tile at 1_3`() = monogramFits(1.3f, 28, "Example Fiber")
    @Test fun `monogram fits a 28dp tile at 2_0`() = monogramFits(2.0f, 28, "Example Fiber")
    @Test fun `monogram fits a 40dp tile at 2_0`() = monogramFits(2.0f, 40, "Example Fiber")
    @Test fun `emoji monogram fits a 28dp tile at 2_0`() = monogramFits(2.0f, 28, "🧶 Yarn")

    // Android's font scaling is nonlinear and pixels round (ldpi), so 18sp is less than
    // 18 * scale dp at large scales. Half of the linear growth is a safe bound: a fixed
    // 18dp icon (18.67dp after rounding) stays below it at 1.3 and 2.0.
    private fun minGrownIcon(scale: Float) = 18.dp + 18.dp * ((scale - 1f) * 0.5f)

    /**
     * The icon is sized in sp, so it grows with [scale]. Read the Icon node from
     * the unmerged tree (the clickable Row merges it away otherwise) and compare it with the
     * merged Row that holds it. A fixed 18dp icon fails the size check at scale 2.0.
     */
    private fun badgeIconFits(scale: Float) {
        withScale(scale) { GroupEventsBadge(count = 3, groupName = "KAL Hub", onClick = {}) }
        val icon = compose.onNodeWithTag("EventsBadgeIcon", useUnmergedTree = true)
            .getBoundsInRoot()
        val row = compose.onNode(hasClickAction()).getBoundsInRoot()
        assertTrue("icon $icon outside badge $row at scale $scale", inside(icon, row))
        assertTrue(
            "icon height ${icon.height} does not grow with the text at scale $scale",
            icon.height >= minGrownIcon(scale),
        )
    }

    @Test fun `calendar icon stays in its badge at 1_3`() = badgeIconFits(1.3f)
    @Test fun `calendar icon stays in its badge at 2_0`() = badgeIconFits(2.0f)

    @Test fun `going check icon is 18dp at 1_0`() {
        withScale(1.0f) { AttendButton(attending = true, onClick = {}) }
        val icon = compose.onNodeWithTag("GoingCheck", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("check icon ${icon.height} is not 18dp at scale 1.0", kotlin.math.abs(icon.height.value - 18f) < 1f)
    }

    @Test fun `going check icon grows with the text at 2_0`() {
        withScale(2.0f) { AttendButton(attending = true, onClick = {}) }
        compose.onNodeWithText("Going").assertExists()
        val icon = compose.onNodeWithTag("GoingCheck", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("check icon ${icon.height} did not grow at scale 2.0", icon.height >= minGrownIcon(2.0f))
    }

    /**
     * The drawer's Groups header must grow with the text: a fixed 56dp row clips the Edit
     * button once its label and padding need more. The button must fit inside the header.
     */
    private fun groupsHeaderFits(scale: Float) {
        withScale(scale) {
            GroupDrawer(
                groups = listOf(group("KAL Hub")),
                selectedGroup = null,
                eventCounts = emptyMap(),
                user = RavelryUser(username = Username("knitwit")),
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }
        val header = compose.onNodeWithTag("GroupsHeader").getBoundsInRoot()
        val edit = compose.onNodeWithText("Edit").getBoundsInRoot()
        assertTrue("Edit $edit outside header $header at scale $scale", inside(edit, header))
    }

    @Test fun `Groups header holds the Edit button at 1_0`() = groupsHeaderFits(1.0f)
    @Test fun `Groups header holds the Edit button at 2_0`() = groupsHeaderFits(2.0f)
    @Test fun `Groups header grows past 56dp at 3_0`() {
        groupsHeaderFits(3.0f)
        assertTrue(compose.onNodeWithTag("GroupsHeader").getBoundsInRoot().height > 56.dp)
    }
}
