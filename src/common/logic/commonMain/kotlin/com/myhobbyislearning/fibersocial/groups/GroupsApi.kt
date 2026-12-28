package com.myhobbyislearning.fibersocial.groups

import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.DebugLog
import com.myhobbyislearning.fibersocial.feed.GroupsPage
import com.myhobbyislearning.fibersocial.feed.UserGroupsResult
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.net.Paginator
import com.myhobbyislearning.fibersocial.net.RavelryEndpoints
import com.myhobbyislearning.fibersocial.net.RavelryJsonTransport
import com.myhobbyislearning.fibersocial.net.RavelryWebTransport
import com.myhobbyislearning.fibersocial.net.WebFormOutcome
import com.myhobbyislearning.fibersocial.net.lenientJson
import com.myhobbyislearning.fibersocial.net.offMain
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable

// Ravelry has no API endpoint for "groups this user is a member of".
// We scrape the memberships page on www.ravelry.com using the session cookie
// captured during WebView OAuth login, then resolve each group's forum_id via the API.
private val GROUP_PERMALINK_REGEX = Regex("""href="https://www\.ravelry\.com/groups/([^"]+)"""")

// Ravelry appends "-2", "-3", etc. to a group's permalink when its base slug is already
// taken by another group (e.g. "example-fiber-circle-2"). That trailing digit isn't
// part of the group's actual name, so including it in a search query pollutes the match
// and can push small/niche groups out of the top page_size=25 results.
private val TRAILING_DISAMBIGUATOR_REGEX = Regex("""-\d+$""")

/**
 * The groups domain: a user's memberships, join/leave, and the group directory search.
 * [com.myhobbyislearning.fibersocial.feed.RavelryApiClient] delegates here.
 *
 * Group events, the group page and topic listing stay in their own domains (events, forum).
 * Takes the shared transports, so auth, refresh and 403 handling stay in one place.
 */
internal class GroupsApi(
    private val json: RavelryJsonTransport,
    private val web: RavelryWebTransport,
) {

    suspend fun getUserGroupsResult(username: Username): UserGroupsResult = coroutineScope {
        val html = web.scrapeHtml(
            RavelryEndpoints.userGroupMemberships(username),
            RavelryEndpoints.PEOPLE_GUARD,
            "Group memberships",
        )

        val permalinks = offMain {
            GROUP_PERMALINK_REGEX.findAll(html)
                .map { it.groupValues[1] }
                .distinct()
                .toList()
        }

        // Count only: the permalinks are the user's group memberships.
        DebugLog.log("getUserGroups scraped ${permalinks.size} groups")

        val resolved = permalinks.map { permalink ->
            async { getGroup(permalink) }
        }.awaitAll().filterNotNull()
        UserGroupsResult(groups = resolved, complete = resolved.size == permalinks.size)
    }

    /**
     * Replays the website's own join request: the group page's "Join" button fires a
     * Prototype.js `Ajax.Request('/groups/{permalink}/join', {method:'put'})`, which tunnels
     * as a POST with a Rails `_method=put` override plus the session-stable
     * `authenticity_token`. Only works for open groups; a moderated group would instead
     * create a pending request.
     */
    suspend fun joinGroup(permalink: String) =
        membershipAction(permalink, action = "join", verb = "Join")

    /** The mirror image of [joinGroup], posted to the group's `/leave` action. */
    suspend fun leaveGroup(permalink: String) =
        membershipAction(permalink, action = "leave", verb = "Leave")

    /**
     * Shared membership web form: PUT (tunneled via `_method=put`) to the group's [action]
     * (`join` or `leave`). [verb] labels logs/errors.
     */
    private suspend fun membershipAction(permalink: String, action: String, verb: String) {
        val outcome = web.postWithAuthenticityToken(
            RavelryEndpoints.groupMembership(permalink, action),
            what = "$verb of group $permalink",
        ) { append("_method", "put") }
        AppLog.d("${verb}Group -> ${outcome.status}")
        if (outcome is WebFormOutcome.Rejected) {
            error("$verb of group $permalink rejected: HTTP ${outcome.status.value}")
        }
    }

    /**
     * Resolves [permalink] to a [Group] by searching, trying progressively narrower
     * queries until a match is found. The full permalink-derived query misses for small
     * or local groups that rank low in Ravelry's search index (see [searchQueriesFor]).
     */
    private suspend fun getGroup(permalink: String): Group? {
        for (query in searchQueriesFor(permalink)) {
            val match = searchGroupByQuery(query, permalink)
            if (match != null) {
                AppLog.d("getGroup -> found")
                return match
            }
        }
        AppLog.d("getGroup -> NOT FOUND")
        return null
    }

    /**
     * Builds an ordered list of search queries to try for [permalink], from most to
     * least specific: the full permalink, then the permalink with any trailing
     * Ravelry disambiguation number (e.g. "-2") stripped, then progressively fewer
     * leading words of that stripped form.
     */
    private fun searchQueriesFor(permalink: String): List<String> {
        val withoutSuffix = permalink.replace(TRAILING_DISAMBIGUATOR_REGEX, "")
        val words = withoutSuffix.split("-").filter { it.isNotEmpty() }
        return buildList {
            add(permalink.replace("-", " "))
            add(words.joinToString(" "))
            if (words.size > 3) add(words.take(3).joinToString(" "))
            if (words.size > 2) add(words.take(2).joinToString(" "))
        }.distinct()
    }

    private suspend fun searchGroupByQuery(query: String, permalink: String): Group? = try {
        searchGroups(query = query, pageSize = 25).groups.find { it.permalink == permalink }
    } catch (e: SessionExpiredException) {
        throw e
    } catch (e: Exception) {
        AppLog.d("getGroup search failed: ${e::class.simpleName}")
        null
    }

    /** `/groups/search.json`, the same endpoint [getGroup] resolves permalinks through. */
    suspend fun searchGroups(query: String, pageSize: Int, sort: String = "", page: Int = 1): GroupsPage {
        // Ravelry treats an empty query as "no filter", but sending the
        // parameter at all with an empty value has no upside — omit it.
        val raw = json.get(RavelryEndpoints.GROUPS_SEARCH) {
            if (query.isNotBlank()) append("query", query)
            if (sort.isNotBlank()) append("sort", sort)
            append("page", page.toString())
            append("page_size", pageSize.toString())
        }
        val response = offMain { lenientJson.decodeFromString<GroupsSearchResponse>(raw) }
        val paginator = response.paginator
        return GroupsPage(
            groups = response.groups,
            page = paginator?.page ?: page,
            hasMore = paginator != null && paginator.page < paginator.pageCount,
        )
    }

    @Serializable private data class GroupsSearchResponse(
        val groups: List<Group> = emptyList(),
        val paginator: Paginator? = null,
    )
}
