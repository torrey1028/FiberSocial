package com.myhobbyislearning.fibersocial.net

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Where JSON decoding and HTML parsing run. The view models' scopes run on the main
 * thread (`Dispatchers.Main.immediate` on Android, `MainScope()` on iOS), so a decode or a
 * parse written inline in a repository or an API class would freeze the UI for its duration.
 * [offMain] moves it here, and the caller resumes on its own dispatcher with the result.
 */
internal object ParseDispatcher {
    /**
     * `Dispatchers.Default` in the app. This is a test seam: production code never writes
     * it. A test replaces it with a dispatcher that records the work it receives (or that
     * runs on the test scheduler) and restores the earlier value after the test. The value
     * is global, so tests that swap it must not run in parallel with each other.
     */
    @kotlin.concurrent.Volatile
    internal var dispatcher: CoroutineDispatcher = Dispatchers.Default
}

/**
 * Runs [block], a pure decode or parse of data already in memory, on [ParseDispatcher]. Do
 * not touch view model state in [block]: the caller applies the result on its own
 * dispatcher after this returns. An exception thrown by [block] reaches the caller
 * unchanged. [offMain] is a suspension point, so a caller that wraps it in a `try` with
 * `catch (e: Exception)` must rethrow `CancellationException` before that catch, as
 * `ForumApi.postReply` does.
 */
internal suspend inline fun <T> offMain(crossinline block: () -> T): T =
    withContext(ParseDispatcher.dispatcher) { block() }
