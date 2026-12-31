package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId

/**
 * Where a tapped notification should land the user (issue #351).
 *
 * One sealed type rather than one parameter pair per destination: each platform host
 * (Android's `MainActivity`, iOS's `AppSetup` notification delegate) holds a single
 * `MutableStateFlow<DeepLink?>` and hands it to `FeedScreen` with one consume callback,
 * so adding a fourth destination later doesn't widen `FeedScreen`'s signature again.
 *
 * The link is consume-once: the host nulls its flow when `FeedScreen` reports it acted,
 * so a recomposition (or a config change) can't replay a link the user already dismissed.
 */
sealed interface DeepLink {

    /**
     * Opens an event's detail screen.
     *
     * @property permalink The event's Ravelry permalink.
     * @property groupId The group whose events list the detail should sit on top of, so
     *   back reaches that list and a second back reaches the feed. **Null for reminder
     *   notifications**, which are planned from [SavedEventWithTime] — the RSVP'd-events
     *   scrape records no group, and adding one would change the persisted
     *   [NotificationState] shape. A null group is not an error: it just means back from
     *   the event goes straight to the feed, the pre-#351 behaviour.
     */
    data class Event(val permalink: String, val groupId: GroupId?) : DeepLink

    /**
     * Opens a topic's thread, over the cross-group "My Posts" feed so back lands there.
     *
     * Only the id travels in the notification; `FeedScreen` resolves it to the full feed
     * item from the loaded My Posts page rather than synthesizing one, because a
     * synthetic item would carry bogus unread counts and no first-unread anchor.
     */
    data class Topic(val topicId: TopicId) : DeepLink

    /**
     * Opens the cross-group "My Posts" feed with no topic selected. Used by Android's
     * reply-notification group summary, which spans several topics and so has no single
     * right one to open.
     */
    data object MyPosts : DeepLink

    /**
     * Opens a private conversation from a new-message notification (issue #375).
     *
     * Both ids travel because they answer different questions. [threadRootId] is the
     * grouping key the notification was posted under. It is best-effort: it is rebuilt from
     * an unread-only inbox page (see `NewMessageNotification`). [messageId] is the exact
     * message that arrived. `FeedScreen` resolves the thread that holds it.
     * A regrouping can make a best-effort root stop being a root. The message id survives that.
     *
     * `FeedScreen` loads the Messages list again, then opens that thread. It searches only
     * page 1. If the thread is not there, or the load fails, the list stays showing.
     * If the user leaves Messages before the load ends, no thread opens.
     */
    data class Message(val threadRootId: Long, val messageId: Long) : DeepLink

    /**
     * Opens a group's feed, from a "new posts in a group you subscribed to" notification
     * (issue #510).
     *
     * Only the id travels: `FeedScreen` resolves it against the groups the feed has
     * already loaded, and simply drops the link if the user has since left the group —
     * selecting a `Group` the drawer no longer lists would strand the feed on a filter
     * with no row to navigate back out of.
     */
    data class Group(val groupId: GroupId) : DeepLink

    /**
     * Opens the Messages destination with no conversation selected. Used by Android's
     * new-message group summary, which spans several conversations and so has no single
     * right one to open — the messages counterpart of [MyPosts].
     */
    data object Messages : DeepLink

    /**
     * Opens a group chat room, from a chat line notification (chat-7c).
     *
     * Both ids travel: [chatId] names the room, and [groupId] gives the group the room
     * belongs to, which the chat screen needs (`Screen.Chat(group, chatId)`). `FeedScreen`
     * resolves the group against the groups the feed has loaded and drops the link if the
     * user has left that group, as for [Group].
     *
     * Android's chat notifications (chat-7e) carry both ids as intent extras
     * ([NotificationPayloadKeys.CHAT_ID] and [NotificationPayloadKeys.GROUP_ID]); iOS (chat-7f)
     * carries them as strings in the notification's `userInfo` ([NotificationPayload.chatLine]).
     */
    data class Chat(val chatId: Long, val groupId: GroupId) : DeepLink
}
