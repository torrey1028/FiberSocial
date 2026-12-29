package com.myhobbyislearning.fibersocial.feed.browse

/**
 * Captured pages of `https://www.ravelry.com/discuss/browse` for the step 5 reader (group feed and My Posts). Each
 * value holds the `table#newest_topics` and the `div.page_links` pager blocks, as the page serves them (the pager
 * blocks sit above the table in the page, and below it; here they follow the table).
 */
object BrowsePageFixtures {
    /**
     * `https://www.ravelry.com/discuss/browse?forum_id=50798&status=any&sort=started` (forum id as a number), captured 2026-12-29 as the test account, GET only.
     * 25 rows, no pager. The topics table and the pager blocks only. Replaced: every user name except
     * torrey1028 with `userN` (the test account's own name, which the capture tool had removed, is
     * `testAccount12345`); every topic title outside the test group with `Topic N`; every other group's name and slug (forum column and links) with `Group N` and `group-N`. Topic ids, forum ids, dates,
     * counts, classes, ids and link formats unchanged; no avatars, cookies or tokens.
     */
    const val TEST_GROUP_STARTED_NEWEST: String = """<table class="grid lined bordered clickable linked topics" id="newest_topics">
<thead>
<tr>
<th>

forum
</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=topic+started&amp;status=any">topic</a></th>
<th>

started by
</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=started_&amp;status=any">started</a></th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=replied+started&amp;status=any">latest post</a></th>
<th>unread</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=posts+started&amp;status=any">posts</a></th>
<th></th>
</tr>
</thead>
<tbody>
<tr class="clickable" id="topic_row_4430358">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430358/1-25">Your favorite sock heel</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430358_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430357">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430357/1-25">A color work tip for even tension</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430357_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430356">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430356/1-25#3">Casting on for a first sweater</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430356_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430333">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430333/1-25">Best way to block a lace shawl</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430333_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430331">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430331/1-25#4">Yarn swap at the next meetup</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4430331_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430330">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430330/1-25">Show your first sweater</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430330_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430329">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430329/1-25#2">Favorite stretchy bind off for toe up socks</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong>1</strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430329_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430326">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430326/1-25#3">What is on your needles this week</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430326_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429855">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429855/1-25">Notification test 7 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429855_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429850">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429850/1-25">Notification test 4 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429850_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429843">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429843/1-25#4">Notification test 1 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4429843_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429840">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429840/1-25">QA v1.0.0 test topic - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429840_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429644">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429644/1-25">Link-test-694</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 19, 2026</td>
<td class="nowrap">9 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429644_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429492">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429492/1-25#3">Device-test-2026-12-18T0654Z</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 18, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4429492_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4415501">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4415501/1-25">Test Topic</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">August 10, 2026</td>
<td class="nowrap">4 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4415501_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414035">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4414035/1-25">[iOS] picture icon covers post field</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414035_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414034">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4414034/1-25">Blank bar on iOS UI</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414034_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4413674">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4413674/1-25">Test Title</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 25, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4413674_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4413122">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4413122/1-25#6">Another new topic</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 19, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">6</td>
<td class="status" id="topic_4413122_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411844">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411844/1-25#13">Another test post!</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  7, 2026</td>
<td class="nowrap">7 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4411844_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411820">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411820/1-25">test post no summary</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  6, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong>1</strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4411820_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4411819">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411819">Testing Rich Rendering</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  6, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4411819_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4411594">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411594/1-25#3">Another new topic</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  4, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4411594_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411577">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411577/1-25#11">New topic</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  4, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">11</td>
<td class="status" id="topic_4411577_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411554">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411554/1-25#14">Test topic!</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  3, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">14</td>
<td class="status" id="topic_4411554_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
</tbody>
</table>
"""

    /**
     * `https://www.ravelry.com/discuss/browse?forum_id=50798&status=any&sort=started_` (forum id as a number), captured 2026-12-29 as the test account, GET only.
     * 25 rows, no pager. The topics table and the pager blocks only. Replaced: every user name except
     * torrey1028 with `userN` (the test account's own name, which the capture tool had removed, is
     * `testAccount12345`); every topic title outside the test group with `Topic N`; every other group's name and slug (forum column and links) with `Group N` and `group-N`. Topic ids, forum ids, dates,
     * counts, classes, ids and link formats unchanged; no avatars, cookies or tokens.
     */
    const val TEST_GROUP_STARTED_OLDEST: String = """<table class="grid lined bordered clickable linked topics" id="newest_topics">
<thead>
<tr>
<th>

forum
</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=topic+started_&amp;status=any">topic</a></th>
<th>

started by
</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=started&amp;status=any">started</a></th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=replied+started_&amp;status=any">latest post</a></th>
<th>unread</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=posts+started_&amp;status=any">posts</a></th>
<th></th>
</tr>
</thead>
<tbody>
<tr class="clickable" id="topic_row_4411554">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411554/1-25#14">Test topic!</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  3, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">14</td>
<td class="status" id="topic_4411554_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411577">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411577/1-25#11">New topic</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  4, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">11</td>
<td class="status" id="topic_4411577_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411594">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411594/1-25#3">Another new topic</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  4, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4411594_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411819">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411819">Testing Rich Rendering</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  6, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4411819_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4411820">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411820/1-25">test post no summary</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  6, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong>1</strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4411820_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4411844">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411844/1-25#13">Another test post!</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  7, 2026</td>
<td class="nowrap">7 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4411844_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4413122">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4413122/1-25#6">Another new topic</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 19, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">6</td>
<td class="status" id="topic_4413122_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4413674">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4413674/1-25">Test Title</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 25, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4413674_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414034">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4414034/1-25">Blank bar on iOS UI</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414034_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414035">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4414035/1-25">[iOS] picture icon covers post field</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414035_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4415501">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4415501/1-25">Test Topic</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">August 10, 2026</td>
<td class="nowrap">4 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4415501_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429492">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429492/1-25#3">Device-test-2026-12-18T0654Z</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 18, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4429492_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429644">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429644/1-25">Link-test-694</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 19, 2026</td>
<td class="nowrap">9 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429644_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429840">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429840/1-25">QA v1.0.0 test topic - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429840_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429843">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429843/1-25#4">Notification test 1 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4429843_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429850">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429850/1-25">Notification test 4 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429850_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429855">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429855/1-25">Notification test 7 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429855_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430326">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430326/1-25#3">What is on your needles this week</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430326_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430329">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430329/1-25#2">Favorite stretchy bind off for toe up socks</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong>1</strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430329_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430330">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430330/1-25">Show your first sweater</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430330_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430331">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430331/1-25#4">Yarn swap at the next meetup</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4430331_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430333">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430333/1-25">Best way to block a lace shawl</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430333_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430356">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430356/1-25#3">Casting on for a first sweater</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430356_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430357">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430357/1-25">A color work tip for even tension</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430357_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430358">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430358/1-25">Your favorite sock heel</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430358_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
</tbody>
</table>
"""

    /**
     * `https://www.ravelry.com/discuss/browse?forum_id=50798&status=any&sort=replied` (forum id as a number), captured 2026-12-29 as the test account, GET only.
     * 25 rows, no pager. The topics table and the pager blocks only. Replaced: every user name except
     * torrey1028 with `userN` (the test account's own name, which the capture tool had removed, is
     * `testAccount12345`); every topic title outside the test group with `Topic N`; every other group's name and slug (forum column and links) with `Group N` and `group-N`. Topic ids, forum ids, dates,
     * counts, classes, ids and link formats unchanged; no avatars, cookies or tokens.
     */
    const val TEST_GROUP_REPLIED: String = """<table class="grid lined bordered clickable linked topics" id="newest_topics">
<thead>
<tr>
<th>

forum
</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=topic+replied&amp;status=any">topic</a></th>
<th>

started by
</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=started+replied&amp;status=any">started</a></th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=replied_&amp;status=any">latest post</a></th>
<th>unread</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=posts+replied&amp;status=any">posts</a></th>
<th></th>
</tr>
</thead>
<tbody>
<tr class="clickable" id="topic_row_4411844">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411844/1-25#13">Another test post!</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  7, 2026</td>
<td class="nowrap">7 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4411844_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430356">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430356/1-25#3">Casting on for a first sweater</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430356_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430358">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430358/1-25">Your favorite sock heel</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430358_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430357">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430357/1-25">A color work tip for even tension</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430357_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430331">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430331/1-25#4">Yarn swap at the next meetup</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4430331_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430329">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430329/1-25#2">Favorite stretchy bind off for toe up socks</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong>1</strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430329_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430326">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430326/1-25#3">What is on your needles this week</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430326_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430333">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430333/1-25">Best way to block a lace shawl</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430333_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430330">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430330/1-25">Show your first sweater</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430330_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429843">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429843/1-25#4">Notification test 1 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4429843_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429855">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429855/1-25">Notification test 7 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429855_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429850">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429850/1-25">Notification test 4 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429850_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429840">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429840/1-25">QA v1.0.0 test topic - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429840_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429492">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429492/1-25#3">Device-test-2026-12-18T0654Z</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 18, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4429492_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429644">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429644/1-25">Link-test-694</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 19, 2026</td>
<td class="nowrap">9 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429644_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4415501">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4415501/1-25">Test Topic</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">August 10, 2026</td>
<td class="nowrap">4 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4415501_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414035">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4414035/1-25">[iOS] picture icon covers post field</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414035_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414034">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4414034/1-25">Blank bar on iOS UI</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414034_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4413674">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4413674/1-25">Test Title</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 25, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4413674_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4413122">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4413122/1-25#6">Another new topic</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 19, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">6</td>
<td class="status" id="topic_4413122_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411577">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411577/1-25#11">New topic</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  4, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">11</td>
<td class="status" id="topic_4411577_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411554">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411554/1-25#14">Test topic!</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  3, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">14</td>
<td class="status" id="topic_4411554_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411820">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411820/1-25">test post no summary</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  6, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong>1</strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4411820_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4411819">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411819">Testing Rich Rendering</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  6, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4411819_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4411594">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411594/1-25#3">Another new topic</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  4, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4411594_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
</tbody>
</table>
"""

    /**
     * `https://www.ravelry.com/discuss/browse?forum_id=50798&status=unread&sort=started` (forum id as a number), captured 2026-12-29 as the test account, GET only.
     * 2 rows, no pager. The topics table and the pager blocks only. Replaced: every user name except
     * torrey1028 with `userN` (the test account's own name, which the capture tool had removed, is
     * `testAccount12345`); every topic title outside the test group with `Topic N`; every other group's name and slug (forum column and links) with `Group N` and `group-N`. Topic ids, forum ids, dates,
     * counts, classes, ids and link formats unchanged; no avatars, cookies or tokens.
     */
    const val TEST_GROUP_UNREAD: String = """<table class="grid lined bordered clickable linked topics" id="newest_topics">
<thead>
<tr>
<th>

forum
</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=topic+started&amp;status=unread">topic</a></th>
<th>

started by
</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=started_&amp;status=unread">started</a></th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=replied+started&amp;status=unread">latest post</a></th>
<th>unread</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=posts+started&amp;status=unread">posts</a></th>
<th></th>
</tr>
</thead>
<tbody>
<tr class="clickable" id="topic_row_4411820">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411820/1-25">test post no summary</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  6, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong>1</strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4411820_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4411819">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411819">Testing Rich Rendering</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  6, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4411819_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
</tbody>
</table>
"""

    /**
     * `https://www.ravelry.com/discuss/browse?forum_id=50798&status=mine&sort=started` (forum id as a number), captured 2026-12-29 as the test account, GET only.
     * 19 rows, no pager. The topics table and the pager blocks only. Replaced: every user name except
     * torrey1028 with `userN` (the test account's own name, which the capture tool had removed, is
     * `testAccount12345`); every topic title outside the test group with `Topic N`; every other group's name and slug (forum column and links) with `Group N` and `group-N`. Topic ids, forum ids, dates,
     * counts, classes, ids and link formats unchanged; no avatars, cookies or tokens.
     */
    const val TEST_GROUP_MINE: String = """<table class="grid lined bordered clickable linked topics" id="newest_topics">
<thead>
<tr>
<th>

forum
</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=topic+started&amp;status=mine">topic</a></th>
<th>

started by
</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=started_&amp;status=mine">started</a></th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=replied+started&amp;status=mine">latest post</a></th>
<th>unread</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=posts+started&amp;status=mine">posts</a></th>
<th></th>
</tr>
</thead>
<tbody>
<tr class="clickable" id="topic_row_4430358">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430358/1-25">Your favorite sock heel</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430358_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430357">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430357/1-25">A color work tip for even tension</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430357_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430356">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430356/1-25#3">Casting on for a first sweater</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430356_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430333">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430333/1-25">Best way to block a lace shawl</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430333_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430331">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430331/1-25#4">Yarn swap at the next meetup</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4430331_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430330">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430330/1-25">Show your first sweater</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430330_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430329">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430329/1-25#2">Favorite stretchy bind off for toe up socks</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong>1</strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430329_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430326">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430326/1-25#3">What is on your needles this week</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430326_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429855">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429855/1-25">Notification test 7 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429855_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429850">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429850/1-25">Notification test 4 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429850_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429843">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429843/1-25#4">Notification test 1 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4429843_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429840">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429840/1-25">QA v1.0.0 test topic - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429840_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429644">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429644/1-25">Link-test-694</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 19, 2026</td>
<td class="nowrap">9 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429644_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429492">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429492/1-25#3">Device-test-2026-12-18T0654Z</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 18, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4429492_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4415501">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4415501/1-25">Test Topic</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">August 10, 2026</td>
<td class="nowrap">4 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4415501_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414035">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4414035/1-25">[iOS] picture icon covers post field</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414035_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414034">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4414034/1-25">Blank bar on iOS UI</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414034_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4413674">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4413674/1-25">Test Title</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 25, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4413674_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4413122">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4413122/1-25#6">Another new topic</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 19, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">6</td>
<td class="status" id="topic_4413122_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
</tbody>
</table>
"""

    /**
     * `https://www.ravelry.com/discuss/browse?forum_id=5&status=any&sort=started` (forum id as a number), captured 2026-12-29 as the test account, GET only.
     * 50 rows, 2 pager block(s). The topics table and the pager blocks only. Replaced: every user name except
     * torrey1028 with `userN` (the test account's own name, which the capture tool had removed, is
     * `testAccount12345`); every topic title outside the test group with `Topic N`; every other group's name and slug (forum column and links) with `Group N` and `group-N`. Topic ids, forum ids, dates,
     * counts, classes, ids and link formats unchanged; no avatars, cookies or tokens.
     */
    const val LARGE_GROUP_PAGE_1: String = """<table class="grid lined bordered clickable linked topics" id="newest_topics">
<thead>
<tr>
<th>

forum
</th>
<th><a href="/discuss/browse?forum_id=5&amp;sort=topic+started&amp;status=any">topic</a></th>
<th>

started by
</th>
<th><a href="/discuss/browse?forum_id=5&amp;sort=started_&amp;status=any">started</a></th>
<th><a href="/discuss/browse?forum_id=5&amp;sort=replied+started&amp;status=any">latest post</a></th>
<th>unread</th>
<th><a href="/discuss/browse?forum_id=5&amp;sort=posts+started&amp;status=any">posts</a></th>
<th></th>
</tr>
</thead>
<tbody>
<tr class="clickable" id="topic_row_4430671">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430671">Topic 1</a></td>
<td><a href="https://www.ravelry.com/people/user1">user1</a></td>
<td class="nowrap">Today</td>
<td class="nowrap">44 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">11</td>
<td class="status" id="topic_4430671_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430670">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430670">Topic 2</a></td>
<td><a href="https://www.ravelry.com/people/user2">user2</a></td>
<td class="nowrap">Today</td>
<td class="nowrap">40 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430670_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430645">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430645">Topic 3</a></td>
<td><a href="https://www.ravelry.com/people/user3">user3</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">1 hour ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">14</td>
<td class="status" id="topic_4430645_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430625">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430625">Topic 4</a></td>
<td><a href="https://www.ravelry.com/people/user4">user4</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">6 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4430625_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430551">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430551">Topic 5</a></td>
<td><a href="https://www.ravelry.com/people/user5">user5</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">13 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430551_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430543">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430543">Topic 6</a></td>
<td><a href="https://www.ravelry.com/people/user6">user6</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">6 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4430543_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430494">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430494">Topic 7</a></td>
<td><a href="https://www.ravelry.com/people/user7">user7</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">2 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">25</td>
<td class="status" id="topic_4430494_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430493">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430493">Topic 8</a></td>
<td><a href="https://www.ravelry.com/people/user8">user8</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">1 day ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430493_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430489">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430489">Topic 9</a></td>
<td><a href="https://www.ravelry.com/people/user9">user9</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">10 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8</td>
<td class="status" id="topic_4430489_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430264">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430264">Topic 10</a></td>
<td><a href="https://www.ravelry.com/people/user10">user10</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430264_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430228">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430228">Topic 11</a></td>
<td><a href="https://www.ravelry.com/people/user11">user11</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">1 day ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4430228_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430225">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430225">Topic 12</a></td>
<td><a href="https://www.ravelry.com/people/user12">user12</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4430225_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430187">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430187">Topic 13</a></td>
<td><a href="https://www.ravelry.com/people/user13">user13</a></td>
<td class="nowrap">December 25, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8</td>
<td class="status" id="topic_4430187_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430099">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430099">Topic 14</a></td>
<td><a href="https://www.ravelry.com/people/user14">user14</a></td>
<td class="nowrap">December 24, 2026</td>
<td class="nowrap">3 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">9</td>
<td class="status" id="topic_4430099_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430070">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430070">Topic 15</a></td>
<td><a href="https://www.ravelry.com/people/user15">user15</a></td>
<td class="nowrap">December 24, 2026</td>
<td class="nowrap">3 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">10</td>
<td class="status" id="topic_4430070_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429948">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429948">Topic 16</a></td>
<td><a href="https://www.ravelry.com/people/user16">user16</a></td>
<td class="nowrap">December 22, 2026</td>
<td class="nowrap">5 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4429948_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429891">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429891">Topic 17</a></td>
<td><a href="https://www.ravelry.com/people/user17">user17</a></td>
<td class="nowrap">December 22, 2026</td>
<td class="nowrap">5 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4429891_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429876">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429876">Topic 18</a></td>
<td><a href="https://www.ravelry.com/people/user18">user18</a></td>
<td class="nowrap">December 22, 2026</td>
<td class="nowrap">5 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">25</td>
<td class="status" id="topic_4429876_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429869">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429869">Topic 19</a></td>
<td><a href="https://www.ravelry.com/people/user19">user19</a></td>
<td class="nowrap">December 22, 2026</td>
<td class="nowrap">1 day ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">18</td>
<td class="status" id="topic_4429869_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429799">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429799">Topic 20</a></td>
<td><a href="https://www.ravelry.com/people/user20">user20</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4429799_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429737">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429737">Topic 21</a></td>
<td><a href="https://www.ravelry.com/people/user21">user21</a></td>
<td class="nowrap">December 20, 2026</td>
<td class="nowrap">4 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4429737_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429726">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429726">Topic 22</a></td>
<td><a href="https://www.ravelry.com/people/user22">user22</a></td>
<td class="nowrap">December 20, 2026</td>
<td class="nowrap">8 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429726_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429702">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429702">Topic 23</a></td>
<td><a href="https://www.ravelry.com/people/user23">user23</a></td>
<td class="nowrap">December 20, 2026</td>
<td class="nowrap">8 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429702_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429631">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429631">Topic 24</a></td>
<td><a href="https://www.ravelry.com/people/user24">user24</a></td>
<td class="nowrap">December 19, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">19</td>
<td class="status" id="topic_4429631_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429621">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429621">Topic 25</a></td>
<td><a href="https://www.ravelry.com/people/user25">user25</a></td>
<td class="nowrap">December 19, 2026</td>
<td class="nowrap">8 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4429621_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429581">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429581">Topic 26</a></td>
<td><a href="https://www.ravelry.com/people/user26">user26</a></td>
<td class="nowrap">December 18, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">22</td>
<td class="status" id="topic_4429581_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429467">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429467">Topic 27</a></td>
<td><a href="https://www.ravelry.com/people/user27">user27</a></td>
<td class="nowrap">December 18, 2026</td>
<td class="nowrap">10 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4429467_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429420">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429420">Topic 28</a></td>
<td><a href="https://www.ravelry.com/people/user28">user28</a></td>
<td class="nowrap">December 17, 2026</td>
<td class="nowrap">10 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">27</td>
<td class="status" id="topic_4429420_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429362">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429362">Topic 29</a></td>
<td><a href="https://www.ravelry.com/people/user22">user22</a></td>
<td class="nowrap">December 16, 2026</td>
<td class="nowrap">12 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429362_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429298">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429298">Topic 30</a></td>
<td><a href="https://www.ravelry.com/people/user29">user29</a></td>
<td class="nowrap">December 16, 2026</td>
<td class="nowrap">13 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429298_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429265">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429265">Topic 31</a></td>
<td><a href="https://www.ravelry.com/people/user30">user30</a></td>
<td class="nowrap">December 15, 2026</td>
<td class="nowrap">12 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">21</td>
<td class="status" id="topic_4429265_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429234">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429234">Topic 32</a></td>
<td><a href="https://www.ravelry.com/people/user31">user31</a></td>
<td class="nowrap">December 15, 2026</td>
<td class="nowrap">13 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">12</td>
<td class="status" id="topic_4429234_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429157">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429157">Topic 33</a></td>
<td><a href="https://www.ravelry.com/people/user32">user32</a></td>
<td class="nowrap">December 14, 2026</td>
<td class="nowrap">12 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4429157_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429112">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429112">Topic 34</a></td>
<td><a href="https://www.ravelry.com/people/user33">user33</a></td>
<td class="nowrap">December 14, 2026</td>
<td class="nowrap">12 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4429112_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429029">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429029">Topic 35</a></td>
<td><a href="https://www.ravelry.com/people/user34">user34</a></td>
<td class="nowrap">December 13, 2026</td>
<td class="nowrap">15 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">6</td>
<td class="status" id="topic_4429029_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429015">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429015">Topic 36</a></td>
<td><a href="https://www.ravelry.com/people/user35">user35</a></td>
<td class="nowrap">December 13, 2026</td>
<td class="nowrap">13 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">17</td>
<td class="status" id="topic_4429015_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428992">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428992">Topic 37</a></td>
<td><a href="https://www.ravelry.com/people/user36">user36</a></td>
<td class="nowrap">December 12, 2026</td>
<td class="nowrap">15 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">11</td>
<td class="status" id="topic_4428992_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428936">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428936">Topic 38</a></td>
<td><a href="https://www.ravelry.com/people/user37">user37</a></td>
<td class="nowrap">December 12, 2026</td>
<td class="nowrap">14 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4428936_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428737">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428737">Topic 39</a></td>
<td><a href="https://www.ravelry.com/people/user38">user38</a></td>
<td class="nowrap">December 10, 2026</td>
<td class="nowrap">17 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">15</td>
<td class="status" id="topic_4428737_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428708">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428708">Topic 40</a></td>
<td><a href="https://www.ravelry.com/people/user39">user39</a></td>
<td class="nowrap">December  9, 2026</td>
<td class="nowrap">3 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">41</td>
<td class="status" id="topic_4428708_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428671">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428671">Topic 41</a></td>
<td><a href="https://www.ravelry.com/people/user40">user40</a></td>
<td class="nowrap">December  9, 2026</td>
<td class="nowrap">16 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">22</td>
<td class="status" id="topic_4428671_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428667">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428667">Topic 42</a></td>
<td><a href="https://www.ravelry.com/people/user41">user41</a></td>
<td class="nowrap">December  9, 2026</td>
<td class="nowrap">22 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4428667_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428625">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428625">Topic 43</a></td>
<td><a href="https://www.ravelry.com/people/user42">user42</a></td>
<td class="nowrap">December  9, 2026</td>
<td class="nowrap">19 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8</td>
<td class="status" id="topic_4428625_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428608">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428608">Topic 44</a></td>
<td><a href="https://www.ravelry.com/people/user43">user43</a></td>
<td class="nowrap">December  9, 2026</td>
<td class="nowrap">17 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">9</td>
<td class="status" id="topic_4428608_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428591">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428591">Topic 147</a></td>
<td><a href="https://www.ravelry.com/people/user44">user44</a></td>
<td class="nowrap">December  8, 2026</td>
<td class="nowrap">20 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4428591_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428590">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428590">Topic 45</a></td>
<td><a href="https://www.ravelry.com/people/user45">user45</a></td>
<td class="nowrap">December  8, 2026</td>
<td class="nowrap">17 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">20</td>
<td class="status" id="topic_4428590_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428580">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428580">Topic 46</a></td>
<td><a href="https://www.ravelry.com/people/user46">user46</a></td>
<td class="nowrap">December  8, 2026</td>
<td class="nowrap">20 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4428580_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428463">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428463">Topic 47</a></td>
<td><a href="https://www.ravelry.com/people/user47">user47</a></td>
<td class="nowrap">December  7, 2026</td>
<td class="nowrap">19 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">9</td>
<td class="status" id="topic_4428463_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428459">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428459">Topic 48</a></td>
<td><a href="https://www.ravelry.com/people/user47">user47</a></td>
<td class="nowrap">December  7, 2026</td>
<td class="nowrap">21 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4428459_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428373">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428373">Topic 49</a></td>
<td><a href="https://www.ravelry.com/people/user48">user48</a></td>
<td class="nowrap">December  6, 2026</td>
<td class="nowrap">20 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">15</td>
<td class="status" id="topic_4428373_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
</tbody>
</table>
<div class="page_links"><div class="previous_page previous_page--empty">&nbsp;</div><div class="pagination"><span aria-current="page" class="page_bar__current">1</span> <a href="?forum_id=5&amp;page=2&amp;sort=started&amp;status=any" class="page_bar__page">2</a> <span class="ellipsis">...</span> <a href="?forum_id=5&amp;page=43&amp;sort=started&amp;status=any" class="page_bar__page">43</a> <span class="pagination__last_page">of 43</span><select class="page_bar__hopper hopper" id="hopper_1" onkeydown="R.utils.loadHopper(this, 1, 43, &quot;?forum_id=5&amp;sort=started&amp;status=any&amp;page=&quot;);" onmouseover="R.utils.loadHopper(this, 1, 43, &quot;?forum_id=5&amp;sort=started&amp;status=any&amp;page=&quot;);" onchange="navigateWithSelect(this);"><option></option></select><label class="page_bar__hopper__label" for="hopper_1" aria-label="Jump to a page"></label></div><a href="?forum_id=5&amp;page=2&amp;sort=started&amp;status=any" class="next_page"><span class="rsp_hidden">Next</span> →</a></div>
<div class="page_links"><div class="previous_page previous_page--empty">&nbsp;</div><div class="pagination"><span aria-current="page" class="page_bar__current">1</span> <a href="?forum_id=5&amp;page=2&amp;sort=started&amp;status=any" class="page_bar__page">2</a> <span class="ellipsis">...</span> <a href="?forum_id=5&amp;page=43&amp;sort=started&amp;status=any" class="page_bar__page">43</a> <span class="pagination__last_page">of 43</span><select class="page_bar__hopper hopper" id="hopper_2" onkeydown="R.utils.loadHopper(this, 1, 43, &quot;?forum_id=5&amp;sort=started&amp;status=any&amp;page=&quot;);" onmouseover="R.utils.loadHopper(this, 1, 43, &quot;?forum_id=5&amp;sort=started&amp;status=any&amp;page=&quot;);" onchange="navigateWithSelect(this);"><option></option></select><label class="page_bar__hopper__label" for="hopper_2" aria-label="Jump to a page"></label></div><a href="?forum_id=5&amp;page=2&amp;sort=started&amp;status=any" class="next_page"><span class="rsp_hidden">Next</span> →</a></div>"""

    /**
     * `https://www.ravelry.com/discuss/browse?forum_id=5&status=any&sort=started&page=2` (forum id as a number), captured 2026-12-29 as the test account, GET only.
     * 50 rows, 2 pager block(s). The topics table and the pager blocks only. Replaced: every user name except
     * torrey1028 with `userN` (the test account's own name, which the capture tool had removed, is
     * `testAccount12345`); every topic title outside the test group with `Topic N`; every other group's name and slug (forum column and links) with `Group N` and `group-N`. Topic ids, forum ids, dates,
     * counts, classes, ids and link formats unchanged; no avatars, cookies or tokens.
     */
    const val LARGE_GROUP_PAGE_2: String = """<table class="grid lined bordered clickable linked topics" id="newest_topics">
<thead>
<tr>
<th>

forum
</th>
<th><a href="/discuss/browse?forum_id=5&amp;sort=topic+started&amp;status=any">topic</a></th>
<th>

started by
</th>
<th><a href="/discuss/browse?forum_id=5&amp;sort=started_&amp;status=any">started</a></th>
<th><a href="/discuss/browse?forum_id=5&amp;sort=replied+started&amp;status=any">latest post</a></th>
<th>unread</th>
<th><a href="/discuss/browse?forum_id=5&amp;sort=posts+started&amp;status=any">posts</a></th>
<th></th>
</tr>
</thead>
<tbody>
<tr class="clickable" id="topic_row_4428357">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428357">Topic 50</a></td>
<td><a href="https://www.ravelry.com/people/user49">user49</a></td>
<td class="nowrap">December  6, 2026</td>
<td class="nowrap">22 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4428357_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428339">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428339">Topic 51</a></td>
<td><a href="https://www.ravelry.com/people/user50">user50</a></td>
<td class="nowrap">December  6, 2026</td>
<td class="nowrap">4 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">27</td>
<td class="status" id="topic_4428339_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428334">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428334">Topic 52</a></td>
<td><a href="https://www.ravelry.com/people/user51">user51</a></td>
<td class="nowrap">December  6, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">9</td>
<td class="status" id="topic_4428334_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428182">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428182">Topic 53</a></td>
<td><a href="https://www.ravelry.com/people/user52">user52</a></td>
<td class="nowrap">December  4, 2026</td>
<td class="nowrap">23 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">18</td>
<td class="status" id="topic_4428182_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428104">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428104">Topic 54</a></td>
<td><a href="https://www.ravelry.com/people/user53">user53</a></td>
<td class="nowrap">December  4, 2026</td>
<td class="nowrap">22 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">17</td>
<td class="status" id="topic_4428104_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427997">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427997">Topic 55</a></td>
<td><a href="https://www.ravelry.com/people/user54">user54</a></td>
<td class="nowrap">December  3, 2026</td>
<td class="nowrap">12 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">27</td>
<td class="status" id="topic_4427997_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427957">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427957">Topic 56</a></td>
<td><a href="https://www.ravelry.com/people/user55">user55</a></td>
<td class="nowrap">December  2, 2026</td>
<td class="nowrap">25 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">27</td>
<td class="status" id="topic_4427957_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427665">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427665">Topic 57</a></td>
<td><a href="https://www.ravelry.com/people/user56">user56</a></td>
<td class="nowrap">November 30, 2026</td>
<td class="nowrap">28 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4427665_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427639">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427639">Topic 58</a></td>
<td><a href="https://www.ravelry.com/people/user57">user57</a></td>
<td class="nowrap">November 30, 2026</td>
<td class="nowrap">26 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">7</td>
<td class="status" id="topic_4427639_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427556">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427556">Topic 59</a></td>
<td><a href="https://www.ravelry.com/people/user58">user58</a></td>
<td class="nowrap">November 30, 2026</td>
<td class="nowrap">26 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">9</td>
<td class="status" id="topic_4427556_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427531">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427531">Topic 60</a></td>
<td><a href="https://www.ravelry.com/people/user59">user59</a></td>
<td class="nowrap">November 29, 2026</td>
<td class="nowrap">28 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">7</td>
<td class="status" id="topic_4427531_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427508">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427508">Topic 61</a></td>
<td><a href="https://www.ravelry.com/people/user60">user60</a></td>
<td class="nowrap">November 29, 2026</td>
<td class="nowrap">27 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">7</td>
<td class="status" id="topic_4427508_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427430">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427430">Topic 62</a></td>
<td><a href="https://www.ravelry.com/people/user61">user61</a></td>
<td class="nowrap">November 28, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4427430_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427387">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427387">Topic 63</a></td>
<td><a href="https://www.ravelry.com/people/user62">user62</a></td>
<td class="nowrap">November 28, 2026</td>
<td class="nowrap">25 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">18</td>
<td class="status" id="topic_4427387_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427303">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427303">Topic 64</a></td>
<td><a href="https://www.ravelry.com/people/user63">user63</a></td>
<td class="nowrap">November 27, 2026</td>
<td class="nowrap">27 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">10</td>
<td class="status" id="topic_4427303_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427283">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427283">Topic 65</a></td>
<td><a href="https://www.ravelry.com/people/user64">user64</a></td>
<td class="nowrap">November 27, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">12</td>
<td class="status" id="topic_4427283_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427282">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427282">Topic 65</a></td>
<td><a href="https://www.ravelry.com/people/user64">user64</a></td>
<td class="nowrap">November 27, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4427282_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427279">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427279">Topic 66</a></td>
<td><a href="https://www.ravelry.com/people/user65">user65</a></td>
<td class="nowrap">November 27, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">7</td>
<td class="status" id="topic_4427279_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427264">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427264">Topic 67</a></td>
<td><a href="https://www.ravelry.com/people/user66">user66</a></td>
<td class="nowrap">November 27, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8</td>
<td class="status" id="topic_4427264_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427203">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427203">Topic 68</a></td>
<td><a href="https://www.ravelry.com/people/user67">user67</a></td>
<td class="nowrap">November 26, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">9</td>
<td class="status" id="topic_4427203_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427134">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427134">Topic 69</a></td>
<td><a href="https://www.ravelry.com/people/user68">user68</a></td>
<td class="nowrap">November 26, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">9</td>
<td class="status" id="topic_4427134_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427103">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4427103">Topic 70</a></td>
<td><a href="https://www.ravelry.com/people/user69">user69</a></td>
<td class="nowrap">November 25, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4427103_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426915">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426915">Topic 71</a></td>
<td><a href="https://www.ravelry.com/people/user70">user70</a></td>
<td class="nowrap">November 23, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4426915_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426911">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426911">Topic 72</a></td>
<td><a href="https://www.ravelry.com/people/user71">user71</a></td>
<td class="nowrap">November 23, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4426911_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426833">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426833">Topic 73</a></td>
<td><a href="https://www.ravelry.com/people/user72">user72</a></td>
<td class="nowrap">November 23, 2026</td>
<td class="nowrap">29 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">35</td>
<td class="status" id="topic_4426833_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426819">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426819">Topic 74</a></td>
<td><a href="https://www.ravelry.com/people/user73">user73</a></td>
<td class="nowrap">November 22, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8</td>
<td class="status" id="topic_4426819_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426810">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426810">Topic 75</a></td>
<td><a href="https://www.ravelry.com/people/user74">user74</a></td>
<td class="nowrap">November 22, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">12</td>
<td class="status" id="topic_4426810_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426797">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426797">Topic 76</a></td>
<td><a href="https://www.ravelry.com/people/user75">user75</a></td>
<td class="nowrap">November 22, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4426797_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426796">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426796">Topic 77</a></td>
<td><a href="https://www.ravelry.com/people/user76">user76</a></td>
<td class="nowrap">November 22, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">18</td>
<td class="status" id="topic_4426796_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426785">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426785">Topic 78</a></td>
<td><a href="https://www.ravelry.com/people/user77">user77</a></td>
<td class="nowrap">November 22, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">9</td>
<td class="status" id="topic_4426785_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426781">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426781">Topic 79</a></td>
<td><a href="https://www.ravelry.com/people/user78">user78</a></td>
<td class="nowrap">November 22, 2026</td>
<td class="nowrap">14 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">23</td>
<td class="status" id="topic_4426781_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426705">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426705">Topic 80</a></td>
<td><a href="https://www.ravelry.com/people/user79">user79</a></td>
<td class="nowrap">November 21, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">17</td>
<td class="status" id="topic_4426705_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426526">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426526">Topic 81</a></td>
<td><a href="https://www.ravelry.com/people/user80">user80</a></td>
<td class="nowrap">November 19, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8</td>
<td class="status" id="topic_4426526_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426505">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426505">Topic 82</a></td>
<td><a href="https://www.ravelry.com/people/user81">user81</a></td>
<td class="nowrap">November 19, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4426505_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426294">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426294">Topic 83</a></td>
<td><a href="https://www.ravelry.com/people/user82">user82</a></td>
<td class="nowrap">November 17, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">18</td>
<td class="status" id="topic_4426294_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426268">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426268">Topic 84</a></td>
<td><a href="https://www.ravelry.com/people/user83">user83</a></td>
<td class="nowrap">November 17, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4426268_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426252">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426252">Topic 85</a></td>
<td><a href="https://www.ravelry.com/people/user84">user84</a></td>
<td class="nowrap">November 17, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4426252_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426236">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426236">Topic 86</a></td>
<td><a href="https://www.ravelry.com/people/user85">user85</a></td>
<td class="nowrap">November 17, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4426236_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426228">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426228">Topic 87</a></td>
<td><a href="https://www.ravelry.com/people/user86">user86</a></td>
<td class="nowrap">November 17, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4426228_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426204">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426204">Topic 88</a></td>
<td><a href="https://www.ravelry.com/people/user87">user87</a></td>
<td class="nowrap">November 16, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">23</td>
<td class="status" id="topic_4426204_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426195">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426195">Topic 89</a></td>
<td><a href="https://www.ravelry.com/people/user88">user88</a></td>
<td class="nowrap">November 16, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8</td>
<td class="status" id="topic_4426195_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426167">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426167">Topic 90</a></td>
<td><a href="https://www.ravelry.com/people/user89">user89</a></td>
<td class="nowrap">November 16, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">10</td>
<td class="status" id="topic_4426167_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426139">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426139">Topic 91</a></td>
<td><a href="https://www.ravelry.com/people/user90">user90</a></td>
<td class="nowrap">November 16, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4426139_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426123">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426123">Topic 92</a></td>
<td><a href="https://www.ravelry.com/people/user91">user91</a></td>
<td class="nowrap">November 16, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4426123_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426099">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426099">Topic 93</a></td>
<td><a href="https://www.ravelry.com/people/user92">user92</a></td>
<td class="nowrap">November 16, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8</td>
<td class="status" id="topic_4426099_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426090">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426090">Topic 94</a></td>
<td><a href="https://www.ravelry.com/people/user93">user93</a></td>
<td class="nowrap">November 15, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4426090_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4426072">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4426072">Topic 95</a></td>
<td><a href="https://www.ravelry.com/people/user94">user94</a></td>
<td class="nowrap">November 15, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">7</td>
<td class="status" id="topic_4426072_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4425986">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4425986">Topic 96</a></td>
<td><a href="https://www.ravelry.com/people/user27">user27</a></td>
<td class="nowrap">November 15, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4425986_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4425970">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4425970">Topic 97</a></td>
<td><a href="https://www.ravelry.com/people/user95">user95</a></td>
<td class="nowrap">November 14, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">6</td>
<td class="status" id="topic_4425970_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4425858">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4425858">Topic 98</a></td>
<td><a href="https://www.ravelry.com/people/user96">user96</a></td>
<td class="nowrap">November 13, 2026</td>
<td class="nowrap">~1 month ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">7</td>
<td class="status" id="topic_4425858_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
</tbody>
</table>
<div class="page_links"><a href="?forum_id=5&amp;page=1&amp;sort=started&amp;status=any" class="previous_page">← <span class="rsp_hidden">Previous</span></a><div class="pagination"><a href="?forum_id=5&amp;page=1&amp;sort=started&amp;status=any" class="page_bar__page">1</a> <span aria-current="page" class="page_bar__current">2</span> <a href="?forum_id=5&amp;page=3&amp;sort=started&amp;status=any" class="page_bar__page">3</a> <span class="ellipsis">...</span> <a href="?forum_id=5&amp;page=43&amp;sort=started&amp;status=any" class="page_bar__page">43</a> <span class="pagination__last_page">of 43</span><select class="page_bar__hopper hopper" id="hopper_1" onkeydown="R.utils.loadHopper(this, 1, 43, &quot;?forum_id=5&amp;sort=started&amp;status=any&amp;page=&quot;);" onmouseover="R.utils.loadHopper(this, 1, 43, &quot;?forum_id=5&amp;sort=started&amp;status=any&amp;page=&quot;);" onchange="navigateWithSelect(this);"><option></option></select><label class="page_bar__hopper__label" for="hopper_1" aria-label="Jump to a page"></label></div><a href="?forum_id=5&amp;page=3&amp;sort=started&amp;status=any" class="next_page"><span class="rsp_hidden">Next</span> →</a></div>
<div class="page_links"><a href="?forum_id=5&amp;page=1&amp;sort=started&amp;status=any" class="previous_page">← <span class="rsp_hidden">Previous</span></a><div class="pagination"><a href="?forum_id=5&amp;page=1&amp;sort=started&amp;status=any" class="page_bar__page">1</a> <span aria-current="page" class="page_bar__current">2</span> <a href="?forum_id=5&amp;page=3&amp;sort=started&amp;status=any" class="page_bar__page">3</a> <span class="ellipsis">...</span> <a href="?forum_id=5&amp;page=43&amp;sort=started&amp;status=any" class="page_bar__page">43</a> <span class="pagination__last_page">of 43</span><select class="page_bar__hopper hopper" id="hopper_2" onkeydown="R.utils.loadHopper(this, 1, 43, &quot;?forum_id=5&amp;sort=started&amp;status=any&amp;page=&quot;);" onmouseover="R.utils.loadHopper(this, 1, 43, &quot;?forum_id=5&amp;sort=started&amp;status=any&amp;page=&quot;);" onchange="navigateWithSelect(this);"><option></option></select><label class="page_bar__hopper__label" for="hopper_2" aria-label="Jump to a page"></label></div><a href="?forum_id=5&amp;page=3&amp;sort=started&amp;status=any" class="next_page"><span class="rsp_hidden">Next</span> →</a></div>"""

    /**
     * `https://www.ravelry.com/discuss/browse?forum_id=5&status=unread&sort=started` (forum id as a number), captured 2026-12-29 as the test account, GET only.
     * 50 rows, 2 pager block(s). The topics table and the pager blocks only. Replaced: every user name except
     * torrey1028 with `userN` (the test account's own name, which the capture tool had removed, is
     * `testAccount12345`); every topic title outside the test group with `Topic N`; every other group's name and slug (forum column and links) with `Group N` and `group-N`. Topic ids, forum ids, dates,
     * counts, classes, ids and link formats unchanged; no avatars, cookies or tokens.
     */
    const val LARGE_GROUP_UNREAD_PAGE_1: String = """<table class="grid lined bordered clickable linked topics" id="newest_topics">
<thead>
<tr>
<th>

forum
</th>
<th><a href="/discuss/browse?forum_id=5&amp;sort=topic+started&amp;status=unread">topic</a></th>
<th>

started by
</th>
<th><a href="/discuss/browse?forum_id=5&amp;sort=started_&amp;status=unread">started</a></th>
<th><a href="/discuss/browse?forum_id=5&amp;sort=replied+started&amp;status=unread">latest post</a></th>
<th>unread</th>
<th><a href="/discuss/browse?forum_id=5&amp;sort=posts+started&amp;status=unread">posts</a></th>
<th></th>
</tr>
</thead>
<tbody>
<tr class="clickable" id="topic_row_4430671">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430671">Topic 1</a></td>
<td><a href="https://www.ravelry.com/people/user1">user1</a></td>
<td class="nowrap">Today</td>
<td class="nowrap">44 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">11</td>
<td class="status" id="topic_4430671_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430670">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430670">Topic 2</a></td>
<td><a href="https://www.ravelry.com/people/user2">user2</a></td>
<td class="nowrap">Today</td>
<td class="nowrap">40 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430670_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430645">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430645">Topic 3</a></td>
<td><a href="https://www.ravelry.com/people/user3">user3</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">1 hour ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">14</td>
<td class="status" id="topic_4430645_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430625">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430625">Topic 4</a></td>
<td><a href="https://www.ravelry.com/people/user4">user4</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">6 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4430625_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430551">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430551">Topic 5</a></td>
<td><a href="https://www.ravelry.com/people/user5">user5</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">13 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430551_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430543">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430543">Topic 6</a></td>
<td><a href="https://www.ravelry.com/people/user6">user6</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">6 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4430543_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430494">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430494">Topic 7</a></td>
<td><a href="https://www.ravelry.com/people/user7">user7</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">2 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">25</td>
<td class="status" id="topic_4430494_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430493">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430493">Topic 8</a></td>
<td><a href="https://www.ravelry.com/people/user8">user8</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">1 day ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430493_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430489">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430489">Topic 9</a></td>
<td><a href="https://www.ravelry.com/people/user9">user9</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">10 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8</td>
<td class="status" id="topic_4430489_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430264">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430264">Topic 10</a></td>
<td><a href="https://www.ravelry.com/people/user10">user10</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430264_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430228">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430228">Topic 11</a></td>
<td><a href="https://www.ravelry.com/people/user11">user11</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">1 day ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4430228_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430225">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430225">Topic 12</a></td>
<td><a href="https://www.ravelry.com/people/user12">user12</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4430225_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430187">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430187">Topic 13</a></td>
<td><a href="https://www.ravelry.com/people/user13">user13</a></td>
<td class="nowrap">December 25, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8</td>
<td class="status" id="topic_4430187_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430099">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430099">Topic 14</a></td>
<td><a href="https://www.ravelry.com/people/user14">user14</a></td>
<td class="nowrap">December 24, 2026</td>
<td class="nowrap">3 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">9</td>
<td class="status" id="topic_4430099_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430070">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430070">Topic 15</a></td>
<td><a href="https://www.ravelry.com/people/user15">user15</a></td>
<td class="nowrap">December 24, 2026</td>
<td class="nowrap">3 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">10</td>
<td class="status" id="topic_4430070_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429948">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429948">Topic 16</a></td>
<td><a href="https://www.ravelry.com/people/user16">user16</a></td>
<td class="nowrap">December 22, 2026</td>
<td class="nowrap">5 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4429948_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429891">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429891">Topic 17</a></td>
<td><a href="https://www.ravelry.com/people/user17">user17</a></td>
<td class="nowrap">December 22, 2026</td>
<td class="nowrap">5 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4429891_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429876">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429876">Topic 18</a></td>
<td><a href="https://www.ravelry.com/people/user18">user18</a></td>
<td class="nowrap">December 22, 2026</td>
<td class="nowrap">5 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">25</td>
<td class="status" id="topic_4429876_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429869">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429869">Topic 19</a></td>
<td><a href="https://www.ravelry.com/people/user19">user19</a></td>
<td class="nowrap">December 22, 2026</td>
<td class="nowrap">1 day ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">18</td>
<td class="status" id="topic_4429869_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429799">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429799">Topic 20</a></td>
<td><a href="https://www.ravelry.com/people/user20">user20</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4429799_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429737">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429737">Topic 21</a></td>
<td><a href="https://www.ravelry.com/people/user21">user21</a></td>
<td class="nowrap">December 20, 2026</td>
<td class="nowrap">4 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4429737_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429726">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429726">Topic 22</a></td>
<td><a href="https://www.ravelry.com/people/user22">user22</a></td>
<td class="nowrap">December 20, 2026</td>
<td class="nowrap">8 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429726_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429702">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429702">Topic 23</a></td>
<td><a href="https://www.ravelry.com/people/user23">user23</a></td>
<td class="nowrap">December 20, 2026</td>
<td class="nowrap">8 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429702_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429631">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429631">Topic 24</a></td>
<td><a href="https://www.ravelry.com/people/user24">user24</a></td>
<td class="nowrap">December 19, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">19</td>
<td class="status" id="topic_4429631_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429621">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429621">Topic 25</a></td>
<td><a href="https://www.ravelry.com/people/user25">user25</a></td>
<td class="nowrap">December 19, 2026</td>
<td class="nowrap">8 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4429621_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429581">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429581">Topic 26</a></td>
<td><a href="https://www.ravelry.com/people/user26">user26</a></td>
<td class="nowrap">December 18, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">22</td>
<td class="status" id="topic_4429581_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429467">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429467">Topic 27</a></td>
<td><a href="https://www.ravelry.com/people/user27">user27</a></td>
<td class="nowrap">December 18, 2026</td>
<td class="nowrap">10 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4429467_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429420">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429420">Topic 28</a></td>
<td><a href="https://www.ravelry.com/people/user28">user28</a></td>
<td class="nowrap">December 17, 2026</td>
<td class="nowrap">10 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">27</td>
<td class="status" id="topic_4429420_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429362">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429362">Topic 29</a></td>
<td><a href="https://www.ravelry.com/people/user22">user22</a></td>
<td class="nowrap">December 16, 2026</td>
<td class="nowrap">12 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429362_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429298">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429298">Topic 30</a></td>
<td><a href="https://www.ravelry.com/people/user29">user29</a></td>
<td class="nowrap">December 16, 2026</td>
<td class="nowrap">13 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429298_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429265">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429265">Topic 31</a></td>
<td><a href="https://www.ravelry.com/people/user30">user30</a></td>
<td class="nowrap">December 15, 2026</td>
<td class="nowrap">12 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">21</td>
<td class="status" id="topic_4429265_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429234">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429234">Topic 32</a></td>
<td><a href="https://www.ravelry.com/people/user31">user31</a></td>
<td class="nowrap">December 15, 2026</td>
<td class="nowrap">13 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">12</td>
<td class="status" id="topic_4429234_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429157">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429157">Topic 33</a></td>
<td><a href="https://www.ravelry.com/people/user32">user32</a></td>
<td class="nowrap">December 14, 2026</td>
<td class="nowrap">12 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4429157_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429112">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429112">Topic 34</a></td>
<td><a href="https://www.ravelry.com/people/user33">user33</a></td>
<td class="nowrap">December 14, 2026</td>
<td class="nowrap">12 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4429112_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429029">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429029">Topic 35</a></td>
<td><a href="https://www.ravelry.com/people/user34">user34</a></td>
<td class="nowrap">December 13, 2026</td>
<td class="nowrap">15 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">6</td>
<td class="status" id="topic_4429029_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429015">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4429015">Topic 36</a></td>
<td><a href="https://www.ravelry.com/people/user35">user35</a></td>
<td class="nowrap">December 13, 2026</td>
<td class="nowrap">13 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">17</td>
<td class="status" id="topic_4429015_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428992">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428992">Topic 37</a></td>
<td><a href="https://www.ravelry.com/people/user36">user36</a></td>
<td class="nowrap">December 12, 2026</td>
<td class="nowrap">15 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">11</td>
<td class="status" id="topic_4428992_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428936">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428936">Topic 38</a></td>
<td><a href="https://www.ravelry.com/people/user37">user37</a></td>
<td class="nowrap">December 12, 2026</td>
<td class="nowrap">14 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4428936_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428737">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428737">Topic 39</a></td>
<td><a href="https://www.ravelry.com/people/user38">user38</a></td>
<td class="nowrap">December 10, 2026</td>
<td class="nowrap">17 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">15</td>
<td class="status" id="topic_4428737_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428708">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428708">Topic 40</a></td>
<td><a href="https://www.ravelry.com/people/user39">user39</a></td>
<td class="nowrap">December  9, 2026</td>
<td class="nowrap">3 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">41</td>
<td class="status" id="topic_4428708_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428671">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428671">Topic 41</a></td>
<td><a href="https://www.ravelry.com/people/user40">user40</a></td>
<td class="nowrap">December  9, 2026</td>
<td class="nowrap">16 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">22</td>
<td class="status" id="topic_4428671_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428667">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428667">Topic 42</a></td>
<td><a href="https://www.ravelry.com/people/user41">user41</a></td>
<td class="nowrap">December  9, 2026</td>
<td class="nowrap">22 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4428667_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428625">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428625">Topic 43</a></td>
<td><a href="https://www.ravelry.com/people/user42">user42</a></td>
<td class="nowrap">December  9, 2026</td>
<td class="nowrap">19 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8</td>
<td class="status" id="topic_4428625_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428608">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428608">Topic 44</a></td>
<td><a href="https://www.ravelry.com/people/user43">user43</a></td>
<td class="nowrap">December  9, 2026</td>
<td class="nowrap">17 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">9</td>
<td class="status" id="topic_4428608_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428591">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428591">Topic 147</a></td>
<td><a href="https://www.ravelry.com/people/user44">user44</a></td>
<td class="nowrap">December  8, 2026</td>
<td class="nowrap">20 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4428591_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428590">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428590">Topic 45</a></td>
<td><a href="https://www.ravelry.com/people/user45">user45</a></td>
<td class="nowrap">December  8, 2026</td>
<td class="nowrap">17 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">20</td>
<td class="status" id="topic_4428590_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428580">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428580">Topic 46</a></td>
<td><a href="https://www.ravelry.com/people/user46">user46</a></td>
<td class="nowrap">December  8, 2026</td>
<td class="nowrap">20 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4428580_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428463">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428463">Topic 47</a></td>
<td><a href="https://www.ravelry.com/people/user47">user47</a></td>
<td class="nowrap">December  7, 2026</td>
<td class="nowrap">19 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">9</td>
<td class="status" id="topic_4428463_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428459">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428459">Topic 48</a></td>
<td><a href="https://www.ravelry.com/people/user47">user47</a></td>
<td class="nowrap">December  7, 2026</td>
<td class="nowrap">21 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4428459_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428373">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4428373">Topic 49</a></td>
<td><a href="https://www.ravelry.com/people/user48">user48</a></td>
<td class="nowrap">December  6, 2026</td>
<td class="nowrap">20 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">15</td>
<td class="status" id="topic_4428373_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
</tbody>
</table>
<div class="page_links"><div class="previous_page previous_page--empty">&nbsp;</div><div class="pagination"><span aria-current="page" class="page_bar__current">1</span> <a href="?forum_id=5&amp;page=2&amp;sort=started&amp;status=unread" class="page_bar__page">2</a> <span class="ellipsis">...</span> <a href="?forum_id=5&amp;page=43&amp;sort=started&amp;status=unread" class="page_bar__page">43</a> <span class="pagination__last_page">of 43</span><select class="page_bar__hopper hopper" id="hopper_1" onkeydown="R.utils.loadHopper(this, 1, 43, &quot;?forum_id=5&amp;sort=started&amp;status=unread&amp;page=&quot;);" onmouseover="R.utils.loadHopper(this, 1, 43, &quot;?forum_id=5&amp;sort=started&amp;status=unread&amp;page=&quot;);" onchange="navigateWithSelect(this);"><option></option></select><label class="page_bar__hopper__label" for="hopper_1" aria-label="Jump to a page"></label></div><a href="?forum_id=5&amp;page=2&amp;sort=started&amp;status=unread" class="next_page"><span class="rsp_hidden">Next</span> →</a></div>
<div class="page_links"><div class="previous_page previous_page--empty">&nbsp;</div><div class="pagination"><span aria-current="page" class="page_bar__current">1</span> <a href="?forum_id=5&amp;page=2&amp;sort=started&amp;status=unread" class="page_bar__page">2</a> <span class="ellipsis">...</span> <a href="?forum_id=5&amp;page=43&amp;sort=started&amp;status=unread" class="page_bar__page">43</a> <span class="pagination__last_page">of 43</span><select class="page_bar__hopper hopper" id="hopper_2" onkeydown="R.utils.loadHopper(this, 1, 43, &quot;?forum_id=5&amp;sort=started&amp;status=unread&amp;page=&quot;);" onmouseover="R.utils.loadHopper(this, 1, 43, &quot;?forum_id=5&amp;sort=started&amp;status=unread&amp;page=&quot;);" onchange="navigateWithSelect(this);"><option></option></select><label class="page_bar__hopper__label" for="hopper_2" aria-label="Jump to a page"></label></div><a href="?forum_id=5&amp;page=2&amp;sort=started&amp;status=unread" class="next_page"><span class="rsp_hidden">Next</span> →</a></div>"""

    /**
     * `https://www.ravelry.com/discuss/browse?status=posting&sort=replied` (forum id as a number), captured 2026-12-29 as the test account, GET only.
     * 28 rows, no pager. The topics table and the pager blocks only. Replaced: every user name except
     * torrey1028 with `userN` (the test account's own name, which the capture tool had removed, is
     * `testAccount12345`); every topic title outside the test group with `Topic N`; every other group's name and slug (forum column and links) with `Group N` and `group-N`. Topic ids, forum ids, dates,
     * counts, classes, ids and link formats unchanged; no avatars, cookies or tokens.
     */
    const val MY_POSTS_ALL_GROUPS: String = """<table class="grid lined bordered clickable linked topics" id="newest_topics">
<thead>
<tr>
<th>

forum
</th>
<th><a href="/discuss/browse?sort=topic+replied&amp;status=posting">topic</a></th>
<th>

started by
</th>
<th><a href="/discuss/browse?sort=started+replied&amp;status=posting">started</a></th>
<th><a href="/discuss/browse?sort=replied_&amp;status=posting">latest post</a></th>
<th>unread</th>
<th><a href="/discuss/browse?sort=posts+replied&amp;status=posting">posts</a></th>
<th></th>
</tr>
</thead>
<tbody>
<tr class="clickable" id="topic_row_4411844">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411844/1-25#13">Another test post!</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  7, 2026</td>
<td class="nowrap">7 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4411844_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430356">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430356/1-25#3">Casting on for a first sweater</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430356_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430358">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430358/1-25">Your favorite sock heel</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430358_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430357">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430357/1-25">A color work tip for even tension</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430357_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430331">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430331/1-25#4">Yarn swap at the next meetup</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4430331_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430329">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430329/1-25#2">Favorite stretchy bind off for toe up socks</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong>1</strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430329_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430326">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430326/1-25#3">What is on your needles this week</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430326_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430333">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430333/1-25">Best way to block a lace shawl</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430333_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430330">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430330/1-25">Show your first sweater</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430330_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429843">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429843/1-25#4">Notification test 1 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4429843_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429855">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429855/1-25">Notification test 7 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429855_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429850">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429850/1-25">Notification test 4 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429850_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429840">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429840/1-25">QA v1.0.0 test topic - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429840_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429492">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429492/1-25#3">Device-test-2026-12-18T0654Z</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 18, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4429492_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429644">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429644/1-25">Link-test-694</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 19, 2026</td>
<td class="nowrap">9 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429644_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411065">
<td><a href="https://www.ravelry.com/discuss/group-10/topics">Group 10</a></td>
<td class="preferred"><a href="/discuss/group-10/4411065/201-225#213">Topic 99</a></td>
<td><a href="https://www.ravelry.com/people/user97">user97</a></td>
<td class="nowrap">June 30, 2026</td>
<td class="nowrap">4 months ago</td>
<td class="numeric">
<strong>70</strong>
</td>
<td class="numeric">283</td>
<td class="status" id="topic_4411065_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4415501">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4415501/1-25">Test Topic</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">August 10, 2026</td>
<td class="nowrap">4 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4415501_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414894">
<td><a href="https://www.ravelry.com/discuss/group-4/topics">Group 4</a></td>
<td class="preferred"><a href="/discuss/group-4/4414894/1-25">Topic 100</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">August  5, 2026</td>
<td class="nowrap">4 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414894_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414068">
<td><a href="https://www.ravelry.com/discuss/group-4/topics">Group 4</a></td>
<td class="preferred"><a href="/discuss/group-4/4414068/1-25">Topic 101</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 29, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414068_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414038">
<td><a href="https://www.ravelry.com/discuss/group-4/topics">Group 4</a></td>
<td class="preferred"><a href="/discuss/group-4/4414038/1-25">Topic 102</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414038_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414036">
<td><a href="https://www.ravelry.com/discuss/group-4/topics">Group 4</a></td>
<td class="preferred"><a href="/discuss/group-4/4414036/1-25">Topic 103</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414036_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414035">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4414035/1-25">[iOS] picture icon covers post field</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414035_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414034">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4414034/1-25">Blank bar on iOS UI</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414034_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4413675">
<td><a href="https://www.ravelry.com/discuss/group-4/topics">Group 4</a></td>
<td class="preferred"><a href="/discuss/group-4/4413675/1-25">Topic 104</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 25, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4413675_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4413674">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4413674/1-25">Test Title</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 25, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4413674_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4413122">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4413122/1-25#6">Another new topic</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 19, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">6</td>
<td class="status" id="topic_4413122_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411577">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411577/1-25#11">New topic</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  4, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">11</td>
<td class="status" id="topic_4411577_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411554">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411554/1-25#14">Test topic!</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  3, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">14</td>
<td class="status" id="topic_4411554_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
</tbody>
</table>
"""

    /**
     * `https://www.ravelry.com/discuss/browse?forum_id=50798&status=posting&sort=replied` (forum id as a number), captured 2026-12-29 as the test account, GET only.
     * 22 rows, no pager. The topics table and the pager blocks only. Replaced: every user name except
     * torrey1028 with `userN` (the test account's own name, which the capture tool had removed, is
     * `testAccount12345`); every topic title outside the test group with `Topic N`; every other group's name and slug (forum column and links) with `Group N` and `group-N`. Topic ids, forum ids, dates,
     * counts, classes, ids and link formats unchanged; no avatars, cookies or tokens.
     */
    const val MY_POSTS_TEST_GROUP: String = """<table class="grid lined bordered clickable linked topics" id="newest_topics">
<thead>
<tr>
<th>

forum
</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=topic+replied&amp;status=posting">topic</a></th>
<th>

started by
</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=started+replied&amp;status=posting">started</a></th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=replied_&amp;status=posting">latest post</a></th>
<th>unread</th>
<th><a href="/discuss/browse?forum_id=50798&amp;sort=posts+replied&amp;status=posting">posts</a></th>
<th></th>
</tr>
</thead>
<tbody>
<tr class="clickable" id="topic_row_4411844">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411844/1-25#13">Another test post!</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  7, 2026</td>
<td class="nowrap">7 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">13</td>
<td class="status" id="topic_4411844_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430356">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430356/1-25#3">Casting on for a first sweater</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430356_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430358">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430358/1-25">Your favorite sock heel</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430358_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430357">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430357/1-25">A color work tip for even tension</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430357_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430331">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430331/1-25#4">Yarn swap at the next meetup</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4430331_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430329">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430329/1-25#2">Favorite stretchy bind off for toe up socks</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong>1</strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430329_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430326">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430326/1-25#3">What is on your needles this week</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430326_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430333">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430333/1-25">Best way to block a lace shawl</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430333_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4430330">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4430330/1-25">Show your first sweater</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 26, 2026</td>
<td class="nowrap">2 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430330_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429843">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429843/1-25#4">Notification test 1 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4429843_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429855">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429855/1-25">Notification test 7 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429855_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429850">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429850/1-25">Notification test 4 - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429850_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429840">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429840/1-25">QA v1.0.0 test topic - please ignore</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 21, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429840_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429492">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429492/1-25#3">Device-test-2026-12-18T0654Z</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 18, 2026</td>
<td class="nowrap">7 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4429492_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4429644">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4429644/1-25">Link-test-694</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">December 19, 2026</td>
<td class="nowrap">9 days ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4429644_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4415501">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4415501/1-25">Test Topic</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">August 10, 2026</td>
<td class="nowrap">4 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4415501_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414035">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4414035/1-25">[iOS] picture icon covers post field</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414035_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4414034">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4414034/1-25">Blank bar on iOS UI</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 28, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4414034_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4413674">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4413674/1-25">Test Title</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 25, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4413674_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4413122">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4413122/1-25#6">Another new topic</a></td>
<td><a href="https://www.ravelry.com/people/testAccount12345">testAccount12345</a></td>
<td class="nowrap">July 19, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">6</td>
<td class="status" id="topic_4413122_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411577">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411577/1-25#11">New topic</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  4, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">11</td>
<td class="status" id="topic_4411577_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
<tr class="clickable" id="topic_row_4411554">
<td><a href="https://www.ravelry.com/discuss/fibersocial-app-test-group---super-long-name-on-purpose/topics">FiberSocial App Test Group - super long name on purpose</a></td>
<td class="preferred"><a href="/discuss/fibersocial-app-test-group---super-long-name-on-purpose/4411554/1-25#14">Test topic!</a></td>
<td><a href="https://www.ravelry.com/people/torrey1028">torrey1028</a></td>
<td class="nowrap">July  3, 2026</td>
<td class="nowrap">5 months ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">14</td>
<td class="status" id="topic_4411554_status">
<img alt="More options" class="icon_status--read icon_16 o-icon--more_menu o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/more-vertical-on-light.svg?v=34" title="More options">
</td>
</tr>
</tbody>
</table>
"""

    /**
     * `https://www.ravelry.com/discuss/browse?status=unread&sort=replied` (forum id as a number), captured 2026-12-29 as the test account, GET only.
     * 50 rows, 2 pager block(s). The topics table and the pager blocks only. Replaced: every user name except
     * torrey1028 with `userN` (the test account's own name, which the capture tool had removed, is
     * `testAccount12345`); every topic title outside the test group with `Topic N`; every other group's name and slug (forum column and links) with `Group N` and `group-N`. Topic ids, forum ids, dates,
     * counts, classes, ids and link formats unchanged; no avatars, cookies or tokens.
     */
    const val UNREAD_ALL_GROUPS_PAGE_1: String = """<table class="grid lined bordered clickable linked topics" id="newest_topics">
<thead>
<tr>
<th>

forum
</th>
<th><a href="/discuss/browse?sort=topic+replied&amp;status=unread">topic</a></th>
<th>

started by
</th>
<th><a href="/discuss/browse?sort=started+replied&amp;status=unread">started</a></th>
<th><a href="/discuss/browse?sort=replied_&amp;status=unread">latest post</a></th>
<th>unread</th>
<th><a href="/discuss/browse?sort=posts+replied&amp;status=unread">posts</a></th>
<th></th>
</tr>
</thead>
<tbody>
<tr class="clickable" id="topic_row_4423784">
<td><a href="https://www.ravelry.com/discuss/group-5/topics">Group 5</a></td>
<td class="preferred"><a href="/discuss/group-5/4423784">Topic 105</a></td>
<td><a href="https://www.ravelry.com/people/user98">user98</a></td>
<td class="nowrap">October 26, 2026</td>
<td class="nowrap">1 min ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">7174</td>
<td class="status" id="topic_4423784_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4423786">
<td><a href="https://www.ravelry.com/discuss/group-5/topics">Group 5</a></td>
<td class="preferred"><a href="/discuss/group-5/4423786">Topic 106</a></td>
<td><a href="https://www.ravelry.com/people/user98">user98</a></td>
<td class="nowrap">October 26, 2026</td>
<td class="nowrap">3 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1126</td>
<td class="status" id="topic_4423786_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4423783">
<td><a href="https://www.ravelry.com/discuss/group-5/topics">Group 5</a></td>
<td class="preferred"><a href="/discuss/group-5/4423783">Topic 107</a></td>
<td><a href="https://www.ravelry.com/people/user98">user98</a></td>
<td class="nowrap">October 26, 2026</td>
<td class="nowrap">3 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">2525</td>
<td class="status" id="topic_4423783_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4423778">
<td><a href="https://www.ravelry.com/discuss/group-5/topics">Group 5</a></td>
<td class="preferred"><a href="/discuss/group-5/4423778">Topic 108</a></td>
<td><a href="https://www.ravelry.com/people/user98">user98</a></td>
<td class="nowrap">October 26, 2026</td>
<td class="nowrap">3 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1254</td>
<td class="status" id="topic_4423778_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4423785">
<td><a href="https://www.ravelry.com/discuss/group-5/topics">Group 5</a></td>
<td class="preferred"><a href="/discuss/group-5/4423785">Topic 109</a></td>
<td><a href="https://www.ravelry.com/people/user98">user98</a></td>
<td class="nowrap">October 26, 2026</td>
<td class="nowrap">4 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1321</td>
<td class="status" id="topic_4423785_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4423787">
<td><a href="https://www.ravelry.com/discuss/group-5/topics">Group 5</a></td>
<td class="preferred"><a href="/discuss/group-5/4423787">Topic 110</a></td>
<td><a href="https://www.ravelry.com/people/user98">user98</a></td>
<td class="nowrap">October 26, 2026</td>
<td class="nowrap">5 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1696</td>
<td class="status" id="topic_4423787_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4423791">
<td><a href="https://www.ravelry.com/discuss/group-5/topics">Group 5</a></td>
<td class="preferred"><a href="/discuss/group-5/4423791">Topic 111</a></td>
<td><a href="https://www.ravelry.com/people/user98">user98</a></td>
<td class="nowrap">October 26, 2026</td>
<td class="nowrap">5 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3094</td>
<td class="status" id="topic_4423791_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4423788">
<td><a href="https://www.ravelry.com/discuss/group-5/topics">Group 5</a></td>
<td class="preferred"><a href="/discuss/group-5/4423788">Topic 112</a></td>
<td><a href="https://www.ravelry.com/people/user98">user98</a></td>
<td class="nowrap">October 26, 2026</td>
<td class="nowrap">6 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1562</td>
<td class="status" id="topic_4423788_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4423789">
<td><a href="https://www.ravelry.com/discuss/group-5/topics">Group 5</a></td>
<td class="preferred"><a href="/discuss/group-5/4423789">Topic 113</a></td>
<td><a href="https://www.ravelry.com/people/user98">user98</a></td>
<td class="nowrap">October 26, 2026</td>
<td class="nowrap">6 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">2002</td>
<td class="status" id="topic_4423789_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4423790">
<td><a href="https://www.ravelry.com/discuss/group-5/topics">Group 5</a></td>
<td class="preferred"><a href="/discuss/group-5/4423790">Topic 114</a></td>
<td><a href="https://www.ravelry.com/people/user98">user98</a></td>
<td class="nowrap">October 26, 2026</td>
<td class="nowrap">8 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">2792</td>
<td class="status" id="topic_4423790_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430657">
<td><a href="https://www.ravelry.com/discuss/group-2/topics">Group 2</a></td>
<td class="preferred"><a href="/discuss/group-2/4430657">Topic 115</a></td>
<td><a href="https://www.ravelry.com/people/user99">user99</a></td>
<td class="nowrap">Today</td>
<td class="nowrap">11 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">7</td>
<td class="status" id="topic_4430657_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4350148">
<td><a href="https://www.ravelry.com/discuss/group-2/topics">Group 2</a></td>
<td class="preferred"><a href="/discuss/group-2/4350148">Topic 116</a></td>
<td><a href="https://www.ravelry.com/people/user100">user100</a></td>
<td class="nowrap">February 13, 2025</td>
<td class="nowrap">28 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">6120</td>
<td class="status" id="topic_4350148_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430670">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430670">Topic 2</a></td>
<td><a href="https://www.ravelry.com/people/user2">user2</a></td>
<td class="nowrap">Today</td>
<td class="nowrap">41 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">3</td>
<td class="status" id="topic_4430670_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430671">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430671">Topic 1</a></td>
<td><a href="https://www.ravelry.com/people/user1">user1</a></td>
<td class="nowrap">Today</td>
<td class="nowrap">45 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">11</td>
<td class="status" id="topic_4430671_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430672">
<td><a href="https://www.ravelry.com/discuss/group-6/topics">Group 6</a></td>
<td class="preferred"><a href="/discuss/group-6/4430672">Topic 117</a></td>
<td><a href="https://www.ravelry.com/people/user101">user101</a></td>
<td class="nowrap">Today</td>
<td class="nowrap">45 mins ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">2</td>
<td class="status" id="topic_4430672_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430465">
<td><a href="https://www.ravelry.com/discuss/group-2/topics">Group 2</a></td>
<td class="preferred"><a href="/discuss/group-2/4430465">Topic 118</a></td>
<td><a href="https://www.ravelry.com/people/user102">user102</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">1 hour ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">17</td>
<td class="status" id="topic_4430465_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4113619">
<td><a href="https://www.ravelry.com/discuss/group-3/topics">Group 3</a></td>
<td class="preferred"><a href="/discuss/group-3/4113619">Topic 119</a></td>
<td><a href="https://www.ravelry.com/people/user103">user103</a></td>
<td class="nowrap">March  7, 2021</td>
<td class="nowrap">1 hour ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">2705</td>
<td class="status" id="topic_4113619_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430645">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430645">Topic 3</a></td>
<td><a href="https://www.ravelry.com/people/user3">user3</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">2 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">14</td>
<td class="status" id="topic_4430645_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430494">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430494">Topic 7</a></td>
<td><a href="https://www.ravelry.com/people/user7">user7</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">2 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">25</td>
<td class="status" id="topic_4430494_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_3885746">
<td><a href="https://www.ravelry.com/discuss/group-9/topics">Group 9</a></td>
<td class="preferred"><a href="/discuss/group-9/3885746/1-25">Topic 120</a></td>
<td><a href="https://www.ravelry.com/people/user104">user104</a></td>
<td class="nowrap">February  6, 2019</td>
<td class="nowrap">2 hours ago</td>
<td class="numeric">
<strong>11315</strong>
</td>
<td class="numeric">11315</td>
<td class="status" id="topic_3885746_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430360">
<td><a href="https://www.ravelry.com/discuss/group-7/topics">Group 7</a></td>
<td class="preferred"><a href="/discuss/group-7/4430360">Topic 121</a></td>
<td><a href="https://www.ravelry.com/people/user105">user105</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">11</td>
<td class="status" id="topic_4430360_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430353">
<td><a href="https://www.ravelry.com/discuss/group-2/topics">Group 2</a></td>
<td class="preferred"><a href="/discuss/group-2/4430353">Topic 122</a></td>
<td><a href="https://www.ravelry.com/people/user106">user106</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">2 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">47</td>
<td class="status" id="topic_4430353_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4423782">
<td><a href="https://www.ravelry.com/discuss/group-5/topics">Group 5</a></td>
<td class="preferred"><a href="/discuss/group-5/4423782">Topic 123</a></td>
<td><a href="https://www.ravelry.com/people/user98">user98</a></td>
<td class="nowrap">October 26, 2026</td>
<td class="nowrap">3 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">7578</td>
<td class="status" id="topic_4423782_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_2660966">
<td><a href="https://www.ravelry.com/discuss/group-3/topics">Group 3</a></td>
<td class="preferred"><a href="/discuss/group-3/2660966">Topic 124</a></td>
<td><a href="https://www.ravelry.com/people/user107">user107</a></td>
<td class="nowrap">August 11, 2013</td>
<td class="nowrap">3 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">34708</td>
<td class="status" id="topic_2660966_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_3347814">
<td><a href="https://www.ravelry.com/discuss/group-3/topics">Group 3</a></td>
<td class="preferred"><a href="/discuss/group-3/3347814">Topic 125</a></td>
<td><a href="https://www.ravelry.com/people/user108">user108</a></td>
<td class="nowrap">January  2, 2016</td>
<td class="nowrap">3 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">76057</td>
<td class="status" id="topic_3347814_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4254428">
<td><a href="https://www.ravelry.com/discuss/group-2/topics">Group 2</a></td>
<td class="preferred"><a href="/discuss/group-2/4254428">Topic 126</a></td>
<td><a href="https://www.ravelry.com/people/user109">user109</a></td>
<td class="nowrap">April 15, 2023</td>
<td class="nowrap">3 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">14</td>
<td class="status" id="topic_4254428_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_2548248">
<td><a href="https://www.ravelry.com/discuss/group-3/topics">Group 3</a></td>
<td class="preferred"><a href="/discuss/group-3/2548248">Topic 127</a></td>
<td><a href="https://www.ravelry.com/people/user110">user110</a></td>
<td class="nowrap">April 20, 2013</td>
<td class="nowrap">3 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">71342</td>
<td class="status" id="topic_2548248_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4427774">
<td><a href="https://www.ravelry.com/discuss/group-12/topics">Group 12</a></td>
<td class="preferred"><a href="/discuss/group-12/4427774">Topic 148</a></td>
<td><a href="https://www.ravelry.com/people/user111">user111</a></td>
<td class="nowrap">December  1, 2026</td>
<td class="nowrap">3 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">229</td>
<td class="status" id="topic_4427774_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4350154">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4350154">Topic 128</a></td>
<td><a href="https://www.ravelry.com/people/user100">user100</a></td>
<td class="nowrap">February 13, 2025</td>
<td class="nowrap">3 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4098</td>
<td class="status" id="topic_4350154_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430665">
<td><a href="https://www.ravelry.com/discuss/group-2/topics">Group 2</a></td>
<td class="preferred"><a href="/discuss/group-2/4430665">Topic 129</a></td>
<td><a href="https://www.ravelry.com/people/user112">user112</a></td>
<td class="nowrap">Today</td>
<td class="nowrap">3 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1</td>
<td class="status" id="topic_4430665_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430622">
<td><a href="https://www.ravelry.com/discuss/group-2/topics">Group 2</a></td>
<td class="preferred"><a href="/discuss/group-2/4430622">Topic 130</a></td>
<td><a href="https://www.ravelry.com/people/user113">user113</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">3 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8</td>
<td class="status" id="topic_4430622_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4424012">
<td><a href="https://www.ravelry.com/discuss/group-5/topics">Group 5</a></td>
<td class="preferred"><a href="/discuss/group-5/4424012">Topic 149</a></td>
<td><a href="https://www.ravelry.com/people/user98">user98</a></td>
<td class="nowrap">October 28, 2026</td>
<td class="nowrap">4 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">366</td>
<td class="status" id="topic_4424012_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_357211">
<td><a href="https://www.ravelry.com/discuss/group-11/topics">Group 11</a></td>
<td class="preferred"><a href="/discuss/group-11/357211">Topic 131</a></td>
<td><a href="https://www.ravelry.com/people/user22">user22</a></td>
<td class="nowrap">October  1, 2008</td>
<td class="nowrap">4 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8938</td>
<td class="status" id="topic_357211_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429688">
<td><a href="https://www.ravelry.com/discuss/group-6/topics">Group 6</a></td>
<td class="preferred"><a href="/discuss/group-6/4429688">Topic 132</a></td>
<td><a href="https://www.ravelry.com/people/user114">user114</a></td>
<td class="nowrap">December 20, 2026</td>
<td class="nowrap">4 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">24</td>
<td class="status" id="topic_4429688_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4424006">
<td><a href="https://www.ravelry.com/discuss/group-5/topics">Group 5</a></td>
<td class="preferred"><a href="/discuss/group-5/4424006">Topic 133</a></td>
<td><a href="https://www.ravelry.com/people/user98">user98</a></td>
<td class="nowrap">October 28, 2026</td>
<td class="nowrap">4 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">868</td>
<td class="status" id="topic_4424006_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430484">
<td><a href="https://www.ravelry.com/discuss/group-2/topics">Group 2</a></td>
<td class="preferred"><a href="/discuss/group-2/4430484">Topic 134</a></td>
<td><a href="https://www.ravelry.com/people/user115">user115</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">5 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4430484_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4306664">
<td><a href="https://www.ravelry.com/discuss/group-9/topics">Group 9</a></td>
<td class="preferred"><a href="/discuss/group-9/4306664/1-25">Topic 135</a></td>
<td><a href="https://www.ravelry.com/people/user116">user116</a></td>
<td class="nowrap">March 27, 2024</td>
<td class="nowrap">5 hours ago</td>
<td class="numeric">
<strong>1655</strong>
</td>
<td class="numeric">1655</td>
<td class="status" id="topic_4306664_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429014">
<td><a href="https://www.ravelry.com/discuss/group-7/topics">Group 7</a></td>
<td class="preferred"><a href="/discuss/group-7/4429014">Topic 136</a></td>
<td><a href="https://www.ravelry.com/people/user117">user117</a></td>
<td class="nowrap">December 13, 2026</td>
<td class="nowrap">5 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">15</td>
<td class="status" id="topic_4429014_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4380632">
<td><a href="https://www.ravelry.com/discuss/group-2/topics">Group 2</a></td>
<td class="preferred"><a href="/discuss/group-2/4380632">Topic 137</a></td>
<td><a href="https://www.ravelry.com/people/user118">user118</a></td>
<td class="nowrap">October 25, 2025</td>
<td class="nowrap">5 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">280</td>
<td class="status" id="topic_4380632_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4428818">
<td><a href="https://www.ravelry.com/discuss/group-8/topics">Group 8</a></td>
<td class="preferred"><a href="/discuss/group-8/4428818">Topic 138</a></td>
<td><a href="https://www.ravelry.com/people/user27">user27</a></td>
<td class="nowrap">December 11, 2026</td>
<td class="nowrap">5 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">33</td>
<td class="status" id="topic_4428818_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430616">
<td><a href="https://www.ravelry.com/discuss/group-3/topics">Group 3</a></td>
<td class="preferred"><a href="/discuss/group-3/4430616">Topic 139</a></td>
<td><a href="https://www.ravelry.com/people/user119">user119</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">6 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">8</td>
<td class="status" id="topic_4430616_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430482">
<td><a href="https://www.ravelry.com/discuss/group-7/topics">Group 7</a></td>
<td class="preferred"><a href="/discuss/group-7/4430482">Topic 140</a></td>
<td><a href="https://www.ravelry.com/people/user120">user120</a></td>
<td class="nowrap">December 27, 2026</td>
<td class="nowrap">6 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">19</td>
<td class="status" id="topic_4430482_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430543">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430543">Topic 6</a></td>
<td><a href="https://www.ravelry.com/people/user6">user6</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">6 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">4</td>
<td class="status" id="topic_4430543_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4429459">
<td><a href="https://www.ravelry.com/discuss/group-13/topics">Group 13</a></td>
<td class="preferred"><a href="/discuss/group-13/4429459/1-25">Topic 141</a></td>
<td><a href="https://www.ravelry.com/people/user121">user121</a></td>
<td class="nowrap">December 17, 2026</td>
<td class="nowrap">6 hours ago</td>
<td class="numeric">
<strong>45</strong>
</td>
<td class="numeric">45</td>
<td class="status" id="topic_4429459_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430625">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4430625">Topic 4</a></td>
<td><a href="https://www.ravelry.com/people/user4">user4</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">6 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">5</td>
<td class="status" id="topic_4430625_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4350156">
<td><a href="https://www.ravelry.com/discuss/group-8/topics">Group 8</a></td>
<td class="preferred"><a href="/discuss/group-8/4350156">Topic 142</a></td>
<td><a href="https://www.ravelry.com/people/user100">user100</a></td>
<td class="nowrap">February 13, 2025</td>
<td class="nowrap">6 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1002</td>
<td class="status" id="topic_4350156_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_1429007">
<td><a href="https://www.ravelry.com/discuss/group-6/topics">Group 6</a></td>
<td class="preferred"><a href="/discuss/group-6/1429007">Topic 143</a></td>
<td><a href="https://www.ravelry.com/people/user122">user122</a></td>
<td class="nowrap">December 10, 2010</td>
<td class="nowrap">7 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">1948</td>
<td class="status" id="topic_1429007_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430499">
<td><a href="https://www.ravelry.com/discuss/group-6/topics">Group 6</a></td>
<td class="preferred"><a href="/discuss/group-6/4430499">Topic 144</a></td>
<td><a href="https://www.ravelry.com/people/user62">user62</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">7 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">19</td>
<td class="status" id="topic_4430499_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4430636">
<td><a href="https://www.ravelry.com/discuss/group-2/topics">Group 2</a></td>
<td class="preferred"><a href="/discuss/group-2/4430636">Topic 145</a></td>
<td><a href="https://www.ravelry.com/people/user123">user123</a></td>
<td class="nowrap">Yesterday</td>
<td class="nowrap">7 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">6</td>
<td class="status" id="topic_4430636_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
<tr class="clickable" id="topic_row_4350155">
<td><a href="https://www.ravelry.com/discuss/group-1/topics">Group 1</a></td>
<td class="preferred"><a href="/discuss/group-1/4350155">Topic 146</a></td>
<td><a href="https://www.ravelry.com/people/user100">user100</a></td>
<td class="nowrap">February 13, 2025</td>
<td class="nowrap">8 hours ago</td>
<td class="numeric">
<strong></strong>
</td>
<td class="numeric">218</td>
<td class="status" id="topic_4350155_status">
<img alt="" aria-hidden="true" class="icon_status icon_16 o-icon--forum_status_unread o-icon o-icon--xs" src="https://style-cdn.ravelrycache.com/images/assets/icons/dot-white.svg?v=34" title="Unread thread - you haven't read any of the posts in this thread">
</td>
</tr>
</tbody>
</table>
<div class="page_links"><div class="previous_page previous_page--empty">&nbsp;</div><div class="pagination"><span aria-current="page" class="page_bar__current">1</span> <a href="?page=2&amp;sort=replied&amp;status=unread" class="page_bar__page">2</a> <span class="ellipsis">...</span> <a href="?page=293&amp;sort=replied&amp;status=unread" class="page_bar__page">293</a> <span class="pagination__last_page">of 293</span><select class="page_bar__hopper hopper" id="hopper_1" onkeydown="R.utils.loadHopper(this, 1, 293, &quot;?sort=replied&amp;status=unread&amp;page=&quot;);" onmouseover="R.utils.loadHopper(this, 1, 293, &quot;?sort=replied&amp;status=unread&amp;page=&quot;);" onchange="navigateWithSelect(this);"><option></option></select><label class="page_bar__hopper__label" for="hopper_1" aria-label="Jump to a page"></label></div><a href="?page=2&amp;sort=replied&amp;status=unread" class="next_page"><span class="rsp_hidden">Next</span> →</a></div>
<div class="page_links"><div class="previous_page previous_page--empty">&nbsp;</div><div class="pagination"><span aria-current="page" class="page_bar__current">1</span> <a href="?page=2&amp;sort=replied&amp;status=unread" class="page_bar__page">2</a> <span class="ellipsis">...</span> <a href="?page=293&amp;sort=replied&amp;status=unread" class="page_bar__page">293</a> <span class="pagination__last_page">of 293</span><select class="page_bar__hopper hopper" id="hopper_2" onkeydown="R.utils.loadHopper(this, 1, 293, &quot;?sort=replied&amp;status=unread&amp;page=&quot;);" onmouseover="R.utils.loadHopper(this, 1, 293, &quot;?sort=replied&amp;status=unread&amp;page=&quot;);" onchange="navigateWithSelect(this);"><option></option></select><label class="page_bar__hopper__label" for="hopper_2" aria-label="Jump to a page"></label></div><a href="?page=2&amp;sort=replied&amp;status=unread" class="next_page"><span class="rsp_hidden">Next</span> →</a></div>"""
}
