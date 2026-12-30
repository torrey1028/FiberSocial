package com.myhobbyislearning.fibersocial.debug

import com.myhobbyislearning.fibersocial.net.RequestTimingPlugin
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import io.ktor.client.request.get
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PerfLogTest {
    private val lines = mutableListOf<String>()

    @BeforeTest
    fun setUp() {
        DebugFlags.resetForTest()
        AppLog.sink = { lines += it }
    }

    @AfterTest
    fun tearDown() {
        DebugFlags.resetForTest()
        AppLog.sink = { println(it) }
    }

    @Test
    fun `timed logs a start and an end line and returns the result`() = runTest {
        DebugFlags.initDebugBuild(true)
        val result = PerfLog.timed("scenario") { 42 }
        assertEquals(42, result)
        assertEquals("FiberSocial: perf start scenario", lines[0])
        assertTrue(Regex("FiberSocial: perf end scenario \\d+ms").matches(lines[1]))
    }

    @Test
    fun `perf logging prints the perf lines but no other debug line`() = runTest {
        DebugFlags.initDebugBuild(false)
        DebugFlags.initPerfLogging(true)
        PerfLog.event("point")
        AppLog.d("other debug line")
        assertEquals(listOf("FiberSocial: perf event point"), lines)
        assertTrue(!DebugFlags.debugToolsAvailable)
    }

    @Test
    fun `a release build logs nothing`() = runTest {
        DebugFlags.initDebugBuild(false)
        PerfLog.timed("scenario") {}
        PerfLog.event("point")
        assertTrue(lines.isEmpty())
    }

    @Test
    fun `a release build logs no request line`() = runTest {
        DebugFlags.initDebugBuild(false)
        val client = HttpClient(inlineMockEngine { respondOk("x") }) { install(RequestTimingPlugin) }
        client.get("https://api.ravelry.com/groups/search.json")
        assertTrue(lines.isEmpty())
    }

    @Test
    fun `the request plugin logs method host and path without the user name or query`() = runTest {
        DebugFlags.initDebugBuild(true)
        val client = HttpClient(inlineMockEngine { respondOk("x") }) { install(RequestTimingPlugin) }
        client.get("https://api.ravelry.com/people/alice/groups.json?query=secret")
        val line = lines.single()
        assertTrue(Regex("FiberSocial: perf http GET api.ravelry.com/people/<user>/groups.json 200 \\d+ms").matches(line), line)
    }

    @Test
    fun `the request plugin hides the group and event permalinks`() = runTest {
        DebugFlags.initDebugBuild(true)
        val client = HttpClient(inlineMockEngine { respondOk("x") }) { install(RequestTimingPlugin) }
        client.get("https://www.ravelry.com/groups/knit-along-club")
        client.get("https://www.ravelry.com/events/spring-retreat")
        assertTrue(lines[0].contains("www.ravelry.com/groups/<group> 200"), lines[0])
        assertTrue(lines[1].contains("www.ravelry.com/events/<event> 200"), lines[1])
    }
}
