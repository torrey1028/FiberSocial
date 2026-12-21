package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.debug.DebugLog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LoginNavigationPolicyTest {

    // --- The observed auth flow (navigation trace, issue #425) is allowed ---

    @Test
    fun `allows the oauth2 auth entry point with its query`() {
        assertTrue(
            isAllowedLoginNavigation(
                "https://www.ravelry.com/oauth2/auth?response_type=code&client_id=abc&redirect_uri=fibersocial%3A%2F%2Fauth%2Fcallback",
            ),
        )
    }

    @Test
    fun `allows the account login form`() {
        assertTrue(isAllowedLoginNavigation("https://www.ravelry.com/account/login"))
    }

    @Test
    fun `allows the consent page with its uuid query`() {
        assertTrue(
            isAllowedLoginNavigation(
                "https://www.ravelry.com/consent?consent=37215976-e374-484e-b375-029999703893",
            ),
        )
    }

    @Test
    fun `allows the app redirect uri`() {
        assertTrue(isAllowedLoginNavigation("${RavelryAuthManager.REDIRECT_URI}?code=abc&state=xyz"))
    }

    @Test
    fun `allows the bare ravelry host for the same paths`() {
        assertTrue(isAllowedLoginNavigation("https://ravelry.com/account/login"))
    }

    @Test
    fun `allows about blank`() {
        assertTrue(isAllowedLoginNavigation("about:blank"))
    }

    // --- The login page's auth-adjacent detours load in-app ---
    // They went out to the system browser briefly (#479) and App Review rejected that
    // under guideline 4 — "revise the app to enable users to sign in or register for an
    // account in the app" (#481). Back in the allowlist, where they started.

    @Test
    fun `allows the forgot password page and its query variants`() {
        assertTrue(isAllowedLoginNavigation("https://www.ravelry.com/account/forgot"))
        assertTrue(isAllowedLoginNavigation("https://www.ravelry.com/account/forgot?forgot=username"))
    }

    @Test
    fun `allows the invitations sign-up flow and its sub-steps`() {
        assertTrue(isAllowedLoginNavigation("https://www.ravelry.com/invitations"))
        // Where Ravelry's own form POST lands, so it has to be allowed too — otherwise
        // submitting the sign-up form reads as an off-flow server redirect and restarts
        // the login flow underneath someone creating an account.
        assertTrue(isAllowedLoginNavigation("https://www.ravelry.com/invitations/ask"))
    }

    @Test
    fun `the detours get no weaker host or escape checks than the rest of the allowlist`() {
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com.evil.com/invitations"))
        assertFalse(isAllowedLoginNavigation("https://evil.com/invitations"))
        assertFalse(isAllowedLoginNavigation("http://www.ravelry.com/invitations"))
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com/invitations/..%2fmessages"))
    }

    // --- The rest of the Ravelry site is not ---

    @Test
    fun `blocks the ravelry home page`() {
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com/"))
    }

    @Test
    fun `blocks the web messages inbox Apple browsed to`() {
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com/messages"))
    }

    @Test
    fun `blocks patterns and other site sections`() {
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com/patterns"))
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com/account/settings"))
    }

    @Test
    fun `blocks the site links the detour pages render in their footer`() {
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com/about"))
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com/groups/ravelry-api"))
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com/discuss/search"))
    }

    @Test
    fun `blocks account login as a path prefix rather than an exact match`() {
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com/account/login/../../messages"))
    }

    // --- Parser quirks must not smuggle paths past the allowlist ---
    // Ktor's Url leaves dot-segments and %-escapes in encodedPath untouched, so the
    // policy must reject them itself rather than trust the WebView and Ravelry's
    // Rails router to agree on canonicalization (a Rack front end unescapes %2F
    // after routing, which would turn /oauth2/..%2fmessages into /messages).

    @Test
    fun `blocks dot-segment and encoded traversal under the oauth2 prefix`() {
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com/oauth2/../messages"))
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com/oauth2/..%2fmessages"))
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com/oauth2/%2e%2e/messages"))
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com/oauth2//messages"))
    }

    @Test
    fun `treats the host case-insensitively`() {
        // Hosts are case-insensitive (RFC 3986); a server redirect carrying an
        // uppercase host must not read as off-flow — that would burn a restart.
        assertTrue(isAllowedLoginNavigation("https://WWW.Ravelry.com/account/login"))
    }

    @Test
    fun `allows the exact url the auth manager actually builds`() {
        // Ties the allowlist to the real authorize URL so the two can't silently
        // drift apart — an off-allowlist entry point would restart-loop straight
        // into FAIL_LOGIN on both platforms with every unit test still green.
        assertTrue(isAllowedLoginNavigation(RavelryAuthManager().buildAuthUrl("client-id")))
    }

    // --- Non-Ravelry and lookalike destinations are not ---

    @Test
    fun `blocks other domains entirely`() {
        assertFalse(isAllowedLoginNavigation("https://example.com/oauth2/auth"))
    }

    @Test
    fun `blocks lookalike hosts that merely start with the ravelry host`() {
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com.evil.com/oauth2/auth"))
    }

    @Test
    fun `blocks subdomains other than www`() {
        assertFalse(isAllowedLoginNavigation("https://api.ravelry.com/oauth2/auth"))
    }

    @Test
    fun `blocks plain http even for allowed paths`() {
        assertFalse(isAllowedLoginNavigation("http://www.ravelry.com/account/login"))
    }

    @Test
    fun `blocks unparseable garbage`() {
        assertFalse(isAllowedLoginNavigation("not a url at all"))
    }

    @Test
    fun `blocks a malformed port`() {
        // The one input shape that actually throws inside Ktor's Url parser —
        // "not a url at all" above parses fine and is caught by the scheme check.
        assertFalse(isAllowedLoginNavigation("https://www.ravelry.com:notaport/account/login"))
    }

    @Test
    fun `blocks a lookalike that merely extends the redirect uri`() {
        assertFalse(
            isAllowedLoginNavigation("${RavelryAuthManager.REDIRECT_URI}evil?code=abc&state=xyz"),
        )
    }

    // --- Off-flow handling splits on who initiated the navigation ---
    // The observed dead-end (on-device trace 2026-07-28): a stale authorize challenge
    // bounces the accepted consent through /account/login?prompt=1 to the home page.

    private val homePage = "https://www.ravelry.com/"

    @Test
    fun `allows on-flow navigation regardless of initiator or restart budget`() {
        val url = "https://www.ravelry.com/consent?consent=8ed98e71"
        assertEquals(
            LoginNavigationDecision.ALLOW,
            loginNavigationDecision(url, userInitiated = false, restartsUsed = MAX_LOGIN_FLOW_RESTARTS),
        )
        assertEquals(
            LoginNavigationDecision.ALLOW,
            loginNavigationDecision(url, userInitiated = true, restartsUsed = 0),
        )
    }

    @Test
    fun `a user tap off the flow is blocked in place`() {
        // A browse attempt (issue #425) — never a reason to restart the flow.
        assertEquals(
            LoginNavigationDecision.BLOCK,
            loginNavigationDecision(homePage, userInitiated = true, restartsUsed = 0),
        )
    }

    @Test
    fun `a server redirect off the flow restarts it`() {
        assertEquals(
            LoginNavigationDecision.RESTART_FLOW,
            loginNavigationDecision(homePage, userInitiated = false, restartsUsed = 0),
        )
        assertEquals(
            LoginNavigationDecision.RESTART_FLOW,
            loginNavigationDecision(homePage, userInitiated = false, restartsUsed = MAX_LOGIN_FLOW_RESTARTS - 1),
        )
    }

    @Test
    fun `a server redirect past the restart budget fails the login`() {
        // Give up loudly rather than looping invisibly against a broken server flow.
        assertEquals(
            LoginNavigationDecision.FAIL_LOGIN,
            loginNavigationDecision(homePage, userInitiated = false, restartsUsed = MAX_LOGIN_FLOW_RESTARTS),
        )
    }

    @Test
    fun `an off-site server redirect also restarts rather than escapes`() {
        assertEquals(
            LoginNavigationDecision.RESTART_FLOW,
            loginNavigationDecision("https://example.com/broken", userInitiated = false, restartsUsed = 0),
        )
    }

    @Test
    fun `a detour loads in place however it was reached and whatever the budget`() {
        // The server-driven case is the one that matters: Ravelry POSTs /invitations to
        // /invitations/ask itself, and that must not read as the flow going off the rails.
        for (url in listOf(
            "https://www.ravelry.com/invitations",
            "https://www.ravelry.com/invitations/ask",
            "https://www.ravelry.com/account/forgot",
        )) {
            assertEquals(
                LoginNavigationDecision.ALLOW,
                loginNavigationDecision(url, userInitiated = true, restartsUsed = 0),
                url,
            )
            assertEquals(
                LoginNavigationDecision.ALLOW,
                loginNavigationDecision(url, userInitiated = false, restartsUsed = MAX_LOGIN_FLOW_RESTARTS),
                url,
            )
        }
    }


    // --- A login page pointed away from this flow is a dead end (device trace 2026-08-13) ---

    @Test
    fun `the sign-in link on the sign-up page is not treated as the oauth login page`() {
        // The observed dead end: Sign Up -> /invitations -> its header's "sign in" link,
        // which is /account/login?return_to=/invitations. Path-only matching let it
        // through, the user signed in, Ravelry honoured return_to, and the OAuth flow was
        // silently abandoned on the sign-up page.
        val url = "https://www.ravelry.com/account/login?return_to=/invitations"
        assertTrue(isOffFlowLoginPage(url))
        assertFalse(isAllowedLoginNavigation(url))
    }

    @Test
    fun `the real oauth login page carries no return_to and stays allowed`() {
        // Empirical: the OAuth flow's own login page has no return_to at all — the
        // consent id lives in the session (same trace).
        assertFalse(isOffFlowLoginPage("https://www.ravelry.com/account/login"))
        assertTrue(isAllowedLoginNavigation("https://www.ravelry.com/account/login"))
    }

    @Test
    fun `a return_to pointing back into the flow stays allowed`() {
        // The stale-challenge bounce (issue #434) looks like this, and it CAN finish the
        // flow — restarting on it would throw away a login that was about to work.
        for (url in listOf(
            "https://www.ravelry.com/account/login?prompt=1&return_to=/consent?consent=8ed98e71",
            "https://www.ravelry.com/account/login?return_to=/oauth2/auth?client_id=x",
        )) {
            assertFalse(isOffFlowLoginPage(url), url)
            assertTrue(isAllowedLoginNavigation(url), url)
        }
    }

    @Test
    fun `an off-flow login page restarts rather than being blocked or loaded`() {
        // Restart, not BLOCK: the user asking to sign in should get a working login page,
        // not a tap that does nothing. Ahead of the userInitiated split for that reason.
        val url = "https://www.ravelry.com/account/login?return_to=/invitations"
        assertEquals(
            LoginNavigationDecision.RESTART_FLOW,
            loginNavigationDecision(url, userInitiated = true, restartsUsed = 0),
        )
        assertEquals(
            LoginNavigationDecision.RESTART_FLOW,
            loginNavigationDecision(url, userInitiated = false, restartsUsed = 0),
        )
        // Still bounded by the same budget as every other restart.
        assertEquals(
            LoginNavigationDecision.FAIL_LOGIN,
            loginNavigationDecision(url, userInitiated = true, restartsUsed = MAX_LOGIN_FLOW_RESTARTS),
        )
    }

    @Test
    fun `an off-site return_to does not sneak through as a flow-completing login`() {
        assertTrue(isOffFlowLoginPage("https://www.ravelry.com/account/login?return_to=https://evil.com"))
        // Lookalike prefixes must not read as the consent page.
        assertTrue(isOffFlowLoginPage("https://www.ravelry.com/account/login?return_to=/consent-evil"))
        assertTrue(isOffFlowLoginPage("https://www.ravelry.com/account/login?return_to=/oauth2evil"))
    }

    // --- Where the in-app sign-up flow ends (device trace 2026-08-13) ---

    @Test
    fun `the emailed-signup-link page is recognised as the end of sign-up`() {
        // Observed as the result of submitting Ravelry's "Get a signup link" form. From
        // here the remaining steps happen in the user's email, so the login web view has
        // nothing left to show.
        assertTrue(isSignUpEmailSentPage("https://www.ravelry.com/invitations/ask"))
    }

    @Test
    fun `the sign-up form itself is not the end of sign-up`() {
        // /invitations is the form; only its POST target means the email went out.
        assertFalse(isSignUpEmailSentPage("https://www.ravelry.com/invitations"))
        assertFalse(isSignUpEmailSentPage("https://www.ravelry.com/account/login"))
    }

    @Test
    fun `it stays allowlisted so the POST that sends the email can complete`() {
        // The critical interaction: this page is detected on LOAD and the flow reset, but
        // the navigation must never be cancelled — that POST is what sends the email.
        assertTrue(isAllowedLoginNavigation("https://www.ravelry.com/invitations/ask"))
        assertEquals(
            LoginNavigationDecision.ALLOW,
            loginNavigationDecision(
                "https://www.ravelry.com/invitations/ask",
                userInitiated = true,
                restartsUsed = 0,
            ),
        )
    }

    @Test
    fun `lookalike hosts and escapes are not the sign-up end page`() {
        assertFalse(isSignUpEmailSentPage("https://www.ravelry.com.evil.com/invitations/ask"))
        assertFalse(isSignUpEmailSentPage("http://www.ravelry.com/invitations/ask"))
        assertFalse(isSignUpEmailSentPage("https://www.ravelry.com/invitations/..%2fask"))
    }

    @Test
    fun `an auth redirect is logged by shape without the authorization code`() {
        val line = describeNavigationForLog("fibersocial://auth/callback?code=one-time-code-123&state=abc")
        assertFalse("one-time-code-123" in line)
        assertFalse("state=abc" in line)
        assertTrue("code present=true" in line)
    }

    @Test
    fun `an auth redirect line carries no code in a debug build either`() {
        DebugFlags.initDebugBuild(true)
        try {
            val line = describeNavigationForLog("fibersocial://auth/callback?code=one-time-code-123&state=abc")
            assertFalse("one-time-code-123" in line)
            assertFalse("code=" in line)
        } finally {
            DebugFlags.resetForTest()
        }
    }

    @Test
    fun `an error_code parameter does not count as an authorization code`() {
        assertTrue("code present=false" in describeNavigationForLog("fibersocial://auth/callback?error_code=7&error=x"))
    }

    @Test
    fun `an auth redirect without a code is logged as such`() {
        assertTrue("code present=false" in describeNavigationForLog("fibersocial://auth/callback?error=access_denied"))
    }

    @Test
    fun `an ordinary url is logged through describeUrlForLog`() {
        assertTrue("https://www.ravelry.com/account/login" in describeNavigationForLog("https://www.ravelry.com/account/login"))
    }

    @Test
    fun `an unparseable url is logged to the debug buffer`() {
        DebugLog.clear()
        try {
            assertEquals(null, ravelrySafePath("https://www.ravelry.com:99999999999/"))
            assertTrue("could not parse" in DebugLog.dump())
        } finally {
            DebugLog.clear()
        }
    }
}
