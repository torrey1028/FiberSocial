package com.myhobbyislearning.fibersocial.debug

import com.myhobbyislearning.fibersocial.auth.RavelryAuthManager
import com.myhobbyislearning.fibersocial.auth.isAuthRedirect
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Clock

/**
 * In-memory capture of the diagnostic log lines the app already prints (issue: iOS login
 * failures on a physical device).
 *
 * On Android, `println` diagnostics land in logcat, reachable over `adb` from any dev
 * machine. On iOS they go to stdout, which is captured only when the app is launched from
 * Xcode — an iOS Debug build run on a physical iPhone without
 * Xcode attached has no Mac in the loop, so those lines are unrecoverable exactly where login bugs are being
 * chased. [log] tees every line to `println` (keeping logcat/Xcode behavior identical)
 * and into a capped in-memory buffer that a debug build can export from the login screen
 * (long-press the branding block → share sheet).
 *
 * The buffer is process-lifetime and never persisted; export is only offered in debug
 * builds (the same [DebugFlags.debugToolsAvailable] gate as the debug panel). Log lines
 * must still respect the existing redaction rules — cookie values only ever pass through
 * [describeSessionCookie] — so the buffer is no more sensitive than logcat already is.
 */
@OptIn(ExperimentalAtomicApi::class)
object DebugLog {

    /** Bounds memory: ~400 lines comfortably covers several full login attempts. */
    private const val MAX_ENTRIES = 400

    // Copy-on-write list swapped by CAS: log() must be callable from any thread
    // (WebView callbacks on the main thread, token exchange on a coroutine dispatcher)
    // without a platform lock.
    private val entries = AtomicReference<List<String>>(emptyList())

    /** Prints "FiberSocial: [message]" (exactly as call sites used to) and buffers it. */
    fun log(message: String) {
        println("FiberSocial: $message")
        val stamped = "${Clock.System.now()} $message"
        while (true) {
            val current = entries.load()
            val appended = current + stamped
            val next = if (appended.size > MAX_ENTRIES) appended.drop(appended.size - MAX_ENTRIES) else appended
            if (entries.compareAndSet(current, next)) return
        }
    }

    // Keeps the Android share Intent (EXTRA_TEXT crosses Binder, whose transaction
    // budget is ~1MB shared with everything else in flight) comfortably clear of
    // TransactionTooLargeException even with 400 debug-length URL lines buffered.
    private const val MAX_DUMP_CHARS = 120_000

    /**
     * The buffered lines, oldest first, one per line — the text handed to the share
     * sheet. Capped at [MAX_DUMP_CHARS] keeping the newest text (the first line may be
     * cut mid-way when the cap bites).
     */
    fun dump(): String = entries.load().joinToString("\n").takeLast(MAX_DUMP_CHARS)

    /**
     * Empties the buffer. Called on logout (a later user of the same process must not
     * export the previous account's login trace) and when cookie-value logging is
     * switched off (see [DebugFlags.setSessionCookieLogging] — lines already buffered
     * while it was on contain the live credential).
     */
    fun clear() {
        entries.store(emptyList())
    }
}

/**
 * A URL rendered for logging.
 *
 * A release build logs scheme, host and path only: the query and fragment can carry the
 * OAuth client id, a consent id or an authorization code, and the path alone is enough to
 * tell an off-flow navigation. A debug build logs the whole URL, except an auth redirect
 * (`fibersocial://auth/callback`), whose query holds the one-time authorization code: that
 * loses its query in every build. [describeNavigationForLog] describes such a navigation
 * by shape and is what navigation lines use.
 */
fun describeUrlForLog(url: String): String =
    if (DebugFlags.debugToolsAvailable && !looksLikeAuthRedirect(url)) url else urlWithoutQueryForLog(url)

/**
 * Log-scrubbing match for the auth redirect. It is wider than [isAuthRedirect], which decides
 * what the login flow accepts and must stay exact: it also matches a different scheme or host
 * case, a trailing slash and a longer path under the redirect (`.../callback/x`). Only a
 * debug build reads this, because a release build removes every query.
 */
private fun looksLikeAuthRedirect(url: String): Boolean {
    if (isAuthRedirect(url)) return true
    val cut = url.indexOfFirst { it == '?' || it == '#' }
    val base = (if (cut < 0) url else url.substring(0, cut)).trimEnd('/')
    return base.startsWith(RavelryAuthManager.REDIRECT_URI, ignoreCase = true)
}

private const val QUERY_REMOVED_MARKER = "<query removed>"

private fun urlWithoutQueryForLog(url: String): String {
    val cut = url.indexOfFirst { it == '?' || it == '#' }
    if (cut < 0) return url.take(MAX_PATH_LOG_CHARS)
    return url.substring(0, cut).take(MAX_PATH_LOG_CHARS) + "?" + QUERY_REMOVED_MARKER
}

private const val MAX_PATH_LOG_CHARS = 120

/**
 * One-line rendering of an exception and its cause chain, e.g.
 * `DarwinHttpRequestException: ... ← IOException: ...`. Exists because surfacing only
 * `e.message` (what the login screen shows) discards the exception class and causes —
 * the parts that distinguish a network drop from a serialization failure from a server
 * rejection.
 */
fun describeException(t: Throwable): String =
    generateSequence<Throwable>(t) { it.cause.takeIf { cause -> cause !== it } }
        .take(5)
        .joinToString(" ← ") { "${it::class.simpleName}: ${sanitizedExceptionMessage(it)}" }

/**
 * An exception message safe to buffer and print: kotlinx-serialization decode errors
 * append `JSON input: <minified document>` — a window of the raw response body. For the
 * token endpoint that body IS the token JSON (access + refresh token), so it must never
 * reach a log line; the class name and the message's diagnostic prefix carry everything
 * needed to tell a network drop from a serialization failure from a server rejection.
 * The cap bounds any other library's body-embedding habit the same way.
 */
private fun sanitizedExceptionMessage(t: Throwable): String =
    (t.message ?: "").substringBefore("JSON input:").trim().take(200)
