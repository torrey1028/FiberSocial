package com.myhobbyislearning.fibersocial.profile

import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A Ravelry user's public profile, from `people/{username}.json` (issue #194).
 * Only the fields the profile header renders.
 */
@Serializable
data class UserProfile(
    val id: Long = 0,
    val username: Username = Username(""),
    @SerialName("first_name") val firstName: String? = null,
    val location: String? = null,
    /** "About me" as rendered HTML (there's no plain-markdown field). */
    @SerialName("about_me_html") val aboutHtml: String? = null,
    @SerialName("large_photo_url") val largePhotoUrl: String? = null,
    @SerialName("photo_url") val photoUrl: String? = null,
    @SerialName("small_photo_url") val smallPhotoUrl: String? = null,
) {
    /**
     * Best available avatar for the profile header. Skips blanks, not just nulls:
     * Ravelry occasionally serves an empty string for a photo size it hasn't generated,
     * and a plain elvis chain would stop at "" and yield a broken empty-URL reference.
     */
    val avatarUrl: String? get() =
        listOf(largePhotoUrl, photoUrl, smallPhotoUrl).firstOrNull { !it.isNullOrBlank() }
}
