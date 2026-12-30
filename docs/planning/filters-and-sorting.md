# Filters and sorting — design note

Status: proposal with the owner's answers recorded (section 4) and Ravelry's support investigated (section 2). One owner question is open (section 4, question A).
Source: owner feedback, 2026-12-27: "should be able to filter messages, groups, posts, etc., filters should include unread. groups and posts should be able to be reordered both by original post date and last activity date. also add any other filters or controls that make sense".

All paths below are under `src/common/` (`logic/commonMain/kotlin/com/myhobbyislearning/fibersocial/` = `L/`, `compose/commonMain/kotlin/com/myhobbyislearning/fibersocial/` = `C/`).

## Evidence limits

- Sources: Ravelry's API documentation page (https://www.ravelry.com/api, read logged in as the test account on 2026-12-27, sections "Sorting and Pagination", "forums/filtered_topics", "forums/topics", "messages/list", "groups/groups" (`groups/search`), "forum_posts/unread") and the Ravelry website's own pages, read logged in as the test account with read-only GETs (`/discuss/browse`, including the step 0.2 probe of its paging, a group's forum list, `/groups/search`). The app's own code and `.claude/skills/add-ravelry-endpoint/SKILL.md` are cited where they add facts.
- The API page's result-object tables (Topic, Message) were cut off in the capture (1 MB limit). Field lists come from the repo code instead.
- Each path in this note is marked **API** (JSON API, documented), **website (scrape)** (a Ravelry web page the app would read as HTML; the repo's `add-ravelry-endpoint` skill describes the pattern) or **not supported**. Where the documentation does not say which way an order runs, the note says so.
- No write request and no read-state change was made. No topic or message was opened.

## 1. What exists today

| Screen | Sort today | Source of the order | Filter today |
|---|---|---|---|
| Group feed (topics of one group) | Sticky first, then newest reply first | Client. `getGroupTopics` sends no `sort` (`L/forum/ForumApi.kt` `getGroupTopics`), so the server order is the default one. `FeedRepository.fetchTopicsPage` then re-sorts **each loaded page** by `sticky` desc, then `lastPostAt` desc (`L/feed/FeedRepository.kt`, `.sortedWith(...)` in `fetchTopicsPage`) | Top bar filter icon (`AppIcons.FilterList`, `C/feed/FeedTopBar.kt`): a dropdown with "all" / "unread only". Client-side over the loaded items (`filterUnread`, `C/feed/FeedList.kt`, applied together with `filterBlocked` in `C/feed/FeedHome.kt:364`; state `showUnreadOnly` in `C/feed/FeedScreen.kt:189`, in memory, **not saved**, shared across groups). Blocked users are filtered client-side too (`filterBlocked`). A "pinned" section can be collapsed (`pinnedCollapsed`, in memory). |
| Posts ("My Posts") | Newest activity first | Server: `filtered_topics.json?status=posting&sort=replied` (`getMyTopics`). `replied` measures "time since the latest reply", so the bare value is newest-first (SKILL.md, "THE INVERSION"). Then `getMyPostsPage` re-sorts the page by `lastPostAt` desc | The same filter icon and `showUnreadOnly` flag as the group feed. Injected pins of non-group forums are dropped (issue #458). |
| Messages | Newest conversation activity first | Server: `messages/list.json?sort=time_` per folder (`L/messages/MessagesApi.kt` `getMessages`). Client: `groupIntoThreads` builds conversations and sorts with `THREAD_ORDER` = `lastActivityAt` desc (`L/messages/MessageThreads.kt`) | Inbox / Saved chips (`MessageViewChips`, `C/messages/MessagesScreen.kt`). No unread filter in the list. Blocked users filtered client-side (`filterBlockedThreads`). The top-bar filter icon is hidden here (`showFilter = false`). |
| Drawer group list | User's custom order | Client: `reconcileGroupOrder` (`L/feed/GroupOrder.kt`); saved per account (`StoreNames.GROUP_ORDER`, `AppStores.newGroupOrder`). New groups append at the bottom. The first group is the default group. | None. "Edit" button starts drag-reorder mode (`C/feed/GroupDrawer.kt`). Unread dots per group exist (`unreadGroupForumIds`, "activity since last opened", not strict unread, see `DrawerUnread` in `FeedRepository.kt`). |
| Topic thread | Oldest post first (page order) | Server (`topics/{id}/posts.json`, no sort sent) | None. Jump to last read / newest buttons (`C/feed/TopicDetailScreen.kt`). |
| Events (per group) | Soonest first | Client: `sortedWith(compareBy(nullsLast()) { it.event.startsAt })` in `L/events/EventsViewModel.kt` over scraped group pages | None. |
| Group search / browse | Blank query: `sort=favorites`. With query: server relevance (no `sort` sent) | Server (`L/feed/GroupSearchViewModel.kt` `BROWSE_SORT`, `sortFor`) | Text query only. |
| Profile | Server order of projects and groups | Server / scrape | None. |

Two facts that shape everything below:

1. **Per-topic data comes from a detail request.** The group feed fetches `topics/{id}.json` for every topic on the page (summary, starter, read marker). `Topic` carries `createdAt` (original post date), `repliedAt` (last activity) and `lastRead`/`postsCount` (unread). So after a page loads, the client has both dates and the unread state for every topic **on that page**. (`L/feed/models/Topic.kt`)
2. **Paging.** Pages are 25 topics (`DEFAULT_FEED_PAGE_SIZE`). A client-side sort or filter only sees the pages loaded so far, which is why the owner ruled it out (Q3).

## 2. What Ravelry supports (investigated)

Rule from the owner (Q3): **a sort or filter ships only if Ravelry itself supports it.** No sort or filter over loaded pages.

### 2.1 API (documented)

| Endpoint | Sort | Filter | Paging | Evidence |
|---|---|---|---|---|
| `forums/{forum_id}/topics.json` (group feed) | **None documented.** The only parameter is `page`. There is no `sort`, no `page_size`, no status filter. The default order is not documented either. | none | `page` (+ paginator) | API page, "forums/topics". Step 0 probe still needed for the default order |
| `forums/filtered_topics.json` (My Posts) | `sort` = `started`, `replied`, `posts`, `topic`; default `replied`. Multiple orders (space separated) and `_` reversal are supported. `started` = "time since the topic was started", `replied` = "time since the latest reply", `posts` = number of posts, `topic` = title. | `status` (required) = `mine`, `reading`, `posting`, `watching`, `ignoring`. **No unread status. No forum/group parameter.** | `page`, `page_size` (default 25, max 100) | API page, "forums/filtered_topics" |
| `messages/list.json` | `sort` = `time` (oldest first) or `time_` (newest first); default `time_` | `folder` (`inbox`, `sent`, `archived`), `unread_only=1`, `search` (full text) | `page`, `page_size` (default 100) | API page, "messages/list" |
| `groups/search.json` | `sort` = `best`, `added`, `favorites` | `query`; "any of the parameters for filters that are available in the on-site group search" | `page`, `page_size` (default 50) | API page, "groups/groups" |
| `forum_posts/unread.json` | none | returns unread **posts** across all forums; no forum parameter | `page`, `page_size` | API page, "forum_posts/unread". The page's own note says "this is being called too much", so the app must not poll it |

Direction (the `created` / "time since" inversion in the repo skill): the doc defines `started` and `replied` as "time since", so the bare spelling is **newest first** and `started_` / `replied_` is oldest first. The website agrees (section 2.2): `replied` newest first, `started_` oldest first. Messages are the other way round: bare `time` is oldest first, `time_` newest first (the doc says so). For `forums/{id}/topics.json` the order is **not documented and not known**.

### 2.2 Website (scrape), read as the test account

| Page | Controls found | Result |
|---|---|---|
| `https://www.ravelry.com/discuss/browse` | Query parameters `forum_id=<id>` (one group; a dropdown of the user's groups), `status` = `any`, `unread`, `mine`, `reading`, `posting`, `watching`, `ignoring` (same names as the API plus `unread` and `any`), `sort` = `topic`, `started`, `replied`, `posts` with `_` reversal and space-separated combinations (the column headers link to e.g. `sort=started_`, `sort=replied+started`). | HTML table: forum, topic (link with the topic id), started by, started (date), latest post, unread-posts count, post count. Observed on `status=posting`: `sort=replied` newest first; `replied_` oldest first; `sort=started` newest-started first; `started_` oldest-started first; `posts` and `topic` also change the order. `status=unread&forum_id=<group id>` returned the group's topics with unread-post counts. The paging parameter is observed in the Step 0.2 probe below. |
| `discuss/browse` Step 0.2 probe (2026-12-27, test account, GET only, no topic or message page opened) | Forum ids used: 50798 (the test group), 5 (a large public group the test account belongs to). URLs: `https://www.ravelry.com/discuss/browse?forum_id=50798&sort=started&status=unread`, `...?forum_id=50798&sort=started&status=any`, `...?forum_id=50798&sort=started_&status=any`, `...?forum_id=5&status=any&sort=started` and the same with `&page=2`. | **Pager:** a `<div class="pagination">` appears only when there is more than one page, twice per page (above and below the table). Links are relative query strings `?forum_id=5&page=2&sort=started&status=any`, so the parameter is `page` (1-based), and the other parameters are kept in the links. A "of 43" label gives the page count (`pagination__last_page`). The test group had no pager (25 topics). **Page size: 50** rows on page 1 and page 2. **Rows:** `<tr class="clickable" id="topic_row_<topic id>">`, with the topic link `/discuss/<group-slug>/<topic id>`; columns forum, topic, starter, started, latest post, unread-post count, post count, and a status icon (`icon_status`, its `title` says unread). **Order:** `sort=started` is newest started first by topic id on both groups (test group: 4430358 down to 4411554; large group: page 1 ends at 4428737, page 2 starts at 4427556, so the order continues across pages); `started_` is the exact reverse (test group 4411554 up to 4430358). `status=unread` on the test group returned 2 rows (4411820, 4411819), also in newest-started order. The started column shows a relative word ("Yesterday") for recent topics and a date for older ones. **Sticky:** no sticky marker on these pages. It is not known whether any row was sticky, so the page's handling of sticky topics is not observed. |
| `discuss/browse` capture for step 5 (2026-12-29, test account, GET only; 11 pages kept as fixtures in `feed/browse/BrowsePageFixtures.kt`) | The test group (`forum_id=50798`) with `status=any` in `started`, `started_` and `replied` orders, `status=unread` and `status=mine`; a large group (`forum_id=5`) `status=any&sort=started` pages 1 and 2 and `status=unread`; `status=posting` with and without a forum id; `status=unread` with no forum id. | **What the plan did not say:** (1) **No sticky marker on any of the 11 captures**, so the pinned rule of section 3.1 stays. (2) `sort=replied` is newest **latest post** first. (3) `status=mine` lists the topics the user **started** (19 rows in the test group). (4) `status=posting` with no `forum_id` spans **all groups**; with `forum_id` it is one group. (5) `status=unread` with no `forum_id` also spans **all groups**. (6) The pager is a `div.page_links` block **above and below** the table, and its links keep `forum_id`, `sort` and `status`; the "of N" label (`pagination__last_page`) gives the last page. A page with one page has no `div.pagination`. (7) A topic link can lack the `/1-25` suffix (for example `/discuss/<slug>/<topic id>`) or carry a `#n` anchor (`/1-25#3`); the row id `topic_row_<id>` is what always holds the topic id. (8) The started column says `Today` or `Yesterday` for recent topics and otherwise a full date (`December 27, 2026`), with **two spaces** before a one-digit day (`July  6, 2026`). (9) The unread column is blank when no post is unread. A topic the user never opened has the unread icon (`o-icon--forum_status_unread`, title "Unread thread - you haven't read any of the posts in this thread"), and that icon can sit on a row whose unread column is blank. A read row has `icon_status--read` (title "More options"). **Not captured:** what the page shows when `status=unread` or `status=mine` lists no topic at all. The reader treats a page with a topic table and no rows as an empty list, and a page with no topic table as a changed layout (fallback). |
| Group forum list `https://www.ravelry.com/discuss/<group-slug>/` | Only `?archived=1` ("N topics are archived"). **No sort or filter links.** | HTML table: topic, activity ("1 hour ago"), unread-posts count, post count. No starter, no summary, no created date. |
| `https://www.ravelry.com/groups/search` | Sort menu: `best` (Best match), `members` (Most members), `active` (Posts per day), `created` (Recently created), `lastpost` (Recently active), `name` (Name). Pager links `?sort=best&page=`. | HTML. The API's `sort` list has three of these values only (`best`, `added`, `favorites`). |
| Messages inbox | **Not examined.** The inbox URL contains the user name, which the capture tool removes, and `/inbox` and `/messages` return 404 / the home page. The API covers messages fully (2.1). | n/a |

### 2.3 Per control

| Control | Path | Note |
|---|---|---|
| Group feed: sort by last activity | API default order (**unverified**) or website `discuss/browse?forum_id=<id>&sort=replied` | Step 0 probe decides whether the JSON list is already in activity order |
| Group feed: sort by original post date | **website (scrape), accepted**: `discuss/browse?forum_id=<id>&sort=started` (newest first) / `started_` (oldest first). API: **not supported** for one group (`filtered_topics` has no forum parameter, `forums/{id}/topics.json` has no sort) | Owner accepted the scrape path (section 4, answer 10). Newest first is the bare `started`; the sheet also offers oldest first (`started_`). A login redirect or 401 goes to the re-login path, any other read failure to the normal feed with a short note (section 3.1) |
| Group feed: unread only | **website (scrape), accepted**: `discuss/browse?forum_id=<id>&status=unread`. API: **not supported** | same rule; part of the single Show choice (All / Unread / Started by me), section 3.1 |
| Group feed: topics I started | **website (scrape), accepted**: `discuss/browse?forum_id=<id>&status=mine`. API: `filtered_topics status=mine` covers all groups only | same rule |
| Group feed: pinned first | **dropped** (Q4: pinned topics stay as they are, no toggle) | |
| Group feed: has pictures | **not supported** → dropped | no list field, filter or page option |
| Group feed: hide muted | **dropped** (Q9; mute is a local notification setting, not a Ravelry state) | |
| My Posts: sort by last activity | **API**: `sort=replied` (today) | |
| My Posts: sort by original post date | **API**: `sort=started` (newest first) / `started_` | |
| My Posts: group filter | **not supported** by the API; **website (scrape), accepted**: `discuss/browse?status=posting&forum_id=<id>` | Same reader and the same two fallback branches as the group feed (section 3.1) |
| My Posts: unread only | **not supported** by the API (a topic list takes one `status`: `posting` or `unread`, not both); **website (scrape), accepted**: `discuss/browse?status=unread` | Shows the user's unread topics; it replaces the `posting` view while on, so it lists unread topics of all groups, not only the ones the user posted in, and the sheet says so under "Show" (also with no group chosen). **Known difference from the plain My Posts list:** the plain list drops sticky topics of groups the user is not in (#458); the browse page has no sticky flag (none of the 11 captures, so a pin cannot be told from the row), so the unread view keeps those rows. In the all-groups unread capture the 50 rows come from 11 groups, up to 13 rows of one group in latest-post order, which fits ordinary unread topics and not a few pins per forum. Same reader and fallback. With a group chosen too, the request is `status=unread&forum_id=<id>`: it lists the unread topics of that group, **not only the ones the user posted in**, and the chip says "Unread in group" (the sheet option keeps "Unread topics in this group") |
| Messages: unread only | **API**: `unread_only=1` with `folder=inbox` (Q6) | server filter, not `hasUnread` over loaded rows |
| Messages: search | **API**: `search=<text>` (full text) | replaces the client "search in loaded messages" |
| Messages: oldest first | **API**: `sort=time` | **dropped by Q7**. The app builds conversations from message pages, so a reversed message order does not give "oldest conversation first" |
| Messages: from a person, has attachments | **not supported** → dropped | |
| Drawer: name / new activity / unread only | Not Ravelry lists: the drawer holds the user's complete group list (no paging) and the activity dot comes from `getGroupActivity` plus local last-opened state | kept as in Q7, Q8. The dot is not a Ravelry read state; the label says "New activity" |
| Thread sort, event filters, group-search sorts | Group search: **API** `best`, `added`, `favorites`; **website (scrape)** also members, posts per day, recently active, name. Thread and event: **not supported** | **dropped by Q7** |

## 3. Proposal per screen

### One control pattern for every list

One **"Filter and sort" bottom sheet** opened from one icon in the top bar of the screen (the existing filter icon becomes this entry point; it already sits there on the feed). The sheet has two groups: **Show** (toggles/radio) and **Sort by** (radio). The icon tints when anything other than the defaults is active, and its content description names the active state ("Filter and sort: unread only, newest activity first. Tap to change."), as `FeedTopBar` does today. A row of chips under the bar shows the active filters with an "x" to clear each (chips are already used for Inbox/Saved). Rules: every option is reachable without drag or gesture; touch targets 48 dp; every state has text, not only colour; text is plain Kotlin / `UiStrings` for shared words ("Unread only", "Newest activity", "Newest started", "Oldest started", "Clear"), English only.

Why a sheet and not the current dropdown: the dropdown holds two items. It cannot hold sort plus several filters and still read well at large font sizes.

### 3.1 Group feed (topics of a group)

| Control | Path | Paging | Saved? |
|---|---|---|---|
| Sort: last activity (default) / original post date | Activity: today's `forums/{id}/topics.json` order if the Step 0 probe shows it is activity order, else website `discuss/browse?forum_id=<id>&sort=replied`. Original post date: **website (scrape), accepted**: "Newest started" sends the bare `sort=started` (newest first), "Oldest started" sends `sort=started_`. The server orders, so every page continues the order | server paging | per account (Q1) |
| Show: All (default) / Unread / Started by me | **One choice, not toggles**, because `discuss/browse` takes one `status`. **website (scrape), accepted**: Unread = `discuss/browse?forum_id=<id>&status=unread` (the state comes from Ravelry, Q6); Started by me = `status=mine`; All = no `status` filter | server paging; no client filtering of loaded rows | per account |

Pinned topics keep their place as today (Q4): no toggle. Dropped: pinned toggle (Q4), hide muted (Q9), has pictures (not supported). The client no longer re-sorts a loaded page. The owner accepted (section 4, answer 10) that the group feed reads the website's `discuss/browse` HTML for a filtered or re-sorted view (the default view can stay on the JSON list).

**Pinned topics in a scraped view.** The browse page shows no sticky flag, so the app does not trust the scraped order for pins. The app takes the sticky topics from page 1 of the JSON list, shows them in the pinned section above the scraped list, and drops them from the scraped rows by topic id. The pinned section then stays as today whatever the sort. Revisit this only if a later probe shows that browse marks sticky topics. The pinned section shows all page-1 sticky topics even when a Show filter is on (for example Unread or Started by me); this is intended (owner answer Q4, "leave pinned as is").

**Paging of the scraped view.** `page=` is 1-based. A browse page holds 50 rows; the JSON feed holds 25. The last page is the one with no `div.pagination`, or the one whose number equals the pager's last-page value (`pagination__last_page`, the "of N" label). The reader must not use "fewer than 25 rows" as the end test.

**Failure handling has two branches.**
1. **Session expired:** a redirect to the login page, or a 401, is a `SessionExpiredException` (the transport's `scrapeHtml` maps it). The app goes to its session-expired / re-login path. It never shows the "not available now" note for it, because the website session cookie does not refresh and every scrape would fail until the user logs in again.
2. **Not readable:** a 403 is a `ForbiddenException` and is never treated as expiry (it shows the note as a failure of the request). A request failure, a changed layout, or no rows where rows are expected also falls back to the normal feed and a short note that the sort or filter is not available now. The fallback order is the plain JSON order of `forums/{id}/topics.json` (no client re-sort); the pinned section is unaffected. The app never shows a partly parsed list or an empty list as a result.

### 3.2 Posts ("My Posts")

Same sheet. Only the options Ravelry supports:
- **Sort: last activity** (default) = `sort=replied`; **original post date** = `sort=started` (both **API**, server order, paging exact). `_` reverses.
- **Group filter** (`discuss/browse?status=posting&forum_id=<id>`) and **unread only** (`discuss/browse?status=unread`) come back on the website (scrape) path, accepted (section 4, answer 10). They use the same reader as the group feed. Sort stays on the API while neither is on. Ravelry takes one `status`, so unread with a group sends `status=unread&forum_id=<id>`: it lists the unread topics of that group, not only the ones the user posted in, and the chip says so. Fallback: the two branches of section 3.1 (re-login on expiry; otherwise the normal My Posts list and a short note).
- The sort options are "Newest activity", "Newest started" and "Oldest started" (`replied`, `started`, `started_`).
- No "pinned first" (sticky means nothing in a cross-group list; see the comment in `getMyPostsPage`).
- The saved choice is separate from the group feed's (Q1).

### 3.3 Messages

| Control | Path | Notes |
|---|---|---|
| Unread only | **API**: `messages/list.json?folder=inbox&unread_only=1` (Q6) | A server-filtered list, not a filter over loaded rows. The conversation list merges inbox and sent pages, so the unread view shows the inbox's unread messages grouped into conversations; the sheet states it. |
| Search | **API**: `search=<text>` | Replaces "search in loaded messages". Applies per folder |
| Inbox / Saved | exists | stays as chips |

Dropped: oldest first (Q7; the API has `sort=time`, but conversations are built client-side from message pages), from a person, has attachments (not supported).

### 3.4 Drawer group list

| Control | Where | Notes |
|---|---|---|
| Sort: custom order (default, exists) / name A→Z / New activity first | client | "New activity first" uses `unreadGroupForumIds` (it means "activity since last opened"). "Most recent activity" is dropped (Q7). Custom order stays stored and is not overwritten by the other sorts: the sort is a view, drag-reorder (Edit) only works in custom order, and the Edit button says why when another sort is active. |
| Unread only | client over `unreadGroupForumIds` | shows only groups with the dot; the selected group stays visible so the user does not lose their place |
| Search groups in the drawer | client | **Open owner question A.** Recommendation: drop it. Nothing in the owner's request or answers supports it, and the drawer already offers name order and unread only. |

The first group is the default group (`GroupOrder.kt` KDoc). That rule stays tied to the **custom** order only, so changing the view sort never changes the default group.

### 3.5 Topic thread, events, group search, profile

No controls (Q7; for the thread and events Ravelry offers no sort or filter). Group search stays as it is: the API's `sort` accepts `best`, `added`, `favorites`; the website offers more (members, posts per day, recently active, name) but the owner did not ask for them.

## 4. Owner's answers (2026-12-27, PR #780) and what stays open

1. **Remember the choice:** per account and per screen (as recommended).
2. **Default feed sort:** last activity (as recommended).
3. **If Ravelry cannot sort that way:** "If Ravelry can't sort that way then we don't provide the filter, have an agent investigate what is possible." Applied in section 2.3: no client sort or filter over loaded pages.
4. **Pinned topics:** "always leave pinned as is." No toggle.
5. **Auto-load while a filter shows few rows:** as recommended: cap 2 extra pages per tap, then a visible "Load more". As built, the auto-load is for the empty list only (no screenful rule): with server-side filters (Q3, Q6) a page is empty only when the client's blocked-user filter hid all of it.
6. **Unread state:** "we should be synchronizing state w/ Ravelry." Unread and filters come from Ravelry (server side), not from a filter over loaded rows.
7. **Extras:** as recommended: Topics I started, drawer sorts (name / new activity), Messages search. Dropped: hide muted, has attachments, Messages oldest-first, thread sort, event filters, group-search sorts, drawer "most recent activity".
8. **Drawer "Unread first":** label "New activity first".
9. **Hide muted:** dropped.

10. **Scrape path (answered "Yes", 2026-12-27):** the group feed may read Ravelry's `discuss/browse` web page (HTML scrape) for **sort by original post date**, **unread only** and **topics I started** in one group. My Posts' **group filter** and **unread only**, which also exist only on that page, use the same path. If the page cannot be read or parsed, the app falls back to the normal feed and shows a short note (section 3.1). The messages controls and My Posts' sort need no scrape. A login redirect or 401 goes to the re-login path, not to the fallback (section 3.1).

**Still open:**
- **Owner question A:** keep or drop "Search groups in the drawer"? Recommendation: drop.
- **Step 0 unknowns:** the default order of `forums/{id}/topics.json` (step 0.1: needs a device or debug-build probe, because it is an authenticated API call the web capture tool cannot make). Answered by the Step 0.2 probe (section 2.2): `discuss/browse` pages with `page=`, 50 rows per page (the pager was seen only with `status=any&sort=started` on one group; the `unread`, `mine` and `posting` views and `sort=replied` were not paged in the probe); the pinned rule in section 3.1 (take sticky topics from page 1 of the JSON list) is needed, because the probe did not show how browse handles sticky topics. Not yet observed: where a sticky topic sits in the browse order, because the probed groups' pages showed none.

## 5. Proposed step PRs (small, in order)

0. **API probe note** (step 0.2 done: recorded in section 2.2, 2026-12-27; step 0.1 is the only open probe) (docs only; test account only; GET only, no `mark_read`/`mark_unread`, no topic `posts.json`, no message show request). Answers, recorded in section 2:
   1. `forums/{id}/topics.json` pages 1 and 2, no `sort`: record topic ids, `replied_at` and `created_at` and fetch both pages back to back. Is page 2 older than page 1? Does the list put pinned topics first?
   2. `discuss/browse?forum_id=<id>&sort=started&status=unread` page 1 and 2 (paging parameter, row ids, whether a sticky flag shows). That list may be short, so also probe a combination with more than one page (for example `status=any&forum_id=<a large group>`, read-only, test account) and record the pager link format and the page size.
   No app change. Step 0 is not needed for My Posts or Messages (documented in section 2.1).
1. **Shared filter-and-sort sheet + chip row component** with the feed's unread filter moved into it. Accessibility tests (content descriptions, 48 dp targets).
2. **Per-account saved view state store** (`StoreNames` entry, `AppStores` factory, iOS parity), wired to the feed.
3. **My Posts**: sort by last activity / original post date (`sort=replied` / `started`, API). Tests check which topics come back first.
4. **Messages**: server-side unread only (`unread_only=1`) and search (`search=`), same sheet. No oldest-first.
5. **Group feed and My Posts on `discuss/browse`** (owner accepted the scrape path). **Split in two PRs: 5a (the group feed: sort by original post date, unread only, started by me; issue #779; done) and 5b (My Posts: group filter and unread only; done: My Posts reads `discuss/browse?status=posting&forum_id=<id>` or `status=unread[&forum_id=<id>]` through the 5a reader, with its own saved choices, the sort in `sort=`, no pinned rule, and the fallback to the JSON `filtered_topics` list in the chosen sort with the note).** The text below describes both: reader (HTML parser with fixture tests) with the fallback to the normal list and a short note, then sort by original post date, unread only and topics I started on the group feed, and group filter and unread only on My Posts. `page=` is 1-based; the last page is one with no `div.pagination` or whose number equals the last-page value; a page holds 50 rows. Fixtures cover a single-page list (no pager), a multi-page list, and a paged `status=unread` capture. Tests check which topic comes first on each page (newest started is bare `started`), and both failure branches: a login redirect or 401 reaches the re-login path, a 403 does not count as expiry, and a request failure, changed layout or empty result falls back to the plain JSON list with the note.
6. **Drawer**: sort views (name, new activity) and unread only, custom order untouched.

Each PR changes one screen or one control and adds unit tests for pure functions and MockEngine tests that check which item comes first. A new endpoint or web page follows the `add-ravelry-endpoint` recipe.

## 6. Feed request cost (why one feed page costs about 26 requests)

`FeedRepository.fetchTopicsPage` calls `forums/{id}/topics.json` (1 request) and `topics/{id}.json` for each topic (about 25), because the list omits the summary and starter and the read marker rides on the detail.

- **API:** `forums/{forum_id}/topics.json` takes only `page` (no `include` or extras parameter and no `page_size`). No other documented endpoint returns a group's topics with summary and starter. `filtered_topics.json` has `page_size` (up to 100) but no forum parameter.
- **Website:** the group forum list page carries topic, age, unread-post count and post count per row; no starter, no summary. `discuss/browse` adds the starter and the started date, and the unread-post count per row, still no summary.
- **Finding:** the unread count and the starter name can come from one website request per page. No Ravelry list carries the summary, so the per-topic detail request stays for the card summary. Whether the summary is worth the cost, or can load lazily for the visible cards only, is a separate decision (not part of this note's controls).
