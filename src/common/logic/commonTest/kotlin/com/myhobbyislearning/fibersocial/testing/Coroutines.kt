package com.myhobbyislearning.fibersocial.testing

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Waits until every child of [job] has finished, including children that other children start.
 *
 * Use this as `awaitChildren(coroutineContext[Job]!!)` inside `runTest`. A single snapshot join
 * (`job.children.toList().forEach { it.join() }`) misses work that a first child launches
 * later, which made tests flaky (#387, #452). This version joins again until no child is left.
 */
suspend fun awaitChildren(job: Job) {
    while (true) {
        val children = job.children.toList()
        if (children.isEmpty()) return
        children.forEach { it.join() }
    }
}

/** Like [awaitChildren], but does not wait for [excluded]. */
suspend fun awaitChildrenExcept(job: Job, excluded: Job) {
    while (true) {
        val children = job.children.filter { it != excluded }.toList()
        if (children.isEmpty()) return
        children.forEach { it.join() }
    }
}

/**
 * Runs [block] and fails the test if it takes longer than [timeout] of real time. Use it for a wait
 * that can never end when the code under test breaks, such as a join on a request that stays
 * parked on a gate. Without it the test ends only at the `runTest` limit.
 *
 * The limit is real time because under virtual time the clock jumps ahead while a request still
 * runs on an IO thread (see [awaitSignal]). A watchdog on `Dispatchers.Default` cancels the
 * calling coroutine; the resulting [CancellationException] is turned into an [AssertionError] so
 * the runner reports a failure. This does not use `withContext` or `coroutineScope`: either
 * would add a child job to the test job, and `awaitChildren(coroutineContext[Job]!!)` in
 * [block] would then wait for that child, that is, for itself.
 */
suspend fun <T> withRealTimeout(timeout: Duration = 5.seconds, block: suspend () -> T): T {
    val caller = currentCoroutineContext()[Job]!!
    var timedOut = false
    val watchdog = CoroutineScope(Dispatchers.Default).launch {
        delay(timeout)
        timedOut = true
        caller.cancel(CancellationException("Timed out after $timeout of real time"))
    }
    try {
        return block()
    } catch (e: CancellationException) {
        // The watchdog's cancellation would end the test body as "cancelled", which a runner may
        // not report as a failure. Turn it into an AssertionError so it always does.
        if (timedOut) throw AssertionError("Timed out after $timeout of real time", e)
        throw e
    } finally {
        watchdog.cancel()
    }
}
