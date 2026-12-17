package com.myhobbyislearning.fibersocial.app

/**
 * The launch-time warning for blank Ravelry credentials, or `null` when both are set.
 * Builds without injected credentials fail token exchange with an opaque invalid_client;
 * this names the real cause.
 */
internal fun missingCredentialsWarning(clientId: String, clientSecret: String): String? {
    val missing = listOfNotNull(
        "RAVELRY_CLIENT_ID".takeIf { clientId.isBlank() },
        "RAVELRY_CLIENT_SECRET".takeIf { clientSecret.isBlank() },
    )
    if (missing.isEmpty()) return null
    return "WARNING — ${missing.joinToString(" and ")} " +
        "${if (missing.size == 1) "is" else "are"} blank. OAuth login will " +
        "fail with invalid_client. Set them in Config.local.xcconfig " +
        "(see src/platform/ios/README.md) and rebuild."
}
