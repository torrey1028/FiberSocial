package com.myhobbyislearning.fibersocial.net

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Ravelry's `paginator` envelope, shared by every paged JSON endpoint (forum, groups,
 * messages). Lives here, next to [lenientJson], so each domain reads the same shape.
 */
@Serializable internal data class Paginator(
    val page: Int = 1,
    @SerialName("page_count") val pageCount: Int = 1,
    @SerialName("results") val totalResults: Int = 0,
)
