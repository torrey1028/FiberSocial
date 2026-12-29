package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.events.GroupEvent
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/**
 * A "new event was added to your group" notification to post.
 *
 * @property groupId Carried alongside [groupName] purely so a tap can put the group's
 *   events list under the opened event detail (issue #351) — display copy only ever
 *   uses the name.
 */
data class NewEventNotification(
    val eventPermalink: String,
    val eventTitle: String,
    val groupName: String,
    val groupId: GroupId,
    val whenText: String,
)

/**
 * An RSVP'd event with its exact start time, the input for reminder planning.
 *
 * @property startsAt Venue-local start from the event page; null when unparseable
 *   (multi-day festivals) — such events get no reminders.
 */
data class SavedEventWithTime(
    val permalink: String,
    val title: String,
    val startsAt: LocalDateTime?,
)

/**
 * What one sync cycle should do: notifications to post, alarms to schedule and cancel,
 * and the state to persist afterwards.
 *
 * Reminder identity is (permalink, kind, fireAtEpochMs) — occurrence-aware, since a
 * recurring RSVP'd event yields one reminder pair per occurrence under one permalink.
 * A moved event therefore appears as a cancel (old time) plus a schedule (new time);
 * cancel first, then schedule. Title-only changes touch no alarms. If an event is
 * postponed after a reminder already fired, the reminder is re-armed for the new time
 * (the user hears "tomorrow" again — deliberate: the old fire no longer applies).
 */
data class NotificationSyncPlan(
    val newEventNotifications: List<NewEventNotification>,
    val remindersToSchedule: List<ScheduledReminder>,
    val remindersToCancel: List<ScheduledReminder>,
    val newState: NotificationState,
    // Defaulted because EventNotificationPlanner plans events only; NotificationSyncRunner
    // merges the My Posts leg ([MyPostsNotificationPlanner]), the messages leg
    // ([MessageNotificationPlanner]) and the group-posts leg
    // ([GroupPostsNotificationPlanner]) in afterwards.
    val newReplyNotifications: List<NewReplyNotification> = emptyList(),
    val newMessageNotifications: List<NewMessageNotification> = emptyList(),
    val newGroupPostsNotifications: List<NewGroupPostsNotification> = emptyList(),
    // "New activity in #<group>" for the joined chat room (chat-7g, iOS background check); at most
    // one. A [ChatLineNotification] with an empty body: the group page has no text of lines.
    val newChatActivityNotifications: List<ChatLineNotification> = emptyList(),
    // Legs (or parts of a leg) that failed this cycle and kept their saved baseline. For
    // logging only: a failed leg never fails the sync.
    val failedLegs: Set<SyncLeg> = emptySet(),
)

/** The independent parts of one sync cycle, for [NotificationSyncPlan.failedLegs]. */
enum class SyncLeg { SAVED_EVENTS, GROUP_EVENTS, MY_TOPICS, CURRENT_USER, MEMBERSHIPS, MESSAGES, GROUP_POSTS, CHAT }

/**
 * Pure planning logic for event notifications: given what a sync scraped and what the
 * previous sync recorded, decides what to notify, schedule, cancel, and persist. All
 * platform work (posting notifications, AlarmManager) happens outside, in the worker.
 */
object EventNotificationPlanner {

    /**
     * Plans one sync cycle.
     *
     * @param state State persisted by the previous sync; null on the very first sync,
     *   which seeds [NotificationState.knownEvents] without notifying (a fresh install
     *   shouldn't announce every existing event). A non-null state with an empty known
     *   set seeds silently too — otherwise one glitchy scrape that persisted an empty
     *   list would turn the next healthy sync into a notification storm. When a leg
     *   fails, the caller passes no data for it and keeps that leg's saved baseline.
     *   If a group's events page failed while no baseline existed, the caller saves the
     *   partial seed and records that group in [NotificationState.unseededEventGroups].
     *   The caller folds its events in silently when the page loads. Only an unknown or
     *   partial membership list stops the caller from saving the seed: it then saves an
     *   empty known set, so the next cycle seeds again.
     * @param upcoming All upcoming events scraped from the user's groups.
     * @param saved The user's RSVP'd events with start times ([SavedEventWithTime]).
     * @param now Current instant.
     * @param timeZone Zone used to interpret venue-local start times (Ravelry provides
     *   no zone information; callers pass the device zone).
     */
    fun plan(
        state: NotificationState?,
        upcoming: List<GroupEvent>,
        saved: List<SavedEventWithTime>,
        now: Instant,
        timeZone: TimeZone,
    ): NotificationSyncPlan {
        val known = state?.knownEvents ?: emptyMap()
        val nowMs = now.toEpochMilliseconds()

        val newEventNotifications = if (state == null || known.isEmpty()) {
            emptyList()
        } else {
            upcoming
                .filter { it.event.permalink !in known }
                // An event cross-listed by two of the user's groups is still one event.
                .distinctBy { it.event.permalink }
                .map {
                    NewEventNotification(
                        eventPermalink = it.event.permalink,
                        eventTitle = it.event.title,
                        groupName = it.group.name,
                        groupId = it.group.id,
                        whenText = it.event.whenText,
                    )
                }
        }

        val retainedKnown = known.pruneByLastSeen(nowMs) { it }
        // Every currently-visible event gets its last-seen stamp refreshed, so an event
        // that stays listed is never pruned; one unseen for the whole retention window
        // is forgotten and would be re-announced on return (deliberate: after 60 days
        // it is news again).
        val newKnown = retainedKnown + upcoming.map { it.event.permalink }.associateWith { nowMs }

        val desired = desiredReminders(saved, now, timeZone)
        val previous = state?.scheduledReminders ?: emptyList()
        val previousIdentities = previous.map { it.identity }.toSet()
        val desiredIdentities = desired.map { it.identity }.toSet()

        val toSchedule = desired.filter { it.identity !in previousIdentities }
        val toCancel = previous.filter {
            // Cancel anything no longer desired (un-RSVP, or a move's old time) — but
            // leave past-due entries alone: their alarms already fired.
            it.identity !in desiredIdentities && it.fireAtEpochMs > nowMs
        }

        return NotificationSyncPlan(
            newEventNotifications = newEventNotifications,
            remindersToSchedule = toSchedule,
            remindersToCancel = toCancel,
            newState = NotificationState(
                knownEvents = newKnown,
                scheduledReminders = desired,
            ),
        )
    }

    /** Future-only reminders for the saved events, at each supported offset. */
    private fun desiredReminders(
        saved: List<SavedEventWithTime>,
        now: Instant,
        timeZone: TimeZone,
    ): List<ScheduledReminder> = saved.flatMap { event ->
        val startsAt = event.startsAt ?: return@flatMap emptyList()
        val start = startsAt.toInstant(timeZone)
        ReminderKind.entries.mapNotNull { kind ->
            val fireAt = start - kind.offset
            if (fireAt <= now) return@mapNotNull null
            ScheduledReminder(
                eventPermalink = event.permalink,
                eventTitle = event.title,
                fireAtEpochMs = fireAt.toEpochMilliseconds(),
                kind = kind,
            )
        }
    }.distinct() // the saved list can repeat an occurrence; one reminder each is enough

    /** Occurrence-aware diff identity — title changes alone must not touch alarms. */
    private val ScheduledReminder.identity: Triple<String, ReminderKind, Long>
        get() = Triple(eventPermalink, kind, fireAtEpochMs)
}
