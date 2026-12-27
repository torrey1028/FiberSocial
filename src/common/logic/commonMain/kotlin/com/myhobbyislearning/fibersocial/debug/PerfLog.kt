package com.myhobbyislearning.fibersocial.debug

import kotlin.time.TimeSource

/**
 * Timing marks for the performance investigation (docs/planning/performance.md).
 *
 * Every line goes through [AppLog.perf], so a release build prints nothing. A debug build
 * prints them, and so does the `perf` build, which turns on only this and nothing else.
 * A line carries a scenario name and a duration only: never a user name, group name, topic title or query.
 * The logcat timestamp of a `start` mark and of its `end` mark give the wall-clock span,
 * and the `http` lines between them (see [RequestTimingPlugin]) give the request count.
 * A `start` mark with no `end` mark means the scenario returned early or failed, not that it
 * hung.
 */
object PerfLog {

    /** Logs the start of [scenario]. */
    fun start(scenario: String) = AppLog.perf("perf start $scenario")

    /** Logs a point in time inside a scenario. */
    fun event(name: String) = AppLog.perf("perf event $name")

    /** Logs the end of [scenario] with the time since [startedAt]. */
    fun end(scenario: String, startedAt: TimeSource.Monotonic.ValueTimeMark) =
        AppLog.perf("perf end $scenario ${startedAt.elapsedNow().inWholeMilliseconds}ms")

    /** Runs [block] and logs its duration as [scenario]. */
    suspend fun <T> timed(scenario: String, block: suspend () -> T): T {
        val mark = TimeSource.Monotonic.markNow()
        start(scenario)
        try {
            return block()
        } finally {
            end(scenario, mark)
        }
    }

    /** The text of one `http` line. [path] must not hold personal data. */
    internal fun httpLine(host: String, method: String, path: String, status: Int, millis: Long) =
        "perf http $method $host$path $status ${millis}ms"
}
