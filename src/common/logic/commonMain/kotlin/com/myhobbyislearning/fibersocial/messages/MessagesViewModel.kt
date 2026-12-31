package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.auth.SessionScoped

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.PerfLog
import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.MessageReadScopeRequiredException
import com.myhobbyislearning.fibersocial.auth.RateLimitedException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.feed.KeyValueViewStateStore
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.ViewStateStore
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.net.FAN_OUT_CONCURRENCY
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * The folders a conversation can span, and therefore the folders every page fetch covers.
 *
 * INBOX + SENT is the minimum that makes a conversation two-sided: `groupIntoThreads` is
 * folder-agnostic and groups exactly what it is handed, so fetching only the inbox would
 * hide every conversation the user started and render every remaining thread one-sided
 * (see `MessageThreads.kt`). ARCHIVED ("Saved") is NOT part of this list: it is fetched only
 * when the user opens the Saved view, and is never grouped together with the live folders.
 * [MessagesViewModel] splits the accumulation into saved and not saved messages and groups
 * each side alone. Ravelry's archive is the user's explicit "move this out of my inbox"
 * action, so folding it back into the inbox list would undo it. A conversation with saved
 * messages shows the parts that are still live in the inbox view and the saved parts in the
 * Saved view. Ravelry does not save a sent copy, so sent copies go with the received
 * messages of their conversation (see `MessagesViewModel.savedSide`).
 */
private val LISTED_FOLDERS = listOf(MessageFolder.INBOX, MessageFolder.SENT)

/**
 * The `folder_name` values of a message in the archive. Ravelry answers "saved" (seen live
 * on 2026-12-22 in the `archived` listing); "archived", the folder's API name, is accepted too.
 */
private val SAVED_FOLDER_NAMES = setOf("saved", MessageFolder.ARCHIVED.wireName)

/** Which side of the mailbox the conversation list shows. */
enum class MessageListView {
    /** Conversations with at least one message that is not saved. */
    INBOX,

    /** Conversations with at least one saved (archived) message. */
    SAVED,
}

/** How long typing in the search field must pause before the list reloads. */
internal const val SEARCH_DEBOUNCE_MS = 400L

/** The saved id of Messages' Show choice for "unread only". Any other id means all messages. */
const val MESSAGES_SHOW_UNREAD = "unread"

/** The id of the default Show choice, all messages. */
const val MESSAGES_SHOW_ALL = "all"

/**
 * The filter of the conversation list (issue #779). Ravelry applies it: both parts are
 * request parameters, not a filter over loaded rows.
 *
 * @property unreadOnly Ask for unread messages of the inbox only (`unread_only=1`). It applies
 *   to the Inbox view; Saved and the sent copies never get it.
 * @property searchText What the search field shows, as typed.
 * @property query The search in force: [searchText] trimmed, once typing paused. Blank means
 *   no search, and no `search` parameter is sent.
 */
data class MessagesFilter(
    val unreadOnly: Boolean = false,
    val searchText: String = "",
    val query: String = "",
)

/** What a thread action did, for the screen to turn into a snackbar. */
enum class MessageActionKind {
    SAVED,
    MOVED_TO_INBOX,
    DELETED,
    MARKED_UNREAD,
    FAILED,
    PARTIALLY_FAILED,
}

/**
 * The outcome of one thread action, emitted by [MessagesViewModel.actionEvents].
 *
 * @property kind What happened.
 * @property undoIds For [MessageActionKind.SAVED]: the message ids to hand to
 *   [MessagesViewModel.moveToInbox] to undo the save. Empty for every other kind.
 */
data class MessageActionEvent(val kind: MessageActionKind, val undoIds: List<Long> = emptyList())

/**
 * Per-folder paging position. Each folder pages independently: `sent` routinely has far
 * fewer pages than `inbox`, and pinning them to one shared page number would either stop
 * paging the inbox as soon as `sent` ran out or keep requesting pages past the end of
 * `sent` forever.
 *
 * @property nextPage The 1-based page to request next.
 * @property hasMore Whether that page exists. Starts `true` so the first round runs.
 */
private data class FolderCursor(val nextPage: Int = 1, val hasMore: Boolean = true)

/** State of the Messages conversation list, emitted by [MessagesViewModel]. */
sealed class MessagesState {
    /** First page in flight; nothing to show yet. */
    data object Loading : MessagesState()

    /**
     * Conversations are available. An EMPTY [threads] with no error is the empty-inbox
     * state — a legitimately empty mailbox, not a failure — and the screen renders "No
     * messages yet" for it.
     *
     * @property threads Reconstructed conversations, newest activity first (the ordering
     *   [groupIntoThreads] applies; threads whose activity is entirely unknown sort last).
     * @property hasMore Whether any listed folder has a further page.
     * @property loadingMore Whether a [MessagesViewModel.loadMore] round is in flight.
     * @property refreshing Whether a pull-to-refresh is in flight over this content.
     * @property view Which side of the mailbox [threads] belongs to.
     */
    data class Loaded(
        val threads: List<MessageThread>,
        val hasMore: Boolean = false,
        val loadingMore: Boolean = false,
        val refreshing: Boolean = false,
        val view: MessageListView = MessageListView.INBOX,
    ) : MessagesState()

    /**
     * The first page failed. Recoverable via [MessagesViewModel.retry], which works from
     * this state (issue #330 is the same screen shape for events getting this wrong — its
     * retry called a refresh that no-ops unless already loaded, so the error screen could
     * never be left).
     *
     * @property message Human-readable error description.
     * @property signInAgain True when the token lacks `message-read` (#396). Retry cannot fix
     *   that, so the screen shows [message] ("sign out and back in") instead of the
     *   connection copy.
     */
    data class Error(val message: String, val signInAgain: Boolean = false) : MessagesState()
}

/**
 * The conversation the user has open, emitted by [MessagesViewModel.openThread] (issue
 * #371). `null` on the flow means no conversation is open — the list is what's showing.
 *
 * There is no `Loading` arm and no `Error` arm, because opening a thread never starts
 * from nothing: the conversation is already in hand from the list, so the screen can
 * render its participants, subject, order and every body the list happened to carry
 * immediately. The only thing that can still be in flight is *bodies*, which is a partial
 * degrade rather than a failure — hence [loadingBodies]/[bodyError] rather than a state
 * that can replace the content.
 *
 * @property thread The conversation, oldest → newest. Re-derived from the accumulated
 *   messages whenever they change, so a mark-read or a body fetch is reflected here and
 *   in the list row from the same regrouping.
 * @property loadingBodies Whether the per-message body backfill is in flight. Only ever
 *   true when at least one message actually lacked a body.
 * @property bodyError Set when that backfill failed. The thread stays fully readable —
 *   this only explains why some messages show no text.
 * @property currentUsername The signed-in user's username, taken from this ViewModel and
 *   not from the feed. The feed state goes back to loading when the Activity is recreated
 *   (issue #406), so a username read from it is blank for one frame and every sent
 *   message looks received. This ViewModel survives the recreation, so the value stays set.
 */
data class OpenThreadState(
    val thread: MessageThread,
    val loadingBodies: Boolean = false,
    val bodyError: String? = null,
    val currentUsername: Username = Username(""),
)

/**
 * Drives the Messages conversation list (issue #370, epic #365).
 *
 * Ravelry has no conversation object — see `MessageThreads.kt`. This fetches the flat
 * message lists, accumulates them across pages, and regroups the whole accumulation into
 * threads on every change. Regrouping from scratch rather than incrementally merging is
 * deliberate and cheap: [groupIntoThreads] is documented as idempotent and
 * order-independent precisely so a caller can do this, and an incrementally-merged thread
 * list would get the interesting cases wrong — a newly arrived parent has to *absorb* the
 * orphaned reply that already rooted itself in an earlier page, which is a re-group, not
 * an append.
 *
 * ## Getting preview bodies: `full = true`, no per-thread fallback
 *
 * Rows preview the newest message's body, and bodies only exist on the `full` shape.
 * `getMessages(full = true)` asks for them via `output_format=full`, which the docs' own
 * example contradicts (`format=full`); #474's live check found `output_format` is the one
 * Ravelry honours (see `RavelryApiClient.getMessages`).
 *
 * A null body is still ROUTINE: [messagePreviewText] renders it as an empty preview and
 * the row still shows counterpart, subject, timestamp and unread dot, so a future shape
 * change on Ravelry's side degrades by one line instead of breaking the list.
 *
 * The obvious fallback — `getMessage(id)` per thread, which always returns the full shape
 * — is deliberately NOT done. It costs one extra request per conversation on every page,
 * so a 25-message page becomes up to 26 requests, repeated on every pull-to-refresh, to
 * populate a single line of preview text. That is a bad trade against a cosmetic gain, and
 * it would fire on every user forever.
 *
 * ## The detail screen lives here too, not in a ViewModel of its own (#371)
 *
 * [openThread] and [OpenThreadState] deliberately sit on this class rather than a
 * separate thread ViewModel, because reading a conversation MUTATES THE LIST: marking a
 * message read has to clear the row's unread dot, and backfilling a body has to reach the
 * row's preview. Both of those are edits to [accumulated], the one list every thread is
 * regrouped from. A separate ViewModel would need either its own copy of that state (two
 * sources of truth for the same messages, guaranteed to diverge the moment one is
 * refreshed) or a write-back channel into this one, which is just this class with an
 * extra hop. Here, one edit to [accumulated] plus one regroup updates the open thread AND
 * the list row together, by construction.
 *
 * ## Composing and replying live here too, for the same reason (#374)
 *
 * A sent message has to APPEAR — in the conversation the user is looking at and in the list
 * row behind it — and the only way to do that without a refetch is to append it to
 * [accumulated] and regroup, exactly as mark-read and the body backfill already do. So
 * [sendNewMessage] and [sendReply] sit here rather than in a composer ViewModel of their
 * own, and the "did it work" state they expose is about the send, not about the mailbox.
 *
 * @param apiClient Ravelry client used for the list calls.
 * @param scope Coroutine scope tied to the host ViewModel's lifecycle.
 * @param now Wall clock, injectable for tests. Used ONLY to stamp a just-sent message whose
 *   response carried no usable `sent_at` — see [ravelryTimestamp].
 * @param viewStateStore Where the "Show" choice is saved per account (issue #779). `null`
 *   saves nothing. The search text is never saved.
 */
class MessagesViewModel(
    private val apiClient: RavelryApiClient,
    private val scope: CoroutineScope,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val viewStateStore: ViewStateStore? = null,
) : SessionScoped {
    private val _state = MutableStateFlow<MessagesState>(MessagesState.Loading)
    private val _openThread = MutableStateFlow<OpenThreadState?>(null)
    private val _recipientSearch = MutableStateFlow<RecipientSearchState>(RecipientSearchState.Idle)
    private val _sendState = MutableStateFlow<SendMessageState>(SendMessageState.Idle)
    private val sessionExpirySignal = SessionExpirySignal()
    private val _actionEvents = Channel<MessageActionEvent>(Channel.BUFFERED)

    /**
     * One event per finished thread action (save, move, delete, mark unread). Buffered, so
     * an action finished while no screen collects (the thread screen was left) is shown
     * when the list collects again, not lost.
     */
    val actionEvents: Flow<MessageActionEvent> = _actionEvents.receiveAsFlow()

    /** Observable conversation-list state. */
    val state: StateFlow<MessagesState> = _state.asStateFlow()

    private val _filter = MutableStateFlow(MessagesFilter())

    /**
     * The filter in force and the search text on screen (issue #779). The unread choice is
     * read from the store once, when the first page loads, and cleared by [resetSession].
     */
    val filter: StateFlow<MessagesFilter> = _filter.asStateFlow()

    private val _view = MutableStateFlow(MessageListView.INBOX)

    /** Which side of the mailbox is chosen. Known before the list has loaded. */
    val currentView: StateFlow<MessageListView> = _view.asStateFlow()

    /** The open conversation, or `null` when the list is what's showing. See [openThread]. */
    val openThread: StateFlow<OpenThreadState?> = _openThread.asStateFlow()

    /** Recipient picker state for the new-message composer. See [searchRecipients]. */
    val recipientSearch: StateFlow<RecipientSearchState> = _recipientSearch.asStateFlow()

    /** State of the in-flight send, for both a new conversation and a reply. */
    val sendState: StateFlow<SendMessageState> = _sendState.asStateFlow()

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    /**
     * The signed-in user's username, supplied by the caller rather than fetched.
     *
     * The feed has already resolved the current user (`FeedState.Loaded.user`) by the time
     * Messages can be opened, so re-fetching it here would be a redundant request on every
     * entry. Retained across [refresh]/[loadMore]/[retry] so those never need it passed
     * again — notably [retry] must work from the error state, where the screen may have no
     * fresh value to hand back.
     *
     * A blank value is survivable rather than fatal: [groupIntoThreads] documents that it
     * makes every message look inbound, which can only over-report unread, never
     * under-report it. A send that starts while it is blank is told the name by
     * [setUsername], which the feed calls as soon as it knows the signed-in user.
     */
    private var currentUsername: Username = Username("")

    /** Every message fetched so far, across folders and pages. Regrouped wholesale. */
    private var accumulated: List<Message> = emptyList()

    /**
     * Ids of the messages that live in Ravelry's `archived` folder ("Saved"), as the server
     * last reported them: by the fetches (see [nextSavedIds]) and by the save and move
     * requests that succeeded. What the screen shows is [isSavedId], which puts
     * [savedOverrides] on top of this.
     */
    private var savedIds: Set<Long> = emptySet()

    /**
     * A thread action's local value for one message, which a fetch must not undo.
     *
     * A fetch that was already running when the request landed can return the old server
     * state. So the value stays in force while the request runs, and after it succeeded
     * until a fetch that started after that ([settledAt]) returns.
     *
     * @property value The saved or read value the action set.
     * @property settledAt [fetchCount] when the request succeeded; `null` while it runs.
     */
    private class PendingValue(val value: Boolean, var settledAt: Int? = null)

    /** Save and move requests in flight or just done, per message id. See [PendingValue]. */
    private val savedOverrides = mutableMapOf<Long, PendingValue>()

    /** Mark-unread requests in flight or just done, per message id. See [PendingValue]. */
    private val readOverrides = mutableMapOf<Long, PendingValue>()

    /**
     * Messages whose DELETE is in flight, with the copy to put back if it fails. A fetch
     * leaves them out and replaces the copy with the one it got.
     */
    private val deleting = mutableMapOf<Long, Message>()

    /** Messages deleted in this session. A fetch that started before the DELETE leaves them out. */
    private val deletedIds = mutableSetOf<Long>()

    /** Counts the fetches started, so a [PendingValue] can tell which ones are older. */
    private var fetchCount = 0

    /**
     * The coroutines that write into this session's state: actions, the Saved fetch, the
     * mark-read and body work of an open conversation, and sends. [resetSession] cancels
     * them, so a request of the previous account never writes into the next session.
     */
    private val sessionJobs = mutableSetOf<Job>()

    private var view: MessageListView
        get() = _view.value
        set(value) {
            _view.value = value
        }

    /** True once the saved Show choice of this session's account was read. */
    private var filterLoaded = false

    /** True once the user chose Unread only or All in this session: a late read must not undo it. */
    private var unreadChosen = false

    private var searchDebounceJob: Job? = null

    /** Paging position of the `archived` folder, which is fetched when Saved is first opened. */
    private var savedCursor = FolderCursor()

    /**
     * Ids of the sent copies fetched for the Saved side while Unread only is on (see
     * [fetchSavedSent]). They show in Saved, never in the unread inbox view.
     */
    private var savedSentIds: Set<Long> = emptySet()

    /** The cursor of the sent listing of the Saved side; used only while Unread only is on. */
    private var savedSentCursor = FolderCursor(hasMore = false)

    /** Whether the Saved view has fetched its first page. */
    private var savedLoaded = false

    private var cursors: Map<MessageFolder, FolderCursor> = freshCursors()

    /**
     * Set when a [loadMore] round fails, and reported as "no more pages" until the next
     * [load]/[refresh]/[retry] clears it.
     *
     * Without this the screen hammers a failing endpoint: the list's scroll trigger fires
     * on `loadingMore` going back to false while `hasMore` is still true, so a failed
     * round immediately re-arms itself and loops. Suppressing paging leaves the loaded
     * conversations on screen — pull-to-refresh is the way back.
     */
    private var pagingBlocked: Boolean = false

    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null
    private var searchJob: Job? = null
    private var loadSavedJob: Job? = null

    /** The [openThread] hook, reused when a refresh marks newly arrived messages read. */
    private var openOnMarkedRead: () -> Unit = {}

    /**
     * Ids whose mark-read POST is in flight, so two overlapping passes send one POST. A flow,
     * so [markThreadUnread] can wait for those POSTs before it sends its own.
     */
    private val markingIds = MutableStateFlow<Set<Long>>(emptySet())

    /**
     * Ids whose `mark_unread` POST is in flight or waits to be sent. A flow, so
     * [markThreadRead] can wait for those POSTs before it sends `mark_read`: else the two
     * go out together and the one the server gets last wins.
     */
    private val unmarkingIds = MutableStateFlow<Set<Long>>(emptySet())

    /**
     * Ids whose body GET is in flight, so a refresh or a second conversation fetches only
     * the bodies no running backfill already covers. Like [markingIds], it is per message
     * and not global: one conversation's slow backfill must not block the next one's.
     */
    private val fetchingBodyIds = mutableSetOf<Long>()

    /**
     * Tells the view model who is signed in, without loading anything (issue #402 cause 3).
     *
     * A send can start before [load] has run, for example from a profile. Without a name,
     * a sent message with no sender would show as received. The feed calls this as soon as
     * its resolved user is known, so no extra request is needed. [resetSession] clears it,
     * so a new account never sees the previous name. A blank name is ignored: nothing is
     * invented, and the sender stays empty.
     *
     * @param username the signed-in user's username; see [currentUsername].
     */
    fun setUsername(username: Username) {
        if (username.value.isNotBlank()) currentUsername = username
    }

    /**
     * Loads the first page of every listed folder, replacing whatever was there.
     *
     * @param username the signed-in user's username; see [currentUsername].
     */
    fun load(username: Username) {
        currentUsername = username
        startFirstPage(showRefreshing = false)
    }

    /** Pull-to-refresh: reloads page 1, keeping the current conversations on screen. */
    fun refresh() = startFirstPage(showRefreshing = true)

    /**
     * Re-runs the initial load from the error state — the error screen's Retry button.
     *
     * Separate from [refresh] on purpose, though [startFirstPage]'s current logic happens
     * to make the two behave identically when called from [MessagesState.Error] (there is
     * no stale [MessagesState.Loaded] to preserve there either way, so both fall through
     * to [MessagesState.Loading]). The split exists so that guarantee doesn't have to keep
     * being true by coincidence: [retry] always, unconditionally, transitions to
     * [MessagesState.Loading] — it is not coupled to [refresh]'s "keep stale content
     * visible" contract, which could change independently later (e.g. if [MessagesState.Error]
     * ever grows its own stale-content field) without retry's guarantee moving with it. It
     * needs no username argument because [currentUsername] is retained (issue #330's
     * failure was a retry that silently no-opped, from an unrelated cause on a different
     * screen — not a bug this ViewModel's own [refresh] currently has).
     */
    fun retry() = startFirstPage(showRefreshing = false)

    private fun startFirstPage(showRefreshing: Boolean) {
        loadJob?.cancel()
        loadMoreJob?.cancel()
        val stale = _state.value as? MessagesState.Loaded
        _state.value = if (showRefreshing && stale != null) {
            stale.copy(refreshing = true, loadingMore = false)
        } else {
            MessagesState.Loading
        }
        val expiry = sessionExpirySignal.token()
        val started = ++fetchCount
        loadJob = scope.launch {
            AppLog.d("MessagesViewModel.load user=$currentUsername")
            PerfLog.event("messages.load.start")
            val next = try {
                loadSavedFilter()
                // Cursors after the saved filter is known: Unread only never lists `sent`.
                val (live, updated) = fetchRound(freshCursors())
                // A refresh reloads the Saved side too, once it has been opened.
                val savedPage = if (savedLoaded) fetchSavedPage(FolderCursor()) else null
                // Null unless Unread only is on: the live round has `sent` then (see freshCursors).
                val savedSent = if (savedLoaded) fetchSavedSent(FolderCursor()) else null
                val byFolder = if (savedPage == null) {
                    live
                } else {
                    live + (MessageFolder.ARCHIVED to savedPage.first) +
                        listOfNotNull(savedSent?.let { MessageFolder.SENT to it.first })
                }
                val messages = byFolder.values.flatten()
                // Committed only on success, so a failed refresh leaves the previous
                // conversations intact rather than blanking the screen.
                val merged = mergeIntoFreshPage(
                    old = accumulated,
                    fresh = withoutDeleted(messages),
                    open = _openThread.value?.thread,
                )
                // Settled first: an override this fetch already reports must not change it.
                settleOverrides(started)
                accumulated = applyReadOverrides(merged + savedNotRefetched(merged, savedPage))
                savedIds = nextSavedIds(byFolder, started)
                cursors = updated
                savedPage?.let { savedCursor = it.second }
                if (savedPage != null) {
                    savedSentIds = savedSent?.first.orEmpty().mapTo(HashSet()) { it.id }
                    savedSentCursor = savedSent?.second ?: FolderCursor(hasMore = false)
                }
                pagingBlocked = false
                PerfLog.event("messages.load.end")
                AppLog.d("MessagesViewModel loaded ${messages.size} messages")
                loadedState()
            } catch (e: SessionExpiredException) {
                // Signalled, never swallowed — the host logs the user out. A plain 403 is
                // NOT this (issue #82); only the client's own expiry exception is.
                AppLog.d("MessagesViewModel.load session expired")
                sessionExpirySignal.signal(expiry)
                MessagesState.Loading
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.error("MessagesViewModel.load failed", e)
                MessagesState.Error(
                    e.message ?: "Couldn't load messages",
                    signInAgain = e is MessageReadScopeRequiredException,
                )
            }
            // Published BEFORE the open conversation follows it: the follow can start work
            // that republishes, and that must not be overwritten by this assignment.
            _state.value = next
            if (next is MessagesState.Loaded) {
                followOpenThread(next, expiry)
                // Saved was chosen while the list was not loaded, so its fetch could not run.
                if (view == MessageListView.SAVED && !savedLoaded) loadSaved()
            }
        }
    }

    /**
     * Builds the accumulation after a first-page reload. A refresh replaces [accumulated]
     * wholesale, which would lose three things, so they are carried over:
     *
     *  - Bodies already fetched (the list shape often has none), so a pull does not fetch the
     *    open conversation's bodies again, one request per message. A fresh body wins.
     *  - [Message.readMessage] = true: a message read on this device must not light its dot
     *    again because the server's copy was fetched before the mark-read POST landed.
     *    This is the rule [groupIntoThreads] already applies to duplicates (#382).
     *  - The messages of the open conversation that the first page does not list. The page is
     *    25 per folder, so a long conversation's oldest messages can be on a later page, or
     *    slide off page 1 when a new message arrives. Without them the conversation would
     *    re-root, lose its history or vanish. A reply sent while the refresh ran is kept the
     *    same way. Unlisted messages stay only while the conversation is open: the next
     *    refresh made outside it drops them. A message deleted on the server therefore stays
     *    in an open conversation until then, because it is not told apart from one that
     *    moved to a later page.
     */
    private fun mergeIntoFreshPage(
        old: List<Message>,
        fresh: List<Message>,
        open: MessageThread?,
    ): List<Message> {
        val oldById = old.associateBy { it.id }
        val carried = fresh.map { message ->
            val before = oldById[message.id] ?: return@map message
            val body = before.contentHtml?.takeIf { it.isNotBlank() }
            // The body of the older copy comes with its own parsed document.
            val keepBefore = message.contentHtml.isNullOrBlank() && body != null
            message.copy(
                contentHtml = if (keepBefore) body else message.contentHtml,
                parsedBody = if (keepBefore) before.parsedBody else message.parsedBody,
                readMessage = message.readMessage || before.readMessage,
            )
        }
        if (open == null) return carried
        val listed = fresh.mapTo(HashSet()) { it.id }
        return carried + withoutDeleted(open.messages.filter { it.id !in listed })
    }

    /**
     * The saved messages a reload keeps although it did not list them: all of them when it
     * did not fetch the Saved side ([savedPage] null). Without them a saved conversation's
     * sent copies, which stay in the `sent` listing, would lose the received messages they
     * follow (see [savedSide]) and show in the inbox again. A kept message that changed on
     * the server shows its old state until a reload made after the Saved view was opened.
     *
     * A message with a save or move that this reload does not report yet is kept too, also
     * when it fetched the Saved side: a move to the inbox can leave it in neither listing,
     * for example when the inbox listing is from before the move and the archived one from
     * after it. Call this after [settleOverrides], so the overrides left are the ones the
     * reload does not report.
     */
    private fun savedNotRefetched(
        merged: List<Message>,
        savedPage: Pair<List<Message>, FolderCursor>?,
    ): List<Message> {
        val listed = merged.mapTo(HashSet()) { it.id }
        return accumulated.filter {
            (it.id in savedOverrides || (savedPage == null && isSavedId(it.id))) &&
                it.id !in listed && it.id !in deletedIds
        }
    }

    /**
     * [fetched] without the messages that are deleted or being deleted. For one whose DELETE
     * is in flight, the fetched copy replaces the one to put back if the DELETE fails.
     */
    private fun withoutDeleted(fetched: List<Message>): List<Message> = fetched.filter {
        if (it.id in deleting) deleting[it.id] = it
        it.id !in deleting && it.id !in deletedIds
    }

    /** [messages] with the read value of every mark-unread that a fetch must not undo. */
    private fun applyReadOverrides(messages: List<Message>): List<Message> =
        if (readOverrides.isEmpty()) {
            messages
        } else {
            messages.map { m ->
                readOverrides[m.id]?.let { m.copy(readMessage = it.value) } ?: m
            }
        }

    /**
     * Drops the pending values whose request succeeded before the fetch numbered [started]
     * began: that fetch already reports the new server state.
     *
     * A fetch of one more page or of the Saved side passes the ids it got as [fetched], and
     * only those settle. A message the fetch did not list keeps its value: a refresh that
     * is still running can need it (see [savedNotRefetched]).
     */
    private fun settleOverrides(started: Int, fetched: Set<Long>? = null) {
        listOf(savedOverrides, readOverrides).forEach { overrides ->
            overrides.entries.removeAll { (id, pending) ->
                (fetched == null || id in fetched) &&
                    pending.settledAt?.let { started > it } == true
            }
        }
    }

    /**
     * After a reload, points the open conversation at its regrouped copy, so a refresh from
     * inside it shows the new messages. The copy is the one holding the open conversation's
     * root, or else any of its messages. [mergeIntoFreshPage] keeps those messages, so the
     * conversation closes (back to the list) only if none of them remain.
     *
     * Messages the refresh brought in are marked read, since the reader is looking at them,
     * and bodies still missing are fetched once.
     */
    private fun followOpenThread(loaded: MessagesState.Loaded, expiry: SessionExpirySignal.Token) {
        val open = _openThread.value ?: return
        val ids = open.thread.messages.mapTo(HashSet()) { it.id }
        val refreshed = loaded.threads.firstOrNull { it.rootId == open.thread.rootId }
            ?: loaded.threads.firstOrNull { thread -> thread.messages.any { it.id in ids } }
        if (refreshed == null) {
            _openThread.value = null
            return
        }
        val missing = refreshed.messages.any { it.contentHtml.isNullOrBlank() }
        _openThread.value = open.copy(
            thread = refreshed,
            loadingBodies = missing,
            // A refresh that brings every body ends the notice that bodies failed.
            bodyError = if (missing) open.bodyError else null,
        )
        launchInSession { markThreadRead(refreshed, openOnMarkedRead, expiry) }
        launchInSession { backfillBodies(refreshed.rootId, expiry) }
    }

    /**
     * Fetches the next page of every folder that still has one and APPENDS it to the
     * accumulation. No-op unless loaded, with more to fetch, and not already fetching.
     */
    fun loadMore() {
        val loaded = _state.value as? MessagesState.Loaded ?: return
        if (loaded.loadingMore || !loaded.hasMore) return
        _state.value = loaded.copy(loadingMore = true)
        val expiry = sessionExpirySignal.token()
        val forSaved = view == MessageListView.SAVED
        val started = ++fetchCount
        loadMoreJob = scope.launch {
            _state.value = try {
                // The Saved view pages the archived folder alone; the inbox view pages the
                // live folders alone. Each keeps its own cursor.
                val byFolder: Map<MessageFolder, List<Message>>
                if (forSaved) {
                    val archived = if (savedCursor.hasMore) fetchSavedPage(savedCursor) else null
                    val sent = fetchSavedSent(savedSentCursor)
                    byFolder = listOfNotNull(
                        archived?.let { MessageFolder.ARCHIVED to it.first },
                        sent?.let { MessageFolder.SENT to it.first },
                    ).toMap()
                    archived?.let { savedCursor = it.second }
                    sent?.let {
                        savedSentCursor = it.second
                        savedSentIds = savedSentIds + it.first.map { m -> m.id }
                    }
                } else {
                    val (live, updated) = fetchRound(cursors)
                    byFolder = live
                    cursors = updated
                }
                val messages = byFolder.values.flatten()
                // Append, never replace. Duplicate ids across overlapping pages collapse
                // in groupIntoThreads, so a message arriving twice is harmless.
                settleOverrides(started, messages.mapTo(HashSet()) { it.id })
                accumulated = accumulated + applyReadOverrides(withoutDeleted(messages))
                savedIds = nextSavedIds(byFolder, started)
                AppLog.d("MessagesViewModel loadMore added ${messages.size} messages")
                loadedState()
            } catch (e: SessionExpiredException) {
                AppLog.d("MessagesViewModel.loadMore session expired")
                sessionExpirySignal.signal(expiry)
                loadedState()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep what is already on screen: losing a page-2 fetch is no reason to
                // throw away page 1. See [pagingBlocked] for why paging then stops.
                AppLog.error("MessagesViewModel.loadMore failed", e)
                pagingBlocked = true
                loadedState()
            }
        }
    }

    /**
     * Requests one page from every folder in [from] that still has pages, in parallel, and
     * returns the messages plus the advanced cursors.
     *
     * The folders are fetched concurrently and awaited together, so a failure in EITHER
     * fails the round. That is the intended policy for this screen: silently succeeding on
     * the inbox alone would render every conversation one-sided with no indication
     * anything was missing, which is worse than an error the user can retry.
     */
    private suspend fun fetchRound(
        from: Map<MessageFolder, FolderCursor>,
    ): Pair<Map<MessageFolder, List<Message>>, Map<MessageFolder, FolderCursor>> = coroutineScope {
        val pending = LISTED_FOLDERS.filter { from.getValue(it).hasMore }
        val pages = pending.map { folder ->
            async {
                folder to apiClient.getMessages(
                    folder = folder,
                    page = from.getValue(folder).nextPage,
                    // Ask for bodies inline; a null body is a routine degrade. See KDoc.
                    full = true,
                    // Only the inbox is ever fetched with it: see [freshCursors].
                    unreadOnly = _filter.value.unreadOnly && folder == MessageFolder.INBOX,
                    search = _filter.value.query,
                )
            }
        }.awaitAll()

        val updated = from.toMutableMap()
        pages.forEach { (folder, page) ->
            updated[folder] = FolderCursor(nextPage = page.page + 1, hasMore = page.hasMore)
        }
        pages.associate { (folder, page) -> folder to page.messages } to updated.toMap()
    }

    /** One page of the `archived` folder, and the cursor after it. */
    private suspend fun fetchSavedPage(from: FolderCursor): Pair<List<Message>, FolderCursor> {
        // Saved takes the search only: Unread only is a choice of the inbox view.
        val page = apiClient.getMessages(
            MessageFolder.ARCHIVED,
            page = from.nextPage,
            full = true,
            search = _filter.value.query,
        )
        return page.messages to FolderCursor(nextPage = page.page + 1, hasMore = page.hasMore)
    }

    /**
     * One page of the `sent` listing for the Saved side, and the cursor after it; `null` when
     * Unread only is off (the live round lists `sent` then) or [from] has no page left.
     *
     * Unread only never lists `sent` (see [freshCursors]), but a saved conversation shows the
     * user's own replies, which only the sent listing has (see [savedSide]). This listing is
     * fetched without `unread_only`, and [savedSentIds] keeps its copies out of the unread
     * inbox view.
     */
    private suspend fun fetchSavedSent(from: FolderCursor): Pair<List<Message>, FolderCursor>? {
        if (!_filter.value.unreadOnly || !from.hasMore) return null
        val page = apiClient.getMessages(
            MessageFolder.SENT,
            page = from.nextPage,
            full = true,
            search = _filter.value.query,
        )
        return page.messages to FolderCursor(nextPage = page.page + 1, hasMore = page.hasMore)
    }

    /**
     * The saved ids after the fetch numbered [started]. The previous ones that are still
     * held (or being deleted) stay. Every fetched message is then decided by
     * [isArchivedCopy]: the live folders first and the archived folder last, so the archived
     * listing wins when the folder name is missing and both list the same id.
     *
     * A message whose save or move succeeded after this fetch started keeps its value: the
     * fetch reports the state from before the request.
     */
    private fun nextSavedIds(fetched: Map<MessageFolder, List<Message>>, started: Int): Set<Long> {
        val keep = accumulated.mapTo(HashSet()) { it.id } + deleting.keys
        val next = savedIds.filterTo(HashSet()) { it in keep }
        val sorted = fetched.entries.sortedBy { it.key == MessageFolder.ARCHIVED }
        sorted.forEach { (folder, page) ->
            page.filterNot { savedOverrides[it.id]?.settledAt?.let { at -> started <= at } == true }
                .forEach { if (isArchivedCopy(it, folder)) next += it.id else next -= it.id }
        }
        return next
    }

    /**
     * Whether [message] is in the archive. Its own `folder_name` decides when it has one, and
     * the listing it came from decides when it has none.
     */
    private fun isArchivedCopy(message: Message, listedIn: MessageFolder): Boolean =
        message.folderName?.lowercase()?.let { it in SAVED_FOLDER_NAMES }
            ?: (listedIn == MessageFolder.ARCHIVED)

    /** Whether the message [id] shows in the Saved view: a pending action wins. */
    private fun isSavedId(id: Long): Boolean = savedOverrides[id]?.value ?: (id in savedIds)

    /**
     * Opens the conversation rooted at [rootId] and reads it (issue #371).
     *
     * Three things happen, in this order, and the order is the point:
     *
     * 1. The thread is published SYNCHRONOUSLY from the already-loaded list, so the screen
     *    renders on the same frame as the tap. No spinner, no fetch to wait on.
     * 2. Every unread INBOUND message is marked read, one POST at a time (see
     *    [markThreadRead]), and the local state is updated so the list row's dot clears.
     * 3. Missing bodies are backfilled (see [backfillBodies]).
     *
     * Mark-read and the body backfill run as two separate jobs, started in that order:
     * mark-read is the user-visible obligation of opening a thread, and it must not be
     * queued behind — or lost to a failure in — a cosmetic fetch. The backfill does not
     * wait for mark-read either, so it merges only the body fields (see [backfillBodies]):
     * that keeps a stale `read_message` from the fetched copy out of the thread.
     *
     * No-ops when the list is not loaded or [rootId] names no thread, which is only
     * reachable if a refresh dropped the conversation between render and tap.
     *
     * @param rootId [MessageThread.rootId] of the tapped conversation.
     * @param onMarkedRead Invoked once, on the ViewModel's scope, AFTER every mark-read
     *   POST has returned and only when at least one actually succeeded.
     *
     *   **THIS IS THE MARK-READ RACE HOOK, and it exists so callers cannot get the order
     *   wrong.** The drawer's Messages dot is refreshed by a GET
     *   ([FeedViewModel.refreshMessagesUnreadAfterReading]) which, if issued next to these
     *   POSTs rather than after them, can win and observe the pre-POST state — re-lighting
     *   the very dot reading the thread just cleared. Both
     *   `RavelryApiClient.markMessageRead` and `FeedViewModel.refreshDrawerUnreadAfterReading`
     *   document this trap. Sequencing it here rather than at the call site means the call
     *   site has no ordering left to get wrong; it just hands over a lambda.
     *
     *   Not invoked when nothing was marked, so backing out of an already-read
     *   conversation costs no request at all.
     */
    fun openThread(rootId: Long, onMarkedRead: () -> Unit = {}) {
        val thread = (_state.value as? MessagesState.Loaded)
            ?.threads?.firstOrNull { it.rootId == rootId }
        if (thread == null) {
            AppLog.d("MessagesViewModel.openThread($rootId) — no such thread")
            return
        }
        AppLog.d("MessagesViewModel.openThread($rootId)")
        PerfLog.event("messages.openThread.start")
        _openThread.value = OpenThreadState(
            thread = thread,
            loadingBodies = thread.messages.any { it.contentHtml.isNullOrBlank() },
            currentUsername = currentUsername,
        )
        // Deliberately NOT cancelling a previous open's job, and deliberately not
        // cancelled by closeThread: a mark-read POST that the user outran by tapping Back
        // must still land, or the dot they just cleared comes back. Late results can't
        // leak into the wrong thread because every write below re-checks the open rootId.
        val expiry = sessionExpirySignal.token()
        openOnMarkedRead = onMarkedRead
        // Two jobs: the bodies must not wait for a `mark_unread` that [markThreadRead] waits
        // for. Both launches ran in order before, and still start in this order.
        launchInSession { markThreadRead(thread, onMarkedRead, expiry) }
        launchInSession { backfillBodies(rootId, expiry) }
    }

    /**
     * Drops every message of the previous account: the list, the open thread, the compose
     * state and the cached paging cursors. Cancels the loads, actions and other requests
     * that are still running, and drops the action events no screen has shown yet.
     */
    override fun resetSession() {
        loadJob?.cancel()
        loadMoreJob?.cancel()
        searchJob?.cancel()
        loadSavedJob?.cancel()
        sessionJobs.toList().forEach { it.cancel() }
        sessionJobs.clear()
        loadJob = null
        loadMoreJob = null
        searchJob = null
        loadSavedJob = null
        while (_actionEvents.tryReceive().isSuccess) Unit
        currentUsername = Username("")
        accumulated = emptyList()
        savedIds = emptySet()
        savedOverrides.clear()
        readOverrides.clear()
        deleting.clear()
        deletedIds.clear()
        shownSaved = emptySet()
        markingIds.value = emptySet()
        unmarkingIds.value = emptySet()
        view = MessageListView.INBOX
        searchDebounceJob?.cancel()
        searchDebounceJob = null
        _filter.value = MessagesFilter()
        filterLoaded = false
        unreadChosen = false
        savedCursor = FolderCursor()
        savedSentIds = emptySet()
        savedSentCursor = FolderCursor(hasMore = false)
        savedLoaded = false
        openOnMarkedRead = {}
        cursors = freshCursors()
        pagingBlocked = false
        _state.value = MessagesState.Loading
        _openThread.value = null
        _recipientSearch.value = RecipientSearchState.Idle
        _sendState.value = SendMessageState.Idle
        sessionExpirySignal.drain()
    }

    /**
     * Chooses Unread only (`unread_only=1` on the inbox) or all messages, saves the choice for
     * the signed-in account and reloads the list from page 1. No-op when it is the choice
     * already in force and read from the store.
     */
    fun setUnreadOnly(unreadOnly: Boolean) {
        unreadChosen = true
        // Before the saved choice is read, the value in force is the default and not the
        // saved one: a pick equal to it must still be saved, or the old saved value returns.
        val saveRead = filterLoaded || viewStateStore == null
        if (_filter.value.unreadOnly == unreadOnly && saveRead) return
        _filter.value = _filter.value.copy(unreadOnly = unreadOnly)
        val store = viewStateStore
        if (store != null) {
            val id = if (unreadOnly) MESSAGES_SHOW_UNREAD else MESSAGES_SHOW_ALL
            launchInSession {
                store.save(KeyValueViewStateStore.MESSAGES_SCREEN, KeyValueViewStateStore.SHOW_CHOICE, id)
            }
        }
        reloadForFilter()
    }

    /**
     * Sets the text of the search field. The list reloads once typing paused for
     * [SEARCH_DEBOUNCE_MS], or at once with [applySearch]. Text that trims to the search
     * already in force reloads nothing.
     */
    fun setSearchText(text: String) {
        _filter.value = _filter.value.copy(searchText = text)
        searchDebounceJob?.cancel()
        searchDebounceJob = launchInSession {
            delay(SEARCH_DEBOUNCE_MS)
            applySearch()
        }
    }

    /** Applies the search text now (the keyboard's search key, or clearing the search). */
    fun applySearch() {
        searchDebounceJob?.cancel()
        val current = _filter.value
        val query = current.searchText.trim()
        if (query == current.query) return
        _filter.value = current.copy(query = query)
        reloadForFilter()
    }

    /** Clears the search text and the search in force, and reloads at once. */
    fun clearSearch() {
        setSearchText("")
        applySearch()
    }

    /**
     * Reads the saved Show choice of the account, once per session. A choice made before the
     * read finished is kept. A store that fails to answer counts as nothing saved.
     */
    private suspend fun loadSavedFilter() {
        val store = viewStateStore ?: return
        if (filterLoaded) return
        val saved = try {
            store.load(KeyValueViewStateStore.MESSAGES_SCREEN, KeyValueViewStateStore.SHOW_CHOICE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("MessagesViewModel could not read the saved filter", e)
            null
        }
        // Marked only after the read finished: a reload that cancelled it reads again.
        filterLoaded = true
        if (!unreadChosen) _filter.value = _filter.value.copy(unreadOnly = saved == MESSAGES_SHOW_UNREAD)
    }

    /**
     * Drops what the old filter fetched and loads page 1 again. The Saved side is dropped too:
     * it was fetched with the old search, and is fetched again when Saved is opened.
     */
    private fun reloadForFilter() {
        loadSavedJob?.cancel()
        loadSavedJob = null
        accumulated = emptyList()
        savedIds = emptySet()
        savedLoaded = false
        savedCursor = FolderCursor()
        savedSentIds = emptySet()
        savedSentCursor = FolderCursor(hasMore = false)
        pagingBlocked = false
        // The first page starts from fresh cursors for the new filter (see [freshCursors]).
        startFirstPage(showRefreshing = false)
    }

    /**
     * Switches the list between the inbox and the Saved conversations. Both sides are
     * already in [accumulated], so this is a regroup and needs no request.
     */
    fun showView(next: MessageListView) {
        if (view == next) return
        view = next
        republishList()
        if (next == MessageListView.SAVED && !savedLoaded) loadSaved()
    }

    /**
     * Fetches the first page of the `archived` folder when the Saved view is first opened.
     * The list shows as refreshing meanwhile. A failure returns to the inbox view with an
     * error event, and the next try fetches again. Only one fetch runs at a time: switching
     * back to Saved while it runs does not start a second one.
     */
    private fun loadSaved() {
        if (loadSavedJob?.isActive == true) return
        val loaded = _state.value as? MessagesState.Loaded ?: return
        _state.value = loaded.copy(refreshing = true)
        val expiry = sessionExpirySignal.token()
        val started = ++fetchCount
        loadSavedJob = scope.launch {
            try {
                val (archived, next) = fetchSavedPage(FolderCursor())
                val sent = fetchSavedSent(FolderCursor())
                val page = archived + sent?.first.orEmpty()
                val held = accumulated.mapTo(HashSet()) { it.id }
                settleOverrides(started, page.mapTo(HashSet()) { it.id })
                accumulated = accumulated +
                    applyReadOverrides(withoutDeleted(page.filter { it.id !in held }))
                savedIds = nextSavedIds(
                    listOfNotNull(
                        MessageFolder.ARCHIVED to archived,
                        sent?.let { MessageFolder.SENT to it.first },
                    ).toMap(),
                    started,
                )
                savedCursor = next
                savedSentIds = sent?.first.orEmpty().mapTo(HashSet()) { it.id }
                savedSentCursor = sent?.second ?: FolderCursor(hasMore = false)
                savedLoaded = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                sessionExpirySignal.signal(expiry)
                view = MessageListView.INBOX
            } catch (e: Exception) {
                AppLog.error("MessagesViewModel.loadSaved failed", e)
                view = MessageListView.INBOX
                _actionEvents.trySend(MessageActionEvent(MessageActionKind.FAILED))
            }
            (_state.value as? MessagesState.Loaded)?.let {
                _state.value = it.copy(
                    threads = visibleThreads(),
                    view = view,
                    hasMore = hasMoreForView(),
                    refreshing = false,
                )
            }
        }
    }

    /** Re-emits the list for the current [view]; an open conversation is left alone. */
    private fun republishList() {
        val regrouped = visibleThreads()
        (_state.value as? MessagesState.Loaded)?.let {
            _state.value = it.copy(threads = regrouped, view = view, hasMore = hasMoreForView())
        }
    }

    /**
     * Saves the conversation: files every received message of it in Ravelry's archive
     * (`archive` per message) so it leaves the inbox view and shows in the Saved view. Its
     * sent copies move with it (see [fileThread]).
     *
     * Optimistic: the conversation moves at once, and a message whose request failed moves
     * back. Emits [MessageActionKind.SAVED] with the ids to undo with [moveToInbox].
     *
     * @param onChanged Called after every request returned, when at least one succeeded.
     */
    fun saveThread(rootId: Long, onChanged: () -> Unit = {}) =
        fileThread(rootId, toSaved = true, onChanged)

    /** Moves a saved conversation back to the inbox (`unarchive` per received message). */
    fun moveThreadToInbox(rootId: Long, onChanged: () -> Unit = {}) =
        fileThread(rootId, toSaved = false, onChanged)

    /**
     * The undo of [saveThread]: moves the messages [ids] back to the inbox.
     *
     * Sends `unarchive` for every id this view model does not know to be in the inbox
     * already, also for an id it no longer holds: a refresh before Saved was opened drops
     * the saved messages from the list, and the undo must still reach the server. When one
     * of those succeeded, the list is refreshed to show it again.
     */
    fun moveToInbox(ids: List<Long>, onChanged: () -> Unit = {}) {
        val held = accumulated.mapTo(HashSet()) { it.id }
        val targets = ids.distinct().filter { it !in held || isSavedId(it) }
        moveMessages(targets, toSaved = false, onChanged)
    }

    /**
     * Files the RECEIVED messages of the conversation. A sent copy is not sent: Ravelry
     * answers `archive` for one with success but leaves it in `sent` (seen live on
     * 2026-12-22). The sent copies follow their conversation instead; see [savedSide].
     */
    private fun fileThread(rootId: Long, toSaved: Boolean, onChanged: () -> Unit) {
        val thread = threadOf(rootId) ?: return
        if (!filterActive()) {
            val held = accumulated.mapTo(HashSet()) { it.id }
            val targets = thread.messages.filterNot { isOutbound(it) }.map { it.id }.distinct()
                .filter { isSavedId(it) != toSaved && it in held }
            moveMessages(targets, toSaved, onChanged)
            return
        }
        // A filtered list holds the matching messages only: the action takes them all.
        launchInSession {
            val whole = loadWholeConversation(thread) ?: return@launchInSession
            val targets = whole.messages.filterNot { isOutbound(it) }.map { it.id }.distinct()
                .filter { (savedOverrides[it]?.value ?: (it in savedIds || it in whole.savedIds)) != toSaved }
            moveMessages(targets, toSaved, onChanged)
        }
    }

    private fun moveMessages(targets: List<Long>, toSaved: Boolean, onChanged: () -> Unit) {
        if (targets.isEmpty()) return
        val held = accumulated.mapTo(HashSet()) { it.id }
        closeThreadHolding(targets.toSet())
        val pending = targets.associateWith { PendingValue(toSaved) }
        savedOverrides += pending
        republishList()
        val expiry = sessionExpirySignal.token()
        launchInSession {
            val done = runPerMessage(targets, expiry) {
                if (toSaved) apiClient.archiveMessage(it) else apiClient.unarchiveMessage(it)
            }
            // A success is now the server state. A failure falls back to the server state
            // as the last fetch reported it, so a refresh that ran meanwhile is kept.
            savedIds = if (toSaved) savedIds + done else savedIds - done
            pending.forEach { (id, value) ->
                if (savedOverrides[id] !== value) return@forEach // a newer action owns it
                if (id in done) value.settledAt = fetchCount else savedOverrides -= id
            }
            republishList()
            if (done.isNotEmpty()) onChanged()
            emitOutcome(
                succeeded = done.isNotEmpty(),
                failed = done.size < targets.size,
                success = if (toSaved) {
                    MessageActionEvent(MessageActionKind.SAVED, done.toList())
                } else {
                    MessageActionEvent(MessageActionKind.MOVED_TO_INBOX)
                },
            )
            // An undo for messages the list no longer held: fetch them back into view.
            if (!toSaved && done.any { it !in held }) refresh()
        }
    }

    /**
     * Deletes the conversation from the signed-in user's mailbox: `DELETE` for every
     * message of it, received and sent copies, in the inbox AND in Saved. A conversation
     * with saved and live messages shows in both views, and the delete takes both parts.
     * Ravelry has no undelete, so the screen confirms first.
     *
     * Optimistic like [saveThread]: a message whose request failed comes back.
     */
    fun deleteThread(rootId: Long, onChanged: () -> Unit = {}) {
        val thread = threadOf(rootId) ?: return
        if (!filterActive()) {
            deleteMessages(wholeConversation(thread), onChanged)
            return
        }
        // A filtered list holds the matching messages only: the delete takes them all.
        launchInSession {
            val whole = loadWholeConversation(thread) ?: return@launchInSession
            deleteMessages(whole.messages, onChanged)
        }
    }

    private fun deleteMessages(messages: List<Message>, onChanged: () -> Unit) {
        val removed = messages.filter { it.id !in deleting }
        if (removed.isEmpty()) return
        val ids = removed.mapTo(HashSet()) { it.id }
        // Only these were in the list before: a failed delete brings back no other message.
        val listed = accumulated.mapTo(HashSet()) { it.id }
        closeThreadHolding(ids)
        removed.forEach { deleting[it.id] = it }
        accumulated = accumulated.filter { it.id !in ids }
        republishList()
        val expiry = sessionExpirySignal.token()
        launchInSession {
            val done = runPerMessage(removed.map { it.id }, expiry) { apiClient.deleteMessage(it) }
            deletedIds += done
            // The latest copy of each failed message: a refresh meanwhile may have updated it.
            val failed = removed.filter { it.id !in done }.map { deleting[it.id] ?: it }
            ids.forEach { deleting -= it }
            if (failed.isNotEmpty()) {
                val held = accumulated.mapTo(HashSet()) { it.id }
                accumulated = accumulated + failed.filter { it.id in listed && it.id !in held }
                republishList()
            }
            if (done.isNotEmpty()) onChanged()
            emitOutcome(
                succeeded = done.isNotEmpty(),
                failed = failed.isNotEmpty(),
                success = MessageActionEvent(MessageActionKind.DELETED),
            )
        }
    }

    /**
     * Every held message of the conversation [thread] belongs to, in both views: the whole
     * accumulation regrouped, and the threads that share a message with [thread].
     */
    private fun wholeConversation(
        thread: MessageThread,
        pool: List<Message> = accumulated,
    ): List<Message> {
        val ids = thread.messages.mapTo(HashSet()) { it.id }
        return groupIntoThreads(pool, currentUsername)
            .filter { whole -> whole.messages.any { it.id in ids } }
            .flatMap { it.messages }
    }

    /** Whether a search or Unread only holds the list to the messages that match. */
    private fun filterActive(): Boolean = _filter.value.let { it.unreadOnly || it.query.isNotEmpty() }

    /**
     * A conversation read whole while a filter is on.
     *
     * @property messages Every message of the conversation that the load found.
     * @property savedIds The ones of them that the archived listing reported as saved.
     */
    private class WholeConversation(val messages: List<Message>, val savedIds: Set<Long>)

    /**
     * Loads [thread] without the filter: page 1 of the inbox, `sent` and `archived` listings
     * with no search and no `unread_only`, the same first pages the unfiltered list requests.
     * The messages are put with the ones held, and the conversation is grouped from them, so a
     * message the filter hid joins it. There is no request for one conversation, so a message
     * on a later page than the first is not found, as in the unfiltered list.
     *
     * Returns `null` after calling [onFailure] (a failed-action event by default) when a request
     * failed. A session expiry is
     * signalled, as everywhere else. Nothing is stored: the list keeps showing the matches.
     */
    private suspend fun loadWholeConversation(
        thread: MessageThread,
        onFailure: () -> Unit = { _actionEvents.trySend(MessageActionEvent(MessageActionKind.FAILED)) },
    ): WholeConversation? {
        val expiry = sessionExpirySignal.token()
        return try {
            val pages = coroutineScope {
                LISTED_FOLDERS.plus(MessageFolder.ARCHIVED).map { folder ->
                    async { folder to apiClient.getMessages(folder, page = 1, full = true).messages }
                }.awaitAll()
            }
            val fetched = withoutDeleted(pages.flatMap { it.second })
            val saved = pages.filter { it.first == MessageFolder.ARCHIVED }
                .flatMap { (folder, messages) -> messages.filter { isArchivedCopy(it, folder) } }
                .mapTo(HashSet()) { it.id }
            // A message deleted by an earlier action stays gone, whatever the listing says.
            val pool = (thread.messages + accumulated + fetched).distinctBy { it.id }
                .filter { it.id !in deletedIds }
            WholeConversation(wholeConversation(thread, pool), saved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpiredException) {
            AppLog.d("MessagesViewModel whole conversation: session expired")
            sessionExpirySignal.signal(expiry)
            onFailure()
            null
        } catch (e: Exception) {
            AppLog.error("MessagesViewModel could not load the whole conversation", e)
            onFailure()
            null
        }
    }

    /**
     * Marks the received messages of the conversation unread (`mark_unread` per message
     * that is read), so its dot lights again. Sent copies are left alone: their read flag
     * describes the recipient, not the signed-in user.
     *
     * An open conversation is closed first, because opening one marks it read. A mark-read
     * POST of that open that is still in flight is waited for first, so it cannot land after
     * the `mark_unread` and make the message read again. When the conversation is opened
     * again before the `mark_unread` returns, the open wins: it sends `mark_read` after the
     * `mark_unread` (see [markThreadRead]), and no "Marked unread" event is sent.
     */
    fun markThreadUnread(rootId: Long, onChanged: () -> Unit = {}) {
        val thread = threadOf(rootId) ?: return
        val targets = markableAsUnread(thread).map { it.id }.distinct()
        if (targets.isEmpty()) return
        closeThreadHolding(targets.toSet())
        val pending = targets.associateWith { PendingValue(false) }
        readOverrides += pending
        setRead(targets.toSet(), read = false)
        // Set before the launch, so an open that starts at once already waits for it.
        unmarkingIds.value += targets
        val expiry = sessionExpirySignal.token()
        launchInSession {
            val done = try {
                markingIds.first { marking -> targets.none { it in marking } }
                runPerMessage(targets, expiry) { apiClient.markMessageUnread(it) }
            } finally {
                // A cancelled job leaves the ids: [resetSession] clears them after it has
                // cancelled every job. Freeing them here would wake an open that waits for
                // them before its own cancel arrives, and it would send a `mark_read`.
                if (isActive) unmarkingIds.value -= targets.toSet()
            }
            val failed = targets.filter { it !in done }
            // An open of the conversation meanwhile took over every message: it marks
            // them read, so there is nothing to report. The skipped "Marked unread" event
            // cannot hide a failure: if that `mark_read` fails too, the messages stay
            // unread locally and on the server, so the two agree.
            val openWon = pending.all { (id, value) -> readOverrides[id] !== value }
            pending.forEach { (id, value) ->
                if (readOverrides[id] !== value) return@forEach
                if (id in done) value.settledAt = fetchCount else readOverrides -= id
            }
            // The messages were read before, and a failed request left them read.
            if (failed.isNotEmpty()) setRead(failed.toSet(), read = true)
            if (done.isNotEmpty()) onChanged()
            if (openWon) return@launchInSession
            emitOutcome(
                succeeded = done.isNotEmpty(),
                failed = failed.isNotEmpty(),
                success = MessageActionEvent(MessageActionKind.MARKED_UNREAD),
            )
        }
    }

    /**
     * The received messages of [thread] that are read, or whose mark-read POST is in flight,
     * so [markThreadUnread] has work to do.
     */
    private fun markableAsUnread(thread: MessageThread): List<Message> = thread.messages.filter {
        (it.readMessage || it.id in markingIds.value) &&
            messageDirection(it, currentUsername) == MessageDirection.INBOUND
    }

    /**
     * Whether [markThreadUnread] would do anything for [thread]: false for a conversation
     * that holds only messages the user sent, or whose received messages are already unread.
     * The menus hide the action then, instead of offering one that does nothing.
     */
    fun canMarkUnread(thread: MessageThread): Boolean = markableAsUnread(thread).isNotEmpty()

    /**
     * Whether [thread] is a saved conversation: every message of it is in the Saved view.
     * Decides between "Save" and "Move to inbox" in its menus, also for a conversation that
     * is open while the list shows the other view.
     */
    fun isSaved(thread: MessageThread): Boolean =
        thread.messages.isNotEmpty() && thread.messages.all { it.id in shownSaved }

    /**
     * Whether Save (or Move to inbox) would do anything for [thread]: false for a
     * conversation that holds only messages the user sent, since only received messages are
     * filed (see [fileThread]). The menus hide the action then.
     */
    fun canToggleSaved(thread: MessageThread): Boolean = thread.messages.any { !isOutbound(it) }

    /**
     * The message that Report refers to for [thread]: its newest received message, or
     * `null` for a conversation with only sent messages. The menus hide Report then.
     */
    fun reportableMessage(thread: MessageThread): Message? =
        latestReceivedMessage(thread, currentUsername)

    private fun isOutbound(message: Message): Boolean =
        messageDirection(message, currentUsername) == MessageDirection.OUTBOUND

    private fun setRead(ids: Set<Long>, read: Boolean) {
        accumulated = accumulated.map { if (it.id in ids) it.copy(readMessage = read) else it }
        republishList()
    }

    /**
     * The conversation an action names: the open one first, since its view may not be the
     * one the list shows, then the listed ones. When neither holds it, nothing is sent and a
     * [MessageActionKind.FAILED] event tells the user, instead of a tap that does nothing.
     */
    private fun threadOf(rootId: Long): MessageThread? {
        val listed = (_state.value as? MessagesState.Loaded)?.threads.orEmpty()
        val thread = _openThread.value?.thread?.takeIf { it.matchesRoot(rootId) }
            ?: listed.firstOrNull { it.rootId == rootId }
            ?: listed.firstOrNull { it.matchesRoot(rootId) }
        if (thread == null) {
            AppLog.d("MessagesViewModel action on $rootId — no such thread")
            _actionEvents.trySend(MessageActionEvent(MessageActionKind.FAILED))
        }
        return thread
    }

    /** Closes the open conversation when it holds one of [ids], since its rows are moving. */
    private fun closeThreadHolding(ids: Set<Long>) {
        if (_openThread.value?.thread?.messages?.any { it.id in ids } == true) closeThread()
    }

    /** Launches [block] as work of this session, which [resetSession] cancels. */
    private fun launchInSession(block: suspend CoroutineScope.() -> Unit): Job {
        val job = scope.launch(block = block)
        sessionJobs += job
        job.invokeOnCompletion { sessionJobs -= job }
        return job
    }

    private fun emitOutcome(succeeded: Boolean, failed: Boolean, success: MessageActionEvent) {
        _actionEvents.trySend(
            when {
                !failed -> success
                succeeded -> MessageActionEvent(MessageActionKind.PARTIALLY_FAILED)
                else -> MessageActionEvent(MessageActionKind.FAILED)
            },
        )
    }

    /**
     * Runs [call] for every id, at most [FAN_OUT_CONCURRENCY] at once, and returns the ids that
     * succeeded. A failure of one never stops the others, except a 429: the ids that have not
     * started yet are then not sent. Session expiry is signalled once and counts as a
     * failure for the ids it hit.
     */
    private suspend fun runPerMessage(
        ids: List<Long>,
        expiry: SessionExpirySignal.Token,
        call: suspend (Long) -> Unit,
    ): Set<Long> = coroutineScope {
        val permits = Semaphore(FAN_OUT_CONCURRENCY)
        // Set by the first 429: the ids that have not started yet are not sent (they count as
        // failed, like any other failure), so a rate limit ends the pass.
        val rateLimited = MutableStateFlow(false)
        ids.map { id ->
            async {
                permits.withPermit {
                    if (rateLimited.value) return@withPermit null
                    try {
                        call(id)
                        id
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: SessionExpiredException) {
                        AppLog.d("MessagesViewModel action session expired")
                        sessionExpirySignal.signal(expiry)
                        null
                    } catch (e: RateLimitedException) {
                        AppLog.d("MessagesViewModel action rate limited")
                        rateLimited.value = true
                        null
                    } catch (e: Exception) {
                        AppLog.error("message action failed", e)
                        null
                    }
                }
            }
        }.awaitAll().filterNotNull().toSet()
    }

    /** Returns to the conversation list. In-flight mark-read work continues — see [openThread]. */
    fun closeThread() {
        _openThread.value = null
    }

    /**
     * POSTs `mark_read` for each unread INBOUND message in [thread], then updates local
     * state and finally invokes [onMarkedRead].
     *
     * INBOUND ONLY, and unread only. An outbound message's [Message.readMessage] describes
     * whether the *recipient* read it — flipping that would be a lie about someone else's
     * mailbox — and [MessageDirection.UNKNOWN] messages are excluded because their
     * direction is a genuine unknown rather than a default. Already-read messages are
     * skipped so re-opening a conversation is free.
     *
     * Sequential rather than parallel: a thread holds a handful of messages, so there is
     * nothing to win, and a serial loop keeps the "every POST has returned" guarantee
     * [onMarkedRead] depends on trivially true.
     *
     * A failure NEVER wedges the screen: each POST is caught individually, whatever
     * succeeded is still applied locally, and the thread stays open and readable. The
     * unmarked messages simply stay unread and get another chance next time.
     *
     * Opening the conversation is newer than a Mark unread of it, so the Mark unread
     * overrides of the messages it marks are dropped first: else [applyLocalRead] and the
     * next fetch would keep them unread while the server says read. A `mark_unread` POST of
     * them that is still in flight is then waited for, so `mark_read` reaches the server
     * last. The wait comes before the ids join [markingIds], which [markThreadUnread] waits
     * on, so the two never wait for each other.
     */
    private suspend fun markThreadRead(
        thread: MessageThread,
        onMarkedRead: () -> Unit,
        expiry: SessionExpirySignal.Token,
    ) {
        val unread = thread.messages.filter {
            !it.readMessage && messageDirection(it, currentUsername) == MessageDirection.INBOUND
        }
        if (unread.isEmpty()) return
        val unreadIds = unread.mapTo(HashSet()) { it.id }
        readOverrides -= unreadIds
        unmarkingIds.first { unmarking -> unreadIds.none { it in unmarking } }
        // [unread] is from before the wait. When the `mark_unread` failed, these messages
        // are read again and the `mark_read` below is redundant, but it does no harm.
        val unreadInbound = unread.filter { it.id !in markingIds.value }
        if (unreadInbound.isEmpty()) return
        markingIds.value += unreadInbound.map { it.id }

        val marked = mutableSetOf<Long>()
        try {
            for (message in unreadInbound) {
                try {
                    apiClient.markMessageRead(message.id)
                    marked += message.id
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SessionExpiredException) {
                    // Signalled, never swallowed — and the loop stops, since every remaining
                    // POST would fail the same way.
                    AppLog.d("MessagesViewModel mark-read session expired")
                    // A request that outlives logout must not log out the next session.
                    sessionExpirySignal.signal(expiry)
                    break
                } catch (e: Exception) {
                    AppLog.error("mark-read failed for message ${message.id}", e)
                }
            }
        } finally {
            markingIds.value -= unreadInbound.mapTo(HashSet()) { it.id }
        }
        if (marked.isEmpty()) return

        applyLocalRead(marked)
        AppLog.d("marked ${marked.size} message(s) read in thread ${thread.rootId}")
        // Strictly after the loop above: see the race note on [openThread]'s onMarkedRead.
        onMarkedRead()
    }

    /**
     * Flips [Message.readMessage] on [ids] in [accumulated] and republishes both the list
     * and the open thread from one regrouping, so the row's dot and the thread agree.
     */
    private fun applyLocalRead(ids: Set<Long>) {
        // A message the user marked unread while the POSTs ran stays unread.
        val read = ids.filter { readOverrides[it]?.value != false }.toSet()
        accumulated = accumulated.map {
            if (it.id in read) it.copy(readMessage = true) else it
        }
        republish()
    }

    /**
     * Fetches the full shape for every message in the open thread that has no body, and
     * merges the bodies in.
     *
     * ## The cost, and why this is where it is paid
     *
     * `getMessages(full = true)` already asks for bodies inline (`output_format=full`), so
     * on the common path nothing is missing. This is the FALLBACK for a message that still
     * arrives body-less: [RavelryApiClient.getMessage] always returns the full shape.
     *
     * It costs up to one extra GET per message in the opened thread — and ZERO when the
     * list already carried bodies, because only body-less messages are fetched. That is
     * why the backfill lives on thread-open and not on the list: doing it there would cost
     * an extra request per *conversation in the mailbox*, on every page and every
     * pull-to-refresh, to fill a one-line preview (see this class's KDoc for why that was
     * rejected). Here it is bounded by one conversation the user explicitly asked to read,
     * a handful of messages, once per open — and it keeps the detail screen
     * correct whatever the list shape delivers.
     *
     * Fetched in parallel, unlike the mark-read loop: nothing sequences after this, and a
     * user staring at a blank body is waiting on the slowest one.
     *
     * MERGES ONLY THE BODY FIELDS, rather than replacing the message wholesale. This runs
     * as a separate job from mark-read, so the two overlap and the server's copy of
     * `read_message` may or may not reflect the mark-read yet; taking the fetched message
     * whole could resurrect the unread dot this open just cleared. Merging only the body
     * fields keeps that stale `read_message` out.
     */
    private suspend fun backfillBodies(rootId: Long, expiry: SessionExpirySignal.Token) {
        val open = _openThread.value?.takeIf { it.thread.rootId == rootId } ?: return
        val missing = open.thread.messages.filter { it.contentHtml.isNullOrBlank() }
        if (missing.isEmpty()) {
            updateOpen(rootId) { it.copy(loadingBodies = false) }
            return
        }
        // Ids another backfill already fetches are left to it: it ends the spinner of
        // whichever conversation is open when it finishes.
        val toFetch = missing.filter { it.id !in fetchingBodyIds }
        if (toFetch.isEmpty()) return
        val fetchIds = toFetch.mapTo(HashSet()) { it.id }
        fetchingBodyIds += fetchIds
        try {
            val fetched = coroutineScope {
                val permits = Semaphore(FAN_OUT_CONCURRENCY)
                toFetch.map { async { permits.withPermit { apiClient.getMessage(it.id) } } }.awaitAll()
            }.associateBy { it.id }
            accumulated = accumulated.map { existing ->
                val full = fetched[existing.id] ?: return@map existing
                existing.copy(
                    contentHtml = full.contentHtml ?: existing.contentHtml,
                    // The document goes with the text it was parsed from.
                    parsedBody = if (full.contentHtml != null) full.parsedBody else existing.parsedBody,
                    folderName = full.folderName ?: existing.folderName,
                )
            }
            PerfLog.event("messages.openThread.bodies-end ${fetched.size}")
            republish()
            // The open conversation may have been re-rooted by a refresh meanwhile, so it
            // is found by its ids and not by the root this backfill started with. It keeps
            // loading while bodies fetched by another backfill are still missing: the
            // `finally` below settles the spinner.
            updateOpenHolding(fetchIds) { it.copy(bodyError = null) }
            AppLog.d("backfilled ${fetched.size} message body/bodies in thread $rootId")
        } catch (e: SessionExpiredException) {
            AppLog.d("MessagesViewModel body backfill session expired")
            sessionExpirySignal.signal(expiry)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The thread stays open with whatever bodies it had: a failed backfill is a
            // partially-blank conversation, never a dead screen.
            AppLog.error("MessagesViewModel body backfill failed", e)
            updateOpenHolding(fetchIds) {
                it.copy(bodyError = e.message ?: "Couldn't load messages")
            }
        } finally {
            fetchingBodyIds -= fetchIds
            // Success, failure and cancellation all end here. The spinner stays on only
            // while another backfill still fetches a body this conversation lacks.
            updateOpenHolding(fetchIds) { current ->
                current.copy(
                    loadingBodies = current.thread.messages.any {
                        it.contentHtml.isNullOrBlank() && it.id in fetchingBodyIds
                    },
                )
            }
        }
    }

    /**
     * Re-emits the list and the open thread from the current [accumulated], via a single
     * [visibleThreads] pass so the two can never disagree.
     *
     * The list is only rewritten while it is [MessagesState.Loaded] — a regroup must not
     * turn an error or a first-load spinner into content behind the user's back — but the
     * open thread is updated either way, since it is showing regardless of what the list
     * behind it is doing.
     */
    private fun republish() {
        val regrouped = visibleThreads()
        (_state.value as? MessagesState.Loaded)?.let {
            _state.value = it.copy(threads = regrouped, view = view)
        }
        _openThread.value?.let { open ->
            // A regroup can give the open conversation a new rootId: a newly fetched older
            // message with the same counterpart and subject merges in and becomes the root.
            // Then follow it by its messages, as [followOpenThread] does.
            val ids = open.thread.messages.mapTo(HashSet()) { it.id }
            val refreshed = regrouped.firstOrNull { it.rootId == open.thread.rootId }
                ?: regrouped.firstOrNull { thread -> thread.messages.any { it.id in ids } }
                ?: return
            _openThread.value = open.copy(thread = refreshed)
        }
    }

    /** Applies [transform] to the open thread, but only while it holds a message in [ids]. */
    private fun updateOpenHolding(ids: Set<Long>, transform: (OpenThreadState) -> OpenThreadState) {
        val open = _openThread.value ?: return
        if (open.thread.messages.none { it.id in ids }) return
        _openThread.value = transform(open)
    }

    /** Applies [transform] to the open thread, but only while [rootId] is still the open one. */
    private fun updateOpen(rootId: Long, transform: (OpenThreadState) -> OpenThreadState) {
        val open = _openThread.value ?: return
        if (open.thread.rootId != rootId) return
        _openThread.value = transform(open)
    }

    /**
     * Debounced recipient search for the new-message composer (issue #374).
     *
     * Cancelling the previous job IS the debounce: each keystroke starts a coroutine that
     * sleeps [RECIPIENT_SEARCH_DEBOUNCE_MS] before calling out, and the next keystroke kills
     * it while it is still sleeping. That also removes the out-of-order problem a plain
     * throttle leaves behind — a cancelled job cannot publish a stale result over a newer
     * one, because there is only ever one job alive.
     *
     * Queries shorter than [MIN_RECIPIENT_QUERY_LENGTH] never reach the network and reset
     * the picker to [RecipientSearchState.Idle]: a one-letter global search matches
     * thousands of people and answers nothing.
     *
     * @param query Raw text from the "To" field; trimmed here so the caller need not.
     */
    fun searchRecipients(query: String) {
        searchJob?.cancel()
        val term = query.trim()
        if (term.length < MIN_RECIPIENT_QUERY_LENGTH) {
            _recipientSearch.value = RecipientSearchState.Idle
            return
        }
        // Set BEFORE the delay, not inside the job after it: the spinner should appear on
        // the keystroke, not 300ms later, or the picker looks inert while it waits.
        _recipientSearch.value = RecipientSearchState.Searching
        val expiry = sessionExpirySignal.token()
        searchJob = scope.launch {
            delay(RECIPIENT_SEARCH_DEBOUNCE_MS)
            _recipientSearch.value = try {
                val users = apiClient.searchUsers(term)
                AppLog.d("MessagesViewModel recipient search '$term' -> ${users.size}")
                RecipientSearchState.Results(users)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                AppLog.d("MessagesViewModel recipient search session expired")
                sessionExpirySignal.signal(expiry)
                RecipientSearchState.Idle
            } catch (e: Exception) {
                AppLog.error("MessagesViewModel recipient search failed", e)
                RecipientSearchState.Error("Couldn't search for people. Check your connection.")
            }
        }
    }

    /**
     * Sends a NEW private message, starting a conversation (issue #374).
     *
     * Goes through `create.json`. [sendReply] is what every answer to an existing message
     * must use instead — see its KDoc, and
     * [com.myhobbyislearning.fibersocial.feed.RavelryApiClient.replyToMessage].
     *
     * @param recipientUsername The COMMITTED recipient's handle, from a picker selection.
     *   The composer never passes raw free text: a mistyped username fails server-side with
     *   an error that reads like a general failure.
     * @param subject Subject line, user-authored.
     * @param content Message body, user-authored.
     */
    fun sendNewMessage(recipientUsername: Username, subject: String, content: String) {
        if (_sendState.value is SendMessageState.Sending) return
        val to = Username(recipientUsername.value.trim())
        val trimmedSubject = subject.trim()
        val trimmedContent = content.trim()
        val problem = when {
            to.value.isEmpty() -> "Choose who this message is going to."
            else -> validationProblem(trimmedSubject, trimmedContent)
        }
        if (problem != null) {
            _sendState.value = SendMessageState.Error(problem)
            return
        }
        _sendState.value = SendMessageState.Sending
        val expiry = sessionExpirySignal.token()
        launchInSession {
            runSend(parentId = null, fallbackCounterpart = RavelryUser(username = to), expiry = expiry) {
                apiClient.sendMessage(to, trimmedSubject, trimmedContent)
            }
        }
    }

    /**
     * Replies within the conversation rooted at [rootId] (issue #374).
     *
     * ## Always `reply.json`, and never `create.json`
     *
     * This calls [com.myhobbyislearning.fibersocial.feed.RavelryApiClient.replyToMessage] and
     * nothing else. `reply.json` is the only endpoint that sets `parent_message_id`, and that
     * pointer is the entire basis of [groupIntoThreads]. A reply routed through `create.json`
     * delivers, shows the right subject, and looks correct everywhere — until the list is
     * regrouped and the conversation has silently split in two, unfixably, because messages
     * cannot be edited. There is deliberately NO fallback to [sendNewMessage] on any path
     * here, including the one below where a reply is impossible.
     *
     * ## Which message it replies TO
     *
     * The newest INBOUND message. Ravelry requires the signed-in user to be the recipient of
     * the message being replied to — replying to one's own sent message is rejected — so an
     * arbitrary "last message in the thread" would 4xx exactly when the user's own message is
     * the newest, which is most of the time right after sending one.
     *
     * A thread with NO inbound message at all (the user opened it and nobody has answered)
     * therefore has nothing to reply to, and this reports that rather than falling back to
     * `create.json`. Following up on your own unanswered message is a genuine Ravelry
     * limitation, not something we can work around without fragmenting the thread.
     *
     * The subject comes from [replySubject] over the thread's ROOT subject, so it cannot
     * accrete `Re:` prefixes.
     *
     * @param rootId [MessageThread.rootId] of the conversation being replied to, or an
     *   earlier rootId of it (see [matchesRoot]).
     * @param content Reply body, user-authored.
     */
    fun sendReply(rootId: Long, content: String) {
        if (_sendState.value is SendMessageState.Sending) return
        // Prefer the open thread: a reply is sent from inside one, and it is the copy that
        // is guaranteed current even if a refresh dropped the row from the list underneath.
        // matchesRoot, not rootId equality: a regroup while the composer is open can give
        // the conversation an older root (an older message on the next page joins it).
        val listed = (_state.value as? MessagesState.Loaded)?.threads.orEmpty()
        val thread = _openThread.value?.thread?.takeIf { it.matchesRoot(rootId) }
            ?: listed.firstOrNull { it.rootId == rootId }
            ?: listed.firstOrNull { it.matchesRoot(rootId) }
        if (thread == null) {
            AppLog.d("MessagesViewModel.sendReply($rootId) — no such thread")
            _sendState.value = SendMessageState.Error("That conversation is no longer open.")
            return
        }
        val trimmedContent = content.trim()
        val problem = validationProblem(subject = replySubject(thread.subject), content = trimmedContent)
        if (problem != null) {
            _sendState.value = SendMessageState.Error(problem)
            return
        }
        if (filterActive()) {
            // The thread holds the matches only: the newest inbound message of the whole
            // conversation is the one to reply to.
            _sendState.value = SendMessageState.Sending
            launchInSession {
                val whole = loadWholeConversation(thread) {
                    _sendState.value = SendMessageState.Error("Couldn't load the conversation. Try again.")
                } ?: return@launchInSession
                sendReplyTo(thread, whole.messages, trimmedContent)
            }
            return
        }
        sendReplyTo(thread, thread.messages, trimmedContent)
    }

    /** Sends the reply to the newest inbound message of [messages], or reports there is none. */
    private fun sendReplyTo(thread: MessageThread, messages: List<Message>, trimmedContent: String) {
        val target = messages.lastOrNull {
            messageDirection(it, currentUsername) == MessageDirection.INBOUND
        }
        if (target == null) {
            // "the other person" rather than "they": the sentence below reads
            // "once <name> writes back", which needs a singular noun phrase.
            val name = thread.counterpart?.username?.takeIf { it.value.isNotBlank() }
                ?: "the other person"
            _sendState.value = SendMessageState.Error(
                "Ravelry only lets you reply to a message someone sent you, and this " +
                    "conversation has none yet — you can reply once $name writes back.",
            )
            return
        }
        _sendState.value = SendMessageState.Sending
        val expiry = sessionExpirySignal.token()
        launchInSession {
            runSend(parentId = target.id, fallbackCounterpart = thread.counterpart, expiry = expiry) {
                apiClient.replyToMessage(target.id, replySubject(thread.subject), trimmedContent)
            }
        }
    }

    /**
     * Clears a finished send and the recipient picker when the composer opens or closes.
     * No-op mid-send: an in-flight result still needs somewhere to land.
     */
    fun resetCompose() {
        searchJob?.cancel()
        _recipientSearch.value = RecipientSearchState.Idle
        if (_sendState.value !is SendMessageState.Sending) _sendState.value = SendMessageState.Idle
    }

    /** Resets [sendState] from [SendMessageState.Sent] once the UI has navigated away. */
    fun acknowledgeSent() {
        if (_sendState.value is SendMessageState.Sent) _sendState.value = SendMessageState.Idle
    }

    /** Blank-field validation, shared by [sendNewMessage] and [sendReply]. `null` means valid. */
    private fun validationProblem(subject: String, content: String): String? = when {
        subject.isEmpty() -> "Add a subject before sending."
        content.isEmpty() -> "Write a message before sending."
        else -> null
    }

    /**
     * Runs [call], files the result into [accumulated], and translates every failure.
     *
     * ## The sent message reaches the screen WITHOUT a refetch
     *
     * The created message is appended to [accumulated] and everything is regrouped, so the
     * open thread and the list row behind it update from the same pass — the same mechanism
     * mark-read and the body backfill use, and the reason this lives on this class at all.
     * A blind refresh instead would re-request every page, throw away the accumulation,
     * and still be racing Ravelry's own indexing for a message sent milliseconds earlier.
     *
     * ## A 403 IS NOT A SESSION EXPIRY (issue #82)
     *
     * [ForbiddenException] is caught ahead of the generic arm and turned into an ordinary
     * composer error carrying the client's own both-causes copy. It NEVER signals
     * [sessionExpired], so it can never log the user out. Its two causes — the recipient (or
     * sender) having messaging disabled, and a token minted before `message-write` joined
     * `SCOPE` — are indistinguishable by status code; see
     * [com.myhobbyislearning.fibersocial.feed.RavelryApiClient] for the full analysis and
     * `NewMessageScreen` for why we show copy naming both rather than probing to tell them
     * apart.
     */
    private suspend fun runSend(
        parentId: Long?,
        fallbackCounterpart: RavelryUser?,
        expiry: SessionExpirySignal.Token,
        call: suspend () -> Message,
    ) {
        _sendState.value = try {
            val created = call()
            val sent = normalizeSent(created, parentId, fallbackCounterpart)
            accumulated = accumulated + sent
            republish()
            // A response without the body (Ravelry's `content` is write-only) would show an
            // empty bubble until the next refresh, so fetch it for the open conversation.
            val open = _openThread.value
            if (sent.contentHtml.isNullOrBlank() && open != null && open.thread.messages.any { it.id == sent.id }) {
                val rootId = open.thread.rootId
                // Raised here and lowered by the backfill, so the empty bubble shows the
                // loading notice and not just a blank.
                updateOpen(rootId) { it.copy(loadingBodies = true) }
                launchInSession { backfillBodies(rootId, expiry) }
            }
            AppLog.d("MessagesViewModel sent message ${sent.id} parent=${sent.parentMessageId}")
            SendMessageState.Sent(sent)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpiredException) {
            // The genuine expiry, and the only failure here that logs anyone out.
            AppLog.d("MessagesViewModel send session expired")
            sessionExpirySignal.signal(expiry)
            SendMessageState.Idle
        } catch (e: ForbiddenException) {
            AppLog.error("MessagesViewModel send forbidden", e)
            SendMessageState.Error(
                message = e.message ?: "Ravelry wouldn't deliver this message.",
                messagingBlocked = true,
            )
        } catch (e: Exception) {
            AppLog.error("MessagesViewModel send failed", e)
            SendMessageState.Error(e.message ?: "Couldn't send your message.")
        }
    }

    /**
     * Fills in what Ravelry's create/reply response may leave out, so the message groups and
     * renders correctly the instant it is appended.
     *
     * Every field here is a REPAIR, never an override — a value Ravelry supplied always
     * wins, and the next refresh replaces all of this with the server's own copy:
     *
     *  - A null `sender` would make [messageDirection] report [MessageDirection.UNKNOWN],
     *    which the detail screen renders as *received* — attributing the user's own words to
     *    the other party.
     *  - A null `recipient` on a new conversation would leave the thread with no counterpart,
     *    so the list row would render "(unknown user)" for someone the user just picked by name.
     *  - An absent or unparseable `sent_at` sorts the thread LAST (see [ravelryTimestamp]).
     *  - A null `parent_message_id` on a reply would root it as its own thread locally, which
     *    is the fragmented-conversation symptom [sendReply] exists to prevent — here it
     *    would be a purely local illusion, but an alarming one.
     */
    private fun normalizeSent(
        sent: Message,
        parentId: Long?,
        fallbackCounterpart: RavelryUser?,
    ): Message = sent.copy(
        sender = sent.sender ?: currentUsername.takeIf { it.value.isNotBlank() }?.let { RavelryUser(it) },
        recipient = sent.recipient ?: fallbackCounterpart,
        sentAt = sent.sentAt ?: Instant.fromEpochSeconds(now() / 1000),
        parentMessageId = sent.parentMessageId ?: parentId,
    )

    private fun hasMoreForView(): Boolean {
        val more = if (view == MessageListView.SAVED) {
            // Nothing to page until the first Saved page is in.
            savedLoaded && (savedCursor.hasMore || savedSentCursor.hasMore)
        } else {
            cursors.values.any { it.hasMore }
        }
        return !pagingBlocked && more
    }

    /** The messages in the Saved view, as [visibleThreads] last split them. See [savedSide]. */
    private var shownSaved: Set<Long> = emptySet()

    /**
     * The conversations of the current [view]. The whole accumulation is grouped once, and
     * [savedSide] splits it. A conversation with messages on both sides shows on each side
     * with the messages of that side, grouped again alone.
     */
    private fun visibleThreads(): List<MessageThread> {
        val whole = groupIntoThreads(accumulated, currentUsername)
        shownSaved = savedSide(whole)
        val wantSaved = view == MessageListView.SAVED
        // Unread only never shows a sent copy in the inbox view; those fetched for Saved stay out.
        val hidden = if (wantSaved) emptySet() else savedSentIds
        return whole.flatMap { thread ->
            val part = thread.messages.filter { (it.id in shownSaved) == wantSaved && it.id !in hidden }
            when (part.size) {
                0 -> emptyList()
                thread.messages.size -> listOf(thread)
                else -> groupIntoThreads(part, currentUsername)
            }
        }.sortedWith(THREAD_ORDER)
    }

    /**
     * The ids of the messages the Saved view shows, from the conversations [whole] (the
     * accumulation grouped over both views). A received message is there when it is saved
     * ([isSavedId]). A sent copy cannot be saved on Ravelry (see [fileThread]), so it
     * follows its conversation: it is there when the conversation has received messages
     * and all of them are saved.
     */
    private fun savedSide(whole: List<MessageThread>): Set<Long> {
        val ids = HashSet<Long>()
        whole.forEach { thread ->
            val received = thread.messages.filterNot { isOutbound(it) }
            val allSaved = received.isNotEmpty() && received.all { isSavedId(it.id) }
            thread.messages.forEach { m ->
                val saved = if (isOutbound(m)) allSaved || isSavedId(m.id) else isSavedId(m.id)
                if (saved) ids += m.id
            }
        }
        return ids
    }

    private fun loadedState(): MessagesState.Loaded = MessagesState.Loaded(
        threads = visibleThreads(),
        view = view,
        hasMore = hasMoreForView(),
        loadingMore = false,
        refreshing = false,
    )

    /**
     * Unread only lists the inbox's unread messages grouped into conversations, so `sent` has
     * no page to fetch then (a sent copy is never unread).
     */
    private fun freshCursors(): Map<MessageFolder, FolderCursor> {
        val unreadOnly = _filter.value.unreadOnly
        return LISTED_FOLDERS.associateWith { FolderCursor(hasMore = !unreadOnly || it == MessageFolder.INBOX) }
    }
}
