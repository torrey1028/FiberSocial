package com.myhobbyislearning.fibersocial.feed

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.UserSearchResult
import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlin.time.Instant

/**
 * One pushed destination of [FeedScreen], with the arguments it needs to draw itself.
 *
 * The feed home (the drawer, the group feed, My Posts and Messages) is the stack's root and
 * is not a [Screen]: an empty [ScreenStack] means "show the home". The profile, the project
 * page, the group preview and the open message thread stay owned by their view models, which
 * outlive a recreation on their own; [layer] says where each of them sits among these.
 *
 * Every subclass must also be handled in [ScreenStack.Companion.saver].
 */
sealed interface Screen {
    /** Where the screen sits in the z-order. A higher layer draws over a lower one. */
    val layer: Int

    data object Feedback : Screen { override val layer get() = LAYER_SETTINGS_CHILD }
    data class DeleteAccount(val url: String, val username: Username?) : Screen {
        override val layer get() = LAYER_SETTINGS_CHILD
    }
    data object About : Screen { override val layer get() = LAYER_SETTINGS_CHILD }
    data object BlockedUsers : Screen { override val layer get() = LAYER_SETTINGS_CHILD }
    data object Settings : Screen { override val layer get() = LAYER_SETTINGS }

    /** The message composer. [lockedRecipient] is set when it opens from a profile. */
    data class NewMessage(val lockedRecipient: UserSearchResult?) : Screen {
        override val layer get() = LAYER_COMPOSER
    }
    /** The composer in reply to the thread with root id [rootId]. */
    data class ReplyMessage(val rootId: Long) : Screen { override val layer get() = LAYER_COMPOSER }

    data class Topic(val item: FeedItem) : Screen { override val layer get() = LAYER_TOPIC }
    data object GroupSearch : Screen { override val layer get() = LAYER_BROWSE }
    data object NewTopic : Screen { override val layer get() = LAYER_BROWSE }
    data class EventDetail(val permalink: String) : Screen { override val layer get() = LAYER_EVENT_DETAIL }
    data class NewEvent(val group: Group) : Screen { override val layer get() = LAYER_NEW_EVENT }
    data class Events(val group: Group) : Screen { override val layer get() = LAYER_EVENTS }

    /** The read-only chat of [group], room [chatId] (from the group page). */
    data class Chat(val group: Group, val chatId: Long) : Screen { override val layer get() = LAYER_CHAT }

    companion object {
        // The old early-return order of FeedScreen, top first. The view model overlays
        // use the two shared layers below: an open thread sits under the composer and over
        // a topic, and a group preview sits under a topic and over the group browser.
        const val LAYER_SETTINGS_CHILD = 100
        const val LAYER_SETTINGS = 90
        const val LAYER_COMPOSER = 80
        const val LAYER_THREAD = 70
        const val LAYER_TOPIC = 60
        const val LAYER_PREVIEW = 50
        const val LAYER_BROWSE = 40
        const val LAYER_EVENT_DETAIL = 30
        const val LAYER_NEW_EVENT = 20
        const val LAYER_CHAT = 12
        const val LAYER_EVENTS = 10
    }
}

/**
 * The back stack of pushed [Screen]s over the feed home. Back removes the screen that
 * closes, with [remove] (a close callback may fire after another push, so it is not a plain
 * pop); with the stack empty, Back is the home's own business (see [backGoesToDefault]).
 *
 * Backed by one snapshot state value, so reads recompose and a recreation can save it with
 * [saver].
 */
class ScreenStack(initial: List<Screen> = emptyList()) {
    private var screens by mutableStateOf(initial)

    /** The stack, bottom first. */
    val entries: List<Screen> get() = screens

    /** The screen that is on top, or null when the home shows. */
    val top: Screen? get() = screens.lastOrNull()

    operator fun contains(screen: Screen): Boolean = screen in screens

    /** Pushes [screen]. A repeat of the top screen (a double tap) is ignored. */
    fun push(screen: Screen) {
        if (screens.lastOrNull() != screen) screens = screens + screen
    }

    /** Removes the last occurrence of [screen] wherever it sits: a close callback may fire after another push. */
    fun remove(screen: Screen) {
        val index = screens.lastIndexOf(screen)
        if (index >= 0) screens = screens.toMutableList().also { it.removeAt(index) }
    }

    /**
     * Puts [screen] under the first screen that draws over it (a higher [Screen.layer]),
     * or on top when there is none. A screen opened while a link waited keeps its place.
     */
    fun pushBelowHigher(screen: Screen) {
        if (screen in screens) return
        val index = screens.indexOfFirst { it.layer > screen.layer }
        screens = if (index >= 0) screens.toMutableList().also { it.add(index, screen) } else screens + screen
    }

    /** Removes every screen that matches [predicate]. */
    fun removeAll(predicate: (Screen) -> Boolean) {
        if (screens.any(predicate)) screens = screens.filterNot(predicate)
    }

    /** Swaps [old] for [new] in place. Does nothing when [old] is not on the stack. */
    fun replace(old: Screen, new: Screen) {
        val index = screens.lastIndexOf(old)
        if (index >= 0) screens = screens.toMutableList().also { it[index] = new }
    }

    /** Puts [screen] right under [above], so Back from [above] lands on it. Does nothing when [above] is not on the stack. */
    fun insertBelow(above: Screen, screen: Screen) {
        val index = screens.lastIndexOf(above)
        if (index >= 0) screens = screens.toMutableList().also { it.add(index, screen) }
    }

    /** Pops back to the home. */
    fun clear() {
        if (screens.isNotEmpty()) screens = emptyList()
    }

    companion object {
        /** Saves the stack as plain lists, so it survives rotation and process recreation. */
        val saver: Saver<ScreenStack, Any> = Saver(
            save = { stack -> stack.entries.map(::encode) },
            restore = { saved ->
                @Suppress("UNCHECKED_CAST")
                ScreenStack((saved as List<List<Any?>>).mapNotNull(::decode))
            },
        )
    }
}

/** The stack of the current composition, saved across recreation. */
@Composable
fun rememberScreenStack(): ScreenStack = rememberSaveable(saver = ScreenStack.saver) { ScreenStack() }

private fun encode(screen: Screen): List<Any?> = when (screen) {
    Screen.Feedback -> listOf("feedback")
    is Screen.DeleteAccount -> listOf("delete", screen.url, screen.username?.value)
    Screen.About -> listOf("about")
    Screen.BlockedUsers -> listOf("blocked")
    Screen.Settings -> listOf("settings")
    is Screen.NewMessage -> listOf("newMessage", screen.lockedRecipient?.let(::encodeRecipient))
    is Screen.ReplyMessage -> listOf("reply", screen.rootId)
    is Screen.Topic -> listOf("topic", encodeItem(screen.item))
    Screen.GroupSearch -> listOf("groupSearch")
    Screen.NewTopic -> listOf("newTopic")
    is Screen.EventDetail -> listOf("eventDetail", screen.permalink)
    is Screen.NewEvent -> listOf("newEvent", encodeGroup(screen.group))
    is Screen.Events -> listOf("events", encodeGroup(screen.group))
    is Screen.Chat -> listOf("chat", encodeGroup(screen.group), screen.chatId)
}

/**
 * Null for an entry this build can't read, so one bad entry drops itself and not the whole
 * stack. An entry is unreadable only across a change of the saved format. Back then skips
 * the dropped screen and lands on the one below it.
 */
@Suppress("UNCHECKED_CAST")
private fun decode(saved: List<Any?>): Screen? = runCatching {
    when (saved[0] as String) {
        "feedback" -> Screen.Feedback
        "delete" -> Screen.DeleteAccount(saved[1] as String, (saved[2] as String?)?.let(::Username))
        "about" -> Screen.About
        "blocked" -> Screen.BlockedUsers
        "settings" -> Screen.Settings
        "newMessage" -> Screen.NewMessage((saved[1] as List<Any?>?)?.let(::decodeRecipient))
        "reply" -> Screen.ReplyMessage((saved[1] as Number).toLong())
        "topic" -> Screen.Topic(decodeItem(saved[1] as List<Any?>))
        "groupSearch" -> Screen.GroupSearch
        "newTopic" -> Screen.NewTopic
        "eventDetail" -> Screen.EventDetail(saved[1] as String)
        "newEvent" -> Screen.NewEvent(decodeGroup(saved[1] as List<Any?>))
        "events" -> Screen.Events(decodeGroup(saved[1] as List<Any?>))
        "chat" -> Screen.Chat(decodeGroup(saved[1] as List<Any?>), (saved[2] as Number).toLong())
        else -> null
    }
}.getOrNull()

private fun encodeGroup(g: Group): List<Any?> =
    listOf(g.id.value, g.name, g.permalink, g.forumId.value, g.badgeUrl, g.shortDescription)

private fun decodeGroup(s: List<Any?>) = Group(
    id = GroupId((s[0] as Number).toLong()),
    name = s[1] as String,
    permalink = s[2] as String,
    forumId = ForumId((s[3] as Number).toLong()),
    badgeUrl = s[4] as String?,
    shortDescription = s[5] as String?,
)

private fun encodeRecipient(r: UserSearchResult): List<Any?> = listOf(r.id, r.username.value, r.displayName, r.avatarUrl)

private fun decodeRecipient(s: List<Any?>) = UserSearchResult(
    id = (s[0] as Number?)?.toLong(),
    username = Username(s[1] as String),
    displayName = s[2] as String,
    avatarUrl = s[3] as String?,
)

private fun encodeItem(i: FeedItem): List<Any?> = listOf(
    i.id.value, i.groupId.value, i.groupName, i.lastPostAt?.toEpochMilliseconds(),
    listOf(i.author.username.value, i.author.avatarUrl, i.author.id),
    i.title, i.bodySummary, i.bodySummaryHtml, i.postCount, i.unreadCount,
    i.firstUnreadPostNumber, i.sticky, i.createdAt?.toEpochMilliseconds(),
    i.startedLabel, i.lastPostLabel,
)

@Suppress("UNCHECKED_CAST")
private fun decodeItem(s: List<Any?>): FeedItem {
    val author = s[4] as List<Any?>
    return FeedItem(
        id = TopicId((s[0] as Number).toLong()),
        groupId = GroupId((s[1] as Number).toLong()),
        groupName = s[2] as String,
        lastPostAt = (s[3] as Number?)?.let { Instant.fromEpochMilliseconds(it.toLong()) },
        author = RavelryUser(
            username = Username(author[0] as String),
            avatarUrl = author[1] as String?,
            id = (author[2] as Number?)?.toLong(),
        ),
        title = s[5] as String,
        bodySummary = s[6] as String,
        bodySummaryHtml = s[7] as String,
        postCount = (s[8] as Number).toInt(),
        unreadCount = (s[9] as Number).toInt(),
        firstUnreadPostNumber = (s[10] as Number?)?.toInt(),
        sticky = s[11] as Boolean,
        createdAt = (s[12] as Number?)?.let { Instant.fromEpochMilliseconds(it.toLong()) },
        startedLabel = s.getOrNull(13) as String? ?: "",
        lastPostLabel = s.getOrNull(14) as String? ?: "",
    )
}
