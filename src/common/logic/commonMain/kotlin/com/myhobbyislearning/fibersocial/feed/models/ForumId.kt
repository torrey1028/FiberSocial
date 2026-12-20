package com.myhobbyislearning.fibersocial.feed.models

import kotlinx.serialization.Serializable

/**
 * Ravelry's numeric id of a forum ([Group.forumId], [Topic.forumId]).
 *
 * A separate type from [GroupId] so that passing a group id where a forum id is expected does not
 * compile. The `@Serializable` value class reads and writes the bare number, so the Ravelry JSON
 * and every stored value keep their existing format.
 * [toString] returns the bare number so a string template builds the same URL or key as before.
 */
@Serializable
@kotlin.jvm.JvmInline
value class ForumId(val value: Long) {
    override fun toString(): String = value.toString()
}
