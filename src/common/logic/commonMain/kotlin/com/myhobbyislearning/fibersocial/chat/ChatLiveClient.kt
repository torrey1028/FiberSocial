package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.describeSessionCookie
import com.myhobbyislearning.fibersocial.debug.describeUrlForLog
import com.myhobbyislearning.fibersocial.net.RavelryEndpoints
import com.myhobbyislearning.fibersocial.net.RavelryWebTransport
import com.myhobbyislearning.fibersocial.net.isEngineHandshakeRefusal
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** What a live socket reports: it is open, or a line arrived. */
internal sealed interface ChatLiveEvent {
    /** The handshake finished and the socket is open. */
    data object Open : ChatLiveEvent

    /** A frame with a line (or a join or leave notice) arrived. */
    data class Line(val frame: ChatLiveFrame) : ChatLiveEvent
}

/** The live socket of one chat room. A fake replaces it in tests. */
internal interface ChatLiveClient {
    /**
     * Opens one socket session to the room and reports it as a cold flow. The flow emits
     * [ChatLiveEvent.Open], then a [ChatLiveEvent.Line] per frame. It ends normally when the
     * server closes the socket and throws when the connection fails. Cancelling the collector
     * closes the session. It does not reconnect: the caller decides when to try again.
     *
     * @param lastEventId The [ChatLiveFrame.eventId] of the last frame seen, or null.
     * @throws SessionExpiredException when there is no session cookie, the handshake answers 401,
     *   or it lands on the login page (a redirect to it, or a 200 page after the client followed one).
     * @throws ForbiddenException when the handshake answers 403 (not session expiry).
     */
    fun connect(chatId: Long, lastEventId: String?): Flow<ChatLiveEvent>
}

/**
 * The failure of a handshake that did not upgrade, and the status the server answered. [status]
 * is null when the engine reports an answer that is not a 101 but gives no status (iOS).
 */
internal class ChatSocketHandshakeException(val status: Int?, cause: Throwable?) :
    Exception("The chat socket handshake answered ${status ?: "an error"}", cause) {
    /**
     * The server refused the request: a 4xx, or an answer with no status. A 5xx is a server or
     * proxy fault that says nothing about the resume id, so it is not a refusal. On iOS every
     * non-101 answer has no status (Ktor's Darwin engine does not pass it on, see
     * `isEngineHandshakeRefusal`), so a 5xx there counts as refused and drops the id.
     */
    val refused: Boolean get() = status == null || status in 400..499
}

/**
 * Tries in a row that sent a resume id and never opened, after which the id is dropped. A try
 * that failed with no network (`isNoNetworkFailure`) is not counted, so a dead spot of any length
 * keeps the id; a server refusal drops it at once (see [ChatSocketHandshakeException.refused]).
 */
internal const val RESUME_ID_MAX_FAILED_TRIES = 3

/**
 * The [ChatLiveClient] on Ktor's WebSocket plugin.
 *
 * The socket runs on [socketClient], a client derived from the shared one with
 * `HttpClient.config { }`. It shares the engine, the User-Agent and the other plugins with the
 * shared client, and does not change any of them. The handshake is a GET, so the inherited
 * `HttpRequestRetry` may repeat it once after a connection error: a connect can take two
 * handshake attempts before it reports a failure. **It is never closed**: a derived client keeps
 * the parent's engine management, so closing it would close the shared engine and every later
 * Ravelry call would fail. A session ends by cancelling its own scope.
 *
 * @param httpClient The shared Ravelry client.
 * @param web Source of the session cookie, read for each connect so a new login is used.
 * @param socketTimeoutMillis The socket timeout of this client. A quiet room sends nothing for
 *   a long time, so the shared client's 30 s would drop it.
 * @param pingIntervalMillis The WebSocket ping of the plugin (not used by OkHttp, which takes
 *   its ping from the engine settings; see `installRavelryEngine`).
 * @param url Builds the handshake URL. Tests point it at a local server.
 */
internal class KtorChatLiveClient(
    httpClient: HttpClient,
    private val web: RavelryWebTransport,
    socketTimeoutMillis: Long = SOCKET_TIMEOUT_MILLIS,
    pingIntervalMillis: Long = PING_INTERVAL_MILLIS,
    private val url: (chatId: Long, lastEventId: String?) -> String = RavelryEndpoints::chatSocket,
) : ChatLiveClient {

    private val socketClient: HttpClient = httpClient.config {
        install(WebSockets) {
            this.pingIntervalMillis = pingIntervalMillis
        }
        // A second install of the plugin adds this block to the shared one, so only the socket
        // timeout changes, and only on this client. The request timeout does not apply to a
        // WebSocket request.
        install(HttpTimeout) {
            this.socketTimeoutMillis = socketTimeoutMillis
        }
    }

    override fun connect(chatId: Long, lastEventId: String?): Flow<ChatLiveEvent> = flow {
        val cookie = web.sessionCookie()
        val target = url(chatId, lastEventId)
        AppLog.d("chat socket connect ${describeUrlForLog(target)} cookie ${describeSessionCookie(cookie)}")
        val session = try {
            socketClient.webSocketSession(target) {
                header(HttpHeaders.Cookie, cookie)
                header(HttpHeaders.SecWebSocketProtocol, SUBPROTOCOL)
            }
        } catch (e: Exception) {
            throw handshakeFailure(e)
        }
        try {
            emit(ChatLiveEvent.Open)
            for (frame in session.incoming) {
                if (frame !is Frame.Text) continue
                val raw = frame.readText()
                val parsed = ChatLiveFrameParser.parse(raw)
                if (parsed == null) {
                    AppLog.d("chat socket skipped a frame: ${ChatLiveFrameParser.describeShape(raw)}")
                } else {
                    emit(ChatLiveEvent.Line(parsed))
                }
            }
        } finally {
            // Ends this session only. Never close socketClient (see the class comment).
            session.cancel()
        }
    }

    /**
     * Maps a handshake failure. Session expiry (the re-login path) is a 401, a redirect to the
     * login page (the rule of [RavelryWebTransport.isLoginRedirect]) and a 200: the shared
     * client follows redirects, so a redirect to the login page ends as a 200 page where a
     * socket was expected, and the socket never answers 200 on its own. A 403 is a refusal.
     * Anything else passes through.
     */
    private fun handshakeFailure(e: Exception): Exception {
        val status = handshakeStatus(e) ?: return e
        val code = status.code ?: return ChatSocketHandshakeException(null, e)
        return when {
            code == HttpStatusCode.Unauthorized.value ->
                SessionExpiredException("The chat socket answered 401")
            code == HttpStatusCode.Forbidden.value -> ForbiddenException("The chat socket answered 403")
            code == HttpStatusCode.OK.value ->
                SessionExpiredException("The chat socket answered a page (a followed redirect to login)")
            code in 300..399 && web.isLoginLocation(status.location) ->
                SessionExpiredException("The chat socket redirected to login")
            else -> ChatSocketHandshakeException(code, e)
        }
    }

    private class HandshakeStatus(val code: Int?, val location: String?)

    private fun handshakeStatus(e: Throwable): HandshakeStatus? {
        var cause: Throwable? = e
        while (cause != null) {
            if (cause is ResponseException) {
                val response = cause.response
                return HandshakeStatus(response.status.value, response.headers[HttpHeaders.Location])
            }
            // The engine's own shape of a handshake the server answered with an error and no
            // status (Darwin: NSURLErrorBadServerResponse, no response). Nothing else is known.
            if (isEngineHandshakeRefusal(cause)) return HandshakeStatus(null, null)
            // CIO: "expected status code 101 but was 403". OkHttp: "Expected HTTP 101 response but
            // was '403 Forbidden'". Neither names a Location, so only a ResponseException can
            // show a redirect target.
            STATUS_IN_MESSAGE.find(cause.message.orEmpty())?.let {
                return HandshakeStatus(it.groupValues[1].toInt(), null)
            }
            cause = cause.cause
        }
        return null
    }

    internal companion object {
        /** The Nchan subprotocol; without it the server sends no message ids. */
        const val SUBPROTOCOL = "ws+meta.nchan"

        /** Long enough that a quiet room is never dropped by the read timeout (see the note). */
        const val SOCKET_TIMEOUT_MILLIS = HttpTimeoutConfig.INFINITE_TIMEOUT_MS

        /** How often a ping proves the connection is alive. */
        const val PING_INTERVAL_MILLIS = 30_000L

        private val STATUS_IN_MESSAGE = Regex("""101 (?:response )?but was '?(\d{3})""")
    }
}
