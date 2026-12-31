package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.HttpException
import com.myhobbyislearning.fibersocial.auth.OAuthRejectedException
import com.myhobbyislearning.fibersocial.auth.RateLimitedException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.debug.AppLog
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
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
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlin.time.Clock

internal const val RAVELRY_API_BASE_URL = "https://api.ravelry.com"

// coerceInputValues: a defensive safety net for when Ravelry returns an explicit JSON null
// for a field our model declares non-nullable-with-default. kotlinx.serialization applies a
// field default only when the key is ABSENT — an explicit null otherwise throws — so this
// coerces such nulls back to the default. (The known offender, forum_post.editable, is now
// modelled as nullable because its null carries meaning; see Post.editable. This flag stays
// on to guard the remaining non-null fields, e.g. a null body_html/body.)
internal val lenientJson = Json { ignoreUnknownKeys = true; coerceInputValues = true }

// Deliberately avoids the literal status code: parts of the UI pattern-match
// "401"/"403" in error messages to detect expired sessions.
internal fun forbiddenMessage(response: HttpResponse): String =
    "Permission denied for ${redactedPath(response.request.url.encodedPath)}"

/**
 * The JSON half of the Ravelry HTTP stack: every `api.ravelry.com` call that carries the
 * OAuth Bearer token goes through here.
 *
 * It owns the auth rules, so a domain call cannot get them wrong:
 * - The Bearer header is attached once, here, on every attempt.
 * - A 401 refreshes the token and retries once. A second 401 is [SessionExpiredException].
 * - A 403 is NEVER session expiry (issue #82). The one exception is Ravelry's OAuth gateway,
 *   which answers an invalid token with a plain-text 403 (see [isInvalidOAuthTokenBody]).
 *   Every other 403 is [ForbiddenException].
 * - A 429 is [RateLimitedException], and pauses every read of this client (see
 *   [RateLimitBackoff]). A write ([post], [delete]) does not wait for a running pause: it
 *   throws [RateLimitedException] at once, except a [post] with `waitForPause`.
 * - Any other non-2xx status is [HttpException].
 * - A [CancellationException] is always rethrown. It never becomes a logout.
 *
 * @param httpClient The one shared Ktor client.
 * @param tokenStorage Source of the Bearer token.
 * @param refreshToken Suspend callback that refreshes the access token and saves it to
 *   [tokenStorage]. `null` disables refresh: a 401 is then [SessionExpiredException].
 * @param backoff The pause that a 429 sets for all requests.
 */
internal class RavelryJsonTransport(
    private val httpClient: HttpClient,
    private val tokenStorage: TokenStorage,
    private val refreshToken: (suspend () -> Unit)? = null,
    private val backoff: RateLimitBackoff = RateLimitBackoff(),
) {
    /** GET [path] with [query] parameters. Returns the body text of a 2xx response. */
    suspend fun get(path: String, query: ParametersBuilder.() -> Unit = {}): String =
        authenticatedRequest {
            httpClient.get("$RAVELRY_API_BASE_URL$path") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                url.parameters.apply(query)
            }
        }

    /**
     * POST [path]. [query] goes in the URL. [form], when given, goes in a form body — use it
     * for free text, which can be multi-KB and must stay out of URLs and server logs.
     *
     * A user action fails at once during a pause. A background call that the user did not
     * start (the automatic mark-read) passes [waitForPause] = true and waits like a read.
     */
    suspend fun post(
        path: String,
        form: Parameters? = null,
        waitForPause: Boolean = false,
        query: ParametersBuilder.() -> Unit = {},
    ): String = authenticatedRequest(isWrite = !waitForPause) {
        httpClient.post("$RAVELRY_API_BASE_URL$path") {
            header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
            url.parameters.apply(query)
            form?.let { setBody(FormDataContent(it)) }
        }
    }

    /** DELETE [path]. */
    suspend fun delete(path: String): String = authenticatedRequest(isWrite = true) {
        httpClient.delete("$RAVELRY_API_BASE_URL$path") {
            header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
        }
    }

    private suspend fun accessToken(): String =
        tokenStorage.load()?.accessToken ?: throw SessionExpiredException("Not authenticated")

    private suspend fun authenticatedRequest(
        isWrite: Boolean = false,
        block: suspend () -> HttpResponse,
    ): String {
        // Proactive: refresh if token expires within 60 seconds (best-effort; 401 path handles failures)
        tokenStorage.load()?.let { token ->
            val now = Clock.System.now().toEpochMilliseconds()
            if (token.refreshToken.isNotEmpty() && token.expiresAt - now < 60_000L) {
                try {
                    tryRefresh(token.accessToken)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Best-effort: the request below runs anyway; a 401 retries the refresh.
                }
            }
        }

        if (isWrite) {
            // A user's send or action does not wait silently for a pause that an unrelated
            // read set: it fails at once with the "Ravelry is busy" message.
            val left = backoff.remainingMs()
            if (left > 0) throw RateLimitedException(left)
        } else {
            backoff.awaitClear()
        }
        val response = block()
        if (response.status == HttpStatusCode.Forbidden) {
            val bodyText = response.bodyAsText()
            // Logged unconditionally (both branches below) so a future 403 that doesn't
            // match isInvalidOAuthTokenBody's known phrasing is diagnosable straight from
            // device logcat instead of needing a fresh live API probe like the one that
            // root-caused this (see isInvalidOAuthTokenBody's doc). Bodies here are Ravelry
            // server error text, never request/response auth headers, so this is safe to log.
            AppLog.d("403 for ${redactedPath(response.request.url.encodedPath)} (${bodyText.length} chars)")
            // Most 403s mean the token is valid but lacks permission (e.g. missing OAuth
            // scope, moderator-only action) — refreshing or re-logging-in cannot fix that,
            // so it must not be classified as session expiry (issue #82). But Ravelry's
            // OAuth gateway itself also answers an invalid/expired/revoked Bearer token
            // with a 403 (not the 401 the OAuth spec would suggest), distinguishable by a
            // plain-text "OAuth 2 token is not valid" body instead of the JSON `errors` body
            // a genuine in-app permission 403 returns. That flavor of 403 is exactly a
            // session expiry, so it's routed through the same refresh-and-retry path as 401.
            if (!isInvalidOAuthTokenBody(bodyText)) {
                throw ForbiddenException(forbiddenMessage(response), bodyText.take(200))
            }
            return retryAfterAuthFailure(response, block)
        }
        if (response.status == HttpStatusCode.Unauthorized) {
            return retryAfterAuthFailure(response, block)
        }
        return successBody(response)
    }

    /**
     * The body of [response], or an [HttpException] when the status is not a success. This
     * stops a JSON error body from decoding to an empty page, and an HTML error page from
     * reaching the JSON decoder.
     */
    private suspend fun successBody(response: HttpResponse): String {
        if (response.status == HttpStatusCode.TooManyRequests) {
            val limited = rateLimited(
                response.headers[HttpHeaders.RetryAfter],
                Clock.System.now().toEpochMilliseconds(),
            )
            val pause = backoff.recordRateLimited(limited.retryAfterMs)
            AppLog.d("HTTP 429 for ${redactedPath(response.request.url.encodedPath)}, pause $pause ms")
            throw limited
        }
        if (!response.status.isSuccess()) {
            val path = redactedPath(response.request.url.encodedPath)
            AppLog.d("HTTP ${response.status.value} for $path")
            throw HttpException(response.status.value, path)
        }
        backoff.recordSuccess()
        return response.bodyAsText()
    }

    private suspend fun retryAfterAuthFailure(
        response: HttpResponse,
        block: suspend () -> HttpResponse,
    ): String {
        val tokenUsedForFailedRequest = response.request.headers[HttpHeaders.Authorization]
            ?.removePrefix("Bearer ")
            ?.takeIf { it.isNotBlank() }
            ?: (tokenStorage.load()?.accessToken ?: throw SessionExpiredException("Session expired"))
        tryRefresh(tokenUsedForFailedRequest)
        val retried = block()
        if (retried.status == HttpStatusCode.Unauthorized) {
            throw SessionExpiredException("Session expired")
        }
        if (retried.status == HttpStatusCode.Forbidden) {
            val retriedBody = retried.bodyAsText()
            AppLog.d("403 on retry for ${redactedPath(retried.request.url.encodedPath)} (${retriedBody.length} chars)")
            if (isInvalidOAuthTokenBody(retriedBody)) {
                throw SessionExpiredException("Session expired")
            }
            throw ForbiddenException(forbiddenMessage(retried), retriedBody.take(200))
        }
        return successBody(retried)
    }

    // Confirmed against the live API: a request with a garbage Bearer token comes back
    // as `403` with this exact plain-text body (content-type text/html), issued by
    // Ravelry's OAuth gateway before the request ever reaches the JSON API layer — unlike
    // a genuine in-app permission 403, which returns a JSON `errors` body instead.
    //
    // Matches the full "oauth 2 token is not valid" phrase, not just "oauth 2 token":
    // a genuine permission 403 for a stale token *scope* (issue #367's
    // withMessagingForbiddenMessage cause (b) — a token minted before message-write was
    // added to SCOPE) is exactly the kind of body that could plausibly also mention
    // "OAuth 2 token" (e.g. "this OAuth 2 token doesn't have the required scope") without
    // being the gateway's invalid-token case. Refreshing can't fix a scope problem, so
    // misclassifying that as session expiry would route it into the full forced-logout
    // flow instead of withMessagingForbiddenMessage's friendly in-context message. The
    // narrower phrase is what the live-confirmed gateway body actually contains, so it
    // stays a precise match rather than a broader, riskier one.
    private fun isInvalidOAuthTokenBody(bodyText: String): Boolean =
        bodyText.contains("oauth 2 token is not valid", ignoreCase = true)

    private suspend fun tryRefresh(tokenUsedForRequest: String) {
        val doRefresh = refreshToken ?: throw SessionExpiredException("Session expired")
        refreshMutex.withLock {
            // If some other caller already refreshed away from the token that was used by
            // the request that triggered this path, nothing more to do here.
            val currentToken = tokenStorage.load()?.accessToken
            if (currentToken != null && currentToken != tokenUsedForRequest) return
            try {
                doRefresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                throw e
            } catch (e: OAuthRejectedException) {
                // The token endpoint refused the refresh token: the session is really over.
                // Any other failure (network, timeout, 5xx) is transient and propagates as is,
                // so a network blip does not log the user out.
                throw SessionExpiredException("Token refresh rejected: ${e.message}")
            }
        }
    }

    private companion object {
        // Process-wide, not per-instance: the foreground UI and a background sync
        // (EventSyncWorker/NotificationSync) each construct their OWN RavelryApiClient against
        // the SAME underlying token storage — e.g. toggling event attendance in the
        // foreground UI deliberately spins up a concurrent background sync while the
        // foreground client is still in active use. A per-instance mutex only serializes
        // refreshes within one instance, so two instances could still race doRefresh()
        // against each other with the same (possibly single-use/rotating) refresh token.
        // Sharing one mutex across every instance is what actually delivers "only one
        // refresh runs" app-wide, not just within whichever client happened to originate it.
        val refreshMutex = Mutex()
    }
}
