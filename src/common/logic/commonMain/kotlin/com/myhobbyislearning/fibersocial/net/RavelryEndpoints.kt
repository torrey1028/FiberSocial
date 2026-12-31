package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username

/**
 * Every Ravelry path the domain `*Api` classes request, in one place, so a path appears
 * once. Names mirror the Ravelry route, not the caller.
 *
 * Two kinds, kept apart on purpose:
 *  - **JSON API** entries are paths relative to [RAVELRY_API_BASE_URL]. Pass them to
 *    [RavelryJsonTransport].
 *  - **Website** entries are full URLs under [RAVELRY_WWW_URL]. Pass them to
 *    [RavelryWebTransport]. The `*_GUARD` constants are the path prefixes
 *    [RavelryWebTransport.scrapeHtml] accepts after redirects.
 *
 * Ids, usernames and permalinks go into paths as-is (not encoded, as before). Free text
 * (search terms, titles, bodies) never does: it goes in a query parameter or a form body at
 * the call site.
 *
 * [UPLOAD_IMAGE] is joined to [RAVELRY_API_BASE_URL] by hand at its call site, because that
 * call deliberately bypasses [RavelryJsonTransport].
 */
internal object RavelryEndpoints {

    // --- JSON API (relative to RAVELRY_API_BASE_URL) -------------------------------------

    const val CURRENT_USER = "/current_user.json"
    const val SEARCH = "/search.json"
    fun person(username: Username) = "/people/$username.json"

    const val GROUPS_SEARCH = "/groups/search.json"

    fun forumTopics(forumId: ForumId) = "/forums/$forumId/topics.json"
    const val FORUMS_FILTERED_TOPICS = "/forums/filtered_topics.json"
    fun topic(topicId: TopicId) = "/topics/$topicId.json"
    fun topicPosts(topicId: TopicId) = "/topics/$topicId/posts.json"
    fun topicReply(topicId: TopicId) = "/topics/$topicId/reply.json"
    fun topicRead(topicId: TopicId) = "/topics/$topicId/read.json"
    const val TOPICS_CREATE = "/topics/create.json"
    fun forumPost(postId: Long) = "/forum_posts/$postId.json"
    fun forumPostVote(postId: Long) = "/forum_posts/$postId/vote.json"

    const val MESSAGES_LIST = "/messages/list.json"
    const val MESSAGES_CREATE = "/messages/create.json"
    fun message(messageId: Long) = "/messages/$messageId.json"
    fun messageMarkRead(messageId: Long) = "/messages/$messageId/mark_read.json"
    fun messageReply(messageId: Long) = "/messages/$messageId/reply.json"
    fun messageMarkUnread(messageId: Long) = "/messages/$messageId/mark_unread.json"
    fun messageArchive(messageId: Long) = "/messages/$messageId/archive.json"
    fun messageUnarchive(messageId: Long) = "/messages/$messageId/unarchive.json"

    fun projectList(username: Username) = "/projects/$username/list.json"
    fun project(username: Username, idOrPermalink: String) = "/projects/$username/$idOrPermalink.json"
    fun projectComments(username: Username, projectId: Long) = "/projects/$username/$projectId/comments.json"
    const val COMMENTS_CREATE = "/comments/create.json"
    fun comment(commentId: Long) = "/comments/$commentId.json"
    fun pattern(patternId: Long) = "/patterns/$patternId.json"

    const val UPLOAD_REQUEST_TOKEN = "/upload/request_token.json"
    const val UPLOAD_IMAGE = "/upload/image.json"
    const val EXTRAS_CREATE_ATTACHMENT = "/extras/create_attachment.json"

    // --- Website (full URLs under RAVELRY_WWW_URL) ---------------------------------------

    fun userGroupMemberships(username: Username) = "$RAVELRY_WWW_URL/people/$username/groups/memberships"
    fun groupPage(permalink: String) = "$RAVELRY_WWW_URL/groups/$permalink"
    /** [types] is the pre-joined `type=1&type=1...` query fragment, see `ActivityType.allQueryKeys`. */
    fun groupActivity(permalink: String, page: Int, types: String) =
        "$RAVELRY_WWW_URL/groups/browse/activity/$permalink?page=$page&$types"
    fun groupMembership(permalink: String, action: String) = "$RAVELRY_WWW_URL/groups/$permalink/$action"

    const val EVENTS = "$RAVELRY_WWW_URL/events"
    const val EVENTS_SAVED = "$RAVELRY_WWW_URL/events/saved"
    const val EVENTS_NEW = "$RAVELRY_WWW_URL/events/new"
    fun eventsNewForGroup(groupId: GroupId) = "$RAVELRY_WWW_URL/events/new?group=$groupId"
    fun eventPage(eventPermalink: String) = "$RAVELRY_WWW_URL/events/$eventPermalink"
    fun eventPeople(eventPermalink: String) = "$RAVELRY_WWW_URL/events/$eventPermalink/people"
    fun eventAttend(eventPermalink: String) = "$RAVELRY_WWW_URL/events/$eventPermalink/attend?attending=1"
    fun eventUnattend(eventPermalink: String) = "$RAVELRY_WWW_URL/events/$eventPermalink/unattend"
    /** Path only: the form action to replay when the creation response lacked one. */
    fun eventPath(eventPermalink: String) = "/events/$eventPermalink"
    const val LOCATIONS_STATES = "$RAVELRY_WWW_URL/locations/states"

    /** The chat page: its HTML holds the room's log. [chatId] is the number in the group page's chat link. */
    fun chatPage(chatId: Long) = "$RAVELRY_WWW_URL/chats/$chatId"

    /** The chat send endpoint: a form POST whose body carries the line (never the query). */
    fun chatTalk(chatId: Long) = "$RAVELRY_WWW_URL/chats/$chatId/talk"

    /**
     * The "who is here" call of the chat page (`GET /chats/<chatId>/users?compare=<ids>`). The
     * site's script calls it every 60 s and on every join or leave frame, with the ids of the
     * last answer as `compare`. The answer is a script, not JSON.
     */
    fun chatUsers(chatId: Long, compare: List<Long> = emptyList()) =
        "$RAVELRY_WWW_URL/chats/$chatId/users?compare=${compare.joinToString(",")}"

    /**
     * The leave call (`GET /chats/<chatId>/leave_onunload`). The name says the site's page makes
     * it when it unloads (inference: no caller is in the site's script). The app makes it once,
     * on an explicit leave only.
     */
    fun chatLeave(chatId: Long) = "$RAVELRY_WWW_URL/chats/$chatId/leave_onunload"

    /**
     * The Nchan WebSocket that pushes a room's new lines (`wss://websocket2.ravelry.com/nchan/sub`
     * with the channel `chat<chatId>`). [lastEventId] is the id of the last frame seen, which the
     * site's own script adds as `last_event_id` on a reconnect.
     */
    fun chatSocket(chatId: Long, lastEventId: String? = null): String =
        "$CHAT_SOCKET_URL?id=chat$chatId" + lastEventId?.let { "&last_event_id=$it" }.orEmpty()

    /** The Nchan subscribe endpoint, without its query. */
    const val CHAT_SOCKET_URL = "wss://websocket2.ravelry.com/nchan/sub"

    /**
     * `discuss/browse`: topics in a given order and status, 50 a page (issue #779). [forumId]
     * narrows them to one forum, and is left out for the topics of every forum (My Posts).
     * [status] and [sort] are Ravelry's own parameter values, `page` is 1-based.
     */
    fun discussBrowse(forumId: ForumId?, status: String, sort: String, page: Int): String {
        val forum = forumId?.let { "forum_id=$it&" }.orEmpty()
        return "$RAVELRY_WWW_URL/discuss/browse?${forum}status=$status&sort=$sort&page=$page"
    }

    fun forumPostPage(postId: Long) = "$RAVELRY_WWW_URL/forum_posts/$postId"
    fun forumPostPrepareFlag(postId: Long) = "$RAVELRY_WWW_URL/forum_posts/$postId/prepare_flag"

    // --- scrapeHtml path guards ----------------------------------------------------------

    const val PEOPLE_GUARD = "/people/"
    const val GROUPS_GUARD = "/groups/"
    const val EVENTS_GUARD = "/events/"
    const val EVENTS_SAVED_GUARD = "/events/saved"
    const val EVENTS_NEW_GUARD = "/events/new"
    const val FORUM_POSTS_GUARD = "/forum_posts/"
    const val CHATS_GUARD = "/chats/"
    const val DISCUSS_GUARD = "/discuss/"
}
