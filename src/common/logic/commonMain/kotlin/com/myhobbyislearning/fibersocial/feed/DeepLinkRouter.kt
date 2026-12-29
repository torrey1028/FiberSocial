package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.feed.models.TopicId

/**
 * What the router needs to know about the feed when a deep link arrives.
 *
 * @property isLoaded The feed state is `Loaded` (not `Refreshing`, `Loading` or `Error`).
 * @property myPostsShowing The loaded or stale snapshot is the My Posts feed.
 * @property selectedGroupId The group filter of that snapshot, if any.
 * @property groupIds The ids of the groups the feed has loaded (empty before the load).
 */
data class DeepLinkFeedSnapshot(
    val isLoaded: Boolean,
    val myPostsShowing: Boolean,
    val selectedGroupId: GroupId?,
    val groupIds: Set<GroupId>,
)

/** What the feed view model must do for a deep link. */
sealed interface DeepLinkFeedAction {
    /** Leave the feed alone. */
    data object None : DeepLinkFeedAction

    /** My Posts is not showing: switch to it. Persists [LastDestination.MyPosts]. */
    data object SelectMyPosts : DeepLinkFeedAction

    /** My Posts is already showing: refresh it. Persists nothing. */
    data object RefreshMyPosts : DeepLinkFeedAction

    /** Switch to a group. Persists [LastDestination.Group]. */
    data class SelectGroup(val groupId: GroupId) : DeepLinkFeedAction

    /** The group is already the filter: refresh it. Persists nothing. */
    data object RefreshGroup : DeepLinkFeedAction
}

/**
 * The decision for one deep link. [FeedScreen] only applies it.
 *
 * @property consume Report the link as acted on. False means keep it and wait for the
 *   feed to load.
 * @property clearNavigation Close every open screen first.
 * @property feedAction The view-model call to make after the clear.
 * @property refreshDrawerUnread Re-check the drawer's unread dots.
 * @property parkTopicId A topic id to park until My Posts has content.
 * @property openEventPermalink An event to open now.
 * @property eventsGroupId The group whose events list sits under the event, if loaded.
 * @property parkEventGroup A (permalink, group id) pair to park until groups load.
 * @property showMessages Open the Messages destination.
 * @property openMessage A (thread root id, message id) pair: the conversation to open.
 *   The screen loads the list again and then opens the thread that holds the message id.
 *   The root id is the fallback. Only page 1 of the list is searched, so a message on a
 *   later page leaves the list showing. A parked pair is lost on rotation or process death,
 *   like the other parked links. A failed load drops it, and a later Retry does not reopen it.
 * @property openChat A (chat id, group id) pair: the chat room to open on top of the feed.
 *   Only set for a group the feed has loaded, so the screen can resolve the group.
 * @property groupNotJoined The group link names a group the user has left.
 * @property persisted The [LastDestination] the view-model calls in [feedAction] save.
 *   Informational: the view model does the saving. Null means nothing is saved, which
 *   is the case for every refresh leg, for events, and for Messages (issue #465).
 */
data class DeepLinkPlan(
    val consume: Boolean,
    val clearNavigation: Boolean = false,
    val feedAction: DeepLinkFeedAction = DeepLinkFeedAction.None,
    val refreshDrawerUnread: Boolean = false,
    val parkTopicId: TopicId? = null,
    val openEventPermalink: String? = null,
    val eventsGroupId: GroupId? = null,
    val parkEventGroup: Pair<String, GroupId>? = null,
    val showMessages: Boolean = false,
    val openMessage: Pair<Long, Long>? = null,
    val openChat: Pair<Long, GroupId>? = null,
    val groupNotJoined: Boolean = false,
    val persisted: LastDestination? = null,
)

/** Decides what a deep link does. Pure: no state is read or written. */
fun routeDeepLink(
    link: DeepLink,
    feed: DeepLinkFeedSnapshot,
    messagesEnabled: Boolean,
): DeepLinkPlan = when (link) {
    // Acts at once: the event detail fetches its own data.
    is DeepLink.Event -> {
        val groupId = link.groupId
        val known = groupId != null && groupId in feed.groupIds
        DeepLinkPlan(
            consume = true,
            clearNavigation = true,
            openEventPermalink = link.permalink,
            eventsGroupId = if (known) groupId else null,
            parkEventGroup = if (groupId != null && !known) link.permalink to groupId else null,
        )
    }

    is DeepLink.Topic ->
        if (!feed.isLoaded) {
            DeepLinkPlan(consume = false)
        } else {
            myPostsPlan(feed).copy(parkTopicId = link.topicId)
        }

    DeepLink.MyPosts ->
        if (!feed.isLoaded) DeepLinkPlan(consume = false) else myPostsPlan(feed)

    is DeepLink.Group ->
        if (!feed.isLoaded) {
            DeepLinkPlan(consume = false)
        } else if (link.groupId !in feed.groupIds) {
            DeepLinkPlan(consume = true, clearNavigation = true, groupNotJoined = true)
        } else if (feed.selectedGroupId == link.groupId) {
            DeepLinkPlan(
                consume = true,
                clearNavigation = true,
                feedAction = DeepLinkFeedAction.RefreshGroup,
                refreshDrawerUnread = true,
            )
        } else {
            DeepLinkPlan(
                consume = true,
                clearNavigation = true,
                feedAction = DeepLinkFeedAction.SelectGroup(link.groupId),
                refreshDrawerUnread = true,
                persisted = LastDestination.Group(link.groupId),
            )
        }

    // Waits for the feed like Group: the screen needs the loaded group for the chat screen.
    is DeepLink.Chat ->
        if (!feed.isLoaded) {
            DeepLinkPlan(consume = false)
        } else if (link.groupId !in feed.groupIds) {
            DeepLinkPlan(consume = true, clearNavigation = true, groupNotJoined = true)
        } else {
            DeepLinkPlan(
                consume = true,
                clearNavigation = true,
                openChat = link.chatId to link.groupId,
            )
        }

    // Both Messages links act at once. Both are dropped while Messages is switched off
    // (`messagesEnabled`, a run-time flag). A Message link also names the conversation to
    // open on top of the list.
    is DeepLink.Message ->
        if (!messagesEnabled) {
            DeepLinkPlan(consume = true)
        } else {
            DeepLinkPlan(
                consume = true,
                clearNavigation = true,
                showMessages = true,
                openMessage = link.threadRootId to link.messageId,
            )
        }

    DeepLink.Messages ->
        if (!messagesEnabled) {
            DeepLinkPlan(consume = true)
        } else {
            DeepLinkPlan(consume = true, clearNavigation = true, showMessages = true)
        }
}

private fun myPostsPlan(feed: DeepLinkFeedSnapshot): DeepLinkPlan =
    DeepLinkPlan(
        consume = true,
        clearNavigation = true,
        feedAction = if (feed.myPostsShowing) {
            DeepLinkFeedAction.RefreshMyPosts
        } else {
            DeepLinkFeedAction.SelectMyPosts
        },
        refreshDrawerUnread = true,
        persisted = if (feed.myPostsShowing) null else LastDestination.MyPosts,
    )

/** The next step for a parked topic id. */
sealed interface ParkedTopicStep {
    /** Keep it parked and look again when the feed changes. */
    data object Wait : ParkedTopicStep

    /** Release it and do nothing: the user left My Posts while it loaded. */
    data object Drop : ParkedTopicStep

    /** Release it: the topic is not on the My Posts page. Stay on the feed. */
    data object NotFound : ParkedTopicStep

    /** Release it and open the topic. */
    data object Open : ParkedTopicStep
}

/**
 * Resolves a parked topic id.
 *
 * @param hasSnapshot The feed has a loaded or stale snapshot.
 * @param myPostsShowing That snapshot is My Posts.
 * @param feedIsLoaded The feed state is `Loaded`.
 * @param topicIds The ids of the My Posts items (empty unless My Posts shows).
 */
fun resolveParkedTopic(
    topicId: TopicId,
    hasSnapshot: Boolean,
    myPostsShowing: Boolean,
    feedIsLoaded: Boolean,
    topicIds: Collection<TopicId>,
): ParkedTopicStep = when {
    !hasSnapshot -> ParkedTopicStep.Wait
    !myPostsShowing -> ParkedTopicStep.Drop
    topicIds.isEmpty() && !feedIsLoaded -> ParkedTopicStep.Wait
    topicId in topicIds -> ParkedTopicStep.Open
    else -> ParkedTopicStep.NotFound
}

/** The next step for a parked event group. */
sealed interface ParkedEventGroupStep {
    /** Keep it parked until the groups load. */
    data object Wait : ParkedEventGroupStep

    /** Release it and change nothing: the user left the event. */
    data object Drop : ParkedEventGroupStep

    /** Release it and set the events list group. A missing group leaves it null. */
    data object Apply : ParkedEventGroupStep
}

/** Resolves a parked event group against the event now open. */
fun resolveParkedEventGroup(
    permalink: String,
    groupsLoaded: Boolean,
    openEventPermalink: String?,
): ParkedEventGroupStep = when {
    !groupsLoaded -> ParkedEventGroupStep.Wait
    openEventPermalink != permalink -> ParkedEventGroupStep.Drop
    else -> ParkedEventGroupStep.Apply
}
