package com.myhobbyislearning.fibersocial.chat

import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * The two texts of a group page's chat box (chat-7g), as [ChatPageParser.parseChatBox] reads
 * them: [state] is the text of the link to the room, [lastMessage] the "last message" line
 * without its label. Either is null when the page does not show it.
 */
data class ChatBoxTexts(val state: String?, val lastMessage: String?)

/**
 * What the chat box of a group page says about activity in the room (chat-7g; live checks A1
 * to A3 of `docs/planning/group-chat.md`, section 12).
 */
sealed interface ChatBoxActivity {

    /**
     * The last message (or other event, a join or leave notice counts too) was about [ago]
     * before the page was read. The text is rounded, so the true age is within about half of
     * [resolution] of [ago]: a caller treats a difference smaller than [resolution] as no
     * difference.
     */
    data class Ago(val ago: Duration, val resolution: Duration) : ChatBoxActivity

    /**
     * The box reads "chat room is empty": about 30 minutes after the last user left it shows
     * no age (check A3). Nothing is known about the time of the last line.
     */
    data object Empty : ChatBoxActivity

    /** No box, or text of a form this parser does not know. A caller notifies nothing. */
    data object Unknown : ChatBoxActivity

    companion object {
        private val WHITE_SPACE = Regex("\\s+")
        private const val EMPTY_TEXT = "chat room is empty"
        private val MINUTES = Regex("""(\d+) minutes?""")
        private val HOURS = Regex("""about (\d+) hours?""")
        private val DAYS = Regex("""(\d+) days?""")

        /**
         * Reads [box]. The state text "chat room is empty" gives [Empty] whatever the other text
         * says. The age text follows the wording of Rails `distance_of_time_in_words`, which the
         * site seems to use (measured: 15.5 min "16 minutes ago", 30 min "30 minutes ago", 45
         * and 60 min "about 1 hour ago", 90 min "about 2 hours ago"):
         * - "less than a minute": age 0, resolution 1 minute.
         * - "1 minute", "N minutes": N minutes, resolution 1 minute.
         * - "about 1 hour": 60 minutes, resolution 1 hour (Rails uses it from 45 to 89 minutes, so
         *   two reads of one event differ by up to 45 minutes; the extra 15 keep a few seconds of
         *   request time from tipping a read over the edge).
         * - "about N hours": N hours, resolution 1 hour.
         * - "1 day", "N days": N days, resolution 1 day.
         *
         * Any other text (months, years, "over", "almost", a new wording) and a missing text give
         * [Unknown].
         */
        fun from(box: ChatBoxTexts?): ChatBoxActivity {
            if (box == null) return Unknown
            if (box.state?.lowercase() == EMPTY_TEXT) return Empty
            val text = box.lastMessage?.lowercase()?.replace(WHITE_SPACE, " ")?.trim()?.removeSuffix(" ago")?.trim()
                ?: return Unknown
            if (text == "less than a minute") return Ago(Duration.ZERO, 1.minutes)
            fun number(regex: Regex): Long? = regex.matchEntire(text)?.groupValues?.get(1)?.toLongOrNull()
            number(MINUTES)?.let { return Ago(it.minutes, 1.minutes) }
            number(HOURS)?.let { return Ago(it.hours, 1.hours) }
            number(DAYS)?.let { return Ago(it.days, 1.days) }
            return Unknown
        }
    }
}
