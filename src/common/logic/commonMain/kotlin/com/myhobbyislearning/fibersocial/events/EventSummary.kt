package com.myhobbyislearning.fibersocial.events

import com.myhobbyislearning.fibersocial.chat.ChatBoxTexts
import kotlinx.datetime.LocalDateTime

/**
 * An upcoming event as listed in a group page's "upcoming events" box.
 *
 * Ravelry has no events API; these are scraped from `www.ravelry.com/groups/{permalink}`
 * (see [GroupEventsParser]).
 *
 * @property permalink Event slug, e.g. `wednesday-hh-at-example-taproom-39`; the event page is
 *   `www.ravelry.com/events/{permalink}`.
 * @property title Event name as shown in the listing.
 * @property startsAt Parsed local start date/time (venue-local; Ravelry shows no zone).
 *   Null when the listing's date text doesn't match the expected format.
 * @property whenText The raw date text as displayed, e.g. `"July 8, 2026 @ 5:30 PM"`;
 *   kept for display fidelity and as a fallback when [startsAt] is null.
 * @property attendeeCount Number of people attending per the listing; 0 when absent.
 */
data class EventSummary(
    val permalink: String,
    val title: String,
    val startsAt: LocalDateTime?,
    val whenText: String,
    val attendeeCount: Int,
)

/**
 * Result of scraping a group's page once (see `RavelryApiClient.getGroupPage`): its
 * upcoming events plus whether the current user moderates the group. Both come from the
 * same fetch, so a caller wanting both avoids a second network round-trip. The chat id comes
 * from the same fetch too.
 *
 * @property chatId The id of the group's chat room (the number in the chat box's `/chats/<id>`
 *   link), or null when the page shows no chat box.
 * @property chatBox The two texts of the chat box (its state and its "last message" line), or
 *   null when the page shows no chat box. It is for the iOS background check (chat-7g).
 */
data class GroupPageInfo(
    val events: List<EventSummary>,
    val isModerator: Boolean,
    val chatId: Long? = null,
    val chatBox: ChatBoxTexts? = null,
)
