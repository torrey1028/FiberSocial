package com.myhobbyislearning.fibersocial.storage

import com.myhobbyislearning.fibersocial.debug.DebugLog
import com.myhobbyislearning.fibersocial.debug.describeException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

private val defaultJson = Json { ignoreUnknownKeys = true }

/**
 * Persists one JSON-serialized value under [key] in a [KeyValueStore]. Missing or corrupt
 * stored data falls back to `null` from [load] rather than throwing — the store classes
 * built on this decide their own default from there.
 */
class JsonKeyValueEntry<T>(
    private val store: KeyValueStore,
    private val key: String,
    private val serializer: KSerializer<T>,
    private val json: Json = defaultJson,
) {
    suspend fun load(): T? {
        val raw = store.getString(key) ?: return null
        return try {
            json.decodeFromString(serializer, raw)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Log the key and the failure, never the stored value (it may hold a token).
            DebugLog.log("Stored value for \"$key\" is unreadable, treating it as absent: ${describeException(e)}")
            null
        }
    }

    suspend fun save(value: T) {
        store.putString(key, json.encodeToString(serializer, value))
    }

    suspend fun clear() {
        store.remove(key)
    }
}
