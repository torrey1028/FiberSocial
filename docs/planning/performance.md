# Performance investigation: measurements and bottlenecks

Step 1 of the performance investigation (issue #781): measure real load times, find the
bottlenecks, rank the improvements. This note changes no behaviour. The fixes come as separate
PRs, each with its own before and after numbers.

Related: PR #780 (filters and sorting design) is looking at whether Ravelry's API or website can
return topic summaries and starters in the list request. That would remove the largest cost found
here (the per-topic detail requests) and is not repeated here.

## Summary

- **Time to first feed content after a cold start is about 4.8 s on the OnePlus 9 Pro** (median of
  7 runs, 4.3 to 5.0 s, minified `perf` build). The first frame is much earlier (about 0.22 s), so
  the user sees the loading state for about 4.5 s.
- **68 requests run before the first content**, one after another in five stages:
  `current_user` (0.5 s), the group memberships page (0.5 s), 15 `groups/search.json` requests to
  turn each membership into a group id and forum id (1.1 s), the topic list (0.2 s), then 50
  `topics/{id}.json` detail requests at 4 in parallel (2.3 s).
- **The detail requests are about half of the wait.** Opening a group, scrolling to page 2 and
  switching group all pay the same 51 requests and 2.2 to 2.8 s.
- **About 32 more requests start right after the first content** (drawer dots, the Messages dot,
  and one page scrape per group for events). They run while the user starts to interact.
- **The main thread stalls twice per start-up**, about 32 frames at 1.5 to 1.8 s and about 50
  frames at 4.7 to 5.4 s (the same two points with the minified build as with the first, unminified
  one: see "Round 1 re-measurement"). No code in `:common` moves decoding or parsing off the main thread.
- iOS: one wall-clock figure only, about 6 s cold start to the Messages list (see the iOS section).
- Opening a topic (0.3 to 0.8 s, 1 request), opening Messages (0.2 s, 2 requests) and a hot start
  (about 70 ms, no reload) are fast.

## Round 1 re-measurement (minified build)

The first measurement ran on a `perf` build that was **not minified**: `initWith(release)` ran
before the `release { }` block, so it copied AGP defaults (`isMinifyEnabled = false`). The `perf`
build type now sits below `release { }` and sets both R8 properties itself; `:app:assemblePerf`
runs `minifyPerfWithR8` and writes `app/build/outputs/mapping/perf/mapping.txt`. The cold start,
the jank and the stalls were measured again on that build (same phone, account and group, the
same day's network). What changed:

| Number | Unminified build (first run) | Minified build (this run) |
|---|---|---|
| First frame (`Displayed`), median of 7 | 226 ms (207 to 238) | 217 ms (205 to 227) |
| Process start to first feed content, median of 7 | 4.23 s (4.03 to 4.57) | 4.82 s (4.29 to 4.98) |
| Page 2 (`feed.page.2`), 3 runs | 2.5 s (2.2 to 3.1, 7 runs) | 2.7 s (2.2 to 2.8) |
| Janky frames in the first 12 to 15 s | 42 to 51 of 182 to 235 | 47 to 52 of 223 to 279 |
| Janky frames while scrolling page 1 | 45 to 59 of 616 to 628 | 11 to 18 of 713 to 752 (method differs, see below) |
| Stall 1 / stall 2 (frames skipped) | 32 to 35 / 57 to 63 | 31 to 33 (5 of 7 runs) / 45 to 53 |

- **The network-bound numbers did not improve; they are worse by 0.6 s.** Minifying cannot shorten
  a request. The requests in this run were slower (stage table below: every stage ends 0.1 to 0.4 s
  later, and the `groups/search.json` requests took up to 0.6 s instead of 0.42 s), so this is most
  likely the day's network and Ravelry response time, not the build. One run on one day cannot
  separate the two. Compare the two columns for the shape, not for the last 0.5 s.
- **The first frame is 9 ms faster** (inside the run-to-run spread), and 12 ms above the v1.0.2
  release app (205 ms, 5 runs, not repeated).
- **The two stalls remain** with the same timing and nearly the same size. The main-thread finding
  (bottleneck 4, proposal 3) therefore does not depend on the build being unminified.
- **Scroll jank is much lower in this run**, 2 % of frames instead of 9 %. The earlier scroll script
  was not kept, so this run used a new one (16 swipes of 1400 px at 200 ms, 13 s after the launch,
  frame counts taken from `dumpsys gfxinfo` before and after) and the two are not strictly
  comparable. The frame counts are of the same size, so the drop is probably real and probably
  the minified code (Compose is slow unminified), but it is not proven.
- Not measured again: hot start, open a topic, open Messages, switch group, memory. Those rows below
  still come from the unminified build.

## How it was measured

### Code added by this PR

All of it logs through `AppLog.perf`, so a release build prints nothing, and no line carries a
user name, group name, event name, topic title or query string. `AppLog.perf` prints in a debug
build and in a build that called `DebugFlags.initPerfLogging(true)`, which only the `perf` build
type does. It is a switch of its own: `AppLog.d` and the other log lines stay debug-only.

- `PerfLog` (`debug/PerfLog.kt`): `perf start/end/event <scenario>` lines with a duration.
  Marks: `feed.load`, `feed.page.N`, `feed.page.N.list`, `topic.load.*`, `messages.load.*`,
  `messages.openThread.*`. A `start` mark with no `end` mark means the scenario returned early or
  failed, not that it hung.
- `RequestTimingPlugin` (`net/RequestTimingPlugin.kt`), installed in `installRavelryDefaults`:
  one `perf http METHOD host/path status ms` line per request. `redactedPath` replaces the user
  name (`/people/<user>`), the group permalink (`/groups/<group>`, also after
  `/groups/browse/activity/`) and the event permalink (`/events/<event>`); `groups/search.json`,
  `events/saved` and `events/new` stay readable, and the query is not logged. The time is from
  sending the request to receiving its headers. A request that fails with no response is not
  counted. Counting the `http` lines between two marks gives the request count of a scenario. In
  release the plugin does no work.
- A `perf` build type in `app/build.gradle.kts`: minified and resource-shrunk like release, not
  debuggable, `profileable` (`src/perf/AndroidManifest.xml`), signed with the debug key, installed
  as `com.myhobbyislearning.fibersocial.debug`. **Apart from the `perf ...` log lines it behaves
  like release.** It turns on exactly one thing: `BuildConfig.PERF_BUILD = true`, which calls
  `DebugFlags.initPerfLogging(true)`. `DebugFlags.debugToolsAvailable` stays false, so the feature
  flags, the login-screen debug export, `describeUrlForLog` and `AppLog.error` act as in release.
  The `perf` type must stay below `release { }` in the file (`initWith` copies what the release
  type has at that point). No workflow builds it. Build: `./gradlew :app:assemblePerf`; check that
  the log shows `:app:minifyPerfWithR8`.
  A perf install over a debug install (same `.debug` id, same signer) keeps its login and data.
- `scripts/perf_logcat_summary.py LOGCAT_FILE`: prints one cold start's marks and requests from a
  saved `adb logcat -d`.

### Android

- Device: OnePlus 9 Pro (LE2125), Android 14 (ColorOS 14), on the lab Wi-Fi.
- Build: the `perf` build above. The first run used commit `c5e540b8` (not minified, see the round 1
  re-measurement); the round 1 numbers come from the head of this PR after the fixes. Baseline:
  the published v1.0.2 release app.
- Account: FiberSocialTester. 15 groups. The feed measured is "Sock Knitters Anonymous": 8 pinned
  topics, 50 topics on page 1.
- Each scenario ran 7 times, in a scripted sequence (stop the app, launch, wait for the feed, open
  the first topic, back, scroll to the end of page 1, open Messages, open a conversation, switch
  to two other groups). Every run started with a process stop, so each start was a cold start.
  The first runs are from 21:25 to 21:45 PST on 2026-12-26, the minified re-measurement from 00:18 to
  00:28 (device clock) on 2026-12-27.
- Start times come from the system's `Displayed` line and the app's marks in logcat. Jank comes
  from `dumpsys gfxinfo`, read before and after the scroll. Marks end when the data is ready, not
  when the frame is drawn, so every "load" time here is a lower bound of what the user waits.
- Scenario times start at the `start` mark, which is logged a few milliseconds after the tap.
- Not measured: image loading (no image traffic goes through the logging plugin), and warm start
  with a live process and no activity (the phone tester cannot produce it). Back from the feed
  moves the task to the background, so the "warm" runs below are hot starts.

### iOS

The only iOS numbers are wall-clock times on the iPhone 15 with the published v1.0.2 app, which is
signed in as the owner's own account (read-only, with the owner's approval; no content, names or
screenshots were kept). The release app prints no marks, so the time is measured from the
tester's "Launched" line to its `wait-for` step finding the "Inbox" chip of the Messages screen
(the app reopens where it was left). The clock is on the Linux host, so the figure includes the
tester's own polling and ssh delay, probably one to two seconds. Treat it as an upper bound.

| Scenario | Median | Range | Runs |
|---|---|---|---|
| Cold start (terminate, launch) to the Messages list shown | 6.0 s | 5.9 to 7.6 s | 5 |

What was not possible:

- A device build cannot be installed from the Linux host (no signing identity), so the
  instrumented build does not run on the phone, and no other scenario has timings (the account
  differs from FiberSocialTester, so scenario content would also differ from Android).
- The Mac simulator built and installed the instrumented app (about 6 min), but sign-in failed in
  four runs: the tester's `type` and `type-secret` steps reached no field of the Ravelry login
  page (a web view the element list does not show). The simulator also has no `--console` step.
- Follow-up options: a TestFlight build of the perf marks, or a tester step that can fill a web
  view field.

The iOS code paths are the same shared `:common` code (same requests, same fan-out), so the
request counts and the stage order above apply. The per-stage times on iOS are not known.

## Results: Android (OnePlus 9 Pro, perf build, Wi-Fi, 7 runs each)

Rows marked * come from the first, unminified build and were not measured again.

| Scenario | Median | Range | Requests |
|---|---|---|---|
| Cold start: first frame (`Displayed`) | 217 ms | 205 to 227 ms | n/a |
| Cold start: first frame, v1.0.2 release app (5 runs) | 205 ms | 191 to 208 ms | n/a |
| Cold start: process start to first feed content | 4.82 s | 4.29 to 4.98 s | 68 |
| Hot start* (app in background, activity alive; 14 starts) | 68 ms | 64 to 78 ms | 0 (no reload) |
| Open a topic* (tap to posts ready) | 0.56 s | 0.28 to 0.77 s | 1 |
| Scroll to page 2 (load more, 50 topics), 3 runs | 2.7 s | 2.2 to 2.8 s | 51 |
| Open Messages* | 0.20 s | 0.19 to 0.23 s | 2 |
| Open a conversation* (bodies already in the list) | no wait | n/a | 0 |
| Switch group* (50 topics) | 2.3 s | 2.2 to 2.7 s (14 switches) | 51 |

A warm start (live process, no activity) is not in the table, see above.

### Cold start, stage by stage (seconds after the process start, median of 7, minified build)

| Stage | Done at | Takes | First run (unminified) |
|---|---|---|---|
| First frame (loading state) | 0.22 | 0.22 | 0.23 |
| `feed.load` starts | 0.20 | n/a | 0.20 |
| `current_user.json` returns | 0.72 | 0.52 | 0.63 |
| Memberships page returns (scrape) | 1.26 | 0.54 | 1.06 |
| 15 `groups/search.json` return (all at once) | 2.32 | 1.06 | 1.89 |
| Topic list `forums/12/topics.json` returns | 2.51 | 0.19 | 2.08 |
| 50 `topics/{id}.json` return (4 at a time) | 4.82 | 2.31 | 4.23 |
| First content (state published) | 4.82 | n/a | 4.23 |

One search request takes 380 to 610 ms (first run: 380 to 415 ms), one detail request 120 to 140 ms.

### Jank (`dumpsys gfxinfo`, 5 runs, minified build)

| Phase | Frames | Janky | Notes |
|---|---|---|---|
| First 13 s after a cold start | 223 to 279 | 47 to 52 (about 20 %) | loading state, first content, background requests (first run: 182 to 235 frames, 42 to 51 janky, 24 %) |
| 16 swipes through page 1 | 713 to 752 | 11 to 18 (1.5 to 2.4 %) | new script, see the round 1 re-measurement (first run, other script: 616 to 628 frames, 45 to 59 janky) |

PSS after the scroll is 120 to 123 MB (first run, not measured again).

The log also shows `Choreographer: Skipped N frames` on the app's main thread, at the same two
points in every run: 31 to 35 frames at 1.3 to 1.8 s, and 45 to 63 frames at 4.6 to 5.4 s (minified
build: 31 to 33 at 1.5 to 1.8 s in 5 of 7 runs, the other 2 had no line for it in the saved log;
45 to 53 at 4.7 to 5.4 s in 7 of 7). Android counts these at a 60 Hz period, so each is a stall of
0.5 to 1 s of UI time (less if the display runs at 120 Hz).

### Requests

| Scenario | Requests | Which |
|---|---|---|
| Cold start to first content | 68 | 1 `current_user`, 1 memberships page, 15 `groups/search`, 1 topic list, 50 topic details |
| Right after the first content (3 s) | 32 | 15 `forums/N/topics` (drawer dots), `forums/filtered_topics`, 1 `messages/list`, about 15 `groups/<permalink>` page scrapes (events) |
| Page 2, group switch | 51 each | 1 list, 50 details |
| Open a topic | 1 | `topics/{id}/posts` |
| Open Messages | 2 | `messages/list` twice |

## Bottlenecks

1. **Group resolution fans out 15 searches on every cold start.**
   `GroupsApi.getUserGroupsResult` (`groups/GroupsApi.kt`) scrapes the memberships page for
   permalinks, then runs one `groups/search.json` per permalink with no concurrency limit
   (`async { getGroup(permalink) }`). It costs about 1 s and 15 requests, and nothing is cached
   between launches. The two requests before it (`current_user`, memberships) add 1.1 s, so the
   feed list request cannot start before 2.3 s.
2. **The feed pays one detail request per topic.** `FeedRepository.fetchTopicsPage`
   (`feed/FeedRepository.kt`) waits for all details before it publishes anything, behind
   `FAN_OUT_CONCURRENCY = 4` (`net/ConcurrencyLimits.kt`). 50 details at 4 in parallel take
   2.3 s on page 1, 2.5 s on page 2 and 2.3 s on a group switch. The client sends
   `page_size=25` (`DEFAULT_FEED_PAGE_SIZE`), but the log shows 50 topics (and 50 detail
   requests) per page for this group. Ravelry seems to ignore `page_size` on
   `forums/{id}/topics.json` for this group; the request query is not logged, so this is an
   inference. The number of details is therefore not in the app's hands, but which of them the
   first screen needs is.
3. **Nothing is shown until everything is ready.** The first screen holds only a few cards (8 pinned topics
   are collapsed under one header). The remaining details are fetched before the first card is drawn.
4. **Decoding and parsing run on the main thread.** `FeedAndroidViewModel` creates its scope with
   `Dispatchers.Main.immediate` (`FeedAndroidViewModel`, `platform/android/app/.../feed/`; iOS uses `MainScope()`), and
   `commonMain` has no `withContext(Dispatchers.Default)` anywhere. JSON decoding, the memberships
   HTML scrape, `toFeedItem` and the sort run in that scope. This matches the two stalls
   (after the 15 search responses at about 1.5 s, and when the 50 details land and the first screen is
   composed at about 4.7 to 5.4 s). The minified re-measurement shows the same two stalls, so
   they are not an artefact of an unminified build. The marks cannot tell JSON decode from HTML parse or Compose measure; that
   needs a Perfetto trace of the `profileable` build (not available through the phone tester).
5. **A burst of 32 requests starts at the first content.** The drawer dots
   (`FeedRepository.getGroupActivity`, one `topics.json` per group), the Messages dot and the
   events scrape (`EventsViewModel.load`, one group page per group) all start together. They
   compete with the first taps, and a request log shows them all finishing within 1.5 s of the
   first content.
6. **A group switch or a return to a group refetches everything.** There is no per-group cache of
   the last page, so every switch pays 2.3 s for the same 51 requests.
7. **Opening a conversation fetches one message per message with no cap**
   (`MessagesViewModel.backfillBodies`, `toFetch.map { async { apiClient.getMessage(it.id) } }`).
   It did not fire in these runs (the list already held the bodies), so this is from the code
   only. A long conversation would send one request per message at once, which is the burst
   `FAN_OUT_CONCURRENCY` exists to prevent.

What is not a bottleneck here: the first frame (0.2 s), a hot start (0.07 s), opening a topic
(one request) and opening Messages. Memory is 121 MB PSS.

## Proposals, ranked

Gain is the change to the Android cold start unless stated. "Needs owner" marks a change that is
visible to the user or changes how the app treats Ravelry.

| # | Proposal | Expected gain | Risk | Size | Needs owner |
|---|---|---|---|---|---|
| 1 | Show the first screen before all details are in: fetch the details of the first 8 to 10 topics, publish, then fill in the rest (or fetch the rest as cards scroll in) | First content about 4.8 s to about 3 s; page 2 and group switch from 2.3 to 2.7 s to about 0.6 s to first cards | Medium: cards change after they appear (a placeholder summary, then text), layout shift | M to L | Yes (visible) |
| 2 | Cache the group list (id, forum id, name, permalink) and show it at once; refresh in the background | Skips `current_user`, memberships and 15 searches on later starts: first content about 2.3 s earlier, 17 fewer requests | Low to medium: a left group shows until the refresh finishes | M | Yes (stale list for a moment) |
| 3 | Move decoding and parsing off the main thread (`withContext(Dispatchers.Default)` in the transports and in `toFeedItem`, sort) | Removes or shrinks the two stalls (0.5 to 1 s of frozen UI); janky start-up frames should fall from about 20 % (24 % unminified) | Low to medium: state touched from two threads; tests need the test dispatcher | S to M | No |
| 4 | Raise `FAN_OUT_CONCURRENCY` for topic details from 4 to 8 | Details phase 2.3 s to about 1.2 s on page 1, page 2 and group switch | Medium: Ravelry may rate-limit (the constant exists for that); every request in the 7 runs returned 200 | S | Yes (load on Ravelry) |
| 5 | Delay and thin the post-load burst: events scrape only when Events is opened; stagger the 15 drawer-dot requests | 32 requests leave the first 3 s; smoother first taps | Low: dots and events appear later | S to M | Yes (dots later) |
| 6 | Keep the last page of each visited group in memory and show it while a refresh runs | Switching back to a group: 2.3 s to instant | Medium: stale content, memory | M | Yes (stale first) |
| 7 | Cap the per-message fetch in `backfillBodies` with the shared fan-out limit | Protects long conversations from a request burst (no gain in these runs) | Low | S | No |
| 8 | Android baseline profile | First frame 0.22 s to about 0.18 s, fewer start-up janky frames (scroll jank is already low in the minified build, 2 %); no change to the 4.5 s network wait | Low | M | No |
| 9 | If PR #780 finds that the list request can return the summary and starter | Removes the 50 details: first content about 2.3 s earlier and 50 fewer requests per page | Depends on Ravelry | Depends | Yes |

Suggested order: 3 first (no behaviour change, and it makes later numbers cleaner), then 1 and 2
(together about 4.8 s to under 1.5 s on a warm cache), then 4 and 5 after the owner decides.
Proposal 8 comes last, because the first frame is already fast.

## Reproduce

```sh
cd src/platform/android
./gradlew :app:assemblePerf          # app/build/outputs/apk/perf/app-perf.apk
adb install -r app/build/outputs/apk/perf/app-perf.apk
adb shell am force-stop com.myhobbyislearning.fibersocial.debug
adb shell am start -n com.myhobbyislearning.fibersocial.debug/com.myhobbyislearning.fibersocial.MainActivity
sleep 12; adb logcat -d > cold.txt
python3 -I ../../../scripts/perf_logcat_summary.py cold.txt
```

Sign in once first (the `.debug` id has its own login). The summary prints the marks and every
request of that cold start with seconds after the process start.
