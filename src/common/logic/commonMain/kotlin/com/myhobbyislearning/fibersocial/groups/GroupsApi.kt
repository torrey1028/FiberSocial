package com.myhobbyislearning.fibersocial.groups

import com.myhobbyislearning.fibersocial.auth.RateLimitedException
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlin.time.Clock

// Ravelry has no API endpoint for "groups this user is a member of".
// We scrape the memberships page on www.ravelry.com using the session cookie
// captured during WebView OAuth login, then resolve each group's forum_id via the API.
private val GROUP_PERMALINK_REGEX = Regex("""href="https://www\.ravelry\.com/groups/([^"]+)"""")

// Ravelry appends "-2", "-3", etc. to a group's permalink when its base slug is already
// taken by another group (e.g. "example-fiber-circle-2"). That trailing digit isn't
// part of the group's actual name, so including it in a search query pollutes the match
// and can push small/niche groups out of the top page_size=25 results.
private val TRAILING_DISAMBIGUATOR_REGEX = Regex("""-\d+$""")

/** At most this many group searches run at the same time (D15 of the performance note). */
internal const val GROUP_SEARCH_CONCURRENCY = 4

/** An entry of the saved group map is refreshed only when its last check is older than this. */
internal const val GROUP_ENTRY_STALE_AFTER_MS = 60L * 60 * 1000

/**
 * The groups domain: a user's memberships, join/leave, and the group directory search.
 * [com.myhobbyislearning.fibersocial.feed.RavelryApiClient] delegates here.
 *
 * Group events, the group page and topic listing stay in their own domains (events, forum).
 * Takes the shared transports, so auth, refresh and 403 handling stay in one place.
 *
 * With a [groupMap] a permalink is searched for only when the map does not know it, and the
 * result is saved. With [memberships] too, a read of the account's own memberships saves its
 * permalink list, and [savedGroups] answers from the two stores without any request. Without
 * them every permalink is searched for on every call, as before. At most
 * [GROUP_SEARCH_CONCURRENCY] searches run at once. That limit is per instance: the app and the
 * background sync each have their own [GroupsApi], so up to twice that many searches can run
 * together, and the one search of a join ([rememberJoined]) takes no permit.
 *
 * A search that fails because Ravelry answered 429 ([RateLimitedException]) is not a miss: it
 * is thrown, which ends the pass (the other searches are cancelled), and no group is
 * reported as not found.
 *
 * The one-empty-page rule of [saveOwnList] is also per instance. The background sync builds a
 * new client on every run, so the sync never believes an empty page: it then prunes nothing.
 * That only delays a leave-all, it never loses a group.
 */
internal class GroupsApi(
    private val json: RavelryJsonTransport,
    private val web: RavelryWebTransport,
    private val groupMap: GroupMapStore? = null,
    private val memberships: GroupMembershipsStore? = null,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val searchPermits = Semaphore(GROUP_SEARCH_CONCURRENCY)

    // Serializes the read-change-write of the saved map: two resolutions at once (a start and
    // a join, or the app and a sync) must not lose each other's entries.
    private val mapLock = Mutex()

    // Serializes every write of the account's saved list (a page read, a join, a leave), and
    // the check that the list may still be written. Never held across a search.
    private val listLock = Mutex()

    // The account whose own-memberships page listed no group while the saved list was not
    // empty, or null. One such page is not conclusive (see [saveOwnList]); the next one for the
    // same account is. Another account's empty page does not count. Per instance (see the class
    // KDoc). Written under [listLock].
    private var emptyPageFor: String? = null

    // Counts the in-app list changes (a join or a leave), and keeps them, so a page that was
    // read before such a change can be saved with the change applied again. Written under
    // [listLock]. Small: one entry per join or leave in the life of this instance.
    private var listVersion = 0
    private val listChanges = mutableListOf<ListChange>()

    private class ListChange(val version: Int, val permalink: String, val joined: Boolean)

    /**
     * The groups of the account's saved list, from the saved map, with no request. `null` when
     * nothing usable is saved: no list, an empty list, or a listed permalink the map does not
     * know (a lost map entry). The caller then resolves the groups the normal way, as on a
     * first start, so a start never shows, or saves an order for, a partly known list.
     */
    suspend fun savedGroups(): List<Group>? {
        val permalinks = memberships?.load()?.takeIf { it.isNotEmpty() } ?: return null
        val map = groupMap?.load() ?: return null
        return permalinks.map { map[it]?.group ?: return null }
    }

    /**
     * Reads the memberships page of [username] and resolves each listed permalink. With a
     * [groupMap] only permalinks the map does not know are searched for.
     *
     * [ownMemberships] is true only for the signed-in account's own memberships. It saves the
     * permalinks the page lists as the account's list (a group leaves the list only because
     * the page no longer lists it, so a failed search never removes a group), and refreshes
     * the oldest map entry (see [refreshOldestEntry]). A read for another user must not touch
     * the account's list.
     *
     * [UserGroupsResult.complete] is false when a listed permalink did not resolve, and also
     * when an own page that lists no group is not yet conclusive (see [saveOwnList]). A caller
     * must remove nothing on an incomplete result. [shouldSave] is asked right before the list
     * is written; when it answers false (the account was reset meanwhile) nothing is written.
     */
    suspend fun getUserGroupsResult(
        username: Username,
        ownMemberships: Boolean = false,
        shouldSave: () -> Boolean = { true },
    ): UserGroupsResult = coroutineScope {
        val versionBeforeRead = listLock.withLock { listVersion }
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

        val conclusive = !ownMemberships || saveOwnList(username, permalinks, versionBeforeRead, shouldSave)

        val known = groupMap?.load().orEmpty()
        val missing = permalinks.filter { it !in known }
        val searched = missing.map { permalink ->
            async { searchPermits.withPermit { getGroup(permalink) } }
        }.awaitAll()
        val found = missing.zip(searched).mapNotNull { (permalink, group) -> group?.let { permalink to it } }
        if (found.isNotEmpty()) saveToMapQuietly(found)

        val byPermalink = known.mapValues { it.value.group } + found
        val resolved = permalinks.mapNotNull { byPermalink[it] }
        if (ownMemberships) {
            try {
                refreshOldestEntry(permalinks.filter { it in known })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.error("refreshing a saved group failed", e)
            }
        }
        UserGroupsResult(groups = resolved, complete = conclusive && resolved.size == permalinks.size)
    }

    /**
     * Saves the permalinks the own memberships page lists as the account's list. Returns false
     * when the page is not conclusive and nothing was saved: it lists no group while the saved
     * list has some, which a changed page layout or an error page gives as well as leaving
     * every group does. The first such page of an account is kept out (so an unreadable page
     * cannot erase the list and the drawer); the next one of the same account that also lists
     * nothing is taken as true.
     *
     * A join or leave in the app that finished after the page was read ([versionBeforeRead]
     * is older than [listVersion]) is applied to the page's list again, in its order, so an
     * older page never writes the old list back over it.
     */
    private suspend fun saveOwnList(
        username: Username,
        permalinks: List<String>,
        versionBeforeRead: Int,
        shouldSave: () -> Boolean,
    ): Boolean {
        val store = memberships ?: return true
        return listLock.withLock {
            val inconclusive = permalinks.isEmpty() && !store.load().isNullOrEmpty() &&
                emptyPageFor != username.value
            emptyPageFor = if (inconclusive) username.value else null
            if (inconclusive) {
                AppLog.d("memberships page listed no group; saved list kept")
            } else if (shouldSave()) {
                store.save(withChangesSince(versionBeforeRead, permalinks))
            }
            !inconclusive
        }
    }

    /** [pageList] with every in-app join or leave newer than [version] applied again. */
    private fun withChangesSince(version: Int, pageList: List<String>): List<String> =
        listChanges.filter { it.version > version }
            .fold(pageList) { list, change ->
                if (change.joined) (list + change.permalink).distinct() else list - change.permalink
            }

    /** [saveToMap], but a storage error is logged and dropped: the groups are in hand already. */
    private suspend fun saveToMapQuietly(found: List<Pair<String, Group>>) {
        try {
            saveToMap(found)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("saving the group map failed", e)
        }
    }

    /** Adds [found] (permalink to group) to the saved map, stamped with the current time. */
    private suspend fun saveToMap(found: List<Pair<String, Group>>) {
        val store = groupMap ?: return
        mapLock.withLock {
            val stamp = now()
            store.save(store.load() + found.map { (permalink, group) -> permalink to SavedGroup(group, stamp) })
        }
    }

    /**
     * Searches again for the one entry of [permalinks] that was checked longest ago, so a
     * renamed group or a changed badge catches up, one entry per call. Skipped when that entry
     * was checked less than [GROUP_ENTRY_STALE_AFTER_MS] ago. A search that finds nothing or
     * fails keeps the old entry, but stamps it as checked now, so one entry that never answers
     * does not block the others from being refreshed. Never removes an entry.
     */
    private suspend fun refreshOldestEntry(permalinks: List<String>) {
        val store = groupMap ?: return
        val map = store.load()
        val oldest = permalinks.mapNotNull { permalink -> map[permalink]?.let { permalink to it } }
            .minByOrNull { it.second.checkedAtMs } ?: return
        if (now() - oldest.second.checkedAtMs < GROUP_ENTRY_STALE_AFTER_MS) return
        val (permalink, entry) = oldest
        val fresh = searchPermits.withPermit { getGroup(permalink) }
        mapLock.withLock {
            val stamp = now()
            store.save(store.load() + (permalink to SavedGroup(fresh ?: entry.group, stamp)))
        }
        AppLog.d("refreshed one saved group: ${if (fresh != null) "found" else "kept"}")
    }

    /**
     * Replays the website's own join request: the group page's "Join" button fires a
     * Prototype.js `Ajax.Request('/groups/{permalink}/join', {method:'put'})`, which tunnels
     * as a POST with a Rails `_method=put` override plus the session-stable
     * `authenticity_token`. Only works for open groups; a moderated group would instead
     * create a pending request.
     */
    suspend fun joinGroup(permalink: String) {
        membershipAction(permalink, action = "join", verb = "Join")
        rememberJoined(permalink)
    }

    /** The mirror image of [joinGroup], posted to the group's `/leave` action. */
    suspend fun leaveGroup(permalink: String) {
        membershipAction(permalink, action = "leave", verb = "Leave")
        rememberLeft(permalink)
    }

    /**
     * Puts a group the user just joined into the account's saved list, and its group into the
     * saved map (one search when the map does not know it). Does nothing when the account has no
     * saved list yet: the next full read makes one. The join already worked, so a failure here
     * is logged and dropped; the next read of the memberships page puts the group in.
     */
    private suspend fun rememberJoined(permalink: String) {
        if (memberships?.load() == null) return
        try {
            if (groupMap != null && permalink !in groupMap.load()) {
                getGroup(permalink)?.let { saveToMap(listOf(permalink to it)) }
            }
            // The list is read again here: a page read may have saved a newer one meanwhile.
            listLock.withLock {
                val list = memberships.load() ?: return
                listChanges += ListChange(++listVersion, permalink, joined = true)
                memberships.save((list + permalink).distinct())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("saving a joined group failed", e)
        }
    }

    /** Takes a group the user just left out of the account's saved list. The map keeps its entry. */
    private suspend fun rememberLeft(permalink: String) {
        if (memberships == null) return
        listLock.withLock {
            val list = memberships.load() ?: return
            listChanges += ListChange(++listVersion, permalink, joined = false)
            memberships.save(list - permalink)
        }
    }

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
    } catch (e: RateLimitedException) {
        // Not "not found": the caller stops its pass, and the group keeps its place.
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
