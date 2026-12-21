package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.AccountDataStore
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true }

/**
 * [KeyValueStore]-backed [GroupLastViewedStore]: one JSON blob with a decode fallback. Android opens it on
 * the `SharedPreferences` file of the same name and key as its former SharedPreferences-direct
 * store, so the data already on disk reads back unchanged. iOS opens it on `NSUserDefaults`.
 */
class KeyValueGroupLastViewedStore(private val store: KeyValueStore) : GroupLastViewedStore, AccountDataStore {

    override suspend fun load(): Map<GroupId, Long>? {
        val raw = store.getString(KEY) ?: return null
        return runCatching { json.decodeFromString<Map<GroupId, Long>>(raw) }.getOrNull()
    }

    override suspend fun save(lastViewed: Map<GroupId, Long>) {
        store.putString(KEY, json.encodeToString(lastViewed))
    }

    override suspend fun clearAccountData() {
        store.remove(KEY)
    }

    private companion object {
        const val KEY = "last_viewed"
    }
}
