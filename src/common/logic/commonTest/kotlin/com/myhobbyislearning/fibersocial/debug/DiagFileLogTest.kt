package com.myhobbyislearning.fibersocial.debug

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent

private class MemoryDiagStore : DiagFileStore {
    var text = ""
    var failAppend = false
    override fun append(text: String) {
        if (failAppend) error("disk full")
        this.text += text
    }
    override fun size(): Long = text.length.toLong()
    override fun readText(): String = text
    override fun replace(text: String) {
        this.text = text
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DiagFileLogTest {
    private val store = MemoryDiagStore()
    private var now = 1_798_701_909_007L // 2026-12-31T07:25:09.007Z

    @BeforeTest
    fun setUp() {
        DebugFlags.resetForTest()
        DiagFileLog.resetForTest()
        AppLog.sink = {}
    }

    @AfterTest
    fun tearDown() {
        DiagFileLog.resetForTest()
        DebugFlags.resetForTest()
        AppLog.sink = { println(it) }
    }

    @Test
    fun `a time stamp is UTC ISO 8601 with three digits of milliseconds`() {
        assertEquals("1970-01-01T00:00:00.000Z", DiagFileWriter.isoTimestamp(0L))
        assertEquals("2026-12-31T07:25:09.007Z", DiagFileWriter.isoTimestamp(now))
        assertEquals("2026-12-31T07:25:09.120Z", DiagFileWriter.isoTimestamp(now + 113))
    }

    @Test
    fun `a debug build writes one stamped line for each log line`() {
        DebugFlags.initDebugBuild(true)
        val scope = TestScope()
        DiagFileLog.install(store, scope, { now })
        AppLog.d("chat socket open")
        now += 5
        AppLog.d("chat socket closed")
        scope.runCurrent()
        assertEquals(
            "2026-12-31T07:25:09.007Z FiberSocial: chat socket open\n" +
                "2026-12-31T07:25:09.012Z FiberSocial: chat socket closed\n",
            store.text,
        )
    }

    @Test
    fun `a release build writes nothing and install does nothing`() {
        DebugFlags.initDebugBuild(false)
        val scope = TestScope()
        DiagFileLog.install(store, scope, { now })
        AppLog.d("chat socket open")
        AppLog.error("chat failed", IllegalStateException("x"))
        scope.runCurrent()
        assertEquals("", store.text)
    }

    @Test
    fun `a line is dropped when the build is not debug any more`() {
        DebugFlags.initDebugBuild(true)
        val scope = TestScope()
        DiagFileLog.install(store, scope, { now })
        DebugFlags.initDebugBuild(false)
        DiagFileLog.record("late")
        scope.runCurrent()
        assertEquals("", store.text)
    }

    @Test
    fun `the file keeps the newest half when it grows past the limit`() {
        val writer = DiagFileWriter(store, maxBytes = 400L)
        repeat(30) { writer.write("line $it", now) }
        assertTrue(store.size() <= 400L, "size ${store.size()}")
        val lines = store.text.trimEnd().lines()
        assertTrue(lines.isNotEmpty())
        assertTrue(lines.last().endsWith("line 29"))
        assertFalse(lines.first().endsWith("line 0"))
        assertTrue(lines.all { it.startsWith("2026-12-31T") }, "every line is whole")
    }

    @Test
    fun `an existing file counts toward the limit`() {
        store.text = "x".repeat(390) + "\n"
        val writer = DiagFileWriter(store, maxBytes = 400L)
        writer.write("new line", now)
        assertTrue(store.text.contains("new line"))
        assertTrue(store.size() < 400L)
    }

    @Test
    fun `a session cookie in a line is cut`() {
        val writer = DiagFileWriter(store)
        writer.write(
            "chat socket connect wss://host/path cookie ravelrys_pocketses=abc; rsigned=1",
            now,
        )
        assertEquals(
            "2026-12-31T07:25:09.007Z chat socket connect wss://host/path cookie [removed]\n",
            store.text,
        )
    }

    @Test
    fun `a failing store is swallowed`() {
        store.failAppend = true
        DiagFileWriter(store).write("anything", now)
        assertEquals("", store.text)
    }
}
