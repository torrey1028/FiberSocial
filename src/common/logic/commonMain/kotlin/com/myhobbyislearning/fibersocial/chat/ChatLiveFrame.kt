package com.myhobbyislearning.fibersocial.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/**
 * One frame of a room's live socket after the Nchan header is removed.
 *
 * @property eventId The Nchan message id from the header (`<epoch seconds>:<tag>`). A reconnect
 *   sends the newest one as `last_event_id`.
 * @property chatMessageId The id of the line, equal to the number in `chat_message_<id>` on the
 *   chat page. It is what the history and the live lines are matched by.
 * @property messageHtml The line as an HTML fragment (a `div.chat_message`).
 * @property messageType The `messageType` of the frame's `options` (1 is a join or leave notice),
 *   or null when `options` has none.
 */
internal data class ChatLiveFrame(
    val eventId: String,
    val chatMessageId: Long,
    val messageHtml: String,
    val messageType: Int?,
) {
    /** The send time in Unix seconds: the part of [eventId] before the colon, or null. */
    val epochSeconds: Long?
        get() = eventId.substringBefore(':').toLongOrNull()
}

/**
 * Reads the frames of the site's Nchan socket (subprotocol `ws+meta.nchan`). Every frame is a
 * header, a blank line and a JSON payload. The site's own script strips the header with a
 * regular expression, and this uses the same one; see `docs/planning/group-chat.md`.
 */
internal object ChatLiveFrameParser {

    /** The site's rule (`WSWrapper.listen`): `id: <id>`, an optional `content-type:` line, a blank line. */
    private val HEADER = Regex("^id: (.*)\n(content-type: (.*)\n)?\n", RegexOption.MULTILINE)

    private val json = Json

    /**
     * Parses one raw text frame, or returns null when it is not a chat frame: no header, a
     * payload that is not a JSON object, or a payload without a numeric `chatMessageId` and a
     * string `message`. A broken `options` string does not make the frame unusable; it only
     * leaves [ChatLiveFrame.messageType] null.
     */
    fun parse(raw: String): ChatLiveFrame? {
        val header = HEADER.find(raw)?.takeIf { it.range.first == 0 } ?: return null
        val payload = try {
            json.parseToJsonElement(raw.substring(header.range.last + 1)).jsonObject
        } catch (e: IllegalArgumentException) {
            // Not JSON, or not an object: SerializationException and IllegalArgumentException
            // (from jsonObject) are both IllegalArgumentExceptions.
            return null
        }
        val id = (payload["chatMessageId"] as? JsonPrimitive)?.longOrNull ?: return null
        val message = (payload["message"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        return ChatLiveFrame(
            eventId = header.groupValues[1],
            chatMessageId = id,
            messageHtml = message,
            messageType = messageTypeOf(payload),
        )
    }

    /** `options` is a JSON string inside the JSON payload, so it is parsed a second time. */
    private fun messageTypeOf(payload: JsonObject): Int? {
        val options = (payload["options"] as? JsonPrimitive)?.contentOrNull ?: return null
        return try {
            (json.parseToJsonElement(options).jsonObject["messageType"] as? JsonPrimitive)?.longOrNull?.toInt()
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /**
     * The shape of a raw frame for a log line: its length and which parts it has, never its
     * text (the line and the author name are user content).
     */
    fun describeShape(raw: String): String {
        val header = HEADER.find(raw)?.takeIf { it.range.first == 0 }
        return "${raw.length} chars, header=${header != null}, " +
            "payload=${raw.substring(header?.range?.last?.plus(1) ?: 0).firstOrNull() ?: "none"}"
    }
}
