package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The shared filter-and-sort sheet and chip row (issue #779). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h800dp")
class FilterSortSheetTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun sortGroup(selected: String = "activity") = ChoiceGroup(
        id = "sort",
        title = UiStrings.SORT,
        options = listOf(
            ChoiceOption("activity", UiStrings.NEWEST_ACTIVITY),
            ChoiceOption("started", UiStrings.NEWEST_STARTED),
        ),
        selectedId = selected,
        defaultId = "activity",
    )

    private fun showGroup(selected: String = "all") = ChoiceGroup(
        id = "show",
        title = UiStrings.SHOW,
        options = listOf(
            ChoiceOption("all", "All topics"),
            ChoiceOption("unread", UiStrings.UNREAD_ONLY),
        ),
        selectedId = selected,
        defaultId = "all",
    )

    private val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    @Test
    fun `the sheet lists both sections with every choice`() {
        compose.setContent {
            FilterSortSheet(FilterSortState(sortGroup(), showGroup()), { _, _ -> }, {})
        }

        compose.onNodeWithText("Sort by").assertIsDisplayed()
        compose.onNodeWithText("Show").assertIsDisplayed()
        listOf("Newest activity", "Newest started", "All topics", "Unread only").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun `a section the screen does not pass is not shown`() {
        compose.setContent { FilterSortSheet(FilterSortState(show = showGroup()), { _, _ -> }, {}) }

        compose.onNodeWithText("Show").assertIsDisplayed()
        compose.onNodeWithText("Sort by").assertDoesNotExist()
    }

    @Test
    fun `only the selected choice of each group is selected`() {
        compose.setContent {
            FilterSortSheet(
                FilterSortState(sortGroup("started"), showGroup("unread")),
                { _, _ -> },
                {},
            )
        }

        compose.onNodeWithText("Newest started").assertIsSelected()
        compose.onNodeWithText("Newest activity").assertIsNotSelected()
        compose.onNodeWithText("Unread only").assertIsSelected()
        compose.onNodeWithText("All topics").assertIsNotSelected()
    }

    @Test
    fun `tapping a choice reports its group and id`() {
        val picked = mutableListOf<Pair<String, String>>()
        compose.setContent {
            FilterSortSheet(
                FilterSortState(sortGroup(), showGroup()),
                { group, id -> picked += group.id to id },
                {},
            )
        }

        compose.onNodeWithText("Unread only").performClick()
        compose.onNodeWithText("Newest started").performClick()

        assertEquals(listOf("show" to "unread", "sort" to "started"), picked)
    }

    @Test
    fun `every choice is a radio button of at least 48 dp`() {
        compose.setContent {
            FilterSortSheet(FilterSortState(sortGroup(), showGroup()), { _, _ -> }, {})
        }

        listOf("Newest activity", "Newest started", "All topics", "Unread only").forEach { label ->
            // The text sits inside the selectable row; the merged row carries the role.
            compose.onNode(radio and hasText(label)).assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    fun `no chip shows while every choice is at its default`() {
        compose.setContent {
            FilterSortChips(FilterSortState(sortGroup(), showGroup()), { _, _ -> })
        }

        compose.onNodeWithText("Newest activity").assertDoesNotExist()
        compose.onNodeWithText("Unread only").assertDoesNotExist()
    }

    @Test
    fun `an active choice shows as a chip and one tap clears it to the default`() {
        val cleared = mutableListOf<Pair<String, String>>()
        compose.setContent {
            FilterSortChips(
                FilterSortState(sortGroup("started"), showGroup("unread")),
                { group, defaultId -> cleared += group.id to defaultId },
            )
        }

        compose.onNodeWithContentDescription("Clear Unread only").assertIsDisplayed()
        // The chip itself is shorter; Material reserves a 48 dp touch target around it.
        val chip = compose.onNodeWithContentDescription("Clear Newest started")
        chip.assertTouchHeightIsEqualTo(48.dp)
        assertTrue(chip.getUnclippedBoundsInRoot().height < 48.dp, "the chip draws shorter than its target")
        compose.onNodeWithContentDescription("Clear Unread only").performClick()

        assertEquals(listOf("show" to "all"), cleared)
    }

    @Test
    fun `the description names every active choice`() {
        assertEquals(
            "Filter and sort. Tap to change.",
            FilterSortState(sortGroup(), showGroup()).description,
        )
        assertEquals(
            "Filter and sort: Newest started, Unread only. Tap to change.",
            FilterSortState(sortGroup("started"), showGroup("unread")).description,
        )
    }

    @Test
    fun `a group rejects a default that is not among its options`() {
        assertFailsWith<IllegalArgumentException> { sortGroup().copy(defaultId = "nope") }
        assertNull(sortGroup().activeOption)
    }

    @Test
    fun `an unknown selected id falls back to the default`() {
        val group = sortGroup(selected = "removed-in-a-later-release")

        assertEquals("activity", group.currentId)
        assertNull(group.activeOption)
        compose.setContent {
            FilterSortSheet(FilterSortState(sort = group), { _, _ -> }, {})
        }
        compose.onNodeWithText("Newest activity").assertIsSelected()
        compose.onNodeWithText("Newest started").assertIsNotSelected()
    }

    @Test
    fun `a sheet with one section closes after a choice and one with two stays open`() {
        var dismissed = 0
        var one by mutableStateOf(true)
        compose.setContent {
            val state = if (one) FilterSortState(show = showGroup()) else {
                FilterSortState(sortGroup(), showGroup())
            }
            FilterSortSheet(state, { _, _ -> }, { dismissed++ })
        }

        // Hold the clock, so the slide-away does not finish inside the click.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Unread only").performClick()
        // The sheet slides away first, and only then tells the screen.
        assertEquals(0, dismissed)
        compose.onNodeWithText("Unread only").assertIsDisplayed()
        // A second tap during the slide does not close it twice.
        compose.onNodeWithText("Unread only").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitUntil { dismissed == 1 }
        compose.waitForIdle()
        assertEquals(1, dismissed)

        one = false
        compose.waitForIdle()
        compose.onNodeWithText("Unread only").performClick()
        compose.onNodeWithText("Newest started").performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun `a chip is a button that clears and not a checkbox`() {
        compose.setContent {
            FilterSortChips(FilterSortState(show = showGroup("unread")), { _, _ -> })
        }

        val chip = compose.onNodeWithContentDescription("Clear Unread only")
        chip.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        chip.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState))
        chip.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
    }
}
