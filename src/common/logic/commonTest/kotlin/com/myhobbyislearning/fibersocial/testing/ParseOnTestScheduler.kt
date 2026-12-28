package com.myhobbyislearning.fibersocial.testing

import com.myhobbyislearning.fibersocial.net.ParseDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher

/**
 * A dispatcher on the test's scheduler, for a test that pins the order of work to one thread
 * (it passes it to the mock engine as well). It also puts [ParseDispatcher] on that scheduler:
 * else a decode hops to `Dispatchers.Default`, and the code after it continues on a worker
 * thread, which reopens the race the pinned engine closes.
 *
 * The test class must call [restoreParseDispatcher] in an `@AfterTest`. [ParseDispatcher] is
 * global, so tests that use this must not run in parallel.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun TestScope.pinToTestScheduler(): CoroutineDispatcher {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    ParseDispatcher.dispatcher = dispatcher
    return dispatcher
}

/** Puts [ParseDispatcher] back to what the app uses. */
fun restoreParseDispatcher() {
    ParseDispatcher.dispatcher = Dispatchers.Default
}
