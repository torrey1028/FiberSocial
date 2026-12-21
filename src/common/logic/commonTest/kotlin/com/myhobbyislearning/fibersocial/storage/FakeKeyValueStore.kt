package com.myhobbyislearning.fibersocial.storage

/** In-memory [KeyValueStore] for tests. */
class FakeKeyValueStore(initial: Map<String, String> = emptyMap()) : KeyValueStore {
    private val values = initial.toMutableMap()

    override suspend fun getString(key: String): String? = values[key]

    override suspend fun putString(key: String, value: String) {
        values[key] = value
    }

    override suspend fun remove(key: String) {
        values.remove(key)
    }

    /** The keys that hold a value, for tests that check what a store wrote. */
    fun keysOrEmpty(): Set<String> = values.keys.toSet()
}
