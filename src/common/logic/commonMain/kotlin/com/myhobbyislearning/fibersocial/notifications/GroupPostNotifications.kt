package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.Topic
import com.myhobbyislearning.fibersocial.feed.parseRavelryTimestamp
import com.myhobbyislearning.fibersocial.moderation.containsUsername
import kotlin.time.Duration.Companion.days
import kotlinx.serialization.Serializable

/** How long a subscribed group's mark survives without a sync refreshing it. Matches
 *  `KNOWN_EVENT_RETENTION` / `KNOWN_TOPIC_RETENTION` / `KNOWN_MESSAGE_RETENTION`. */
private val KNOWN_GROUP_RETENTION = 60.days

/**
 * How far down a subscribed group's topic list one sync looks for new posts. Small on
 * purpose — this is one request PER SUBSCRIBED GROUP — and deliberately not 1, for the
 * same reason `FeedRepository.getGroupActivity` documents: Ravelry's default ordering
 * puts pinned topics first, so slot 1 can hold a sticky thread whose last reply is months
 * old while genuinely new replies sit below it.
 */
internal const val GROUP_POSTS_TOPIC_PAGE_SIZE = 10

/**
 * The last forum activity a sync observed in a group the user subscribed to.
 *
 * A single high-water mark per group, not a per-topic map: the leg looks at one short page
 * of a busy public forum, so a map keyed by topic would both grow without bound and
 * mistake "scrolled back onto page 1" for "new" — the same paging trap [KnownMessages]
 * documents at length. `replied_at` is monotonic per topic, so a mark cannot make that
 * mistake.
 *
 * @property latestActivityMs Newest reply timestamp (epoch millis) seen across the group's
 *   scanned topics. Anything at or below it is already accounted for.
 * @property lastSeenMs Epoch millis the group was last seen in a sync, for pruning.
 */
@Serializable
data class KnownGroupPosts(
    val latestActivityMs: Long,
    val lastSeenMs: Long,
)

/**
 * One subscribed group and the page of its topics a sync fetched.
 *
 * @property group The group, for attribution and for keying the mark.
 * @property topics Its newest topics ([GROUP_POSTS_TOPIC_PAGE_SIZE] of them).
 */
data class GroupTopicsSnapshot(
    val group: Group,
    val topics: List<Topic>,
)

/**
 * A "new posts in a group you subscribed to" notification to post (issue #510).
 *
 * @property groupId The group, so a tap can open its feed.
 * @property groupName Display name, for the notification's title.
 * @property topicTitles Titles of the topics that gained posts, most recently active
 *   first. May be empty only when [untitledTopicCount] is positive.
 * @property untitledTopicCount Topics that gained posts but whose title is withheld
 *   because their starter could not be checked against the blocked list (the detail
 *   fetch failed). They still count toward the banner, so the user learns something
 *   happened without a possibly-blocked user's title reaching a lock screen.
 */
data class NewGroupPostsNotification(
    val groupId: Long,
    val groupName: String,
    val topicTitles: List<String>,
    val untitledTopicCount: Int = 0,
) {
    /** Every topic the banner stands for, titled or not. */
    val topicCount: Int get() = topicTitles.size + untitledTopicCount
}

/** What the group-posts leg of a sync cycle produced. */
data class GroupPostsPlan(
    val notifications: List<NewGroupPostsNotification>,
    val newKnownGroups: Map<Long, KnownGroupPosts>,
)

/**
 * Pure planning logic for group-posts notifications: given a page of topics from each
 * group the user subscribed to and what the previous sync recorded, decides which groups
 * to announce and what to persist.
 *
 * Not to be confused with the Activity Feed epic's notifications (#498), which are about
 * *member* activity — project photos, stash, favorites — scraped from a group's Activity
 * tab. This leg is about forum posts, from the same JSON topic list the feed renders.
 *
 * Follows the seeding rule the other legs share: a group with no recorded mark seeds
 * silently rather than announcing every topic that was already there. Subscribing to a
 * group therefore means "tell me what happens from now on", not "tell me what I missed".
 */
object GroupPostsNotificationPlanner {

    private fun isCandidate(
        topic: Topic,
        repliedAtMs: Long,
        prior: KnownGroupPosts,
        mutedTopics: Set<Long>,
        alreadyNotifiedTopics: Set<Long>,
    ): Boolean = repliedAtMs > prior.latestActivityMs &&
        topic.postsCount > topic.lastRead &&
        topic.id !in mutedTopics &&
        topic.id !in alreadyNotifiedTopics

    /**
     * The topics that would be announced if their starter turns out not to be blocked:
     * everything passing the mark / read-marker / mute / already-notified gates. The
     * runner fetches each one's detail (only when the user blocked anyone) to learn the
     * starter, which the topic list omits. Mirrors [plan]'s own gates exactly, so the
     * fetch set is never larger than what [plan] could announce.
     */
    fun candidateTopics(
        knownGroups: Map<Long, KnownGroupPosts>?,
        snapshots: List<GroupTopicsSnapshot>,
        mutedTopics: Set<Long> = emptySet(),
        alreadyNotifiedTopics: Set<Long> = emptySet(),
    ): List<Topic> = snapshots.flatMap { (group, topics) ->
        val prior = knownGroups?.get(group.id) ?: return@flatMap emptyList()
        topics.filter { topic ->
            val repliedAtMs = parseRavelryTimestamp(topic.repliedAt)?.toEpochMilliseconds()
            repliedAtMs != null &&
                isCandidate(topic, repliedAtMs, prior, mutedTopics, alreadyNotifiedTopics)
        }
    }

    /**
     * Plans the group-posts leg of one sync cycle.
     *
     * A topic counts as new activity when BOTH hold: its newest reply is later than the
     * group's mark, AND it has posts beyond the user's read marker. The read-marker gate
     * is what keeps the user's own posting quiet — replying in a group bumps `replied_at`
     * past the mark, but also advances `last_read` to the end of the thread.
     *
     * @param knownGroups Per-group marks persisted by the previous sync (null before the
     *   first one).
     * @param snapshots One entry per subscribed group, with a page of its topics.
     * @param nowMs Current epoch millis (for last-seen stamps and pruning).
     * @param mutedTopics Topic ids the user muted (issue #338). Honoured here too: a muted
     *   topic must not shout through a different leg than the one it was muted from. Its
     *   replies still advance the group's mark, so unmuting measures from now rather than
     *   replaying the backlog.
     * @param subscribedGroupIds The groups currently subscribed to. A mark for any other
     *   group is dropped immediately, so unsubscribing and later resubscribing re-seeds
     *   silently ("from now on") instead of comparing against a weeks-old mark and
     *   announcing the whole backlog. Null (no subscription info) falls back to age-based
     *   pruning alone.
     * @param blockedUsernames Usernames the user blocked (issue #410). A blocked user's
     *   topic must not put its title on a lock-screen banner. The topic LIST endpoint does
     *   not carry the starter (`created_by_user` is detail-only), so the caller resolves
     *   it per [candidateTopics] and passes the topics back with `createdByUser` filled in.
     *   Like a muted topic, a blocked topic still advances the group's mark so unblocking
     *   doesn't replay the backlog. Only the topic STARTER is checked: a blocked user's
     *   reply inside someone else's topic still produces a banner titled with that topic.
     * @param unresolvedStarterTopics Candidate topics whose starter could not be looked up
     *   (detail fetch failed). Only consulted when [blockedUsernames] is non-empty; such a
     *   topic still counts but its title is withheld ([NewGroupPostsNotification.untitledTopicCount]).
     * @param alreadyNotifiedTopics Topics that fired a reply notification this same cycle.
     *   One topic must not buzz twice (the reply banner is the more specific one), so they
     *   are left out here; they still advance the group's mark.
     */
    fun plan(
        knownGroups: Map<Long, KnownGroupPosts>?,
        snapshots: List<GroupTopicsSnapshot>,
        nowMs: Long,
        mutedTopics: Set<Long> = emptySet(),
        subscribedGroupIds: Set<Long>? = null,
        blockedUsernames: Set<String> = emptySet(),
        alreadyNotifiedTopics: Set<Long> = emptySet(),
        unresolvedStarterTopics: Set<Long> = emptySet(),
    ): GroupPostsPlan {
        val known = knownGroups ?: emptyMap()
        val notifications = mutableListOf<NewGroupPostsNotification>()
        val marks = mutableMapOf<Long, KnownGroupPosts>()

        snapshots.forEach { (group, topics) ->
            val activity = topics.mapNotNull { topic ->
                val repliedAtMs = parseRavelryTimestamp(topic.repliedAt)?.toEpochMilliseconds()
                repliedAtMs?.let { topic to it }
            }
            // A page where nothing carried a parseable timestamp says nothing about the
            // group: keep the previous mark (refreshing its last-seen stamp so the group
            // isn't pruned out from under a live subscription) rather than resetting it to
            // 0, which would make the next healthy sync announce the whole page.
            val newestMs = activity.maxOfOrNull { it.second }
            val prior = known[group.id]
            marks[group.id] = KnownGroupPosts(
                latestActivityMs = maxOf(newestMs ?: 0L, prior?.latestActivityMs ?: 0L),
                lastSeenMs = nowMs,
            )
            if (prior == null) return@forEach // seeds silently — see the class KDoc
            val fresh = activity
                .filter { (topic, repliedAtMs) ->
                    isCandidate(topic, repliedAtMs, prior, mutedTopics, alreadyNotifiedTopics) &&
                        !blockedUsernames.containsUsername(topic.createdByUser?.username)
                }
                .sortedByDescending { it.second }
                .map { it.first }
            if (fresh.isNotEmpty()) {
                val withheld = if (blockedUsernames.isEmpty()) {
                    emptyList()
                } else {
                    fresh.filter { it.id in unresolvedStarterTopics }
                }
                notifications += NewGroupPostsNotification(
                    groupId = group.id,
                    groupName = group.name,
                    topicTitles = (fresh - withheld.toSet()).map { it.title },
                    untitledTopicCount = withheld.size,
                )
            }
        }

        // Marks for groups no longer subscribed are dropped at once (see [subscribedGroupIds]);
        // the rest age out after a long absence rather than accumulating forever, and one
        // that comes back re-seeds silently. A subscribed group whose fetch failed this
        // cycle keeps its mark, so the next healthy sync compares against the same baseline.
        val retained = known.filter { (id, mark) ->
            (subscribedGroupIds == null || id in subscribedGroupIds) &&
                nowMs - mark.lastSeenMs < KNOWN_GROUP_RETENTION.inWholeMilliseconds
        }
        return GroupPostsPlan(notifications = notifications, newKnownGroups = retained + marks)
    }
}

/**
 * Display copy and ID derivation for group-posts notifications, shared by the platform
 * notifiers (like [MyPostsNotificationContent] for replies).
 *
 * The notification ID is the group id folded to an Int; both platforms scope replacement
 * by a group-specific tag/identifier, so a fresh batch for the same group replaces that
 * group's earlier banner with the latest summary instead of stacking, while different groups
 * stack. That is the same shape the reply leg uses, and for the same reason: a per-group
 * banner is a running summary, not a log.
 */
object GroupPostsNotificationContent {

    fun groupPostsNotificationId(groupId: Long): Int = groupId.hashCode()

    fun groupPostsTitle(notification: NewGroupPostsNotification): String =
        "New posts in ${notification.groupName}"

    /**
     * The banner's body: the topic itself when only one gained posts, otherwise a count
     * plus the most recently active one — a list of every title would be truncated by both
     * platforms' single-line bodies anyway.
     */
    fun groupPostsText(notification: NewGroupPostsNotification): String {
        val titles = notification.topicTitles
        val total = notification.topicCount
        return when {
            // No title to show: none gained posts (defensive), or every title was withheld.
            titles.isEmpty() -> if (total > 1) "$total topics with new posts" else "New posts"
            total == 1 -> titles.single()
            else -> "$total topics, including ${titles.first()}"
        }
    }
}
