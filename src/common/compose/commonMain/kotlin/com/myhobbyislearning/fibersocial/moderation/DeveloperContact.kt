package com.myhobbyislearning.fibersocial.moderation

import com.myhobbyislearning.fibersocial.chat.ChatMessage
import com.myhobbyislearning.fibersocial.chat.displayTime
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.messages.Message
import com.myhobbyislearning.fibersocial.messages.NO_SUBJECT_LABEL
import io.ktor.http.encodeURLParameter
import kotlinx.datetime.TimeZone

/**
 * Where every "contact the developer" mailto in the app is addressed — the report-post,
 * report-message and block-user drafts below, and the About screen's child-safety report.
 */
private const val DEVELOPER_EMAIL = "myhobbyislearning@gmail.com"

/**
 * A mailto URI to [DEVELOPER_EMAIL] with [subject] and the [bodyLines] joined by newlines,
 * both URL-encoded. Every draft below is built here, so they share one encoding.
 */
private fun developerMailto(subject: String, bodyLines: List<String>): String {
    val body = bodyLines.joinToString("\n").encodeURLParameter()
    return "mailto:$DEVELOPER_EMAIL?subject=${subject.encodeURLParameter()}&body=$body"
}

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
    val link = groupPermalink?.let { "https://www.ravelry.com/discuss/$it/${topic.id}" }
    return developerMailto(
        subject = "FiberSocial post report: ${topic.title}",
        bodyLines = listOfNotNull(
            "Please describe what's objectionable about this post.",
            "",
            "Group: ${topic.groupName}",
            "Topic: ${topic.title}",
            link?.let { "Topic link: $it" },
            "Post author: ${post.user?.username ?: "unknown"}",
            "Post ID: ${post.id}",
        ),
    )
}

/**
 * Builds the pre-addressed "report to app developer" mailto URI for the private [message]
 * from [sender] — the message counterpart of [reportPostEmailUri], with the same
 * drafts-only mechanism: the caller opens it and the user still has to send it themself.
 *
 * The draft identifies the message (sender, subject, Ravelry message ID, sent time). The
 * subject is text the sender wrote and goes into the draft; the message body is not
 * included: the user adds what they want the developer to see. A blank subject shows as
 * [NO_SUBJECT_LABEL], as in the message list.
 *
 * @param sender Who sent [message]; null when Ravelry named nobody.
 */
internal fun reportMessageEmailUri(message: Message, sender: Username?): String {
    val subject = message.subject.takeIf { it.isNotBlank() } ?: NO_SUBJECT_LABEL
    return developerMailto(
        subject = "FiberSocial message report: $subject",
        bodyLines = listOfNotNull(
            "Please describe what's objectionable about this private message.",
            "",
            "Sender: ${sender?.let { "@$it" } ?: "unknown"}",
            "Subject: $subject",
            "Message ID: ${message.id}",
            message.sentAt?.let { "Sent: $it" },
        ),
    )
}

/**
 * Builds the pre-addressed "report to app developer" mailto URI for the chat [line] in the room
 * [chatId] of the group [groupName]: the chat counterpart of [reportMessageEmailUri], with the
 * same drafts-only mechanism (the caller opens it, the user sends it themself).
 *
 * The draft names the group, the chat page link (`https://www.ravelry.com/chats/<chatId>`), the
 * line id, the author and the clock time (no date: the page gives none). A line with a send
 * time shows it in [zone] with the zone named, such as "1:38 PM (America/Los_Angeles)". A line
 * from the page history has only the page's clock time, which is in the account's zone, so it
 * is marked as that. The text of the line is not included: the user adds what they want the
 * developer to see. Each of those is left out when unknown (a blank time, no author name shows
 * "unknown").
 */
internal fun reportChatLineEmailUri(
    groupName: String,
    chatId: Long,
    line: ChatMessage,
    zone: TimeZone = TimeZone.currentSystemDefault(),
): String =
    developerMailto(
        subject = "FiberSocial chat report: $groupName",
        bodyLines = listOfNotNull(
            "Please describe what's objectionable about this chat line.",
            "",
            "Group: $groupName",
            "Chat link: https://www.ravelry.com/chats/$chatId",
            "Line ID: ${line.id}",
            "Author: ${line.authorUsername?.let { "@$it" } ?: "unknown"}",
            reportTimeLine(line, zone),
        ),
    )

private fun reportTimeLine(line: ChatMessage, zone: TimeZone): String? {
    val shown = line.displayTime(zone).takeIf { it.isNotBlank() } ?: return null
    return if (line.sentAtEpochSeconds != null) {
        // A line read from the page has only an estimate to the minute, so no exact zone claim.
        "Time: about $shown (shown in ${zone.id})"
    } else {
        "Time: $shown (page time, the Ravelry zone)"
    }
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
    val link = if (topic != null && groupPermalink != null) {
        "https://www.ravelry.com/discuss/$groupPermalink/${topic.id}"
    } else {
        null
    }
    return developerMailto(
        subject = "FiberSocial user block: $username",
        bodyLines = listOfNotNull(
            "Please describe why you blocked this user, if you'd like to.",
            "",
            "Blocked user: @$username",
            topic?.let { "Topic: ${it.title}" },
            link?.let { "Topic link: $it" },
            post?.let { "Post ID: ${it.id}" },
        ),
    )
}

/**
 * The About screen's private child-safety report mailto, addressed to [DEVELOPER_EMAIL].
 */
internal const val CHILD_SAFETY_REPORT_EMAIL_URI = "mailto:$DEVELOPER_EMAIL" +
    "?subject=FiberSocial%20child%20safety%20concern" +
    "&body=Please%20describe%20what%20you%20observed%2C%20including%20a%20" +
    "Ravelry%20username%2C%20group%2C%20or%20topic%20link%20if%20possible."
