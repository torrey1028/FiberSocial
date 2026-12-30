package com.myhobbyislearning.fibersocial.feed.browse

import com.myhobbyislearning.fibersocial.feed.models.TopicId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** [BrowsePageParser] on the eleven captured `discuss/browse` pages, and on pages that are not one. */
class BrowsePageParserTest {
    private fun parse(html: String, page: Int = 1) = BrowsePageParser.parse(html, page)

    private fun BrowsePage.ids() = rows.map { it.topicId.value }

    private fun check(html: String, rows: Int, first: Long, last: Long, lastPage: Int = 1, page: Int = 1) {
        val parsed = parse(html, page)
        assertEquals(rows, parsed.rows.size)
        assertEquals(first, parsed.rows.first().topicId.value)
        assertEquals(last, parsed.rows.last().topicId.value)
        assertEquals(lastPage, parsed.lastPage)
        assertEquals(page, parsed.page)
    }

    @Test
    fun `the test group sorted by newest started has 25 rows and no pager`() {
        check(BrowsePageFixtures.TEST_GROUP_STARTED_NEWEST, 25, 4430358, 4411554)
        assertFalse(parse(BrowsePageFixtures.TEST_GROUP_STARTED_NEWEST).hasMore)
    }

    @Test
    fun `the test group sorted by oldest started has 25 rows and no pager`() =
        check(BrowsePageFixtures.TEST_GROUP_STARTED_OLDEST, 25, 4411554, 4430358)

    @Test
    fun `the test group sorted by latest post has 25 rows and no pager`() =
        check(BrowsePageFixtures.TEST_GROUP_REPLIED, 25, 4411844, 4411594)

    @Test
    fun `the unread view of the test group has 2 rows with the unread icon`() {
        check(BrowsePageFixtures.TEST_GROUP_UNREAD, 2, 4411820, 4411819)
        val rows = parse(BrowsePageFixtures.TEST_GROUP_UNREAD).rows
        assertTrue(rows.all { it.unreadIcon })
        assertEquals(listOf(1, 0), rows.map { it.unreadCount })
    }

    @Test
    fun `the started by me view of the test group has 19 rows`() =
        check(BrowsePageFixtures.TEST_GROUP_MINE, 19, 4430358, 4413122)

    @Test
    fun `page 1 of the large group has 50 rows and the pager says 43 pages`() {
        check(BrowsePageFixtures.LARGE_GROUP_PAGE_1, 50, 4430671, 4428373, lastPage = 43)
        assertTrue(parse(BrowsePageFixtures.LARGE_GROUP_PAGE_1).hasMore)
    }

    @Test
    fun `page 2 of the large group reads its own page number`() =
        check(BrowsePageFixtures.LARGE_GROUP_PAGE_2, 50, 4428357, 4425858, lastPage = 43, page = 2)

    @Test
    fun `the unread view of the large group has 50 rows and 43 pages`() =
        check(BrowsePageFixtures.LARGE_GROUP_UNREAD_PAGE_1, 50, 4430671, 4428373, lastPage = 43)

    @Test
    fun `my posts across all groups has 28 rows`() =
        check(BrowsePageFixtures.MY_POSTS_ALL_GROUPS, 28, 4411844, 4411554)

    @Test
    fun `my posts in the test group has 22 rows`() =
        check(BrowsePageFixtures.MY_POSTS_TEST_GROUP, 22, 4411844, 4411554)

    @Test
    fun `the unread view of all groups has 50 rows and 293 pages`() =
        check(BrowsePageFixtures.UNREAD_ALL_GROUPS_PAGE_1, 50, 4423784, 4350155, lastPage = 293)

    @Test
    fun `newest started lists the topic ids from high to low`() {
        val ids = parse(BrowsePageFixtures.TEST_GROUP_STARTED_NEWEST).ids()
        assertEquals(ids.sortedDescending(), ids)
    }

    @Test
    fun `oldest started is the exact reverse of newest started`() {
        val newest = parse(BrowsePageFixtures.TEST_GROUP_STARTED_NEWEST).ids()
        val oldest = parse(BrowsePageFixtures.TEST_GROUP_STARTED_OLDEST).ids()
        assertEquals(newest.reversed(), oldest)
    }

    @Test
    fun `page 2 of the large group continues below the end of page 1`() {
        val first = parse(BrowsePageFixtures.LARGE_GROUP_PAGE_1).ids()
        val second = parse(BrowsePageFixtures.LARGE_GROUP_PAGE_2, 2).ids()
        assertTrue(second.first() < first.last())
        assertEquals(second.sortedDescending(), second)
        assertTrue(first.intersect(second.toSet()).isEmpty())
    }

    @Test
    fun `a row with a topic link of any form still parses`() {
        // The captures hold links with the /1-25 suffix, with a #n anchor, and with neither.
        val rows = parse(BrowsePageFixtures.TEST_GROUP_STARTED_NEWEST).rows
        assertEquals(TopicId(4430356), rows[2].topicId)
        assertEquals("Casting on for a first sweater", rows[2].title)
        val plain = parse(BrowsePageFixtures.TEST_GROUP_UNREAD).rows[1]
        assertEquals(TopicId(4411819), plain.topicId)
        assertEquals("Testing Rich Rendering", plain.title)
    }

    @Test
    fun `the columns of a row are read`() {
        val row = parse(BrowsePageFixtures.TEST_GROUP_UNREAD).rows.first()
        assertEquals("test post no summary", row.title)
        assertEquals("fibersocial-app-test-group---super-long-name-on-purpose", row.groupSlug)
        assertEquals("torrey1028", row.starter)
        // The page writes a one-digit day with two spaces. The reader collapses them.
        assertEquals("July 6, 2026", row.startedText)
        assertEquals("5 months ago", row.latestPostText)
        assertEquals(1, row.unreadCount)
        assertEquals(1, row.postCount)
    }

    @Test
    fun `a topic that was read has the read icon and its unread count`() {
        val rows = parse(BrowsePageFixtures.TEST_GROUP_STARTED_NEWEST).rows
        val read = rows.first { it.topicId.value == 4430329L }
        assertFalse(read.unreadIcon)
        assertEquals(1, read.unreadCount)
        assertEquals(3, read.postCount)
    }

    @Test
    fun `the started column keeps its words for recent topics`() {
        val started = parse(BrowsePageFixtures.LARGE_GROUP_PAGE_1).rows.map { it.startedText }.toSet()
        assertTrue("Today" in started)
        assertTrue("Yesterday" in started)
    }

    @Test
    fun `a page with a table and no rows is an empty list`() {
        val html = """<table id="newest_topics"><thead><tr><th>forum</th></tr></thead><tbody></tbody></table>"""
        val parsed = parse(html)
        assertTrue(parsed.rows.isEmpty())
        assertFalse(parsed.hasMore)
    }

    @Test
    fun `a page with no topic table is a layout failure`() {
        assertFailsWith<BrowseLayoutException> { parse("<html><body><p>Something else</p></body></html>") }
    }

    @Test
    fun `a table body with rows but no topic row id is a layout failure`() {
        val html = """<table id="newest_topics"><tbody>""" +
            row(5).replace("""id="topic_row_5"""", """id="row_5"""") + "</tbody></table>"
        assertFailsWith<BrowseLayoutException> { parse(html) }
    }

    @Test
    fun `a pager outside the known wrapper is a layout failure`() {
        val pager = """<div class="paging"><span class="pagination__last_page">of 43</span></div>"""
        assertFailsWith<BrowseLayoutException> { parse(BrowsePageFixtures.TEST_GROUP_UNREAD + pager) }
        val links = """<div class="paging"><a class="page_bar__page" href="?page=2">2</a></div>"""
        assertFailsWith<BrowseLayoutException> { parse(BrowsePageFixtures.TEST_GROUP_UNREAD + links) }
    }

    @Test
    fun `an emoji image in a title keeps its alt text`() {
        val html = """<table id="newest_topics"><tbody>""" + row(5).replace(
            "Topic 5</a>",
            """Sock <img alt=":yarn:" title="yarn" src="/e.png"> party</a>""",
        ) + "</tbody></table>"
        assertEquals("Sock :yarn: party", parse(html).rows.single().title)
    }

    @Test
    fun `an emoji image with no alt keeps its title and a nested tag keeps its text`() {
        val html = """<table id="newest_topics"><tbody>""" + row(5).replace(
            "Topic 5</a>",
            """<b>Hi</b> <img title=":wool:" src="/e.png"></a>""",
        ) + "</tbody></table>"
        assertEquals("Hi :wool:", parse(html).rows.single().title)
    }

    @Test
    fun `a row with no post count fails the whole page`() {
        val broken = BrowsePageFixtures.TEST_GROUP_UNREAD.replaceFirst(
            """<td class="numeric">1</td>
<td class="status" id="topic_4411820_status">""",
            """<td class="numeric">many</td>
<td class="status" id="topic_4411820_status">""",
        )
        assertFailsWith<BrowseLayoutException> { parse(broken) }
    }

    @Test
    fun `a row with too few cells fails the whole page`() {
        val html = """<table id="newest_topics"><tbody><tr class="clickable" id="topic_row_5"><td>x</td></tr></tbody></table>"""
        assertFailsWith<BrowseLayoutException> { parse(html) }
    }

    @Test
    fun `a pager without the last page label ends at the highest page link`() {
        val pager = """<div class="page_links"><div class="pagination"><span class="page_bar__current">2</span>""" +
            """ <a class="page_bar__page" href="?page=3">3</a> <a class="page_bar__page" href="?page=1">1</a></div></div>"""
        val parsed = parse(BrowsePageFixtures.TEST_GROUP_UNREAD + pager, 2)
        assertEquals(2, parsed.page)
        assertEquals(3, parsed.lastPage)
        assertTrue(parsed.hasMore)
    }

    @Test
    fun `the last page is the page equal to the last page label`() {
        val pager = """<div class="page_links"><div class="pagination"><span class="page_bar__current">43</span>""" +
            """ <span class="pagination__last_page">of 43</span></div></div>"""
        val parsed = parse(BrowsePageFixtures.TEST_GROUP_UNREAD + pager, 43)
        assertEquals(43, parsed.lastPage)
        assertFalse(parsed.hasMore)
    }

    @Test
    fun `a full page of rows with no pager has no next page`() {
        // 50 rows is a full page, yet without a pager there is no second page.
        val rows = (1..50).joinToString("") { row(it.toLong()) }
        val parsed = parse("""<table id="newest_topics"><tbody>$rows</tbody></table>""")
        assertEquals(50, parsed.rows.size)
        assertFalse(parsed.hasMore)
    }

    // A row built cell by cell, so a test can break exactly one of them.
    private fun custom(
        rowId: String = "topic_row_7",
        group: String = """<a href="https://www.ravelry.com/discuss/some-group/topics">Some Group</a>""",
        title: String = """<a href="/discuss/some-group/7">Topic 7</a>""",
        starter: String = """<a href="https://www.ravelry.com/people/someone">someone</a>""",
        unread: String = "<strong></strong>",
        posts: String = "1",
        status: String? = """<td class="status"><img class="icon_status--read" title="More options"></td>""",
    ) = """<table id="newest_topics"><tbody><tr class="clickable" id="$rowId">
<td>$group</td><td class="preferred">$title</td><td>$starter</td>
<td class="nowrap">Today</td><td class="nowrap">Today</td>
<td class="numeric">$unread</td><td class="numeric">$posts</td>${status.orEmpty()}</tr></tbody></table>"""

    @Test
    fun `a row whose id has no number fails the whole page`() {
        assertFailsWith<BrowseLayoutException> { parse(custom(rowId = "topic_row_x")) }
    }

    @Test
    fun `a row with no title link or an empty one fails the whole page`() {
        assertFailsWith<BrowseLayoutException> { parse(custom(title = "Topic 7")) }
        assertFailsWith<BrowseLayoutException> { parse(custom(title = """<a href="/discuss/g/7"> </a>""")) }
    }

    @Test
    fun `a row with no group link or one outside discuss fails the whole page`() {
        assertFailsWith<BrowseLayoutException> { parse(custom(group = "Some Group")) }
        assertFailsWith<BrowseLayoutException> {
            parse(custom(group = """<a href="https://www.ravelry.com/groups/x">Some Group</a>"""))
        }
    }

    @Test
    fun `a row with an empty starter fails the whole page`() {
        assertFailsWith<BrowseLayoutException> { parse(custom(starter = " ")) }
    }

    @Test
    fun `an unread count that is not a number fails the whole page and a blank one is zero`() {
        assertFailsWith<BrowseLayoutException> { parse(custom(unread = "<strong>many</strong>")) }
        assertEquals(0, parse(custom()).rows.single().unreadCount)
        assertEquals(3, parse(custom(unread = "<strong>3</strong>")).rows.single().unreadCount)
    }

    @Test
    fun `a post count that is not a number fails the whole page`() {
        assertFailsWith<BrowseLayoutException> { parse(custom(posts = "lots")) }
    }

    @Test
    fun `the unread icon is read from its class or from its title and a missing icon is read`() {
        val byClass = custom(status = """<td><img class="o-icon--forum_status_unread" title="x"></td>""")
        val byTitle = custom(status = """<td><img class="other" title="Unread thread, 2 new"></td>""")
        val noIcon = custom(status = """<td></td>""")
        val noCell = custom(status = null)
        assertTrue(parse(byClass).rows.single().unreadIcon)
        assertTrue(parse(byTitle).rows.single().unreadIcon)
        assertFalse(parse(noIcon).rows.single().unreadIcon)
        assertFalse(parse(noCell).rows.single().unreadIcon)
    }

    @Test
    fun `a pager with no current page uses the requested page and with no links ends there`() {
        val pager = """<div class="page_links"><div class="pagination"></div></div>"""
        val parsed = parse(custom() + pager, 4)
        assertEquals(4, parsed.page)
        assertEquals(4, parsed.lastPage)
        assertFalse(parsed.hasMore)
    }

    @Test
    fun `a last page label with no number falls back to the page links`() {
        val pager = """<div class="page_links"><div class="pagination"><span class="page_bar__current">1</span>""" +
            """<span class="pagination__last_page">last</span><a class="page_bar__page">2</a>""" +
            """<a class="page_bar__page">next</a></div></div>"""
        assertEquals(2, parse(custom() + pager).lastPage)
    }

    private fun row(id: Long) = """<tr class="clickable" id="topic_row_$id">
<td><a href="https://www.ravelry.com/discuss/some-group/topics">Some Group</a></td>
<td class="preferred"><a href="/discuss/some-group/$id">Topic $id</a></td>
<td><a href="https://www.ravelry.com/people/someone">someone</a></td>
<td class="nowrap">Today</td><td class="nowrap">Today</td>
<td class="numeric"><strong></strong></td><td class="numeric">1</td>
<td class="status"><img class="icon_status--read" title="More options"></td></tr>"""
}
