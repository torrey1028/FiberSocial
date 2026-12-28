package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.models.sameUsername

/**
 * Client-side conversation threading for Ravelry PMs (issue #368, epic #365).
 *
 * Ravelry has no conversation object, no thread id, and no thread endpoint — the inbox is
 * FLAT. The only link between a reply and what it replies to is [Message.parentMessageId].
 * Every "thread" this file produces is our construct, not Ravelry's, reconstructed from
 * whatever messages the caller happened to fetch.
 *
 * ## Cross-folder merge: [groupIntoThreads] takes a PRE-MERGED list
 *
 * A real conversation spans `inbox` and `sent` (and `archived`), but Ravelry serves those
 * as three separate `folder=` calls. **The caller concatenates them and passes one list**;
 * this function knows nothing about folders and never fetches. Rationale:
 *
 * - Paging, retry, and partial failure are the caller's problem already — if the `sent`
 *   fetch fails, only the caller can decide whether to show inbox-only threads or an
 *   error, and a folder-aware grouper would have to invent that policy.
 * - It keeps this file pure and trivially testable: a list in, a list out, no network.
 * - Grouping is idempotent and order-independent, so a caller may regroup a growing
 *   accumulated list as more pages arrive without special-casing anything.
 *
 * Consequence for #370 (the conversation list screen): the screen must fetch at least
 * `inbox` + `sent` and concatenate before calling this, or every conversation will look
 * one-sided. Duplicates (the same [Message.id] arriving from two folders) are collapsed
 * here by id, so concatenating overlapping pages is safe.
 *
 * ## Identity is by USERNAME, not id
 *
 * [Message.sender]/[Message.recipient] are `RavelryUser?`, and [RavelryUser] carries no
 * `id` — only [RavelryUser.username]. So the signed-in user and the counterpart are both
 * identified by username, compared case-insensitively (Ravelry usernames are
 * case-preserving but not case-distinct). Either party can also be `null` on a given
 * message (system notices, deleted accounts); that is handled as "unknown", never as a
 * crash and never as a guess.
 */

/** How far [groupIntoThreads] will walk a `parentMessageId` chain before giving up. */
private const val MAX_PARENT_WALK_DEPTH = 64

/**
 * Which way a message travelled, relative to the signed-in user.
 *
 * [UNKNOWN] is a real, expected state — a message whose sender is absent and whose
 * recipient isn't us tells us nothing, and inventing a direction there would invent an
 * unread dot. It is treated as neither inbound nor outbound.
 *
 * PUBLIC because two callers outside this file need exactly the classification the
 * unread rule already depends on, and a second implementation of it would be free to
 * drift: the conversation detail screen (#371) styles sent messages differently from
 * received ones, and its mark-read pass must POST for INBOUND messages only. Marking an
 * outbound message read would be meaningless (its `read_message` describes whether the
 * *recipient* read it), and marking an [UNKNOWN] one would be a guess.
 */
enum class MessageDirection { INBOUND, OUTBOUND, UNKNOWN }

/**
 * One reconstructed conversation.
 *
 * @property rootId Stable thread identity: the [Message.id] of the chain's root. For an
 *   orphaned reply (parent not in the supplied list) this is the reply's own id, unless it
 *   joins an older thread by subject, which then keeps its own root — see
 *   [groupIntoThreads].
 * @property messages The thread's messages, oldest → newest. Never empty.
 * @property subject The ROOT's subject, not the newest message's — replies accrete `Re:`
 *   prefixes and the leaf subject is not what the conversation is called. Falls back to
 *   the oldest non-blank subject in the thread when the root's own subject is blank.
 * @property counterpart The other participant — whichever of sender/recipient is not the
 *   signed-in user. `null` when no message in the thread names anyone else (both parties
 *   absent, or a self-addressed message).
 * @property lastActivityAt Epoch millis of the newest message whose `sent_at` parsed, or
 *   `null` when NO message in the thread carried a parseable timestamp. Deliberately
 *   nullable rather than defaulting to `0L`: an unparseable timestamp is unknown, and
 *   `0L` would silently sort a live conversation to 1970. This mirrors `resolveGroupDots`,
 *   which shows nothing for a group whose activity is unknown rather than guessing.
 * @property hasUnread Whether any INBOUND message in the thread is unread. An outbound
 *   message's [Message.readMessage] describes whether the *recipient* read it, which is
 *   not our unread and never lights our dot.
 */
data class MessageThread(
    val rootId: Long,
    val messages: List<Message>,
    val subject: String,
    val counterpart: RavelryUser?,
    val lastActivityAt: Long?,
    val hasUnread: Boolean,
)

/**
 * Reconstructs conversations from a flat, pre-merged list of [messages].
 *
 * Each message is walked up its [Message.parentMessageId] chain to a root, bucketed by
 * that root's id, and each bucket ordered oldest → newest. Threads come back
 * newest-activity-first.
 *
 * Then a thread whose root is a reply (a parent pointer the chain could not follow, or a
 * `Re:` subject) joins the conversation before it with the same counterpart and the same
 * subject without `Re:` prefixes. Two starts (no parent pointer, no `Re:`) with one person
 * under one subject stay separate. See [mergeSameConversation] for why the chain alone
 * splits conversations, the full rule and which rootId the merged thread keeps.
 *
 * Three defensive rules, each of which is routine rather than exotic:
 *
 * - **Orphaned parent → the message becomes its own root.** A page will regularly contain
 *   a reply whose parent is older than the page, archived, deleted, or a copy in the other
 *   person's mailbox. Such a message roots its own thread; it is never dropped. It then
 *   joins its conversation by the subject rule above when one is in the list. The alternative —
 *   fetching missing parents — is an unbounded fetch chain for a cosmetic gain, so it is
 *   deliberately not done.
 * - **Cycles and self-parenting terminate.** A malformed chain (`a → b → a`, or `a → a`)
 *   is abandoned as soon as an id repeats, and the message is treated as its own root.
 *   Chains deeper than [MAX_PARENT_WALK_DEPTH] are treated the same way. Grouping is
 *   O(n · depth) and cannot hang.
 * - **Duplicate ids collapse.** The same message arriving from two folders (or two
 *   overlapping pages) is de-duplicated by [Message.id], first occurrence winning. One
 *   exception: if the first copy has no body and a later copy has one, only `contentHtml`
 *   and `folderName` come from the later copy (issue #382).
 *
 * Ordering within a thread is by parsed `sent_at` ascending, tie-broken by [Message.id].
 * Messages with an unparseable or absent `sent_at` sort LAST (by id) rather than to the
 * epoch — again, unknown is not "oldest possible". They also do not contribute to
 * [MessageThread.lastActivityAt].
 *
 * @param messages inbox + sent (+ archived) concatenated by the caller. Order irrelevant.
 * @param currentUsername the signed-in user's [RavelryUser.username]; compared
 *   case-insensitively. A blank value simply makes every message look inbound, which is
 *   the safe direction to be wrong in (it can over-report unread, never under-report).
 */
fun groupIntoThreads(messages: List<Message>, currentUsername: Username): List<MessageThread> {
    if (messages.isEmpty()) return emptyList()

    val byId = LinkedHashMap<Long, Message>(messages.size)
    for (message in messages) {
        val kept = byId[message.id]
        // The first copy wins (issue #382). The same id can arrive without a body and again
        // with one, for example a page whose body was missing and a later overlapping page.
        // Then only the body fields come from the later copy, as `backfillBodies` does: the
        // first copy keeps its other state, such as a local `readMessage`, which the
        // server's copy may not show yet.
        if (kept == null) {
            byId[message.id] = message
        } else if (kept.contentHtml.isNullOrBlank() && !message.contentHtml.isNullOrBlank()) {
            byId[message.id] = kept.copy(
                contentHtml = message.contentHtml,
                parsedBody = message.parsedBody,
                folderName = message.folderName ?: kept.folderName,
            )
        }
    }

    val roots = LinkedHashMap<Long, Message>()
    val buckets = LinkedHashMap<Long, MutableList<Message>>()
    for (message in byId.values) {
        val root = rootOf(message, byId)
        roots[root.id] = root
        buckets.getOrPut(root.id) { mutableListOf() } += message
    }

    val chainThreads = buckets.map { (rootId, bucket) ->
        buildThread(roots.getValue(rootId), bucket, currentUsername)
    }

    return mergeSameConversation(chainThreads, roots, currentUsername).sortedWith(THREAD_ORDER)
}

/**
 * The order of [groupIntoThreads]: newest activity first. Threads whose activity is entirely
 * unknown sink to the bottom rather than pretending to be from 1970. rootId breaks ties so
 * the order is stable across regroupings of the same data.
 */
internal val THREAD_ORDER: Comparator<MessageThread> =
    compareByDescending<MessageThread, Long?>(nullsFirst()) { it.lastActivityAt }
        .thenByDescending { it.rootId }

/**
 * Leading reply prefixes: `Re:`, `RE:`, `re[2]:`, `Re(3):`, repeated any number of times,
 * with any whitespace around them.
 */
private val REPLY_PREFIX = Regex("""^\s*(?:re\s*(?:\[\d+\]|\(\d+\))?\s*:\s*)+""", RegexOption.IGNORE_CASE)

/**
 * The subject without its reply prefixes, trimmed and lower-cased, so "Re: Re: Hello!"
 * and "hello!" give the same key. Internal for tests.
 */
internal fun normalizedSubject(subject: String): String =
    subject.replace(REPLY_PREFIX, "").trim().lowercase()

/**
 * Merges the parent-chain threads that are one conversation split by a broken chain (the
 * second pass of [groupIntoThreads]).
 *
 * ## Why the parent chain alone is not sufficient
 *
 * Ravelry gives each mailbox its own copy of a message, with its own id. Its `reply.json`
 * only accepts a message whose recipient is the caller, so a reply points to the copy in
 * the REPLIER's mailbox. The signed-in user's folders can list a different id for that
 * message, or none (the v1.0.0 report, 2026-12-21, matches this: the other person's reply
 * to the user's own sent reply rooted itself). Then the reply arrives as an orphan, and
 * one conversation shows as two rows with the same subject. A parent that is archived,
 * deleted or on a page that is not loaded yet has the same result.
 *
 * ## The rule
 *
 * Threads have the same key when BOTH are true:
 *  - the counterpart is the same person (username, case-insensitive), and
 *  - the subject is the same after [normalizedSubject].
 *
 * In one key, the threads go in order of their first message. A thread whose root is a
 * START (no parent pointer, and a raw subject without a reply prefix, see [isReplyRoot])
 * begins a new conversation. A thread whose root is a REPLY (a parent pointer that the
 * chain could not follow, or a subject such as "Re: Hi") joins the conversation just
 * before it. A reply with no conversation before it begins one, and the replies after it
 * join that one.
 *
 * What therefore stays separate:
 *  - two starts with one person under one subject ("Hi" in May, "Hi" in June): each is
 *    a new conversation that the user or the other person began, so the merge does not
 *    join them;
 *  - different people, or different subjects;
 *  - a thread with no counterpart or with a blank normalized subject: there is nothing
 *    to match it on.
 *
 * The trade-off: a reply that is really to an EARLIER start with the same person and
 * subject joins the LATER start. Both are the same person under the same subject, so the
 * user loses no message, and that is better than one conversation in two rows.
 * The same holds when an older start arrives later (for example on the next page, with
 * loadMore): a reply that sat in the newer conversation can move into the older one. The
 * open thread follows its messages, see [MessageThread.matchesRoot].
 *
 * ## Which rootId the merged thread keeps
 *
 * The root of the conversation's first thread (oldest message; then lowest rootId). A
 * newer orphan that joins therefore does not change the rootId of the conversation it
 * joins, so an open thread, its unread state and its mark-read pass are not disturbed.
 * The subject also comes from that root, so a reply subject cannot accrete `Re:`
 * prefixes. An OLDER thread that arrives later (for example on the next page) can become
 * the root; [MessageThread.matchesRoot] lets a caller that holds the old rootId still
 * find the conversation.
 */
private fun mergeSameConversation(
    threads: List<MessageThread>,
    roots: Map<Long, Message>,
    currentUsername: Username,
): List<MessageThread> {
    val byKey = LinkedHashMap<Any, MutableList<MessageThread>>()
    for (thread in threads) {
        val counterpart = thread.counterpart?.username?.value?.trim()?.lowercase()
        val subject = normalizedSubject(thread.subject)
        // A thread with nothing to match on keys on its own rootId, so it stays alone.
        val key: Any = if (counterpart.isNullOrEmpty() || subject.isEmpty()) {
            thread.rootId
        } else {
            counterpart to subject
        }
        byKey.getOrPut(key) { mutableListOf() } += thread
    }
    val firstMessageOrder = compareBy<MessageThread, Long?>(nullsLast()) { thread ->
        thread.messages.mapNotNull { sentAtMillis(it) }.minOrNull()
    }.thenBy { it.rootId }
    return byKey.values.flatMap { sameKey ->
        if (sameKey.size == 1) return@flatMap sameKey
        val conversations = mutableListOf<MutableList<MessageThread>>()
        for (thread in sameKey.sortedWith(firstMessageOrder)) {
            if (conversations.isEmpty() || !isReplyRoot(roots.getValue(thread.rootId))) {
                conversations += mutableListOf(thread)
            } else {
                conversations.last() += thread
            }
        }
        conversations.map { conversation ->
            if (conversation.size == 1) {
                conversation.single()
            } else {
                buildThread(
                    roots.getValue(conversation.first().rootId),
                    conversation.flatMap { it.messages },
                    currentUsername,
                )
            }
        }
    }
}

/**
 * True when [root] is a reply and not the start of a conversation: it has a parent pointer
 * (the chain stopped at a parent that is not in the list, or at a cycle), or its raw
 * subject starts with a reply prefix such as `Re:`.
 */
private fun isReplyRoot(root: Message): Boolean =
    root.parentMessageId != null || REPLY_PREFIX.containsMatchIn(root.subject)

/**
 * True when [rootId] names this conversation: it is the [MessageThread.rootId], or the id
 * of one of its messages. A regroup can give a conversation an older root (see
 * [groupIntoThreads]); a screen or a call that still holds the earlier rootId then finds
 * the conversation by the message that was its root.
 */
fun MessageThread.matchesRoot(rootId: Long): Boolean =
    this.rootId == rootId || messages.any { it.id == rootId }

/**
 * Walks [message] up to its root, returning the root message itself.
 *
 * Two kinds of stop, deliberately different:
 *
 * - **No parent pointer, or a parent absent from [byId] (orphan)** — the highest message
 *   we could actually reach is the root. An orphaned reply therefore roots itself.
 * - **A cycle (including self-parenting), or a chain deeper than
 *   [MAX_PARENT_WALK_DEPTH]** — the chain is malformed, so [message] is treated as its
 *   own root. Rooting it at some arbitrary node inside the cycle instead would produce a
 *   thread whose `rootId` isn't one of its own messages.
 *
 * Always returns a message present in [byId], so every bucket contains its own root.
 */
private fun rootOf(message: Message, byId: Map<Long, Message>): Message {
    var current = message
    val visited = mutableSetOf(current.id)
    var depth = 0
    while (true) {
        val parentId = current.parentMessageId ?: return current
        // Checked here, gating the NEXT hop, rather than as the loop condition: the loop
        // condition form stops one hop short of the cap, because it never lets the walk
        // take its final permitted hop and then re-examine the message it lands on for a
        // null parent — a chain needing EXACTLY MAX_PARENT_WALK_DEPTH hops would land on
        // its true root but never get to check that root's own (null) parent, and would
        // incorrectly self-root instead. Gating the hop itself means a chain of exactly
        // the cap length still resolves fully; only a chain strictly longer bails.
        if (depth >= MAX_PARENT_WALK_DEPTH) return message
        val parent = byId[parentId] ?: return current
        if (!visited.add(parentId)) return message
        current = parent
        depth++
    }
}

/** Assembles one [MessageThread] from its root and the messages that resolved to it. */
private fun buildThread(
    root: Message,
    bucket: List<Message>,
    currentUsername: Username,
): MessageThread {
    val ordered = bucket.sortedWith(
        compareBy<Message, Long?>(nullsLast()) { sentAtMillis(it) }.thenBy { it.id },
    )

    val subject = root.subject.takeIf { it.isNotBlank() }
        ?: ordered.firstOrNull { it.subject.isNotBlank() }?.subject
        ?: ""

    val counterpart = counterpartOf(root, currentUsername)
        ?: ordered.firstNotNullOfOrNull { counterpartOf(it, currentUsername) }

    val lastActivityAt = ordered.mapNotNull { sentAtMillis(it) }.maxOrNull()

    val hasUnread = ordered.any {
        messageDirection(it, currentUsername) == MessageDirection.INBOUND && !it.readMessage
    }

    return MessageThread(
        rootId = root.id,
        messages = ordered,
        subject = subject,
        counterpart = counterpart,
        lastActivityAt = lastActivityAt,
        hasUnread = hasUnread,
    )
}

/** Epoch millis of [message]'s `sent_at`, or `null` when absent or unparseable. */
private fun sentAtMillis(message: Message): Long? =
    message.sentAt?.toEpochMilliseconds()

/** True when [user] is the signed-in user. Null users are nobody, so never a match. */
private fun isCurrentUser(user: RavelryUser?, currentUsername: Username): Boolean =
    user != null && sameUsername(user.username, currentUsername)

/**
 * Whichever of sender/recipient is not the signed-in user, or `null` when neither names
 * someone else (both absent, or a message the user sent to themselves).
 */
private fun counterpartOf(message: Message, currentUsername: Username): RavelryUser? {
    val sender = message.sender
    val recipient = message.recipient
    return when {
        sender != null && !isCurrentUser(sender, currentUsername) -> sender
        recipient != null && !isCurrentUser(recipient, currentUsername) -> recipient
        else -> null
    }
}

/**
 * Which way [message] travelled. Falls back to the recipient when the sender is absent,
 * and reports [MessageDirection.UNKNOWN] rather than guessing when neither party
 * identifies us.
 *
 * @param currentUsername the signed-in user's [RavelryUser.username], compared
 *   case-insensitively. A blank value makes every message look inbound — the same safe
 *   direction to be wrong in that [groupIntoThreads] documents.
 */
fun messageDirection(message: Message, currentUsername: Username): MessageDirection {
    val sender = message.sender
    if (sender != null) {
        return if (isCurrentUser(sender, currentUsername)) {
            MessageDirection.OUTBOUND
        } else {
            MessageDirection.INBOUND
        }
    }
    if (isCurrentUser(message.recipient, currentUsername)) return MessageDirection.INBOUND
    return MessageDirection.UNKNOWN
}

/**
 * The newest message of [thread] that the signed-in user received, or `null` when the
 * conversation holds only messages the user sent (or messages whose direction is
 * [MessageDirection.UNKNOWN]). This is the message that Report refers to: the user can
 * only object to what someone else wrote to them.
 *
 * @param currentUsername The signed-in user's username, as [messageDirection] takes it.
 */
fun latestReceivedMessage(thread: MessageThread, currentUsername: Username): Message? =
    thread.messages.lastOrNull {
        messageDirection(it, currentUsername) == MessageDirection.INBOUND
    }
