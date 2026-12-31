package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.MessageReadScopeRequiredException
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.DEFAULT_MESSAGES_PAGE_SIZE
import com.myhobbyislearning.fibersocial.feed.MessagesPage
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.net.Paginator
import com.myhobbyislearning.fibersocial.net.RavelryEndpoints
import com.myhobbyislearning.fibersocial.net.RavelryJsonTransport
import com.myhobbyislearning.fibersocial.net.lenientJson
import com.myhobbyislearning.fibersocial.net.offMain
import io.ktor.http.Parameters
import kotlinx.serialization.Serializable

/**
 * The private-messages domain: listing, reading, marking, sending, replying, filing and
 * deleting. [com.myhobbyislearning.fibersocial.feed.RavelryApiClient] delegates here and
 * keeps the caller-facing contract of each call in its KDoc.
 *
 * Takes the shared JSON transport, so auth, refresh and 403 handling stay in one place.
 */
internal class MessagesApi(
    private val json: RavelryJsonTransport,
) {

    suspend fun getMessages(
        folder: MessageFolder,
        page: Int = 1,
        pageSize: Int = DEFAULT_MESSAGES_PAGE_SIZE,
        unreadOnly: Boolean = false,
        full: Boolean = false,
        search: String? = null,
    ): MessagesPage {
        val raw = withMessageReadScopeMessage {
            // Only `output_format` — NOT `format`, which is Rails-reserved.
            // See `RavelryApiClient.getMessages`.
            json.get(RavelryEndpoints.MESSAGES_LIST) {
                append("folder", folder.wireName)
                append("sort", "time_")
                append("page", page.toString())
                append("page_size", pageSize.toString())
                if (unreadOnly) append("unread_only", "1")
                // Free text goes through the parameters builder, which encodes it; it is
                // never joined into the URL by hand. A blank query is no filter at all.
                search?.trim()?.takeIf { it.isNotEmpty() }?.let { append("search", it) }
                if (full) append("output_format", "full")
            }
        }
        val response = offMain {
            lenientJson.decodeFromString<MessagesResponse>(raw)
                .let { it.copy(messages = it.messages.map(Message::withParsedBody)) }
        }
        val paginator = response.paginator
        return MessagesPage(
            messages = response.messages,
            page = paginator?.page ?: page,
            hasMore = paginator != null && paginator.page < paginator.pageCount,
        )
    }

    suspend fun getMessage(messageId: Long): Message {
        val raw = withMessageReadScopeMessage {
            json.get(RavelryEndpoints.message(messageId))
        }
        return offMain { lenientJson.decodeFromString<MessageResponse>(raw).message.withParsedBody() }
    }

    suspend fun markMessageRead(messageId: Long) {
        withMessageReadScopeMessage {
            // Automatic, not a user action: wait for a running pause.
            json.post(RavelryEndpoints.messageMarkRead(messageId), waitForPause = true)
        }
    }

    suspend fun markMessageUnread(messageId: Long) {
        withMessageReadScopeMessage {
            json.post(RavelryEndpoints.messageMarkUnread(messageId))
        }
    }

    suspend fun sendMessage(recipientUsername: Username, subject: String, content: String): Message {
        val raw = withMessagingForbiddenMessage {
            json.post(RavelryEndpoints.MESSAGES_CREATE, form = messageBody(subject, content, recipientUsername))
        }
        return offMain { lenientJson.decodeFromString<MessageResponse>(raw).message.withParsedBody() }
    }

    suspend fun replyToMessage(messageId: Long, subject: String, content: String): Message {
        val raw = withMessagingForbiddenMessage {
            // No recipient: the endpoint derives it from the parent message.
            json.post(RavelryEndpoints.messageReply(messageId), form = messageBody(subject, content, recipientUsername = null))
        }
        return offMain { lenientJson.decodeFromString<MessageResponse>(raw).message.withParsedBody() }
    }

    suspend fun archiveMessage(messageId: Long) {
        json.post(RavelryEndpoints.messageArchive(messageId))
    }

    suspend fun unarchiveMessage(messageId: Long) {
        json.post(RavelryEndpoints.messageUnarchive(messageId))
    }

    suspend fun deleteMessage(messageId: Long) {
        json.delete(RavelryEndpoints.message(messageId))
    }

    /**
     * Builds the request body for [sendMessage] / [replyToMessage].
     *
     * UNRESOLVED DOC AMBIGUITY (#367) — form-encoded body vs raw JSON body. Ravelry's
     * parameter table for create/reply lists a single parameter, `data`, of type
     * `Message (POST)`, described as "Message JSON object". Taken literally that could
     * mean three different requests, and we had no live token to try them.
     *
     * We send a FORM-ENCODED body with the `Message (POST)` fields FLAT at the top level
     * (`subject`, `content`, `recipient_username`). Reasoning, in the order it actually
     * decided the question:
     *
     *  1. The one worked example the docs give for ANY `data`-typed endpoint —
     *     `bundles/create`, likewise documented as `data / Bundle (POST)` — is written as
     *     `/people/username/bundles/create.json { "name": "...", "notes": "..." }`. The
     *     object's keys sit at the TOP LEVEL of the request body; nothing is nested under
     *     a key literally named `data`. So `data` is the doc generator's label for "the
     *     request body", not a parameter name to send. That rules out the third reading
     *     (`data={"subject":...}`), which was the most likely thing to get wrong.
     *  2. Between the remaining two — a JSON body vs a form body — Rails makes them
     *     equivalent at the point that matters. Both a `application/json` body and an
     *     `application/x-www-form-urlencoded` body are parsed into the SAME `params` hash,
     *     so a controller reading `params[:subject]` cannot tell them apart. The docs'
     *     top-level-keys example tells us the controller reads top-level params, and form
     *     encoding delivers exactly those.
     *  3. Given the two are equivalent, form encoding is what every other write on this
     *     client already sends (`postReply`, `createTopic`, `postProjectComment`), so it
     *     is the shape with production evidence behind it — `postProjectComment` posts
     *     flat form fields to `comments/create.json` and works today.
     *
     * WHAT IS NOT UNCERTAIN: [subject] and [content] are user-authored free text and go in
     * the BODY, never in `url.parameters`. Bodies run to multiple KB (request-line 414s)
     * and query strings are recorded in server access logs. That constraint holds for
     * either encoding and is the recurring bug this comment exists to prevent.
     *
     * RESIDUAL RISK, and it is small and safe: the only way form encoding loses is if the
     * controller ignores `params` and parses `request.raw_post` as JSON itself. That fails
     * LOUDLY — a validation error or a 4xx on the send — not silently, so no message can
     * be delivered blank or to the wrong person by this choice.
     *
     * TO SETTLE IT: one authenticated `POST /messages/create.json` with a form body. If it
     * returns the created message, this is right and this comment can shrink to a line. If
     * it errors, switch `setBody` to a JSON body of the same three keys and
     * `contentType(ContentType.Application.Json)` — a two-line change, deliberately kept
     * that small by building the body here in one place instead of at both call sites.
     *
     * @param recipientUsername Omitted entirely for a reply, where the endpoint derives the
     *   recipient from the parent. NOTE the docs name this field inconsistently: the field
     *   row says `recipient_username` while its own description says "one of
     *   recipient_user_id or recipient_login". We send `recipient_username`, the name in
     *   the row itself and the one third-party clients use.
     */
    private fun messageBody(subject: String, content: String, recipientUsername: Username?) =
        Parameters.build {
            recipientUsername?.let { append("recipient_username", it.value) }
            append("subject", subject)
            append("content", content)
        }

    /**
     * Replaces the generic "Permission denied for /path" text on a messaging 403 with copy
     * that names both things it can actually mean (issue #367).
     *
     * THE TWO 403s CANNOT BE TOLD APART, and conflating them is the trap this exists for:
     *
     *  (a) MESSAGING DISABLED — Ravelry documents create and reply as returning 403 "if
     *      either the sender or the recipient has Ravelry messaging disabled in their
     *      profile". Nothing the user can do in this app fixes it, and re-authenticating
     *      certainly does not.
     *  (b) STALE TOKEN SCOPE — `message-write` is in `SCOPE` (`RavelryAuthManager.kt:23`)
     *      and must NOT be changed, but tokens minted before it was added lack it and 403
     *      until the user signs out and back in. Here re-authenticating is the ONLY fix.
     *
     * Both arrive as a bare 403. Ravelry sends explanatory `errors` in the body for (a),
     * but [RavelryJsonTransport] discards the body when it throws, so the client genuinely
     * cannot classify these — hence copy that names both rather than guessing one and
     * being confidently wrong half the time.
     *
     * A HEURISTIC FOR #374 IF IT EVER NEEDS TO DISAMBIGUATE: cause (b) is per-TOKEN, so it
     * fails EVERY `message-write` call — [archiveMessage] and [deleteMessage] included.
     * Cause (a) is per-CONVERSATION, so it fails only create/reply while archive still
     * succeeds. A silent archive of any message the user already has distinguishes them
     * without asking the user anything.
     *
     * WHAT MUST NOT HAPPEN: neither cause is session expiry. [RavelryJsonTransport] already
     * gets this right — 403 becomes [ForbiddenException] and is never retried or refreshed
     * into [com.myhobbyislearning.fibersocial.auth.SessionExpiredException] (issue #82) —
     * and the message below deliberately contains no "403"/"401" digits, because
     * `FeedErrorState` pattern-matches those in error text to route to the session-expired
     * UI. Leaking the digits here would drop the user into a forced logout for a permission
     * problem.
     */
    private suspend fun <T> withMessagingForbiddenMessage(block: suspend () -> T): T =
        try {
            block()
        } catch (e: ForbiddenException) {
            // ForbiddenException carries only a message, so replacing it drops the path
            // the generic text named. A debug build logs that message, so a bug report from
            // one shows whether create or reply was refused. A release build logs only the
            // exception class, so the path is not kept there.
            AppLog.error("messaging forbidden", e)
            throw ForbiddenException(messagingForbiddenMessage())
        }

    /**
     * Turns Ravelry's "message-read scope is required" 403 into
     * [MessageReadScopeRequiredException], whose copy tells the user to sign out and back in
     * (#396). Used by every message call that reads or marks: list, show, mark_read,
     * mark_unread.
     *
     * Only that exact refusal is translated. The 403 body names the missing scope, so a
     * 403 for another reason (for example an ownership refusal) stays a plain
     * [ForbiddenException]. Sign-in advice would be wrong for it.
     *
     * The fix is a new sign-in, not a refresh. Ravelry fixes the scopes when it issues a
     * token. The copy has no "403"/"401" digits, because `FeedErrorState` matches those to
     * show the session-expired UI. A dead token is a different failure. It arrives as
     * [com.myhobbyislearning.fibersocial.auth.SessionExpiredException], which this catch
     * does not touch.
     */
    private suspend fun <T> withMessageReadScopeMessage(block: suspend () -> T): T =
        try {
            block()
        } catch (e: ForbiddenException) {
            if (e.responseBody?.contains("message-read scope", ignoreCase = true) != true) throw e
            AppLog.error("message read needs message-read scope", e)
            throw MessageReadScopeRequiredException(
                "Your sign-in predates FiberSocial's permission to read your Ravelry " +
                    "messages. Sign out and back in to fix it.",
            )
        }

    private fun messagingForbiddenMessage(): String =
        "Ravelry wouldn't deliver this message. Either this person isn't accepting " +
            "private messages, or your sign-in predates messaging permission — signing " +
            "out and back in fixes that second case."

    @Serializable private data class MessagesResponse(
        val messages: List<Message> = emptyList(),
        val paginator: Paginator? = null,
    )
    @Serializable private data class MessageResponse(val message: Message)
}
