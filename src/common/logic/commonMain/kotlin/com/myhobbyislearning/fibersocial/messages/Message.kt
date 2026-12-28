package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.RavelryTimestampSerializer
import com.myhobbyislearning.fibersocial.feed.html.ParsedBody
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import kotlin.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * Which Ravelry message box to list (issue #366, epic #365).
 *
 * NAMING TRAP — Ravelry contradicts itself and the WIRE value is what matters. The
 * `folder` parameter on `/messages/list.json` accepts `inbox`, `sent`, `archived`, but
 * the prose for `/messages/{id}/archive.json` says it "moves a message from 'inbox' to
 * the 'saved' box", and the website labels that box "saved". They are the same box.
 * Send [wireName]; only use the enum name for our own code.
 */
enum class MessageFolder(val wireName: String) {
    /** Messages received by the signed-in user and not archived. */
    INBOX("inbox"),

    /** Messages the signed-in user sent. */
    SENT("sent"),

    /** Archived messages — the box Ravelry's own prose calls "saved". */
    ARCHIVED("archived"),
}

/**
 * A single Ravelry private message, from `/messages/list.json` and `/messages/{id}.json`.
 *
 * Ravelry serves two shapes behind one type: the `list` shape (everything except the
 * body) and the `full` shape (adds [contentHtml] and [folderName]). Both decode into
 * this class — the full-only fields are nullable and default to `null`, so a list entry
 * simply has no body. Callers that need a body must either request the full output
 * format on the list call or fetch the single message.
 *
 * PMs are FLAT, not threaded: there is no conversation object anywhere in Ravelry's API.
 * [parentMessageId] is the only link between a reply and what it replies to, which is
 * why conversation grouping is reconstructed client-side (issue #368).
 *
 * @property id Ravelry message ID; the path segment for show/mark-read/archive/delete.
 * @property subject Message subject line. Replies repeat the parent's subject.
 * @property sender Who sent it. Reusing [RavelryUser] rather than a new message-only
 *   user type: Ravelry embeds its `User (small)` shape here — the same shape already
 *   embedded on `Post`/`Topic` — and reuse means the existing `UserAvatar` composable
 *   renders a message correspondent with no adapter.
 * @property recipient Who received it. In [MessageFolder.SENT] this is the other party;
 *   in [MessageFolder.INBOX] it is the signed-in user.
 * @property sentAt When it was sent: the decoded instant
 *   (wire format `yyyy/MM/dd HH:mm:ss Z`, read by [RavelryTimestampSerializer]);
 *   null when missing or unparseable.
 * @property readMessage Whether the message has been read. Drives the unread dot and is
 *   what [com.myhobbyislearning.fibersocial.feed.RavelryApiClient.markMessageRead] flips.
 * @property replied Whether the recipient has replied to this message.
 * @property repliedAt Timestamp of that reply, or `null` if none.
 * @property parentMessageId The message this one replies to, or `null` if it starts a
 *   conversation.
 * @property messageTypeName Ravelry's own classification of the row, an OPEN-ENDED string
 *   (seen live, 2026-08-06, per #474: `simple_message`, `link_message`, `comment_message`,
 *   `friend_message`, `group_invitation`, `photo_request`, `gift_certificate_message` in
 *   the inbox; `sent_message` for everything in the SENT folder). It describes the row
 *   you are looking at, not the message itself, so it cannot pair a sent message with its
 *   inbox copy. Nullable; nothing branches on it — treat an unknown value as ordinary.
 * @property folderName Which box the message currently lives in. Full shape only.
 * @property contentHtml Server-rendered HTML body, and the ONLY body a read carries. Full
 *   shape only. Ravelry's `content` is write-only (accepted on create/reply, never
 *   returned), so the model has no plain-text field; unknown keys are ignored on decode.
 */
@Serializable
data class Message(
    val id: Long,
    val subject: String = "",
    val sender: RavelryUser? = null,
    val recipient: RavelryUser? = null,
    @Serializable(with = RavelryTimestampSerializer::class)
    @SerialName("sent_at") val sentAt: Instant? = null,
    @SerialName("read_message") val readMessage: Boolean = false,
    val replied: Boolean = false,
    @Serializable(with = RavelryTimestampSerializer::class)
    @SerialName("replied_at") val repliedAt: Instant? = null,
    @SerialName("parent_message_id") val parentMessageId: Long? = null,
    @SerialName("message_type_name") val messageTypeName: String? = null,
    @SerialName("folder_name") val folderName: String? = null,
    @SerialName("content_html") val contentHtml: String? = null,
    /**
     * [contentHtml] parsed once, off the main thread, by `MessagesApi`. Not part of Ravelry's
     * JSON. Read it through `Message.messageDocument()`.
     */
    @Transient val parsedBody: ParsedBody? = null,
)
