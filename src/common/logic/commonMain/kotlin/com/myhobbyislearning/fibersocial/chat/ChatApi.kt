package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.net.RavelryEndpoints
import com.myhobbyislearning.fibersocial.net.RavelryWebTransport
import com.myhobbyislearning.fibersocial.net.WebFormOutcome
import com.myhobbyislearning.fibersocial.net.offMain
import io.ktor.http.HttpStatusCode
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * The group chat domain. Ravelry has no JSON API for chat, so this reads the website
 * (`GET /chats/<chatId>`) and posts lines to it (`POST /chats/<chatId>/talk`) with the session
 * cookie.
 * [com.myhobbyislearning.fibersocial.feed.RavelryApiClient] delegates here.
 *
 * Finding a group's chat id is not here: the group page is fetched once by
 * `EventsApi.getGroupPage`, which also reports the chat id.
 */
internal class ChatApi(
    private val web: RavelryWebTransport,
    private val now: () -> Instant = { Clock.System.now() },
) {

    /** Reads the chat log the page renders (the caller-facing contract is on the facade). */
    suspend fun history(chatId: Long): ChatHistory {
        val readAt = now()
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
        val history = offMain { ChatPageParser.parseHistory(chatId, html, readAt) }
            ?: throw ChatUnavailableException("The chat page has an unexpected format.")
        AppLog.d("chat history -> ${history.messages.size} lines")
        return history
    }

    /**
     * Reads who is in the room (`GET /chats/<chatId>/users`), the call the site's script makes on
     * every join or leave frame. [compare] holds the ids of the last answer, as the site sends
     * them. Reading it posts no line (the site calls it every 60 s while a page is open).
     *
     * An empty answer (status 200, no body, only white space) means nothing changed since
     * [compare], so the result is null and the caller keeps the list it has. The live test saw
     * this on every poll while the room did not change. That meaning is observed only for an
     * unchanged list: a list that becomes empty is inferred to come as `setActiveUsers([])` with
     * an empty `<ul>` (not observed; QA check G8's two-phone join and leave check settles it).
     *
     * @return the new list, or null when the answer says nothing changed.
     * @throws ChatUnavailableException when the answer has the expected format of neither part.
     */
    suspend fun users(chatId: Long, compare: List<Long>): ChatPresence? {
        val script = try {
            web.scrapeHtml(
                RavelryEndpoints.chatUsers(chatId, compare),
                RavelryEndpoints.CHATS_GUARD,
                "Chat users $chatId",
                ajax = true,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            throw ChatUnavailableException("The chat is not available right now.", e)
        }
        AppLog.d("chat users answer shape: ${ChatPageParser.describeShape(script)}")
        if (script.isBlank()) {
            AppLog.d("chat users -> unchanged")
            return null
        }
        val presence = offMain { ChatPageParser.parseUsersResponse(script) }
            ?: throw ChatUnavailableException("The chat users answer has an unexpected format.")
        AppLog.d("chat users -> ${presence.users.size} users")
        return presence
    }

    /**
     * Tells the site that the user leaves the room (`GET /chats/<chatId>/leave_onunload`), the
     * call the site's page is inferred to make when it unloads. The request goes out with the
     * session cookie and the XHR headers of [users]. The site may post a "has left" line into
     * the room for it (the owner accepted that, 2026-12-29), and drops the user from "here now"
     * sooner than its own timeout of 1.5 to 2.6 minutes (inference; checked on the device).
     *
     * It is best effort and never throws, except for cancellation: a failure (no network, an
     * expired session, a refused or missing room, any status that is not a 2xx) is logged with
     * [AppLog.error] and the caller leaves locally all the same. The answer body is ignored.
     */
    suspend fun leave(chatId: Long) {
        try {
            web.scrapeHtml(
                RavelryEndpoints.chatLeave(chatId),
                RavelryEndpoints.CHATS_GUARD,
                "Chat leave $chatId",
                ajax = true,
            )
            AppLog.d("chat leave -> sent for room $chatId")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("chat leave request failed", e)
        }
    }

    /**
     * Posts one line to the room (`POST /chats/<chatId>/talk`). The text goes only in the form
     * body, next to `message_ts` and the session's `authenticity_token`. The line is not
     * returned: the site pushes it back over the live socket, so a caller reads the history
     * again to see it. Chat text is never logged.
     *
     * @throws com.myhobbyislearning.fibersocial.auth.SessionExpiredException on a login redirect or 401.
     * @throws com.myhobbyislearning.fibersocial.auth.ForbiddenException on 403 (not session expiry).
     * @throws ChatUnavailableException on 404 (the room is gone or off).
     * @throws IllegalStateException on any other status that is not a 2xx or a redirect. The
     *     line may still have been posted (a 5xx can come after the save).
     */
    suspend fun send(chatId: Long, text: String) {
        val outcome = web.postWithAuthenticityToken(
            RavelryEndpoints.chatTalk(chatId),
            what = "Chat send to $chatId",
        ) {
            append("message", text)
            append("message_ts", messageTimestamp(now()))
        }
        // Only the length of a 2xx body is logged, never its text. The body is not read: a
        // 2xx is taken as sent until a live check shows what the site answers on an error.
        val bodyLength = (outcome as? WebFormOutcome.Ok)?.let { " (${it.body.length} chars)" }.orEmpty()
        AppLog.d("chat send -> ${outcome.status}$bodyLength")
        when {
            // A redirect is how a saved write usually looks, so it is success. Treating it as a
            // failure would invite a retry that posts the line twice.
            outcome is WebFormOutcome.Ok || outcome is WebFormOutcome.Redirected -> Unit
            outcome.status == HttpStatusCode.NotFound ->
                throw ChatUnavailableException("The chat is not available right now.")
            else -> error("Chat send returned ${outcome.status}")
        }
    }

    internal companion object {
        private val DAYS = DayOfWeek.entries.map { it.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }
        private val MONTHS = Month.entries.map { it.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }

        /**
         * The `message_ts` the site's script sends: `0-` and a JavaScript date string, such as
         * `0-Sat Dec 26 2026 21:55:57 GMT+0000 (Coordinated Universal Time)`. The `0` is the
         * script's user id, which it never sets. The site only echoes the value back to match
         * the sender's own line, so it is written in UTC.
         */
        fun messageTimestamp(at: Instant): String {
            val t = at.toLocalDateTime(TimeZone.UTC)
            fun two(n: Int) = n.toString().padStart(2, '0')
            return "0-${DAYS[t.dayOfWeek.ordinal]} ${MONTHS[t.month.ordinal]} ${two(t.day)} ${t.year} " +
                "${two(t.hour)}:${two(t.minute)}:${two(t.second)} GMT+0000 (Coordinated Universal Time)"
        }
    }
}
