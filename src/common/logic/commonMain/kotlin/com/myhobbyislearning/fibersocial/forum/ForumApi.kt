package com.myhobbyislearning.fibersocial.forum

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.DEFAULT_FEED_PAGE_SIZE
import com.myhobbyislearning.fibersocial.feed.DEFAULT_POSTS_PAGE_SIZE
import com.myhobbyislearning.fibersocial.events.EventCreateResponseParser
import com.myhobbyislearning.fibersocial.feed.FlagPostForm
import com.myhobbyislearning.fibersocial.feed.FlagPostFormParser
import com.myhobbyislearning.fibersocial.feed.FlagPostResult
import com.myhobbyislearning.fibersocial.feed.PostsPage
import com.myhobbyislearning.fibersocial.feed.TopicsPage
import com.myhobbyislearning.fibersocial.feed.VoteResult
import com.myhobbyislearning.fibersocial.feed.browse.BrowsePage
import com.myhobbyislearning.fibersocial.feed.browse.BrowsePageParser
import com.myhobbyislearning.fibersocial.feed.html.withParsedBody
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.Topic
import com.myhobbyislearning.fibersocial.feed.models.VoteType
import com.myhobbyislearning.fibersocial.feed.unescapeRjsPayload
import com.myhobbyislearning.fibersocial.net.Paginator
import com.myhobbyislearning.fibersocial.net.RavelryEndpoints
import com.myhobbyislearning.fibersocial.net.RavelryJsonTransport
import com.myhobbyislearning.fibersocial.net.RavelryWebTransport
import com.myhobbyislearning.fibersocial.net.WebFormOutcome
import com.myhobbyislearning.fibersocial.net.WebXhr
import com.myhobbyislearning.fibersocial.net.lenientJson
import com.myhobbyislearning.fibersocial.net.offMain
import io.ktor.http.Parameters
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import com.myhobbyislearning.fibersocial.feed.models.TopicId

/**
 * The forum domain: topic lists, posts, replies, votes, edits and deletes, flagging and
 * read markers. [com.myhobbyislearning.fibersocial.feed.RavelryApiClient] delegates here
 * and keeps the caller-facing contract of each call in its KDoc.
 *
 * Takes the shared transports, so auth, refresh and 403 handling stay in one place.
 */
internal class ForumApi(
    private val json: RavelryJsonTransport,
    private val web: RavelryWebTransport,
) {

    suspend fun getGroupTopics(
        forumId: ForumId,
        page: Int = 1,
        pageSize: Int = DEFAULT_FEED_PAGE_SIZE,
    ): TopicsPage {
        val raw = json.get(RavelryEndpoints.forumTopics(forumId)) {
            append("page", page.toString())
            append("page_size", pageSize.toString())
        }
        val response = offMain { lenientJson.decodeFromString<TopicsResponse>(raw) }
        val paginator = response.paginator
        return TopicsPage(
            topics = response.topics,
            page = paginator?.page ?: page,
            hasMore = paginator != null && paginator.page < paginator.pageCount,
        )
    }

    suspend fun getBrowsePage(
        forumId: ForumId?,
        status: String,
        sort: String,
        page: Int,
    ): BrowsePage {
        val html = web.scrapeHtml(
            RavelryEndpoints.discussBrowse(forumId, status, sort, page),
            RavelryEndpoints.DISCUSS_GUARD,
            "Browse of forum $forumId",
        )
        val parsed = offMain { BrowsePageParser.parse(html, page) }
        AppLog.d(
            "getBrowsePage(forum=$forumId status=$status sort=$sort page=$page) -> " +
                "${parsed.rows.size} rows, page ${parsed.page} of ${parsed.lastPage}",
        )
        return parsed
    }

    suspend fun getMyTopics(
        page: Int = 1,
        pageSize: Int = DEFAULT_FEED_PAGE_SIZE,
        sort: MyPostsSort = MyPostsSort.DEFAULT,
    ): TopicsPage {
        val raw = json.get(RavelryEndpoints.FORUMS_FILTERED_TOPICS) {
            append("status", "posting")
            append("sort", sort.param)
            append("page", page.toString())
            append("page_size", pageSize.toString())
        }
        val response = offMain { lenientJson.decodeFromString<TopicsResponse>(raw) }
        val paginator = response.paginator
        return TopicsPage(
            topics = response.topics,
            page = paginator?.page ?: page,
            hasMore = paginator != null && paginator.page < paginator.pageCount,
        )
    }

    suspend fun getTopicPosts(
        topicId: TopicId,
        page: Int = 1,
        pageSize: Int = DEFAULT_POSTS_PAGE_SIZE,
    ): PostsPage {
        val raw = json.get(RavelryEndpoints.topicPosts(topicId)) {
            append("include", "vote_totals user_votes")
            append("page", page.toString())
            append("page_size", pageSize.toString())
        }
        // Decode, merge the vote maps and parse every body in one hop off the main thread.
        val response = offMain {
            val decoded = lenientJson.decodeFromString<PostsResponse>(raw)
            // Unlike forum_posts/vote, this endpoint doesn't nest vote_totals/user_votes inside
            // each post — it returns them as separate maps keyed by post ID (as a string),
            // alongside the posts array. Merge them onto their matching post here.
            decoded.copy(
                posts = decoded.posts.map { post ->
                    val postKey = post.id.toString()
                    post.copy(
                        voteTotals = decoded.voteTotals[postKey] ?: emptyMap(),
                        userVotes = decoded.userVotes[postKey] ?: emptyList(),
                    ).withParsedBody()
                },
            )
        }
        val paginator = response.paginator
        return PostsPage(
            posts = response.posts,
            page = paginator?.page ?: page,
            hasMore = paginator != null && paginator.page < paginator.pageCount,
        )
    }

    suspend fun voteOnPost(postId: Long, type: VoteType, voted: Boolean): VoteResult {
        val raw = json.post(RavelryEndpoints.forumPostVote(postId)) {
            append("type", type.wireValue)
            append("vote", if (voted) "1" else "0")
        }
        val response = offMain { lenientJson.decodeFromString<VoteResponse>(raw) }
        return VoteResult(voteTotals = response.voteTotals, userVotes = response.userVotes)
    }

    suspend fun postReply(topicId: TopicId, body: String): Post {
        // Form body, not a query parameter: free text can be multi-KB (URLs
        // have request-line limits, 414s) and would land in server logs.
        val raw = json.post(RavelryEndpoints.topicReply(topicId), form = Parameters.build { append("body", body) })
        return try {
            offMain { lenientJson.decodeFromString<ForumPostResponse>(raw).forumPost.withParsedBody() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.d("postReply($topicId) unexpected response (${raw.length} chars)")
            error("Unexpected Ravelry response — check the thread before retrying, the reply may have posted.")
        }
    }

    suspend fun createTopic(forumId: ForumId, title: String, body: String, summary: String? = null): Topic {
        // Form body, not query parameters — same reasoning as postReply.
        val raw = json.post(
            RavelryEndpoints.TOPICS_CREATE,
            form = Parameters.build {
                append("forum_id", forumId.toString())
                append("title", title)
                append("body", body)
                // Optional: only sent when the author wrote one.
                summary?.takeIf { it.isNotBlank() }?.let { append("summary", it) }
            },
        )
        return try {
            offMain { lenientJson.decodeFromString<TopicCreateResponse>(raw).topic }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.d("createTopic(forumId=$forumId) unexpected response (${raw.length} chars)")
            error("Unexpected Ravelry response — check the forum before retrying, the topic may have been created.")
        }
    }

    suspend fun deletePost(postId: Long) {
        // A redirect is how BOTH outcomes look: success bounces back to the topic, an
        // expired session bounces to the login page. web.postWithAuthenticityToken tells
        // them apart; treating a login redirect as success would remove the post locally
        // while it lives on at Ravelry.
        val outcome = web.postWithAuthenticityToken(
            RavelryEndpoints.forumPostPage(postId),
            what = "Delete of post $postId",
        ) { append("_method", "delete") }
        AppLog.d("deletePost($postId) -> ${outcome.status}")
        if (outcome is WebFormOutcome.Rejected) {
            // The stale-token case rejects with 4xx; the transport already dropped the
            // cached token so a retry re-scrapes a fresh one.
            error("Delete rejected: HTTP ${outcome.status.value}")
        }
    }

    suspend fun getFlagPostForm(postId: Long): FlagPostForm {
        val pageUrl = RavelryEndpoints.forumPostPrepareFlag(postId)
        val body = web.scrapeHtml(
            pageUrl,
            RavelryEndpoints.FORUM_POSTS_GUARD,
            "Flag form for post $postId",
            ajax = true,
        )
        val form = FlagPostFormParser.parse(postId, pageUrl, body)
            ?: error("Flag form for post $postId didn't contain the expected form")
        // What the parse *decided*, not the raw payload. Which control was taken as the
        // reason picker is the thing that drifts silently (it's matched by shape, not by a
        // fixed name — issue #470), so it's the diagnostic worth having, while the payload
        // itself must not go to logcat: it carries the CSRF token, and for a post the user
        // already reported Ravelry pre-fills the textarea with their own earlier comment.
        AppLog.d(
            "getFlagPostForm($postId) -> ${form.submitUrl} " +
                "reason=${form.reasonFieldName} options=${form.reasons.size} " +
                "grouped=${form.hasGroupedReasons} comment=${form.commentFieldName} " +
                "escalate=${form.escalateField?.name} hidden=${form.fields.keys}",
        )
        // Rails embeds the CSRF token in every form, but if this one relies on the
        // page-level `meta[name=authenticity-token]` instead (as the delete flow does),
        // fill it in rather than posting a request Rails will bounce.
        return if (form.authenticityToken.isNullOrEmpty()) {
            form.copy(fields = form.fields + ("authenticity_token" to web.authenticityToken()))
        } else {
            form
        }
    }

    suspend fun flagPost(
        form: FlagPostForm,
        reasonId: String,
        escalate: Boolean,
        comment: String = "",
    ): FlagPostResult {
        val outcome = web.postWebForm(
            form.submitUrl,
            Parameters.build {
                form.fields.forEach { (name, value) -> append(name, value) }
                append(form.reasonFieldName, reasonId)
                form.commentFieldName?.let { append(it, comment) }
                // A checkbox is simply omitted when unchecked, as a browser does; a radio
                // pair always submits one side, so send its off-value instead of nothing.
                form.escalateField?.let { field ->
                    val value = if (escalate) field.value else field.offValue
                    value?.let { append(field.name, it) }
                }
            },
            what = "Flag of post ${form.postId}",
            xhr = WebXhr(referer = RavelryEndpoints.forumPostPage(form.postId), csrfToken = form.authenticityToken),
        )
        if (outcome is WebFormOutcome.Redirected) {
            AppLog.d("flagPost(postId=${form.postId}, reason=$reasonId, escalate=$escalate) -> ${outcome.status}")
            return FlagPostResult.Success
        }
        val rawBody = when (outcome) {
            is WebFormOutcome.Ok -> outcome.body
            is WebFormOutcome.Rejected -> outcome.body
            is WebFormOutcome.Redirected -> ""
        }
        val body = unescapeRjsPayload(rawBody)
        val errors = EventCreateResponseParser.parseErrors(body)
        // Shape of the 2xx body, not its content: a success here is inferred from the
        // *absence* of Ravelry's error banner, and whether an accepted report also
        // re-renders the form is still unobserved (issue #469). These booleans answer that
        // from a device trace without logging the body, which can carry the user's own
        // free-text report back to them pre-filled.
        AppLog.d(
            "flagPost(postId=${form.postId}, reason=$reasonId, escalate=$escalate) -> " +
                "${outcome.status} (${body.length} chars, errorBanner=${errors.isNotEmpty()}, " +
                "redisplaysForm=${body.contains(form.reasonFieldName)})",
        )
        if (outcome is WebFormOutcome.Ok && errors.isEmpty()) return FlagPostResult.Success
        return FlagPostResult.ValidationFailed(
            errors.ifEmpty { listOf("Ravelry rejected the report (HTTP ${outcome.status.value}).") },
        )
    }

    suspend fun editPost(postId: Long, body: String): Post {
        // Form body for the same reasons as postReply: multi-KB free text
        // breaks URL length limits and leaks into server logs.
        val raw = json.post(RavelryEndpoints.forumPost(postId), form = Parameters.build { append("body", body) })
        return try {
            offMain { lenientJson.decodeFromString<ForumPostResponse>(raw).forumPost.withParsedBody() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.d("editPost($postId) unexpected response (${raw.length} chars)")
            error("Unexpected Ravelry response — check the thread before retrying, the edit may have applied.")
        }
    }

    suspend fun getTopicDetail(topicId: TopicId): Topic {
        val raw = json.get(RavelryEndpoints.topic(topicId))
        return offMain { lenientJson.decodeFromString<TopicDetailResponse>(raw).topic }
    }

    suspend fun markTopicRead(topicId: TopicId, lastRead: Int) {
        // Automatic, not a user action: wait for a running pause so the topic is still marked read.
        json.post(
            RavelryEndpoints.topicRead(topicId),
            form = Parameters.build { append("last_read", lastRead.toString()) },
            waitForPause = true,
        )
    }

    @Serializable private data class PostsResponse(
        val posts: List<Post> = emptyList(),
        @SerialName("vote_totals") val voteTotals: Map<String, Map<String, Int>> = emptyMap(),
        @SerialName("user_votes") val userVotes: Map<String, List<String>> = emptyMap(),
        val paginator: Paginator? = null,
    )
    @Serializable private data class ForumPostResponse(@SerialName("forum_post") val forumPost: Post)
    @Serializable private data class TopicCreateResponse(val topic: Topic)
    @Serializable private data class TopicsResponse(
        val topics: List<Topic> = emptyList(),
        val paginator: Paginator? = null,
    )
    @Serializable private data class TopicDetailResponse(val topic: Topic)

    @Serializable private data class VoteResponse(
        @SerialName("vote_totals") val voteTotals: Map<String, Int> = emptyMap(),
        @SerialName("user_votes") val userVotes: List<String> = emptyList(),
    )
}
