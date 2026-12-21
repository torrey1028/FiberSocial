package com.myhobbyislearning.fibersocial.moderation

import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.Username
import io.ktor.http.encodeURLParameter

/**
 * Where every "contact the developer" mailto in the app is addressed — the report-post
 * and block-user drafts below, and the About screen's child-safety report.
 */
private const val DEVELOPER_EMAIL = "myhobbyislearning@gmail.com"

/**
 * Builds the pre-addressed "report to app developer" mailto URI for [post] in [topic]
 * (issue #409's secondary reporting channel — the same private-mailto mechanism as
 * [com.myhobbyislearning.fibersocial.about.AboutScreen]'s onReportChildSafetyConcern,
 * wired the same way in [com.myhobbyislearning.fibersocial.feed.FeedScreen] rather than
 * triggering any network call itself).
 *
 * Neither [FeedItem] nor [Post] carries a Ravelry permalink of its own, so [groupPermalink]
 * (resolved from whichever groups the feed already has loaded) is best-effort: when it's
 * known, the body includes a real `www.ravelry.com/discuss/{group}/{topicId}` link
 * (matching the URL shape `EventPageParser` scrapes back out of similar links elsewhere);
 * when it's null, the body still identifies the post by group name, topic title, and post
 * ID/author so the report is still actionable without one.
 */
internal fun reportPostEmailUri(topic: FeedItem, post: Post, groupPermalink: String?): String {
    val subject = "FiberSocial post report: ${topic.title}".encodeURLParameter()
    val link = groupPermalink?.let { "https://www.ravelry.com/discuss/$it/${topic.id}" }
    val body = listOfNotNull(
        "Please describe what's objectionable about this post.",
        "",
        "Group: ${topic.groupName}",
        "Topic: ${topic.title}",
        link?.let { "Topic link: $it" },
        "Post author: ${post.user?.username ?: "unknown"}",
        "Post ID: ${post.id}",
    ).joinToString("\n").encodeURLParameter()
    return "mailto:$DEVELOPER_EMAIL?subject=$subject&body=$body"
}

/**
 * Builds the pre-addressed "notify the developer" mailto URI for blocking [username]
 * (issue #410's developer-notification step — the same drafts-only mechanism as
 * [reportPostEmailUri] and [com.myhobbyislearning.fibersocial.about.AboutScreen]'s
 * child-safety report). Never auto-sent: this only builds the URI, the caller opens it,
 * and the user still has to tap send themself, keeping the About screen's "nothing you do
 * in FiberSocial is sent to the developer" statement true.
 *
 * @param topic The topic the block was initiated from, if any (null when blocked from the
 *   profile screen rather than a post's overflow menu). Mirrors [reportPostEmailUri]'s
 *   best-effort context: identifying details when known, a plain block notice otherwise.
 * @param post The specific post that prompted the block, if any.
 * @param groupPermalink Same best-effort permalink [reportPostEmailUri] resolves, for a
 *   real topic link when [topic] is supplied and the group is known.
 */
internal fun blockUserEmailUri(
    username: Username,
    topic: FeedItem? = null,
    post: Post? = null,
    groupPermalink: String? = null,
): String {
    val subject = "FiberSocial user block: $username".encodeURLParameter()
    val link = if (topic != null && groupPermalink != null) {
        "https://www.ravelry.com/discuss/$groupPermalink/${topic.id}"
    } else {
        null
    }
    val body = listOfNotNull(
        "Please describe why you blocked this user, if you'd like to.",
        "",
        "Blocked user: @$username",
        topic?.let { "Topic: ${it.title}" },
        link?.let { "Topic link: $it" },
        post?.let { "Post ID: ${it.id}" },
    ).joinToString("\n").encodeURLParameter()
    return "mailto:$DEVELOPER_EMAIL?subject=$subject&body=$body"
}

/**
 * The About screen's private child-safety report mailto, addressed to [DEVELOPER_EMAIL].
 */
internal const val CHILD_SAFETY_REPORT_EMAIL_URI = "mailto:$DEVELOPER_EMAIL" +
    "?subject=FiberSocial%20child%20safety%20concern" +
    "&body=Please%20describe%20what%20you%20observed%2C%20including%20a%20" +
    "Ravelry%20username%2C%20group%2C%20or%20topic%20link%20if%20possible."
