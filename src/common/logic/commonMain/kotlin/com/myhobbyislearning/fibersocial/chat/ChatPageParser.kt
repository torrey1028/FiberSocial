package com.myhobbyislearning.fibersocial.chat

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.models.Username

/**
 * Parses the website's chat markup (captured in step chat-1, see `docs/planning/group-chat.md`).
 *
 * Message bodies go through [HtmlPostParser], the one flattener for Ravelry HTML.
 */
internal object ChatPageParser {

    private val CHAT_LINK_REGEX = Regex("""/chats/(\d+)""")
    private const val MESSAGE_ID_PREFIX = "chat_message_"

    /**
     * The chat id from a group page's chat box (`div#chat`, a link to `/chats/<id>`), or null
     * when the page has no chat box (the group has chat off, or the viewer is not a member).
     */
    fun parseChatId(groupPageHtml: String): Long? =
        Ksoup.parse(groupPageHtml).select("#chat a[href]").firstNotNullOfOrNull { link ->
            CHAT_LINK_REGEX.find(link.attr("href"))?.groupValues?.get(1)?.toLongOrNull()
        }

    /**
     * Parses a chat page into its title and log, or returns null when the page has no
     * `#talk_messages` element. An empty log is an empty list, not null. A line that has no
     * numeric id or neither a message nor a status block is skipped.
     */
    fun parseHistory(chatId: Long, chatPageHtml: String): ChatHistory? {
        val document = Ksoup.parse(chatPageHtml)
        val log = document.selectFirst("#talk_messages") ?: return null
        val messages = log.select("div.chat_message").mapNotNull(::parseLine)
        return ChatHistory(
            chatId = chatId,
            title = document.selectFirst("#chat_title")?.text()?.trim()?.takeIf { it.isNotEmpty() },
            messages = messages,
        )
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
            avatarUrl = message.selectFirst("img.user_image")?.attr("src")?.takeIf { it.isNotBlank() },
            timeText = message.selectFirst("div.time")?.text()?.trim().orEmpty(),
            sentAtEpochSeconds = null,
            body = HtmlPostParser.parse(message.selectFirst("div.message_body")?.html().orEmpty()),
        )
    }

    private fun String.toUsername(): Username? = trim().takeIf { it.isNotEmpty() }?.let(::Username)
}
