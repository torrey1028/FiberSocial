package com.myhobbyislearning.fibersocial.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.test.runTest

class SessionCookieCacheTest {
    private val clock = TestTimeSource()
    private var reads = 0
    private var value: String? = "cookie-1"

    private fun cache() = SessionCookieCache(30.seconds, clock) {
        reads++
        value
    }

    @Test
    fun firstCallLoads() = runTest {
        assertEquals("cookie-1", cache().get())
        assertEquals(1, reads)
    }

    @Test
    fun callsInsideTheTtlReuseTheCachedValue() = runTest {
        val cache = cache()
        cache.get()
        value = "cookie-2"
        clock += 30.seconds
        assertEquals("cookie-1", cache.get())
        assertEquals(1, reads)
    }

    @Test
    fun aCallAfterTheTtlLoadsAgain() = runTest {
        val cache = cache()
        cache.get()
        value = "cookie-2"
        clock += 31.seconds
        assertEquals("cookie-2", cache.get())
        assertEquals(2, reads)
    }

    @Test
    fun theTtlRestartsAtEachLoad() = runTest {
        val cache = cache()
        cache.get()
        clock += 31.seconds
        cache.get()
        clock += 20.seconds
        cache.get()
        assertEquals(2, reads)
    }

    @Test
    fun aMissingCookieIsCachedToo() = runTest {
        value = null
        val cache = cache()
        assertNull(cache.get())
        value = "late"
        assertNull(cache.get())
        assertEquals(1, reads)
    }

    @Test
    fun onlyRavelryHostsGetTheCookie() {
        assertTrue(isRavelryHost("ravelry.com"))
        assertTrue(isRavelryHost("www.ravelry.com"))
        assertFalse(isRavelryHost("evilravelry.com"))
        assertFalse(isRavelryHost("ravelry.com.evil.org"))
        assertFalse(isRavelryHost("notravelry.com"))
        assertFalse(isRavelryHost("images4-f.ravelrycache.com"))
    }

    @Test
    fun theCookieIsMergedIntoOneHeaderLine() {
        assertEquals("a=1", mergeCookieHeader(null, "a=1"))
        assertEquals("x=9; a=1", mergeCookieHeader("x=9", "a=1"))
        assertNull(mergeCookieHeader("x=9", null))
        assertNull(mergeCookieHeader("x=9", ""))
    }
}
