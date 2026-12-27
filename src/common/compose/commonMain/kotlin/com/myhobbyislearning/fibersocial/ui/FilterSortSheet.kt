package com.myhobbyislearning.fibersocial.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** One choice in a [ChoiceGroup]: a stable [id] for state and storage, and its visible [label]. */
internal data class ChoiceOption(val id: String, val label: String)

/**
 * A single-choice section of the filter-and-sort sheet (for example "Sort by" or "Show").
 * [id] names the section for keys, state and storage; the screen picks it and it must not
 * change with the wording of [title]. [defaultId] is the choice that means "nothing applied":
 * it never gets a chip, and a chip's clear button selects it again. [defaultId] must name an
 * entry of [options]. A [selectedId] that names none (for example a stored choice that a
 * later release removed) counts as [defaultId].
 */
internal data class ChoiceGroup(
    val id: String,
    val title: String,
    val options: List<ChoiceOption>,
    val selectedId: String,
    val defaultId: String,
) {
    init {
        require(options.any { it.id == defaultId }) { "defaultId is not one of the options" }
    }

    /** The id that counts as selected: [selectedId], or [defaultId] when no option has it. */
    val currentId: String
        get() = if (options.any { it.id == selectedId }) selectedId else defaultId

    /** The selected option when it is not the default, else null. */
    val activeOption: ChoiceOption?
        get() = if (currentId == defaultId) null else options.first { it.id == currentId }
}

/** What a screen passes in: the optional sections of the sheet. A null group is not shown. */
internal data class FilterSortState(
    val sort: ChoiceGroup? = null,
    val show: ChoiceGroup? = null,
) {
    /** The non-default choices, in display order: sort first, then show. */
    val activeChoices: List<ActiveChoice>
        get() = listOfNotNull(
            sort?.activeOption?.let { ActiveChoice(it, sort) },
            show?.activeOption?.let { ActiveChoice(it, show) },
        )

    val isActive: Boolean get() = activeChoices.isNotEmpty()

    /** Words for a screen reader: names every active choice, so state is not only a colour. */
    val description: String
        get() {
            val base = if (isActive) {
                "${UiStrings.FILTER_AND_SORT}: ${activeChoices.joinToString { it.option.label }}."
            } else {
                "${UiStrings.FILTER_AND_SORT}."
            }
            return "$base Tap to change."
        }
}

/** An applied non-default [option] and the [group] it belongs to. */
internal data class ActiveChoice(val option: ChoiceOption, val group: ChoiceGroup)

/**
 * The filter-and-sort bottom sheet (issue #779): one radio group per section, so TalkBack
 * announces each choice with its position and selected state. Choosing applies at once
 * ([onSelect] gets the [ChoiceGroup] and the option id). A sheet with one section closes
 * after a choice, like the menu it replaced; with two sections it stays open until the
 * person dismisses it, so both can be set in one visit. [onDismiss] runs once for a close
 * after a choice (a second tap during the slide does not run it again). It can also run for a
 * swipe or a tap outside, so it must be safe to call more than once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilterSortSheet(
    state: FilterSortState,
    onSelect: (group: ChoiceGroup, optionId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        val single = listOfNotNull(state.sort, state.show).size == 1
        FilterSortSheetContent(state) { group, optionId ->
            onSelect(group, optionId)
            // Slide the sheet away first, then tell the screen, so the close is animated.
            if (single && !closing) {
                closing = true
                scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
            }
        }
    }
}

/** The sheet's sections, apart from its window, so a test can draw them in the main window. */
@Composable
internal fun FilterSortSheetContent(
    state: FilterSortState,
    onSelect: (group: ChoiceGroup, optionId: String) -> Unit,
) {
    // Scrolls, so a large font or a short screen cannot clip the last choices; the inset
    // padding keeps the last row clear of the gesture bar.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        listOfNotNull(state.sort, state.show).forEach { group ->
            ChoiceSection(group = group, onSelect = { onSelect(group, it) })
        }
    }
}

@Composable
private fun ChoiceSection(group: ChoiceGroup, onSelect: (String) -> Unit) {
    Text(
        text = group.title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp).semantics { heading() },
    )
    Column(modifier = Modifier.selectableGroup()) {
        group.options.forEach { option ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(
                        selected = option.id == group.currentId,
                        onClick = { onSelect(option.id) },
                        role = Role.RadioButton,
                    ),
            ) {
                // The row carries the click and the role; the button only draws the state.
                RadioButton(selected = option.id == group.currentId, onClick = null)
                Text(option.label, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/**
 * A row of chips under the top bar, one per non-default choice in [state] (issue #779), so an
 * active filter or sort is never hidden. Tapping a chip clears it ([onClear] gets the group
 * and its default option id). Draws nothing when everything is at its default.
 */
@Composable
internal fun FilterSortChips(
    state: FilterSortState,
    onClear: (group: ChoiceGroup, defaultId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val active = state.activeChoices
    if (active.isEmpty()) return
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(active, key = { it.group.id }) { choice ->
            // A button that clears the choice, not a checkbox: AssistChip is not selectable.
            // Material reserves the 48 dp touch target around the 32 dp chip.
            AssistChip(
                onClick = { onClear(choice.group, choice.group.defaultId) },
                label = { Text(choice.option.label) },
                trailingIcon = { Icon(Icons.Default.Close, contentDescription = null) },
                // The chip's own clickable merges label and icon into one node; this only
                // sets the words a screen reader says for it.
                modifier = Modifier.semantics {
                    contentDescription = "${UiStrings.CLEAR} ${choice.option.label}"
                },
            )
        }
    }
}
