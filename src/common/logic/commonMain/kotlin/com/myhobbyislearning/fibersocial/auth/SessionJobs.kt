package com.myhobbyislearning.fibersocial.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The calls of one view model that belong to the logged-in account and are still running.
 * [SessionScoped.resetSession] calls [cancelAll].
 *
 * A generation check drops the result of a call, not the request. A call that waits on a
 * 429 pause reads the token after the wait, so without cancelling it, a request that an
 * account started would go out with the next account's token.
 *
 * Main thread only, like the view model that owns it: the set has no lock.
 */
internal class SessionJobs {
    private val jobs = mutableSetOf<Job>()

    /** Launches [block] on [scope] as a job that [cancelAll] cancels. */
    fun launch(scope: CoroutineScope, block: suspend CoroutineScope.() -> Unit): Job =
        track(scope.launch(block = block))

    /** Adds an already started [job] to the set until it completes. */
    fun track(job: Job): Job {
        jobs += job
        job.invokeOnCompletion { jobs -= job }
        return job
    }

    /** Cancels every job that still runs. */
    fun cancelAll() {
        jobs.toList().forEach { it.cancel() }
        jobs.clear()
    }
}
