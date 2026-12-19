package com.myhobbyislearning.fibersocial.auth

import kotlinx.serialization.Serializable

/**
 * Credentials stored after a successful OAuth login.
 *
 * @property accessToken Bearer token for Ravelry API calls.
 * @property refreshToken Opaque token used to obtain a new [accessToken] when it expires.
 *   May be empty if Ravelry omits it in the token response.
 * @property expiresAt Expiry time as epoch milliseconds.
 * @property sessionCookie Full cookie string for `www.ravelry.com`, captured during
 *   WebView OAuth. Required for HTML scraping of pages not exposed by the API
 *   (e.g. group membership lists).
 * @property requestedScope The OAuth scope the login asked for ([RavelryAuthManager.SCOPE] at
 *   login time). `null` for a login made by a version before this field existed: Ravelry fixes
 *   a token's scopes at login, so such a login may lack a scope added later (`message-write`,
 *   issue #392). It lives in the token record, so it is written on every login, survives the
 *   storage migration (which copies the record as it is), and a refresh keeps it.
 */
@Serializable
data class AuthToken(
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long,
    val sessionCookie: String? = null,
    val requestedScope: String? = null,
) {
    /** `true` for a login made before the scope was recorded, so it may lack `message-write`. */
    val predatesMessageScope: Boolean get() = requestedScope == null
}
