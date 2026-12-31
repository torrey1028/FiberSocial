package com.myhobbyislearning.fibersocial.feed

import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

private val RAVELRY_DATE_REGEX =
    Regex("""^(\d{4})/(\d{2})/(\d{2}) (\d{2}):(\d{2}):(\d{2}) ([+-])(\d{2})(\d{2})$""")

/**
 * Parses a Ravelry API timestamp (`"yyyy/MM/dd HH:mm:ss Z"`, e.g.
 * `"2026/07/03 10:00:00 +0000"`) into an [Instant], or `null` when it is absent or not in
 * that shape.
 *
 * Note the format is Ravelry's own, NOT ISO-8601, so these strings must never be compared
 * lexicographically or handed to an ISO parser — go through here instead. Used by
 * [RavelryTimestampSerializer], which decodes the wire strings into [Instant]s for the
 * models, and by tests that need an [Instant] from a wire string. Pair it with
 * [relativeTimeOf] to render a timestamp string.
 */
fun parseRavelryTimestamp(dateString: String?): Instant? {
    if (dateString == null) return null
    val match = RAVELRY_DATE_REGEX.matchEntire(dateString) ?: return null
    return try {
        val g = match.groupValues
        val local = LocalDateTime(
            year = g[1].toInt(),
            monthNumber = g[2].toInt(),
            dayOfMonth = g[3].toInt(),
            hour = g[4].toInt(),
            minute = g[5].toInt(),
            second = g[6].toInt(),
        )
        val sign = if (g[7] == "-") -1 else 1
        val offsetSeconds = sign * (g[8].toInt() * 3600 + g[9].toInt() * 60)
        local.toInstant(UtcOffset(seconds = offsetSeconds))
    } catch (_: Exception) {
        null
    }
}

/**
 * Renders how long ago [instant] was, relative to [now] (`"30m ago"`, `"5h ago"`,
 * `"2d ago"`, `"2w ago"`). From 52 weeks on it shows the month and year of [instant] in
 * [timeZone] instead (`"Mar 2024"`, no "ago"). Empty string when it is `null`.
 */
fun relativeTimeOf(
    instant: Instant?,
    now: Instant = Clock.System.now(),
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
): String =
    if (instant == null) "" else relativeTimeSince(instant.toEpochMilliseconds(), now, timeZone)

/**
 * Same wording as [relativeTimeOf], for callers that already hold epoch millis rather than
 * an [Instant].
 *
 * Exists for [com.myhobbyislearning.fibersocial.messages.MessageThread.lastActivityAt],
 * which is the newest PARSEABLE timestamp across a whole conversation — a thread's newest
 * message may itself have an unparseable `sent_at`, so re-deriving the string to hand to
 * [parseRavelryTimestamp] would silently render the wrong message's age (or nothing at all).
 * [relativeTimeOf] delegates here so both surfaces can never drift apart in their bucketing.
 */
fun relativeTimeSince(
    epochMillis: Long,
    now: Instant = Clock.System.now(),
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
): String {
    // Clock skew can put a server timestamp slightly in the future; never render "-3m ago".
    val minutes = ((now.toEpochMilliseconds() - epochMillis) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 60 -> "${minutes}m ago"
        minutes < 60 * 24 -> "${minutes / 60}h ago"
        minutes < 60 * 24 * 7 -> "${minutes / (60 * 24)}d ago"
        minutes < MINUTES_PER_WEEK * WEEKS_BEFORE_MONTH_YEAR ->
            "${minutes / MINUTES_PER_WEEK}w ago"
        else -> monthAndYear(epochMillis, timeZone)
    }
}

private const val MINUTES_PER_WEEK = 60L * 24 * 7
private const val WEEKS_BEFORE_MONTH_YEAR = 52L
private val MONTH_ABBREVIATIONS = listOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
)

/** English month abbreviation and year of the instant in [timeZone], e.g. `"Mar 2024"`. */
private fun monthAndYear(epochMillis: Long, timeZone: TimeZone): String {
    val date = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(timeZone)
    return "${MONTH_ABBREVIATIONS[date.monthNumber - 1]} ${date.year}"
}
