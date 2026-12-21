package com.myhobbyislearning.fibersocial.feed.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A Ravelry user, as returned by `/current_user.json` and embedded in topic detail responses.
 *
 * @property username Ravelry handle, used in profile URLs and API paths. A user can rename it.
 * @property id Ravelry user id, which a rename does not change. Absent in embedded user objects
 *   that omit it.
 * @property avatarUrl Optional URL to the user's small profile photo.
 */
@Serializable
data class RavelryUser(
    val username: Username,
    @SerialName("small_photo_url") val avatarUrl: String? = null,
    val id: Long? = null,
) {
    /**
     * The key under which per-account data on the device is kept: the user id, which stays
     * the same when the user renames the account. Falls back to the lowercased username
     * only when the response has no id.
     */
    val accountKey: String get() = id?.toString() ?: username.value.lowercase()
}

/**
 * True when [a] and [b] name the same Ravelry user. Ravelry usernames keep their case but
 * are not case-distinct, so the comparison ignores case. A `null` on either side (an author
 * or sender Ravelry omitted) is nobody, so it never matches.
 */
fun sameUsername(a: Username?, b: Username?): Boolean =
    a != null && b != null && a.value.equals(b.value, ignoreCase = true)
