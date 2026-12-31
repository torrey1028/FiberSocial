package com.myhobbyislearning.fibersocial.net

import com.fleeksoft.ksoup.Ksoup
import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.RateLimitedException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.scrape.ScrapedForm
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.request
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.ParametersBuilder
import io.ktor.http.Url
import io.ktor.http.isSuccess
import kotlin.time.Clock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val RAVELRY_WWW_URL = "https://www.ravelry.com"

// Prototype.js's own Ajax.Request Accept — text/javascript first, so Rails' format
// negotiation picks the inline-<script> response over HTML.
private const val PROTOTYPE_ACCEPT = "text/javascript, text/html, application/xml, text/xml, */*"

/**
 * How the response to a cookie-authed form POST turned out. [RavelryWebTransport.postWebForm]
 * returns one of these only after the shared auth rules have run: an expired session or a
 * permission refusal is an exception, never an outcome.
 */
internal sealed interface WebFormOutcome {
    /** The HTTP status of the response. */
    val status: HttpStatusCode

    /**
     * A 3xx that is not a login redirect. Ktor does not follow redirects for POST, so this is
     * how a successful write usually looks (a bounce back to the page).
     */
    data class Redirected(override val status: HttpStatusCode, val location: String?) : WebFormOutcome

    /** A 2xx response. */
    data class Ok(override val status: HttpStatusCode, val body: String) : WebFormOutcome

    /** Any other status (a 4xx other than 401/403, or a 5xx). */
    data class Rejected(override val status: HttpStatusCode, val body: String) : WebFormOutcome
}

/** The extra request shape of an XHR POST, as Ravelry's own Prototype.js sends it. */
internal class WebXhr(
    /** Sent as `Referer`. */
    val referer: String,
    /** Sent as `X-CSRF-Token` when non-null. */
    val csrfToken: String? = null,
)

/**
 * The website half of the Ravelry HTTP stack: every `www.ravelry.com` call that carries the
 * session cookie (page scrapes and form POSTs) goes through here.
 *
 * It owns the auth rules, so a domain call cannot get them wrong:
 * - The cookie is read from [tokenStorage] on every request. A missing cookie is
 *   [SessionExpiredException].
 * - A login redirect (see [isLoginRedirect]) or a 401 is [SessionExpiredException].
 * - A 403 is NEVER session expiry (issue #82). It is [ForbiddenException].
 * - A [kotlinx.coroutines.CancellationException] is never caught here, so it never becomes a
 *   logout.
 *
 * It also owns the session-stable CSRF token cache ([authenticityToken]).
 *
 * @param httpClient The one shared Ktor client.
 * @param tokenStorage Source of the session cookie.
 * @param backoff The pause that a 429 sets. Share the instance of the JSON transport, so one
 *   rate limit pauses both. Only [scrapeHtml] uses it.
 */
internal class RavelryWebTransport(
    private val httpClient: HttpClient,
    private val tokenStorage: TokenStorage,
    private val backoff: RateLimitBackoff = RateLimitBackoff(),
) {
    /** A scraped CSRF token together with the session cookie it was scraped under. */
    private class CachedAuthenticityToken(val cookie: String, val token: String)

    private val authenticityMutex = Mutex()
    private var cachedAuthenticityToken: CachedAuthenticityToken? = null

    /** The stored session cookie, or [SessionExpiredException] when there is none. */
    suspend fun sessionCookie(): String =
        tokenStorage.load()?.sessionCookie ?: throw SessionExpiredException("No session cookie — re-login required")

    /**
     * Whether [response] is a redirect to Ravelry's login/account pages — how the website
     * signals an expired session on its form POSTs. Ktor doesn't follow redirects for
     * POST, so the 3xx surfaces directly, and the Location header is the only thing that
     * distinguishes an expired session from a successful write's own redirect. Matched
     * against the redirect's URL PATH, not a raw substring of the whole Location string —
     * a real permalink containing "account"/"login" elsewhere (e.g. a group named
     * "login-fanatics") must not false-positive as a session-expiry redirect.
     */
    fun isLoginRedirect(response: HttpResponse): Boolean = isLoginLocation(response.headers[HttpHeaders.Location])

    /** [isLoginRedirect] on a bare `Location` header value (null or blank is no login page). */
    fun isLoginLocation(location: String?): Boolean {
        val redirectPath = location
            ?.let { runCatching { Url(it).encodedPath }.getOrDefault(it) }
            .orEmpty()
        return isLoginPath(redirectPath)
    }

    /** The one rule for "this path is Ravelry's login/account page". */
    private fun isLoginPath(path: String): Boolean =
        path.startsWith("/login") || path.startsWith("/account")

    /**
     * Fetches a `www.ravelry.com` page with the session cookie, failing loudly when the
     * response is not an authenticated 200 — otherwise auth failures would be
     * indistinguishable from a page that merely lacks the scraped markup.
     *
     * @throws ForbiddenException on 403 — the session is valid but lacks permission for
     *   this page (e.g. a members-only group). Re-authenticating can't fix it, so callers
     *   must surface an error instead of bouncing the user to login (issue #82).
     * @throws SessionExpiredException on 401, or when the (Ktor-followed) redirect chain
     *   lands outside [expectedPathPrefix] — an expired session cookie surfaces as a 302
     *   to the login page, not an error status. Redirects within the prefix (permalink
     *   canonicalization) are fine.
     * @throws RateLimitedException on 429, after it set the shared pause (see [RateLimitBackoff]).
     * @throws IllegalStateException on any other non-2xx response.
     *
     * @param ajax Requests the endpoint the way Ravelry's own Prototype.js
     *   `Ajax.Request` would — `X-Requested-With` plus Prototype's `Accept` — for routes
     *   that only render for XHR (Rails `request.xhr?` gating). The response is then a
     *   JavaScript payload rather than a page.
     */
    suspend fun scrapeHtml(
        url: String,
        expectedPathPrefix: String,
        what: String,
        ajax: Boolean = false,
    ): String {
        backoff.awaitClear()
        val response = httpClient.get(url) {
            header(HttpHeaders.Cookie, sessionCookie())
            if (ajax) applyXhrHeaders() else header(HttpHeaders.Accept, "text/html")
        }
        when {
            // 403 means the cookie is valid but this page is off-limits (permission), not
            // an expired session — distinguish it so it doesn't force a needless re-login.
            // forbiddenMessage() deliberately omits the literal status code: FeedErrorState
            // pattern-matches "401"/"403" in error text to detect expired sessions, and a
            // message containing "403" here would make this route back to that same
            // session-expired UI text despite being classified as ForbiddenException.
            response.status == HttpStatusCode.Forbidden ->
                throw ForbiddenException(forbiddenMessage(response))
            response.status == HttpStatusCode.Unauthorized ->
                throw SessionExpiredException("$what returned ${response.status}")
            response.status == HttpStatusCode.TooManyRequests -> {
                val limited = rateLimited(
                    response.headers[HttpHeaders.RetryAfter],
                    Clock.System.now().toEpochMilliseconds(),
                )
                backoff.recordRateLimited(limited.retryAfterMs)
                throw limited
            }
            !response.request.url.encodedPath.startsWith(expectedPathPrefix) ->
                throw SessionExpiredException(
                    "$what redirected to ${response.request.url.encodedPath}"
                )
            !response.status.isSuccess() ->
                error("$what returned ${response.status}")
        }
        backoff.recordSuccess()
        return response.bodyAsText()
    }

    /**
     * POSTs [params] as a form body to [url] with the session cookie, and classifies the
     * response. This is the one place the cookie-POST status rules live:
     * - login redirect or 401 → [SessionExpiredException] (message: "[what] redirected to login"
     *   or "[what] returned 401")
     * - 403 → [ForbiddenException]
     * - other 3xx → [WebFormOutcome.Redirected]
     * - 2xx → [WebFormOutcome.Ok]
     * - anything else → [WebFormOutcome.Rejected]
     *
     * @param what Names the action for error messages, e.g. "Delete of post 5".
     * @param xhr Sends the request the way Prototype.js's `Ajax.Request` does; see [WebXhr].
     */
    suspend fun postWebForm(
        url: String,
        params: Parameters,
        what: String,
        xhr: WebXhr? = null,
    ): WebFormOutcome {
        val response = httpClient.post(url) {
            header(HttpHeaders.Cookie, sessionCookie())
            if (xhr != null) {
                applyXhrHeaders()
                xhr.csrfToken?.let { header("X-CSRF-Token", it) }
                header(HttpHeaders.Origin, RAVELRY_WWW_URL)
                header(HttpHeaders.Referrer, xhr.referer)
            }
            setBody(FormDataContent(params))
        }
        return when {
            isLoginRedirect(response) -> throw SessionExpiredException("$what redirected to login")
            response.status == HttpStatusCode.Unauthorized ->
                throw SessionExpiredException("$what returned ${response.status}")
            response.status == HttpStatusCode.Forbidden -> throw ForbiddenException(forbiddenMessage(response))
            response.status.value in 300..399 ->
                WebFormOutcome.Redirected(response.status, response.headers[HttpHeaders.Location])
            response.status.isSuccess() -> WebFormOutcome.Ok(response.status, response.bodyAsText())
            else -> WebFormOutcome.Rejected(response.status, response.bodyAsText())
        }
    }

    /**
     * [postWebForm] with the session's CSRF token appended as `authenticity_token` after the
     * parameters [params] adds. The cached token is dropped when the POST shows it may be
     * stale: an expired session or a rejected request, so a retry scrapes a fresh one.
     */
    suspend fun postWithAuthenticityToken(
        url: String,
        what: String,
        params: ParametersBuilder.() -> Unit,
    ): WebFormOutcome {
        val token = authenticityToken()
        val form = Parameters.build {
            params()
            append("authenticity_token", token)
        }
        val outcome = try {
            postWebForm(url, form, what)
        } catch (e: SessionExpiredException) {
            clearSessionCache()
            throw e
        }
        if (outcome is WebFormOutcome.Rejected) clearSessionCache()
        return outcome
    }

    /** Forgets the scraped CSRF token. Call when the account logs out. */
    suspend fun clearSessionCache() {
        authenticityMutex.withLock { cachedAuthenticityToken = null }
    }

    /**
     * Reads the session-stable CSRF token Ravelry embeds on every page as
     * `<meta name="authenticity-token" content="...">`, cached so repeated writes don't
     * re-download the homepage. The cache is keyed on the session cookie, so a logout and
     * re-login on the same client never reuses the old session's token. The mutex makes
     * concurrent callers share one scrape. Extraction goes through [ScrapedForm.csrfToken],
     * the same helper the RSVP token scrape uses, so the two cannot differ.
     */
    suspend fun authenticityToken(): String = authenticityMutex.withLock {
        val cookie = sessionCookie()
        cachedAuthenticityToken?.takeIf { it.cookie == cookie }?.let { return@withLock it.token }
        val response = httpClient.get(RAVELRY_WWW_URL) {
            header(HttpHeaders.Cookie, cookie)
            header(HttpHeaders.Accept, "text/html")
        }
        // A dead cookie lands on the login page, which carries a token of its own.
        // Never cache that one: it belongs to no session.
        val landedPath = response.request.url.encodedPath
        when {
            isLoginRedirect(response) || isLoginPath(landedPath) ->
                throw SessionExpiredException("Authenticity token fetch redirected to login")
            response.status == HttpStatusCode.Unauthorized ->
                throw SessionExpiredException("Authenticity token fetch returned ${response.status}")
            response.status == HttpStatusCode.Forbidden -> throw ForbiddenException(forbiddenMessage(response))
            !response.status.isSuccess() -> error("Authenticity token fetch returned ${response.status}")
        }
        val html = response.bodyAsText()
        val token = ScrapedForm.csrfToken(Ksoup.parse(html))
        if (token.isNullOrEmpty()) error("No authenticity token found — re-login required")
        cachedAuthenticityToken = CachedAuthenticityToken(cookie, token)
        token
    }

    // request.xhr? gating: Prototype.js's own Ajax.Request sets X-Requested-With
    // automatically, and Rails renders the evalScripts response only for AJAX.
    private fun HttpRequestBuilder.applyXhrHeaders() {
        header("X-Requested-With", "XMLHttpRequest")
        header(HttpHeaders.Accept, PROTOTYPE_ACCEPT)
    }
}
