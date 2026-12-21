package com.myhobbyislearning.fibersocial.auth

/**
 * Thrown when Ravelry returns 403 Forbidden for an authenticated API request: the
 * credentials are valid but lack permission for the attempted action (e.g. a missing
 * OAuth scope or a moderator-only operation). Unlike [SessionExpiredException],
 * re-authenticating cannot fix this, so callers must surface an actionable error
 * instead of bouncing the user to login.
 */
open class ForbiddenException(
    message: String,
    /** Start of Ravelry's response body, kept so callers can tell causes apart. Never shown to users. */
    val responseBody: String? = null,
) : RavelryException(message)

/**
 * A message read was refused because the token lacks the `message-read` scope (#396).
 * It is a [ForbiddenException], so it is never session expiry (#82). A refresh cannot fix
 * it, because Ravelry fixes the scopes of a token when it issues the token. Only a new
 * sign-in can fix it. The message is copy the user can act on.
 */
class MessageReadScopeRequiredException(message: String) : ForbiddenException(message)
