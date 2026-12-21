package com.myhobbyislearning.fibersocial.testing

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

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
 * parked on a gate. Without it the test ends only at the `runTest` limit. The wait is in real
 * time for the reason given at [awaitSignal]. Pass a [Job] into [block] explicitly: inside it,
 * `coroutineContext[Job]` is the job of this wrapper, not the test's.
 */
suspend fun <T> withRealTimeout(timeout: Duration = 5.seconds, block: suspend () -> T): T =
    withContext(Dispatchers.Default) { withTimeout(timeout) { block() } }
