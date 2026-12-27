package com.myhobbyislearning.fibersocial.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** One choice in a [ChoiceGroup]: a stable [id] for state and storage, and its visible [label]. */
internal data class ChoiceOption(val id: String, val label: String)

/**
 * A single-choice section of the filter-and-sort sheet (for example "Sort" or "Show").
 * [defaultId] is the choice that means "nothing applied": it never gets a chip, and a chip's
 * clear button selects it again. Both ids must name an entry of [options].
 */
internal data class ChoiceGroup(
    val title: String,
    val options: List<ChoiceOption>,
    val selectedId: String,
    val defaultId: String,
) {
    init {
        require(options.any { it.id == selectedId }) { "selectedId is not one of the options" }
        require(options.any { it.id == defaultId }) { "defaultId is not one of the options" }
    }

    /** The selected option when it is not the default, else null. */
    val activeOption: ChoiceOption?
        get() = if (selectedId == defaultId) null else options.first { it.id == selectedId }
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
        get() = if (isActive) {
            "${UiStrings.FILTER_AND_SORT}: ${activeChoices.joinToString { it.option.label }}. " +
                "Tap to change."
        } else {
            "${UiStrings.FILTER_AND_SORT}. Tap to change."
        }
}

/** An applied non-default [option] and the [group] it belongs to. */
internal data class ActiveChoice(val option: ChoiceOption, val group: ChoiceGroup)

/**
 * The filter-and-sort bottom sheet (issue #779): one radio group per section, so TalkBack
 * announces each choice with its position and selected state. Choosing applies at once
 * ([onSelect] gets the group's title and the option id); the sheet stays open until the
 * person dismisses it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilterSortSheet(
    state: FilterSortState,
    onSelect: (group: ChoiceGroup, optionId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        FilterSortSheetContent(state, onSelect)
    }
}

/** The sheet's sections, apart from its window, so a test can draw them in the main window. */
@Composable
internal fun FilterSortSheetContent(
    state: FilterSortState,
    onSelect: (group: ChoiceGroup, optionId: String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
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
                        selected = option.id == group.selectedId,
                        onClick = { onSelect(option.id) },
                        role = Role.RadioButton,
                    ),
            ) {
                // The row carries the click and the role; the button only draws the state.
                RadioButton(selected = option.id == group.selectedId, onClick = null)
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
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(active, key = { it.group.title }) { choice ->
            InputChip(
                selected = true,
                onClick = { onClear(choice.group, choice.group.defaultId) },
                label = { Text(choice.option.label) },
                trailingIcon = { Icon(Icons.Default.Close, contentDescription = null) },
                // Merged into one node: the label and the clear action read as one control.
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Clear ${choice.option.label}" },
            )
        }
    }
}
