package com.myhobbyislearning.fibersocial.feed

import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.ui.ChoiceGroup
import com.myhobbyislearning.fibersocial.ui.UiStrings
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Top edge of a node in root coordinates, for asserting the vertical order of drawer rows. */
private fun SemanticsNodeInteraction.topInRoot(): Float = fetchSemanticsNode().positionInRoot.y

private fun SemanticsNodeInteraction.customActionLabels(): List<String> =
    fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }

private fun SemanticsNodeInteraction.customAction(label: String) =
    fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty().first { it.label == label }

@RunWith(RobolectricTestRunner::class)
// The default Robolectric screen is ~320x336dp. Since #347 pinned "Posts"/"Groups"
// above the scrolling list, that leaves only ~174dp of pull area — and M3
// pull-to-refresh's 0.5x drag multiplier plus touch slop drops a full-height swipe
// just below the 80dp trigger threshold, so the gesture tests fail for want of screen
// rather than for want of a working drawer. A real phone's drawer is several times
// taller; this qualifier makes the test viewport representative of one.
@Config(qualifiers = "w360dp-h800dp")
class GroupDrawerTest {
    // The feature flags follow DebugFlags, which each app seeds at startup; a unit test is a debug build.
    @Before
    fun debugBuildOn() = DebugFlags.initDebugBuild(true)

    @After
    fun debugBuildOff() = DebugFlags.initDebugBuild(false)

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val user = RavelryUser(username = Username("knitwit"))

    @Test
    fun `moveItem moves forward, backward, and ignores invalid indices`() {
        val list = listOf("a", "b", "c")
        assertEquals(listOf("b", "c", "a"), moveItem(list, 0, 2))
        assertEquals(listOf("c", "a", "b"), moveItem(list, 2, 0))
        assertEquals(list, moveItem(list, 1, 1))
        assertEquals(list, moveItem(list, -1, 2))
        assertEquals(list, moveItem(list, 0, 3))
    }

    @Test
    fun `scrollbarThumb tracks the first visible index and hides when nothing scrolls`() {
        assertEquals(null, scrollbarThumb(total = 0, visible = 0, firstVisibleIndex = 0))
        assertEquals(null, scrollbarThumb(total = 5, visible = 5, firstVisibleIndex = 0))
        assertEquals(0.5f to 0f, scrollbarThumb(total = 10, visible = 5, firstVisibleIndex = 0))
        assertEquals(0.5f to 0.6f, scrollbarThumb(total = 10, visible = 5, firstVisibleIndex = 3))
        assertEquals(0.5f to 1f, scrollbarThumb(total = 10, visible = 5, firstVisibleIndex = 9))
    }

    @Test
    fun `profile footer shows username and opens settings on click`() {
        var settingsClicks = 0
        compose.setContent {
            GroupDrawer(
                groups = emptyList(),
                selectedGroup = null,
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = { settingsClicks++ },
            )
        }
        compose.onNodeWithText("knitwit").assertIsDisplayed()
        compose.onNodeWithText("knitwit").performClick()
        compose.runOnIdle { assertEquals(1, settingsClicks) }
    }

    @Test
    fun `my posts row sits above the groups and invokes its callback`() {
        var myPostsClicks = 0
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                myPostsSelected = false,
                onMyPostsSelected = { myPostsClicks++ },
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }
        compose.onNodeWithText("Posts").assertIsDisplayed()
        compose.onNodeWithText("Posts").performClick()
        compose.runOnIdle { assertEquals(1, myPostsClicks) }
    }

    /**
     * Issue #369: Messages is a peer destination of Posts, not a group, so it sits between the
     * Posts row and the Groups section header.
     */
    @Test
    fun `messages row sits between posts and groups and invokes its callback`() {
        var messagesClicks = 0
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                onMessagesSelected = { messagesClicks++ },
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }

        compose.onNodeWithText("Messages").assertIsDisplayed()

        // Vertical order, not just presence: Messages between Posts and Groups is the whole
        // point of the row's placement, and all three would still "display" if it moved.
        val postsY = compose.onNodeWithText("Posts").topInRoot()
        val messagesY = compose.onNodeWithText("Messages").topInRoot()
        val groupsY = compose.onNodeWithText("Groups").topInRoot()
        assertTrue(postsY < messagesY, "Messages ($messagesY) should sit below Posts ($postsY)")
        assertTrue(messagesY < groupsY, "Messages ($messagesY) should sit above Groups ($groupsY)")

        compose.onNodeWithText("Messages").performClick()
        compose.runOnIdle { assertEquals(1, messagesClicks) }
    }

    /**
     * The selected pill is the only thing telling the user which destination they're on, and
     * `messagesSelected`/`myPostsSelected` are independent booleans — nothing in the drawer
     * stops both painting selected at once. FeedScreen keeps them mutually exclusive
     * (`myPostsSelected = showingMyPosts && !showingMessages`), but that lives a thousand
     * lines away in a composable with no test harness, so assert the drawer's half here:
     * given the flags FeedScreen intends to pass, exactly one row reads as selected.
     */
    @Test
    fun `selecting messages paints its row selected and leaves posts unselected`() {
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = null,
                messagesSelected = true,
                myPostsSelected = false,
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }

        compose.onNodeWithText("Messages").assertIsSelected()
        compose.onNodeWithText("Posts").assertIsNotSelected()
    }

    /**
     * Issue #347: unselected NavigationDrawerItems paint no pill, so the nav rows read as flat
     * text on the sheet. The dividers are what make them look like a tappable navigation
     * cluster — assert they render so the treatment can't be dropped silently. Issue #369 added
     * a third row (Messages) and with it a third rule; the tags name the row each rule sits
     * above so a future destination doesn't force a renumbering.
     */
    @Test
    fun `each nav row has a rule above it and Groups has none below`() {
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }

        // A rule above each row, and deliberately none below "Groups" — it heads the
        // group list beneath it, so a line there would cut it off from its own children.
        compose.onNodeWithTag("DrawerNavDividerAbovePosts").assertIsDisplayed()
        compose.onNodeWithTag("DrawerNavDividerAboveMessages").assertIsDisplayed()
        compose.onNodeWithTag("DrawerNavDividerAboveGroups").assertIsDisplayed()
        compose.onNodeWithTag("DrawerNavDividerBelowGroups").assertDoesNotExist()
        compose.onNodeWithText("Posts").assertIsDisplayed()
        compose.onNodeWithText("Messages").assertIsDisplayed()
        compose.onNodeWithText("Groups").assertIsDisplayed()
    }

    @Test
    fun `Groups header is a plain label - clicking it leaves the group rows visible`() {
        // Issue #364: the collapse toggle the header used to carry was removed as visual
        // clutter, so tapping "Groups" must not fold the list (and no chevron renders).
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }

        compose.onNodeWithText("Groups").performClick()

        compose.onNodeWithText(twoGroups[0].name).assertIsDisplayed()
        compose.onNodeWithText(twoGroups[1].name).assertIsDisplayed()
        compose.onNodeWithText("Find groups").assertIsDisplayed()
        // Still "Edit", not "Done": the header tap must not have toggled reorder mode
        // either — the only live control in the header row is the badge's own button.
        compose.onNodeWithText("Edit").assertIsDisplayed()
        compose.onNodeWithText("Done").assertDoesNotExist()
        compose.onNodeWithContentDescription("Collapse your groups").assertDoesNotExist()
        compose.onNodeWithContentDescription("Expand your groups").assertDoesNotExist()
    }

    @Test
    fun `Groups header is a heading with no tab role and no click action`() {
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }

        val header = compose.onNodeWithText("Groups").fetchSemanticsNode().config
        assertTrue(header.contains(SemanticsProperties.Heading), "Groups must be marked as a heading")
        // The old NavigationDrawerItem(onClick = {}) announced as a tab and was a dead focus stop.
        assertEquals(null, header.getOrNull(SemanticsProperties.Role))
        assertEquals(null, header.getOrNull(SemanticsActions.OnClick))
        // The label starts where the Posts and Messages labels start.
        assertEquals(
            compose.onNodeWithText("Posts", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left,
            compose.onNodeWithText("Groups", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left,
        )
        // The Edit button beside it is still a reachable button.
        val edit = compose.onNodeWithText("Edit").fetchSemanticsNode().config
        assertEquals(Role.Button, edit.getOrNull(SemanticsProperties.Role))
        assertTrue(edit.contains(SemanticsActions.OnClick))
    }

    @Test
    fun `Edit and Done end 36dp from the drawer edge as they did in the old badge slot`() {
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }
        // The drawer fills the test window, so the root's right edge is the drawer edge.
        val width = compose.onRoot().fetchSemanticsNode().boundsInRoot.right
        val expected = width - with(compose.density) { 36.dp.toPx() }
        assertEquals(expected, compose.onNodeWithText("Edit").fetchSemanticsNode().boundsInRoot.right)
        compose.onNodeWithText("Edit").performClick()
        assertEquals(expected, compose.onNodeWithText("Done").fetchSemanticsNode().boundsInRoot.right)
    }

    @Test
    fun `events badge is a button that names the count and the group`() {
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = mapOf(GroupId(1L) to 3, GroupId(2L) to 1),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }
        val many = compose.onNodeWithContentDescription("3 upcoming events in KAL Hub").fetchSemanticsNode().config
        assertEquals(Role.Button, many.getOrNull(SemanticsProperties.Role))
        assertTrue(many.contains(SemanticsActions.OnClick))
        compose.onNodeWithContentDescription("1 upcoming event in Sock Society").assertExists()
    }

    @Test
    fun `reorder rows offer move up and move down except at the edges`() {
        setReorderableDrawer {}
        // Outside edit mode the list is locked, so no actions.
        assertEquals(emptyList(), compose.onNodeWithText("KAL Hub").customActionLabels())
        compose.onNodeWithText("Edit").performClick()
        assertEquals(listOf("Move down"), compose.onNodeWithText("KAL Hub").customActionLabels())
        assertEquals(listOf("Move up"), compose.onNodeWithText("Sock Society").customActionLabels())
    }

    @Test
    fun `move down action reorders the rows and persists like a drag`() {
        val committed = mutableListOf<List<Long>>()
        setReorderableDrawer { committed += it.map { g -> g.id.value } }
        compose.onNodeWithText("Edit").performClick()
        compose.runOnIdle { compose.onNodeWithText("KAL Hub").customAction("Move down").action() }
        compose.waitForIdle()
        // The same single commit a drag makes at drop.
        assertEquals(listOf(listOf(2L, 1L)), committed)
        assertTrue(compose.onNodeWithText("Sock Society").topInRoot() < compose.onNodeWithText("KAL Hub").topInRoot())
        // The moved row now sits at the bottom: its Move down is gone and Move up appears.
        assertEquals(listOf("Move up"), compose.onNodeWithText("KAL Hub").customActionLabels())
        compose.runOnIdle { compose.onNodeWithText("KAL Hub").customAction("Move up").action() }
        compose.waitForIdle()
        assertEquals(listOf(listOf(2L, 1L), listOf(1L, 2L)), committed)
    }

    @Test
    fun `find groups row invokes onFindGroups`() {
        var found = 0
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
                onFindGroups = { found++ },
            )
        }
        compose.onNodeWithText("Find groups").performClick()
        compose.runOnIdle { assertEquals(1, found) }
    }

    @Test
    fun `drawer lists groups in the given order with no All Groups entry`() {
        // Issue #97: the synthetic All Groups row is gone; the list order is the
        // caller's (stored) order, verbatim.
        val groups = listOf(
            Group(id = GroupId(2L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L)),
            Group(id = GroupId(1L), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42L)),
        )
        var selected: Group? = null
        compose.setContent {
            GroupDrawer(
                groups = groups,
                selectedGroup = groups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = { selected = it },
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }
        compose.runOnIdle {
            assertEquals(
                0,
                compose.onAllNodes(hasText("All Groups")).fetchSemanticsNodes().size,
            )
        }
        val positions: List<Float> = groups.map { group ->
            compose.onNodeWithText(group.name).fetchSemanticsNode()
                .positionInRoot.y
        }
        compose.runOnIdle { assertEquals(positions, positions.sorted()) }

        compose.onNodeWithText("KAL Hub").performClick()
        compose.runOnIdle { assertEquals(GroupId(1L), selected?.id) }
    }

    // Unread indicators (unread dots) — the dot's semantics label; counted in the
    // unmerged tree since NavigationDrawerItem merges its icon into the row node.
    private fun unreadDotCount(): Int =
        compose.onAllNodes(
            androidx.compose.ui.test.hasContentDescription("Unread posts"),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().size

    @Test
    fun `only the group whose forum has unread shows a dot`() {
        compose.setContent {
            GroupDrawer(
                groups = twoGroups, // KAL Hub forumId 42, Sock Society forumId 43
                selectedGroup = twoGroups.first(),
                unreadGroupForumIds = setOf(42L).map(::ForumId).toSet(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }
        compose.runOnIdle { assertEquals(1, unreadDotCount()) }
    }

    @Test
    fun `no unread dots when nothing is unread`() {
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }
        compose.runOnIdle { assertEquals(0, unreadDotCount()) }
    }

    @Test
    fun `Posts shows an unread dot when its posts have unread replies`() {
        compose.setContent {
            GroupDrawer(
                groups = emptyList(),
                selectedGroup = null,
                myPostsHasUnread = true,
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }
        compose.runOnIdle { assertEquals(1, unreadDotCount()) }
    }

    @Test
    fun `Messages shows an unread dot when the inbox has unread mail`() {
        // Issue #372. Same dot treatment as the Posts row, but derived from Ravelry's own
        // per-message read flag rather than a locally stored last-viewed time.
        compose.setContent {
            GroupDrawer(
                groups = emptyList(),
                selectedGroup = null,
                messagesHasUnread = true,
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }
        compose.runOnIdle { assertEquals(1, unreadDotCount()) }
    }

    @Test
    fun `Messages shows no unread dot when the inbox is clear`() {
        compose.setContent {
            GroupDrawer(
                groups = emptyList(),
                selectedGroup = null,
                messagesHasUnread = false,
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }
        compose.runOnIdle { assertEquals(0, unreadDotCount()) }
    }

    private val twoGroups = listOf(
        Group(id = GroupId(1L), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42L)),
        Group(id = GroupId(2L), name = "Sock Society", permalink = "sock", forumId = ForumId(43L)),
    )

    private fun setReorderableDrawer(onReorder: (List<Group>) -> Unit) {
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
                onReorder = onReorder,
            )
        }
    }

    @Test
    fun `in reorder mode a long-press drag over the next row commits the new order`() {
        var reordered: List<Group>? = null
        setReorderableDrawer { reordered = it }
        compose.onNodeWithText("Edit").performClick()
        val rowHeight = compose.onNodeWithText("KAL Hub").fetchSemanticsNode().size.height
        compose.onNodeWithText("KAL Hub").performTouchInput {
            down(center)
            // Hold past the long-press timeout so the drag (not a click) starts.
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(0f, rowHeight * 0.75f))
            moveBy(Offset(0f, rowHeight * 0.5f))
            up()
        }
        compose.runOnIdle {
            assertEquals(listOf(GroupId(2L), GroupId(1L)), reordered?.map { it.id })
        }
    }

    // Rows of a long list that scroll off screen are detached, but their semantics stayed
    // subscribed to the working order. A swap then recalculated the semantics of those
    // detached rows too, and Material 3 threw "visitAncestors called on an unattached
    // node": the app crashed while the user reordered groups.
    @Test
    fun `a drag after scrolling a long group list does not crash and commits the order`() {
        val manyGroups = (1L..25L).map {
            Group(id = GroupId(it), name = "Made-up group $it", permalink = "made-up-$it", forumId = ForumId(100L + it))
        }
        var reordered: List<Group>? = null
        compose.setContent {
            // Feed the committed order back in, as FeedHome does through the view model.
            var groups by remember { mutableStateOf(manyGroups) }
            GroupDrawer(
                groups = groups,
                selectedGroup = groups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
                onReorder = { groups = it; reordered = it },
            )
        }
        compose.onNodeWithText("Edit").performClick()
        // Scroll to the end and back: the rows that leave the screen are detached.
        compose.onNodeWithTag("GroupList").performScrollToIndex(manyGroups.lastIndex)
        compose.onNodeWithTag("GroupList").performScrollToIndex(0)
        val rowHeight = compose.onNodeWithText("Made-up group 1").fetchSemanticsNode().size.height
        compose.onNodeWithContentDescription("Reorder Made-up group 1", useUnmergedTree = true)
            .performTouchInput {
                down(center)
                // The first ~touch-slop px are consumed by drag detection, so the row moves
                // 1.5 rows minus the slop. That lands between the first-swap threshold
                // (0.5 row: the dragged row must cover the neighbour's midpoint, margin
                // about 1 row) and the second-swap threshold (1.5 rows, margin = the
                // touch slop), so exactly one swap happens.
                repeat(10) { moveBy(Offset(0f, rowHeight * 0.15f)) }
                up()
            }
        compose.runOnIdle {
            val expected = listOf(GroupId(2L), GroupId(1L)) + manyGroups.drop(2).map { it.id }
            assertEquals(expected, reordered?.map { it.id })
        }
        // Scroll down again and rearrange at the end of the list, as a user with many
        // groups does: the rows at the top are now the detached ones.
        compose.onNodeWithTag("GroupList").performScrollToIndex(manyGroups.lastIndex)
        compose.onNodeWithContentDescription("Reorder Made-up group 25", useUnmergedTree = true)
            .performTouchInput {
                down(center)
                repeat(10) { moveBy(Offset(0f, -rowHeight * 0.15f)) }
                up()
            }
        compose.runOnIdle {
            val expected = listOf(GroupId(2L), GroupId(1L)) + manyGroups.drop(2).dropLast(2).map { it.id } +
                listOf(GroupId(25L), GroupId(24L))
            assertEquals(expected, reordered?.map { it.id })
        }
    }

    // LazyListState keeps the key of its first visible item in place when the data changes.
    // When the dragged row was the first visible row, each swap scrolled the list under it
    // instead of moving the row: the row stayed at the top of the list, away from the
    // finger, and the user dragged on past more rows than they meant to.
    @Test
    fun `dragging the first visible row moves it with the finger and does not scroll the list`() {
        val manyGroups = (1L..25L).map {
            Group(id = GroupId(it), name = "Made-up group $it", permalink = "made-up-$it", forumId = ForumId(100L + it))
        }
        var reordered: List<Group>? = null
        lateinit var listState: LazyListState
        compose.setContent {
            var groups by remember { mutableStateOf(manyGroups) }
            // Row 3 is the first visible row with its top 20px under the list's top edge.
            listState = rememberLazyListState(initialFirstVisibleItemIndex = 3, initialFirstVisibleItemScrollOffset = 20)
            GroupDrawer(
                groups = groups,
                selectedGroup = groups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
                onReorder = { groups = it; reordered = it },
                listState = listState,
            )
        }
        compose.onNodeWithText("Edit").performClick()
        compose.runOnIdle { assertEquals(3, listState.firstVisibleItemIndex) }
        val rowHeight = compose.onNodeWithText("Made-up group 4").fetchSemanticsNode().size.height
        // The handle, not the row: the row's semantics sit outside the layer that moves
        // the row with the finger, so only the handle's position shows where the row is drawn.
        val handle = compose.onNodeWithContentDescription("Reorder Made-up group 4", useUnmergedTree = true)
        val startTop = handle.topInRoot()
        handle.performTouchInput {
            down(center)
            // The touch slop goes to drag detection. The rest moves the row 0.6 of a row down.
            moveBy(Offset(0f, viewConfiguration.touchSlop))
            repeat(6) { moveBy(Offset(0f, rowHeight * 0.1f)) }
        }
        // Hold the finger still for some frames.
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle {
            assertEquals(3, listState.firstVisibleItemIndex, "first visible ${listState.firstVisibleItemIndex}")
        }
        // A tiny move after the hold must not start another swap (the burst). This guards the
        // held-finger path, which the index-3 assertion above does not cover on its own.
        handle.performTouchInput { moveBy(Offset(0f, 0.5f)) }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle {
            assertEquals(3, listState.firstVisibleItemIndex, "first visible ${listState.firstVisibleItemIndex}")
        }
        val heldTop = handle.topInRoot()
        assertTrue(
            kotlin.math.abs(heldTop - (startTop + rowHeight * 0.6f)) < rowHeight * 0.25f,
            "the row is at $heldTop, the finger moved it from $startTop by ${rowHeight * 0.6f}",
        )
        handle.performTouchInput { up() }
        compose.runOnIdle {
            val expected = manyGroups.take(3).map { it.id } + listOf(GroupId(5L), GroupId(4L)) +
                manyGroups.drop(5).map { it.id }
            assertEquals(expected, reordered?.map { it.id })
        }
    }

    @Test
    fun `the drag handle drags immediately, without a long press`() {
        var reordered: List<Group>? = null
        setReorderableDrawer { reordered = it }
        compose.onNodeWithText("Edit").performClick()
        val rowHeight = compose.onNodeWithText("KAL Hub").fetchSemanticsNode().size.height
        // Unmerged tree: the row merges descendant semantics, so the merged match would
        // be the whole row and the touch would land at the row's center, not the handle.
        compose.onNodeWithContentDescription("Reorder KAL Hub", useUnmergedTree = true)
            .performTouchInput {
                down(center)
                // The first ~touch-slop px are consumed by drag detection.
                repeat(10) { moveBy(Offset(0f, rowHeight * 0.15f)) }
                up()
            }
        compose.runOnIdle {
            assertEquals(listOf(GroupId(2L), GroupId(1L)), reordered?.map { it.id })
        }
    }

    @Test
    fun `outside reorder mode the list is locked and shows no handles`() {
        var reordered: List<Group>? = null
        setReorderableDrawer { reordered = it }
        compose.runOnIdle {
            assertEquals(
                0,
                compose.onAllNodes(
                    androidx.compose.ui.test.hasContentDescription("Reorder KAL Hub"),
                ).fetchSemanticsNodes().size,
            )
        }
        val rowHeight = compose.onNodeWithText("KAL Hub").fetchSemanticsNode().size.height
        compose.onNodeWithText("KAL Hub").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(0f, rowHeight * 0.75f))
            moveBy(Offset(0f, rowHeight * 0.5f))
            up()
        }
        compose.runOnIdle { assertEquals(null, reordered) }
    }

    @Test
    fun `row taps are disabled while reordering and Done re-enables them`() {
        var selected: Group? = null
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = { selected = it },
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Sock Society").performClick()
        compose.runOnIdle { assertEquals(null, selected) }

        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Sock Society").performClick()
        compose.runOnIdle { assertEquals(GroupId(2L), selected?.id) }
    }

    @Test
    fun `edit mode swaps the events badge for a leave control, restored on Done`() {
        var clicked: Group? = null
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = mapOf(GroupId(1L) to 3),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = { clicked = it },
                onSettingsClick = {},
            )
        }
        // In edit mode the events badge yields the trailing slot to the leave control (#231).
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithContentDescription("3 upcoming events in KAL Hub").assertDoesNotExist()

        // Done restores the events badge, clickable again.
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithContentDescription("3 upcoming events in KAL Hub").performClick()
        compose.runOnIdle { assertEquals(GroupId(1L), clicked?.id) }
    }

    @Test
    fun `leaving a group from edit mode confirms then invokes onLeaveGroup`() {
        var left: Group? = null
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
                onLeaveGroup = { left = it },
            )
        }
        compose.onNodeWithText("Edit").performClick()
        // Tap the first group's leave control, then confirm.
        compose.onNodeWithContentDescription("Leave KAL Hub", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Leave").performClick()
        compose.runOnIdle { assertEquals(GroupId(1L), left?.id) }
    }

    @Test
    fun `the leave dialog spins while leaving and auto-dismisses when it completes`() {
        // The VM sets leavingGroupId when the leave starts and clears it when done; drive
        // that transition to exercise the spinner + auto-dismiss (issue #231).
        var leavingGroupId by mutableStateOf<GroupId?>(null)
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
                onLeaveGroup = { leavingGroupId = it.id },
                leavingGroupId = leavingGroupId,
            )
        }
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithContentDescription("Leave KAL Hub", useUnmergedTree = true).performClick()
        // Confirming flips leavingGroupId → the dialog turns into a spinner; the confirm/cancel
        // buttons disappear so it can't be dismissed mid-leave.
        compose.onNodeWithText("Leave").performClick()
        compose.onNodeWithText("Leaving KAL Hub…").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertDoesNotExist()

        // When the leave completes (leavingGroupId cleared), the dialog auto-dismisses.
        leavingGroupId = null
        compose.waitForIdle()
        compose.onNodeWithText("Leaving KAL Hub…").assertDoesNotExist()
        compose.onNodeWithText("Leave KAL Hub?").assertDoesNotExist()
    }

    @Test
    fun `a failed leave keeps the dialog open with the error and a Retry, instead of silently dismissing`() {
        // Issue #263: leaveError previously wasn't surfaced at all, so a non-session
        // failure looked identical to success — the dialog auto-dismissed either way.
        var leavingGroupId by mutableStateOf<GroupId?>(null)
        var leaveError by mutableStateOf<String?>(null)
        var attempts = 0
        var acknowledged = false
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
                onLeaveGroup = {
                    attempts++
                    leavingGroupId = it.id
                },
                leavingGroupId = leavingGroupId,
                leaveError = leaveError,
                onAcknowledgeLeaveError = { acknowledged = true; leaveError = null },
            )
        }
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithContentDescription("Leave KAL Hub", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Leave").performClick()

        // The leave finishes, but with an error rather than success.
        leavingGroupId = null
        leaveError = "Couldn't leave the group"
        compose.waitForIdle()

        // The dialog stays open showing the error — it does NOT silently dismiss.
        compose.onNodeWithText("Leave KAL Hub?").assertIsDisplayed()
        compose.onNodeWithText("Couldn't leave the group").assertIsDisplayed()

        // Retry re-invokes onLeaveGroup for the same group.
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(2, attempts) }
    }

    @Test
    fun `canceling a leave dialog with an error acknowledges it`() {
        var leaveError by mutableStateOf<String?>("Couldn't leave the group")
        var acknowledged = false
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
                leaveError = leaveError,
                onAcknowledgeLeaveError = { acknowledged = true },
            )
        }
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithContentDescription("Leave KAL Hub", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Couldn't leave the group").assertIsDisplayed()

        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(true, acknowledged) }
        compose.onNodeWithText("Leave KAL Hub?").assertDoesNotExist()
    }

    @Test
    fun `opening the leave dialog for a different group acknowledges a stale error first`() {
        // Regression: leaveError lives on the ViewModel (outlives GroupDrawer being torn
        // down, e.g. by a deep link forcing the drawer closed while an error was showing),
        // but pendingLeave is drawer-local and always starts fresh. Without clearing
        // leaveError when a NEW group's dialog opens, a stale error left over from a
        // previous group's unresolved dialog would show up immediately for this group,
        // even though nothing has been attempted for it yet.
        var leaveError by mutableStateOf<String?>("Couldn't leave the group")
        var acknowledged = false
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
                leaveError = leaveError,
                onAcknowledgeLeaveError = { acknowledged = true; leaveError = null },
            )
        }
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithContentDescription("Leave Sock Society", useUnmergedTree = true).performClick()

        compose.runOnIdle { assertEquals(true, acknowledged) }
        compose.onNodeWithText("Leave Sock Society?").assertIsDisplayed()
        compose.onNodeWithText("Couldn't leave the group").assertDoesNotExist()
        compose.onNodeWithText("You'll stop seeing this group's topics. You can re-join it from Ravelry.")
            .assertIsDisplayed()
    }

    @Test
    fun `swiping down over the group list invokes onRefresh`() {
        // Issue #246: joining a group elsewhere left no way to refresh the drawer's list
        // short of leaving and re-entering the app. Pull-to-refresh matches every other
        // interactable list/drawer in the app (feed, events, topic detail) rather than a
        // one-off icon button.
        var refreshes = 0
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
                onRefresh = { refreshes++ },
            )
        }
        compose.onNodeWithTag("GroupList").performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertEquals(1, refreshes)
    }

    @Test
    fun `the group list stays visible and interactive while a refresh is in flight`() {
        var refreshing by mutableStateOf(false)
        var selected: Group? = null
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = { selected = it },
                onGroupEventsClick = {},
                onSettingsClick = {},
                isRefreshing = refreshing,
                onRefresh = { refreshing = true },
            )
        }
        compose.onNodeWithText("KAL Hub").assertIsDisplayed()
        refreshing = true
        compose.waitForIdle()
        compose.onNodeWithText("KAL Hub").assertIsDisplayed()
        compose.onNodeWithText("Sock Society").performClick()
        compose.runOnIdle { assertEquals(GroupId(2L), selected?.id) }
    }

    @Test
    fun `pull-to-refresh is disabled during reorder mode`() {
        // A refresh mid-drag flips state away from Loaded, which makes reorderGroups()
        // silently no-op and drop the in-progress reorder — suppress the gesture instead.
        var refreshes = 0
        compose.setContent {
            GroupDrawer(
                groups = twoGroups,
                selectedGroup = twoGroups.first(),
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
                onRefresh = { refreshes++ },
            )
        }
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithTag("GroupList").performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertEquals(0, refreshes)

        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithTag("GroupList").performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertEquals(1, refreshes)
    }

    @Test
    fun `footer falls back to Account label when user is not loaded yet`() {
        compose.setContent {
            GroupDrawer(
                groups = emptyList(),
                selectedGroup = null,
                eventCounts = emptyMap(),
                user = null,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }
        compose.onNodeWithText("Account").assertIsDisplayed()
    }

    // ---- Sort and unread only (issue #779) ----

    private val viewGroups = listOf(
        Group(id = GroupId(1L), name = "Mohair", permalink = "m", forumId = ForumId(41L)),
        Group(id = GroupId(2L), name = "apple", permalink = "a", forumId = ForumId(42L)),
        Group(id = GroupId(3L), name = "Zebra", permalink = "z", forumId = ForumId(43L)),
    )

    private fun setViewDrawer(
        sort: String? = null,
        show: String? = null,
        unread: Set<ForumId> = setOf(ForumId(43L)),
        selected: Group? = viewGroups.first(),
        onChoice: (ChoiceGroup, String) -> Unit = { _, _ -> },
    ) {
        compose.setContent {
            GroupDrawer(
                groups = viewGroups,
                selectedGroup = selected,
                unreadGroupForumIds = unread,
                drawerSort = sort,
                drawerShow = show,
                onDrawerChoice = onChoice,
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
            )
        }
    }

    private fun rowOrder(vararg names: String) =
        names.sortedBy { compose.onNodeWithText(it).topInRoot() }

    @Test
    fun `the default view lists the groups in custom order and Edit works`() {
        setViewDrawer()

        assertEquals(listOf("Mohair", "apple", "Zebra"), rowOrder("Zebra", "apple", "Mohair"))
        compose.onNodeWithText("Edit").assertIsEnabled()
        compose.onNodeWithTag("DrawerEditNote").assertDoesNotExist()
        compose.onNodeWithTag("DrawerChips").assertDoesNotExist()
    }

    @Test
    fun `name order lists by name and Edit says why it is off`() {
        setViewDrawer(sort = "name")

        assertEquals(listOf("apple", "Mohair", "Zebra"), rowOrder("Zebra", "apple", "Mohair"))
        compose.onNodeWithText("Edit").assertIsNotEnabled()
        compose.onNodeWithText(UiStrings.EDIT_CUSTOM_ORDER_ONLY).assertIsDisplayed()
    }

    @Test
    fun `new activity first puts the groups with a dot first`() {
        setViewDrawer(sort = "activity")

        assertEquals(listOf("Zebra", "Mohair", "apple"), rowOrder("Zebra", "apple", "Mohair"))
    }

    @Test
    fun `unread only lists the groups with a dot and the selected group`() {
        setViewDrawer(show = "unread")

        compose.onNodeWithText("Zebra").assertIsDisplayed()
        compose.onNodeWithText("Mohair").assertIsDisplayed()
        compose.onNodeWithText("apple").assertDoesNotExist()
        compose.onNodeWithText("Edit").assertIsNotEnabled()
    }

    @Test
    fun `unread only with no dot and no selected group says there is nothing`() {
        setViewDrawer(show = "unread", unread = emptySet(), selected = null)

        compose.onNodeWithText(UiStrings.NO_GROUPS_WITH_ACTIVITY).assertIsDisplayed()
    }

    @Test
    fun `the filter icon opens the sheet and a choice reports its group and id`() {
        val chosen = mutableListOf<Pair<String, String>>()
        setViewDrawer { group, id -> chosen += group.id to id }

        compose.onNodeWithTag("DrawerFilterButton").performClick()
        compose.onNodeWithText(UiStrings.NAME_AZ).performClick()
        compose.onNodeWithText(UiStrings.UNREAD_ONLY).performClick()

        compose.runOnIdle { assertEquals(listOf("sort" to "name", "show" to "unread"), chosen) }
    }

    @Test
    fun `a chip names the active view and clears it to the default`() {
        val chosen = mutableListOf<Pair<String, String>>()
        setViewDrawer(sort = "name", show = "unread") { group, id -> chosen += group.id to id }

        compose.onNodeWithContentDescription("${UiStrings.CLEAR} ${UiStrings.NAME_AZ}").performClick()
        compose.onNodeWithContentDescription("${UiStrings.CLEAR} ${UiStrings.UNREAD_ONLY}").performClick()

        compose.runOnIdle { assertEquals(listOf("sort" to "custom", "show" to "all"), chosen) }
    }

    @Test
    fun `the chip of new activity first is short so it is not cut`() {
        val chosen = mutableListOf<Pair<String, String>>()
        setViewDrawer(sort = "activity") { group, id -> chosen += group.id to id }

        compose.onNodeWithText(UiStrings.NEW_ACTIVITY_CHIP).assertIsDisplayed()
        compose.onNodeWithContentDescription("${UiStrings.CLEAR} ${UiStrings.NEW_ACTIVITY_CHIP}").performClick()

        compose.runOnIdle { assertEquals(listOf("sort" to "custom"), chosen) }
    }

    @Test
    fun `the filter icon is off while editing and Edit stays on to finish`() {
        setViewDrawer()

        compose.onNodeWithText("Edit").performClick()

        compose.onNodeWithTag("DrawerFilterButton").assertIsNotEnabled()
        compose.onNodeWithText("Done").assertIsEnabled()
    }

    // The drawer with a sort the test can change while it is shown, like a saved choice that
    // arrives after Edit was tapped.
    private fun setSwitchableDrawer(sort: androidx.compose.runtime.MutableState<String?>, onReorder: (List<Group>) -> Unit) {
        compose.setContent {
            GroupDrawer(
                groups = viewGroups,
                selectedGroup = viewGroups.first(),
                drawerSort = sort.value,
                eventCounts = emptyMap(),
                user = user,
                onGroupSelected = {},
                onGroupEventsClick = {},
                onSettingsClick = {},
                onReorder = onReorder,
            )
        }
    }

    private fun handleCount(name: String) = compose.onAllNodes(
        androidx.compose.ui.test.hasContentDescription("Reorder $name"),
        useUnmergedTree = true,
    ).fetchSemanticsNodes().size

    @Test
    fun `edit mode ends when the sort changes to a view and no move can reach the custom order`() {
        val sort = mutableStateOf<String?>(null)
        val reordered = mutableListOf<List<Group>>()
        setSwitchableDrawer(sort) { reordered += it }
        compose.onNodeWithText("Edit").performClick()
        compose.runOnIdle {
            assertEquals(1, handleCount("Mohair"))
            assertEquals(listOf("Move down"), compose.onNodeWithText("Mohair").customActionLabels())
        }

        sort.value = "name"
        compose.waitForIdle()

        compose.onNodeWithText("Edit").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(0, handleCount("Mohair"))
            assertEquals(emptyList(), compose.onNodeWithText("Mohair").customActionLabels())
            assertEquals(emptyList(), reordered)
        }
        // Back to custom order: the drawer does not come back in edit mode.
        sort.value = null
        compose.waitForIdle()
        compose.onNodeWithText("Edit").assertIsEnabled()
        compose.runOnIdle { assertEquals(0, handleCount("Mohair")) }
    }

    @Test
    fun `a drag after switching from name back to custom commits the custom order with the move`() {
        val sort = mutableStateOf<String?>("name")
        var reordered: List<Group>? = null
        setSwitchableDrawer(sort) { reordered = it }
        sort.value = null
        compose.waitForIdle()
        compose.onNodeWithText("Edit").performClick()
        val rowHeight = compose.onNodeWithText("Mohair").fetchSemanticsNode().size.height

        compose.onNodeWithContentDescription("Reorder Mohair", useUnmergedTree = true)
            .performTouchInput {
                down(center)
                repeat(8) { moveBy(Offset(0f, rowHeight * 0.12f)) }
                up()
            }

        compose.runOnIdle {
            assertEquals(listOf(GroupId(2L), GroupId(1L), GroupId(3L)), reordered?.map { it.id })
        }
    }
}
