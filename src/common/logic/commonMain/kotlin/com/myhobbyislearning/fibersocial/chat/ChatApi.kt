package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.net.RavelryEndpoints
import com.myhobbyislearning.fibersocial.net.RavelryWebTransport
import kotlin.coroutines.cancellation.CancellationException

/**
 * The group chat domain. Ravelry has no JSON API for chat, so this reads the website
 * (`GET /chats/<chatId>`) with the session cookie.
 * [com.myhobbyislearning.fibersocial.feed.RavelryApiClient] delegates here.
 *
 * Finding a group's chat id is not here: the group page is fetched once by
 * `EventsApi.getGroupPage`, which also reports the chat id.
 */
internal class ChatApi(private val web: RavelryWebTransport) {

    /** Reads the chat log the page renders (the caller-facing contract is on the facade). */
    suspend fun history(chatId: Long): ChatHistory {
        val html = try {
            web.scrapeHtml(
                RavelryEndpoints.chatPage(chatId),
                RavelryEndpoints.CHATS_GUARD,
                "Chat page $chatId",
            )
        } catch (e: CancellationException) {
            // CancellationException is an IllegalStateException on every target: it must not
            // become "unavailable".
            throw e
        } catch (e: IllegalStateException) {
            // The broad catch is safe: scrapeHtml's only IllegalStateException is its
            // `error("<what> returned <status>")` for a status other than 2xx, 401 or 403.
            // Session expiry and 403 are their own types and pass through; network failures
            // are not IllegalStateExceptions.
            throw ChatUnavailableException("The chat is not available right now.", e)
        }
        val history = ChatPageParser.parseHistory(chatId, html)
            ?: throw ChatUnavailableException("The chat page has an unexpected format.")
        AppLog.d("chat history -> ${history.messages.size} lines")
        return history
    }
}
