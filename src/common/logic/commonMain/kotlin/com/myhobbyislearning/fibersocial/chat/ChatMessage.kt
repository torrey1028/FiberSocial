package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.feed.html.PostDocument
import com.myhobbyislearning.fibersocial.feed.models.Username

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
 *   source). Show it as text. Do not convert it or add a date to it. Empty for a
 *   presence notice, which shows no time.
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
 */
data class ChatHistory(
    val chatId: Long,
    val title: String?,
    val messages: List<ChatMessage>,
)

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
