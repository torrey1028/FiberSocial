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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * The widest a choice chip grows; a longer label is cut with an ellipsis. Two chips of this
 * width and the 8 dp gap between them fill a 360 dp screen inside the row's 16 dp padding, so
 * two chips (for example "Unread in group" and a group with a long name) show their clear icons
 * without a swipe. With three chips the row scrolls.
 */
internal val CHIP_MAX_WIDTH = 160.dp

/**
 * One choice in a [ChoiceGroup]: a stable [id] for state and storage, and its visible [label].
 * The chip of an active choice shows [chipLabel], which is [label] unless a shorter one is given.
 */
internal data class ChoiceOption(val id: String, val label: String, val chipLabel: String = label)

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
    /** Words under the title that say what the section does, or null for none. */
    val note: String? = null,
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

/**
 * The text-search section of the sheet (issue #779). [text] is what the field shows as typed;
 * [query] is the search the list applies (the text trimmed, once typing paused), blank for
 * none. Only a non-blank [query] is an active choice, with its own chip.
 */
internal data class SearchSection(
    val title: String,
    val label: String,
    val text: String,
    val query: String,
    val note: String? = null,
)

/**
 * What a screen passes in: the optional sections of the sheet. A null section is not shown.
 * The text [search] comes last in the sheet.
 */
internal data class FilterSortState(
    val sort: ChoiceGroup? = null,
    val show: ChoiceGroup? = null,
    /** A third radio section, after [show]: which group's topics (My Posts). */
    val group: ChoiceGroup? = null,
    val search: SearchSection? = null,
) {
    /** The radio sections, in display order: sort, then show, then group. */
    val choiceGroups: List<ChoiceGroup> get() = listOfNotNull(sort, show, group)

    /** The non-default choices of the radio sections, in display order. */
    val activeChoices: List<ActiveChoice>
        get() = choiceGroups.mapNotNull { section -> section.activeOption?.let { ActiveChoice(it, section) } }

    /** The search in force, or null when there is none. */
    val activeQuery: String? get() = search?.query?.takeIf { it.isNotBlank() }

    val isActive: Boolean get() = activeChoices.isNotEmpty() || activeQuery != null

    /** Words for a screen reader: names every active choice, so state is not only a colour. */
    val description: String
        get() {
            val names = activeChoices.map { it.option.chipLabel } +
                listOfNotNull(activeQuery?.let { "${UiStrings.SEARCH}: $it" })
            val base = if (names.isNotEmpty()) {
                "${UiStrings.FILTER_AND_SORT}: ${names.joinToString()}."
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
 * after a choice, like the menu it replaced; with more sections it stays open until the
 * person dismisses it, so both can be set in one visit. [onDismiss] runs once for a close
 * after a choice (a second tap during the slide does not run it again). It can also run for a
 * swipe or a tap outside, so it must be safe to call more than once.
 *
 * A [FilterSortState.search] section adds a text field: [onSearchChange] gets every edit, and
 * [onSearchSubmit] runs for the keyboard's search key and for the field's clear button, so the
 * screen can apply the text at once instead of waiting for typing to pause. A sheet with a
 * search field stays open after a choice, because the field is still to be used.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilterSortSheet(
    state: FilterSortState,
    onSelect: (group: ChoiceGroup, optionId: String) -> Unit,
    onDismiss: () -> Unit,
    onSearchChange: (String) -> Unit = {},
    onSearchSubmit: () -> Unit = {},
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        val single = state.choiceGroups.size == 1 && state.search == null
        FilterSortSheetContent(
            state,
            onSearchChange = onSearchChange,
            onSearchSubmit = onSearchSubmit,
        ) { group, optionId ->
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
    onSearchChange: (String) -> Unit = {},
    onSearchSubmit: () -> Unit = {},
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
        state.choiceGroups.forEach { group ->
            ChoiceSection(group = group, onSelect = { onSelect(group, it) })
        }
        state.search?.let { SearchFieldSection(it, onSearchChange, onSearchSubmit) }
    }
}

@Composable
private fun SearchFieldSection(
    section: SearchSection,
    onChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Text(
        text = section.title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp).semantics { heading() },
    )
    // The field keeps its own text and pushes every edit on, so a fast edit never waits for
    // the view model's state to come back: an older value could overwrite a newer keystroke.
    // The sheet is modal, so nothing else changes the text while it is open.
    var typed by remember { mutableStateOf(section.text) }
    val edit = { text: String ->
        typed = text
        onChange(text)
    }
    OutlinedTextField(
        value = typed,
        onValueChange = edit,
        label = { Text(section.label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        trailingIcon = if (typed.isEmpty()) {
            null
        } else {
            {
                // IconButton is 48 dp square, the touch target size.
                IconButton(onClick = {
                    edit("")
                    onSubmit()
                }) {
                    Icon(Icons.Default.Close, contentDescription = UiStrings.CLEAR_SEARCH_TEXT)
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            onSubmit()
            keyboard?.hide()
        }),
    )
    section.note?.let { NoteText(it) }
}

@Composable
private fun NoteText(note: String) {
    Text(
        text = note,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
    )
}

@Composable
private fun ChoiceSection(group: ChoiceGroup, onSelect: (String) -> Unit) {
    Text(
        text = group.title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp).semantics { heading() },
    )
    group.note?.let { NoteText(it) }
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
    onClearSearch: () -> Unit = {},
) {
    val active = state.activeChoices
    val query = state.activeQuery
    if (active.isEmpty() && query == null) return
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
                label = { Text(choice.option.chipLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = { Icon(Icons.Default.Close, contentDescription = null) },
                // The chip's own clickable merges label and icon into one node; this only
                // sets the words a screen reader says for it.
                // A long label (a group name) ends in an ellipsis, so the clear icon stays on screen.
                modifier = Modifier.widthIn(max = CHIP_MAX_WIDTH).semantics {
                    contentDescription = "${UiStrings.CLEAR} ${choice.option.chipLabel}"
                },
            )
        }
        if (query != null) {
            item(key = "search") {
                AssistChip(
                    onClick = onClearSearch,
                    label = { Text("${UiStrings.SEARCH}: $query", maxLines = 1) },
                    trailingIcon = { Icon(Icons.Default.Close, contentDescription = null) },
                    modifier = Modifier.semantics {
                        contentDescription = "${UiStrings.CLEAR} ${UiStrings.SEARCH.lowercase()}: $query"
                    },
                )
            }
        }
    }
}
