package com.myhobbyislearning.fibersocial.notifications

import kotlin.test.Test
import kotlin.test.assertEquals

class KnownRetentionTest {

    private val window = KNOWN_RETENTION.inWholeMilliseconds
    private val now = 10 * window

    @Test
    fun `keeps entries seen inside the window`() {
        val known = mapOf("a" to now, "b" to now - window + 1)
        assertEquals(known, known.pruneByLastSeen(now) { it })
    }

    @Test
    fun `drops entries seen exactly at or before the window edge`() {
        val known = mapOf("edge" to now - window, "old" to 0L, "fresh" to now)
        assertEquals(mapOf("fresh" to now), known.pruneByLastSeen(now) { it })
    }

    @Test
    fun `reads the last seen time from the value`() {
        val known = mapOf(
            1L to KnownTopicActivity(postCount = 3, lastSeenMs = now),
            2L to KnownTopicActivity(postCount = 9, lastSeenMs = 0L),
        )
        assertEquals(setOf(1L), known.pruneByLastSeen(now) { it.lastSeenMs }.keys)
    }

    @Test
    fun `empty map stays empty`() {
        assertEquals(emptyMap(), emptyMap<String, Long>().pruneByLastSeen(now) { it })
    }
}
