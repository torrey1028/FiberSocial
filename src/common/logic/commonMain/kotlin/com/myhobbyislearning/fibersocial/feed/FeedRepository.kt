package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.PerfLog
import com.myhobbyislearning.fibersocial.auth.MessageReadScopeRequiredException
import com.myhobbyislearning.fibersocial.auth.RateLimitedException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.browse.BrowseLayoutException
import com.myhobbyislearning.fibersocial.feed.browse.BrowsePage
import com.myhobbyislearning.fibersocial.feed.browse.BrowseRow
import com.myhobbyislearning.fibersocial.feed.browse.BrowseStatus
import com.myhobbyislearning.fibersocial.feed.browse.GroupFeedView
import com.myhobbyislearning.fibersocial.feed.browse.MyPostsView
import com.myhobbyislearning.fibersocial.feed.html.withParsedSummary
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Topic
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.forum.MyPostsSort
import com.myhobbyislearning.fibersocial.messages.MessageFolder
import com.myhobbyislearning.fibersocial.moderation.containsUsername
import com.myhobbyislearning.fibersocial.net.FAN_OUT_CONCURRENCY
import com.myhobbyislearning.fibersocial.net.offMain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * One page of a single group's feed items, as returned by [FeedRepository.getFeedItemsPage].
 *
 * @property hasMore Whether requesting the next page would return further items.
 * @property fallbackNote Set when the sort or filter that was asked for could not be read from
 *   Ravelry and [items] is the plain list of the group (in the order of the normal list's page 1)
 *   instead: the words to show the user. Later pages of such a feed come from the plain list too.
 * @property view The group feed view that [items] were built with. The default view for the plain
 *   list, also when a fallback gave it, so the next page of the feed comes from the same source.
 * @property myPostsView The same for My Posts: the view that [items] were built with. Set by
 *   [FeedRepository.getMyPostsPage]. A list that fell back to the plain list has the sort of the
 *   view and nothing else, so its next page comes from the plain list too.
 */
data class FeedItemsPage(
    val items: List<FeedItem>,
    val hasMore: Boolean,
    val fallbackNote: String? = null,
    val view: GroupFeedView = GroupFeedView.DEFAULT,
    val myPostsView: MyPostsView = MyPostsView.DEFAULT,
)

/** The note a feed shows when it fell back to the plain list (issue #779). */
const val FEED_FALLBACK_NOTE = "That sort or filter is not available right now. Showing the normal list."

/**
 * A lightweight signal for the drawer's indicators (unread dots): whether there is
 * anything worth looking at, not how much.
 *
 * The three dots deliberately mean different things (issue #350 part 3, issue #372):
 *
 * @property unreadGroupForumIds Forum ids ([Group.forumId]) of groups with **activity
 *   since the user last opened them** — see [resolveGroupDots]. Not a strict unread
 *   count: it is derived from each group's latest post time versus a locally stored
 *   last-viewed timestamp, because Ravelry's read markers only exist for topics the user
 *   has already opened (so a brand-new topic nobody has opened produced no dot at all)
 *   and could only be cleared by reading every unread topic in the group.
 * @property yourPostsHasUnread Whether any topic the user posted in has unread replies.
 *   This one IS read-marker based — the user has by definition opened those topics, so
 *   the marker exists — and is cross-group, so the last-viewed rule doesn't apply.
 * @property messagesHaveUnread Whether the message inbox holds anything unread (issue
 *   #372). The *easy* case, and deliberately modelled on [yourPostsHasUnread] rather than
 *   on the groups rule: Ravelry's message API carries a real per-message read flag
 *   ([com.myhobbyislearning.fibersocial.messages.Message.readMessage]) plus an
 *   `unread_only` filter, so the server already knows the answer and there is no local
 *   last-viewed state to invent. Reading a message is what clears it — see
 *   [FeedRepository.getMessagesUnread] for the narrow re-probe that notices.
 * @property messagesNeedSignIn The unread probe was refused because the token lacks the
 *   `message-read` scope (issue #392). Then [messagesHaveUnread] is `false` because the
 *   answer is unknown, not because the inbox is empty. Only a new sign-in fixes it. This is
 *   not session expiry: the rest of the app keeps working. A screen can use it to show
 *   "Sign in again to use Messages".
 */
data class DrawerUnread(
    val unreadGroupForumIds: Set<ForumId> = emptySet(),
    val yourPostsHasUnread: Boolean = false,
    val messagesHaveUnread: Boolean = false,
    val messagesNeedSignIn: Boolean = false,
)

/**
 * [FeedRepository.getDrawerUnread]'s result: the dots to show plus the last-viewed map to
 * persist (unseen groups get seeded, departed groups pruned — see [resolveGroupDots]).
 */
data class DrawerUnreadResult(
    val unread: DrawerUnread,
    val groupLastViewed: Map<GroupId, Long>,
)

/**
 * The username of the stand-in author a topic gets when Ravelry sends no `created_by_user`.
 * It is data, not a label: a screen that shows an author checks for it and shows
 * the unknown-user label instead of "@unknown".
 */
val UNKNOWN_AUTHOR_USERNAME = Username("unknown")

// One page of most-recently-active posted-in topics is enough for a yes/no unread signal;
// 100 is Ravelry's cap for the filtered_topics endpoint.
private const val UNREAD_SCAN_PAGE_SIZE = 100

// Topics fetched per group when looking for its latest activity. Small on purpose: this
// is one request PER GROUP, and only the newest timestamp is wanted. It is deliberately
// not 1 — see getGroupActivity for why taking the max over a short page matters.
private const val GROUP_ACTIVITY_PAGE_SIZE = 10

// Messages requested by the inbox unread probe. ONE, deliberately — unlike the per-group
// leg above (where slot 1 can hold a stale pinned topic, so a page of 1 would lie), this
// asks a pure existence question of a server-side `unread_only` filter: any row at all
// means "unread mail exists". The inbox can be enormous and getDrawerUnread already costs
// 1 + groups.size requests, so it fetches the smallest page that can answer it.
private const val MESSAGES_UNREAD_PROBE_PAGE_SIZE = 1

// Messages per request when the user has blocked someone (issue #814). The first unread row
// may then be from a blocked sender, so the probe needs the senders of a real page. At most
// MESSAGES_UNREAD_BLOCKED_MAX_PAGES pages are read; an inbox with more unread mail from
// blocked senders than that is rare, and lights the dot rather than hide mail.
private const val MESSAGES_UNREAD_BLOCKED_PAGE_SIZE = 25
private const val MESSAGES_UNREAD_BLOCKED_MAX_PAGES = 4

/**
 * Translates raw Ravelry API data into [FeedItem]s ready for display.
 *
 * Orchestrates the multi-step fetch: groups → topic lists → topic details (in parallel),
 * then maps each [Topic] to a [FeedItem] (one card shape; `sticky` is a flag, not a type).
 *
 * @param apiClient Low-level Ravelry HTTP client.
 * @param messagesEnabled Platform flag for Messages. When false, no inbox request is made and
 *   the Messages dot never lights. Required, so a new caller cannot probe the inbox
 *   by leaving it out.
 */
class FeedRepository(
    private val apiClient: RavelryApiClient,
    // Feature flag (FeatureFlags.messagesEnabled, on in every build). When false, no inbox
    // request is made and the Messages dot never lights.
    private val messagesEnabled: Boolean,
) {

    // A group page fans out one getTopicDetail request per topic (up to ~25) with no cap,
    // so a single refresh on an image-heavy group could fire two dozen simultaneous
    // requests — rate-limit bait, and a burst of concurrent 401s races the token refresh.
    // NotificationSyncRunner caps its own fan-out with the same constant.
    private val topicFetchConcurrency = Semaphore(FAN_OUT_CONCURRENCY)

    /** @see RavelryApiClient.getCurrentUser */
    suspend fun getCurrentUser(): RavelryUser = apiClient.getCurrentUser()

    /** @see RavelryApiClient.getUserGroups */
    suspend fun getUserGroups(username: Username): List<Group> =
        apiClient.getUserGroups(username)

    /** The signed-in account's own groups. Saves the account's list. @see RavelryApiClient.getUserGroupsResult */
    suspend fun getUserGroupsResult(
        username: Username,
        shouldSave: () -> Boolean = { true },
    ): UserGroupsResult = apiClient.getUserGroupsResult(username, ownMemberships = true, shouldSave)

    /** @see RavelryApiClient.getSavedGroups */
    suspend fun getSavedGroups(): List<Group>? = apiClient.getSavedGroups()

    /** @see RavelryApiClient.searchGroups */
    suspend fun searchGroups(
        query: String = "",
        sort: String = "",
        page: Int = 1,
        pageSize: Int = DEFAULT_FEED_PAGE_SIZE,
    ): GroupsPage = apiClient.searchGroups(query, sort, page, pageSize)

    /** @see RavelryApiClient.joinGroup */
    suspend fun joinGroup(permalink: String) = apiClient.joinGroup(permalink)

    /** @see RavelryApiClient.leaveGroup */
    suspend fun leaveGroup(permalink: String) = apiClient.leaveGroup(permalink)

    /**
     * Fetches the drawer's indicators (the unread dots) — see [DrawerUnread] for what the
     * two dots mean.
     *
     * Three kinds of leg, all run concurrently:
     *
     * - one page of the topics the user has *posted in*, for the "Posts" dot;
     * - a one-row `unread_only` inbox probe, for the "Messages" dot (issue #372);
     * - one small page of topics per group in [groups], for the per-group activity dots,
     *   compared against [groupLastViewed] as of [now].
     *
     * That makes this `2 + groups.size` requests, up from the 2 it used to be — the price
     * of dots that are both complete (a brand-new topic nobody has opened still counts)
     * and dismissible. The per-group fan-out shares the same concurrency cap as the feed's
     * detail fetches, and callers fire this on foreground activation and after a feed
     * load, NOT on every drawer open (issue #349's lazy design).
     *
     * @param groups The user's groups, in drawer order.
     * @param groupLastViewed Group id → epoch millis when the group was last opened.
     * @param now Current epoch millis, used to seed groups that have no entry yet.
     * @param blockedUsernames Blocked users, whose unread messages do not light the Messages dot.
     */
    suspend fun getDrawerUnread(
        groups: List<Group>,
        groupLastViewed: Map<GroupId, Long>,
        now: Long,
        blockedUsernames: Set<Username> = emptySet(),
    ): DrawerUnreadResult = coroutineScope {
        val posting = async { getYourPostsUnread(groups.map { it.forumId }.toSet()) }
        val messages = async { probeMessagesUnread(blockedUsernames) }
        val activity = async { getGroupActivity(groups) }
        val dots = resolveGroupDots(
            groups = groups,
            activity = activity.await(),
            lastViewed = groupLastViewed,
            now = now,
        )
        val messagesProbe = messages.await()
        DrawerUnreadResult(
            unread = DrawerUnread(
                unreadGroupForumIds = dots.unreadGroupForumIds,
                yourPostsHasUnread = posting.await(),
                messagesHaveUnread = messagesProbe == MessagesProbe.UNREAD,
                messagesNeedSignIn = messagesProbe == MessagesProbe.NEEDS_SIGN_IN,
            ),
            groupLastViewed = dots.lastViewed,
        )
    }

    /**
     * Whether any topic the user has posted in has replies past their read marker — the
     * "Posts" dot on its own, without the per-group fan-out. Exposed separately so
     * re-checking that dot after a read costs one request instead of a full
     * [getDrawerUnread] pass.
     *
     * Injected pins ([resolveInjectedPins], issue #458) do not count: [getMyPostsPage]
     * hides them, and only reading a topic clears the dot, so a hidden one would keep it
     * lit. Both callers ([getDrawerUnread] and `FeedViewModel.refreshDrawerUnreadAfterReading`)
     * pass the forum ids of the user's loaded groups, and the pin flag is read the way
     * the page and the reply planner read it: from the list entry, else from the detail
     * of an unattributed unread topic. An empty set (groups unknown) skips the filter.
     *
     * @param userForumIds Forum ids of the user's groups.
     */
    suspend fun getYourPostsUnread(userForumIds: Set<ForumId>): Boolean {
        val unread = apiClient.getMyTopics(pageSize = UNREAD_SCAN_PAGE_SIZE).topics.filter { it.hasUnread }
        // One unread topic in a user's own forum settles it, with no detail request.
        if (unread.any { it.forumId in userForumIds || userForumIds.isEmpty() }) return true
        val pins = apiClient.resolveInjectedPins(unread, userForumIds, topicFetchConcurrency)
        return unread.any { it.id !in pins }
    }

    /**
     * Whether the message inbox holds anything unread — the "Messages" dot on its own,
     * without the rest of [getDrawerUnread] (issue #372).
     *
     * A pure existence probe: `unread_only` makes the server do the filtering, so any row
     * at all in the response means unread mail exists and
     * [MESSAGES_UNREAD_PROBE_PAGE_SIZE] rows are enough to find out. Exposed separately so
     * re-checking the dot after the user reads a message costs one request instead of a
     * full `2 + groups.size` pass — the message-side twin of [getYourPostsUnread].
     *
     * With [blockedUsernames] (issue #814) unread mail from a blocked sender does not count,
     * like the Messages list. That costs one request of up to 25 rows instead of one row, and
     * more requests (at most four) only while every unread row so far is from a blocked sender.
     * With nobody blocked it is the one-row request as before.
     *
     * Throws on failure. [getDrawerUnread] softens that itself (see
     * [probeMessagesUnread]); the ViewModel's narrow re-probe catches it there.
     */
    suspend fun getMessagesUnread(blockedUsernames: Set<Username> = emptySet()): Boolean {
        if (!messagesEnabled) return false
        if (blockedUsernames.isEmpty()) {
            return apiClient
                .getMessages(
                    folder = MessageFolder.INBOX,
                    pageSize = MESSAGES_UNREAD_PROBE_PAGE_SIZE,
                    unreadOnly = true,
                )
                .messages
                .isNotEmpty()
        }
        // The Messages list hides every conversation with a blocked user (filterBlockedThreads),
        // so the dot must ignore their unread mail too. The probe now needs the senders: read
        // real pages until one unread message is from someone who is not blocked.
        for (page in 1..MESSAGES_UNREAD_BLOCKED_MAX_PAGES) {
            val result = apiClient.getMessages(
                folder = MessageFolder.INBOX,
                page = page,
                pageSize = MESSAGES_UNREAD_BLOCKED_PAGE_SIZE,
                unreadOnly = true,
            )
            if (result.messages.any { !blockedUsernames.containsUsername(it.sender?.username) }) return true
            if (!result.hasMore) return false
        }
        return true
    }

    /** What the drawer's inbox probe learned. */
    private enum class MessagesProbe { UNREAD, NONE, NEEDS_SIGN_IN }

    /**
     * [getMessagesUnread] with the same soft-failure contract the per-group leg has: a
     * broken messages probe degrades to "no dot" rather than taking the Posts and group
     * dots down with it. The rethrow pair matches [getGroupActivity]'s, and for the same
     * reasons — a swallowed [SessionExpiredException] renders as "no mail" and hides an
     * expired session behind an innocent-looking drawer, and a swallowed
     * [CancellationException] breaks structured concurrency for the enclosing scope.
     *
     * A missing `message-read` scope (issue #392) is reported as [MessagesProbe.NEEDS_SIGN_IN]
     * instead of being skipped silently. It is a [com.myhobbyislearning.fibersocial.auth.ForbiddenException],
     * not session expiry, so it is never rethrown.
     */
    private suspend fun probeMessagesUnread(blockedUsernames: Set<Username>): MessagesProbe =
        try {
            if (getMessagesUnread(blockedUsernames)) MessagesProbe.UNREAD else MessagesProbe.NONE
        } catch (e: SessionExpiredException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: MessageReadScopeRequiredException) {
            AppLog.error("getDrawerUnread: messages need a new sign-in", e)
            MessagesProbe.NEEDS_SIGN_IN
        } catch (e: Exception) {
            AppLog.error("getDrawerUnread: skipping the messages leg", e)
            MessagesProbe.NONE
        }

    /**
     * Latest activity per group: group id → the newest reply timestamp (epoch millis)
     * across a short page of the group's topics. Groups whose fetch failed, or where no
     * topic carried a parseable timestamp, are simply absent — the caller shows no dot for
     * them rather than guessing (a transient failure must not invent activity).
     *
     * **The maximum over a page, deliberately — not the first topic of a `pageSize = 1`
     * fetch.** [RavelryApiClient.getGroupTopics] relies on Ravelry's default ordering and
     * sends no explicit sort, and forums have pinned/sticky topics (issue #332), so the
     * first slot can hold a *pinned* thread whose last reply is months old while a genuinely
     * new reply sits below it. Taking the max over [GROUP_ACTIVITY_PAGE_SIZE] topics is
     * robust to both. Sticky topics counting toward the max is correct, not a leak: a reply
     * to a pinned thread is real new activity.
     *
     * Failures are isolated per group rather than left to `awaitAll`'s fail-fast — one
     * inaccessible group must not blank every other group's dot. Session expiry and
     * cancellation are the two exceptions and DO propagate; see the catch blocks for why
     * softening them would hide an expired session behind an innocent-looking empty drawer.
     */
    private suspend fun getGroupActivity(groups: List<Group>): Map<GroupId, Long> = coroutineScope {
        groups
            .map { group ->
                async {
                    topicFetchConcurrency.withPermit {
                        // A per-group failure is deliberately soft — one unreachable group
                        // shouldn't blank every other group's dot — but session expiry and
                        // cancellation must NOT be softened:
                        //
                        // - SessionExpiredException has to reach the caller so the app can
                        //   prompt a re-login. Swallowed here it renders as "no activity",
                        //   i.e. an expired session looks exactly like a quiet group. The
                        //   sibling getYourPostsUnread() leg usually throws on a concurrent
                        //   expiry, but it isn't guaranteed to be the one that sees it first.
                        //   Same rethrow-before-generic-catch shape as searchGroupByQuery.
                        // - CancellationException would otherwise be caught as an ordinary
                        //   failure, breaking structured concurrency for the enclosing scope.
                        try {
                            apiClient
                                .getGroupTopics(
                                    group.forumId,
                                    page = 1,
                                    pageSize = GROUP_ACTIVITY_PAGE_SIZE,
                                )
                                .topics
                                .mapNotNull {
                                    it.repliedAt?.toEpochMilliseconds()
                                }
                                .maxOrNull()
                                ?.let { group.id to it }
                        } catch (e: SessionExpiredException) {
                            throw e
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            AppLog.error("getGroupActivity: skipping group ${group.id}", e)
                            null
                        }
                    }
                }
            }
            .awaitAll()
            .filterNotNull()
            .toMap()
    }

    /**
     * Fetches one page of [group]'s topics (issue #106 — infinite scroll). The feed only
     * ever pages through whichever single group is currently selected.
     *
     * @param page 1-based page number.
     * @return This page's items (already sorted sticky-first, newest-reply-first) plus
     *   whether a further page remains.
     */
    suspend fun getFeedItemsPage(group: Group, page: Int): FeedItemsPage = coroutineScope {
        PerfLog.timed("feed.page.$page") { fetchTopicsPage(group, page) }
    }

    /**
     * One page of [group]'s feed in [view] (issue #779). The default view is
     * [getFeedItemsPage]. Any other view reads Ravelry's `discuss/browse` page, 50 topics a page,
     * and `page` counts those pages.
     *
     * Page 1 also reads page 1 of the JSON list, for two reasons. The browse page marks no sticky
     * topic, so the sticky topics of the JSON list go first, as pinned cards, and are dropped from
     * the browse rows by topic id. A Show filter does not hide them. And the JSON list is what the
     * feed shows when the browse page cannot be used. Later pages leave out the topic ids in
     * [pinnedIds] (the pinned cards already on screen), because a sticky topic can sit on any
     * browse page.
     *
     * A browse page that fails, has a layout the reader does not know, or has no rows where the
     * JSON list shows topics (view of every topic) gives the JSON list with a
     * [FeedItemsPage.fallbackNote]. Nothing partly read is ever shown. A failure on a later page
     * throws, so the caller keeps the list it has.
     *
     * @throws SessionExpiredException on a login redirect or a 401. It is never turned into a
     *   fallback: the whole app needs to sign in again.
     */
    suspend fun getFeedItemsPage(
        group: Group,
        page: Int,
        view: GroupFeedView,
        pinnedIds: Set<TopicId> = emptySet(),
    ): FeedItemsPage {
        if (!view.usesBrowse) return getFeedItemsPage(group, page)
        return coroutineScope {
            PerfLog.timed("feed.browse.page.$page") {
                if (page == 1) fetchBrowseFirstPage(group, view) else fetchBrowsePage(group, view, page, pinnedIds)
            }.let { if (it.fallbackNote == null) it.copy(view = view) else it }
        }
    }

    private suspend fun fetchBrowsePage(
        group: Group,
        view: GroupFeedView,
        page: Int,
        pinnedIds: Set<TopicId>,
    ): FeedItemsPage {
        val browse = apiClient.getBrowsePage(group.forumId, view.show, view.sort, page)
        // A later page cannot be empty: the pager said it exists. An empty one is a changed page.
        if (browse.rows.isEmpty()) throw BrowseLayoutException("Page $page has no rows")
        return FeedItemsPage(
            items = browse.rows.filter { it.topicId !in pinnedIds }.map { it.toFeedItem(group) },
            hasMore = browse.hasMore,
        )
    }

    private suspend fun CoroutineScope.fetchBrowseFirstPage(group: Group, view: GroupFeedView): FeedItemsPage {
        // The browse read starts with the JSON list request, not after it. It never throws out of
        // the job: the outcome is read below, where a session expiry can cancel the details.
        val browseRead = async {
            try {
                BrowseRead(page = apiClient.getBrowsePage(group.forumId, view.show, view.sort, 1))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                BrowseRead(error = e)
            }
        }
        val list = apiClient.getGroupTopics(group.forumId, page = 1)
        // The details of the JSON list serve both outcomes: they say which topics are pinned, and
        // they are the cards of the fallback list.
        val details = async { fetchDetails(list.topics, group) }
        val read = browseRead.await()
        val error = read.error
        if (error is SessionExpiredException) {
            details.cancel()
            throw error
        }
        val browse = read.page?.takeUnless {
            // Rows are expected where the group has topics and every topic is asked for.
            it.rows.isEmpty() && view.show == BrowseStatus.ANY && list.topics.isNotEmpty()
        }
        if (browse == null) {
            // A 403 (ForbiddenException) lands here too, and is never treated as session expiry.
            AppLog.error(
                "getFeedItemsPage: browse view ${view.show.param}/${view.sort.param} unavailable",
                error ?: BrowseLayoutException("No rows for a group that has topics"),
            )
            // The plain list in the order of the normal list's page 1.
            return FeedItemsPage(
                details.await().sortedWith(feedOrder),
                hasMore = list.hasMore,
                fallbackNote = FEED_FALLBACK_NOTE,
            )
        }
        val cards = details.await()
        val pinned = cards.filter { it.sticky }
            .sortedByDescending { it.lastPostAt?.toEpochMilliseconds() ?: Long.MIN_VALUE }
        val pinnedIds = pinned.map { it.id }.toSet()
        val rows = browse.rows.filter { it.topicId !in pinnedIds }.map { it.toFeedItem(group) }
        return FeedItemsPage(items = pinned + rows, hasMore = browse.hasMore)
    }

    // The outcome of a browse page read: the page, or why there is none.
    private class BrowseRead(val page: BrowsePage? = null, val error: Exception? = null)

    private suspend fun CoroutineScope.fetchDetails(topics: List<Topic>, group: Group): List<FeedItem> =
        topics
            .map { topic ->
                async {
                    topicFetchConcurrency.withPermit {
                        apiClient.getTopicDetail(topic.id).toFeedItem(group.id, group.name)
                    }
                }
            }
            .awaitAll()

    /**
     * Fetches one page of the cross-group "My Posts" feed: topics the user has posted in,
     * across every group ([RavelryApiClient.getMyTopics]), newest-activity-first.
     *
     * Each topic's group attribution comes from matching the LIST entry's [Topic.forumId]
     * against [groups] — the detail response reports `forum_id` as 0 (see [Topic]), so the
     * list entry is the only place the forum is known. A topic whose forum matches none of
     * the user's groups (e.g. posted in a since-left group) keeps an empty group name
     * rather than being dropped — it's still the user's post.
     *
     * Exception (issue #458): a sticky topic in no group forum is dropped. `filtered_topics`
     * (like the website's `/discuss/browse`) also returns topics pinned in the forums of
     * the user's forum set whatever `status=posting` says, and that set includes Ravelry's
     * main site forums, which belong to no group. Neither the list nor the detail says
     * whether the user posted in a topic, so a pin of a since-left group or of a main
     * forum that the user did post in is dropped too. That is the accepted cost; the
     * user's posts in non-sticky topics still show.
     *
     * @param groups The user's groups, for forum-to-group attribution.
     * @param page 1-based page number.
     * @param sort The order to request (issue #779). The page keeps Ravelry's order, so paging
     *   stays exact. Only [MyPostsSort.LAST_ACTIVITY], the order the app always used, is also
     *   sorted by the last post time here, as before.
     */
    suspend fun getMyPostsPage(
        groups: List<Group>,
        page: Int,
        sort: MyPostsSort = MyPostsSort.DEFAULT,
    ): FeedItemsPage = getMyPostsPage(groups, page, MyPostsView(sort = sort))

    /**
     * One page of My Posts in [view] (issue #779). A view with neither a group nor unread only is
     * the JSON list of [getMyPostsPage] in the view's sort. Any other view reads Ravelry's
     * `discuss/browse` page, 50 topics a page, and `page` counts those pages. The page keeps
     * Ravelry's order, with no sticky rule (sticky means nothing in a cross-group list), and each
     * row takes the name of its group from [groups] by the group link of the row. A row of a
     * group that is not in [groups] keeps an empty group name, as in the JSON list.
     *
     * A first page that cannot be read (a failed request or a 403, or a layout the reader does
     * not know) gives the plain My Posts list in the view's sort and a [FeedItemsPage.fallbackNote].
     * A browse page with a topic table and no rows is a real empty result, not a failure. A
     * failure on a later page throws, so the caller keeps the list it has. Nothing partly read is
     * ever shown.
     *
     * @throws SessionExpiredException on a login redirect or a 401, never turned into a fallback.
     */
    suspend fun getMyPostsPage(groups: List<Group>, page: Int, view: MyPostsView): FeedItemsPage {
        if (!view.usesBrowse) return getMyPostsList(groups, page, view.sort).copy(myPostsView = view)
        val browse = try {
            apiClient.getMyPostsBrowsePage(view, page).also {
                // A later page cannot be empty: the pager said it exists. An empty one is a changed page.
                if (page > 1 && it.rows.isEmpty()) throw BrowseLayoutException("Page $page has no rows")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpiredException) {
            throw e
        } catch (e: Exception) {
            if (page > 1) throw e
            // A 403 (ForbiddenException) lands here too, and is never treated as session expiry.
            AppLog.error("getMyPostsPage: browse view ${view.statusParam}/${view.sort.param} unavailable", e)
            val plain = view.plain()
            return getMyPostsList(groups, 1, plain.sort)
                .copy(fallbackNote = FEED_FALLBACK_NOTE, myPostsView = plain)
        }
        val groupsBySlug = groups.associateBy { it.permalink }
        return FeedItemsPage(
            items = browse.rows.map { row ->
                val group = groupsBySlug[row.groupSlug]
                row.toFeedItem(group?.id ?: GroupId(0L), group?.name.orEmpty())
            },
            hasMore = browse.hasMore,
            myPostsView = view,
        )
    }

    private suspend fun getMyPostsList(groups: List<Group>, page: Int, sort: MyPostsSort): FeedItemsPage = coroutineScope {
        val topicsPage = apiClient.getMyTopics(page = page, sort = sort)
        val groupsByForumId = groups.associateBy { it.forumId }
        val items = topicsPage.topics
            .map { topic ->
                // Same per-topic detail fetch as the group feed (summary/starter/read
                // marker), under the same concurrency cap. Unlike the single-group feed,
                // every topic here can belong to a different forum — including one the
                // user has since left, which 403s. Isolated per topic (runCatching, not
                // a bare fetch) so one inaccessible topic doesn't take the whole
                // cross-group page down via awaitAll's fail-fast/cancel-siblings
                // behavior; this is what actually makes the "keep unattributed rather
                // than dropped" design above true in practice, not just for topics whose
                // forum_id merely doesn't match a group.
                async {
                    topicFetchConcurrency.withPermit {
                        val group = groupsByForumId[topic.forumId]
                        runCatching {
                            // The sticky flag may be on the list entry, the detail or
                            // both; either one marks the topic as pinned (issue #458).
                            // A list entry that already says sticky needs no detail request.
                            // With no groups at all every topic is unattributed, so the
                            // pin filter is skipped, as in the dot and the planner.
                            if (group == null && groups.isNotEmpty() && topic.sticky) {
                                AppLog.d("getMyPostsPage: dropping injected pin ${topic.id} (${topic.title})")
                                return@runCatching null
                            }
                            val detail = apiClient.getTopicDetail(topic.id)
                            if (group == null && groups.isNotEmpty() && detail.sticky) {
                                AppLog.d("getMyPostsPage: dropping injected pin ${topic.id} (${detail.title})")
                                null
                            } else {
                                detail.toFeedItem(group?.id ?: GroupId(0L), group?.name.orEmpty())
                            }
                        }.onFailure {
                            // A 429 is not a topic problem: let it end the page, so no topic
                            // is dropped for it.
                            if (it is RateLimitedException) throw it
                            AppLog.error("getMyPostsPage: skipping topic ${topic.id}", it)
                        }.getOrNull()
                    }
                }
            }
            .awaitAll()
            .filterNotNull()
            // No sticky-first here: sticky means "pinned in its own forum", which is
            // meaningless in a cross-group list — pure recency is the order that makes
            // sense for "what did I post in lately". A started sort keeps Ravelry's order.
            .let { list ->
                if (sort == MyPostsSort.LAST_ACTIVITY) {
                    list.sortedByDescending { it.lastPostAt?.toEpochMilliseconds() ?: Long.MIN_VALUE }
                } else {
                    list
                }
            }
        FeedItemsPage(items = items, hasMore = topicsPage.hasMore, myPostsView = MyPostsView(sort = sort))
    }

    /**
     * The card of a browse row. The row has no summary, no avatar and no time stamp, so the card
     * shows the title, the starter, the post count and the unread count, and the two times as the
     * page words them ([FeedItem.startedLabel] and [FeedItem.lastPostLabel]).
     *
     * A row whose unread icon is lit and whose unread column is blank is a topic the user has not
     * opened: every post is unread, as for a topic with read marker 0 on the JSON side.
     */
    private fun BrowseRow.toFeedItem(group: Group): FeedItem = toFeedItem(group.id, group.name)

    private fun BrowseRow.toFeedItem(groupId: GroupId, groupName: String): FeedItem {
        val unread = when {
            unreadCount > 0 -> unreadCount.coerceAtMost(postCount)
            unreadIcon -> postCount
            else -> 0
        }
        return FeedItem(
            id = topicId,
            groupId = groupId,
            groupName = groupName,
            lastPostAt = null,
            author = RavelryUser(username = Username(starter)),
            title = title,
            bodySummary = "",
            postCount = postCount,
            unreadCount = unread,
            // The posts after the read marker are unread, so the first of them is the one after
            // the (posts - unread) read ones.
            firstUnreadPostNumber = if (unread > 0) postCount - unread + 1 else null,
            startedLabel = startedText.toStartedLabel(),
            lastPostLabel = latestPostText.lowercaseWord(),
        )
    }

    private suspend fun CoroutineScope.fetchTopicsPage(group: Group, page: Int): FeedItemsPage {
        val topicsPage = PerfLog.timed("feed.page.$page.list") { apiClient.getGroupTopics(group.forumId, page = page) }
        val items = topicsPage.topics
            .map { topic ->
                // The topic list omits the summary and starter, so fetch the detail per
                // topic for those (issue #185's card renders the summary in full). The
                // read marker (last_read/latest_reply) rides along on the detail too, so
                // no extra request is needed for the unread count.
                async {
                    topicFetchConcurrency.withPermit {
                        apiClient.getTopicDetail(topic.id).toFeedItem(group.id, group.name)
                    }
                }
            }
            .awaitAll()
            .also { PerfLog.event("feed.page.$page.details-done ${it.size}") }
            .sortedWith(feedOrder)
        return FeedItemsPage(items = items, hasMore = topicsPage.hasMore)
    }

    /**
     * Builds the card for this topic and parses its summary on
     * [com.myhobbyislearning.fibersocial.net.ParseDispatcher], so the card carries its
     * document ([FeedItem.parsedSummary]) and the screen does not parse it during
     * composition.
     */
    private suspend fun Topic.toFeedItem(groupId: GroupId, groupName: String): FeedItem {
        // The card attributes to the topic's starter (issue #185), not the latest replier.
        val author = createdByUser ?: RavelryUser(username = UNKNOWN_AUTHOR_USERNAME)
        // Unread from Ravelry's own read marker: posts numbered (lastRead, postsCount]
        // are unread, and the first of them is where opening the topic should land. A
        // topic never read (lastRead 0) counts all posts as unread. postsCount is the
        // latest post number (Ravelry's latest_reply field comes back 0 in practice, so
        // the total-count is the reliable upper bound). Guarded so a marker transiently
        // ahead of the count never yields a negative.
        val firstUnread = if (unreadCount > 0) lastRead + 1 else null
        val item = FeedItem(
            id = id,
            groupId = groupId,
            groupName = groupName,
            lastPostAt = repliedAt,
            author = author,
            title = title,
            // Total posts, including the opening post, so it matches unreadCount which
            // counts from post 1 (issue #185 walkthrough).
            postCount = postsCount,
            bodySummary = summary.orEmpty(),
            bodySummaryHtml = summaryHtml.orEmpty(),
            unreadCount = unreadCount,
            firstUnreadPostNumber = firstUnread,
            sticky = sticky,
            createdAt = createdAt,
        )
        return offMain { item.withParsedSummary() }
    }

}

// The order of the normal list's page: sticky topics first, then the newest last post first.
private val feedOrder: Comparator<FeedItem> =
    compareByDescending<FeedItem> { it.sticky }
        .thenByDescending { it.lastPostAt?.toEpochMilliseconds() ?: Long.MIN_VALUE }

// The browse page words a started time as `Today`, `Yesterday` or a date. A word reads as
// "Started today by"; a date as "Started on July 6, 2026 by".
internal fun String.toStartedLabel(): String = when (lowercase()) {
    "today", "yesterday" -> lowercase()
    "" -> ""
    else -> "on $this"
}

private fun String.lowercaseWord(): String =
    if (lowercase() in setOf("today", "yesterday")) lowercase() else this

/**
 * Resolves which of the user's `filtered_topics` entries are injected pins (issue #458):
 * sticky and in none of [userForumIds]. This is the one rule the My Posts page, the
 * drawer "Posts" dot and the reply planner share, so the three cannot disagree.
 *
 * Nothing shows that a list entry carries `sticky`, so the rule reads two sources:
 * - a list entry that says `sticky` is a pin, with no request;
 * - otherwise an unattributed topic with unread replies ([Topic.hasUnread]) gets its
 *   detail fetched and the flag is read there, the same place [FeedRepository.getMyPostsPage]
 *   reads it. That is usually zero or a few requests. A read topic needs no check:
 *   it can neither light the dot nor notify, and the page resolves it on its own.
 *
 * A detail request that fails leaves the topic unresolved: any failure (a 401 included)
 * counts as not a pin (the behaviour before #458). A 429 is the exception: it is rethrown
 * as [RateLimitedException], because it says nothing about the topic.
 *
 * An empty [userForumIds] means the memberships are unknown, so nothing is a pin: with no
 * group list every topic would look unattributed.
 *
 * @param permits Caps the concurrent detail requests.
 * @return The ids of the topics that are injected pins.
 */
internal suspend fun RavelryApiClient.resolveInjectedPins(
    topics: List<Topic>,
    userForumIds: Set<ForumId>,
    permits: Semaphore,
): Set<TopicId> {
    if (userForumIds.isEmpty()) return emptySet()
    val unattributed = topics.filter { it.forumId !in userForumIds }
    val (flagged, unflagged) = unattributed.partition { it.sticky }
    val pins = flagged.map { it.id }.toMutableSet()
    coroutineScope {
        unflagged.filter { it.hasUnread }.map { topic ->
            async {
                val sticky = permits.withPermit {
                    runCatching { getTopicDetail(topic.id).sticky }
                        .onFailure {
                            // A 429 must not read as "not pinned".
                            if (it is CancellationException || it is RateLimitedException) throw it
                        }
                        .getOrDefault(false)
                }
                topic.id.takeIf { sticky }
            }
        }.awaitAll().filterNotNull().forEach { pins += it }
    }
    return pins
}
