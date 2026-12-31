package com.myhobbyislearning.fibersocial.debug

/**
 * The one logger for diagnostics in the view models and repositories (log hygiene, part 2).
 *
 * A bare `println` always prints, also in a release build. That put usernames, search
 * terms, group names, event permalinks and raw exception text in the logs of every
 * installed app. This logger keeps a release log free of that data:
 * - [d] prints only in a debug build ([DebugFlags.debugToolsAvailable]). A
 *   release build builds the string but drops it.
 * - [error] prints in every build, but a release build gets only the exception class name.
 *   A debug build also gets the exception message.
 *
 * A debug build also copies each printed line to a file in the app's cache directory
 * ([DiagFileLog]), for a tester who cannot keep a console attached.
 *
 * Every line keeps the "FiberSocial: " prefix, so the logcat filter still works.
 *
 * Login-flow lines do not use this logger. They use [DebugLog.log], which also keeps the
 * line in the buffer that a debug build can export. Never put a session cookie in any log
 * call; use [describeSessionCookie].
 */
object AppLog {

    /** Where the finished line goes. Tests replace it to read the output. */
    internal var sink: (String) -> Unit = { println(it) }

    /** Logs [message] in a debug build only. */
    fun d(message: String) {
        if (DebugFlags.debugToolsAvailable) print(message)
    }

    /**
     * Logs a performance timing line ([PerfLog]) in a debug build, or in a build that turned
     * perf logging on ([DebugFlags.initPerfLogging]). A release build drops it. The line must
     * not hold personal data, because a perf build is otherwise a release build.
     */
    fun perf(message: String) {
        if (DebugFlags.perfLoggingEnabled) print(message)
    }

    /**
     * Logs a failure. [context] must not contain personal data. A release build prints the
     * exception class only. A debug build prints the message as well.
     */
    fun error(context: String, e: Throwable) {
        val detail = if (DebugFlags.debugToolsAvailable) "${e::class.simpleName}: ${e.message}" else "${e::class.simpleName}"
        print("$context: $detail")
    }

    private fun print(message: String) {
        val line = "FiberSocial: $message"
        sink(line)
        // A copy goes to the diagnostic file in a debug build only ([DiagFileLog]).
        DiagFileLog.record(line)
    }
}
