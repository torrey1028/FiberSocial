package com.myhobbyislearning.fibersocial.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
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
        title = UiStrings.SORT,
        options = listOf(
            ChoiceOption("activity", "Newest activity"),
            ChoiceOption("started", "Newest started"),
        ),
        selectedId = selected,
        defaultId = "activity",
    )

    private fun showGroup(selected: String = "all") = ChoiceGroup(
        title = UiStrings.SHOW,
        options = listOf(ChoiceOption("all", "All topics"), ChoiceOption("unread", "Unread only")),
        selectedId = selected,
        defaultId = "all",
    )

    private val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    @Test
    fun `the sheet lists both sections with every choice`() {
        compose.setContent {
            FilterSortSheet(FilterSortState(sortGroup(), showGroup()), { _, _ -> }, {})
        }

        compose.onNodeWithText("Sort").assertIsDisplayed()
        compose.onNodeWithText("Show").assertIsDisplayed()
        listOf("Newest activity", "Newest started", "All topics", "Unread only").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun `a section the screen does not pass is not shown`() {
        compose.setContent { FilterSortSheet(FilterSortState(show = showGroup()), { _, _ -> }, {}) }

        compose.onNodeWithText("Show").assertIsDisplayed()
        compose.onNodeWithText("Sort").assertDoesNotExist()
    }

    @Test
    fun `only the selected choice of each group is selected`() {
        compose.setContent {
            FilterSortSheet(FilterSortState(sortGroup("started"), showGroup("unread")), { _, _ -> }, {})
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
                { group, id -> picked += group.title to id },
                {},
            )
        }

        compose.onNodeWithText("Unread only").performClick()
        compose.onNodeWithText("Newest started").performClick()

        assertEquals(listOf("Show" to "unread", "Sort" to "started"), picked)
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
                { group, defaultId -> cleared += group.title to defaultId },
            )
        }

        compose.onNodeWithContentDescription("Clear Unread only").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear Newest started").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Clear Unread only").performClick()

        assertEquals(listOf("Show" to "all"), cleared)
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
    fun `a group rejects ids that are not among its options`() {
        assertFailsWith<IllegalArgumentException> { sortGroup(selected = "nope") }
        assertNull(sortGroup().activeOption)
    }
}
