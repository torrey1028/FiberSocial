package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.net.RAVELRY_USER_AGENT
import com.myhobbyislearning.fibersocial.net.RavelryWebTransport
import com.myhobbyislearning.fibersocial.net.installRavelryDefaults
import io.ktor.client.HttpClient
import com.myhobbyislearning.fibersocial.net.installRavelryEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Runs [KtorChatLiveClient] on OkHttp, the engine the Android app ships, against a local
 * WebSocket server (a copy of the one in `ChatLiveSocketTest`, which runs on CIO in `:common`
 * `jvmTest`; the two source sets share no code).
 */
class ChatLiveOkHttpSocketTest {

    /** A bare WebSocket server (RFC 6455) that handles one text frame per connection. */
    private class NchanLikeServer(private val handshakeStatus: Int = 101) : AutoCloseable {
        private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val port get() = server.localPort
        val handshakes = CopyOnWriteArrayList<Map<String, String>>()
        val targets = CopyOnWriteArrayList<String>()

        /** The frame is sent only after this is counted down: a quiet room until then. */
        val release = CountDownLatch(1)

        /** Counted down when the client has closed the connection after the handshake. */
        val closedByClient = CountDownLatch(1)

        init {
            Thread {
                while (!server.isClosed) {
                    val socket = try {
                        server.accept()
                    } catch (e: java.io.IOException) {
                        return@Thread
                    }
                    Thread { serve(socket) }.apply { isDaemon = true }.start()
                }
            }.apply { isDaemon = true }.start()
        }

        private fun serve(socket: Socket) {
            socket.use {
            val (target, headers) = readRequest(it.getInputStream()) ?: return
            targets += target
            val out = it.getOutputStream()
            if (headers["upgrade"] == null || target.startsWith("/login")) {
                val body = "plain"
                out.write("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
                out.flush()
                return
            }
            handshakes += headers
            // 0: hang up without an answer.
            if (handshakeStatus == 0) return
            if (handshakeStatus != 101) {
                val location = if (handshakeStatus in 300..399) "Location: /login\r\n" else ""
                out.write("HTTP/1.1 $handshakeStatus X\r\n${location}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                out.flush()
                return
            }
            val accept = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-1")
                    .digest((headers.getValue("sec-websocket-key") + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
            )
            val protocol = headers["sec-websocket-protocol"]?.let { p -> "Sec-WebSocket-Protocol: $p\r\n" }.orEmpty()
            out.write(
                ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: $accept\r\n$protocol\r\n").toByteArray(),
            )
            out.flush()
            if (!release.await(10, TimeUnit.SECONDS)) return
            firstFrame?.let { junk ->
                val bytes = junk.toByteArray()
                out.write(byteArrayOf(0x81.toByte()) + lengthBytes(bytes.size) + bytes)
            }
            val payload = rawFrame(1).toByteArray()
            out.write(byteArrayOf(0x81.toByte()) + lengthBytes(payload.size) + payload)
            out.flush()
            // Keep the socket open and read until the client goes away: its close frame (0x88,
            // the one frame it sends here) or the end of the stream.
            val input = it.getInputStream()
            try { while (true) { val b = input.read(); if (b < 0 || b == 0x88) break } } catch (_: java.io.IOException) {}
            closedByClient.countDown()
            }
        }

        /** A frame sent before the real one, to show that a bad frame is skipped. */
        @Volatile var firstFrame: String? = null
        var frameId = 17076845L
        private fun rawFrame(@Suppress("UNUSED_PARAMETER") n: Int) = liveFrameText(frameId)

        private fun lengthBytes(n: Int): ByteArray = when {
            n < 126 -> byteArrayOf(n.toByte())
            else -> byteArrayOf(126, (n shr 8).toByte(), n.toByte())
        }

        private fun readRequest(input: InputStream): Pair<String, Map<String, String>>? {
            val buffer = ByteArrayOutputStream()
            while (!buffer.toString(Charsets.ISO_8859_1).endsWith("\r\n\r\n")) {
                val b = input.read()
                if (b < 0) return null
                buffer.write(b)
            }
            val lines = buffer.toString(Charsets.ISO_8859_1).split("\r\n").filter { l -> l.isNotEmpty() }
            val headers = lines.drop(1).associate { l ->
                l.substringBefore(':').trim().lowercase() to l.substringAfter(':').trim()
            }
            return lines.first().split(" ")[1] to headers
        }

        override fun close() = server.close()
    }

    private val closeables = mutableListOf<AutoCloseable>()

    @AfterTest
    fun tearDown() = closeables.forEach { it.close() }

    private fun server(status: Int = 101) = NchanLikeServer(status).also { closeables += it }

    /** The shared client of the app on OkHttp, with its socket timeout cut so a test can outlast it. */
    private fun sharedClient(socketTimeoutMillis: Long = 100): HttpClient = HttpClient(OkHttp) {
        installRavelryEngine()
        installRavelryDefaults()
        install(HttpTimeout) { this.socketTimeoutMillis = socketTimeoutMillis }
    }.also { closeables += AutoCloseable { it.close() } }

    private fun liveClient(
        shared: HttpClient,
        server: NchanLikeServer,
        socketTimeoutMillis: Long = KtorChatLiveClient.SOCKET_TIMEOUT_MILLIS,
    ) = KtorChatLiveClient(
        shared,
        RavelryWebTransport(shared, FakeFeedTokenStorage()),
        socketTimeoutMillis = socketTimeoutMillis,
        pingIntervalMillis = 0,
        url = { id, last -> "ws://127.0.0.1:${server.port}/nchan/sub?id=chat$id" + last?.let { "&last_event_id=$it" }.orEmpty() },
    )

    @Test
    fun `the handshake carries the subprotocol the cookie and the user agent`() = runBlocking<Unit> {
        val server = server()
        server.release.countDown()
        val events = liveClient(sharedClient(), server).connect(25058, "5:1").take(2).toList()
        assertEquals(ChatLiveEvent.Open, events[0])
        val line = assertIs<ChatLiveEvent.Line>(events[1])
        assertEquals(17076845L, line.frame.chatMessageId)
        val headers = server.handshakes.single()
        assertEquals("ws+meta.nchan", headers["sec-websocket-protocol"])
        assertEquals("sess=test", headers["cookie"])
        assertEquals(RAVELRY_USER_AGENT, headers["user-agent"])
        assertEquals("/nchan/sub?id=chat25058&last_event_id=5:1", server.targets.single())
    }

    @Test
    fun `a quiet socket outlives three times the shared socket timeout`() = runBlocking<Unit> {
        val server = server()
        val shared = sharedClient(socketTimeoutMillis = 100)
        val events = withTimeout(10_000) {
            val collected = liveClient(shared, server).connect(1, null)
            val result = async(Dispatchers.Default) { collected.take(2).toList() }
            // Real time passes with nothing on the socket: three times the shared timeout.
            withContext(Dispatchers.Default) { delay(300) }
            server.release.countDown()
            result.await()
        }
        assertIs<ChatLiveEvent.Line>(events[1])
    }

    @Test
    fun `OkHttp does not apply the socket timeout to an open socket`() = runBlocking<Unit> {
        val server = server()
        val shared = sharedClient(socketTimeoutMillis = 100)
        // The control: the short timeout is on the socket client itself and the quiet socket
        // still survives three times that. OkHttp's read timeout covers the handshake only, so
        // the socket client's own timeout is a safeguard, not what keeps the socket open.
        val events = withTimeout(10_000) {
            val result = async(Dispatchers.Default) {
                liveClient(shared, server, socketTimeoutMillis = 100).connect(1, null).take(2).toList()
            }
            withContext(Dispatchers.Default) { delay(300) }
            server.release.countDown()
            result.await()
        }
        assertIs<ChatLiveEvent.Line>(events[1])
    }

    @Test
    fun `a frame that is not a chat frame is skipped and the next one arrives`() = runBlocking<Unit> {
        val server = server()
        server.firstFrame = "not a chat frame"
        server.release.countDown()
        val events = liveClient(sharedClient(), server).connect(1, null).take(2).toList()
        assertEquals(ChatLiveEvent.Open, events[0])
        assertEquals(17076845L, assertIs<ChatLiveEvent.Line>(events[1]).frame.chatMessageId)
    }

    @Test
    fun `a refused connection passes through as it is`() = runBlocking<Unit> {
        val client = liveClient(sharedClient(), server(0))
        val failure = assertFailsWith<Exception> { client.connect(1, null).first() }
        assertTrue(failure !is SessionExpiredException && failure !is ForbiddenException)
    }

    @Test
    fun `a 401 handshake is session expiry and a 403 is a refusal`() = runBlocking<Unit> {
        assertFailsWith<SessionExpiredException> {
            liveClient(sharedClient(), server(401)).connect(1, null).first()
        }
        assertFailsWith<ForbiddenException> {
            liveClient(sharedClient(), server(403)).connect(1, null).first()
        }
        val other = assertFailsWith<ChatSocketHandshakeException> {
            liveClient(sharedClient(), server(500)).connect(1, null).first()
        }
        assertEquals(500, other.status)
    }

    @Test
    fun `a login page answer is session expiry and a bare redirect is left to the history read`() =
        runBlocking<Unit> {
            assertFailsWith<SessionExpiredException> {
                liveClient(sharedClient(), server(200)).connect(1, null).first()
            }
            // OkHttp does not follow a redirect on a WebSocket and its message names no Location,
            // so the target cannot be checked: the failure counts, and the view model reads the
            // room after five of them (that read finds an expired session).
            val redirect = assertFailsWith<ChatSocketHandshakeException> {
                liveClient(sharedClient(), server(302)).connect(1, null).first()
            }
            assertEquals(302, redirect.status)
        }

    @Test
    fun `cancelling the collector closes the connection on the server`() = runBlocking<Unit> {
        val server = server()
        server.release.countDown()
        liveClient(sharedClient(), server).connect(1, null).take(1).toList()
        assertTrue(server.closedByClient.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun `the socket client leaves the shared client as it was and never closes its engine`() = runBlocking<Unit> {
        val server = server()
        server.release.countDown()
        val shared = sharedClient()
        liveClient(shared, server).connect(1, null).take(1).toList()
        // The plugin sits on the derived client only, and the shared engine still answers.
        assertNull(shared.pluginOrNull(WebSockets))
        val answer = shared.get("http://127.0.0.1:${server.port}/page")
        assertEquals(HttpStatusCode.OK, answer.status)
        assertEquals("plain", answer.bodyAsText())
    }
}
