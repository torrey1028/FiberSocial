package com.myhobbyislearning.fibersocial.profile

import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.UserSearchResult
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.net.RavelryEndpoints
import com.myhobbyislearning.fibersocial.net.RavelryJsonTransport
import com.myhobbyislearning.fibersocial.net.lenientJson
import com.myhobbyislearning.fibersocial.net.offMain
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Every `/search.json` result type except `User`. A deny-list on purpose: if Ravelry
// re-spells the user type, a stray row shows in the picker. An allow-list would instead
// return nothing, and an empty picker looks like "no such person".
private val NON_USER_SEARCH_TYPES = listOf(
    "PatternAuthor", "PatternSource", "Pattern", "YarnCompany", "Yarn",
    "Group", "Event", "Project", "Page", "Topic", "Shop",
)

/**
 * The user domain of the Ravelry JSON API: the signed-in user, public profiles and user
 * search. [com.myhobbyislearning.fibersocial.feed.RavelryApiClient] delegates here.
 *
 * Takes the shared [RavelryJsonTransport], so auth, refresh and 403 handling stay in one place.
 */
internal class ProfileApi(private val json: RavelryJsonTransport) {

    suspend fun getCurrentUser(): RavelryUser {
        val raw = json.get(RavelryEndpoints.CURRENT_USER)
        return offMain { lenientJson.decodeFromString<CurrentUserResponse>(raw).user }
    }

    suspend fun getUserProfile(username: Username): UserProfile {
        val raw = json.get(RavelryEndpoints.person(username))
        return offMain { lenientJson.decodeFromString<UserProfileResponse>(raw).user }
    }

    /**
     * There is no `/people/search.json`; the global search with `types=User` is the only
     * user search. The query goes in the URL because a GET has no body.
     * Results with no usable username are dropped.
     */
    suspend fun searchUsers(query: String, limit: Int): List<UserSearchResult> {
        val raw = json.get(RavelryEndpoints.SEARCH) {
            append("query", query)
            append("types", "User")
            append("limit", limit.toString())
        }
        return offMain { lenientJson.decodeFromString<SearchResponse>(raw).results }
            .filterNot { result ->
                val type = result.record?.type ?: return@filterNot false
                NON_USER_SEARCH_TYPES.any { it.equals(type, ignoreCase = true) }
            }
            .mapNotNull { result ->
                // A present record with a blank permalink is dropped. The title is free
                // text, so it is a fallback only when the record is missing entirely.
                val username = if (result.record != null) {
                    result.record.permalink?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                } else {
                    result.title.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                }
                UserSearchResult(
                    id = result.record?.id,
                    username = Username(username),
                    displayName = result.title.takeIf { it.isNotBlank() } ?: username,
                    avatarUrl = result.tinyImageUrl ?: result.imageUrl,
                )
            }
    }

    @Serializable private data class CurrentUserResponse(val user: RavelryUser)
    @Serializable private data class UserProfileResponse(val user: UserProfile)

    // Generic search envelope: every field is optional so a hit of any type decodes.
    @Serializable private data class SearchResponse(val results: List<SearchResult> = emptyList())
    @Serializable private data class SearchResult(
        val title: String = "",
        @SerialName("type_name") val typeName: String? = null,
        val caption: String? = null,
        @SerialName("tiny_image_url") val tinyImageUrl: String? = null,
        @SerialName("image_url") val imageUrl: String? = null,
        val record: SearchRecord? = null,
    )
    @Serializable private data class SearchRecord(
        val type: String? = null,
        val id: Long? = null,
        val permalink: String? = null,
        val uri: String? = null,
    )
}
