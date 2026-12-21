package com.myhobbyislearning.fibersocial.feed.models

import com.myhobbyislearning.fibersocial.feed.RavelryTimestampSerializer
import kotlin.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A Ravelry forum topic, returned by both list and detail endpoints.
 *
 * The list endpoint (`/forums/{id}/topics.json`) returns most fields but omits
 * [createdByUser] and [summary]. The detail endpoint (`/topics/{id}.json`) includes
 * both, so [FeedRepository] fetches details in parallel after loading the list.
 *
 * @property id Ravelry topic ID.
 * @property title Topic title as entered by the author.
 * @property forumId ID of the forum this topic belongs to. Zero in detail responses.
 * @property postsCount Total number of replies (including the opening post).
 * @property imagesCount Number of images attached across all posts in the topic.
 *   Deliberately unused for feed classification (issue #77: branching on it silently
 *   hid topics); retained as scrape-contract documentation and for a future
 *   image-preview feature.
 * @property repliedAt Time of the most recent reply: the decoded instant
 *   (wire format `yyyy/MM/dd HH:mm:ss Z`, read by [RavelryTimestampSerializer]);
 *   null when missing or unparseable.
 * @property createdAt When the topic was first posted: the decoded instant
 *   (wire format `yyyy/MM/dd HH:mm:ss Z`, read by [RavelryTimestampSerializer]);
 *   null when missing or unparseable.
 * @property sticky Whether a moderator has pinned this topic to the top of the forum.
 * @property archived Whether the topic is closed for new replies.
 * @property createdByUser Author of the opening post. Only present in detail responses.
 * @property summary Author-written topic summary as raw Markdown source. Only present in
 *   detail responses. May be missing trailing syntax (observed: a closing `**` that
 *   [summaryHtml] shows was intended) — prefer [summaryHtml] for rendering.
 * @property summaryHtml Ravelry's server-side HTML rendering of [summary]. Only present
 *   in detail responses. Authoritative: resolves Markdown edge cases in the raw source
 *   the way the website does (e.g. auto-closing dangling emphasis).
 * @property lastRead Post number of the last post the current user has read in this topic
 *   (Ravelry's own read marker), or 0 if never read. Present on both list and detail
 *   responses. Drives the unread count (`postsCount - lastRead`) and the
 *   scroll-to-first-unread target (issue #185). Note: Ravelry's `latest_reply` field is
 *   documented as the latest post number but comes back 0 in practice, so [postsCount]
 *   (the total post count = latest post number) is used as the upper bound instead.
 */
@Serializable
data class Topic(
    val id: TopicId,
    val title: String,
    @SerialName("forum_id") val forumId: ForumId = ForumId(0),
    @SerialName("forum_posts_count") val postsCount: Int = 0,
    @SerialName("forum_images_count") val imagesCount: Int = 0,
    @Serializable(with = RavelryTimestampSerializer::class)
    @SerialName("replied_at") val repliedAt: Instant? = null,
    @Serializable(with = RavelryTimestampSerializer::class)
    @SerialName("created_at") val createdAt: Instant? = null,
    val sticky: Boolean = false,
    val archived: Boolean = false,
    @SerialName("created_by_user") val createdByUser: RavelryUser? = null,
    val summary: String? = null,
    @SerialName("summary_html") val summaryHtml: String? = null,
    @SerialName("last_read") val lastRead: Int = 0,
) {
    /**
     * Posts numbered `(lastRead, postsCount]`, so the posts the user has not read. Never
     * negative: a read marker transiently ahead of the count gives 0.
     */
    val unreadCount: Int get() = (postsCount - lastRead).coerceAtLeast(0)

    /**
     * Whether any post lies beyond the user's read marker. True exactly when [unreadCount]
     * > 0, for any real count (ignoring `Int` overflow).
     */
    val hasUnread: Boolean get() = postsCount > lastRead
}
