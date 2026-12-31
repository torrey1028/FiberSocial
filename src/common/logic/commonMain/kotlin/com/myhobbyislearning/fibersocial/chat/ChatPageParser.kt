package com.myhobbyislearning.fibersocial.chat

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import com.fleeksoft.ksoup.nodes.Element
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Parses the website's chat markup (captured in step chat-1, see `docs/planning/group-chat.md`).
 *
 * Message bodies go through [HtmlPostParser], the one flattener for Ravelry HTML.
 */
internal object ChatPageParser {

    /** The zone of the page's clock times: the capture showed UTC-5 in winter (US Eastern). */
    val RAVELRY_ZONE: TimeZone = TimeZone.of("America/New_York")

    private val CHAT_LINK_REGEX = Regex("""^(?:https://www\.ravelry\.com)?/chats/(\d+)(?:[/?#]|$)""")
    private const val MESSAGE_ID_PREFIX = "chat_message_"
    private const val SHAPE_CHARS = 160
    private val USER_IDS_REGEX = Regex("""setActiveUsers\(\[([^\]]*)]\)""")
    private val USERS_HTML_REGEX = Regex("""Element\.update\("chat_users",\s*("(?:[^"\\]|\\.)*")\)""")

    /**
     * The chat id from a group page's chat box (`div#chat`, a link to `/chats/<id>` on
     * www.ravelry.com or relative), or null when the page has no chat box (the group has chat off, or the viewer is not a member).
     */
    fun parseChatId(groupPageHtml: String): Long? = parseChatId(Ksoup.parse(groupPageHtml))

    /** [parseChatId] on a page already parsed, so one parse can serve several readers. */
    fun parseChatId(document: Document): Long? =
        document.select("#chat a[href]").firstNotNullOfOrNull { link ->
            CHAT_LINK_REGEX.find(link.attr("href"))?.groupValues?.get(1)?.toLongOrNull()
        }

    /**
     * The texts of a group page's chat box, or null when the page has no chat box (`div#chat`).
     * [ChatBoxTexts.state] is the text of the link to the room (seen: "chat room is empty") and
     * [ChatBoxTexts.lastMessage] the text after "last message:" in `div.last_message` (seen:
     * "about 5 hours ago"), both with white space collapsed. Either is null when its element is
     * missing or empty. [ChatBoxActivity.from] reads their meaning.
     */
    fun parseChatBox(document: Document): ChatBoxTexts? {
        val box = document.selectFirst("div#chat") ?: return null
        val state = box.select("a[href]").firstOrNull { CHAT_LINK_REGEX.containsMatchIn(it.attr("href")) }
            ?.text()?.collapseSpaces()?.takeIf { it.isNotEmpty() }
        val last = box.selectFirst("div.last_message")?.text()?.collapseSpaces()
            ?.removePrefix(LAST_MESSAGE_PREFIX)?.trim()?.takeIf { it.isNotEmpty() }
        return ChatBoxTexts(state, last)
    }

    private const val LAST_MESSAGE_PREFIX = "last message:"
    private val WHITE_SPACE = Regex("\\s+")

    private fun String.collapseSpaces(): String = trim().replace(WHITE_SPACE, " ")

    /**
     * Parses a chat page into its title and log, or returns null when the page has no
     * `#talk_messages` element. An empty log is an empty list, not null. A line that has no
     * numeric id or neither a message nor a status block is skipped.
     *
     * The page shows each line's time as a clock time in the Ravelry zone ([RAVELRY_ZONE]) with
     * no date. With [readAt] (when the page was read) every such time becomes an instant in
     * [ChatMessage.sentAtEpochSeconds], so a history line shows in the device zone like a live
     * line does (see [withEstimatedTimes]). Without it the lines keep only [ChatMessage.timeText].
     * The day is a guess, so the shown hour can be one off only when a clock change (DST) lies
     * between the guessed day and the real one.
     */
    fun parseHistory(chatId: Long, chatPageHtml: String, readAt: Instant? = null): ChatHistory? {
        val document = Ksoup.parse(chatPageHtml)
        val log = document.selectFirst("#talk_messages") ?: return null
        val parsed = log.select("div.chat_message").mapNotNull(::parseLine)
        val messages = if (readAt == null) parsed else withEstimatedTimes(parsed, readAt)
        return ChatHistory(
            chatId = chatId,
            title = document.selectFirst("#chat_title")?.text()?.trim()?.takeIf { it.isNotEmpty() },
            messages = messages,
            presentUsers = parseUserList(document.selectFirst("#chat_users")),
        )
    }

    /**
     * Parses the answer of `GET /chats/<id>/users`: a script that calls
     * `R.chat.setActiveUsers([<ids>]);` and then `Element.update("chat_users", "<html>");`. The
     * HTML is a JavaScript string literal, which is also a valid JSON string, so it is decoded
     * as one. Returns null when the script has neither part (the format changed), or when the
     * HTML part is there but cannot be read: a caller then keeps the list it has, instead of
     * showing the room as empty.
     */
    fun parseUsersResponse(script: String): ChatPresence? {
        val idsMatch = USER_IDS_REGEX.find(script)
        val htmlMatch = USERS_HTML_REGEX.find(script)
        if (idsMatch == null && htmlMatch == null) return null
        val ids = idsMatch?.groupValues?.get(1).orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }
        val html = if (htmlMatch == null) {
            ""
        } else {
            try {
                Json.parseToJsonElement(htmlMatch.groupValues[1]).jsonPrimitive.contentOrNull
            } catch (e: IllegalArgumentException) {
                null
            } ?: return null
        }
        return ChatPresence(parseUserList(Ksoup.parse(html).body()), ids)
    }

    /**
     * Gives each line that has a clock time ([ChatMessage.timeText], "4:55 PM") its instant. The
     * page has no date, so a line takes the latest moment at or before [readAt] (for the last
     * line) or at or before the line after it, whose clock time in [RAVELRY_ZONE] matches. A log
     * is oldest first, so walking back from the end puts a run that crosses midnight on the right
     * days. The zone is the one the capture showed (UTC-5 in winter); an account that sets another
     * zone on the site would see its own clock times shifted. A line with no readable time keeps
     * none. A line that already has an instant is left alone.
     */
    private fun withEstimatedTimes(lines: List<ChatMessage>, readAt: Instant): List<ChatMessage> {
        var cap = readAt
        val result = lines.toMutableList()
        for (i in result.indices.reversed()) {
            val line = result[i]
            if (line.sentAtEpochSeconds != null) {
                cap = minOf(cap, Instant.fromEpochSeconds(line.sentAtEpochSeconds))
                continue
            }
            val at = latestAtOrBefore(clockTimeOf(line.timeText) ?: continue, cap)
            cap = at
            result[i] = line.copy(sentAtEpochSeconds = at.epochSeconds)
        }
        return result
    }

    private fun latestAtOrBefore(time: LocalTime, cap: Instant): Instant {
        val day = cap.toLocalDateTime(RAVELRY_ZONE).date
        val today = LocalDateTime(day, time).toInstant(RAVELRY_ZONE)
        return if (today <= cap) today else LocalDateTime(day.minus(1, DateTimeUnit.DAY), time).toInstant(RAVELRY_ZONE)
    }

    private val CLOCK_TIME_REGEX = Regex("""^(\d{1,2}):(\d{2})\s*([AaPp])[Mm]$""")

    private fun clockTimeOf(text: String): LocalTime? {
        val m = CLOCK_TIME_REGEX.find(text.trim()) ?: return null
        val hour12 = m.groupValues[1].toInt()
        val minute = m.groupValues[2].toInt()
        if (hour12 !in 1..12 || minute !in 0..59) return null
        val pm = m.groupValues[3].equals("p", ignoreCase = true)
        return LocalTime(hour12 % 12 + if (pm) 12 else 0, minute)
    }

    /**
     * The shape of an answer for a debug log: its length and its first [SHAPE_CHARS] characters
     * with each run of letters written as `a`, each run of digits as `9` and each run of white
     * space as one space, so the punctuation and the order of the parts show and no name or text
     * does.
     */
    fun describeShape(answer: String): String {
        val shape = StringBuilder()
        var last = ' '
        for (c in answer.take(SHAPE_CHARS)) {
            val mapped = when {
                c.isLetter() || c == '_' -> 'a'
                c.isDigit() -> '9'
                c.isWhitespace() -> ' '
                else -> c
            }
            if (mapped == last && (mapped == 'a' || mapped == '9' || mapped == ' ')) continue
            shape.append(mapped)
            last = mapped
        }
        return "length ${answer.length}, start `$shape`"
    }

    private fun parseUserList(container: Element?): List<Username> =
        container?.select("li a")?.mapNotNull { it.text().toUsername() }.orEmpty()

    /**
     * Parses the HTML fragment of a live frame (one `div.chat_message`), or returns null when it
     * holds no usable line. The line carries the frame's send time ([ChatMessage.sentAtEpochSeconds]).
     * The id is the one in the markup, the same as in the history, so a line that arrives in both
     * places has one id.
     */
    fun parseLiveLine(frame: ChatLiveFrame): ChatMessage? {
        val line = Ksoup.parse(frame.messageHtml).selectFirst("div.chat_message") ?: return null
        return parseLine(line)?.copy(sentAtEpochSeconds = frame.epochSeconds)
    }

    private fun parseLine(line: Element): ChatMessage? {
        val rawId = line.id()
        if (!rawId.startsWith(MESSAGE_ID_PREFIX)) return null
        val id = rawId.removePrefix(MESSAGE_ID_PREFIX).toLongOrNull() ?: return null
        val status = line.selectFirst("div.status_message")
        if (status != null) {
            return ChatMessage(
                id = id,
                kind = ChatMessageKind.Presence,
                authorUsername = status.selectFirst("strong")?.text()?.toUsername(),
                avatarUrl = null,
                timeText = "",
                sentAtEpochSeconds = null,
                body = HtmlPostParser.parse(status.html()),
            )
        }
        val message = line.selectFirst("div.message") ?: return null
        return ChatMessage(
            id = id,
            kind = ChatMessageKind.Message,
            authorUsername = message.selectFirst("div.name")?.text()?.toUsername(),
            avatarUrl = null,
            timeText = message.selectFirst("div.time")?.text()?.trim().orEmpty(),
            sentAtEpochSeconds = null,
            body = HtmlPostParser.parse(message.selectFirst("div.message_body")?.html().orEmpty()),
        )
    }

    private fun String.toUsername(): Username? = trim().takeIf { it.isNotEmpty() }?.let(::Username)
}
