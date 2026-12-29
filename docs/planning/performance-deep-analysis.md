# Performance: deep analysis (second pass)

A second, deeper analysis for the performance investigation (issue #781). The first pass is
PR #786 (`docs/planning/performance.md` on branch `perf/measurements`). This note looks for what
that pass missed. It changes no code.

## 1. Method and limits

- Sources: the code on `main` (commit `c5e04e0d`), the measurements and both reviews of PR #786,
  `docs/planning/filters-and-sorting.md`, and the offline copy of Ravelry's API documentation in
  this repository (`docs/api/RavelryApiDocumentation.html`, captured July 2026; called "API doc"
  below, with line numbers).
- No build, no device, no simulator and no request to Ravelry was used. Ravelry's live
  documentation page was not read; the offline copy was enough.
- Every number marked "estimate" is arithmetic on the #786 figures or on the code. It is not a
  measurement. Section 8 lists the measurement that confirms each one.
- Baseline: PR #786's "Round 1 re-measurement (minified build)": the minified `perf` build,
  median of 7 runs, OnePlus 9 Pro, Wi-Fi, 15 groups. Rows that #786 did not measure again on
  that build (hot start, open a topic, Messages, group switch, memory) still come from its first,
  unminified run; this note marks them with *. #786 saw the requests 0.1 to 0.4 s slower in the
  minified run and puts that most likely on the day's network, so use the figures for their
  shape, not for the last 0.5 s.
- Paths: `L/` is `src/common/logic/commonMain/kotlin/com/myhobbyislearning/fibersocial/`,
  `C/` is `src/common/compose/commonMain/kotlin/com/myhobbyislearning/fibersocial/`,
  `A/` is `src/platform/android/app/src/main/kotlin/com/myhobbyislearning/fibersocial/`,
  `I/` is `src/platform/ios/composeApp/iosMain/kotlin/com/myhobbyislearning/fibersocial/`.

The figures from #786 that this note builds on (minified `perf` build, median of 7 runs,
OnePlus 9 Pro, Wi-Fi, 15 groups):

| Stage | Takes | Requests |
|---|---|---|
| `current_user.json` | 0.52 s | 1 |
| Memberships page (scrape) | 0.54 s | 1 |
| `groups/search.json`, all at once (one request: 0.38 to 0.61 s) | 1.06 s | 15 |
| Topic list | 0.19 s | 1 |
| Topic details, 4 at a time (one request: 0.12 to 0.14 s) | 2.31 s | 50 |
| Cold start to first content (range 4.29 to 4.98 s) | 4.82 s | 68 |
| Right after first content: all finish within 1.5 s | | 32 |

## 2. Summary

The first pass found the two fan-outs (group searches, topic details) and the main-thread
parsing. This pass adds these points. Each has a section below.

1. **Every API request decrypts the token twice on the main thread** (Android Keystore; on iOS
   two Keychain reads). A cold start does about 135 decrypts before first content. Nothing caches
   the token in memory. (D1)
2. **The main thread is on the critical path of the network stages, not only a jank source.**
   The #786 figures show about 0.5 to 0.7 s in the search stage and about 0.5 to 0.7 s in the
   detail stage that one request time does not explain. (D2)
3. **A card needs the detail request for three fields only**: the starter's name, the starter's
   avatar and the summary. All other card fields are in the list response. So the list can be
   shown at once, and details can load for visible cards only and be cached. (Section 3.1, D3,
   D4)
4. **One failed detail request fails the whole feed page** (`awaitAll` without isolation). With
   50 requests per page that multiplies a small failure rate. (D5)
5. **A group's id and forum id never change, but the app resolves them again on every start,
   every pull-to-refresh, every background sync and every profile open.** A saved map removes
   the search fan-out for all of them. (D6)
6. **Pull-to-refresh on the feed repeats the whole cold-start chain** (68 requests) to refresh
   one topic list. (D7)
7. **Ravelry's API has features the app does not use**: `forums/sets.json` (may give the user's
   forums in one request), `extras=1` (unread message and reply counts on any call) and ETags
   (HTTP 304). Each needs one probe first. (D8, D9, D10)
8. **The drawer dots and the feed details share one 4-wide limiter**, so background dot requests
   can delay a group switch. The dot refresh also runs on every foreground activation with no
   minimum interval. (D11, D12)
9. **Each group page is parsed twice** by the HTML parser, on the main thread, for every group,
   right at first content. (D13)
10. **On iOS a full notification sync can run during a cold start**, on the main thread, with
    its own HTTP client, and repeats the group resolution. (D14)
11. **On Android a rotation or a dark-mode switch reloads everything** (about 100 requests and
    the full-page spinner), because the load call has no "already loaded" check. (D19)
12. **Post and summary text is parsed on the main thread during scrolling**, and parsed again
    on every return to a screen. (D18)
13. **Group count scaling**: today `55 + 3G` requests per cold start (G = groups): 100 at
    15 groups, 205 at 50, 355 at 100. A design with a flat start-up is in section 3.2.

Estimated effect of the merged plan (section 6) on a later cold start with 15 groups: first
content from about 4.8 s to about 0.7 to 1.0 s, with 1 to 9 requests before it instead of 68.
This is an estimate; its inputs are in section 6.

## 3. The owner's two questions

### 3.1 Request count against the Ravelry website, and is the detail request needed

| Content (one page of a group's topics) | Website | App today | App, proposed |
|---|---|---|---|
| Requests | 1 page (`/discuss/<group>/` or `discuss/browse`) | 1 list + 50 details = 51 | 1 list, then details for visible cards only (about 6 to 10), 0 for topics seen before |
| Rows | 50 (`discuss/browse`) | 50 | 50 |
| Title, post count, last post, unread count | yes | yes, from the list | from the list |
| Starter name | `discuss/browse` only | from the detail | from the detail or the cache |
| Starter avatar | no | from the detail | from the detail or the cache |
| Summary text | no | from the detail | from the detail or the cache |

The website shows less per row than the app's card. It shows no summary and no avatar, so it
needs one request. The app's 50 extra requests buy exactly the fields in the last three rows.

**What a card uses from `topics/{id}.json`.** `Topic.toFeedItem`
(`L/feed/FeedRepository.kt:438-465`) and `TopicCard` (`C/feed/TopicCard.kt`):

| Card element | `TopicCard.kt` | Field | In the list response? |
|---|---|---|---|
| Pinned label | 59-66 | `sticky` | yes |
| Title | 71-76 | `title` | yes |
| "Started ... ago" | 81 | `created_at` | yes |
| Post count, "N new" | 119-133 | `forum_posts_count`, `last_read` | yes |
| "Last post ..." | 142-149 | `replied_at` | yes |
| Avatar | 68 | `created_by_user.small_photo_url` | **no** |
| "by @name" | 84-94 | `created_by_user.username` | **no** |
| Summary | 103-108 | `summary`, `summary_html` | **no** |

Evidence for the last column: the API doc lists `Topic (list)` (line 39543: `archived`,
`created_at`, `forum_id`, `forum_images_count`, `forum_posts_count`, `id`, `last_read`,
`latest_reply`, `locked`, `replied_at`, `sticky`, `title`, `watched`) and `Topic (full)` (line
39978), which adds `created_by_user`, `forum`, `summary` and `summary_html`. The model's KDoc
says the same (`L/feed/models/Topic.kt:11-13` and `:31-43`, where `last_read` is "present on both
list and detail"). The block filter (`filterBlocked`,
`C/feed/FeedList.kt:68-69`) also needs the starter's name.

**Can the list, `discuss/browse` or lazy loading give these fields?**

- The list response: no. `forums/{id}/topics.json` takes only `page` (API doc line 7239) and
  returns `Topic (list)`.
- `discuss/browse`: the starter's name only (`filters-and-sorting.md` sections 2.2 and 6). No
  avatar and no summary. It would add an HTML scrape to the default path to remove one of three
  fields, so it does not remove the detail request for a card that shows a summary.
- Lazy loading: yes. The first screen shows about 6 to 10 cards (fewer rows when the pinned
  section is collapsed). The other 40 details are for cards that are not on screen.
- A cache: yes. The starter of a topic never changes. The summary changes only when the author
  edits it. A map from topic id to (starter, summary) makes the detail a once-per-topic cost
  instead of a once-per-view cost.

**Answer.** A per-topic detail request is not needed to show a card. It is needed to complete
three fields of it. Recommended design (D3 and D4): publish the page from the list response
at once; fetch details only for cards on or near the screen; keep (starter, summary) per topic
in memory and later on disk. How often a topic has a summary at all is not known (it is an
optional author field). If few topics have one, the detail request mostly buys the avatar and
the name. Measurement M3 answers this.

A filtered or re-sorted view built on `discuss/browse` (filters step 5) gets the starter's name
with the rows. It should use the same cache and the same lazy detail loading for the avatar and
the summary, not 50 details per page.

### 3.2 Group loading against the number of groups

**Requests today.** G is the number of groups.

| When | Requests | Source | G = 15 | G = 50 | G = 100 |
|---|---|---|---|---|---|
| Before first content | `53 + G`: `current_user`, memberships page, G searches, list, 50 details | `L/groups/GroupsApi.kt:44-63`, `L/feed/FeedRepository.kt:416-436` | 68 | 103 | 153 |
| After first content: dots | `2 + G`: posted-in topics, inbox probe, one topic list per group | `FeedRepository.kt:167-191`, `288-332` | 17 | 52 | 102 |
| After first content: events | `G`: one group page per group | `C/feed/FeedScreen.kt:592-595`, `L/events/EventsViewModel.kt:113-127` | 15 | 50 | 100 |
| **Cold start total** | `55 + 3G` | | **100** | **205** | **355** |
| iOS, when a sync is due (D14) | about `5 + 2G + E` more (E = saved events) | `L/notifications/NotificationSyncRunner.kt` | 35 | 105 | 205 |
| Each background sync | about `5 + 2G + E` | same | 35 | 105 | 205 |
| Each foreground activation | `2 + G` (dots, no minimum interval) | `FeedScreen.kt:148-153` | 17 | 52 | 102 |
| Each feed pull-to-refresh | `53 + G` (D7) | `L/feed/FeedViewModel.kt:612-630` | 68 | 103 | 153 |

The G = 15 column matches the #786 log (68 before first content, 32 after it).

The search count is a lower bound. `getGroup` tries up to four queries one after another for a
group whose first search does not find it (`GroupsApi.kt:99-126`), so one group can cost four
requests.

**Likely time (estimates).** Only the 15-group figures are measured.

| Stage | G = 15 (measured, minified build) | G = 50 (estimate) | G = 100 (estimate) |
|---|---|---|---|
| Group searches | 1.06 s | 2.5 to 3.1 s | 4.5 to 6.3 s |
| Earliest start of the topic list | 2.3 s | 3.8 to 4.4 s | 5.8 to 7.6 s |
| First content | 4.8 s | 6.3 to 6.9 s | 8.3 to 10.1 s |
| Dots finished after first content | within 1.5 s (estimate 0.7 s) | about 2.4 s (estimate) | about 4.8 s (estimate) |

Reasoning: the 15 searches took 1.06 s although one takes 0.38 to 0.61 s and no limit applies. The
low figure assumes the extra 0.5 to 0.7 s is per-response work on the main thread (about 40 ms
each, see D2), which grows with G: 0.5 s + G x 0.04 s. The high figure assumes the network runs
only about 8 searches at a time: G / 8 x 0.5 s. The first content is the topic list start plus
0.19 s plus the details (2.31 s). The dots run 4 at a time at about 0.19 s per topic list (G / 4 x
0.19 s, an estimate; #786 measured only that the 15-group burst finishes within 1.5 s). None of
this includes a rate limit answer (D15): a search that fails is treated as "group not found", so
at 100 parallel searches a group can silently drop out of the drawer (`GroupsApi.kt:128-135`, and
the `getUserGroupsResult` KDoc at `L/feed/RavelryApiClient.kt:176-182`).

The events stage has no limit at all: G group pages are requested at once, and each is parsed
twice on the main thread (D13). At 100 groups that is 100 parallel page loads and 200 HTML
parses on the main thread while the user makes the first taps.

**A design that keeps start-up flat.**

1. **Saved group map** (D6). Keep one shared map from permalink to (group id, forum id, name,
   badge), and per account a list of the permalinks the user is a member of. The map values do
   not change. On a start, show the drawer and open the last group from the saved map and the
   account's list with no request. In the background, read the memberships page (1 request) and
   run a search only for a permalink that is not in the map (0 on a normal day). Remove a group
   from the account's list only when the memberships page no longer lists it; never prune on
   an incomplete resolution.
2. **Start the topic list at once** (D16). Save the forum id with the last destination. The
   topic list then starts at about 0.2 s, in parallel with `current_user`.
3. **List first, details for visible cards** (D3, D4). First content needs 1 request.
4. **Dots on a budget** (D11, D12). After first content and on a separate limiter: refresh a
   group's dot only when its last check is older than a set time (for example 10 minutes), at
   most K groups per activation (for example 8), drawer order first. If the probes of D8 and D9
   work, the Posts and Messages dots cost 0 extra requests.
5. **Events on demand** (D13). Load a group's events when the drawer or the Events screen needs
   them, 4 at a time, and reuse what the background sync already read.

Start-up requests in this design, for any G: 1 before first content (plus about 8 details for
the visible cards, 0 when cached), then 2 in the background (`current_user`, memberships), then
at most K dot requests. That is about 11 to 19 requests at 15, 50 and 100 groups, against 100,
205 and 355 today.

## 4. Findings

Each finding has: evidence, expected gain (an estimate with its reasoning), risk, size (S, M, L),
whether the user sees a change, and how to measure it.

### D1. The token store is read and decrypted on every request, on the main thread

- **Evidence.** `RavelryJsonTransport.authenticatedRequest` loads the token to check its expiry
  (`L/net/RavelryJsonTransport.kt:105`), and each request builder loads it again for the header
  (`:101`). Each load is `KeyValueTokenStorage.load` (`L/auth/KeyValueTokenStorage.kt:16`):
  a store read and a JSON decode of the token (`L/storage/JsonKeyValueEntry.kt:22-25`). On
  Android the read is an AES-GCM decrypt with an Android Keystore key
  (`A/storage/KeystoreKeyValueStore.kt:38-44`, `133-149`); only the key handle is cached. On iOS
  it is a `SecItemCopyMatching` call (`I/storage/IosKeyValueStores.kt:126`). A page scrape loads
  it once (`L/net/RavelryWebTransport.kt:92`). The calls run in the caller's context, which is
  `Dispatchers.Main.immediate` on Android (`A/feed/FeedAndroidViewModel.kt:37`) and `MainScope()`
  on iOS. The image loaders already avoid this cost with a 30 s cache, and its KDoc names the
  reason (`L/net/SessionCookieCache.kt`: "a decrypt on Android, a Keychain read on iOS"). The
  API transports do not use it.
- **Count.** Cold start to first content: 67 API requests x 2 + 1 scrape = 135 decrypts. The
  burst after it: about 17 x 2 + 15 = 49 more.
- **Expected gain.** The cost of one Keystore decrypt on the test phone is not known. A Keystore
  operation is a call into a system service, so a few milliseconds each is a fair guess. At 2 to
  10 ms that is 0.3 to 1.4 s of main-thread time in a cold start. Part of it is on the critical
  path: 15 searches start with 30 decrypts back to back before the first request leaves. This
  may be a cause of the frame stall #786 saw at 1.5 to 1.8 s.
- **Fix.** Keep the decoded token in memory, process-wide (the app builds several
  `KeyValueTokenStorage` objects: feed, auth, image loader, sync worker). The holder caches only
  a non-null token. It refills on `save` and empties on `clear`. A miss (nothing held) always
  goes to the store. It never caches a `null` from the store: `KeystoreKeyValueStore.readString`
  (`A/storage/KeystoreKeyValueStore.kt:147-158`) returns `null` both for a value that is
  removed because it cannot be decrypted and for a Keystore that is busy right now (the value
  stays on disk). A cached `null` from one busy read would make every request throw
  `SessionExpiredException("Not authenticated")` until the process dies, a forced logout on a
  transient error.
- **Risk.** Low to medium. Every writer must go through the same holder, or a refreshed token is
  missed. The writers: `AuthRepository` (`L/auth/AuthRepository.kt:39`, `:58`, `:70`), which
  exists once per view-model graph (feed and auth, on both platforms), and the sync's own storage
  objects. The refresh already runs under one process-wide lock (`RavelryJsonTransport.kt:224-235`).
- **Size.** S. **User-visible.** No.
- **Measure.** M1: time `tokenStorage.load()` in the perf build and count the calls per start.

### D2. The main thread is on the critical path of the network stages

- **Evidence (arithmetic on #786, minified build).** 15 searches run in parallel and one takes
  0.38 to 0.61 s, but the stage takes 1.06 s. 50 details at 4 in parallel are 13 rounds (the
  last has 2) of 0.12 to 0.14 s = 1.56 to 1.82 s, but the stage takes 2.31 s. Each stage has
  about 0.5 to 0.7 s that the request time does not explain.
  All response handling runs on the main thread: no code in `L/` or `C/` switches dispatcher.
  Per response that is two token decrypts (D1), a body-to-string read, a JSON decode (25 full
  group objects per search, `GroupsApi.kt:129`), and `toFeedItem`.
- **Other explanations.** New connections for the parallel searches, or the server answering
  parallel requests more slowly. The log cannot tell these apart. #786 also saw its requests 0.1 to
  0.4 s slower in the minified run, so part of the gap may be the day's network.
- **Expected gain.** If the unexplained time is main-thread work, moving decoding off the main
  thread (#786 proposal 3) and D1 cut first content by about 1.0 to 1.4 s, and do not only remove
  jank. That raises the value of proposal 3.
- **Risk, size.** As #786 proposal 3. **User-visible.** No.
- **Measure.** M2: per response, log the time from headers received to decoded object, and the
  time a ready response waits for the main thread. Take a Perfetto trace of the minified perf
  build.

### D3. Publish the list first; fetch details for visible cards only

- **Evidence.** `fetchTopicsPage` waits for all details before it returns
  (`FeedRepository.kt:416-436`). The list response already holds every card field except the
  three in section 3.1. The same code serves page 2, a group switch, the group preview
  (`L/feed/GroupPreviewViewModel.kt:120-122`) and My Posts (`FeedRepository.kt:367-414`).
- **Design.** Build the cards from the list response and publish. A card without details shows
  the title, counts and times, and a neutral avatar placeholder. Fetch details for the cards on
  screen and a few ahead of the scroll direction, 4 at a time. Cancel requests for cards that
  left the screen. The page sort needs no detail (`sticky` and `replied_at` are in the list).
- **Blocked users.** The block filter needs the starter's name. A list-first card of a blocked
  starter would show its title before the detail arrives. Options: hold back a card whose
  starter is unknown only when the block list is not empty, or accept the title. The owner
  decides.
- **Expected gain.** First content after the list: 2.31 s earlier on a cold start (4.8 s to
  about 2.5 s with nothing else changed). Page 2 and a group switch: 2.3* to 2.7 s to about
  0.2 s for the rows, plus about 0.3 s for the visible details (two rounds of 4). Requests per
  page: 51 to about 9 when the user does not scroll.
- **Difference from #786 proposal 1.** Proposal 1 still waits for the first 8 to 10 details
  before it shows anything, and then fetches all the rest. This version waits for none and
  fetches the rest only when needed.
- **Risk.** Medium. Cards change after they appear (name, avatar, summary), and the summary
  changes a card's height. Reserve no height, but fetch a little ahead so the change happens off
  screen.
- **Size.** M to L. **User-visible.** Yes.
- **Measure.** `feed.page.N` marks: time to the list state and time to the last visible detail;
  requests per page.

### D4. Cache starter and summary per topic

- **Evidence.** Nothing keeps a detail response. Re-opening a group, a pull-to-refresh, page 1
  after a restart and the group preview each fetch all details again. A group's page 1 changes
  slowly between visits.
- **Design.** A map from topic id to (starter name, avatar URL, summary, summary HTML). Fill it
  from every detail response. In memory first (a bounded map), then on disk per account. Use an
  entry at once; refresh it in the background when the topic is opened or when the entry is
  older than a set age (for example a day), because an author can edit a summary. The detail
  request is not made when a topic opens today (`TopicDetailViewModel` fetches only
  `topics/{id}/posts.json`), so the refresh on open is one new background request.
- **Expected gain.** A return to a group, a pull-to-refresh and (with the disk cache) a later
  cold start need about 0 to 5 details instead of 50. This is an estimate: it depends on how
  many topics on page 1 are new since the last visit (M8).
- **Risk.** Low to medium. A stale summary or a changed avatar shows until the refresh.
- **Size.** M (memory), M more for disk. **User-visible.** Hardly (cards appear complete).
- **Measure.** M8: hit rate of the cache on the second visit to a group in the perf log.

### D5. One failed detail request fails the whole page

- **Evidence.** `fetchTopicsPage` uses `async` and `awaitAll` with no per-topic isolation
  (`FeedRepository.kt:424-430`). `awaitAll` fails on the first failure and cancels the others.
  The caller then shows the old feed or the error state (`FeedViewModel.kt:922-936`,
  `1092-1094`). `getMyPostsPage` isolates each topic for this reason (`:384-403`); the group feed
  does not. The transport has no retry on `main` (`L/net/RavelryHttpClient.kt`). `feat/group-chat`
  adds one: its Android engine installs `HttpRequestRetry` (`maxRetries = 1`, GET `IOException`s that
  are not timeouts).
- **Expected gain.** Reliability, not speed. If one request in 200 fails on a weak mobile
  connection, a page of 51 requests fails about 23 % of the time (1 - 0.995^51, an example, not
  a measurement), and the user pays the whole 2 s again on retry. Once the epic with the retry
  merges, that rate changes, so M10 should run on the build that ships.
- **Fix.** D3 removes the problem (a card without details is still a card). Without D3, isolate
  each detail and keep the list entry's fields for a failed one.
- **Risk.** Low. **Size.** S. **User-visible.** Only as fewer failed loads.
- **Measure.** Count failed page loads against failed requests in the perf log on mobile data.

### D6. Group identity is resolved again and again

- **Evidence.** `getUserGroupsResult` scrapes the permalinks and runs one search per permalink,
  with no limit and no saved result (`GroupsApi.kt:44-63`). Callers: every cold start and
  pull-to-refresh (`FeedViewModel.kt:1047`), join and leave (`:344`, `:383`), every notification
  sync (`NotificationSyncRunner.kt:160-161`), and every profile open, for the other user's
  groups (`L/profile/UserProfileViewModel.kt:112`). A group's id and forum id never change; its
  name and badge change rarely.
- **Design.** Section 3.2 step 1. The saved map also serves the sync and the profile screen
  (the map is shared; only the list of a user's permalinks is per account). Cap the searches for
  new permalinks at 4 at a time. The map never prunes on an incomplete resolution: a group is
  removed from an account's list only when the memberships page no longer lists it (see D15
  for why a failed search looks like a missing group).
- **Difference from #786 proposal 2.** Proposal 2 shows a cached list and then refreshes it with
  the same 17 requests. This version also removes the 15 searches from the refresh itself, and
  from the sync and the profile.
- **Expected gain.** Later cold starts: the group stage (1.06 s, 15 requests) goes away, and
  with D16 the 1.06 s before it (`current_user` and memberships) leaves the critical path too. Each
  background sync: G fewer
  requests. At 100 groups: 100 to 400 fewer requests per start.
- **Risk.** Low to medium. A renamed group shows its old name until a refresh; refresh a map
  entry at a low rate (for example one group per start, oldest first). A group the user left
  shows until the memberships page is read (about 1 s after start).
- **Size.** M. **User-visible.** A stale drawer for about a second after a change made on the
  website.
- **Measure.** Requests and time before the topic list request on a second cold start.

### D7. Pull-to-refresh repeats the whole cold-start chain

- **Evidence.** `refresh()` calls `fetchFeed` (`FeedViewModel.kt:612-630`), which fetches the
  user, the memberships page, all group searches, the list and all details (`:1041-1076`). The
  drawer's pull-to-refresh adds the dots pass (`C/feed/routes/FeedHome.kt:200-204`). A reply
  written in a topic (`C/feed/TopicDetailRoute.kt:74-76`) and a join from group search
  (`C/app/FeedScreenModels.kt:83`) also call `refresh()`.
- **Expected gain.** A feed pull-to-refresh from 68 requests and about 4.6 s to 51 requests and
  about 2.5 s by fetching the topic page only; with D3 and D4, to 1 request and about 0.2 s.
  The estimate uses the #786 stage times.
- **Fix.** The feed's pull-to-refresh reloads the topic page of the current group. The group
  list refreshes on the drawer's pull-to-refresh, after a join or leave, and at start.
- **Risk.** Low. A group joined on the website appears on the next drawer refresh or start.
- **Size.** S. **User-visible.** A faster refresh.
- **Measure.** Requests and time between pull and new state.

### D8. `forums/sets.json` may list the user's forums in one request (probe first)

- **Evidence.** API doc line 7187: "Get forum sets for current user (or default set)". The
  result `ForumSet (list)` has `selected_forums` (line 45546), and a `Forum` has `id`, `name`
  and `permalink` (line 32174). The app does not call it. The doc does not say what
  `selected_forums` holds, whether it covers every group of the user, or whether a forum's
  permalink equals its group's permalink. Ravelry's main boards are probably in the set too
  (`FeedRepository.kt:356-359` describes the same set).
- **Expected gain, if the probe is positive.** Forum id and name for every group in one API
  request (about 0.2 s), in place of 1 scrape and G searches, even on a first start with an
  empty map. The group id and the badge are not in it; they can come from D6's map later.
- **Risk.** Unknown until the probe. **Size.** S for the probe, M to use it.
- **User-visible.** No.
- **Measure.** M4: one authenticated GET with the test account, from a debug build.

### D9. `extras=1` gives the unread counts on any call (probe first)

- **Evidence.** API doc line 57624: with `extras=1` on any API call, the response includes
  `extras: { unread_messages_count, unread_forum_replies }`. Today the Messages dot costs one
  request (`FeedRepository.kt:229-237`) and the Posts dot costs a 100-topic page that is decoded
  for a yes or no (`:208-214`, `UNREAD_SCAN_PAGE_SIZE = 100`).
- **Expected gain.** 2 fewer requests per dot refresh, and the largest JSON decode of the burst
  goes away. The Messages dot can then update with every request the app makes.
- **Risk.** `unread_forum_replies` may not mean "a topic I posted in has unread posts", and the
  injected-pin rule (issue #458) may not apply to it. Use it for Messages first.
- **Size.** S. **User-visible.** No.
- **Measure.** M4: read the object on one call and compare with the current dots.

### D10. ETags: Ravelry supports HTTP 304, the app never asks

- **Evidence.** API doc line 57597: every API call returns an `Etag`; `If-None-Match` gives a
  304 when nothing changed. The clients install no cache and send no validator
  (`L/net/RavelryHttpClient.kt:20-32`).
- **Expected gain.** Not fewer requests, but smaller and cheaper ones: no body to download or
  decode. Best fit: the per-group dot requests (most groups have no new activity between two
  checks) and the background sync. Whether a 304 is also faster on the server is not known.
- **Risk.** Low. It needs a small store of (URL, ETag, decoded result). **Size.** M.
- **User-visible.** No.
- **Measure.** M5: log the `Etag` header and send it back once; compare times and bytes.

### D11. Dots and feed details share one limiter, and the dot page size is ignored

- **Evidence.** One `Semaphore(4)` serves the feed details, My Posts details, the per-group dot
  requests and the pin checks (`FeedRepository.kt:123`, used at `:212`, `:292`, `:382`, `:425`).
  The dot pass queues G requests on it right after first content. A group switch in that window
  queues its details behind them. The dot request asks for `page_size=10`
  (`GROUP_ACTIVITY_PAGE_SIZE`, `:92`), but the endpoint documents only `page` (API doc line
  7239), and #786 saw 50 topics come back for `page_size=25`. So each dot request probably
  downloads and decodes 50 topics to read one timestamp. The same holds for the sync's
  `GROUP_POSTS_TOPIC_PAGE_SIZE = 10` and for `DEFAULT_FEED_PAGE_SIZE = 25`
  (`L/feed/RavelryApiClient.kt:62`): the real page is 50.
- **Expected gain.** A group switch right after start no longer waits behind the dots: up to
  about 0.7 s at 15 groups and about 4.8 s at 100 groups (estimate: G / 4 x 0.19 s).
- **Fix.** A second, low-priority limiter for background passes (2 wide), or pause the dot pass
  while a user-started load runs. Correct the constants and comments to the real page size.
- **Risk.** Low. **Size.** S. **User-visible.** No.
- **Measure.** M6: log the topic count of a dot response. Time a group switch made 0.5 s after
  first content against one made 10 s after it.

### D12. The dot refresh runs on every foreground activation, with no minimum interval

- **Evidence.** `LaunchedEffect(foregroundTick, ...)` calls `refreshDrawerUnread()`
  (`FeedScreen.kt:148-153`). The tick comes from `MainActivity.onResume` (`A/MainActivity.kt:68`)
  and from `UIApplicationDidBecomeActive` (`I/app/AppSetup.kt:57`). Both also fire after a
  permission dialog, the photo picker or a look at the notification shade. Each pass is `2 + G`
  requests. The iOS sync next to it has a 15-minute throttle; the dots have none.
- **Expected gain.** Fewer requests per day and per user, in proportion to G. No change to start
  time.
- **Fix.** Section 3.2 step 4: per-group age limit and a cap per activation.
- **Risk.** Low. A dot can be up to the age limit late. **Size.** S.
- **User-visible.** Slightly later dots. Owner decision, as #786 proposal 5.
- **Measure.** Requests per foreground activation.

### D13. Group pages: fetched for every group at first content, parsed twice

- **Evidence.** As soon as the groups are known, the events view model loads every group's page
  to fill the drawer's calendar badges (`FeedScreen.kt:592-595`), with no limit
  (`EventsViewModel.kt:113-127`). `getGroupPage` calls `GroupEventsParser.parse(html)` and
  `GroupEventsParser.parseIsModerator(html)` (`L/events/EventsApi.kt:51-56`), and each of them
  runs `Ksoup.parse` on the full page (`L/events/GroupEventsParser.kt:26`, `:43`). That is two
  full HTML parses per group, on the main thread. This lines up with the second frame stall
  #786 saw (45 to 53 frames at 4.7 to 5.4 s, right after first content).
- **Expected gain.** Parse once: half of that parse time, with no behaviour change. Off the main
  thread: the stall goes. A limit of 4: no burst of G page loads. Loading on demand: G requests
  leave the start.
- **Risk.** Low for parse-once, off-main and the limit. Loading on demand changes when the
  calendar badges appear (owner decision, part of #786 proposal 5).
- **Size.** S (parse once, limit), S to M (on demand). **User-visible.** Only the on-demand part.
- **Measure.** Main-thread time in `getGroupPage` per group; the stall at first content.

### D14. Background sync: repeats the foreground work, and on iOS runs during a cold start

- **Evidence.** One sync run costs about `5 + 2G + E` requests: `current_user`, the memberships
  page and G searches, G group pages, saved events and one page per saved event, the posted-in
  topics and the inbox (`NotificationSyncRunner.kt:80-244`, `608-626`). It builds its own HTTP
  client and closes it at the end (`L/notifications/NotificationSyncExecution.kt:71`, `:109`),
  so it shares no connection with the app. Its limiter is its own, so with the feed's limiter up
  to 8 requests run at once, plus the unlimited searches. On iOS the sync starts on every
  activation when 15 minutes have passed (`I/app/AppSetup.kt:54`), which includes a cold start,
  and it runs in `MainScope()` (`I/notifications/NotificationSync.kt:50`): its Keychain reads,
  JSON decoding and HTML parsing are on the main thread. The throttle is written only after a
  sync with no failed leg (`L/notifications/ForegroundSyncThrottle.kt:50-52`), so a sync with one
  failing group runs on every activation. An RSVP change starts a full sync with no throttle
  (`A/feed/FeedAndroidViewModel.kt:55`, `I/app/IosModels.kt:97`).
- **Expected gain.** iOS cold start: about `5 + 2G` fewer requests competing with the feed load
  (35 at 15 groups), and less main-thread work. This may be part of why the one iOS figure in
  #786 (6.0 s) is higher than Android's, but the accounts and the method differ, so that is not
  shown. Background: G fewer requests per run with D6's map.
- **Fix.** Use D6's map in the sync. On iOS, start the foreground sync after the feed's first
  content, and run it off the main thread. Let the events screen read what the sync stored
  instead of scraping again. After an RSVP, sync the saved-events leg only.
- **Risk.** Low to medium (notification timing must not regress). **Size.** M.
- **User-visible.** No.
- **Measure.** Requests in the first 10 s of an iOS cold start with a sync due and not due.

### D15. Rate-limit risk and missing back-off

- **Evidence.** The API doc gives no general limit: status 429 says "refer to the documentation
  for per-method limits" (line 1276), and the only limits named are for votes and PDF downloads.
  `forum_posts/unread` carries the note "this is being called too much" (line 6787), so Ravelry
  watches call volume. The app has no handling of 429 and reads no `Retry-After`; any status
  that is not a success is a generic `HttpException` (`RavelryJsonTransport.kt:151-158`). The
  unlimited fan-outs are the group searches (`GroupsApi.kt:59-61`), the group pages
  (`EventsViewModel.kt:113-127`), the message body backfill
  (`L/messages/MessagesViewModel.kt:1311`) and the per-message actions (`:1153-1175`).
- **A failed search costs more and looks like a missing group.** `searchGroupByQuery` turns any
  non-session exception into `null` (`GroupsApi.kt:128-135`), and `getGroup` then tries the next
  query (`:100-106`), so under a 429 each failing group sends up to 4 requests, not 1. In the
  foreground, `getUserGroups` drops the `complete` flag of `getUserGroupsResult`
  (`L/feed/RavelryApiClient.kt:173-174`), so `fetchFeed` reconciles and saves the group order
  without the missing group (`FeedViewModel.kt:1049-1054`, `L/feed/GroupOrder.kt:38`). When the
  group comes back it is appended at the end and the user's drag order for it is lost. The KDoc
  of `getUserGroupsResult` (`:176-182`) says callers that act on a group's absence must check
  `complete`; this caller does not. The failure is worse than "the group drops out of the
  drawer".
- **Daily volume (estimate).** A user with 100 groups and the hourly sync setting sends about
  4,900 background requests a day (24 x 205), before any foreground use. With the default
  setting (4 runs a day) it is about 820.
- **Fix.** Limit every fan-out (4). On 429, stop the pass, wait for `Retry-After` or a growing
  delay, and do not treat the failure as "not found". Cut the volume with D6, D12 and D14.
- **Risk.** Low. **Size.** S to M. **User-visible.** No.
- **Measure.** Count non-200 statuses by endpoint in the perf log during a 100-request burst.

### D16. The start is a strict chain; the topic list could start at once

- **Evidence.** `load()` fetches the user, then the groups, then the list
  (`FeedViewModel.kt:489-543`, `1041-1076`). The saved last destination holds only a group id
  (`LastDestination.Group(id)`), so the forum id is unknown until the groups are resolved. The
  account must be known before the account's stores are read (`:499-502`).
- **Design.** Save the forum id and name with the last destination, and the account key of the
  signed-in user next to the token. Start the topic list request at once. Check the account
  when `current_user` returns; if it differs, drop the result. Two ordering rules of `load()`
  stay: the blocked-users list of this account must be in memory when the feed first renders, or
  the feed shows once unfiltered (`FeedViewModel.kt:1043-1046`), and `load()` restores the
  destination before the deep-link effect runs (issue #381, `:496-498`). Publishing the list
  before `current_user` returns breaks the first rule unless the saved account key also selects
  the blocked-users list and the other account stores before the list is published.
- **Expected gain.** With D6: the topic list returns at about 0.2 s (start) + 0.19 s (request)
  + connection setup. The first request to a host is slower than later ones (`current_user`
  takes 0.52 s, a detail 0.12 to 0.14 s), so allow about 0.3 s: first content at about 0.7 s
  with D3, against 4.8 s. Estimate.
- **Risk.** Medium: the account check must be right, or one account's group could show under
  another; the blocked-users and #381 ordering above must hold. **Size.** S to M, after D6.
  **User-visible.** A faster start.
- **Measure.** `feed.load` start to the list state on a second cold start.

### D17. HTTP engines, connections and HTTP/2

- **Evidence.** Android on `main` uses Ktor's `Android` engine
  (`src/platform/android/common/androidMain/.../net/RavelryHttpClient.android.kt:6`), which sits
  on `HttpURLConnection`. `feat/group-chat` uses the `OkHttp` engine. iOS uses `Darwin`. The app
  builds several clients: feed, auth and one per sync run, plus the image loader's own client
  (`A/feed/FeedAndroidViewModel.kt:36`, `A/login/AuthAndroidViewModel.kt:18`,
  `A/FiberSocialApplication.kt:61`; `I/app/IosModels.kt:28`, `:80`,
  `I/app/MainViewController.kt:72`).
- **What follows (from general knowledge of the engines, to confirm).** `HttpURLConnection`
  speaks HTTP/1.1 only, so every parallel request needs its own connection. OkHttp and
  `NSURLSession` can use HTTP/2 and send all requests over one connection, if Ravelry's servers
  offer it; that is not known. With OkHttp and Darwin each client object has its own connection
  pool, so the per-run sync client and the second iOS client start with new connections each
  time. OkHttp's own default allows 5 running requests per host (general knowledge, to be
  confirmed by M5); if Ktor's engine keeps that default, raising `FAN_OUT_CONCURRENCY` to 8 (#786
  proposal 4) has no effect above 5 on
  `feat/group-chat`.
- **Expected gain.** Not known before M5. If HTTP/2 is offered, the OkHttp engine removes the
  connection setup of parallel requests.
- **Fix candidates.** One shared engine per process on each platform (API, sync and, on iOS,
  images). Open the connection to `www.ravelry.com` while `current_user` is in flight.
- **Risk.** Low. **Size.** S to M. **User-visible.** No.
- **Measure.** M5: log the protocol of each response and whether its connection was reused.

### D18. Post, summary and message bodies are parsed during composition

- **Evidence.** No model holds a parsed document. Each body is parsed inside the frame that
  first shows it, on the main thread: the card summary (`C/feed/TopicCard.kt:105`,
  `remember(item) { item.parseSummaryDocument() }`), each post
  (`C/feed/TopicDetailScreen.kt:640`, `remember(post) { post.parseBodyDocument() }`), each
  message (`C/messages/MessageThreadScreen.kt:506`) and each message row's preview
  (`C/messages/MessagesScreen.kt:240-242`). A post parse builds a Markdown tree, renders it to
  HTML and parses that HTML again (`L/feed/html/MarkdownPostParser.kt:38-44`); a body with emoji
  gets one more HTML parse (`:54-57`). `remember` keeps the result only while the row is
  composed. A row that scrolls out and back is parsed again. The feed leaves composition while a
  topic is open (only the top screen is composed, `C/feed/FeedScreen.kt:641-881`), so Back
  parses every visible card again. A card is also parsed again when any field of its item
  changes (for example the unread count after reading).
- **Expected gain.** Fewer slow frames while scrolling a feed or a long topic (#786: 1.5 to 2.4 %
  janky frames while scrolling page 1 in the minified build, 9 % in its first, unminified run with
  another script), and a smoother Back. The size is not known.
- **Fix.** Parse where the item is built, off the main thread, and keep the parsed document with
  the item (for the summary, in D4's cache).
- **Risk.** Low. **Size.** S to M. **User-visible.** No.
- **Measure.** Frame times while scrolling page 1 and a 25-post topic, minified build.

### D19. Android: an activity restart reloads everything

- **Evidence.** `App` calls `models.load()` in a `LaunchedEffect(Unit)` of the signed-in branch
  (`C/app/App.kt:176-179`). `FeedViewModel.load()` sets the state to `Loading` and runs the
  whole chain, with no check for a feed that is already loaded (`L/feed/FeedViewModel.kt:489-495`).
  The view models survive an activity restart, but the composition does not, so the effect runs
  again. `MainActivity` declares no `configChanges`
  (`src/platform/android/app/src/main/AndroidManifest.xml:21-24`), so a rotation, a dark-mode
  switch or a font-size change restarts the activity. The dots pass and the events scrape then
  run again too (`feedEverLoaded` is a plain `remember`, `C/feed/FeedScreen.kt:149`; the events
  key goes from empty to the full set, `:592-595`). A comment already names the effect
  ("the feed reloads after a rotation (issue #406)", `FeedScreen.kt:313`). iOS has no activity
  restart, so it is not affected.
- **Expected gain.** A rotation costs about 100 requests and a 4.6 s full-page spinner today
  (the cold-start figure of #786, 4.82 s, minus the 0.22 s first frame). It should cost 0 requests.
- **Fix.** `load()` returns at once when the feed is loaded for the current session; the first
  dots pass and the events load are remembered in the view model, not in the composition.
- **Risk.** Low. "`load()` returns at once when loaded" must keep three things working, and
  the test must cover them: the session-generation reset (a new session loads again), the
  account switch (another account loads again), and the issue #381 deep-link ordering
  (the destination is restored before the deep-link effect runs).
  **Size.** S. **User-visible.** Yes, as an improvement (no spinner on rotation).
- **Measure.** Requests after a rotation.

### D20. Compose: models count as unstable, and lists are rebuilt in composition

- **Evidence.** The model classes (`FeedItem`, `Post`, `Group`, `MessageThread`, `PostDocument`)
  are in the logic module, which does not apply the Compose compiler
  (`src/common/logic/build.gradle.kts`), and no stability configuration file exists. Compose
  then treats them as unstable and compares them by instance. That is fine while instances are
  kept, but three places build a new object on every recomposition of the feed screen:
  `filterBlocked(filterUnread(...))` (`C/feed/routes/FeedHome.kt:364`), `items.partition`
  (`C/feed/FeedList.kt:98-102`) and the drawer's `eventCounts` map (`FeedHome.kt:116-119`). The
  feed state is one object (`FeedState.Loaded`), so any change of it (for example `loadingMore`
  on and off for each page) recomposes `FeedList` and the drawer with all its visible rows. The
  drawer content is composed while the drawer is closed. Lazy lists set no `contentType`. Post
  photos reserve no height (`C/feed/PostBody.kt:148-164`), although the parsed image carries
  `width` and `height` (`L/feed/html/PostDocument.kt:99-104`), so a list jumps when a photo
  arrives.
- **Expected gain.** Less work per state change and fewer layout jumps. The cards themselves
  already skip (same instances, stable keys), so the gain is probably small next to D18. Not
  known without a trace.
- **Fix.** `remember` the three derived values; add a stability configuration file that lists
  the model package; set `contentType`; reserve the photo's aspect ratio when the HTML gives it.
- **Risk.** Low. **Size.** S. **User-visible.** No (photos: less jumping).
- **Measure.** Recomposition counts of `FeedList` and `GroupDrawer` during a load-more, and the
  frame times of M2.

### D21. Smaller points

| Point | Evidence | Note |
|---|---|---|
| Debug log strings are built in release builds | `AppLog.d(message: String)` (`L/debug/AppLog.kt:26`); for example `fetched.map { it.name }` at `FeedViewModel.kt:1048` | The string is built, then dropped. Take a lambda. Tiny gain, S. |
| Topic mark-read posts on every Back | `TopicDetailViewModel.kt:440-444`; the only guard is `lastRead <= 0` | Skip the POST when the marker would not move. 1 request per topic visit. S. |
| Messages reloads on every entry | `FeedScreen.kt:392-395`; 2 requests (inbox and sent), no reuse | Show the kept list, refresh behind it. 0.2* s today, so low value. |
| Message body backfill and per-message actions have no limit | `MessagesViewModel.kt:1311`, `:1153-1175` | #786 proposal 7 covers the first; add the second. S. |
| Profile open resolves the other user's groups | `UserProfileViewModel.kt:112` | 1 + G' requests per profile open; D6's map removes most. |
| The feed load starts after the first composition | `C/app/App.kt:176-179` (`LaunchedEffect`) | About 0.2 s (#786: `feed.load` starts at 0.20 s). Start it from the model once D16 exists. |
| No baseline profile | no profile module or dependency in `src/platform/android` | As #786 proposal 8. |

## 5. Checked, no finding

- **Response compression.** The three engines ask for and unpack gzip by default (general
  knowledge of the engines; M5 logs `Content-Encoding` to confirm).
- **Token refresh.** One process-wide lock; parallel 401 answers cause one refresh
  (`RavelryJsonTransport.kt:202-235`).
- **Regular expressions.** All hot-path patterns are compiled once. Two are compiled per call in
  `redactedPath`, which runs on error paths only (`L/net/RedactedPath.kt:8-9`).
- **Lists.** Every data list has stable keys (feed: `C/feed/FeedList.kt:121`, `150`); the
  load-more trigger uses `derivedStateOf` (`C/ui/LoadMoreEffect.kt:28-38`); the avatar loads the
  small photo at a fixed 40 dp size (`C/ui/Avatar.kt`).
- **Opening a topic.** One request, no detail request, no refetch of the feed on return unless
  the user replied.
- **Polling.** No polling loop exists. `forum_posts/unread` (which Ravelry flags) is not called.
- **Search fields.** Group search and recipient search are debounced (350 ms and 300 ms).
- **Hot start.** No reload (#786: 68 ms*).

## 6. Ranked plan (this note merged with #786)

P1 to P9 are the proposals of #786. D1 to D21 are the findings above. "Stance" compares with
#786. Gains are estimates for a cold start with 15 groups unless stated.

| Rank | Item | Gain (estimate) | Risk | Size | Needs owner | Stance on #786 |
|---|---|---|---|---|---|---|
| 1 | D1: token in memory | 0.3 to 1.4 s of main-thread time; part of it on the critical path | Low to medium | S | No | New |
| 2 | P3 + D13 (parse once, limit 4) + D18: decoding and parsing off the main thread | Both frame stalls; about 1.0 to 1.4 s of first content if D2 holds | Low to medium | S to M | No | Agree, and rank it higher: it also cuts load time |
| 3 | D6 (with P2): saved group map, search only new groups | Group stage 1.06 s and 15 requests to 0; G fewer requests per sync | Low to medium | M | Yes (stale drawer for about 1 s) | Agree with P2 and extend it: the refresh itself must not search |
| 4 | D3 (replaces P1) + D5: list first, details for visible cards | First content 2.31 s earlier; page 2 and group switch 2.3* to 2.7 s to about 0.2 s; 51 to about 9 requests per page | Medium | M to L | Yes (cards fill in; blocked-starter rule) | Change P1: wait for no detail, fetch the rest on scroll only |
| 5 | D7: pull-to-refresh reloads the topic page only | 68 to 51 requests now; to 1 with rank 4 | Low | S | No | New |
| 6 | D4: starter and summary cache (memory, then disk) | Return visits and later starts: about 0 to 5 details instead of 50 | Low to medium | M | No | New. Makes P6 mostly unnecessary |
| 7 | D11 + D12 + P5: background limiter, dot budget, events on demand | 32 requests leave the first 3 s; no switch delay; requests per day fall with G | Low | S to M | Yes (dots and badges later) | Agree with P5; add the shared limiter and the missing interval |
| 8 | D16: start the topic list at once (needs rank 3) | First content at about 0.7 s with ranks 3 and 4 | Medium | S to M | No | New |
| 9 | D14: sync uses the map, runs after first content on iOS, off the main thread | iOS cold start: about 35 fewer competing requests | Low to medium | M | No | New |
| 10 | D19: no reload on an Android activity restart | A rotation: about 100 requests and 4.6 s to 0 | Low | S | No | New |
| 11 | D20: `remember` derived lists, stability file, photo height | Less work per state change; size unknown | Low | S | No | New |
| 12 | D15 + P7: limit every fan-out, handle 429 | Protection, no speed gain | Low | S to M | No | Agree with P7; widen it |
| 13 | D9, then D8: `extras=1`, `forums/sets.json` (after the probes) | 2 fewer requests per dot pass; first-ever start without G searches | Unknown | S, M | No | New |
| 14 | P6: last page per group in memory | Switch back: instant | Medium | M | Yes (stale first) | Lower: after ranks 4 and 6 a switch costs 1 request |
| 15 | D10: ETags for dots and sync | Smaller responses; time gain unknown | Low | M | No | New |
| 16 | D17: one shared engine per process; preconnect | Unknown before M5 | Low | S to M | No | New |
| 17 | P8: baseline profile | First frame 0.22 s to about 0.18 s | Low | M | No | Agree, last |
| - | P4: raise detail concurrency from 4 to 8 | About 1.1 s of the detail stage today (2.31 s to about 1.2 s); about 0 after rank 4 | Medium | S | Yes | Disagree: see section 7 |
| - | P9: summary and starter from the list request | n/a | n/a | n/a | n/a | Answered: no Ravelry list has the summary (section 3.1) |

**Rank 3 (D6, with P2): done.** The saved group map and the account's saved group list are in
(`groups/SavedGroups.kt`, `GroupsApi`). Measured on the test phone with a debug build, 15
groups, before (`main`) and after, from the perf lines of logcat (one run each, so the numbers
carry the usual spread of a single network run):

| Start | Requests before the topic list request | Topic list request begins | `feed.load` |
|---|---|---|---|
| Before, first | 17 (`current_user`, memberships page, 15 searches) | 1.93 s | 2.86 s |
| Before, second | 17 (the same) | 1.68 s | 2.57 s |
| After, first (empty map) | 17 (the same; the map is filled) | 2.11 s | 3.44 s |
| After, second | 2 (`current_user`, memberships page; 0 searches) | 0.56 s | 1.75 s |

On the second start the memberships page still starts before the topic list request, but it runs
beside it in the background and no longer blocks it. `current_user` is the only request the topic
list waits for (D16 removes that one).

**Rank 5 (D7): done.** The feed's pull-to-refresh reloads page 1 of the current group and its
details only (`FeedViewModel.refresh()`); the drawer's pull-to-refresh and a join from group
search call `refreshGroups()`, the old full chain. Measured on the test phone with a debug build
in the test group (20 topics on page 1), three pulls each, from the `FeedViewModel.refresh()`
log line to its `-> Loaded` line; requests are the `perf http` lines between them (the
memberships page and the group search of the old path run in the background and can end after
`Loaded`, but they start inside the window):

| Build | Requests per pull | Time per pull |
|---|---|---|
| Before (`main`) | 23, 24, 24 (`current_user`, memberships page, 0 or 1 search, topic list, 20 details) | 1.08 s, 1.08 s, 1.47 s |
| After | 21, 21, 21 (topic list, 20 details) | 0.89 s, 1.10 s, 0.93 s |

The request count falls by 2 to 3 and the median time from 1.08 s to 0.93 s. The topic list and its 20
details are most of what is left; D3 and D4 remove those.

Combined estimate for a later cold start (ranks 1 to 8), against 4.82 s to first content today
(minified build, median of 7): first frame 0.22 s, topic list state at
about 0.7 s (1 request), visible cards complete at about 1.0 s (about 8 details, 0 from a warm
cache), group list checked at about 1.1 s in the background (2 requests). A first-ever start
still pays the group resolution once.

## 7. Where this note differs from #786

- **P1 (first 8 to 10 details, then the rest).** Keep the goal, change the design (D3). The list
  response is enough to draw every card, so nothing needs to wait. Fetching "the rest" for cards
  nobody scrolls to keeps 40 requests per page that buy nothing.
- **P2 (cache the group list).** Agree, and go further (D6): with a saved map the refresh needs
  one request, not 17. The same map serves the sync and the profile screen.
- **P3 (off the main thread).** Agree, and move it up. #786 treats it as a jank fix. The stage
  arithmetic (D2) suggests it is also on the path to first content. Do D1 with it, because the
  token decrypts are probably a large part of that main-thread time and moving decoding alone
  would leave them.
- **P4 (concurrency 4 to 8).** Do not do it now. After D3 a page needs about 8 details in two
  rounds, so the gain is about 0.14 s. It doubles the burst that the limit exists to prevent
  (D15), the dots share the limiter (D11), and on the OkHttp engine it may be capped at 5 (D17).
  If more speed is wanted later, raise it for user-started loads only.
- **P5 (delay the burst).** Agree. Add the two causes #786 did not name: the shared limiter
  (D11) and the refresh on every activation (D12). The cheapest part (parse the group page
  once, D13) needs no owner decision and belongs with rank 2.
- **P6 (keep the last page per group).** Lower. With D3 and D4 a switch back costs one request
  and about 0.2 s, and shows fresh data. Keep P6 only if that is still too slow.
- **P7.** Agree. The per-message actions have the same shape and need the same limit.
- **P8.** Agree, last.
- **P9.** Closed by `filters-and-sorting.md` section 6 and section 3.1 here.
- **#786's suggested order** was 3, then 1 and 2, then 4 and 5. This note's order is: D1 and P3
  (no behaviour change), D6 and D3, D7, D4, then the background budget.

## 8. Measure first

Each item is small and uses the #786 tools (`PerfLog`, the request log, the minified `perf`
build). M1 to M3 need no change to what the app requests.

| Id | Measurement | Confirms |
|---|---|---|
| M1 | Time and count `tokenStorage.load()` per cold start, Android and iOS | D1 |
| M2 | Per response: time from headers to decoded object, and wait for the main thread. A Perfetto trace of the minified build at the two stalls | D2, P3, D13 |
| M3 | Of the 50 details of a page, how many have a summary; bytes per list and per detail response | Section 3.1, D3, D4 |
| M4 | Probes with the test account, GET only: `forums/sets.json`; one call with `extras=1` | D8, D9 |
| M5 | Per response: protocol (HTTP/1.1 or HTTP/2), connection reused or new, `Etag`, `Content-Encoding`; one repeat with `If-None-Match` | D10, D17 |
| M6 | Topic count returned for `page_size=10` and `page_size=25` on `forums/{id}/topics.json` | D11 |
| M7 | Group switch 0.5 s after first content against 10 s after it | D11 |
| M8 | Share of page-1 topics already seen on a second visit to a group, and on the next day | D4 |
| M9 | iOS: requests in the first 10 s of a cold start, with a sync due and not due | D14 |
| M10 | Non-200 statuses by endpoint during the start burst; a run on mobile data | D5, D15 |

Do M1, M2 and M3 first. M1 and M2 decide how much of the load time is main-thread work, which
sets the order of ranks 1 and 2. M3 decides how much D3 changes what the user sees. M4 is one
short session and decides whether D8 and D9 exist at all.

The scaling estimates of section 3.2 cannot be measured with the test account (15 groups). An
account with more groups, or a debug switch that repeats the group list, would confirm them.
