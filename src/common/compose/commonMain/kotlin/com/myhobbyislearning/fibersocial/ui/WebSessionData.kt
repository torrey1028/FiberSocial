package com.myhobbyislearning.fibersocial.ui

/**
 * Removes the cookies and the other data that the web views of the app keep: the Ravelry
 * session of the previous account. Call it when the user logs out or the session expires.
 *
 * Android has one app-wide cookie jar. iOS keeps a cookie jar in the default (persistent)
 * website data store, where [PlatformWebView] puts the captured session cookies.
 */
expect suspend fun clearWebSessionData()
