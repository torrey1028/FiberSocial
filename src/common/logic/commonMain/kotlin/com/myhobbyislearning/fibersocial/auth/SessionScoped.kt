package com.myhobbyislearning.fibersocial.auth

/**
 * Something that holds data that belongs to one logged-in account.
 *
 * [resetSession] must return the object to the state it has before any account logs in:
 * it must cancel work that is still running and clear everything the account loaded.
 * A different account can then log in without it seeing data of the previous account.
 * Device settings (theme, notification cadence) are not account data and stay.
 */
interface SessionScoped {
    fun resetSession()
}

/**
 * A persisted store that holds settings of the logged-in account (not a device setting).
 * It reads and writes the active account's keys (see [AccountSettings]). [clearAccountData]
 * removes the active account's data from disk and from any in-memory copy. A sign-out that
 * keeps the settings does not call it. "Sign out and erase settings" calls it before the
 * account is detached.
 */
interface AccountDataStore {
    suspend fun clearAccountData()
}

/**
 * A store that keeps the data of every account on disk, one list for each account, because
 * the data has no other copy (for example the blocked users: Ravelry has no API for them).
 * A logout does not delete it. [detachAccount] only makes the store forget which account is
 * logged in: it empties what is in memory, so the next account cannot see it.
 * [eraseActiveAccount] is for "Sign out and erase settings": it deletes the data of the
 * account that is active now, and only that one. It runs before [detachAccount].
 */
interface AccountScopedStore {
    suspend fun detachAccount()

    suspend fun eraseActiveAccount() {}
}
