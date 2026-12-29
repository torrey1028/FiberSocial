package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.filterBlockedThreads
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.ui.ChoiceGroup
import com.myhobbyislearning.fibersocial.ui.ChoiceOption
import com.myhobbyislearning.fibersocial.ui.FilterSortState
import com.myhobbyislearning.fibersocial.ui.SearchSection
import com.myhobbyislearning.fibersocial.ui.UiStrings

internal const val MESSAGES_SHOW_GROUP = "show"

internal const val ALL_MESSAGES_LABEL = "All messages"
internal const val UNREAD_NOTE =
    "Shows the unread messages of your inbox, grouped into conversations."
internal const val SEARCH_NOTE =
    "Ravelry searches the messages. A conversation shows only the messages that match."

/**
 * Messages' view of the shared filter-and-sort sheet (issue #779): a "Show" choice of all
 * messages or unread only, and a text search. There is no "Sort by": the list stays newest
 * conversation first. Ravelry applies both (see [MessagesFilter]).
 *
 * "Unread only" belongs to the inbox, so the Show section is left out in the Saved [view].
 * The search applies to both views.
 */
internal fun messagesFilterSort(filter: MessagesFilter, view: MessageListView): FilterSortState =
    FilterSortState(
        show = if (view == MessageListView.INBOX) {
            ChoiceGroup(
                id = MESSAGES_SHOW_GROUP,
                title = UiStrings.SHOW,
                options = listOf(
                    ChoiceOption(MESSAGES_SHOW_ALL, ALL_MESSAGES_LABEL),
                    ChoiceOption(MESSAGES_SHOW_UNREAD, UiStrings.UNREAD_ONLY),
                ),
                selectedId = if (filter.unreadOnly) MESSAGES_SHOW_UNREAD else MESSAGES_SHOW_ALL,
                defaultId = MESSAGES_SHOW_ALL,
                note = UNREAD_NOTE,
            )
        } else {
            null
        },
        search = SearchSection(
            title = UiStrings.SEARCH,
            label = "Search messages",
            text = filter.searchText,
            query = filter.query,
            note = SEARCH_NOTE,
        ),
    )

/**
 * The conversation list the screen shows: [state] without the conversations with a blocked
 * counterpart (issue #410). It applies to every list the server filter returns, so a blocked
 * sender stays hidden in an unread or search result.
 */
internal fun withoutBlockedThreads(
    state: MessagesState,
    blockedUsernames: Set<Username>,
): MessagesState = when (state) {
    is MessagesState.Loaded -> state.copy(threads = filterBlockedThreads(state.threads, blockedUsernames))
    else -> state
}
