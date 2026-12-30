package com.myhobbyislearning.fibersocial.feed.browse

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Node
import com.fleeksoft.ksoup.nodes.TextNode
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.forum.MyPostsSort

/**
 * Which topics Ravelry's `discuss/browse` page lists: its `status` parameter (issue #779).
 * The page takes one status, so the choices exclude each other.
 */
enum class BrowseStatus(val id: String, val param: String) {
    /** Every topic of the forum. */
    ANY("all", "any"),

    /** Topics with posts the user has not read. The state comes from Ravelry. */
    UNREAD("unread", "unread"),

    /** Topics the user started. */
    MINE("mine", "mine"),
    ;

    companion object {
        val DEFAULT = ANY

        /** The status that has [id]. A missing id, or one that no status has, gives [DEFAULT]. */
        fun fromId(id: String?): BrowseStatus = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/**
 * The orders `discuss/browse` offers for the feed. Ravelry defines `started` and `replied` as
 * "time since", so the bare spelling is newest first and a trailing `_` reverses it.
 */
enum class BrowseSort(val id: String, val param: String) {
    /** Newest latest post first. */
    REPLIED("last_activity", "replied"),

    /** Newest topic first, by the date of the original post. */
    STARTED_NEWEST("started", "started"),

    /** Oldest topic first, by the date of the original post. */
    STARTED_OLDEST("started_oldest", "started_"),
    ;

    companion object {
        val DEFAULT = REPLIED

        /** The sort that has [id]. A missing id, or one that no sort has, gives [DEFAULT]. */
        fun fromId(id: String?): BrowseSort = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/**
 * What the group feed shows: which topics ([show]) in which order ([sort]). The default view,
 * last activity with every topic, stays on the JSON list; any other view reads `discuss/browse`.
 */
data class GroupFeedView(
    val show: BrowseStatus = BrowseStatus.DEFAULT,
    val sort: BrowseSort = BrowseSort.DEFAULT,
) {
    /** Whether this view needs the website's browse page. */
    val usesBrowse: Boolean get() = this != DEFAULT

    companion object {
        val DEFAULT = GroupFeedView()
    }
}

/**
 * What My Posts shows: the topics of the user's posts ([forumId] narrows them to one group,
 * [unreadOnly] to unread topics) in the order [sort] (issue #779). With neither narrowing, the
 * view stays on the JSON list, which takes [sort] itself. With either, the list comes from
 * `discuss/browse`, because only that page has these filters: `status=posting&forum_id=<id>`
 * for a group, `status=unread` for unread topics.
 *
 * Ravelry takes one `status`. Unread with a group sends `status=unread&forum_id=<id>`, which
 * lists the unread topics of that group, including those the user did not post in.
 */
data class MyPostsView(
    val unreadOnly: Boolean = false,
    val forumId: ForumId? = null,
    val sort: MyPostsSort = MyPostsSort.DEFAULT,
) {
    /** Whether this view needs the website's browse page. */
    val usesBrowse: Boolean get() = unreadOnly || forumId != null

    /** The `status` the browse page gets: unread wins over posting, because it takes one. */
    val statusParam: String get() = if (unreadOnly) "unread" else "posting"

    /** The same view on the JSON list: only the sort stays, because the API has no filter. */
    fun plain() = MyPostsView(sort = sort)

    companion object {
        val DEFAULT = MyPostsView()
    }
}

/**
 * One row of the `discuss/browse` topic table.
 *
 * @property topicId From the row's `topic_row_<id>` id, so it holds for a topic link of any
 *   form (with or without the `/1-25` suffix, with or without a `#n` anchor).
 * @property title The topic title.
 * @property groupSlug The group's permalink, from the forum link of the row.
 * @property starter The username of the starter.
 * @property startedText The started column as shown: a word such as `Today` or `Yesterday`,
 *   or a date such as `July 6, 2026`, with white space collapsed.
 * @property latestPostText The latest post column as shown, for example `2 days ago`.
 * @property unreadCount The number in the unread column, or 0 when it is blank.
 * @property postCount The number of posts, including the opening post.
 * @property unreadIcon Whether the row has the unread icon: the user has read none of the
 *   posts of the topic.
 */
data class BrowseRow(
    val topicId: TopicId,
    val title: String,
    val groupSlug: String,
    val starter: String,
    val startedText: String,
    val latestPostText: String,
    val unreadCount: Int,
    val postCount: Int,
    val unreadIcon: Boolean,
)

/**
 * One parsed page of `discuss/browse`.
 *
 * @property rows The rows in the order of the page.
 * @property page This page's number, 1-based.
 * @property lastPage The number of the last page. 1 when the page has no pager.
 */
data class BrowsePage(
    val rows: List<BrowseRow>,
    val page: Int,
    val lastPage: Int,
) {
    /** Whether a page after this one exists. Never derived from the number of rows. */
    val hasMore: Boolean get() = page < lastPage
}

/**
 * The page is not in the shape the reader knows (no topic table, or a row or pager it cannot
 * read). The feed falls back to the plain list and says the sort or filter is not available.
 * It is never a session expiry: that is a [com.myhobbyislearning.fibersocial.auth.SessionExpiredException].
 */
class BrowseLayoutException(message: String) : Exception(message)

/**
 * Parses `https://www.ravelry.com/discuss/browse` (the website has no JSON API for one group's
 * topics in these orders). The shape, from captured pages (`BrowsePageFixtures`):
 *
 * ```
 * <div class="page_links"> … <div class="pagination"> … <span class="pagination__last_page">of 43</span> …
 * <table id="newest_topics"><tbody>
 *   <tr class="clickable" id="topic_row_4430358">
 *     <td><a href="…/discuss/<group slug>/topics">group</a></td>
 *     <td class="preferred"><a href="/discuss/<slug>/4430358/1-25">title</a></td>
 *     <td><a href="…/people/<username>">username</a></td>
 *     <td class="nowrap">December 27, 2026</td>     started
 *     <td class="nowrap">2 days ago</td>             latest post
 *     <td class="numeric"><strong>1</strong></td>    unread posts, blank for none
 *     <td class="numeric">3</td>                     posts
 *     <td class="status"><img class="… o-icon--forum_status_unread …"></td>
 * ```
 *
 * The page never marks a sticky topic. The last page is the page of the pager's "of N", or the
 * highest page link, or page 1 when there is no pager (never "fewer rows than a full page").
 * A page with a topic table but no rows is a real empty list; a page with no topic table is a
 * [BrowseLayoutException]. Any row that cannot be read fails the whole page, so a partly parsed
 * list is never shown.
 */
object BrowsePageParser {
    /** `discuss/browse` lists 50 topics a page. */
    const val PAGE_SIZE = 50

    private val whitespace = Regex("\\s+")
    private val ofLast = Regex("(\\d+)\\s*$")
    private const val UNREAD_ICON_CLASS = "o-icon--forum_status_unread"

    /** @throws BrowseLayoutException when the page is not a topic table the reader knows. */
    fun parse(html: String, requestedPage: Int = 1): BrowsePage {
        val doc = Ksoup.parse(html)
        val table = doc.selectFirst("table#newest_topics")
            ?: throw BrowseLayoutException("No topic table on the page")
        val rows = table.select("tr[id^=topic_row_]").map { parseRow(it) }
        // Rows in the table body of which none has a topic row id: the id changed, so zero rows
        // would read as an empty list.
        if (rows.isEmpty() && table.select("tbody tr").isNotEmpty()) {
            throw BrowseLayoutException("The table has rows but none is a topic row")
        }
        val (page, lastPage) = parsePager(doc, requestedPage)
        return BrowsePage(rows = rows, page = page, lastPage = maxOf(lastPage, page))
    }

    private fun parseRow(tr: Element): BrowseRow {
        val id = tr.id().removePrefix("topic_row_").toLongOrNull()
            ?: throw BrowseLayoutException("A row has no topic id")
        val cells = tr.children().filter { it.tagName() == "td" }
        if (cells.size < 7) throw BrowseLayoutException("A row has ${cells.size} cells")
        val title = cells[1].selectFirst("a")?.let(::titleText)?.let(::clean)?.takeIf { it.isNotEmpty() }
            ?: throw BrowseLayoutException("A row has no title")
        val groupHref = cells[0].selectFirst("a")?.attr("href").orEmpty()
        val groupSlug = Regex("/discuss/([^/?#]+)").find(groupHref)?.groupValues?.get(1)
            ?: throw BrowseLayoutException("A row has no group link")
        val starter = cells[2].text().let(::clean).takeIf { it.isNotEmpty() }
            ?: throw BrowseLayoutException("A row has no starter")
        val unreadText = clean(cells[5].text())
        val unread = if (unreadText.isEmpty()) 0 else unreadText.toIntOrNull()
            ?: throw BrowseLayoutException("Unread column is not a number")
        val posts = clean(cells[6].text()).toIntOrNull()
            ?: throw BrowseLayoutException("Posts column is not a number")
        val icon = cells.getOrNull(7)?.selectFirst("img")
        val unreadIcon = icon != null &&
            (icon.hasClass(UNREAD_ICON_CLASS) || icon.attr("title").startsWith("Unread thread"))
        return BrowseRow(
            topicId = TopicId(id),
            title = title,
            groupSlug = groupSlug,
            starter = starter,
            startedText = clean(cells[3].text()),
            latestPostText = clean(cells[4].text()),
            unreadCount = unread,
            postCount = posts,
            unreadIcon = unreadIcon,
        )
    }

    // The link's text, where an emoji image counts as its alt (or title) text, as in the JSON title.
    private fun titleText(link: Element): String = buildString {
        fun walk(node: Node) {
            when {
                node is TextNode -> append(node.text())
                node is Element && node.tagName() == "img" ->
                    append(node.attr("alt").ifBlank { node.attr("title") })
                else -> node.childNodes().forEach(::walk)
            }
        }
        link.childNodes().forEach(::walk)
    }

    private fun clean(text: String) = text.replace(whitespace, " ").trim()

    // The page number and the last page. No pager block at all means one page.
    private fun parsePager(doc: Element, requested: Int): Pair<Int, Int> {
        val pagination = doc.selectFirst("div.page_links div.pagination")
        if (pagination == null) {
            // A pager outside the wrapper the reader knows: the wrapper changed, so "no pager"
            // would end a long list after one page without a word.
            if (doc.selectFirst(".pagination__last_page, .page_bar__page") != null) {
                throw BrowseLayoutException("A pager outside the known wrapper")
            }
            return 1 to 1
        }
        val current = pagination.selectFirst(".page_bar__current")?.text()?.trim()?.toIntOrNull() ?: requested
        val label = pagination.selectFirst(".pagination__last_page")?.text()
            ?.let { ofLast.find(it.trim())?.groupValues?.get(1)?.toIntOrNull() }
        val linked = pagination.select("a.page_bar__page").mapNotNull { it.text().trim().toIntOrNull() }
        val last = label ?: linked.maxOrNull() ?: current
        return current to last
    }
}
