package com.myhobbyislearning.fibersocial.debug

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppLogTest {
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
    fun `d prints with the prefix in a debug build`() {
        DebugFlags.initDebugBuild(true)
        AppLog.d("hello")
        assertEquals(listOf("FiberSocial: hello"), lines)
    }

    @Test
    fun `d prints nothing in a release build`() {
        DebugFlags.initDebugBuild(false)
        AppLog.d("secret")
        assertTrue(lines.isEmpty())
    }

    @Test
    fun `d prints nothing when the build type is not set`() {
        AppLog.d("secret")
        assertTrue(lines.isEmpty())
    }

    @Test
    fun `error prints only the class name in a release build`() {
        DebugFlags.initDebugBuild(false)
        AppLog.error("load failed", IllegalStateException("user yarnie not found"))
        assertEquals(listOf("FiberSocial: load failed: IllegalStateException"), lines)
    }

    @Test
    fun `error adds the message in a debug build`() {
        DebugFlags.initDebugBuild(true)
        AppLog.error("load failed", IllegalStateException("boom"))
        assertEquals(listOf("FiberSocial: load failed: IllegalStateException: boom"), lines)
    }
}
