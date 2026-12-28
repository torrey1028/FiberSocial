package com.myhobbyislearning.fibersocial.messages

import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlin.time.Instant
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Pure unit tests for the client-side conversation threading (issue #368).
 *
 * No MockEngine and no network: [groupIntoThreads] takes a pre-merged list of messages
 * (see its KDoc for why the caller, not this layer, concatenates the inbox/sent folders)
 * and returns threads.
 */
class MessageThreadsTest {

    private val me = "knitterjane"
    private val them = RavelryUser(username = Username("purlpete"))
    private val myself = RavelryUser(username = Username(me))

    /** Ravelry's `sent_at` wire format. */
    private fun at(day: Int, hour: Int = 12): Instant =
        Instant.parse("2026-07-${day.toString().padStart(2, '0')}T${hour.toString().padStart(2, '0')}:00:00Z")

    private fun inbound(
        id: Long,
        parent: Long? = null,
        subject: String = "Yarn swap",
        sentAt: Instant? = at(1),
        read: Boolean = true,
    ) = Message(
        id = id,
        subject = subject,
        sender = them,
        recipient = myself,
        sentAt = sentAt,
        readMessage = read,
        parentMessageId = parent,
    )

    private fun outbound(
        id: Long,
        parent: Long? = null,
        subject: String = "Yarn swap",
        sentAt: Instant? = at(1),
        read: Boolean = true,
    ) = Message(
        id = id,
        subject = subject,
        sender = myself,
        recipient = them,
        sentAt = sentAt,
        readMessage = read,
        parentMessageId = parent,
    )

    @Test
    fun `empty input yields no threads`() {
        assertEquals(emptyList(), groupIntoThreads(emptyList(), Username(me)))
    }

    @Test
    fun `a reply and its parent collapse into one thread`() {
        val root = inbound(id = 1, sentAt = at(1))
        val reply = outbound(id = 2, parent = 1, subject = "Re: Yarn swap", sentAt = at(2))

        val threads = groupIntoThreads(listOf(reply, root), Username(me))

        assertEquals(1, threads.size)
        assertEquals(1L, threads[0].rootId)
        assertEquals(listOf(1L, 2L), threads[0].messages.map { it.id })
    }

    @Test
    fun `a three deep chain orders oldest to newest regardless of input order`() {
        val root = inbound(id = 10, sentAt = at(1))
        val reply = outbound(id = 11, parent = 10, sentAt = at(2))
        val replyToReply = inbound(id = 12, parent = 11, sentAt = at(3))

        val threads = groupIntoThreads(listOf(replyToReply, root, reply), Username(me))

        assertEquals(1, threads.size)
        assertEquals(10L, threads[0].rootId)
        assertEquals(listOf(10L, 11L, 12L), threads[0].messages.map { it.id })
    }

    @Test
    fun `an orphaned reply becomes its own thread instead of vanishing`() {
        // Parent 99 is older than this page, archived, or deleted — routine, not exotic.
        val orphan = inbound(id = 5, parent = 99, subject = "Re: Older chat")

        val threads = groupIntoThreads(listOf(orphan), Username(me))

        assertEquals(1, threads.size)
        assertEquals(5L, threads[0].rootId)
        assertEquals(listOf(5L), threads[0].messages.map { it.id })
        assertEquals("Re: Older chat", threads[0].subject)
    }

    @Test
    fun `a self parenting message terminates and roots itself`() {
        val loop = inbound(id = 7, parent = 7)

        val threads = groupIntoThreads(listOf(loop), Username(me))

        assertEquals(1, threads.size)
        assertEquals(7L, threads[0].rootId)
    }

    @Test
    fun `a two node cycle terminates with each message rooted at itself`() {
        // Different subjects, so the subject merge does not join what the cycle split.
        val a = inbound(id = 1, parent = 2, subject = "Cycle A", sentAt = at(1))
        val b = outbound(id = 2, parent = 1, subject = "Cycle B", sentAt = at(2))

        val threads = groupIntoThreads(listOf(a, b), Username(me))

        // The important assertion is simply that we got here: a naive parent walk hangs.
        assertEquals(setOf(1L, 2L), threads.map { it.rootId }.toSet())
        threads.forEach { thread -> assertTrue(thread.messages.any { it.id == thread.rootId }) }
    }

    @Test
    fun `a chain longer than the walk cap still terminates`() {
        // 200 links, well past MAX_PARENT_WALK_DEPTH (64).
        val chain = (1L..200L).map { id ->
            inbound(id = id, parent = if (id == 1L) null else id - 1, subject = "Chat $id", sentAt = at(1))
        }

        val threads = groupIntoThreads(chain, Username(me))

        // Everything within the cap collapses onto message 1; the deeper tail roots
        // itself rather than walking forever. No message is lost. (Each message has its
        // own subject, so only the parent chain groups them here.)
        assertEquals(200, threads.sumOf { it.messages.size })
        assertTrue(threads.size > 1)
        assertEquals(1L, threads.minOf { it.rootId })
    }

    @Test
    fun `a chain needing exactly the walk cap's hop count still fully resolves`() {
        // A regression pin for an off-by-one: the walk cap is MAX_PARENT_WALK_DEPTH (64)
        // HOPS, so a chain where the deepest message needs exactly 64 hops to reach its
        // true root (65 messages: ids 1..65, id 1 rootless) must still fully collapse
        // onto message 1 — the boundary the loose "> 1 threads" assertion in the 200-link
        // test above can't distinguish from an off-by-one that stops one hop short.
        val chain = (1L..65L).map { id ->
            inbound(id = id, parent = if (id == 1L) null else id - 1, subject = "Chat $id", sentAt = at(1))
        }

        val threads = groupIntoThreads(chain, Username(me))

        assertEquals(1, threads.size)
        assertEquals(1L, threads[0].rootId)
        assertEquals(65, threads[0].messages.size)
    }

    @Test
    fun `a chain needing one hop more than the walk cap still splits at the boundary`() {
        // The other half of the same pin: one hop past the cap (66 messages, id 66 needs
        // 65 hops) must genuinely still bail, not have the boundary fix accidentally
        // widen the cap instead of correcting the off-by-one.
        val chain = (1L..66L).map { id ->
            inbound(id = id, parent = if (id == 1L) null else id - 1, subject = "Chat $id", sentAt = at(1))
        }

        val threads = groupIntoThreads(chain, Username(me))

        assertEquals(2, threads.size)
        assertEquals(setOf(1L, 66L), threads.map { it.rootId }.toSet())
        assertEquals(65, threads.first { it.rootId == 1L }.messages.size)
        assertEquals(1, threads.first { it.rootId == 66L }.messages.size)
    }

    @Test
    fun `counterpart is the other party for an inbound root`() {
        val threads = groupIntoThreads(listOf(inbound(id = 1)), Username(me))

        assertEquals(them, threads[0].counterpart)
    }

    @Test
    fun `counterpart is the other party for an outbound root`() {
        val threads = groupIntoThreads(listOf(outbound(id = 1)), Username(me))

        assertEquals(them, threads[0].counterpart)
    }

    @Test
    fun `counterpart matches the current username case insensitively`() {
        val threads = groupIntoThreads(listOf(outbound(id = 1)), Username("KnitterJane"))

        assertEquals(them, threads[0].counterpart)
    }

    @Test
    fun `counterpart falls back to a later message when the root names nobody`() {
        val root = Message(id = 1, subject = "Notice", sentAt = at(1))
        val reply = outbound(id = 2, parent = 1, sentAt = at(2))

        val threads = groupIntoThreads(listOf(root, reply), Username(me))

        assertEquals(1, threads.size)
        assertEquals(them, threads[0].counterpart)
    }

    @Test
    fun `hasUnread is true for an unread inbound message`() {
        val threads = groupIntoThreads(listOf(inbound(id = 1, read = false)), Username(me))

        assertTrue(threads[0].hasUnread)
    }

    @Test
    fun `hasUnread ignores an unread outbound message`() {
        // readMessage on an outbound message means "did THEY read it" — not our unread.
        val root = outbound(id = 1, read = false, sentAt = at(1))
        val reply = inbound(id = 2, parent = 1, read = true, sentAt = at(2))

        val threads = groupIntoThreads(listOf(root, reply), Username(me))

        assertEquals(1, threads.size)
        assertFalse(threads[0].hasUnread)
    }

    @Test
    fun `the root subject wins over the Re prefixed leaf`() {
        val root = inbound(id = 1, subject = "Sock club", sentAt = at(1))
        val reply = outbound(id = 2, parent = 1, subject = "Re: Sock club", sentAt = at(2))
        val third = inbound(id = 3, parent = 2, subject = "Re: Re: Sock club", sentAt = at(3))

        val threads = groupIntoThreads(listOf(third, reply, root), Username(me))

        assertEquals("Sock club", threads[0].subject)
    }

    @Test
    fun `a blank root subject falls back to the oldest non blank subject in the thread`() {
        val root = inbound(id = 1, subject = "", sentAt = at(1))
        val reply = outbound(id = 2, parent = 1, subject = "Re: Sock club", sentAt = at(2))

        val threads = groupIntoThreads(listOf(root, reply), Username(me))

        assertEquals("Re: Sock club", threads[0].subject)
    }

    @Test
    fun `a thread with no usable subject anywhere reports an empty subject`() {
        val threads = groupIntoThreads(listOf(inbound(id = 1, subject = "  ")), Username(me))

        assertEquals("", threads[0].subject)
    }

    @Test
    fun `an unparseable timestamp does not crash and does not become the last activity`() {
        val root = inbound(id = 1, sentAt = at(1))
        val garbled = outbound(id = 2, parent = 1, sentAt = null)

        val threads = groupIntoThreads(listOf(root, garbled), Username(me))

        assertEquals(1, threads.size)
        // The good timestamp still drives activity; the garbled one sorts last rather
        // than to the epoch.
        assertEquals(listOf(1L, 2L), threads[0].messages.map { it.id })
        assertEquals(
            at(1).toEpochMilliseconds(),
            threads[0].lastActivityAt,
        )
    }

    @Test
    fun `a thread whose timestamps are all unusable reports unknown activity`() {
        val threads = groupIntoThreads(listOf(inbound(id = 1, sentAt = null)), Username(me))

        assertNull(threads[0].lastActivityAt)
    }

    @Test
    fun `threads sort newest activity first with unknown activity last`() {
        val old = inbound(id = 1, subject = "Old", sentAt = at(1))
        val recent = inbound(id = 2, subject = "Recent", sentAt = at(9))
        val undated = inbound(id = 3, subject = "Undated", sentAt = null)

        val threads = groupIntoThreads(listOf(old, undated, recent), Username(me))

        assertEquals(listOf("Recent", "Old", "Undated"), threads.map { it.subject })
    }

    @Test
    fun `a null sender is handled without crashing and never invents unread`() {
        // A system notice with no sender: direction is unknown, so it must not light the
        // unread dot, and it must not blow up counterpart resolution.
        val orphanNotice = Message(
            id = 1,
            subject = "Notice",
            sender = null,
            recipient = null,
            sentAt = at(1),
            readMessage = false,
        )

        val threads = groupIntoThreads(listOf(orphanNotice), Username(me))

        assertEquals(1, threads.size)
        assertNull(threads[0].counterpart)
        assertFalse(threads[0].hasUnread)
    }

    @Test
    fun `a null sender addressed to us still counts as unread`() {
        val notice = Message(
            id = 1,
            subject = "Notice",
            sender = null,
            recipient = myself,
            sentAt = at(1),
            readMessage = false,
        )

        val threads = groupIntoThreads(listOf(notice), Username(me))

        assertTrue(threads[0].hasUnread)
        assertNull(threads[0].counterpart)
    }

    @Test
    fun `a null recipient on an outbound message leaves the counterpart unknown`() {
        val sentToNobody = Message(id = 1, subject = "Draft", sender = myself, sentAt = at(1))

        val threads = groupIntoThreads(listOf(sentToNobody), Username(me))

        assertNull(threads[0].counterpart)
        assertFalse(threads[0].hasUnread)
    }

    @Test
    fun `the same message arriving from two folders is de duplicated`() {
        // Inbox and sent are separate API calls; the caller concatenates them, so an
        // overlapping page must not double a message into the thread.
        val root = inbound(id = 1, sentAt = at(1))
        val reply = outbound(id = 2, parent = 1, sentAt = at(2))

        val threads = groupIntoThreads(listOf(root, reply, root.copy(), reply), Username(me))

        assertEquals(1, threads.size)
        assertEquals(listOf(1L, 2L), threads[0].messages.map { it.id })
    }

    @Test
    fun `a duplicate with a body gives its body to an earlier copy without one`() {
        // The list shape has no body and the full shape has one (issue #382). Which copy
        // carries the body must not depend on their order.
        val bodyless = inbound(id = 1, sentAt = at(1))
        val full = bodyless.copy(contentHtml = "<p>Hello</p>")

        val bodylessFirst = groupIntoThreads(listOf(bodyless, full), Username(me))
        val fullFirst = groupIntoThreads(listOf(full, bodyless), Username(me))

        assertEquals("<p>Hello</p>", bodylessFirst.single().messages.single().contentHtml)
        assertEquals("<p>Hello</p>", fullFirst.single().messages.single().contentHtml)
    }

    @Test
    fun `a duplicate with a body gives its parsed document to an earlier copy without one`() {
        val bodyless = inbound(id = 1, sentAt = at(1))
        val full = bodyless.copy(contentHtml = "<p>Hello</p>").withParsedBody()

        val message = groupIntoThreads(listOf(bodyless, full), Username(me)).single().messages.single()

        val kept = assertNotNull(message.parsedBody)
        assertTrue(message.messageDocument() === kept.document)
    }

    @Test
    fun `of two duplicates that both have a body the first one wins`() {
        val first = inbound(id = 1, sentAt = at(1)).copy(contentHtml = "<p>First</p>")
        val second = first.copy(contentHtml = "<p>Second</p>")

        val threads = groupIntoThreads(listOf(first, second), Username(me))

        assertEquals("<p>First</p>", threads.single().messages.single().contentHtml)
    }

    @Test
    fun `a later copy with a body adds the body but keeps the first copy read state`() {
        // A bodyless copy marked read locally, then an overlapping page whose copy has the
        // body and a server read flag that has not caught up. Only the body may come over.
        val bodyless = inbound(id = 1, sentAt = at(1), read = true)
        val full = inbound(id = 1, sentAt = at(1), read = false).copy(contentHtml = "<p>Hello</p>")

        val message = groupIntoThreads(listOf(bodyless, full), Username(me)).single().messages.single()

        assertEquals("<p>Hello</p>", message.contentHtml)
        assertTrue(message.readMessage)
    }

    @Test
    fun `a blank body loses to a real body in a later copy`() {
        val blank = inbound(id = 1, sentAt = at(1)).copy(contentHtml = "")
        val real = blank.copy(contentHtml = "<p>Real</p>")

        val threads = groupIntoThreads(listOf(blank, real), Username(me))

        assertEquals("<p>Real</p>", threads.single().messages.single().contentHtml)
    }

    @Test
    fun `two separate conversations stay separate`() {
        val first = inbound(id = 1, subject = "Yarn swap", sentAt = at(1))
        val second = inbound(
            id = 2,
            subject = "Pattern question",
            sentAt = at(2),
        ).copy(sender = RavelryUser(username = Username("casteron")))

        val threads = groupIntoThreads(listOf(first, second), Username(me))

        assertEquals(2, threads.size)
        assertEquals("Pattern question", threads[0].subject)
        assertEquals(Username("casteron"), threads[0].counterpart?.username)
        assertEquals(Username("purlpete"), threads[1].counterpart?.username)
    }

    // ---- one conversation split by a broken parent chain ----------------------------

    private val other = RavelryUser(username = Username("knitter42"))

    @Test
    fun `an orphan reply with the same person and subject joins the existing thread`() {
        // The v1.0.0 report: their first message and my reply group by parent, but their
        // next reply points to a parent id we do not have, so it rooted itself.
        val first = inbound(id = 1, subject = "sock yarn!", sentAt = at(1)).copy(sender = other)
        val mine = outbound(id = 2, parent = 1, subject = "re: sock yarn!", sentAt = at(5))
            .copy(recipient = other)
        val theirs = inbound(id = 3, parent = 999, subject = "re: sock yarn!", sentAt = at(9), read = false)
            .copy(sender = other)

        val threads = groupIntoThreads(listOf(theirs, mine, first), Username(me))

        assertEquals(1, threads.size)
        assertEquals(1L, threads[0].rootId)
        assertEquals(listOf(1L, 2L, 3L), threads[0].messages.map { it.id })
        assertEquals("sock yarn!", threads[0].subject)
        assertEquals(Username("knitter42"), threads[0].counterpart?.username)
        assertEquals(at(9).toEpochMilliseconds(), threads[0].lastActivityAt)
        assertTrue(threads[0].hasUnread)
    }

    @Test
    fun `the merged thread keeps the oldest root whatever the input order`() {
        val first = inbound(id = 50, subject = "Yarn swap", sentAt = at(1))
        val orphan = inbound(id = 7, parent = 999, subject = "Re: Yarn swap", sentAt = at(3))
        val newer = inbound(id = 8, parent = 998, subject = "Re: Yarn swap", sentAt = at(4))

        val forward = groupIntoThreads(listOf(first, orphan, newer), Username(me))
        val backward = groupIntoThreads(listOf(newer, orphan, first), Username(me))

        assertEquals(forward, backward)
        assertEquals(50L, forward.single().rootId)
        assertEquals(listOf(50L, 7L, 8L), forward.single().messages.map { it.id })
    }

    @Test
    fun `an orphan reply with a different subject from the same person stays separate`() {
        val first = inbound(id = 1, subject = "Yarn swap", sentAt = at(1))
        val orphan = inbound(id = 2, parent = 999, subject = "Re: Pattern question", sentAt = at(2))

        val threads = groupIntoThreads(listOf(first, orphan), Username(me))

        assertEquals(setOf(1L, 2L), threads.map { it.rootId }.toSet())
    }

    @Test
    fun `an orphan reply with the same subject from a different person stays separate`() {
        val first = inbound(id = 1, subject = "sock yarn!", sentAt = at(1))
        val orphan = inbound(id = 2, parent = 999, subject = "Re: sock yarn!", sentAt = at(2))
            .copy(sender = other)

        val threads = groupIntoThreads(listOf(first, orphan), Username(me))

        assertEquals(2, threads.size)
        assertEquals(Username("knitter42"), threads.first { it.rootId == 2L }.counterpart?.username)
        assertEquals(Username("purlpete"), threads.first { it.rootId == 1L }.counterpart?.username)
    }

    @Test
    fun `the counterpart matches case insensitively when threads merge`() {
        val first = inbound(id = 1, subject = "sock yarn!", sentAt = at(1))
        val orphan = inbound(id = 2, parent = 999, subject = "Re: sock yarn!", sentAt = at(2))
            .copy(sender = RavelryUser(username = Username("PurlPete")))

        val threads = groupIntoThreads(listOf(first, orphan), Username(me))

        assertEquals(listOf(1L, 2L), threads.single().messages.map { it.id })
    }

    @Test
    fun `repeated and numbered reply prefixes are stripped before subjects compare`() {
        val first = inbound(id = 1, subject = "  Sock yarn! ", sentAt = at(1))
        val a = inbound(id = 2, parent = 900, subject = "Re: Re: sock yarn!", sentAt = at(2))
        val b = outbound(id = 3, parent = 901, subject = "RE:re[2]: SOCK YARN!", sentAt = at(3))
        val c = inbound(id = 4, parent = 902, subject = " re(3) : Re:sock yarn! ", sentAt = at(4))

        val threads = groupIntoThreads(listOf(c, b, a, first), Username(me))

        assertEquals(1L, threads.single().rootId)
        assertEquals(listOf(1L, 2L, 3L, 4L), threads.single().messages.map { it.id })
    }

    @Test
    fun `normalizedSubject strips only leading reply prefixes`() {
        assertEquals("sock yarn!", normalizedSubject("Re: Re: Sock yarn!"))
        assertEquals("sock yarn!", normalizedSubject("re[2]:sock yarn!"))
        assertEquals("reunion: plans", normalizedSubject("Reunion: plans"))
        assertEquals("fw: re: sock yarn!", normalizedSubject("Re: Fw: Re: sock yarn!"))
        assertEquals("", normalizedSubject("Re:  "))
    }

    @Test
    fun `merged threads report unread only for unread inbound messages`() {
        val first = inbound(id = 1, subject = "Yarn swap", sentAt = at(1))
        val myOrphan = outbound(id = 2, parent = 999, subject = "Re: Yarn swap", sentAt = at(2), read = false)

        val readThreads = groupIntoThreads(listOf(first, myOrphan), Username(me))
        assertFalse(readThreads.single().hasUnread)

        val theirOrphan = inbound(id = 3, parent = 998, subject = "Re: Yarn swap", sentAt = at(3), read = false)
        val unreadThreads = groupIntoThreads(listOf(first, myOrphan, theirOrphan), Username(me))
        assertTrue(unreadThreads.single().hasUnread)
    }

    @Test
    fun `threads with a blank subject or no counterpart never merge by subject`() {
        val blankA = inbound(id = 1, subject = "Re:", sentAt = at(1))
        val blankB = inbound(id = 2, parent = 999, subject = "", sentAt = at(2))
        val nobodyA = Message(id = 3, subject = "Notice", sentAt = at(3))
        val nobodyB = Message(id = 4, subject = "Re: Notice", sentAt = at(4), parentMessageId = 998)

        val threads = groupIntoThreads(listOf(blankA, blankB, nobodyA, nobodyB), Username(me))

        assertEquals(setOf(1L, 2L, 3L, 4L), threads.map { it.rootId }.toSet())
    }

    // ---- which roots join: a reply joins, a start begins its own conversation ------

    @Test
    fun `two starts with the same person and subject stay separate`() {
        // No parent pointer and no reply prefix on either root: two conversations that
        // happen to share a subject, not one conversation split by a broken chain.
        val may = inbound(id = 1, subject = "Hi", sentAt = at(1))
        val mayReply = outbound(id = 2, parent = 1, subject = "Re: Hi", sentAt = at(2))
        val june = outbound(id = 3, subject = "Hi", sentAt = at(30))

        val threads = groupIntoThreads(listOf(may, mayReply, june), Username(me))

        assertEquals(listOf(3L, 1L), threads.map { it.rootId })
        assertEquals(listOf(1L, 2L), threads[1].messages.map { it.id })
        assertEquals(listOf(3L), threads[0].messages.map { it.id })
    }

    @Test
    fun `an orphan with a missing parent and no reply prefix joins the conversation`() {
        // The parent pointer alone makes it a reply, also without "Re:" in the subject.
        val first = inbound(id = 1, subject = "Question", sentAt = at(1))
        val orphan = inbound(id = 2, parent = 999, subject = "Question", sentAt = at(2))

        val threads = groupIntoThreads(listOf(orphan, first), Username(me))

        assertEquals(1L, threads.single().rootId)
        assertEquals(listOf(1L, 2L), threads.single().messages.map { it.id })
    }

    @Test
    fun `a root with no parent and a reply prefix joins the conversation of the bare subject`() {
        val first = inbound(id = 1, subject = "Question", sentAt = at(1))
        val reply = outbound(id = 2, subject = "Re: Question", sentAt = at(2))

        val threads = groupIntoThreads(listOf(reply, first), Username(me))

        assertEquals(1L, threads.single().rootId)
        assertEquals(listOf(1L, 2L), threads.single().messages.map { it.id })
    }

    @Test
    fun `a root with no parent and a reply prefix joins an earlier reply root`() {
        // The start is not in the list: the first reply begins the conversation and the
        // later reply joins it.
        val earlier = inbound(id = 5, subject = "Re: Question", sentAt = at(1))
        val later = outbound(id = 6, subject = "RE: Question", sentAt = at(2))

        val threads = groupIntoThreads(listOf(later, earlier), Username(me))

        assertEquals(5L, threads.single().rootId)
        assertEquals(listOf(5L, 6L), threads.single().messages.map { it.id })
    }

    @Test
    fun `a reply joins the latest start before it and not an earlier one`() {
        val may = inbound(id = 1, subject = "Hi", sentAt = at(1))
        val june = inbound(id = 2, subject = "Hi", sentAt = at(30))
        val orphan = outbound(id = 3, parent = 999, subject = "Re: Hi", sentAt = at(31))

        val threads = groupIntoThreads(listOf(orphan, june, may), Username(me))

        assertEquals(listOf(2L, 1L), threads.map { it.rootId })
        assertEquals(listOf(2L, 3L), threads[0].messages.map { it.id })
        assertEquals(listOf(1L), threads[1].messages.map { it.id })
    }

    @Test
    fun `a same subject cycle merges into one thread rooted at its older message`() {
        // a -> b -> a: the walk roots each message at itself. Both roots have a parent
        // pointer and so are replies with the same person and subject. They are one
        // conversation, rooted at the older message.
        val a = inbound(id = 1, parent = 2, subject = "Yarn swap", sentAt = at(1))
        val b = outbound(id = 2, parent = 1, subject = "Re: Yarn swap", sentAt = at(2))

        val threads = groupIntoThreads(listOf(b, a), Username(me))

        assertEquals(1L, threads.single().rootId)
        assertEquals(listOf(1L, 2L), threads.single().messages.map { it.id })
        assertEquals("Yarn swap", threads.single().subject)
    }

    @Test
    fun `matchesRoot finds a thread by its rootId or by one of its message ids`() {
        val first = inbound(id = 1, subject = "Yarn swap", sentAt = at(1))
        val orphan = inbound(id = 10, parent = 999, subject = "Re: Yarn swap", sentAt = at(2))

        val thread = groupIntoThreads(listOf(first, orphan), Username(me)).single()

        assertTrue(thread.matchesRoot(1))
        assertTrue(thread.matchesRoot(10))
        assertFalse(thread.matchesRoot(2))
    }

}
