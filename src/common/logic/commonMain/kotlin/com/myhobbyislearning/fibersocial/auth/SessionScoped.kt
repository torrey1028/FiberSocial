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
 * A persisted store that holds data of the logged-in account (not a device setting).
 * [clearAccountData] removes that data from disk and from any in-memory copy.
 */
interface AccountDataStore {
    suspend fun clearAccountData()
}
