package me.yetone.alma.agents

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.yetone.alma.networking.Backend
import me.yetone.alma.networking.BackendSocket
import me.yetone.alma.networking.HttpResponse
import me.yetone.alma.relay.RelayResponseHead
import me.yetone.alma.relay.SocketMessage
import me.yetone.alma.relay.TunnelBody
import me.yetone.alma.support.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/** The subagents at work as a tree: the chat's own and those the computer
 *  found under them (postmortem/906). The same cases as iOS's
 *  SubagentTreeTests and the desktop's subagents_test.go. */
class SubagentTreeTest {
    private val t0 = Instant.parse("2027-01-02T09:00:00Z")

    private fun js(id: String, started: Long, parent: String? = null, ended: Long? = null): String {
        val more = (parent?.let { ""","parent":"$it"""" } ?: "") + (ended?.let { ""","ended":"${t0.plusSeconds(it)}"""" } ?: "")
        return """{"id":"m-$id","kind":"tool","time":"${t0.plusSeconds(started)}","tool":{"id":"$id","name":"Agent","done":${ended != null},"input":{"description":"job $id"}}$more}"""
    }

    private fun tree(vararg rows: String) = NestedSubagent.list(JsonValue.parse("[${rows.joinToString(",")}]"))
    private fun own(id: String, started: Long) = HerdrChatItem.from(JsonValue.parse(js(id, started))!!)!!

    /** The rows as "depth id[*]", * for waiting, then $ last and the
     *  steps running past. */
    private fun shape(own: List<HerdrChatItem>, nested: List<NestedSubagent>) = SubagentNode.rows(own, nested).map { r ->
        "${r.depth} ${r.id}" + (if (r.waiting) "*" else "") + (if (r.last) "$" else "") + r.past.sorted().joinToString("") { "|$it" }
    }

    @Test fun theChatsOwnAlone() {
        assertEquals(emptyList<String>(), shape(emptyList(), emptyList()))
        assertEquals(listOf("0 a", "0 b$"), shape(listOf(own("a", 0), own("b", 5), own("a", 9)), emptyList()))
    }

    @Test fun oneWaitsForTheTwoItStarted() {
        // The chat has p as returned already: only the tree still has it.
        val tree = tree(js("p", 0, ended = 60), js("i", 20, "p"), js("d", 22, "p"))
        assertEquals(listOf("0 p*", "1 i", "1 d$", "0 q$"), shape(listOf(own("q", 100)), tree))
        // And among the chat's own by when it started.
        assertEquals(listOf("0 o", "0 p*", "1 i", "1 d$", "0 q$"), shape(listOf(own("o", -10), own("q", 100)), tree))
        // The chat still has it running: one row, and it waits.
        assertEquals(listOf("0 p*", "1 i", "1 d$", "0 q$"), shape(listOf(own("p", 0), own("q", 100)), tree))
    }

    @Test fun stepsFurtherIn() {
        assertEquals(
            listOf("0 p*$", "1 a*", "2 a1|1", "2 a2$|1", "1 b$"),
            shape(emptyList(), tree(js("p", 0, ended = 60), js("a", 1, "p", ended = 50), js("a1", 2, "a"), js("a2", 3, "a"), js("b", 4, "p"))),
        )
        // Past the third step they stand beside the one that started them.
        assertEquals(
            listOf("0 p*$", "1 a*$", "2 b*$", "3 c*", "3 d$"),
            shape(emptyList(), tree(js("p", 0, ended = 1), js("a", 1, "p", ended = 2), js("b", 2, "a", ended = 3), js("c", 3, "b", ended = 4), js("d", 4, "c"))),
        )
    }

    @Test fun oddTrees() {
        // A parent that isn't there, one told twice, one naming itself.
        assertEquals(listOf("0 x", "0 y$"), shape(emptyList(), tree(js("x", 0, "gone"), js("x", 0), js("y", 1, "y"))))
        assertEquals(emptyList<NestedSubagent>(), NestedSubagent.list(null))
        assertEquals(emptyList<NestedSubagent>(), tree("""{"id":"m","kind":"assistant","text":"hi"}""", "\"no\""))
    }

    @Test fun oneWaitingStopsItsClock() {
        val rows = SubagentNode.rows(listOf(own("p", 0)), tree(js("p", 2, ended = 62), js("a", 3, "p")))
        // The chat's own time stands.
        assertEquals(t0, rows[0].started)
        assertEquals(t0.plusSeconds(62), rows[0].ended)
        assertNull(rows[1].ended)
    }

    private class Socket : BackendSocket {
        private val ch = Channel<SocketMessage>(Channel.UNLIMITED)
        override val messages: ReceiveChannel<SocketMessage> = ch
        override suspend fun send(text: String) {}
        override suspend fun close() { ch.close() }
        fun emit(json: String) { ch.trySend(SocketMessage.Text(json)) }
        fun drop() { ch.close() }
    }

    private class Server(@Volatile var tree: String?) : Backend {
        val sockets = CopyOnWriteArrayList<Socket>()
        override val displayName = "scripted"
        override val isEncrypted = true
        override suspend fun request(method: String, path: String, headers: Map<String, String>, body: ByteArray?): HttpResponse {
            val more = tree?.let { ""","subagents":$it""" } ?: ""
            return HttpResponse(200, emptyMap(), """{"session_id":"s1","page":{"start":0,"end":10,"items":[{"id":"m1","kind":"assistant","text":"on it"}]}$more}""".toByteArray())
        }
        override suspend fun stream(method: String, path: String, headers: Map<String, String>, body: ByteArray?): Pair<RelayResponseHead, TunnelBody> =
            throw UnsupportedOperationException()
        override suspend fun socket(path: String): BackendSocket = Socket().also { sockets.add(it) }
        override suspend fun shutdown() {}
    }

    private suspend fun waitUntil(cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!cond() && System.currentTimeMillis() < deadline) delay(20)
    }

    @Test fun thePageAndItsEvents() = runBlocking {
        val two = "[${js("p", 0, ended = 60)},${js("a", 1, "p")}]"
        val server = Server(two)
        val model = AgentChatModel("p1")
        val job = launch { model.run(server) }
        fun ids() = model.nestedSubagents.map { it.tool.id }
        fun say(rows: String) = server.sockets.last().emit("""{"type":"subagents","subagents":$rows}""")
        try {
            waitUntil { ids() == listOf("p", "a") && server.sockets.isNotEmpty() }
            assertEquals("from the page", listOf("p", "a"), ids())
            say("[${js("p", 0, ended = 60)},${js("a", 1, "p")},${js("b", 2, "p")}]")
            waitUntil { ids() == listOf("p", "a", "b") }
            assertEquals("one more, live", listOf("p", "a", "b"), ids())
            say("[]")
            waitUntil { ids().isEmpty() }
            assertEquals("all done", emptyList<String>(), ids())
            say(two)
            waitUntil { ids() == listOf("p", "a") }
            // Back after a dropped link, and the page has none any more.
            server.tree = null
            val had = server.sockets.size
            server.sockets.last().drop()
            waitUntil { server.sockets.size > had && ids().isEmpty() }
            assertEquals("a page without any", emptyList<String>(), ids())
        } finally {
            job.cancelAndJoin()
        }
    }
}
