package com.myhobbyislearning.fibersocial.projects

import com.myhobbyislearning.fibersocial.feed.RavelryTimestampSerializer
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import kotlin.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A comment on a project. Ravelry serves the body only as rendered HTML ([commentHtml]);
 * there's no Markdown source field for comments.
 */
@Serializable
data class ProjectComment(
    val id: Long = 0,
    @SerialName("comment_html") val commentHtml: String = "",
    @Serializable(with = RavelryTimestampSerializer::class)
    @SerialName("created_at") val createdAt: Instant? = null,
    val user: RavelryUser? = null,
)
