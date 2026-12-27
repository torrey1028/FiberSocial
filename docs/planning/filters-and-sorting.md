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
2. **Paging.** Pages are 25 topics (`DEFAULT_FEED_PAGE_SIZE`). A client-side sort or filter only sees the pages loaded so far.

## 2. What Ravelry allows (as far as the repo shows)

| Question | Answer | Evidence |
|---|---|---|
| Messages: sort | `sort=time_` is sent today. Descending is the trailing `_`. | `MessagesApi.getMessages`; sort trap in SKILL.md |
| Messages: unread filter, server-side | **Yes**: `unread_only=1` together with `folder=` | `MessagesApi.getMessages`; used by the drawer probe and by the message notification poll (`L/feed/FeedRepository.kt`; the poll that sends `unread_only` is in `L/notifications/NotificationSyncRunner.kt:545`, and `MessageNotifications.kt` only documents it) |
| Messages: search text / sender filter / attachment filter | *Unverified.* Nothing in the app sends one. | none |
| Group topics: default order, and sort parameter | ***Unverified.*** The app sends no `sort` and `FeedRepository.getGroupActivity` (`FeedRepository.kt:275-281`) only "relies on Ravelry's default ordering"; it takes the max over 10 topics because slot 1 can hold an old pinned thread. The "newest activity first" comment in `MyPostsNotifications.kt:43` is about `filtered_topics`, not this endpoint. Whether page 2 is older than page 1 is **not known**. Step 0 checks it first. | `ForumApi.getGroupTopics` |
| Group topics: unread filter, server-side | *Unverified.* None in the app. Unread is derived from `lastRead` vs `postsCount`. | `Topic.hasUnread` |
| My Posts: sort | `sort=replied` works and means newest activity first (confirmed live). Whether `created` / `created_` works on `filtered_topics` is *unverified*, and `created` may also mean "time since", so the direction is unknown for both spellings. | SKILL.md "THE INVERSION"; `RavelryApiClient.kt` comment near `getMyTopics` |
| My Posts: `status` values | `posting` is used. The `getMyTopics` KDoc also names `status=mine`. Direction and effect of both are unprobed. Other values *unverified*. | `ForumApi.getMyTopics`; `getMyTopics` KDoc in `RavelryApiClient.kt` |
| Group search: sort | `favorites` works (used for browse). The `searchGroups` KDoc lists `best` (relevance), `added` (newest) and `favorites`. Direction is unprobed. | `GroupSearchViewModel`; `RavelryApiClient.kt:425-426` |
| Topic list fields | `created_at` and `replied_at` are present on list entries. `created_by_user` and `summary` only on the detail. | `Topic.kt` KDoc |

Sort-trap rules that apply to every item below (SKILL.md, `kmp-code-reviewer.md` category b): ascending is the default, a trailing `_` reverses, and a field that measures "time since" inverts that. Every new `sort` value needs a test that checks **which topics come back first**, not only the displayed order, because the client re-sorts within a page and hides a wrong server direction on page 1.

**What this means for "original post date vs last activity".** Both dates are on every topic the client holds, so the sort can be done on the client with no new API fields. The cost is the paging limit: a client sort reorders only loaded pages. The server default order of a group's topics is **not known** (table above). The cases below hold only if the Step 0 probe shows that every page-2 `replied_at` is older than the oldest non-sticky page-1 `replied_at`. If the probe shows otherwise, the "Last activity" sort is also exact only over loaded pages, the same as "original post date", and the same UI note applies to both.

- Sort by **last activity**: if the probe confirms activity order, pages arrive in the right order already and infinite scroll stays correct. If not, see above.
- Sort by **original post date**: the loaded pages are ordered by activity, so sorting them by creation date shows a correct order of *what is loaded* but a not-yet-loaded page can hold a topic newer than anything shown. Two honest options: (a) find a server `sort` for creation date (Step 0 probe) and use it, so paging stays correct; (b) if there is none, sort the loaded pages and say so in the UI ("Sorted within loaded topics"), and let "load more" keep adding pages that merge into the sorted list.

## 3. Proposal per screen

### One control pattern for every list

One **"Filter and sort" bottom sheet** opened from one icon in the top bar of the screen (the existing filter icon becomes this entry point; it already sits there on the feed). The sheet has two groups: **Show** (toggles/radio) and **Sort by** (radio). The icon tints when anything other than the defaults is active, and its content description names the active state ("Filter and sort: unread only, newest activity first. Tap to change."), as `FeedTopBar` does today. A row of chips under the bar shows the active filters with an "x" to clear each (chips are already used for Inbox/Saved). Rules: every option is reachable without drag or gesture; touch targets 48 dp; every state has text, not only colour; text is plain Kotlin / `UiStrings` for shared words ("Unread only", "Newest activity", "Original post date", "Clear"), English only.

Why a sheet and not the current dropdown: the dropdown holds two items. It cannot hold sort plus several filters and still read well at large font sizes.

### 3.1 Group feed (topics of a group)

| Control | Type | Where it runs | Paging effect | Saved? |
|---|---|---|---|---|
| Unread only | filter (exists) | client over loaded items | An empty filtered list already offers "Check more topics" (`UnreadFilterEmptyState`, `FeedEmptyStates.kt:106-133`, wired at `FeedHome.kt:374-379`). The gap is a filtered list that is short but not empty: the empty state never shows, and `FeedList` paging only fires at the end of the short list. Step 3 adds auto-load for that case only and does not re-implement the empty state. | per account, per screen (see Q1) |
| Sort: last activity (default) / original post date | sort | client, using `repliedAt` / `createdAt` (server option via Step 0 probe) | Conditional on the Step 0 probe of the default order (section 2). If page 2 is older than page 1: activity order is exact. If not: activity order is exact only over loaded pages, like creation order. Creation order is exact only over loaded pages unless a server sort exists | per account |
| Pinned first | toggle, default on | client (`sticky`) | none | per account |
| Hide muted topics | filter | client. Needs an owner decision (Q9): today mute only silences notifications (`NotificationState.kt:181-182`) and the muted set is pruned by sync (`NotificationSyncRunner.kt:336`), so a hidden topic would reappear after a pruning sync | none | per account |
| Topics I started / Topics I replied in | filter | client. `createdByUser` is on the detail already fetched for every card. "Replied in" needs the user's posts: *unverified*, the list does not say it. Propose only "Topics I started" | none | per account |
| Has pictures | filter | client, `imagesCount` | none. Note `imagesCount` is deliberately unused for classification (issue #77, hid topics); as an explicit user filter it is fine but must not change the default view | no |

### 3.2 Posts ("My Posts")

Same sheet as the group feed. Differences:
- **Sort: last activity** is the server's own order (`replied`), so paging is exact. **Original post date**: same rule as 3.1; Step 0 checks both `sort=created` and `sort=created_` on `filtered_topics` (this endpoint inverts "time since" fields, so either spelling may be the newest-first one).
- **Group** filter: pick one of the user's groups. Client-side over loaded items using `forumId` attribution (already computed in `getMyPostsPage`).
- Unread only: same as 3.1.
- No "pinned first" (sticky means nothing in a cross-group list; see the comment in `getMyPostsPage`).
- The unread filter and the sort are separate from the group feed's saved choice (Q1).

### 3.3 Messages

| Control | Where it runs | Notes |
|---|---|---|
| Unread only | **Server**: `unread_only=1` exists and is used already. The conversation list is built from inbox plus sent pages, so a server-filtered unread list must come from the inbox call only. Client alternative: `MessageThread.hasUnread` over loaded threads. | Recommend the client filter over `hasUnread` first (no new fetch path, correct per thread rather than per message), with auto-load while the filtered list is short. Use server `unread_only` only if loaded-page coverage is poor in practice. |
| Sort: newest activity (default) / oldest first | client (`lastActivityAt`) | Oldest-first reverses `THREAD_ORDER` over the **loaded** threads only. Pages arrive newest-first (`sort=time_`), so the oldest loaded conversation is on top, not the oldest conversation, and each "Load more" adds older threads above it. Label it "within loaded messages", as for the other client sorts; or drop the option (Q7) |
| From a person | client, over `counterpart` | loaded threads only. Fits better as a search field (see below) |
| Search sender/subject | client over loaded threads | *Unverified* server search; label it "in loaded messages" |
| Has attachments | *Unverified.* The `Message` model needs checking for an attachment field before this is proposed. Drop from scope unless Step 0 finds one. |
| Inbox / Saved | exists | stays as chips |

### 3.4 Drawer group list

| Control | Where | Notes |
|---|---|---|
| Sort: custom order (default, exists) / name A→Z / unread first / most recent activity | client | "Unread first" uses `unreadGroupForumIds` (it means "activity since last opened"). "Most recent activity" needs new plumbing: `getGroupActivity` is private and `DrawerUnread` exposes only `unreadGroupForumIds` (`FeedRepository.kt:62-67`), not the per-group timestamps. The value is also the max over the first 10 topics of the unverified default order (section 2). Custom order stays stored and is not overwritten by the other sorts: the sort is a view, drag-reorder (Edit) only works in custom order, and the Edit button says why when another sort is active. |
| Unread only | client over `unreadGroupForumIds` | shows only groups with the dot; the selected group stays visible so the user does not lose their place |
| Search groups in the drawer | client | useful for users with many groups; *proposal, owner may drop* |

The first group is the default group (`GroupOrder.kt` KDoc). That rule stays tied to the **custom** order only, so changing the view sort never changes the default group.

### 3.5 Topic thread

- Sort: oldest first (default) / newest first. Newest-first needs the server order for posts (*unverified*; today the app sends no sort) or loads all pages. **Recommend not building**: the thread view's jump-to-last-read and jump-to-newest buttons already serve the need. Listed so the owner can say otherwise.
- Filter "unread posts only": not proposed; jump-to-first-unread covers it.

### 3.6 Events

- Sort: soonest first (exists). Add a filter "events I am attending" only if the saved-events data is already loaded (`SavedEventsParser` exists); *unverified* how it joins to the per-group list. Low priority.

### 3.7 Group search

- Sort when browsing: favorites (today) / name / newest groups. The `searchGroups` KDoc lists `best`, `added` (newest) and `favorites` (`RavelryApiClient.kt:425-426`); a name sort is *unverified*; low priority.

### 3.8 Profile

No controls proposed (short lists).

## 4. Open questions for the owner

1. **Remember the choice?** Recommended: yes, saved per account and per screen (feed, My Posts, Messages, drawer), in a new account-keyed store (`accountSettings.keyed(...)`, as `GroupOrder` does). Today the feed's unread filter is not saved and is shared across groups on purpose (comment in `FeedScreen.kt`). Alternative: keep filters temporary and save only the sort. Recommended answer: save both, and show the chip row so an active filter is never hidden.
2. **Default feed sort?** Recommended: last activity, as today, so nothing changes for existing users.
3. **Original post date over loaded pages only?** If Step 0 finds no server sort for it, recommended: ship the client sort with the visible note "sorted within loaded topics" rather than fetch every page.
4. **Sticky topics when sorting by original post date?** Recommended: keep "pinned first" on by default in group feeds, with a toggle.
5. **Auto-load more while a filter shows few rows?** Cost: each feed page is 1 list request plus one `topics/{id}.json` detail request per topic (about 25), `FeedRepository.kt:418-427`. A cap of 4 extra pages is about 100 detail requests for one tap with a sparse filter. Recommended: yes, but cap at 2 extra pages per tap and stop earlier once a screenful of rows shows, then a visible "Load more" button.
6. **Messages: client or server unread filter?** Recommended: client (`hasUnread`), see 3.3.
7. **Which extras to build?** Recommended: Topics I started, drawer sorts (name / new activity), Messages search; drop Hide muted (see 9), Has attachments, Messages oldest-first (loaded-only order, see 3.3), thread sort, event filters, group-search sorts and the drawer "most recent activity" sort (needs new plumbing, see 3.4) unless asked.
8. **Drawer "Unread first" meaning.** The dot means activity since last opened, not strict unread. Recommended: label the option "New activity first" so the words match the dot.
9. **Hide muted topics: build it, and with what store?** Hiding gives mute a second meaning (today it only silences notifications), and the muted set is pruned by sync, so a hidden topic can reappear with no user action. Recommended: drop the option. If wanted, hiding needs its own durable per-account store (a separate "hidden topics" list), not the mute set.

## 5. Proposed step PRs (small, in order)

0. **API probe note** (docs only, read-only requests by the owner or on a device). Safety: use a **test account only**, never the owner's account (a read-state change would silently clear real unread state). Send list GETs only: `forums/{id}/topics.json`, `forums/filtered_topics.json`, `messages/list.json`. Make no `mark_read`/`mark_unread` call, no topic `posts.json` request and no message show request. Probe order:
   1. **First**: `forums/{id}/topics.json` pages 1 and 2 with no `sort`. Is every page-2 `replied_at` older than the oldest non-sticky page-1 `replied_at`? This decides the "Last activity" paging in 3.1 and the drawer value in 3.4.
   2. `sort=created` and `sort=created_` on `forums/{id}/topics.json` and on `filtered_topics.json` (either may be the inverted "time since" spelling). Record the topic ids and `created_at` values that come first on pages 1 and 2, not only the status code.
   3. `unread` filters, messages search/attachment fields.
   Result goes into section 2 of this note. No app change.
1. **Shared filter-and-sort sheet + chip row component** with the group feed's existing "unread only" moved into it; no new behaviour. Includes accessibility tests (content descriptions, 48 dp targets).
2. **Per-account saved view state store** (`StoreNames` entry, `AppStores` factory, iOS parity) and wiring for the feed's unread filter. Value: the unread choice survives restarts.
3. **Feed sort**: last activity / original post date (client, `createdAt`), plus the "sorted within loaded topics" note, plus auto-load while a filtered list is short but not empty (the empty case already exists, see 3.1; cap per Q5). Tests check order across two pages.
4. **My Posts**: same sheet, sort, group filter.
5. **Messages**: unread-only and oldest-first, using the same sheet; auto-load while short.
6. **Drawer**: sort views (name, new activity) and unread only, custom order untouched. A "most recent activity" sort is a separate, larger step: it makes `getGroupActivity` public, adds per-group timestamps to `DrawerUnread`, and depends on the Step 0 default-order result. Size it separately or drop it.
7. **Extras**: topics I started; then search in Messages. (Hide muted only after Q9.)

Each PR changes one screen or one control, adds unit tests for the pure filter and sort functions (they are plain functions over lists, like `filterUnread`), and needs no new Ravelry endpoint unless Step 0 finds a server sort worth using. If one is used, it follows the `add-ravelry-endpoint` recipe (MockEngine test that checks which item comes first).
