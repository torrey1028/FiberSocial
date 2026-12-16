package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.MessageReadScopeRequiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.events.GroupEvent
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.UserGroupsResult
import com.myhobbyislearning.fibersocial.feed.models.Topic
import com.myhobbyislearning.fibersocial.messages.Message
import com.myhobbyislearning.fibersocial.messages.MessageFolder
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

/**
 * One event-notification sync cycle: scrape → plan → persist.
 *
 * Pure orchestration over [RavelryApiClient] and [EventNotificationPlanner]; applying
 * the returned [SyncPlan] (posting notifications, alarm scheduling) is the platform
 * worker's job. The state store is updated before returning, so a crash while applying
 * platform effects can drop a notification but never duplicate one.
 */
class EventSyncRunner(
    private val apiClient: RavelryApiClient,
    private val stateStore: NotificationStateStore,
    private val settingsStore: NotificationSettingsStore,
    private val mutedTopicsStore: MutedTopicsStore = MutedTopicsStore.EMPTY,
    private val subscribedGroupsStore: SubscribedGroupsStore = SubscribedGroupsStore.EMPTY,
    // Local blocked-users list (issue #410); null for callers that don't wire it.
    private val blockedUsersStore: BlockedUsersStore? = null,
    // Platform feature flag: false (release builds) means the messages leg never runs, so no
    // `/messages/list.json` call is made even though the setting defaults to on.
    private val messagesEnabled: Boolean = true,
) {

    // Background sync fans out one request per group plus one per saved event; a user
    // in many groups would otherwise fire dozens of simultaneous scrapes (rate-limit
    // bait, and N concurrent 401s can race the token refresh).
    private val scrapeConcurrency = Semaphore(4)

    /**
     * Runs one sync cycle.
     *
     * Each notification kind the user turned off (issues #335, #375, #510) is gated here
     * rather than suppressed downstream: a disabled kind skips its scrape entirely (no
     * `getMyTopics` for replies, no group-event scrape for new events, no saved-event
     * fetch for reminders, no inbox list for messages, no per-group topic pages for group
     * activity) and contributes nothing to the plan. Its detection state is cleared so
     * a later re-enable *seeds silently* through the planners' empty-map rule instead of
     * announcing everything that piled up while it was off — carrying the stale pre-off
     * counts forward would do the opposite and unleash exactly that backlog storm. (A
     * disabled reminder kind cancels its pending alarms via the planner's normal
     * "no longer desired" diff, since it now desires none.)
     *
     * @param now Current instant.
     * @param timeZone Zone for interpreting venue-local event times (pass the device zone).
     */
    suspend fun sync(now: Instant, timeZone: TimeZone): SyncPlan = coroutineScope {
        val settings = settingsStore.load()
        val messagesWanted = messagesEnabled && settings.newMessagesEnabled
        // Reminders need each RSVP'd event's page for its start time; skip the whole
        // fetch when reminders are off (empty saved -> planner desires no reminders ->
        // any pending ones are cancelled).
        val savedDeferred = async {
            if (settings.eventRemindersEnabled) savedEventsWithTimes() else emptyList()
        }
        // The My Posts leg: one page of the topics the user has posted in, for reply
        // notifications (page 1 is sorted newest-activity-first, so anything with new
        // replies since the last sync is on it). Skipped when replies are off.
        val myTopicsDeferred = async {
            if (settings.topicRepliesEnabled) {
                scrapeConcurrency.withPermit { apiClient.getMyTopics().topics }
            } else {
                emptyList()
            }
        }

        // The messages leg: one page of the unread inbox. Skipped entirely when new-message
        // notifications are off — no `/messages/list.json` call at all, same as the other
        // gated kinds.
        val inboxDeferred = async {
            if (messagesWanted) {
                fetchInboxOrEmpty()
            } else {
                emptyList()
            }
        }

        // The group-posts leg (issue #510): one page of topics per SUBSCRIBED group, for
        // "new posts in a group you follow". Read before anything is fetched because it is
        // what decides whether the leg has any work at all — subscription is opt-in and
        // starts empty, and an empty set must not make the sync fetch a groups list it has
        // no use for. The store read itself is local.
        // The sync owns its own store instance, so its StateFlow starts empty and this
        // load() IS the read (the UI's shared instance is a different object). Loaded even
        // when the kind is off: the mute prune below needs to know whether ANY
        // subscription exists, so a toggle-off cycle can't prune a muted group topic.
        subscribedGroupsStore.load()
        val storedSubscriptions = subscribedGroupsStore.subscribedGroupIds.value
        val subscribedGroupIds = if (settings.groupPostsEnabled) storedSubscriptions else emptySet()
        val groupPostsWanted = subscribedGroupIds.isNotEmpty()

        // The signed-in user is needed by two independent things: group membership (for
        // the event scrape, reply attribution and the group-posts leg) and message
        // direction detection. Fetched once when any of them is on, rather than per leg.
        val currentUser = if (
            settings.newGroupEventsEnabled || settings.topicRepliesEnabled ||
            messagesWanted || groupPostsWanted
        ) {
            apiClient.getCurrentUser()
        } else {
            null
        }
        // Groups feed the new-event scrape, reply attribution and the group-posts leg;
        // fetch them only when at least one of those kinds is on.
        val groupsWanted = settings.newGroupEventsEnabled ||
            settings.topicRepliesEnabled ||
            groupPostsWanted
        val userGroups = if (currentUser != null && groupsWanted) {
            apiClient.getUserGroupsResult(currentUser.username)
        } else {
            UserGroupsResult(emptyList(), complete = true)
        }
        val groups = userGroups.groups
        val upcoming: List<GroupEvent> = if (settings.newGroupEventsEnabled) {
            groups
                .map { group ->
                    async {
                        scrapeConcurrency.withPermit {
                            apiClient.getGroupEvents(group.permalink).map { GroupEvent(group, it) }
                        }
                    }
                }
                .awaitAll()
                .flatten()
                .distinctBy { it.event.permalink }
        } else {
            emptyList()
        }

        val groupSnapshots: List<GroupTopicsSnapshot> = groups
            .filter { it.id in subscribedGroupIds }
            .map { group ->
                async {
                    scrapeConcurrency.withPermit {
                        // Per-group failure is isolated rather than left to awaitAll's
                        // fail-fast, mirroring FeedRepository.getGroupActivity: one
                        // inaccessible group must not sink the whole sync (which would take
                        // the reminder and reply legs down with it). A skipped group simply
                        // contributes no snapshot, so its mark is left untouched and the
                        // next sync compares against the same baseline. Session expiry and
                        // cancellation are the two exceptions and DO propagate — see that
                        // function for why softening either hides a real problem.
                        try {
                            GroupTopicsSnapshot(
                                group = group,
                                topics = apiClient.getGroupTopics(
                                    group.forumId,
                                    page = 1,
                                    pageSize = GROUP_POSTS_TOPIC_PAGE_SIZE,
                                ).topics,
                            )
                        } catch (e: SessionExpiredException) {
                            throw e
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val kind = if (e is ForbiddenException) " (403, forum not accessible)" else ""
                            AppLog.error("EventSyncRunner: skipping group ${group.id}$kind", e)
                            null
                        }
                    }
                }
            }
            .awaitAll()
            .filterNotNull()

        val state = stateStore.load()
        val eventPlan = EventNotificationPlanner.plan(
            state = state,
            upcoming = upcoming,
            saved = savedDeferred.await(),
            now = now,
            timeZone = timeZone,
        )
        // Mutes gate two legs now (replies, and group posts — a topic muted from its
        // thread must not shout through the other leg instead), so they are loaded once
        // here rather than inside either branch.
        val mutedTopics = if (settings.topicRepliesEnabled || settings.groupPostsEnabled) {
            mutedTopicsStore.load()
        } else {
            emptySet()
        }
        val myPostsPlan = if (settings.topicRepliesEnabled) {
            val plan = MyPostsNotificationPlanner.plan(
                knownTopics = state?.knownTopics,
                myTopics = myTopicsDeferred.await(),
                groupNamesByForumId = groups.associateBy({ it.forumId }, { it.name }),
                nowMs = now.toEpochMilliseconds(),
                mutedTopics = mutedTopics,
            )
            // Prune mutes for topics that have aged out of knownTopics (issue #338): a
            // muted id absent from the refreshed set was unseen through the whole
            // retention window (or was never a tracked topic), so the mute can't grow the
            // set forever. Goes through mutate() (not load-then-save against the
            // [mutedTopics] snapshot above) so a concurrent UI mute/unmute landing between
            // that snapshot and this write is intersected against the fresh value, not
            // clobbered by it.
            //
            // Skipped while any group is subscribed: a topic muted from a group's forum
            // is invisible to knownTopics unless the user posted in it, and the only other
            // evidence of it still being around is one 10-topic page per group — a busy
            // group pushes a quiet muted topic off that page, so intersecting against it
            // would drop the mute and the topic would notify again. Mutes are a handful of
            // ids the user set explicitly, so leaving them is cheaper than guessing.
            // (The prune is therefore conditional, and the flip side: once every group is
            // unsubscribed, group-forum-only mutes — never in knownTopics — are dropped here.)
            if (storedSubscriptions.isEmpty()) {
                mutedTopicsStore.mutate { it.intersect(plan.newKnownTopics.keys) }
            }
            plan
        } else {
            // Cleared, not frozen: re-enabling then re-seeds silently (see sync()'s doc).
            // Mutes are left untouched here so a replies-off/on cycle doesn't drop them.
            MyPostsPlan(notifications = emptyList(), newKnownTopics = emptyMap())
        }
        val messagesPlan = if (messagesWanted) {
            MessageNotificationPlanner.plan(
                knownMessages = state?.knownMessages,
                inboxMessages = inboxDeferred.await(),
                currentUsername = currentUser?.username.orEmpty(),
                nowMs = now.toEpochMilliseconds(),
                // Per-thread mutes are issue #377, which owns the store. The planner
                // already honours them, so wiring that store is a one-line change here.
                mutedThreads = emptySet(),
            )
        } else {
            // Null, not a frozen mark: re-enabling re-seeds silently rather than
            // announcing every message that arrived while the kind was off.
            MessagesPlan(notifications = emptyList(), newKnownMessages = null)
        }
        val groupPostsPlan = if (settings.groupPostsEnabled) {
            // Subscriptions to groups the user has left are dropped here, the same way
            // stale mutes are above: the drawer no longer offers a control to unsubscribe
            // with, so nothing else ever would. Only against a COMPLETE membership list:
            // a group whose lookup failed (429/500) is absent from [groups] just as a left
            // group is, and pruning on that would silently delete a live subscription.
            // An incomplete cycle simply prunes nothing; the next healthy one does. The
            // `groups.isNotEmpty()` guard likewise means leaving every group never prunes
            // the last subscriptions — they are harmless (no snapshot, no notification).
            if (userGroups.complete && groups.isNotEmpty()) {
                subscribedGroupsStore.retainAll(groups.map { it.id }.toSet())
            }
            // Read here (not at the top) so the store is touched only when this leg runs.
            // The account is selected here, not only loaded: this store instance is not the
            // UI's, and the id of the signed-in user is already known. Without a fetched
            // user, load() shows the account that was selected last.
            if (currentUser != null) {
                blockedUsersStore?.selectAccount(currentUser.accountKey)
            } else {
                blockedUsersStore?.load()
            }
            val blockedUsernames = blockedUsersStore?.blockedUsernames?.value.orEmpty()
            val alreadyNotified = myPostsPlan.notifications.mapTo(mutableSetOf()) { it.topicId }
            // The topic LIST omits `created_by_user`, so the blocked-user filter needs the
            // starter from each topic's detail. Only when the user blocked someone (zero
            // extra requests otherwise), and only for the few topics still standing after
            // the mark/read/mute gates.
            val (resolvedSnapshots, unresolved) = if (blockedUsernames.isEmpty()) {
                groupSnapshots to emptySet()
            } else {
                resolveStarters(
                    candidates = GroupPostsNotificationPlanner.candidateTopics(
                        knownGroups = state?.knownGroups,
                        snapshots = groupSnapshots,
                        mutedTopics = mutedTopics,
                        alreadyNotifiedTopics = alreadyNotified,
                    ),
                    snapshots = groupSnapshots,
                )
            }
            GroupPostsNotificationPlanner.plan(
                knownGroups = state?.knownGroups,
                snapshots = resolvedSnapshots,
                nowMs = now.toEpochMilliseconds(),
                mutedTopics = mutedTopics,
                subscribedGroupIds = subscribedGroupIds,
                blockedUsernames = blockedUsernames,
                alreadyNotifiedTopics = alreadyNotified,
                unresolvedStarterTopics = unresolved,
            )
        } else {
            // Cleared, not frozen — same re-enable-seeds-silently rule as the other kinds.
            GroupPostsPlan(notifications = emptyList(), newKnownGroups = emptyMap())
        }
        val plan = eventPlan.copy(
            newReplyNotifications = myPostsPlan.notifications,
            newMessageNotifications = messagesPlan.notifications,
            newGroupPostsNotifications = groupPostsPlan.notifications,
            newState = eventPlan.newState.copy(
                // Same clear-so-re-enable-seeds-silently rule for the new-event kind.
                knownEvents = if (settings.newGroupEventsEnabled) eventPlan.newState.knownEvents else emptyMap(),
                knownTopics = myPostsPlan.newKnownTopics,
                knownMessages = messagesPlan.newKnownMessages,
                knownGroups = groupPostsPlan.newKnownGroups,
            ),
        )
        stateStore.save(plan.newState)
        AppLog.d(
            "EventSyncRunner -> ${plan.newEventNotifications.size} new events, " +
                "${plan.remindersToSchedule.size} reminders to schedule, " +
                "${plan.remindersToCancel.size} to cancel, " +
                "${plan.newReplyNotifications.size} topics with new replies, " +
                "${plan.newMessageNotifications.size} new messages, " +
                "${plan.newGroupPostsNotifications.size} groups with new posts",
        )
        plan
    }

    /**
     * Fills in `createdByUser` on the [candidates] (via `getTopicDetail`, under
     * [scrapeConcurrency]) and returns the snapshots with those topics replaced, plus the
     * ids whose lookup failed. A failed lookup is isolated per topic — the planner then
     * withholds that title rather than risk showing a blocked user's. Session expiry and
     * cancellation propagate, like every other leg.
     */
    private suspend fun resolveStarters(
        candidates: List<Topic>,
        snapshots: List<GroupTopicsSnapshot>,
    ): Pair<List<GroupTopicsSnapshot>, Set<Long>> = coroutineScope {
        val details = candidates.distinctBy { it.id }.map { topic ->
            async {
                scrapeConcurrency.withPermit {
                    try {
                        topic.id to apiClient.getTopicDetail(topic.id)
                    } catch (e: SessionExpiredException) {
                        throw e
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLog.error("EventSyncRunner: no starter for topic ${topic.id}", e)
                        topic.id to null
                    }
                }
            }
        }.awaitAll().toMap()
        val resolved = snapshots.map { snap ->
            snap.copy(
                topics = snap.topics.map { t ->
                    details[t.id]?.let { t.copy(createdByUser = it.createdByUser) } ?: t
                },
            )
        }
        resolved to details.filterValues { it == null }.keys
    }

    /**
     * One page of the unread inbox, or empty when it can't be read. A message-read 403
     * ([MessageReadScopeRequiredException], or any [ForbiddenException]) or another
     * non-fatal failure must not fail the other legs, so it is logged and treated as
     * "no messages". Session expiry and cancellation still propagate.
     */
    private suspend fun fetchInboxOrEmpty(): List<Message> = try {
        scrapeConcurrency.withPermit {
            apiClient.getMessages(folder = MessageFolder.INBOX, unreadOnly = true).messages
        }
    } catch (e: SessionExpiredException) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val kind = when (e) {
            is MessageReadScopeRequiredException -> " (message-read scope missing)"
            is ForbiddenException -> " (403)"
            else -> ""
        }
        AppLog.error("EventSyncRunner: skipping messages leg$kind", e)
        emptyList()
    }

    /**
     * The user's RSVP'd events with exact start times. The saved-events listing only
     * carries dates, so each saved event's page is fetched for its time (in parallel;
     * typically 1–5 events).
     */
    private suspend fun savedEventsWithTimes(): List<SavedEventWithTime> = coroutineScope {
        // Recurring events repeat their permalink once per occurrence in the saved
        // list, and the event page carries a single start time — fetch each page once.
        apiClient.getSavedEvents().distinctBy { it.permalink }.map { saved ->
            async {
                scrapeConcurrency.withPermit {
                    val detail = apiClient.getEvent(saved.permalink)
                    SavedEventWithTime(
                        permalink = saved.permalink,
                        title = saved.title,
                        startsAt = detail?.startsAt,
                    )
                }
            }
        }.awaitAll()
    }
}
