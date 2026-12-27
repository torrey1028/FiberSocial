package com.myhobbyislearning.fibersocial.net

import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient

/**
 * Runs the real OkHttp engine (the one the Android app ships) against local servers. The other
 * suites use `MockEngine` or CIO and never reach OkHttp.
 */
class RavelryOkHttpEngineTest {

    private val servers = mutableListOf<AutoCloseable>()

    @AfterTest
    fun tearDown() {
        servers.forEach { it.close() }
    }

    private fun appClient(): HttpClient = HttpClient(OkHttp) {
        installRavelryEngine()
        installRavelryDefaults()
    }

    private class Seen(val method: String, val path: String, val headers: Map<String, String>)

    private fun startHttpServer(seen: MutableList<Seen>): Int {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            seen += Seen(
                exchange.requestMethod,
                exchange.requestURI.path,
                exchange.requestHeaders.entries
                    .associate { it.key.lowercase() to it.value.first() },
            )
            exchange.requestBody.use { it.transferTo(java.io.OutputStream.nullOutputStream()) }
            when (exchange.requestURI.path) {
                "/post", "/get" -> {
                    exchange.responseHeaders.add("Location", "/login")
                    exchange.sendResponseHeaders(302, -1)
                }
                else -> {
                    val body = "login page".toByteArray()
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                }
            }
            exchange.close()
        }
        server.start()
        servers += AutoCloseable { server.stop(0) }
        return server.address.port
    }

    @Test
    fun `a POST answered with 302 is not followed`() = runBlocking {
        val seen = CopyOnWriteArrayList<Seen>()
        val port = startHttpServer(seen)
        appClient().use { client ->
            val response = client.post("http://127.0.0.1:$port/post") { setBody("a=b") }
            assertEquals(HttpStatusCode.Found, response.status)
            assertEquals("/login", response.headers[HttpHeaders.Location])
        }
        assertEquals(listOf("/post"), seen.map { it.path })
    }

    @Test
    fun `a GET answered with 302 is followed by the Ktor redirect plugin once`() = runBlocking {
        val seen = CopyOnWriteArrayList<Seen>()
        val port = startHttpServer(seen)
        appClient().use { client ->
            val response = client.get("http://127.0.0.1:$port/get")
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("/login", response.call.request.url.encodedPath)
        }
        assertEquals(listOf("/get", "/login"), seen.map { it.path })
    }

    @Test
    fun `the engine pings every 30 seconds and does not retry a dropped connection by itself`() {
        val client = OkHttpClient.Builder().apply { configureRavelryOkHttp() }.build()
        assertEquals(30_000, client.pingIntervalMillis)
        assertEquals(false, client.retryOnConnectionFailure)
    }

    @Test
    fun `the hand set Cookie header and the User-Agent arrive`() = runBlocking {
        val seen = CopyOnWriteArrayList<Seen>()
        val port = startHttpServer(seen)
        appClient().use { client ->
            client.get("http://127.0.0.1:$port/ok") {
                header(HttpHeaders.Cookie, "session=abc")
            }
        }
        val request = seen.single()
        assertEquals("session=abc", request.headers["cookie"])
        assertEquals(RAVELRY_USER_AGENT, request.headers["user-agent"])
    }

    /**
     * Serves one request normally and keeps the connection open, then reads the next request
     * on that connection and closes it without an answer: a dropped pooled connection. Every
     * later connection answers normally. [posts] counts each POST and [reads] each GET the
     * server read. The server sends `Content-Length` bodies only, which is all Ktor needs here.
     */
    private fun startDroppingServer(
        posts: AtomicInteger,
        reads: AtomicInteger = AtomicInteger(),
    ): Int {
        val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val dropped = AtomicInteger(0)
        val thread = Thread {
            while (!socket.isClosed) {
                val connection = try {
                    socket.accept()
                } catch (e: java.io.IOException) {
                    return@Thread
                }
                Thread { serve(connection, posts, reads, dropped) }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }
        thread.start()
        servers += AutoCloseable { socket.close() }
        return socket.localPort
    }

    private fun serve(
        connection: Socket,
        posts: AtomicInteger,
        reads: AtomicInteger,
        dropped: AtomicInteger,
    ) {
        connection.use {
            val input = connection.getInputStream()
            var requests = 0
            while (true) {
                val head = readHead(input) ?: return
                val length = Regex("(?i)content-length: (\\d+)").find(head)?.groupValues?.get(1)
                    ?.toInt() ?: 0
                input.readNBytes(length)
                if (head.startsWith("POST")) posts.incrementAndGet()
                if (head.startsWith("GET")) reads.incrementAndGet()
                requests++
                if (requests == 2 && dropped.compareAndSet(0, 1)) return
                val body = "ok"
                connection.getOutputStream().write(
                    "HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\n\r\n$body"
                        .toByteArray(),
                )
                connection.getOutputStream().flush()
            }
        }
    }

    private fun readHead(input: java.io.InputStream): String? {
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val next = input.read()
            if (next < 0) return null
            head.append(next.toChar())
        }
        return head.toString()
    }

    @Test
    fun `a POST on a dropped pooled connection is not sent again`() = runBlocking {
        val posts = AtomicInteger(0)
        val port = startDroppingServer(posts)
        appClient().use { client ->
            client.post("http://127.0.0.1:$port/first") { setBody("one") }.bodyAsText()
            val failure = runCatching {
                client.post("http://127.0.0.1:$port/second") { setBody("two") }
            }.exceptionOrNull()
            assertTrue(failure is java.io.IOException, "expected an IOException but got $failure")
        }
        assertEquals(2, posts.get(), "the dropped POST must not be repeated")
    }

    @Test
    fun `a GET on a dropped pooled connection is sent again once`() = runBlocking {
        val reads = AtomicInteger(0)
        val port = startDroppingServer(AtomicInteger(0), reads)
        appClient().use { client ->
            client.get("http://127.0.0.1:$port/first").bodyAsText()
            assertEquals("ok", client.get("http://127.0.0.1:$port/second").bodyAsText())
        }
        assertEquals(3, reads.get(), "first, the dropped second and its single retry")
    }

    @Test
    fun `a GET answered with 500 or 401 is not sent again`() = runBlocking {
        val seen = CopyOnWriteArrayList<Seen>()
        val port = startStatusServer(seen)
        appClient().use { client ->
            val base = "http://127.0.0.1:$port"
            assertEquals(HttpStatusCode.InternalServerError, client.get("$base/500").status)
            assertEquals(HttpStatusCode.Unauthorized, client.get("$base/401").status)
        }
        assertEquals(listOf("/500", "/401"), seen.map { it.path })
    }

    @Test
    fun `a GET that times out waiting for an answer is not sent again`() = runBlocking {
        val reads = AtomicInteger(0)
        val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        servers += AutoCloseable { socket.close() }
        val held = CopyOnWriteArrayList<Socket>()
        servers += AutoCloseable { held.forEach { it.close() } }
        Thread {
            while (!socket.isClosed) {
                val connection = try {
                    socket.accept()
                } catch (e: java.io.IOException) {
                    return@Thread
                }
                held += connection
                Thread {
                    if (readHead(connection.getInputStream()) != null) reads.incrementAndGet()
                }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }.start()
        val client = HttpClient(OkHttp) {
            installRavelryEngine()
            installRavelryDefaults()
            install(HttpTimeout) { socketTimeoutMillis = 300 }
        }
        client.use {
            val failure = runCatching { it.get("http://127.0.0.1:${socket.localPort}/slow") }
                .exceptionOrNull()
            assertTrue(failure is java.io.IOException, "expected an IOException but got $failure")
        }
        assertEquals(1, reads.get(), "a read timeout must not be retried")
    }

    private fun startStatusServer(seen: MutableList<Seen>): Int {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            seen += Seen(exchange.requestMethod, exchange.requestURI.path, emptyMap())
            exchange.sendResponseHeaders(exchange.requestURI.path.removePrefix("/").toInt(), -1)
            exchange.close()
        }
        server.start()
        servers += AutoCloseable { server.stop(0) }
        return server.address.port
    }
}
