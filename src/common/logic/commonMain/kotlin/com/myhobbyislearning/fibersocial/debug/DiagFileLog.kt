package com.myhobbyislearning.fibersocial.debug

import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** The file behind [DiagFileLog]. Each platform supplies one that works on its own container. */
interface DiagFileStore {
    /** Appends [text] to the file, creating it when needed, and flushes before it returns. */
    fun append(text: String)

    /** The size of the file in bytes, or 0 when it does not exist. */
    fun size(): Long

    /** The whole file as text, or an empty string when it does not exist. */
    fun readText(): String

    /** Replaces the whole file with [text]. */
    fun replace(text: String)
}

/** Name of the diagnostic file in the app's cache directory, on both platforms. */
const val DIAG_LOG_FILE_NAME = "fibersocial-diag.log"

/**
 * Writes one line to a [DiagFileStore] for each log line: a UTC time stamp with milliseconds,
 * then the line. The file stays below [maxBytes]: when an append takes it over, the newest half
 * stays. The caller gives the time of each line. A line that carries a session cookie is cut before the cookie. A failure of the store
 * is swallowed, because this is a debug aid only.
 */
internal class DiagFileWriter(
    private val store: DiagFileStore,
    private val maxBytes: Long = DiagFileLog.MAX_BYTES,
) {
    private var knownSize: Long = runCatching { store.size() }.getOrDefault(0L)

    fun write(message: String, atMillis: Long) {
        try {
            val line = "${isoTimestamp(atMillis)} ${redact(message)}\n"
            store.append(line)
            knownSize += line.length
            if (knownSize > maxBytes) trim()
        } catch (_: Exception) {
            // Debug aid only: a full disk or a missing folder must not break the app.
        }
    }

    private fun trim() {
        val text = store.readText()
        val kept = text.substring(text.length / 2).substringAfter('\n', "")
        store.replace(kept)
        knownSize = store.size()
    }

    companion object {
        private val COOKIE_TAIL = Regex("""cookie\b.*""", RegexOption.IGNORE_CASE)

        /** Cuts everything from the word "cookie" to the end of the line. */
        fun redact(message: String): String = message.replace(COOKIE_TAIL, "cookie [removed]")

        /** `2026-12-31T08:05:09.007Z`, in UTC, with three digits of milliseconds. */
        fun isoTimestamp(epochMillis: Long): String {
            val at = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.UTC)
            fun pad(value: Int, width: Int = 2) = value.toString().padStart(width, '0')
            return "${pad(at.year, 4)}-${pad(at.monthNumber)}-${pad(at.dayOfMonth)}T" +
                "${pad(at.hour)}:${pad(at.minute)}:${pad(at.second)}." +
                "${pad(at.nanosecond / 1_000_000, 3)}Z"
        }
    }
}

/**
 * A copy of the debug log lines in a file in the app's own container, so a tester can read what
 * the app logged while it was in the background or after it was suspended (a console capture
 * needs a connected device from a launch). Debug builds only: [install] does nothing and
 * [record] drops the line unless [DebugFlags.debugToolsAvailable] is true. [AppLog] calls
 * [record] for the same lines it prints.
 *
 * [record] never blocks the caller: it stamps the line, queues it, and one coroutine writes the lines in
 * order, one flushed append for each line.
 */
object DiagFileLog {
    /** The file size limit: when a write takes the file over it, the newest half stays. */
    const val MAX_BYTES: Long = 2L * 1024 * 1024

    private class Entry(val atMillis: Long, val message: String)

    private var queue: Channel<Entry>? = null
    private var clock: () -> Long = { 0L }
    private var worker: Job? = null

    /**
     * Starts the copy to [store]. Call it once at startup, after [DebugFlags.initDebugBuild].
     * A second call replaces the first. [scope] runs the writer, [nowMillis] gives the time of each line when it is logged.
     */
    fun install(
        store: DiagFileStore,
        scope: CoroutineScope = CoroutineScope(Dispatchers.Default),
        nowMillis: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
        maxBytes: Long = MAX_BYTES,
    ) {
        if (!DebugFlags.debugToolsAvailable) return
        worker?.cancel()
        val lines = Channel<Entry>(Channel.UNLIMITED)
        val writer = DiagFileWriter(store, maxBytes)
        queue = lines
        clock = nowMillis
        worker = scope.launch { for (line in lines) writer.write(line.message, line.atMillis) }
    }

    /** Queues [message] for the file. Does nothing outside a debug build. */
    internal fun record(message: String) {
        if (!DebugFlags.debugToolsAvailable) return
        queue?.trySend(Entry(clock(), message))
    }

    /** Test-only: forget the writer. */
    internal fun resetForTest() {
        worker?.cancel()
        worker = null
        queue = null
    }
}
