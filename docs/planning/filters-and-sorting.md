# Filters and sorting — design note

Status: proposal, for the owner to confirm before any code is built.
Source: owner feedback, 2026-12-27: "should be able to filter messages, groups, posts, etc., filters should include unread. groups and posts should be able to be reordered both by original post date and last activity date. also add any other filters or controls that make sense".

All paths below are under `src/common/` (`logic/commonMain/kotlin/com/myhobbyislearning/fibersocial/` = `L/`, `compose/commonMain/kotlin/com/myhobbyislearning/fibersocial/` = `C/`).

## Evidence limits

- The public Ravelry API page (https://www.ravelry.com/api) returned only a login form when this note was written. **No parameter below is checked against the official docs.** Server-side claims rest on what the app already sends, on `.claude/skills/add-ravelry-endpoint/SKILL.md` ("Confirmed live" notes), and on code comments. Anything else is marked *unverified*. Step 0 of the plan below checks each unverified parameter with a read-only probe before any UI depends on it.
- No device or logged-in request was made for this note.

## 1. What exists today

| Screen | Sort today | Source of the order | Filter today |
|---|---|---|---|
| Group feed (topics of one group) | Sticky first, then newest reply first | Client. `getGroupTopics` sends no `sort` (`L/forum/ForumApi.kt` `getGroupTopics`), so the server order is the default one. `FeedRepository.fetchTopicsPage` then re-sorts **each loaded page** by `sticky` desc, then `lastPostAt` desc (`L/feed/FeedRepository.kt`, `.sortedWith(...)` in `fetchTopicsPage`) | Top bar filter icon (`AppIcons.FilterList`, `C/feed/FeedTopBar.kt`): a dropdown with "all" / "unread only". Client-side over the loaded items (`filterUnread`, `C/feed/FeedList.kt`; state `showUnreadOnly` in `C/feed/FeedScreen.kt`, in memory, **not saved**, shared across groups). Blocked users are filtered client-side too (`filterBlocked`). A "pinned" section can be collapsed (`pinnedCollapsed`, in memory). |
| Posts ("My Posts") | Newest activity first | Server: `filtered_topics.json?status=posting&sort=replied` (`getMyTopics`). `replied` measures "time since the latest reply", so the bare value is newest-first (SKILL.md, "THE INVERSION"). Then `getMyPostsPage` re-sorts the page by `lastPostAt` desc | The same filter icon and `showUnreadOnly` flag as the group feed. Injected pins of non-group forums are dropped (issue #458). |
| Messages | Newest conversation activity first | Server: `messages/list.json?sort=time_` per folder (`L/messages/MessagesApi.kt` `getMessages`). Client: `groupIntoThreads` builds conversations and sorts with `THREAD_ORDER` = `lastActivityAt` desc (`L/messages/MessageThreads.kt`) | Inbox / Saved chips (`MessageViewChips`, `C/messages/MessagesScreen.kt`). No unread filter in the list. Blocked users filtered client-side (`filterBlockedThreads`). The top-bar filter icon is hidden here (`showFilter = false`). |
| Drawer group list | User's custom order | Client: `reconcileGroupOrder` (`L/feed/GroupOrder.kt`); saved per account (`StoreNames.GROUP_ORDER`, `AppStores.newGroupOrder`). New groups append at the bottom. The first group is the default group. | None. "Edit" button starts drag-reorder mode (`C/feed/GroupDrawer.kt`). Unread dots per group exist (`unreadGroupForumIds`, "activity since last opened", not strict unread, see `DrawerUnread` in `FeedRepository.kt`). |
| Topic thread | Oldest post first (page order) | Server (`topics/{id}/posts.json`, no sort sent) | None. Jump to last read / newest buttons (`C/feed/TopicDetailScreen.kt`). |
| Events (per group) | Soonest first | Client: `sortedWith(compareBy(nullsLast()) { it.event.startsAt })` in `L/events/EventsViewModel.kt` over scraped group pages | None. |
| Group search / browse | Blank query: `sort=favorites`. With query: server relevance (no `sort` sent) | Server (`L/feed/GroupSearchViewModel.kt` `BROWSE_SORT`, `sortFor`) | Text query only. |
| Profile | Server order of projects and groups | Server / scrape | None. |

Two facts that shape everything below:

1. **Per-topic data comes from a detail request.** The group feed fetches `topics/{id}.json` for every topic on the page (summary, starter, read marker). `Topic` carries `createdAt` (original post date), `repliedAt` (last activity) and `lastRead`/`postsCount` (unread). So after a page loads, the client has both dates and the unread state for every topic **on that page**. (`L/feed/models/Topic.kt`)
2. **Paging.** Pages are 25 topics (`DEFAULT_FEED_PAGE_SIZE`). A client-side sort or filter only sees the pages loaded so far.

## 2. What Ravelry allows (as far as the repo shows)

| Question | Answer | Evidence |
|---|---|---|
| Messages: sort | `sort=time_` is sent today. Descending is the trailing `_`. | `MessagesApi.getMessages`; sort trap in SKILL.md |
| Messages: unread filter, server-side | **Yes**: `unread_only=1` together with `folder=` | `MessagesApi.getMessages`; used by the drawer probe and by the message notification poll (`L/feed/FeedRepository.kt`, `L/notifications/MessageNotifications.kt`) |
| Messages: search text / sender filter / attachment filter | *Unverified.* Nothing in the app sends one. | none |
| Group topics: sort parameter | *Unverified.* The app sends none and relies on the default order (comment in `FeedRepository.getGroupActivity`). | `ForumApi.getGroupTopics` |
| Group topics: unread filter, server-side | *Unverified.* None in the app. Unread is derived from `lastRead` vs `postsCount`. | `Topic.hasUnread` |
| My Posts: sort | `sort=replied` works and means newest activity first (confirmed live). Whether `created` / `created_` works on `filtered_topics` is *unverified*. | SKILL.md "THE INVERSION"; `RavelryApiClient.kt` comment near `getMyTopics` |
| My Posts: `status` values | `posting` is used. Other values *unverified*. | `ForumApi.getMyTopics` |
| Group search: sort | `favorites` works (used for browse). Others *unverified*. | `GroupSearchViewModel` |
| Topic list fields | `created_at` and `replied_at` are present on list entries. `created_by_user` and `summary` only on the detail. | `Topic.kt` KDoc |

Sort-trap rules that apply to every item below (SKILL.md, `kmp-code-reviewer.md` category b): ascending is the default, a trailing `_` reverses, and a field that measures "time since" inverts that. Every new `sort` value needs a test that checks **which topics come back first**, not only the displayed order, because the client re-sorts within a page and hides a wrong server direction on page 1.

**What this means for "original post date vs last activity".** Both dates are on every topic the client holds, so the sort can be done on the client with no new API fields. The cost is the paging limit: a client sort reorders only loaded pages. If the server default order is by last activity (the app's own code assumes so: "page 1 = newest activity"), then:

- Sort by **last activity**: pages arrive in the right order already. Infinite scroll stays correct.
- Sort by **original post date**: the loaded pages are ordered by activity, so sorting them by creation date shows a correct order of *what is loaded* but a not-yet-loaded page can hold a topic newer than anything shown. Two honest options: (a) find a server `sort` for creation date (Step 0 probe) and use it, so paging stays correct; (b) if there is none, sort the loaded pages and say so in the UI ("Sorted within loaded topics"), and let "load more" keep adding pages that merge into the sorted list.

## 3. Proposal per screen

### One control pattern for every list

One **"Filter and sort" bottom sheet** opened from one icon in the top bar of the screen (the existing filter icon becomes this entry point; it already sits there on the feed). The sheet has two groups: **Show** (toggles/radio) and **Sort by** (radio). The icon tints when anything other than the defaults is active, and its content description names the active state ("Filter and sort: unread only, newest activity first. Tap to change."), as `FeedTopBar` does today. A row of chips under the bar shows the active filters with an "x" to clear each (chips are already used for Inbox/Saved). Rules: every option is reachable without drag or gesture; touch targets 48 dp; every state has text, not only colour; text is plain Kotlin / `UiStrings` for shared words ("Unread only", "Newest activity", "Original post date", "Clear"), English only.

Why a sheet and not the current dropdown: the dropdown holds two items. It cannot hold sort plus several filters and still read well at large font sizes.

### 3.1 Group feed (topics of a group)

| Control | Type | Where it runs | Paging effect | Saved? |
|---|---|---|---|---|
| Unread only | filter (exists) | client over loaded items | Few rows may show after filtering; the list must auto-load the next page while the filtered list is short, otherwise "unread only" looks empty while page 2 holds unread topics. Today's `UnreadFilterEmptyState` should offer "Load more" when `hasMore`. | per account, per screen (see Q1) |
| Sort: last activity (default) / original post date | sort | client, using `repliedAt` / `createdAt` (server option via Step 0 probe) | See section 2: activity order is exact; creation order is exact only over loaded pages unless a server sort exists | per account |
| Pinned first | toggle, default on | client (`sticky`) | none | per account |
| Hide muted topics | filter | client. Muted topics are already stored per account (`MutedTopicsStore`) | none | per account |
| Topics I started / Topics I replied in | filter | client. `createdByUser` is on the detail already fetched for every card. "Replied in" needs the user's posts: *unverified*, the list does not say it. Propose only "Topics I started" | none | per account |
| Has pictures | filter | client, `imagesCount` | none. Note `imagesCount` is deliberately unused for classification (issue #77, hid topics); as an explicit user filter it is fine but must not change the default view | no |

### 3.2 Posts ("My Posts")

Same sheet as the group feed. Differences:
- **Sort: last activity** is the server's own order (`replied`), so paging is exact. **Original post date**: same rule as 3.1; Step 0 checks `sort=created_` on `filtered_topics`.
- **Group** filter: pick one of the user's groups. Client-side over loaded items using `forumId` attribution (already computed in `getMyPostsPage`).
- Unread only: same as 3.1.
- No "pinned first" (sticky means nothing in a cross-group list; see the comment in `getMyPostsPage`).
- The unread filter and the sort are separate from the group feed's saved choice (Q1).

### 3.3 Messages

| Control | Where it runs | Notes |
|---|---|---|
| Unread only | **Server**: `unread_only=1` exists and is used already. The conversation list is built from inbox plus sent pages, so a server-filtered unread list must come from the inbox call only. Client alternative: `MessageThread.hasUnread` over loaded threads. | Recommend the client filter over `hasUnread` first (no new fetch path, correct per thread rather than per message), with auto-load while the filtered list is short. Use server `unread_only` only if loaded-page coverage is poor in practice. |
| Sort: newest activity (default) / oldest first | client (`lastActivityAt`) | cheap; oldest-first is a reversal of `THREAD_ORDER` |
| From a person | client, over `counterpart` | loaded threads only. Fits better as a search field (see below) |
| Search sender/subject | client over loaded threads | *Unverified* server search; label it "in loaded messages" |
| Has attachments | *Unverified.* The `Message` model needs checking for an attachment field before this is proposed. Drop from scope unless Step 0 finds one. |
| Inbox / Saved | exists | stays as chips |

### 3.4 Drawer group list

| Control | Where | Notes |
|---|---|---|
| Sort: custom order (default, exists) / name A→Z / unread first / most recent activity | client | "Unread first" uses `unreadGroupForumIds` (it means "activity since last opened"). "Most recent activity" uses `getGroupActivity` results already fetched for the dots. Custom order stays stored and is not overwritten by the other sorts: the sort is a view, drag-reorder (Edit) only works in custom order, and the Edit button says why when another sort is active. |
| Unread only | client over `unreadGroupForumIds` | shows only groups with the dot; the selected group stays visible so the user does not lose their place |
| Search groups in the drawer | client | useful for users with many groups; *proposal, owner may drop* |

The first group is the default group (`GroupOrder.kt` KDoc). That rule stays tied to the **custom** order only, so changing the view sort never changes the default group.

### 3.5 Topic thread

- Sort: oldest first (default) / newest first. Newest-first needs the server order for posts (*unverified*; today the app sends no sort) or loads all pages. **Recommend not building**: the thread view's jump-to-last-read and jump-to-newest buttons already serve the need. Listed so the owner can say otherwise.
- Filter "unread posts only": not proposed; jump-to-first-unread covers it.

### 3.6 Events

- Sort: soonest first (exists). Add a filter "events I am attending" only if the saved-events data is already loaded (`SavedEventsParser` exists); *unverified* how it joins to the per-group list. Low priority.

### 3.7 Group search

- Sort when browsing: favorites (today) / name / newest groups. Parameter values *unverified*; low priority.

### 3.8 Profile

No controls proposed (short lists).

## 4. Open questions for the owner

1. **Remember the choice?** Recommended: yes, saved per account and per screen (feed, My Posts, Messages, drawer), in a new account-keyed store (`accountSettings.keyed(...)`, as `GroupOrder` does). Today the feed's unread filter is not saved and is shared across groups on purpose (comment in `FeedScreen.kt`). Alternative: keep filters temporary and save only the sort. Recommended answer: save both, and show the chip row so an active filter is never hidden.
2. **Default feed sort?** Recommended: last activity, as today, so nothing changes for existing users.
3. **Original post date over loaded pages only?** If Step 0 finds no server sort for it, recommended: ship the client sort with the visible note "sorted within loaded topics" rather than fetch every page.
4. **Sticky topics when sorting by original post date?** Recommended: keep "pinned first" on by default in group feeds, with a toggle.
5. **Auto-load more while a filter shows few rows?** Recommended: yes, up to a cap of 4 extra pages per tap, then a visible "Load more" button.
6. **Messages: client or server unread filter?** Recommended: client (`hasUnread`), see 3.3.
7. **Which extras to build?** Recommended: Hide muted, Topics I started, drawer sorts (name / unread / activity), Messages search; drop Has attachments, thread sort, event filters and group-search sorts unless asked.
8. **Drawer "Unread first" meaning.** The dot means activity since last opened, not strict unread. Recommended: label the option "New activity first" so the words match the dot.

## 5. Proposed step PRs (small, in order)

0. **API probe note** (docs only, read-only requests by the owner or on a device): check `sort` values on `/forums/{id}/topics.json` and `filtered_topics.json` (creation date, activity), `unread` filters, messages search/attachment fields. Result goes into section 2 of this note. No app change.
1. **Shared filter-and-sort sheet + chip row component** with the group feed's existing "unread only" moved into it; no new behaviour. Includes accessibility tests (content descriptions, 48 dp targets).
2. **Per-account saved view state store** (`StoreNames` entry, `AppStores` factory, iOS parity) and wiring for the feed's unread filter. Value: the unread choice survives restarts.
3. **Feed sort**: last activity / original post date (client, `createdAt`), plus the "sorted within loaded topics" note, plus auto-load while filtered list is short. Tests check order across two pages.
4. **My Posts**: same sheet, sort, group filter.
5. **Messages**: unread-only and oldest-first, using the same sheet; auto-load while short.
6. **Drawer**: sort views (name, new activity) and unread only, custom order untouched.
7. **Extras**: hide muted, topics I started; then search in Messages.

Each PR changes one screen or one control, adds unit tests for the pure filter and sort functions (they are plain functions over lists, like `filterUnread`), and needs no new Ravelry endpoint unless Step 0 finds a server sort worth using. If one is used, it follows the `add-ravelry-endpoint` recipe (MockEngine test that checks which item comes first).
