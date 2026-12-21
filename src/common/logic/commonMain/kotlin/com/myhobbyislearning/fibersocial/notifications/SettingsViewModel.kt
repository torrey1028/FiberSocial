package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.LastDestination
import com.myhobbyislearning.fibersocial.feed.LastDestinationStore
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.storage.launchDurable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Owns the writes of the app settings that the feed screen used to launch from composition:
 * the notification settings, the per-group subscription and the Messages leg of the last
 * destination.
 *
 * [scope] must be an app-lifetime scope (the one the other view models of the app use), not a
 * composition scope. Each write also runs under [launchDurable], so a write that has started
 * finishes even when [scope] is cancelled at that moment. Together they keep a write alive
 * when the user leaves the screen that started it.
 *
 * A store that is null (previews and tests) turns its writes into no-ops.
 */
class SettingsViewModel(
    private val scope: CoroutineScope,
    private val notificationSettingsStore: NotificationSettingsStore? = null,
    private val subscribedGroupsStore: SubscribedGroupsStore? = null,
    private val lastDestinationStore: LastDestinationStore? = null,
) {
    private val _settings = MutableStateFlow<NotificationSettings?>(null)

    /**
     * The notification settings, or null while they load. Once loaded, this in-memory value is
     * the truth: the app is the only writer of the store, so it is never read again.
     */
    val settings: StateFlow<NotificationSettings?> = _settings.asStateFlow()

    /**
     * Loads the settings once. A later call does nothing, so it cannot replace a value that
     * the user changed and that is still being saved. A cancelled read leaves the value null,
     * and the next call tries again.
     */
    suspend fun load() {
        if (_settings.value == null) {
            notificationSettingsStore?.let { _settings.value = it.load() }
        }
    }

    /**
     * Applies [transform] to the settings at once, then saves the result. Does nothing while
     * the settings are still loading. The whole object is saved, so one changed toggle cannot
     * overwrite the other fields.
     *
     * [transform] must be pure: it may run more than once when two updates race.
     */
    fun update(transform: (NotificationSettings) -> NotificationSettings) {
        var applied: NotificationSettings? = null
        _settings.update { current ->
            val next = current?.let(transform)
            applied = next
            next ?: current
        }
        val updated = applied ?: return
        scope.launchDurable { notificationSettingsStore?.save(updated) }
    }

    /** Subscribes to or unsubscribes from the notifications of group [groupId]. */
    fun setSubscribed(groupId: GroupId, subscribe: Boolean) {
        val store = subscribedGroupsStore ?: return
        scope.launchDurable { store.setSubscribed(groupId, subscribe) }
    }

    /** Saves [destination] as the last viewed feed destination. */
    fun saveLastDestination(destination: LastDestination) {
        val store = lastDestinationStore ?: return
        scope.launchDurable { store.save(destination) }
    }
}
