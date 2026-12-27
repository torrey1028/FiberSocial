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
     * `Dispatchers.Default` in the app. A test replaces it with a dispatcher that records
     * the work it receives, and restores the default in `finally`.
     */
    @kotlin.concurrent.Volatile
    internal var dispatcher: CoroutineDispatcher = Dispatchers.Default
}

/**
 * Runs [block], a pure decode or parse of data already in memory, on [ParseDispatcher]. Do
 * not touch view model state in [block]: the caller applies the result on its own
 * dispatcher after this returns. Cancellation and exceptions pass through unchanged.
 */
internal suspend inline fun <T> offMain(crossinline block: () -> T): T =
    withContext(ParseDispatcher.dispatcher) { block() }
