package com.myhobbyislearning.fibersocial.projects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One photo on a Ravelry project, at the sizes the API serves.
 * Ravelry photo hosting for projects is free — unlike forum-post attachment
 * hosting, which needs a Ravelry Extras subscription.
 */
@Serializable
data class ProjectPhoto(
    val id: Long = 0,
    /** Tiny 75×75 square thumbnail. */
    @SerialName("square_url") val squareUrl: String? = null,
    /** Thumbnail, 100px on the longest side. */
    @SerialName("thumbnail_url") val thumbnailUrl: String? = null,
    /** Small image, 240px on the longest side. */
    @SerialName("small_url") val smallUrl: String? = null,
    /** Medium image, 500px on the longest side. */
    @SerialName("medium_url") val mediumUrl: String? = null,
    /** Medium2 image, 640px on the longest side. */
    @SerialName("medium2_url") val medium2Url: String? = null,
) {
    /** Best URL to embed in a post body: the largest medium size available. */
    val embedUrl: String? get() = firstNonBlank(medium2Url, mediumUrl, smallUrl, thumbnailUrl, squareUrl)

    /** Best URL for a picker grid thumbnail. */
    val gridUrl: String? get() = firstNonBlank(smallUrl, thumbnailUrl, squareUrl, mediumUrl, medium2Url)
}

// Skips blanks, not just nulls: Ravelry occasionally serves an empty string for
// a size it hasn't generated, and a plain elvis chain would stop at "" and yield
// a broken empty-URL image reference instead of falling through to a real size.
private fun firstNonBlank(vararg candidates: String?): String? =
    candidates.firstOrNull { !it.isNullOrBlank() }
