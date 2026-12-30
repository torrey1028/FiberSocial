package com.myhobbyislearning.fibersocial.feed

import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class RelativeTimeTest {
    private val now = Instant.parse("2026-07-03T12:00:00Z")

    private fun relativeAt(raw: String?) = relativeTimeOf(parseRavelryTimestamp(raw), now)

    @Test
    fun `null input renders empty`() {
        assertEquals("", relativeAt(null))
    }

    @Test
    fun `unparseable input renders empty`() {
        assertEquals("", relativeAt("not a date"))
    }

    @Test
    fun `minutes ago under an hour`() {
        assertEquals("30m ago", relativeAt("2026/07/03 11:30:00 +0000"))
    }

    @Test
    fun `hours ago under a day`() {
        assertEquals("5h ago", relativeAt("2026/07/03 07:00:00 +0000"))
    }

    @Test
    fun `days ago under a week`() {
        assertEquals("2d ago", relativeAt("2026/07/01 12:00:00 +0000"))
    }

    @Test
    fun `weeks ago`() {
        assertEquals("2w ago", relativeAt("2026/06/19 12:00:00 +0000"))
    }

    @Test
    fun `51 weeks still renders in weeks`() {
        // 357 days before now.
        assertEquals("51w ago", relativeAt("2025/07/11 12:00:00 +0000"))
    }

    @Test
    fun `exactly 52 weeks renders month and year`() {
        // 364 days before now: 2025-07-04.
        assertEquals("Jul 2025", relativeAt("2025/07/04 12:00:00 +0000"))
    }

    @Test
    fun `two years ago renders month and year without ago`() {
        assertEquals("Mar 2024", relativeAt("2024/03/15 09:30:00 +0000"))
    }

    @Test
    fun `month and year use the given time zone`() {
        // 2024-03-01 02:00 UTC is still 29 Feb in New York (UTC-5).
        val instant = parseRavelryTimestamp("2024/03/01 02:00:00 +0000")
        assertEquals("Mar 2024", relativeTimeOf(instant, now, TimeZone.UTC))
        assertEquals("Feb 2024", relativeTimeOf(instant, now, TimeZone.of("America/New_York")))
        assertEquals(
            "Feb 2024",
            relativeTimeSince(
                instant!!.toEpochMilliseconds(),
                now,
                TimeZone.of("America/New_York"),
            ),
        )
    }

    @Test
    fun `a future timestamp from clock skew renders as zero minutes ago`() {
        // VM-B9: a device clock a few minutes behind the server used to show "-3m ago".
        assertEquals("0m ago", relativeAt("2026/07/03 12:03:00 +0000"))
        assertEquals("0m ago", relativeTimeSince(now.toEpochMilliseconds() + 3 * 60_000, now))
    }

    @Test
    fun `non-utc offsets are normalized before comparing`() {
        // 07:00 -0500 is 12:00 UTC — exactly "now".
        assertEquals("0m ago", relativeAt("2026/07/03 07:00:00 -0500"))
    }

    @Test
    fun `regex-shaped but semantically invalid dates render empty`() {
        // Matches the "yyyy/MM/dd HH:mm:ss Z" shape but month 13 isn't a real month —
        // exercises the catch-all around the LocalDateTime construction.
        assertEquals("", relativeAt("2026/13/01 00:00:00 +0000"))
    }

    @Test
    fun `default now argument is today`() {
        // No fixed `now` passed — just confirms the default-parameter overload runs
        // without throwing, since a fresh timestamp is always "0m ago" or unparseable.
        assertEquals("", relativeTimeOf(null))
    }
}
