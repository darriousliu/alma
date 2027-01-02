package me.yetone.alma.personal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import me.yetone.alma.agents.UndoNote
import me.yetone.alma.networking.AlmaApi
import me.yetone.alma.networking.ApiError
import me.yetone.alma.networking.Backend
import me.yetone.alma.networking.BackendSocket
import me.yetone.alma.networking.HttpResponse
import me.yetone.alma.relay.RelayError
import me.yetone.alma.relay.RelayResponseHead
import me.yetone.alma.relay.TunnelBody
import me.yetone.alma.support.AutoSave
import me.yetone.alma.support.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Bots that ask for a job, the form of a new one, and a page that saves by
 *  itself. Same cases as iOS's BotHiringTests. */
class BotHiringTest {
    private val mira = json(
        """{"id":"p1","slug":"mira","name":"Mira","status":"pending","avatar":"f:cloud:happy","color":"#8b5cf6",
        "description":"Designs Magpie's screens","reason":"Eleven chats about spacing.",
        "application":{"project":"Magpie","role":"designer","title":"Designer","duties":["Draw new screens"," ","Check releases"]}}""",
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private fun model() = BotsModel(scope).apply { note = {} }

    private suspend fun until(what: String, ok: () -> Boolean) {
        repeat(500) {
            if (ok()) return
            delay(10)
        }
        fail(what)
    }

    // MARK: Applicants

    @Test fun anApplicationIsRead() {
        val p = BotProposal.from(mira)!!
        assertEquals("Designer", p.position)
        assertEquals("Magpie", p.application?.project)
        assertEquals(listOf("Draw new screens", "Check releases"), p.application?.duties)
        for (line in listOf(p.applyingAs, p.forWhat)) {
            assertTrue(line, "Magpie" in line && "Designer" in line)
            assertFalse(line, "%" in line || "{" in line)
        }
        // One a bot proposed by itself, and one for no project.
        val plain = BotProposal.from(json("""{"id":"p2","status":"pending","input":{"name":"SecBot","slug":"sec"}}"""))!!
        assertNull(plain.application)
        assertEquals("SecBot", plain.forWhat)
        assertFalse("%" in plain.applyingAs)
    }

    @Test fun hiringSendsOnlyWhatWasChanged() {
        val p = BotProposal.from(mira)!!
        val d = BotDraft(p)
        assertEquals(emptyMap<String, JsonValue>(), p.overrides(d))
        val own = d.copy(name = " Mia ", model = "p1:m")
        assertEquals(mapOf("name" to JsonValue.Str("Mia"), "model" to JsonValue.Str("p1:m")), p.overrides(own))
        // An emptied name is the one it applied with.
        assertNull(p.overrides(own.copy(name = "  "))["name"])
    }

    @Test fun hiredItIsABotWithItsChatAtOnce() = runBlocking {
        val mac = HiringMac(mira)
        val api = AlmaApi(mac)
        val m = model()
        m.refresh(api)
        val p = m.pendingProposals.first()
        assertEquals("dm-mira", m.hire(p, mapOf("name" to JsonValue.Str("Mia")), api))
        assertEquals(emptyList<BotProposal>(), m.pendingProposals)
        assertEquals(listOf("Alma", "Mia"), m.bots.map { it.name })
        assertEquals(listOf("approve Mia"), mac.decided)
    }

    @Test fun aRefusedOneIsGoneAndCanBeTakenBack() = runBlocking {
        val mac = HiringMac(mira)
        val api = AlmaApi(mac)
        val m = model()
        m.refresh(api)
        val p = m.pendingProposals.first()
        val notes = CopyOnWriteArrayList<UndoNote>()
        m.refuse(p, api) { notes += it }
        assertEquals("gone before the computer answers", emptyList<BotProposal>(), m.pendingProposals)
        until("said") { notes.size == 1 }
        assertTrue("Mira" in notes[0].text)
        assertEquals("no bot is made", 1, m.bots.size)
        // On the model's own thread, as a tap is: the read that follows the
        // refusal can't land in the middle of it.
        withContext(scope.coroutineContext) {
            notes[0].undo!!()
            assertEquals(listOf("p1"), m.pendingProposals.map { it.id })
        }
        until("reopened") { mac.decided == listOf("deny", "reopen") }
        m.refresh(api)
        until("back") { m.pendingProposals.map { it.id } == listOf("p1") }
    }

    @Test fun aRefusalThatFailsBringsItBack() = runBlocking {
        val mac = HiringMac(mira)
        val api = AlmaApi(mac)
        val m = model()
        m.refresh(api)
        mac.down = true
        val notes = CopyOnWriteArrayList<UndoNote>()
        m.refuse(m.pendingProposals.first(), api) { notes += it }
        until("said") { notes.size == 1 }
        assertNull(notes[0].undo)
        assertEquals(listOf("p1"), m.pendingProposals.map { it.id })
    }

    // MARK: A new bot's form

    @Test fun aRoleFillsWhatNobodyTyped() {
        val dev = BotTemplate.from(json("""{"id":"t1","name":"Developer","description":"Writes code","avatar":"f:hex:focus","color":"#3b82f6"}"""))!!
        val art = BotTemplate.from(json("""{"id":"t2","name":"Designer","description":"Draws","avatar":"f:orb:calm","color":"#8b5cf6"}"""))!!
        var f = BotNewForm(BotDraft(avatar = "f:egg:wink", color = "#111111"))
        assertFalse(f.ready)
        f = f.pick(dev)
        assertEquals("Developer", f.draft.name)
        assertEquals("f:hex:focus", f.draft.avatar)
        f = f.copy(draft = f.draft.copy(name = "Otto")).pick(art)
        assertEquals("a typed name stays", "Otto", f.draft.name)
        assertEquals("Draws", f.draft.description)
        // Tapped again it is let go, and the face it opened with is back.
        f = f.pick(art)
        assertNull(f.template)
        assertEquals("Otto", f.draft.name)
        assertEquals("", f.draft.description)
        assertEquals("f:egg:wink", f.draft.avatar)
    }

    @Test fun aRoleFileAndATemplateExcludeEachOther() {
        val dev = BotTemplate.from(json("""{"id":"t1","name":"Developer"}"""))!!
        val role = BotRole.from(json("""{"name":"Reality Checker","description":"Asks for proof","source":"user"}"""))!!
        var f = BotNewForm().pick(dev).pick(role)
        assertNull(f.template)
        assertEquals("Reality Checker", f.draft.name)
        assertNotNull(f.body["role"])
        f = f.pick(dev)
        assertNull(f.role)
        assertNull(f.body["role"])
    }

    // MARK: A page that saves by itself

    private fun bot(more: String = "") = BotProfile.from(json("""{"id":"mia","slug":"mia","name":"Mia","enabled":true$more}"""))!!

    private fun page(b: BotProfile): AutoSave<BotDraft> {
        val d = BotDraft(b)
        return AutoSave(d, d, scope, tidy = { n, s -> n.over(s) }, merge = { n, was, new -> n.rebased(was, new) })
    }

    @Test fun onlyWhatChangedIsSentAndOnlyOnce() = runBlocking {
        val p = page(bot())
        val sent = CopyOnWriteArrayList<Map<String, JsonValue>>()
        p.send = { v, was -> sent += v.patch(was); v }
        p.flush()
        p.finished()
        assertEquals(0, sent.size)
        p.now = p.now.copy(description = " Draws ")
        repeat(2) {
            p.flush()
            p.finished()
        }
        assertEquals(listOf(mapOf("description" to JsonValue.Str("Draws"))), sent.toList())
        p.settle()
        assertEquals("Draws", p.now.description)
    }

    @Test fun anEmptiedNameIsNotSentAndComesBack() = runBlocking {
        val p = page(bot())
        var sent = 0
        p.send = { v, _ -> sent++; v }
        p.now = p.now.copy(name = " ")
        p.flush()
        p.finished()
        assertEquals(0, sent)
        p.settle()
        assertEquals("Mia", p.now.name)
    }

    /** Postmortem 475: what the computer says never takes back what is typed. */
    @Test fun anOlderReadTakesNothingBack() = runBlocking {
        val p = page(bot())
        p.send = { v, _ -> v }
        val asked = p.asking()
        p.now = p.now.copy(name = "Mina")
        p.read(BotDraft(bot()), asked)
        assertEquals("Mina", p.now.name)
        p.flush()
        p.finished()
        p.read(BotDraft(bot()), asked)
        assertEquals("asked for before the save", "Mina", p.now.name)
        assertEquals("Mina", p.saved?.name)
    }

    /** Changed on the computer while a field is being typed in here: the typed
     *  one stays, the other follows, and the next save leaves it alone. */
    @Test fun whatNobodyTouchedFollowsTheComputer() = runBlocking {
        val p = page(bot())
        val sent = CopyOnWriteArrayList<Map<String, JsonValue>>()
        p.send = { v, was -> sent += v.patch(was); v }
        p.now = p.now.copy(name = "Mina")
        p.read(BotDraft(bot(""","description":"Draws","model":"p1:m"""")))
        assertEquals("Mina", p.now.name)
        assertEquals("Draws", p.now.description)
        p.flush()
        p.finished()
        assertEquals(listOf(mapOf("name" to JsonValue.Str("Mina"))), sent.toList())
    }

    @Test fun aRefusedValueStaysAndIsNotSentAgain() = runBlocking {
        val p = page(bot())
        var sent = 0
        p.send = { _, _ -> sent++; throw ApiError(409, "taken") }
        p.now = p.now.copy(slug = "alma")
        repeat(2) {
            p.flush()
            p.finished()
        }
        assertEquals(1, sent)
        assertEquals("alma", p.now.slug)
        assertNotNull(p.error)
        p.now = p.now.copy(slug = "mina")
        p.flush()
        p.finished()
        assertEquals(2, sent)
    }

    @Test fun anUnreadFileIsNeverWritten() = runBlocking {
        val t = AutoSave("", scope = scope)
        var sent = 0
        t.send = { v, _ -> sent++; v }
        t.now = "x"
        t.flush()
        t.finished()
        assertEquals(0, sent)
    }

    /** Typed on while it was being sent: the rest goes too. */
    @Test fun typingDuringASaveIsSentAfterIt() = runBlocking {
        val t = AutoSave("", "", scope)
        val sent = CopyOnWriteArrayList<String>()
        t.send = { v, _ ->
            sent += v
            if (sent.size == 1) t.now = "ab"
            null
        }
        t.now = "a"
        t.flush()
        t.finished()
        assertEquals(listOf("a", "ab"), sent.toList())
        assertEquals("ab", t.saved)
        assertEquals("ab", t.now)
    }
}

private fun json(s: String) = JsonValue.parse(s)!!

/** A computer with Alma and one applicant. */
private class HiringMac(private val applicant: JsonValue) : Backend {
    @Volatile var down = false
    @Volatile private var waiting = true
    @Volatile private var hired: Map<String, Any?>? = null
    val decided = CopyOnWriteArrayList<String>()
    override val displayName = "Test"
    override val isEncrypted = false

    private fun ok(v: Any?) = HttpResponse(200, mapOf("content-type" to "application/json"), JsonValue.wrap(v).encoded())

    override suspend fun request(method: String, path: String, headers: Map<String, String>, body: ByteArray?): HttpResponse {
        val sent = body?.let { JsonValue.parse(it.decodeToString()) }
        val broken = HttpResponse(500, emptyMap(), ByteArray(0))
        if (down && method == "POST") return broken
        return when ("$method ${path.substringBefore('?')}") {
            "GET /api/bots" -> ok(mapOf(
                "bots" to listOfNotNull(mapOf("id" to "alma", "slug" to "alma", "name" to "Alma", "isDefault" to true, "enabled" to true), hired),
                "templates" to listOf(mapOf("id" to "t", "name" to "T")),
                "proposals" to if (waiting) listOf(applicant) else emptyList(),
                "recruiting" to mapOf("enabled" to true, "looking" to false, "outcome" to "applied"),
            ))
            "GET /api/rooms" -> ok(mapOf("rooms" to emptyList<Any>()))
            "GET /api/groups/targets" -> ok(mapOf("targets" to emptyList<Any>(), "memberships" to emptyList<Any>(), "bindings" to emptyList<Any>()))
            "POST /api/bots/proposals/p1" -> {
                val decision = sent?.get("decision")?.string.orEmpty()
                val name = sent?.get("overrides")?.get("name")?.string
                waiting = decision == "reopen"
                decided += listOfNotNull(decision, name).joinToString(" ")
                if (decision != "approve") return ok(mapOf("proposal" to applicant))
                val made = mapOf("id" to "mira", "slug" to "mira", "name" to (name ?: "Mira"), "enabled" to true, "dmThreadId" to "dm-mira")
                hired = made
                ok(mapOf("proposal" to applicant, "bot" to made))
            }
            else -> broken
        }
    }

    override suspend fun stream(method: String, path: String, headers: Map<String, String>, body: ByteArray?): Pair<RelayResponseHead, TunnelBody> = throw RelayError.NotConnected()
    override suspend fun socket(path: String): BackendSocket = throw RelayError.NotConnected()
    override suspend fun shutdown() {}
}
