package com.myhobbyislearning.fibersocial.projects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A project as returned by `projects/{username}/list.json` — just enough to
 * render a picker row and fetch its photos.
 */
@Serializable
data class ProjectSummary(
    val id: Long,
    val name: String = "",
    val permalink: String = "",
    @SerialName("first_photo") val firstPhoto: ProjectPhoto? = null,
    @SerialName("photos_count") val photosCount: Int = 0,
)
