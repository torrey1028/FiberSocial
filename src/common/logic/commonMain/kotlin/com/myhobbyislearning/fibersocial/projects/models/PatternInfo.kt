package com.myhobbyislearning.fibersocial.projects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A Ravelry database pattern, enough to link a project's pattern to its library page and
 * name the designer (issue #103).
 */
@Serializable
data class PatternInfo(
    val id: Long = 0,
    val name: String = "",
    val permalink: String = "",
    @SerialName("pattern_author") val author: PatternAuthor? = null,
) {
    /** The pattern's library page URL. */
    val webUrl: String get() = "https://www.ravelry.com/patterns/library/$permalink"
}

/** A pattern's designer. */
@Serializable
data class PatternAuthor(
    val id: Long = 0,
    val name: String = "",
    val permalink: String = "",
)
