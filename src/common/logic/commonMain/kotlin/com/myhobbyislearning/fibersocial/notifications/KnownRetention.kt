package com.myhobbyislearning.fibersocial.notifications

import kotlin.time.Duration.Companion.days

/**
 * How long a planner remembers a known item (event, topic, group mark or message mark)
 * after a sync last saw it. After that the item is forgotten and re-seeds silently on
 * return.
 */
internal val KNOWN_RETENTION = 60.days

/**
 * Drops the entries whose last-seen time is [KNOWN_RETENTION] or more before [nowMs].
 * [lastSeenMs] reads an entry's last-seen epoch millis.
 *
 * Used by the event, group-post and My Posts planners. The message planner has one mark
 * and not a map, so it applies the same rule through `MessageNotifications.isLiveAt`.
 */
internal fun <K, V> Map<K, V>.pruneByLastSeen(nowMs: Long, lastSeenMs: (V) -> Long): Map<K, V> =
    filterValues { nowMs - lastSeenMs(it) < KNOWN_RETENTION.inWholeMilliseconds }
