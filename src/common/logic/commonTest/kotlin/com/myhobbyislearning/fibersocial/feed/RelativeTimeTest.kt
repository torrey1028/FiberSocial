package com.myhobbyislearning.fibersocial.feed

import kotlin.time.Instant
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
