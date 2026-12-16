package com.myhobbyislearning.fibersocial.testing

import kotlinx.coroutines.Job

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
