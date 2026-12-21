package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.AccountDataStore
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true }

/**
 * [KeyValueStore]-backed [GroupOrderStore]: one JSON blob with a decode fallback. Android opens it on
 * the `SharedPreferences` file of the same name and key as its former SharedPreferences-direct
 * store, so the data already on disk reads back unchanged. iOS opens it on `NSUserDefaults`.
 */
class KeyValueGroupOrderStore(private val store: KeyValueStore) : GroupOrderStore, AccountDataStore {

    override suspend fun load(): List<GroupId>? {
        val raw = store.getString(KEY) ?: return null
        return runCatching { json.decodeFromString<List<GroupId>>(raw) }.getOrNull()
    }

    override suspend fun save(order: List<GroupId>) {
        store.putString(KEY, json.encodeToString(order))
    }

    override suspend fun clearAccountData() {
        store.remove(KEY)
    }

    private companion object {
        const val KEY = "order"
    }
}
