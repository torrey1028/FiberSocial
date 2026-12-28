package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.feed.html.PostDocument
import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** What a line in a chat log is. */
enum class ChatMessageKind {
    /** A line a member wrote (`div.message` on the page). */
    Message,

    /** A notice such as "has joined the chat" (`div.status_message` on the page). */
    Presence,
}

/**
 * One line of a group chat log.
 *
 * @property id The chat message id, the number in `chat_message_<id>`. Ids increase over time.
 * @property kind Whether this is a member's line or a presence notice.
 * @property authorUsername Who wrote the line, or who joined or left. Null when the markup has no name.
 * @property avatarUrl Always null for now. No capture has shown an avatar in a chat line, so
 *   the selector is not known and the parser reads none.
 * @property timeText The time as the page shows it, for example "4:55 PM". It is a clock time
 *   only: no date, and its zone is not known (the account's time-zone setting is the likely
 *   source, as on the website). Do not convert it or add a date to it. Show it only when
 *   [sentAtEpochSeconds] is null (see [displayTime]). Empty for a presence notice, which shows
 *   no time.
 * @property sentAtEpochSeconds The real send time when a source with a full time exists (the
 *   id of a live frame is Unix seconds). Null for lines read from the page history.
 * @property body The line, parsed with the shared post parser. For a [ChatMessageKind.Presence]
 *   line it holds the notice text.
 */
data class ChatMessage(
    val id: Long,
    val kind: ChatMessageKind,
    val authorUsername: Username?,
    val avatarUrl: String?,
    val timeText: String,
    val sentAtEpochSeconds: Long?,
    val body: PostDocument,
)

/**
 * The chat log of one room, as the chat page shows it.
 *
 * @property chatId The chat id, the number in `/chats/<id>`.
 * @property title The room title, or null when the page has none.
 * @property messages The lines in page order: oldest first.
 * @property presentUsers The users the page's sidebar (`#chat_users`) lists as in the room when
 *   the page was rendered. It includes the reader, because reading the page may join the room.
 *   Empty when the sidebar lists nobody or is missing.
 */
data class ChatHistory(
    val chatId: Long,
    val title: String?,
    val messages: List<ChatMessage>,
    val presentUsers: List<Username> = emptyList(),
)

/**
 * Who is in the room now, from the site's `/chats/<id>/users` answer.
 *
 * @property users The names, in the order the site lists them.
 * @property userIds The numeric ids of `R.chat.setActiveUsers`. The site sends them back as
 *   `compare` on the next call. They are not the ids of `options.user_id` of a frame (the two
 *   were different numbers in the capture), so they are kept only for that purpose.
 */
data class ChatPresence(val users: List<Username>, val userIds: List<Long>)

/**
 * One row of the chat log as the screen draws it.
 *
 * @property key A stable key for the list: the id of the first line of the row.
 */
sealed interface ChatRow {
    val key: Long

    /** A member's line. */
    data class Line(val message: ChatMessage) : ChatRow {
        override val key: Long get() = message.id
    }

    /**
     * One notice, or a run of the same notice, such as the same user joining six times in a row.
     *
     * @property count How many notices the row stands for.
     */
    data class Notice(val message: ChatMessage, val count: Int) : ChatRow {
        override val key: Long get() = message.id
    }
}

/**
 * Turns the lines into rows. Notices of the same user with the same text that follow each other
 * (with no member's line between) become one [ChatRow.Notice] with a count: a returning user
 * posts one join notice each time, so a quiet room shows runs of identical notices. A notice
 * of another user, or a different text, starts a new row. Member lines are never merged.
 */
fun groupChatRows(messages: List<ChatMessage>): List<ChatRow> {
    val rows = ArrayList<ChatRow>(messages.size)
    for (message in messages) {
        val last = rows.lastOrNull()
        if (message.kind == ChatMessageKind.Message) {
            rows += ChatRow.Line(message)
        } else if (last is ChatRow.Notice &&
            last.message.authorUsername == message.authorUsername &&
            last.message.body == message.body
        ) {
            rows[rows.lastIndex] = last.copy(count = last.count + 1)
        } else {
            rows += ChatRow.Notice(message, 1)
        }
    }
    return rows
}

/**
 * The chat is not available: the page answered with an error status, or it does not hold a
 * chat log (the markup changed, or this is not a chat page). The message is safe to show.
 * A refused permission (for example a non-member) is a
 * [com.myhobbyislearning.fibersocial.auth.ForbiddenException] and an expired session is a
 * [com.myhobbyislearning.fibersocial.auth.SessionExpiredException], as for every web scrape.
 *
 * This class is not a [com.myhobbyislearning.fibersocial.auth.RavelryException] (that type is
 * sealed), so a caller that handles every Ravelry failure must catch this one as well.
 */
class ChatUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Joins [extra] lines to [base] without repeating one: a line is the same when its id is the same.
 * The line already in [base] stays, but it takes the send time of the [extra] line when it has none
 * (a line read from the page has no time, a live one has). New lines are placed by id, because ids
 * increase over time. The order of [base] is not changed when nothing is added.
 */
internal fun mergeChatMessages(base: List<ChatMessage>, extra: Collection<ChatMessage>): List<ChatMessage> {
    if (extra.isEmpty()) return base
    val extraById = extra.associateBy { it.id }
    val known = base.mapTo(HashSet()) { it.id }
    val filled = base.map { line ->
        val sentAt = extraById[line.id]?.sentAtEpochSeconds
        if (line.sentAtEpochSeconds == null && sentAt != null) line.copy(sentAtEpochSeconds = sentAt) else line
    }
    val added = extraById.values.filter { it.id !in known }
    return if (added.isEmpty()) filled else (filled + added).sortedBy { it.id }
}

/**
 * The time to show beside the line. A live line has its real send time
 * ([sentAtEpochSeconds]), shown as a 12-hour clock time in [zone] (the device zone), because the
 * page's [timeText] is in the Ravelry account's zone. A line read from the page history has no
 * instant and no known zone, so it keeps the page's clock time as text, the same as the website
 * shows it, with no conversion and no date. A line that also arrived live shows the live time,
 * so its time can change when the room is opened again. Empty when there is nothing to show.
 */
fun ChatMessage.displayTime(zone: TimeZone): String {
    val seconds = sentAtEpochSeconds ?: return timeText
    val at = Instant.fromEpochSeconds(seconds).toLocalDateTime(zone)
    val hour12 = when (val h = at.hour % 12) {
        0 -> 12
        else -> h
    }
    val amPm = if (at.hour < 12) "AM" else "PM"
    return "$hour12:${at.minute.toString().padStart(2, '0')} $amPm"
}
