package com.myhobbyislearning.fibersocial.login

import platform.Foundation.NSURLErrorCancelled
import platform.Foundation.NSURLErrorDomain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LoginWebViewLogicTest {

    private val cookies = listOf(
        CookieParts(".ravelry.com", "root", "1"),
        CookieParts("www.ravelry.com", "www", "2"),
        CookieParts("ravelry.com", "bare", "3"),
        CookieParts("example.com", "other", "4"),
        CookieParts("notravelry.com", "lookalike", "5"),
    )

    @Test
    fun wwwHostGetsExactAndParentDomainCookies() {
        assertEquals("root=1; www=2; bare=3", cookieHeaderFor(cookies, "www.ravelry.com"))
    }

    @Test
    fun bareHostSkipsSubdomainCookies() {
        assertEquals("root=1; bare=3", cookieHeaderFor(cookies, "ravelry.com"))
    }

    @Test
    fun lookalikeDomainNeverMatches() {
        assertEquals("", cookieHeaderFor(listOf(CookieParts("notravelry.com", "x", "1")), "ravelry.com"))
    }

    @Test
    fun ravelryCookieNeverGoesToALookalikeHost() {
        assertEquals("", cookieHeaderFor(listOf(CookieParts("ravelry.com", "s", "1")), "evilravelry.com"))
        assertEquals("", cookieHeaderFor(listOf(CookieParts(".ravelry.com", "s", "1")), "evilravelry.com"))
    }

    @Test
    fun noCookiesGiveAnEmptyHeader() {
        assertEquals("", cookieHeaderFor(emptyList(), "www.ravelry.com"))
    }

    @Test
    fun cancelledUrlLoadIsBenign() {
        assertTrue(isBenignLoadFailure("NSURLErrorDomain", -999))
    }

    @Test
    fun platformCancelledConstantsAreBenign() {
        assertTrue(isBenignLoadFailure(NSURLErrorDomain, NSURLErrorCancelled))
    }

    @Test
    fun interruptedFrameLoadIsBenign() {
        assertTrue(isBenignLoadFailure("WebKitErrorDomain", 102))
    }

    @Test
    fun otherFailuresAreNotBenign() {
        assertFalse(isBenignLoadFailure("NSURLErrorDomain", -1009))
        assertFalse(isBenignLoadFailure("WebKitErrorDomain", 101))
        assertFalse(isBenignLoadFailure("OtherDomain", -999))
        assertFalse(isBenignLoadFailure("OtherDomain", 102))
    }

    @Test
    fun terminatedProcessWithoutAPageHasNothingToReload() {
        assertEquals(ContentProcessRecovery.NOTHING_TO_RELOAD, contentProcessRecovery(null, 0))
        assertEquals(ContentProcessRecovery.NOTHING_TO_RELOAD, contentProcessRecovery(null, 5))
    }

    @Test
    fun reloadsAreAllowedUpToTheBudget() {
        val url = "https://www.ravelry.com/x"
        assertEquals(ContentProcessRecovery.RELOAD, contentProcessRecovery(url, 0))
        assertEquals(ContentProcessRecovery.RELOAD, contentProcessRecovery(url, MAX_CONTENT_PROCESS_RELOADS - 1))
        assertEquals(ContentProcessRecovery.BUDGET_SPENT, contentProcessRecovery(url, MAX_CONTENT_PROCESS_RELOADS))
        assertEquals(ContentProcessRecovery.BUDGET_SPENT, contentProcessRecovery(url, MAX_CONTENT_PROCESS_RELOADS + 1))
    }
}
