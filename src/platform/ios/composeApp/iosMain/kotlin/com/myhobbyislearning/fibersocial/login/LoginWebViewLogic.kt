package com.myhobbyislearning.fibersocial.login

/** The three `NSHTTPCookie` fields the Cookie header needs, as plain data. */
internal data class CookieParts(val domain: String, val name: String, val value: String)

/**
 * RFC 6265 Cookie header line for the cookies applicable to [host]: a cookie applies when
 * its domain (leading dot ignored) is [host] itself or a parent domain of it.
 */
internal fun cookieHeaderFor(cookies: List<CookieParts>, host: String): String =
    cookies
        .filter { cookie ->
            val domain = cookie.domain.removePrefix(".")
            host == domain || host.endsWith(".$domain")
        }
        .joinToString("; ") { "${it.name}=${it.value}" }

/** NSURLErrorCancelled, as `NSError.code` reports it. */
private const val URL_ERROR_CANCELLED = -999L

/** WebKit's "Frame load interrupted". */
private const val WEBKIT_FRAME_LOAD_INTERRUPTED = 102L

/**
 * True for the two "failures" that fire on every SUCCESSFUL login and must not be logged
 * as network errors: a load superseded by another (-999 in the URL error domain) and
 * WebKit's 102 when our own policy cancel stops the redirect-URI navigation.
 */
internal fun isBenignLoadFailure(domain: String?, code: Long): Boolean =
    (domain == "NSURLErrorDomain" && code == URL_ERROR_CANCELLED) ||
        (domain == "WebKitErrorDomain" && code == WEBKIT_FRAME_LOAD_INTERRUPTED)

/** Reloads of a terminated content process allowed before the page is left dead. */
internal const val MAX_CONTENT_PROCESS_RELOADS = 2

internal enum class ContentProcessRecovery {
    /** Nothing committed yet, so `reload()` would silently no-op. */
    NOTHING_TO_RELOAD,

    /** The reload budget is spent; stop so a repeating kill cannot loop forever. */
    BUDGET_SPENT,

    RELOAD,
}

internal fun contentProcessRecovery(currentUrl: String?, reloadsSoFar: Int): ContentProcessRecovery =
    when {
        currentUrl == null -> ContentProcessRecovery.NOTHING_TO_RELOAD
        reloadsSoFar >= MAX_CONTENT_PROCESS_RELOADS -> ContentProcessRecovery.BUDGET_SPENT
        else -> ContentProcessRecovery.RELOAD
    }
