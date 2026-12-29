package com.myhobbyislearning.fibersocial.auth

import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Which Ravelry account the settings on this device belong to right now (queue item 8).
 *
 * Every setting of the signed-in user is stored once for each account, under the key
 * `acct:<account>:<name>` (see [keyed]). Two people can share one device: a sign-out keeps
 * every account's settings on disk and only [detach]es the active account. The next login
 * [select]s its own account and sees its own settings. A new account starts empty.
 *
 * The active account is kept on disk, in the device-wide [StoreNames.ACCOUNT_SETTINGS]
 * store, because the app and the background sync use separate instances of every store. While
 * no account is active, a [keyed] store reads nothing and drops every write, so a background
 * sync after a sign-out can never use the settings of the previous account.
 *
 * Device-wide settings are not keyed: the theme, the notification cadence and switches
 * (the user chose them for this phone, whoever is signed in) and the terms acceptance (it
 * is about this install). The token and the cookies are cleared on every sign-out.
 *
 * ### The one-time move
 * Before this version every setting was stored once for the device, under its plain key
 * (see [LEGACY_KEYS]). The first [select] gives them to that account and removes them. The
 * move is one-time and safe against an interruption:
 *  1. The account that receives them is written first, as [OWNER_KEY].
 *  2. Each value is copied to the account key, and only then removed from the plain key. A
 *     value that is already under the account key is not overwritten. A crash between the
 *     two steps leaves a copy and the original: the next run removes the original.
 *  3. [MIGRATED_KEY] is written last. Until then every [select] repeats the move, always
 *     for the account of [OWNER_KEY], also when another account logs in first.
 *
 * Nobody signed in at the update: the plain keys stay where they are until the next
 * account logs in, and that account gets them.
 */
class AccountSettings(private val open: (name: String) -> KeyValueStore) : AccountScopedStore {
    private val meta = open(StoreNames.ACCOUNT_SETTINGS)
    private val _selected = MutableStateFlow<String?>(null)

    /**
     * The account selected in this process, or null. It changes on [select] and [detach], so
     * a screen that holds a store with an in-memory copy can reload it. The disk is the truth
     * for the stores themselves: see [active].
     */
    val selected: StateFlow<String?> = _selected.asStateFlow()

    /** The account whose settings are active now, as stored on disk, or null when nobody is signed in. */
    suspend fun active(): String? = meta.getString(ACTIVE_KEY)

    /** [name] opened so that it reads and writes the settings of the [active] account only. */
    fun keyed(name: String): KeyValueStore = AccountKeyedKeyValueStore(open(name), ::active)

    /**
     * Like [keyed], but fixed to the account of [pin]: it does not read [active] on each call.
     * One sync cycle uses it, so a change of the active account in the middle of the cycle
     * cannot move the cycle's reads or writes to another account. The cycle sets [pin] to the
     * user of its token. While [pin] is empty the store reads nothing and drops writes.
     */
    fun keyed(name: String, pin: AccountPin): KeyValueStore =
        AccountKeyedKeyValueStore(open(name)) { pin.account }

    /**
     * Makes [accountKey] (`RavelryUser.accountKey`) the active account. Runs the one-time move
     * of the old settings first (see the class description). The caller selects the account
     * before it shows or uses any setting.
     *
     * Call it through [AccountSelection.selectIf]: a direct call is not refused after a sign-out.
     */
    suspend fun select(accountKey: String) {
        val account = accountKey.lowercase()
        mutex.withLock {
            moveLegacySettings(account)
            meta.putString(ACTIVE_KEY, account)
            _selected.value = account
        }
    }

    /** Sign-out: the settings of the account stay on disk, but nothing reads them any more. */
    override suspend fun detachAccount() {
        AccountSelection.endSession {
            mutex.withLock {
                meta.remove(ACTIVE_KEY)
                _selected.value = null
            }
        }
    }

    private suspend fun moveLegacySettings(candidate: String) {
        if (meta.getString(MIGRATED_KEY) != null) return
        val owner = meta.getString(OWNER_KEY) ?: candidate.also { meta.putString(OWNER_KEY, it) }
        for ((storeName, key) in LEGACY_KEYS) {
            val store = open(storeName)
            val value = store.getString(key) ?: continue
            val target = accountKey(owner, key)
            if (store.getString(target) == null) store.putString(target, value)
            store.remove(key)
        }
        meta.putString(MIGRATED_KEY, "1")
    }

    companion object {
        private const val ACTIVE_KEY = "active_account"
        private const val OWNER_KEY = "migration_owner"
        private const val MIGRATED_KEY = "migrated"
        private val mutex = Mutex()

        /** The stored key of [key] for [account]. */
        internal fun accountKey(account: String, key: String) = "acct:$account:$key"

        /**
         * Every setting that belongs to an account, as (store name, plain key). One entry for
         * each key an [AccountDataStore] writes. A test checks the list against the stores.
         * Stores that never wrote an unprefixed key (the joined chat room) are not listed:
         * there is nothing to move.
         */
        internal val LEGACY_KEYS: List<Pair<String, String>> = listOf(
            StoreNames.NOTIFICATION_STATE to "state",
            StoreNames.NOTIFICATION_STATE to "muted_topics",
            StoreNames.NOTIFICATION_STATE to "subscribed_groups",
            StoreNames.NOTIFICATION_STATE to "last_successful_sync_ms",
            StoreNames.LAST_DESTINATION to "last_destination",
            StoreNames.GROUP_ORDER to "order",
            StoreNames.GROUP_LAST_VIEWED to "last_viewed",
        )
    }
}

/** The account one sync cycle works for, set once the cycle knows the user of its token. */
class AccountPin {
    private val value = MutableStateFlow<String?>(null)

    /** The pinned account key (lower case), or null while the cycle has not resolved it. */
    val account: String? get() = value.value

    fun pin(accountKey: String) {
        value.value = accountKey.lowercase()
    }
}

/**
 * A [KeyValueStore] that reads and writes under the active account's keys. With no active
 * account it reads nothing and drops writes and removals.
 */
internal class AccountKeyedKeyValueStore(
    private val base: KeyValueStore,
    private val activeAccount: suspend () -> String?,
) : KeyValueStore {
    override suspend fun getString(key: String): String? =
        activeAccount()?.let { base.getString(AccountSettings.accountKey(it, key)) }

    override suspend fun putString(key: String, value: String) {
        activeAccount()?.let { base.putString(AccountSettings.accountKey(it, key), value) }
    }

    override suspend fun remove(key: String) {
        activeAccount()?.let { base.remove(AccountSettings.accountKey(it, key)) }
    }
}
