package com.myhobbyislearning.fibersocial.feed.models

import kotlinx.serialization.Serializable

/**
 * Ravelry's numeric id of a group ([Group.id]).
 *
 * A separate type from [ForumId] so that passing a forum id where a group id is expected does not
 * compile. The `@Serializable` value class reads and writes the bare number, so the Ravelry JSON
 * and every stored value (including map keys) keep their existing format.
 * [toString] returns the bare number so a string template builds the same URL or key as before.
 */
@Serializable
@kotlin.jvm.JvmInline
value class GroupId(val value: Long) {
    override fun toString(): String = value.toString()
}
