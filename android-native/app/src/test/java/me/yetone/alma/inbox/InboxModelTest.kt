package me.yetone.alma.inbox

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import me.yetone.alma.networking.Backend
import me.yetone.alma.networking.BackendSocket
import me.yetone.alma.networking.HttpResponse
import me.yetone.alma.networking.InboxItem
import me.yetone.alma.networking.InboxList
import me.yetone.alma.relay.RelayError
import me.yetone.alma.relay.RelayResponseHead
import me.yetone.alma.relay.SocketMessage
import me.yetone.alma.relay.TunnelBody
import me.yetone.alma.support.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant

/** The inbox on the phone (docs/inbox.md): several computers' lists as one,
 *  and the cards that follow each other. Port of AlmaTests/InboxModelTests.swift. */
class InboxModelTest {
    /** A computer with an inbox: it answers with the list it has, and does to
     *  it what is sent. */
    /** [past]: what was read, the newest first; null on an Alma that keeps none. */
    private class Mac(private var rows: List<JsonValue>, private var past: List<JsonValue>? = null) : Backend {
        class Sent(val path: String, val body: JsonValue?)

        override val displayName = "Mac"
        override val isEncrypted = true
        val sent = ArrayList<Sent>()
        private var rev = 1.0
        /** The next write is refused with this status. */
        var refuse: Int? = null
        /** An Alma from before the inbox. */
        var none = false
        /** No socket comes up. */
        var deaf = false

        fun set(now: List<JsonValue>) { rows = now; rev += 1 }

        private fun answer(status: Int, j: JsonValue) = HttpResponse(status, mapOf("content-type" to "application/json"), j.encoded())
        private fun list() = JsonValue.of("rev" to rev, "items" to rows).let { j -> past?.let { j.with("read", it) } ?: j }

        /** Between what waits and what was read. */
        private fun putBack(keys: Set<String>) {
            val (back, stay) = (past ?: return).partition { it["key"]?.string in keys }
            rows = rows + back.map { it.with("group", "review") }
            past = stay
        }
        private fun putAway(keys: Set<String>) {
            past = rows.filter { it["key"]?.string in keys }.map { it.read(5_000) } + (past ?: return)
        }

        override suspend fun request(method: String, path: String, headers: Map<String, String>, body: ByteArray?): HttpResponse {
            if (none) return HttpResponse(200, emptyMap(), "<!doctype html>".toByteArray())
            if (method == "GET") return if (path == "/api/inbox") answer(200, list()) else answer(200, JsonValue.of("you" to "you", "says" to "says"))
            val b = body?.let { JsonValue.parse(it) }
            sent += Sent(path, b)
            refuse?.let {
                refuse = null
                return answer(it, list())
            }
            val keys = b?.get("keys")?.array.orEmpty().mapNotNull { it.string }.toSet()
            when {
                path == "/api/inbox/read" && b?.get("seen")?.bool == true ->
                    rows = rows.map { if (it["key"]?.string in keys) it.with("seen", true) else it }
                path == "/api/inbox/read" && b?.get("unread")?.bool == true -> {
                    rows = rows.map { if (it["key"]?.string in keys) it.with("seen", false) else it }
                    putBack(keys)
                }
                // The card goes; a pull request in the same row doesn't.
                path == "/api/inbox/card" -> rows = rows.mapNotNull {
                    when {
                        it["card"]?.get("id")?.string != b?.get("id")?.string -> it
                        it["pr"]?.get("number") == null -> null
                        else -> it.with("card", null).with("kind", "pr")
                    }
                }
                path == "/api/inbox/read" -> {
                    putAway(keys)
                    rows = rows.filter { it["key"]?.string !in keys }
                }
                path == "/api/inbox/answer" || path == "/api/inbox/dismiss" -> rows = rows.filter { it["key"]?.string != b?.get("ref")?.string }
            }
            rev += 1
            return answer(200, list())
        }

        override suspend fun stream(method: String, path: String, headers: Map<String, String>, body: ByteArray?): Pair<RelayResponseHead, TunnelBody> = throw RelayError.NotConnected()
        override suspend fun socket(path: String): BackendSocket {
            if (deaf) throw RelayError.NotConnected()
            return Line(JsonValue.of("type" to "inbox_changed", "data" to JsonValue.of("rev" to rev)))
        }
        override suspend fun shutdown() {}
    }

    /** Open for as long as it is kept: the computer is there. */
    private class Line(first: JsonValue) : BackendSocket {
        override val messages = Channel<SocketMessage>(Channel.UNLIMITED).also { it.trySend(SocketMessage.Text(String(first.encoded()))) }
        override suspend fun send(text: String) {}
        override suspend fun close() { messages.close() }
    }

    private fun ask(id: String, ref: String, from: List<String> = emptyList()) =
        JsonValue.of("id" to id, "ref" to ref, "from" to from, "at" to 1, "ask" to JsonValue.Null)

    private fun item(key: String, group: String = "review", at: Long, later: Long = 0, asks: List<JsonValue> = emptyList()) = JsonValue.of(
        "key" to key, "group" to group, "title" to key, "at" to at, "later" to later,
        "asks" to if (asks.isEmpty() && group == "decide") listOf(ask("a-$key", key)) else asks,
    )

    /** A row with work in it: a card waiting to be accepted, a pull request,
     *  or both. */
    private fun work(key: String, at: Long, card: String = "", pr: Int = 0, seen: Boolean = false): JsonValue {
        var row = item(key, at = at).with("kind", if (card.isEmpty()) "pr" else "card").with("seen", seen)
        if (card.isNotEmpty()) row = row.with("card", JsonValue.of("id" to card, "boardId" to "b1", "board" to "Release", "title" to key))
        if (pr > 0) row = row.with("pr", JsonValue.of("number" to pr, "url" to "https://github.com/x/y/pull/1", "title" to "Title", "need" to "review"))
        return row
    }

    /** The time the phone goes by; a test moves it on. */
    private var now = 1_000_000_000L
    private val day = 24 * 3_600_000L

    private fun test(body: suspend CoroutineScope.() -> Unit) = runBlocking { body() }

    private suspend fun CoroutineScope.with(vararg macs: Pair<String, Mac>, body: suspend InboxModel.() -> Unit) {
        val m = InboxModel(this) { now }
        m.use(macs.map { InboxFeed(it.first, it.second, null, this) })
        until { macs.all { m.feeds[it.first]?.said == true } }
        try { m.body() } finally { m.use(emptyList()) }
    }

    private suspend fun until(what: () -> Boolean) {
        repeat(400) {
            if (what()) return
            delay(5)
        }
        fail("never came")
    }

    private fun keys(rows: List<InboxRow>) = rows.map { it.item.key }

    // ---- The list ----

    @Test fun oneListOfEveryComputer() = test {
        with(
            "a" to Mac(listOf(item("alma:q2", "decide", now - 10), item("alma:r1", at = now - 50), item("alma:old", at = now - 8 * day))),
            "b" to Mac(listOf(item("herdr:q1", "decide", now - 90), item("alma:r2", at = now - 5), item("alma:l", at = now, later = now + day))),
        ) {
            assertEquals("what has waited longest first", listOf("herdr:q1", "alma:q2"), keys(parts.decide))
            assertEquals("the newest first", listOf("alma:r2", "alma:r1"), keys(parts.review))
            assertEquals(listOf("alma:old"), keys(parts.older))
            assertEquals(listOf("alma:l"), keys(parts.later))
            assertEquals("only what waits for a decision", InboxBadge(2), badge)
            assertTrue(available)
        }
    }

    @Test fun aScheduledTasksClockIsNotInItsName() {
        fun titled(t: String) = InboxItem.from(JsonValue.of("key" to "alma:a", "group" to "review", "title" to t))!!
        assertEquals("Check the inventory", titled("⏰ Cron: Check the inventory").name)
        assertTrue(titled("⏰ Cron: Check the inventory").scheduled)
        assertEquals("Alarm clock", titled("Alarm clock").name)
        assertFalse(titled("Alarm clock").scheduled)
        assertFalse(titled("⏰ Cron:").scheduled)
    }

    @Test fun aQuestionIsNeverFoldedAway() = test {
        with("a" to Mac(listOf(item("alma:q", "decide", now - 30 * day)))) {
            assertEquals(listOf("alma:q"), keys(parts.decide))
            assertTrue(isOpen(InboxPart.Decide))
        }
    }

    @Test fun onlyToReadIsADot() = test {
        with("a" to Mac(listOf(item("alma:r", at = now)))) { assertEquals(InboxBadge(0, dot = true), badge) }
    }

    @Test fun anOldAlmaHasNoInbox() = test {
        with("a" to Mac(emptyList()).apply { none = true }) {
            assertFalse(available)
            assertEquals(InboxBadge(), badge)
        }
    }

    @Test fun aComputerThatIsAwayCanOnlyBeLookedAt() = test {
        val mac = Mac(listOf(item("alma:r", at = now))).apply { deaf = true }
        with("a" to mac) {
            until { offline == setOf("a") }
            assertEquals("as it was seen last", listOf("alma:r"), keys(parts.review))
            done(parts.review[0])
            readAll()
            assertTrue(mac.sent.isEmpty())
            assertEquals(listOf("alma:r"), keys(parts.review))
        }
    }

    @Test fun whatWasKeptIsThereBeforeTheComputerSays() = test {
        val kept = InboxList.from(JsonValue.of("rev" to 7, "items" to listOf(item("alma:x", "decide", now))))
        val m = InboxModel(this) { now }
        val feed = InboxFeed("a", Mac(emptyList()), null, this, kept)
        m.use(listOf(feed))
        m.rebuild()
        assertEquals(1, m.badge.count)
        until { feed.said }
        assertEquals("the computer's own word counts, however low its count", 0, m.badge.count)
        m.use(emptyList())
    }

    // ---- The cards ----

    @Test fun anAnswerBringsUpTheNextCard() = test {
        val mac = Mac(listOf(item("alma:q1", "decide", 1), item("alma:q2", "decide", 2), item("alma:r", at = now)))
        with("a" to mac) {
            open(parts.decide[0])
            assertEquals(1, position?.first)
            assertEquals(2, position?.second)
            now += 1_000
            assertTrue(answer(ask!!, emptyList(), 1))
            assertEquals("alma:q2", current?.item?.key)
            assertEquals("/api/inbox/answer", mac.sent.last().path)
            assertEquals("alma:q1", mac.sent.last().body?.get("ref")?.string)
            now += 1_000
            dismiss(ask!!)
            assertEquals("on to what there is to read", "alma:r", current?.item?.key)
            assertEquals(InboxBadge(0, dot = true), badge)
        }
    }

    @Test fun theSecondTapOfADoubleTapAnswersNothing() = test {
        val mac = Mac(listOf(item("alma:q1", "decide", 1), item("alma:q2", "decide", 2)))
        with("a" to mac) {
            open(parts.decide[0])
            now += 1_000
            answer(ask!!, emptyList(), 1)
            assertFalse(answer(ask!!, emptyList(), 1))
            assertEquals(1, mac.sent.size)
            assertEquals("alma:q2", current?.item?.key)
        }
    }

    @Test fun aRefusedAnswerStaysAndSaysWhy() = test {
        val mac = Mac(listOf(item("alma:q1", "decide", 1)))
        with("a" to mac) {
            open(parts.decide[0])
            now += 1_000
            mac.refuse = 409
            assertFalse(answer(ask!!, emptyList(), 1))
            assertEquals("alma:q1", current?.item?.key)
            assertNotNull(failure)
            assertNull(sending)
        }
    }

    @Test fun answeredElsewhereTheCardStays() = test {
        val mac = Mac(listOf(item("alma:q1", "decide", 1), item("alma:q2", "decide", 2)))
        with("a" to mac) {
            open(parts.decide[0])
            mac.set(listOf(item("alma:q2", "decide", 2)))
            refresh()
            assertEquals("nothing moves under the user's eyes", "alma:q1", current?.item?.key)
            assertTrue(elsewhere)
            skip()
            assertEquals("alma:q2", current?.item?.key)
            assertFalse(elsewhere)
        }
    }

    // ---- Read ----

    private fun InboxModel.loadedCard() = current?.let { detail(it, null)?.value } != null

    @Test fun aReplyIsReadOnceItWasLookedAt() = test {
        val mac = Mac(listOf(item("alma:r1", at = now), item("alma:r2", at = now - 1)))
        with("a" to mac) {
            open(parts.review[0])
            until { loadedCard() }
            now += 400
            move(1)
            delay(20)
            assertEquals("passed by, not read", 0, mac.sent.size)
            assertEquals("alma:r2", current?.item?.key)
            until { loadedCard() }
            now += 2_000
            close()
            until { mac.sent.isNotEmpty() }
            assertEquals("/api/inbox/read", mac.sent.first().path)
            assertEquals(listOf("alma:r2"), mac.sent.first().body?.get("keys")?.array?.map { it.string })
            until { parts.all.size == 1 }
            assertEquals(listOf("alma:r1"), keys(parts.review))
        }
    }

    @Test fun keptUnreadStays() = test {
        val mac = Mac(listOf(item("alma:r1", at = now), item("alma:r2", at = now - 1)))
        with("a" to mac) {
            open(parts.review[0])
            until { loadedCard() }
            now += 5_000
            keepUnread(parts.review[0])
            assertEquals("on to the next", "alma:r2", current?.item?.key)
            assertEquals(listOf("alma:r1", "alma:r2"), keys(parts.review))
            delay(20)
            assertTrue(mac.sent.isEmpty())
        }
    }

    @Test fun doneCanBeTakenBack() = test {
        val mac = Mac(listOf(item("alma:r1", at = now), item("alma:r2", at = now - 1)))
        with("a" to mac) {
            done(parts.review[0])
            assertEquals("gone at once", listOf("alma:r2"), keys(parts.review))
            until { mac.sent.size == 1 }
            undo?.undo?.invoke()
            until { mac.sent.size == 2 }
            assertEquals(true, mac.sent.last().body?.get("unread")?.bool)
        }
    }

    @Test fun aQuestionIsNotDoneByASwipe() = test {
        val mac = Mac(listOf(item("alma:q", "decide", now)))
        with("a" to mac) {
            done(parts.decide[0])
            delay(20)
            assertEquals(listOf("alma:q"), keys(parts.decide))
            assertTrue(mac.sent.isEmpty())
        }
    }

    // ---- A notification ----

    @Test fun aNotificationOpensItsCard() = test {
        val lead = item("alma:lead", "decide", 1, asks = listOf(ask("x", "alma:kid1", listOf("One")), ask("y", "herdr:w1:p2", listOf("Two"))))
        with("a" to Mac(listOf(lead)), "b" to Mac(listOf(item("herdr:w1:p2", at = now)))) {
            assertTrue(open("a", "herdr:w1:p2"))
            assertEquals("alma:lead", current?.item?.key)
            assertEquals("the thread that asks", "y", ask?.askId)
            assertTrue(open("b", "herdr:w1:p2"))
            assertEquals("b", current?.computer)
            assertFalse(open("b", "alma:nowhere"))
        }
    }

    @Test fun whatLeftTakesItsNotificationsAlong() = test {
        val mac = Mac(listOf(item("alma:q1", "decide", 1), item("alma:q2", "decide", 2)))
        with("a" to mac) {
            val went = ArrayList<String>()
            left = { went += keys(it) }
            mac.set(listOf(item("alma:q2", "decide", 2)))
            refresh()
            assertEquals("answered on the computer", listOf("alma:q1"), went)
            use(emptyList())
            assertEquals("a computer that left answered nothing", listOf("alma:q1"), went)
        }
    }

    // ---- Cards and pull requests ----

    @Test fun whatWaitsInARowIsRead() {
        val i = InboxItem.from(
            item("herdr:w1:p1", at = 1).with("source", "herdr").with("kind", "card").with("seen", true)
                .with("card", JsonValue.of("id" to "c1", "boardId" to "b1", "board" to "Release", "title" to "Ship it"))
                .with("pr", JsonValue.of("number" to 7, "url" to "u", "title" to "T", "need" to "fail"))
                .with("open", JsonValue.of("paneId" to "w1:p1")),
        )!!
        assertEquals(InboxItem.Kind.Card, i.kind)
        assertTrue(i.seen && i.stays)
        assertEquals("c1", i.card?.id)
        assertTrue(i.pr!!.broken)
        assertEquals("Open Chat", i.openTitle)
        assertEquals("Keep in Review", i.doneTitle)
        val alone = InboxItem.from(item("card:c2", at = 1).with("source", "board").with("open", JsonValue.of("boardId" to "b1", "cardId" to "c2")))!!
        assertEquals(InboxItem.Source.Board, alone.source)
        assertEquals("Open Card", alone.openTitle)
    }

    @Test fun workThatWasLookedAtStaysAndIsQuiet() = test {
        val mac = Mac(listOf(work("alma:c", now, card = "k1"), item("alma:r", at = now - 1)))
        with("a" to mac) {
            assertEquals(2, news(InboxPart.Review))
            open(parts.review[0])
            until { loadedCard() }
            now += 2_000
            move(1)
            assertEquals("alma:r", current?.item?.key)
            until { parts.review.any { it.item.seen } }
            assertEquals(listOf("/api/inbox/read"), mac.sent.map { it.path })
            assertEquals(true, mac.sent[0].body?.get("seen")?.bool)
            assertEquals("what is new comes first", listOf("alma:r", "alma:c"), keys(parts.review))
            assertEquals(1, news(InboxPart.Review))
            assertNull("nothing left, so there is nothing to take back", undo)
        }
    }

    @Test fun onlyLookedAtWorkIsNoDot() = test {
        with("a" to Mac(listOf(work("alma:p", now, pr = 7, seen = true)))) {
            assertEquals(listOf("alma:p"), keys(parts.review))
            assertEquals(InboxBadge(), badge)
            assertEquals(0, news(InboxPart.Review))
        }
    }

    @Test fun markAllReadLeavesTheWork() = test {
        val mac = Mac(listOf(work("alma:p", now, pr = 7), item("alma:r", at = now - 1)))
        with("a" to mac) {
            readAll()
            until { mac.sent.size == 2 && parts.review.size == 1 && parts.review[0].item.seen }
            assertEquals(listOf("alma:p"), keys(parts.review))
            readAll()
            delay(50)
            assertEquals("told once", 2, mac.sent.size)
        }
    }

    @Test fun aLookThatDidNotArriveIsToldAgain() = test {
        val mac = Mac(listOf(work("alma:p", now, pr = 7)))
        with("a" to mac) {
            mac.refuse = 500
            seen("a", "alma:p")
            until { mac.sent.size == 1 }
            delay(50)
            assertFalse(parts.review[0].item.seen)
            seen("a", "alma:p")
            until { parts.review[0].item.seen }
            assertEquals(2, mac.sent.size)
        }
    }

    @Test fun puttingWorkAwayTakesItOut() = test {
        val mac = Mac(listOf(work("alma:c", now, card = "k1")))
        with("a" to mac) {
            done(parts.review[0])
            assertTrue(parts.review.isEmpty())
            until { mac.sent.size == 1 }
            assertNull("not only looked at", mac.sent[0].body?.get("seen"))
            assertNotNull(undo)
        }
    }

    @Test fun workKeptUnreadIsNewAgain() = test {
        val mac = Mac(listOf(work("alma:c", now, card = "k1", seen = true)))
        with("a" to mac) {
            keepUnread(parts.review[0])
            until { parts.review.firstOrNull()?.item?.seen == false }
            assertEquals(true, mac.sent[0].body?.get("unread")?.bool)
        }
    }

    @Test fun acceptingACardGoesOnToTheNext() = test {
        val mac = Mac(listOf(work("alma:c", now, card = "k1"), item("alma:r", at = now - 1)))
        with("a" to mac) {
            open(parts.review[0])
            val card = current!!.item.card!!
            assertFalse("a tap meant for the card before", accept(card))
            now += 1_000
            assertTrue(accept(card))
            assertEquals(listOf("/api/inbox/card"), mac.sent.map { it.path })
            assertEquals("done", mac.sent[0].body?.get("do")?.string)
            assertEquals("alma:r", current?.item?.key)
            assertNull(sending)
        }
    }

    @Test fun sentBackWithWordsItsPullRequestStays() = test {
        val mac = Mac(listOf(work("alma:c", now, card = "k1", pr = 7), item("alma:r", at = now - 1)))
        with("a" to mac) {
            val r = parts.review[0]
            open(r)
            now += 1_000
            val card = r.item.card!!
            keepMissing("Dark mode", r)
            assertEquals("Dark mode", missing(r))
            mac.refuse = 409
            assertFalse(sendBack(card, "Dark mode"))
            assertNotNull(failure)
            assertEquals("not lost", "Dark mode", missing(r))
            assertEquals(r.id, current?.id)
            assertTrue(sendBack(card, "Dark mode"))
            assertEquals("send", mac.sent[1].body?.get("do")?.string)
            assertEquals("Dark mode", mac.sent[1].body?.get("text")?.string)
            assertEquals("", missing(r))
            assertEquals("on to the next, though the row is still there", "alma:r", current?.item?.key)
            assertNull(parts.review.first { it.item.key == "alma:c" }.item.card)
        }
    }

    @Test fun theLastCardAcceptedGoesBackToTheList() = test {
        with("a" to Mac(listOf(work("card:k1", now, card = "k1")))) {
            open(parts.review[0])
            now += 1_000
            assertTrue(accept(current!!.item.card!!))
            assertNull(current)
        }
    }

    // ---- What was read ----

    @Test fun whatWasReadIsKeptUnderTheList() = test {
        with(
            "a" to Mac(listOf(item("alma:r1", at = now)), listOf(item("alma:p1", at = now).read(1), item("alma:p2", at = 1).read(2))),
            "b" to Mac(emptyList(), listOf(item("alma:p3", at = 1).read(3))),
        ) {
            assertEquals("of every computer, the last read first", listOf("alma:p3", "alma:p2", "alma:p1"), keys(parts.past))
            assertEquals("none of it waits", listOf("alma:r1"), keys(parts.all))
            assertFalse(isOpen(InboxPart.Past))
            assertEquals(listOf("alma:r1"), keys(deck))
            assertEquals(0, news(InboxPart.Past))
            done(parts.review[0])
            until { parts.past.size == 4 }
            assertEquals(InboxBadge(), badge)
            assertTrue(parts.isEmpty)
        }
    }

    @Test fun readAgainAndPutBack() = test {
        val mac = Mac(listOf(item("alma:r1", at = now)), listOf(item("alma:p1", at = now).read(2), item("alma:p2", at = now).read(1, back = false)))
        with("a" to mac) {
            fold(InboxPart.Past)
            open(parts.past[0])
            until { detail(current!!, null)?.value != null }
            assertEquals(1, position?.first)
            assertFalse("what waits isn't come upon from here", canMove(-1))
            assertTrue(canMove(1))
            now += 5_000
            later(parts.past[0], Instant.ofEpochMilli(now))
            done(parts.past[0])
            putBack(parts.past[1])
            move(1)
            assertEquals("alma:p2", current?.item?.key)
            assertTrue("looking at it again changes nothing", mac.sent.isEmpty())
            open(parts.past[0])
            putBack(parts.past[0])
            until { parts.review.size == 2 }
            assertEquals(listOf("/api/inbox/read"), mac.sent.map { it.path })
            assertEquals(true, mac.sent.last().body?.get("unread")?.bool)
            assertEquals("the card stays", "alma:p1", current?.item?.key)
            assertEquals("as one that waits", InboxItem.Group.Review, current?.item?.group)
            assertFalse(elsewhere)
            now += 5_000
            close()
            assertEquals("and leaving it doesn't read it again", 1, mac.sent.size)
        }
    }

    @Test fun aReadChatDoesNotComeUpByItself() = test {
        val mac = Mac(listOf(item("alma:r1", at = now), item("alma:r2", at = now - 1)), listOf(item("alma:p1", at = now).read(2)))
        with("a" to mac) {
            fold(InboxPart.Past)
            open(parts.review[1])
            assertFalse("the last that waits is the last", canMove(1))
            done(parts.review[1])
            assertEquals("alma:r1", current?.item?.key)
            assertFalse(hasMore)
            done(parts.review[0])
            assertNull(current)
        }
    }
}

/** The same row, read. */
private fun JsonValue.read(at: Long, back: Boolean = true): JsonValue =
    with("group", "read").with("asks", emptyList<JsonValue>()).with("readAt", at).with("back", back)

private fun JsonValue.with(key: String, value: Any?): JsonValue =
    JsonValue.Obj((this as JsonValue.Obj).value + (JsonValue.of(key to value) as JsonValue.Obj).value)
