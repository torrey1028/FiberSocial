package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.auth.AccountPin
import com.myhobbyislearning.fibersocial.auth.AccountSelection
import com.myhobbyislearning.fibersocial.auth.AccountSettings
import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.MessageReadScopeRequiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.chat.ChatBoxActivity
import com.myhobbyislearning.fibersocial.chat.JoinedInProcess
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.events.GroupEvent
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.UserGroupsResult
import com.myhobbyislearning.fibersocial.feed.resolveInjectedPins
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Topic
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.messages.Message
import com.myhobbyislearning.fibersocial.messages.MessageFolder
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.net.FAN_OUT_CONCURRENCY
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import com.myhobbyislearning.fibersocial.feed.models.TopicId

/**
 * One event-notification sync cycle: scrape → plan → persist.
 *
 * Pure orchestration over [RavelryApiClient] and [EventNotificationPlanner]; applying
 * the returned [NotificationSyncPlan] (posting notifications, alarm scheduling) is the platform
 * worker's job. The state store is updated before returning, so a crash while applying
 * platform effects can drop a notification but never duplicate one.
 */
class NotificationSyncRunner(
    private val apiClient: RavelryApiClient,
    private val stateStore: NotificationStateStore,
    private val settingsStore: NotificationSettingsStore,
    private val mutedTopicsStore: MutedTopicsStore = MutedTopicsStore.EMPTY,
    private val subscribedGroupsStore: SubscribedGroupsStore = SubscribedGroupsStore.EMPTY,
    // Local blocked-users list (issue #410); null for callers that don't wire it.
    private val blockedUsersStore: BlockedUsersStore? = null,
    // The settings of the active account. When set, no cycle reads or writes a setting before
    // an account is active (see [resolveAccount]); null for callers that do not wire it.
    private val accountSettings: AccountSettings? = null,
    // The account of this cycle, set by [resolveAccount]; the cycle's account stores read it.
    private val accountPin: AccountPin? = null,
    // Platform feature flag (on in every build). When false, the messages leg never runs, so
    // no `/messages/list.json` call is made even though the setting defaults to on.
    private val messagesEnabled: Boolean,
    // The joined chat room of the account (chat-7g). With [chatActivityEnabled] the cycle reads the
    // group page of that room and notifies "New activity in #<group>". iOS runs it in the
    // background refresh only; Android has the foreground service instead. Null: no such leg.
    private val joinedChatsStore: JoinedChatsStore? = null,
    private val chatActivityEnabled: Boolean = false,
    // True when the room was joined in this process. After a kill the stored room is left over (the
    // cold-start clear needs a screen, which a background launch has not), so it notifies nothing.
    private val joinedInProcess: (chatId: Long) -> Boolean = JoinedInProcess.shared::isJoinedHere,
) {

    // Background sync fans out one request per group plus one per saved event; a user
    // in many groups would otherwise fire dozens of simultaneous scrapes (rate-limit
    // bait, and N concurrent 401s can race the token refresh).
    private val scrapeConcurrency = Semaphore(FAN_OUT_CONCURRENCY)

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
     * @param savedEventsOnly Runs the saved-events leg alone, for a change of the user's own
     *   RSVPs (see [syncSavedEvents]). The default runs every leg.
     */
    suspend fun sync(
        now: Instant,
        timeZone: TimeZone,
        savedEventsOnly: Boolean = false,
    ): NotificationSyncPlan = coroutineScope {
        // The user of the token, fetched once for the whole cycle (null when no account is wired).
        val cycleGeneration = AccountSelection.generation
        val resolvedUser = if (accountSettings != null) {
            resolveAccount(cycleGeneration) ?: return@coroutineScope NO_ACCOUNT_PLAN
        } else {
            null
        }
        val settings = settingsStore.load()
        if (savedEventsOnly) {
            return@coroutineScope syncSavedEvents(now, timeZone, settings, cycleGeneration)
        }
        val messagesWanted = messagesEnabled && settings.newMessagesEnabled
        // The joined room, when the chat leg runs: switched on, "Chat messages" on, a room stored
        // and not expired. The account is selected above, so the store is the account's.
        val chatRoom: JoinedChat? = if (chatActivityEnabled && settings.chatMessagesEnabled) {
            joinedChatsStore?.load()?.takeIf { !it.isExpired(now) && joinedInProcess(it.chatId) }
        } else {
            null
        }
        // Reminders need each RSVP'd event's page for its start time; skip the whole
        // fetch when reminders are off (empty saved -> planner desires no reminders ->
        // any pending ones are cancelled).
        val savedDeferred = async {
            if (settings.eventRemindersEnabled) {
                savedEventsWithTimes()
            } else {
                SavedLeg(events = emptyList(), failedPermalinks = emptySet(), listFailed = false)
            }
        }
        // The My Posts leg: one page of the topics the user has posted in, for reply
        // notifications (page 1 is sorted newest-activity-first, so anything with new
        // replies since the last sync is on it). Skipped when replies are off.
        val myTopicsDeferred = async {
            if (settings.topicRepliesEnabled) {
                isolated("my topics") { scrapeConcurrency.withPermit { apiClient.getMyTopics().topics } }
            } else {
                Result.success(emptyList())
            }
        }

        // The messages leg: one page of the unread inbox. Skipped entirely when new-message
        // notifications are off — no `/messages/list.json` call at all, same as the other
        // gated kinds.
        val inboxDeferred = async {
            if (messagesWanted) {
                fetchInbox()
            } else {
                Result.success(emptyList())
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
        // A failure here (or in the memberships lookup below) is not fatal: the legs that
        // need the user or the groups keep their saved baseline for this cycle, and the
        // reply leg still runs, only without group names.
        val failedLegs = mutableSetOf<SyncLeg>()
        val currentUserResult: Result<RavelryUser?> = if (resolvedUser != null) {
            Result.success(resolvedUser)
        } else if (
            settings.newGroupEventsEnabled || settings.topicRepliesEnabled ||
            messagesWanted || groupPostsWanted || chatRoom != null
        ) {
            isolated("current user") { apiClient.getCurrentUser() }
        } else {
            Result.success(null)
        }
        val currentUser = currentUserResult.getOrNull()
        if (currentUserResult.isFailure) failedLegs += SyncLeg.CURRENT_USER
        // Groups feed the new-event scrape, reply attribution and the group-posts leg;
        // fetch them only when at least one of those kinds is on.
        val groupsWanted = settings.newGroupEventsEnabled ||
            settings.topicRepliesEnabled ||
            groupPostsWanted || chatRoom != null
        val userGroupsResult = if (currentUser != null && groupsWanted) {
            isolated("memberships") { apiClient.getUserGroupsResult(currentUser.username, ownMemberships = true) }
        } else {
            Result.success(UserGroupsResult(emptyList(), complete = true))
        }
        if (userGroupsResult.isFailure) failedLegs += SyncLeg.MEMBERSHIPS
        val userGroups = userGroupsResult.getOrNull() ?: UserGroupsResult(emptyList(), complete = false)
        val groups = userGroups.groups
        // Without the user or the groups, the legs below that depend on them have nothing
        // to work from. They keep their saved baseline instead of being treated as empty.
        val identityKnown = SyncLeg.CURRENT_USER !in failedLegs && SyncLeg.MEMBERSHIPS !in failedLegs
        // One group's failed page skips only that group. Its events stay in the saved
        // known set (the planner keeps entries it does not see), so they are not
        // announced as new when the page works again.
        val loadedEventGroupIds = mutableSetOf<GroupId>()
        val failedEventGroupIds = mutableSetOf<GroupId>()
        // One request per group page serves both legs: the events and the chat box. The pages read
        // are the groups of the new-event leg and, for the chat leg, the group of the joined room.
        val chatGroup = chatRoom?.let { room -> groups.firstOrNull { it.id == room.groupId } }
        val eventGroups = if (settings.newGroupEventsEnabled) groups else emptyList()
        val eventGroupIds = eventGroups.mapTo(mutableSetOf()) { it.id }
        val pageResults = (eventGroups + listOfNotNull(chatGroup))
            .distinctBy { it.id }
            .map { group ->
                async {
                    scrapeConcurrency.withPermit {
                        Triple(group.id, group, isolated("group page") { apiClient.getGroupPage(group.permalink) })
                    }
                }
            }
            .awaitAll()
        val upcomingByGroup: List<Pair<GroupId, List<GroupEvent>>> = pageResults
            .filter { (groupId) -> groupId in eventGroupIds }
            .mapNotNull { (groupId, group, result) ->
                if (result.isFailure) {
                    failedLegs += SyncLeg.GROUP_EVENTS
                    failedEventGroupIds += groupId
                    null
                } else {
                    loadedEventGroupIds += groupId
                    groupId to result.getOrThrow().events.map { GroupEvent(group, it) }
                }
            }
        val upcoming: List<GroupEvent> = upcomingByGroup
            .flatMap { it.second }
            .distinctBy { it.event.permalink }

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
                            AppLog.error("NotificationSyncRunner: skipping group ${group.id}$kind", e)
                            null
                        }
                    }
                }
            }
            .awaitAll()
            .let { all ->
                // Collected after the fan-out (not inside it) so no set is shared across threads.
                if (all.any { it == null }) failedLegs += SyncLeg.GROUP_POSTS
                all.filterNotNull()
            }

        val state = stateStore.load()
        val savedLeg = savedDeferred.await()
        if (savedLeg.listFailed || savedLeg.failedPermalinks.isNotEmpty()) failedLegs += SyncLeg.SAVED_EVENTS
        // Event baseline (see [NotificationState.unseededEventGroups]). While no baseline
        // exists, the cycle seeds with the groups that loaded and records the others. After
        // that, a recorded group that loads is folded into the baseline silently.
        val seeding = state?.knownEvents.isNullOrEmpty()
        val membershipsComplete = identityKnown && userGroups.complete
        val previousUnseeded = state?.unseededEventGroups.orEmpty()
        val newUnseeded = when {
            !settings.newGroupEventsEnabled -> emptySet()
            // Groups are unknown or partial: record no new failures and save no seed
            // (below). A recorded group that loaded was folded in above, so drop it.
            !membershipsComplete -> previousUnseeded - loadedEventGroupIds
            // Complete list: also forget groups the user has left.
            else -> ((if (seeding) previousUnseeded + failedEventGroupIds else previousUnseeded) -
                loadedEventGroupIds).intersect(groups.map { it.id }.toSet())
        }
        val silentlySeeded = upcomingByGroup
            .filter { it.first in previousUnseeded }
            .flatMap { it.second }
            .map { it.event.permalink }
        val planState = if (state != null && !seeding && silentlySeeded.isNotEmpty()) {
            state.copy(knownEvents = state.knownEvents + silentlySeeded.associateWith { now.toEpochMilliseconds() })
        } else {
            state
        }
        val eventPlan = withKeptReminders(
            plan = EventNotificationPlanner.plan(
                state = planState,
                upcoming = upcoming,
                saved = savedLeg.events,
                now = now,
                timeZone = timeZone,
            ),
            previous = state?.scheduledReminders.orEmpty(),
            savedLeg = savedLeg,
            nowMs = now.toEpochMilliseconds(),
        )
        // Mutes gate two legs now (replies, and group posts — a topic muted from its
        // thread must not shout through the other leg instead), so they are loaded once
        // here rather than inside either branch.
        val mutedTopics = if (settings.topicRepliesEnabled || settings.groupPostsEnabled) {
            mutedTopicsStore.load()
        } else {
            emptySet()
        }
        val myTopicsResult = myTopicsDeferred.await()
        val myPostsPlan = if (settings.topicRepliesEnabled && myTopicsResult.isFailure) {
            // Failed leg: keep the saved topic baseline, so the next healthy sync compares
            // against it. Mutes are not pruned from a topic set that was not refreshed.
            failedLegs += SyncLeg.MY_TOPICS
            MyPostsPlan(notifications = emptyList(), newKnownTopics = state?.knownTopics.orEmpty())
        } else if (settings.topicRepliesEnabled) {
            val myTopics = myTopicsResult.getOrThrow()
            // Same pin rule as the My Posts page and the drawer dot. A failed or partial
            // memberships lookup leaves some groups out, so every sticky topic of those
            // would read as a pin: skip the filter then (the behaviour before #458).
            val injectedPinIds = if (SyncLeg.MEMBERSHIPS in failedLegs || !userGroups.complete) {
                emptySet()
            } else {
                isolated("injected pins") {
                    apiClient.resolveInjectedPins(myTopics, groups.map { it.forumId }.toSet(), scrapeConcurrency)
                }.getOrDefault(emptySet())
            }
            val plan = MyPostsNotificationPlanner.plan(
                knownTopics = state?.knownTopics,
                myTopics = myTopics,
                injectedPinIds = injectedPinIds,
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
        // The signed-in account's blocked list, loaded at most once per cycle and only when a
        // leg needs it. The account is selected here, not only loaded: this store instance is
        // not the UI's, and the id of the signed-in user is already known. Without a fetched
        // user, load() shows the account that was selected last. Null means the session ended
        // during the cycle: the caller ends it with no plan, like resolveAccount does.
        var blockedLoaded: Set<Username>? = null
        suspend fun blockedUsernamesOnce(): Set<Username>? {
            blockedLoaded?.let { return it }
            if (currentUser != null) {
                // Under the process-wide lock, and refused after a sign-out that started
                // since this cycle began: the cycle then ends instead of selecting the old account.
                if (blockedUsersStore != null) {
                    val selected = AccountSelection.selectIf(cycleGeneration) {
                        blockedUsersStore.selectAccount(currentUser.accountKey)
                    }
                    if (!selected) return null
                }
            } else {
                blockedUsersStore?.load()
            }
            return blockedUsersStore?.blockedUsernames?.value.orEmpty().also { blockedLoaded = it }
        }
        val inboxResult = inboxDeferred.await()
        val messagesPlan = if (messagesWanted && (inboxResult.isFailure || currentUser == null)) {
            // Failed leg (or no user to tell inbound from outbound): keep the saved mark.
            // Messages need only the user name, so a failed memberships scrape must not stop them.
            if (inboxResult.isFailure) failedLegs += SyncLeg.MESSAGES
            MessagesPlan(notifications = emptyList(), newKnownMessages = state?.knownMessages)
        } else if (messagesWanted) {
            val blockedSenders = blockedUsernamesOnce() ?: return@coroutineScope NO_ACCOUNT_PLAN
            MessageNotificationPlanner.plan(
                knownMessages = state?.knownMessages,
                inboxMessages = inboxResult.getOrThrow(),
                currentUsername = currentUser?.username ?: Username(""),
                nowMs = now.toEpochMilliseconds(),
                // Per-thread mutes are issue #377, which owns the store. The planner
                // already honours them, so wiring that store is a one-line change here.
                mutedThreads = emptySet(),
                blockedUsernames = blockedSenders,
            )
        } else {
            // Null, not a frozen mark: re-enabling re-seeds silently rather than
            // announcing every message that arrived while the kind was off.
            MessagesPlan(notifications = emptyList(), newKnownMessages = null)
        }
        val groupPostsPlan = if (settings.groupPostsEnabled && !identityKnown) {
            // The groups are unknown this cycle: keep the saved marks as they are.
            GroupPostsPlan(notifications = emptyList(), newKnownGroups = state?.knownGroups.orEmpty())
        } else if (settings.groupPostsEnabled) {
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
            val blockedUsernames = blockedUsernamesOnce() ?: return@coroutineScope NO_ACCOUNT_PLAN
            val alreadyNotified = myPostsPlan.notifications.mapTo(mutableSetOf<TopicId>()) { it.topicId }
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
        // The chat leg: the box of the joined room's group page (read above) says whether there is
        // new activity. A failed page keeps the recorded baseline, like the other legs.
        val chatPlan = if (chatRoom == null) {
            ChatActivityPlan.NONE
        } else {
            val pageResult = pageResults.firstOrNull { it.first == chatRoom.groupId }?.third
            if (pageResult == null) {
                // The room's group is not among the memberships: unknown this cycle, or left.
                if (SyncLeg.MEMBERSHIPS !in failedLegs && SyncLeg.CURRENT_USER !in failedLegs) {
                    AppLog.d("NotificationSyncRunner: the joined room's group is not a membership")
                }
                ChatActivityPlan.NONE
            } else if (pageResult.isFailure) {
                failedLegs += SyncLeg.CHAT
                ChatActivityPlan.NONE
            } else {
                val info = pageResult.getOrThrow()
                ChatActivityPlanner.plan(chatRoom, info.chatId, ChatBoxActivity.from(info.chatBox), now)
            }
        }
        val plan = eventPlan.copy(
            newChatActivityNotifications = listOfNotNull(chatPlan.notification),
            newReplyNotifications = myPostsPlan.notifications,
            newMessageNotifications = messagesPlan.notifications,
            newGroupPostsNotifications = groupPostsPlan.notifications,
            failedLegs = failedLegs.toSet(),
            newState = eventPlan.newState.copy(
                // Same clear-so-re-enable-seeds-silently rule for the new-event kind.
                knownEvents = when {
                    !settings.newGroupEventsEnabled -> emptyMap()
                    // A seeding cycle with an unknown or partial membership list must not
                    // save a seed: a group missing from the list would announce its
                    // existing events once it appears.
                    seeding && !membershipsComplete -> emptyMap()
                    else -> eventPlan.newState.knownEvents
                },
                unseededEventGroups = newUnseeded,
                knownTopics = myPostsPlan.newKnownTopics,
                knownMessages = messagesPlan.newKnownMessages,
                knownGroups = groupPostsPlan.newKnownGroups,
            ),
        )
        // A sign-out since the cycle began ends it here, also when no select ran: nothing is
        // saved for, and nothing is posted for, the account that signed out.
        if (AccountSelection.generation != cycleGeneration) return@coroutineScope NO_ACCOUNT_PLAN
        stateStore.save(plan.newState)
        // What the chat leg saw is recorded with the state, before anything is posted: a crash
        // while posting drops a notification and never repeats one.
        if (chatRoom != null && chatPlan.seenAtMs != null) {
            joinedChatsStore?.recordSeenActivity(chatRoom.chatId, chatPlan.seenAtMs)
        }
        AppLog.d(
            "NotificationSyncRunner -> ${plan.newEventNotifications.size} new events, " +
                "${plan.remindersToSchedule.size} reminders to schedule, " +
                "${plan.remindersToCancel.size} to cancel, " +
                "${plan.newReplyNotifications.size} topics with new replies, " +
                "${plan.newMessageNotifications.size} new messages, " +
                "${plan.newGroupPostsNotifications.size} groups with new posts, " +
                "${plan.newChatActivityNotifications.size} chat rooms with new activity, " +
                "${plan.failedLegs.size} legs failed",
        )
        plan
    }

    /**
     * The saved-events leg alone: the reminders for the user's RSVP'd events. It needs no
     * memberships, group page, topic or message request, so a change of an RSVP costs the
     * user lookup, the saved list and one page per saved event.
     *
     * Everything else in the saved state stays as it was: the known events, topics, messages
     * and group marks, and the groups still to seed. No new-event notification comes from
     * this cycle (it reads no group page), and the other kinds' baselines are neither cleared
     * nor advanced, so the next full cycle compares against the same baseline as before.
     */
    private suspend fun syncSavedEvents(
        now: Instant,
        timeZone: TimeZone,
        settings: NotificationSettings,
        cycleGeneration: Long,
    ): NotificationSyncPlan {
        val savedLeg = if (settings.eventRemindersEnabled) {
            savedEventsWithTimes()
        } else {
            SavedLeg(events = emptyList(), failedPermalinks = emptySet(), listFailed = false)
        }
        val state = stateStore.load()
        val eventPlan = withKeptReminders(
            plan = EventNotificationPlanner.plan(
                state = state,
                upcoming = emptyList(),
                saved = savedLeg.events,
                now = now,
                timeZone = timeZone,
            ),
            previous = state?.scheduledReminders.orEmpty(),
            savedLeg = savedLeg,
            nowMs = now.toEpochMilliseconds(),
        )
        val failed = savedLeg.listFailed || savedLeg.failedPermalinks.isNotEmpty()
        val plan = eventPlan.copy(
            failedLegs = if (failed) setOf(SyncLeg.SAVED_EVENTS) else emptySet(),
            newState = (state ?: NotificationState())
                .copy(scheduledReminders = eventPlan.newState.scheduledReminders),
        )
        if (AccountSelection.generation != cycleGeneration) return NO_ACCOUNT_PLAN
        stateStore.save(plan.newState)
        AppLog.d(
            "NotificationSyncRunner saved events only -> ${plan.remindersToSchedule.size} " +
                "reminders to schedule, ${plan.remindersToCancel.size} to cancel",
        )
        return plan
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
    ): Pair<List<GroupTopicsSnapshot>, Set<TopicId>> = coroutineScope {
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
                        AppLog.error("NotificationSyncRunner: no starter for topic ${topic.id}", e)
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
     * Binds this cycle to the user of its token. Every cycle asks Ravelry who is signed in,
     * once, and uses that user for the whole cycle (the current-user leg reuses it). The
     * account on disk can belong to another user than the token: after a restored backup, or a
     * process that died inside a sign-out. So the active account is not trusted: when it
     * differs from the token's user, that user is selected. The cycle's stores are then pinned
     * to that account ([accountPin]) and do not read the active account again.
     *
     * Returns null when the user cannot be fetched: the cycle then does nothing, and the next
     * one tries again.
     */
    private suspend fun resolveAccount(cycleGeneration: Long): RavelryUser? {
        val settings = accountSettings ?: return null
        val user = isolated("current user") { apiClient.getCurrentUser() }.getOrNull() ?: return null
        val account = user.accountKey.lowercase()
        // Refused after a sign-out since the cycle began: the token then belongs to a session that ended.
        if (settings.active() != account && !AccountSelection.selectIf(cycleGeneration) { settings.select(account) }) {
            return null
        }
        accountPin?.pin(account)
        return user
    }

    /**
     * One page of the unread inbox, or a failure when it can't be read. A message-read 403
     * ([MessageReadScopeRequiredException], or any [ForbiddenException]) or another
     * non-fatal failure must not fail the other legs, so it is logged and returned as a
     * failed [Result]; the caller then keeps the saved message mark. Session expiry and
     * cancellation still propagate.
     */
    private suspend fun fetchInbox(): Result<List<Message>> = try {
        Result.success(
            scrapeConcurrency.withPermit {
                apiClient.getMessages(folder = MessageFolder.INBOX, unreadOnly = true).messages
            },
        )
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
        AppLog.error("NotificationSyncRunner: skipping messages leg$kind", e)
        Result.failure(e)
    }

    /**
     * Runs [block] as one isolated step of a leg. Any failure is logged (class only in a
     * release build, no personal data in [what]) and returned, so the caller can keep that
     * leg's saved baseline. Session expiry ends the whole sync, as before: it is not a
     * per-leg failure. Cancellation propagates too.
     */
    private suspend fun <T> isolated(what: String, block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: SessionExpiredException) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.error("NotificationSyncRunner: skipping $what", e)
        Result.failure(e)
    }

    /**
     * Keeps the saved reminders of events whose page could not be read. The planner sees
     * only the readable events, so it would cancel the others' alarms as "no longer
     * desired". A failed listing keeps every saved reminder.
     */
    private fun withKeptReminders(
        plan: NotificationSyncPlan,
        previous: List<ScheduledReminder>,
        savedLeg: SavedLeg,
        nowMs: Long,
    ): NotificationSyncPlan {
        if (!savedLeg.listFailed && savedLeg.failedPermalinks.isEmpty()) return plan
        val kept = previous.filter {
            (savedLeg.listFailed || it.eventPermalink in savedLeg.failedPermalinks) && it.fireAtEpochMs > nowMs
        }
        val keptIdentities = kept.toSet()
        return plan.copy(
            remindersToCancel = plan.remindersToCancel.filter { it !in keptIdentities },
            newState = plan.newState.copy(
                scheduledReminders = (plan.newState.scheduledReminders + kept).distinct(),
            ),
        )
    }

    /**
     * The user's RSVP'd events with exact start times. The saved-events listing only
     * carries dates, so each saved event's page is fetched for its time (in parallel;
     * typically 1–5 events).
     */
    private suspend fun savedEventsWithTimes(): SavedLeg = coroutineScope {
        // Recurring events repeat their permalink once per occurrence in the saved
        // list, and the event page carries a single start time — fetch each page once.
        val saved = isolated("saved events list") { apiClient.getSavedEvents() }.getOrNull()
            ?: return@coroutineScope SavedLeg(emptyList(), emptySet(), listFailed = true)
        // A dead saved event (404, 5xx) skips only itself; its saved reminders stay.
        val results = saved.distinctBy { it.permalink }.map { event ->
            async {
                scrapeConcurrency.withPermit {
                    event.permalink to isolated("saved event") {
                        SavedEventWithTime(
                            permalink = event.permalink,
                            title = event.title,
                            startsAt = apiClient.getEvent(event.permalink)?.startsAt,
                        )
                    }
                }
            }
        }.awaitAll()
        SavedLeg(
            events = results.mapNotNull { it.second.getOrNull() },
            failedPermalinks = results.filter { it.second.isFailure }.map { it.first }.toSet(),
            listFailed = false,
        )
    }

    /** The saved-events leg's outcome: what was read, and what was not. */
    private class SavedLeg(
        val events: List<SavedEventWithTime>,
        val failedPermalinks: Set<String>,
        val listFailed: Boolean,
    )

    private companion object {
        /** The result of a cycle that ran with no active account: nothing to notify, arm or save. */
        val NO_ACCOUNT_PLAN = NotificationSyncPlan(
            newEventNotifications = emptyList(),
            remindersToSchedule = emptyList(),
            remindersToCancel = emptyList(),
            newState = NotificationState(),
            failedLegs = setOf(SyncLeg.CURRENT_USER),
        )
    }
}
