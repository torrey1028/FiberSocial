package com.myhobbyislearning.fibersocial.feed.models

import kotlinx.serialization.Serializable

/**
 * Ravelry's numeric id of a forum topic ([Topic.id], [FeedItem.id]).
 *
 * A separate type from [GroupId] and [ForumId] so that passing a group or forum id where a topic id
 * is expected does not compile. The `@Serializable` value class reads and writes the bare number,
 * so the Ravelry JSON and every stored value keep their existing format.
 * [toString] returns the bare number so a string template builds the same URL, tag or key as before.
 */
@Serializable
@kotlin.jvm.JvmInline
value class TopicId(val value: Long) {
    override fun toString(): String = value.toString()
}
