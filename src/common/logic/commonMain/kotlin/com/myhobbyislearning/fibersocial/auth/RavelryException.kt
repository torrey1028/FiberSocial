package com.myhobbyislearning.fibersocial.auth

/**
 * The one family of exceptions that the Ravelry client throws for a failed request.
 * Callers can catch this type to handle every Ravelry failure, or catch a subclass to
 * handle one cause.
 *
 * A 403 is never [SessionExpiredException]. See [ForbiddenException].
 */
sealed class RavelryException(message: String) : Exception(message)

/**
 * The session is over and only a new login can fix it. The client throws it for a 401 that
 * a refresh did not fix, for an invalid OAuth token, and when the stored token or session
 * cookie is missing.
 */
class SessionExpiredException(message: String) : RavelryException(message)

/**
 * Ravelry answered with a status that is not a success and not an auth failure.
 *
 * The message has no status digits and no path, because the UI shows it and some screens
 * look for "401" or "403" in error text. Use [status] and [path] for logs.
 *
 * @property status The HTTP status code of the response.
 * @property path The request path. Only usernames are redacted; topic, message and comment ids stay.
 * It is for debug logs. Never log it in a release build, and never show it to users.
 */
class HttpException(
    val status: Int,
    val path: String,
) : RavelryException("Ravelry could not complete the request. Try again later.")

/**
 * Ravelry answered 429: too many requests. The request may work later, so the UI
 * offers a retry, and it is never a "not found" or an empty result.
 *
 * The message has no status digits (see [HttpException]).
 *
 * @property retryAfterMs How long Ravelry asked the client to wait (the `Retry-After` header),
 * or `null` when the header is missing or cannot be read.
 */
class RateLimitedException(
    val retryAfterMs: Long?,
) : RavelryException("Ravelry is busy. Try again in a moment.")

/**
 * Ravelry answered with a success status, but the body does not have the expected shape.
 * The message is safe to show to users.
 */
class UnexpectedResponseException(message: String) : RavelryException(message)
