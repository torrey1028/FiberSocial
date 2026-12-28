package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.storage.JsonKeyValueEntry
import com.myhobbyislearning.fibersocial.storage.KeyValueStore

/**
 * [TokenStorage] backed by a [KeyValueStore]. Callers should pass a store backed by
 * secure storage (e.g. the Android Keystore-backed store on Android, Keychain on iOS) since
 * this persists OAuth credentials.
 *
 * Reads and writes go through [holder] (the process-wide [TokenHolder] by default), so the
 * token is decrypted from [store] once and not on every request.
 */
class KeyValueTokenStorage(
    store: KeyValueStore,
    private val holder: TokenHolder = TokenHolder.process,
) : TokenStorage {
    private val entry = JsonKeyValueEntry(store, KEY, AuthToken.serializer())

    override suspend fun save(token: AuthToken) = holder.save(token) { entry.save(token) }

    override suspend fun load(): AuthToken? = holder.load { entry.load() }

    override suspend fun clear() = holder.clear { entry.clear() }

    private companion object {
        const val KEY = "token"
    }
}
