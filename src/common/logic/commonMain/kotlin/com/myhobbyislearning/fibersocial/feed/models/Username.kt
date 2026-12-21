package com.myhobbyislearning.fibersocial.feed.models

import kotlinx.serialization.Serializable

/**
 * A Ravelry username (the handle in `/people/{username}`), kept apart from display names,
 * permalinks, subjects and search terms so that one cannot be passed where the other is meant.
 *
 * The `@Serializable` value class reads and writes the bare string, so the Ravelry JSON and every
 * stored value keep their existing format. [toString] returns the bare string so a string template
 * builds the same URL, `@name` text or key as before.
 *
 * `==` is case-sensitive, but Ravelry usernames are not case-distinct. Compare two usernames with
 * [sameUsername], never with `==`, wherever the comparison asks "is this the same person".
 */
@Serializable
@kotlin.jvm.JvmInline
value class Username(val value: String) {
    override fun toString(): String = value
}
