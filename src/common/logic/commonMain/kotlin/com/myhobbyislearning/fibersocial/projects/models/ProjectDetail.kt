package com.myhobbyislearning.fibersocial.projects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A Ravelry project's full detail, as returned by `projects/{username}/{id}.json`.
 * Only the fields the in-app project page renders (issue #103).
 */
@Serializable
data class ProjectDetail(
    val id: Long = 0,
    val name: String = "",
    val permalink: String = "",
    @SerialName("pattern_name") val patternName: String? = null,
    @SerialName("status_name") val statusName: String? = null,
    @SerialName("craft_name") val craftName: String? = null,
    /** Percent complete, 0–100, or null when the owner doesn't track it. */
    val progress: Int? = null,
    val started: String? = null,
    val completed: String? = null,
    @SerialName("made_for") val madeFor: String? = null,
    val size: String? = null,
    /** ID of the linked Ravelry database pattern, or null for a free-text pattern name. */
    @SerialName("pattern_id") val patternId: Long? = null,
    /** Public project notes as raw Markdown source (canonical, like post bodies). */
    val notes: String? = null,
    /** Ravelry's HTML rendering of [notes]; used for emoji resolution. */
    @SerialName("notes_html") val notesHtml: String? = null,
    @SerialName("tag_names") val tagNames: List<String> = emptyList(),
    val photos: List<ProjectPhoto> = emptyList(),
)
