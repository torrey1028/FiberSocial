package com.myhobbyislearning.fibersocial.groups

import com.myhobbyislearning.fibersocial.auth.AccountDataStore
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.storage.JsonKeyValueEntry
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * One entry of the saved group map: the [group] as a search returned it, and the time ([checkedAtMs],
 * epoch milliseconds) the entry was last confirmed or its refresh was last tried. The id and the
 * forum id of a group never change. The name and the badge can, so [GroupsApi] refreshes the entry
 * with the oldest [checkedAtMs] on each resolution of the account's own memberships.
 */
@Serializable
data class SavedGroup(val group: Group, val checkedAtMs: Long)

/**
 * The saved group map: group permalink to [SavedGroup]. It is the same for every account (a
 * group is the same group whoever is a member), so it is not cleared on sign-out. Which groups an
 * account belongs to is [GroupMembershipsStore].
 */
interface GroupMapStore {
    /** The saved map. Empty when nothing was saved, or the saved value cannot be read. */
    suspend fun load(): Map<String, SavedGroup>

    suspend fun save(map: Map<String, SavedGroup>)
}

/**
 * The permalinks of the groups the signed-in account belongs to, as the last read of the
 * memberships page listed them. A group leaves this list only when that page no longer lists it.
 */
interface GroupMembershipsStore {
    /** The saved permalinks, or `null` when nothing was saved or the saved value cannot be read. */
    suspend fun load(): List<String>?

    suspend fun save(permalinks: List<String>)
}

/** [KeyValueStore]-backed [GroupMapStore]: one JSON blob; an unreadable value reads as empty. */
class KeyValueGroupMapStore(store: KeyValueStore) : GroupMapStore {
    private val entry = JsonKeyValueEntry(
        store,
        KEY,
        MapSerializer(String.serializer(), SavedGroup.serializer()),
    )

    override suspend fun load(): Map<String, SavedGroup> = entry.load() ?: emptyMap()

    override suspend fun save(map: Map<String, SavedGroup>) = entry.save(map)

    private companion object {
        const val KEY = "map"
    }
}

/**
 * [KeyValueStore]-backed [GroupMembershipsStore]: one JSON blob; an unreadable value reads as
 * `null`. Open it on an account-keyed store, so each account has its own list.
 */
class KeyValueGroupMembershipsStore(store: KeyValueStore) : GroupMembershipsStore, AccountDataStore {
    private val entry = JsonKeyValueEntry(store, KEY, ListSerializer(String.serializer()))

    override suspend fun load(): List<String>? = entry.load()

    override suspend fun save(permalinks: List<String>) = entry.save(permalinks)

    override suspend fun clearAccountData() = entry.clear()

    private companion object {
        const val KEY = "permalinks"
    }
}
