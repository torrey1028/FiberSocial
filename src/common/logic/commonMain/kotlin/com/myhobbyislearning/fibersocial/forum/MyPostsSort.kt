package com.myhobbyislearning.fibersocial.forum

/**
 * The orders Ravelry's `forums/filtered_topics` list offers for My Posts (issue #779). The
 * [id] is what the app saves, so it stays the same when a label changes. [param] is the
 * `sort` value sent to Ravelry.
 *
 * Ravelry defines `replied` and `started` as "time since", so the bare spelling is newest
 * first and a trailing `_` reverses it to oldest first. This is the reverse of
 * `messages/list`, where bare `time` is oldest first.
 */
enum class MyPostsSort(val id: String, val param: String) {
    /** Newest reply first. This is the order the app always used, so it is the default. */
    LAST_ACTIVITY("last_activity", "replied"),

    /** Newest topic first, by the date of the original post. */
    STARTED_NEWEST("started", "started"),

    /** Oldest topic first, by the date of the original post. */
    STARTED_OLDEST("started_oldest", "started_"),
    ;

    companion object {
        val DEFAULT = LAST_ACTIVITY

        /** The sort that has [id]. A missing id, or one that no sort has, gives [DEFAULT]. */
        fun fromId(id: String?): MyPostsSort = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}
