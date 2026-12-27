package com.myhobbyislearning.fibersocial.net

private val USER_PATH = Regex("^/(people|projects)/[^/]+")
private val GROUP_PATH = Regex("^/groups/(?!search\\.json(?:/|$)|browse(?:/|$))[^/]+")
private val BROWSE_PERMALINK = Regex("^/groups/browse/activity/[^/]+")
private val EVENT_PATH = Regex("^/events/(?!saved(?:/|$)|new(?:/|$))[^/]+")

/**
 * Replaces the parts of a path that name a person or a group, so a log line never carries
 * them: the user name in `/people/<name>/...` and `/projects/<name>/...`, the group permalink
 * in `/groups/<permalink>/...` and `/groups/browse/activity/<permalink>`, and the event
 * permalink in `/events/<permalink>/...`. The fixed shapes `/groups/search.json`,
 * `/groups/browse/...`, `/events/saved` and `/events/new` stay readable.
 */
internal fun redactedPath(path: String): String =
    path.replace(USER_PATH) { "/${it.groupValues[1]}/<user>" }
        .replace(BROWSE_PERMALINK, "/groups/browse/activity/<group>")
        .replace(GROUP_PATH, "/groups/<group>")
        .replace(EVENT_PATH, "/events/<event>")
