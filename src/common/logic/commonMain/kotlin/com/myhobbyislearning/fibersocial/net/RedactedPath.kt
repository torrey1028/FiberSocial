package com.myhobbyislearning.fibersocial.net

/**
 * Replaces the username in a `/people/<name>/...` or `/projects/<name>/...` path so a log
 * line never carries it.
 */
internal fun redactedPath(path: String): String =
    path.replace(Regex("^/people/[^/]+"), "/people/<user>")
        .replace(Regex("^/projects/[^/]+"), "/projects/<user>")
