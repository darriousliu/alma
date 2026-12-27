package me.yetone.alma.chat

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import me.yetone.alma.agents.AgentComposerDrafts
import me.yetone.alma.agents.AgentPaneView
import me.yetone.alma.agents.AgentsModel
import me.yetone.alma.app.AlmaActivity
import me.yetone.alma.app.AppModel
import me.yetone.alma.app.LocalApp
import me.yetone.alma.design.LocalDark
import me.yetone.alma.design.ProvideGlass
import me.yetone.alma.networking.Backend
import me.yetone.alma.networking.BackendSocket
import me.yetone.alma.networking.HttpResponse
import me.yetone.alma.networking.ThreadEvent
import me.yetone.alma.networking.ThreadSocket
import me.yetone.alma.relay.SocketMessage
import me.yetone.alma.support.JsonValue
import me.yetone.alma.support.L10n
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A side chat's page: what it asks of the computer, what its turns may do,
 *  and what goes back to the chat it is beside. */
@RunWith(AndroidJUnit4::class)
class SideChatFlowTest {
    @get:Rule val rule = createEmptyComposeRule()

    /** A computer with a chat of two messages, and Claude done in a pane. */
    private class Computer(val knowsSideChats: Boolean = true) : Backend {
        class Asked(val method: String, val path: String, val body: JsonValue?)

        val asked = CopyOnWriteArrayList<Asked>()
        val frames = CopyOnWriteArrayList<JsonValue>()
        /** The side chats made, by id: their rows. */
        val made = LinkedHashMap<String, JsonValue>()
        var refusesChanges = false
        override val displayName = "Mac mini"
        override val isEncrypted = true

        private fun json(v: JsonValue, status: Int = 200) = HttpResponse(status, mapOf("content-type" to "application/json"), v.encoded())
        private val none = HttpResponse(404, mapOf("content-type" to "application/json"), """{"error":"Route not found"}""".toByteArray())
        private fun obj(s: String) = JsonValue.parse(s)!!
        private fun message(id: String, thread: String, role: String, text: String) = obj(
            """{"id":"$id","threadId":"$thread","createdAt":"2026-12-28T00:00:00.000Z","metadata":{},
               "message":{"role":"$role","parts":[{"type":"text","text":"$text","state":"done"}]}}""",
        )
        private fun row(id: String, title: String, path: List<String>, meta: Map<String, JsonValue>) = JsonValue.of(
            "id" to id, "title" to title, "createdAt" to "2026-12-28T00:00:00.000Z", "updatedAt" to "2026-12-28T00:00:00.000Z",
            "metadata" to JsonValue.Obj(meta + mapOf("activePath" to JsonValue.Arr(path.map { JsonValue.Str(it) }))),
        )
        private fun with(row: JsonValue, messages: List<JsonValue>) =
            JsonValue.Obj(row.obj!! + mapOf("messages" to JsonValue.Arr(messages), "messagesTotal" to JsonValue.wrap(messages.size), "messagesOffset" to JsonValue.wrap(0)))

        override suspend fun request(method: String, path: String, headers: Map<String, String>, body: ByteArray?): HttpResponse {
            val said = body?.let { JsonValue.parse(it) }
            asked += Asked(method, path, said)
            val plain = path.substringBefore('?')
            val id = Regex("^/api/threads/([^/]+)$").find(plain)?.groupValues?.get(1)
            return when {
                plain == "/api/threads/main/branch" -> {
                    val meta = if (!knowsSideChats) emptyMap()
                    else mapOf("side" to JsonValue.of("parent" to "main", "base" to 2, "run" to (said?.get("side")?.get("run")?.bool ?: false)))
                    json(row("side-1", said?.get("title")?.string ?: "", listOf("c1", "c2"), meta).also { made["side-1"] = it }, 201)
                }
                method == "POST" && plain == "/api/threads" -> {
                    val about = said?.get("sideChat")
                    val meta = if (!knowsSideChats || about == null) emptyMap() else mapOf(
                        "sideChat" to about,
                        "side" to JsonValue.of("parent" to SideAgent.from(about)!!.parent, "base" to 0, "run" to (said["side"]?.get("run")?.bool ?: false)),
                    )
                    json(row("side-2", said?.get("title")?.string ?: "", emptyList(), meta).also { made["side-2"] = it }, 201)
                }
                method == "GET" && id == "main" -> json(with(row("main", "Release notes", listOf("m1", "m2"), emptyMap()), listOf(
                    message("m1", "main", "user", "Why does the archive fail on CI?"),
                    message("m2", "main", "assistant", "The script writes to /tmp, which the sandbox refuses. It now uses the build folder."),
                )))
                method == "GET" && id in made -> json(with(made.getValue(id!!), if (id == "side-1") listOf(
                    message("c1", id, "user", "Why does the archive fail on CI?"), message("c2", id, "assistant", "The script writes to /tmp."),
                ) else emptyList()))
                method == "PUT" && id in made -> if (refusesChanges) json(obj("""{"error":"The database is locked"}"""), 500) else json(made.getValue(id!!))
                method == "DELETE" && id in made -> { made.remove(id); json(obj("""{"success":true}""")) }
                plain == "/api/side-chats" -> if (!knowsSideChats) none else json(obj(
                    """[{"id":"side-0","title":"Which folder is it?","parent":"main","base":2,"run":false,"isGenerating":false,"updatedAt":"2026-12-27T00:00:00.000Z"}]""",
                ))
                plain == "/api/refs/snippets" -> json(obj("""{"id":"s1","uri":"alma://snippet/s1"}"""), 201)
                plain == "/api/herdr/chat/context" -> json(obj("""{"session_id":"s-p3","text":"# The session so far","items":2}"""))
                plain == "/api/herdr/chat" -> json(JsonValue.of("session_id" to "s-p3", "page" to JsonValue.of(
                    "start" to 0, "end" to 2000,
                    "items" to JsonValue.Arr(listOf(
                        JsonValue.of("id" to "c1", "kind" to "user", "text" to "Fix the archive on CI."),
                        JsonValue.of("id" to "c2", "kind" to "assistant", "text" to "Done. The archive goes to the build folder now."),
                    )),
                )))
                plain == "/api/herdr/info" -> json(obj("""{"online":true}"""))
                else -> none
            }
        }

        override suspend fun stream(method: String, path: String, headers: Map<String, String>, body: ByteArray?) = throw IllegalStateException("offline")

        override suspend fun socket(path: String): BackendSocket {
            val herdr = path.startsWith("/ws/herdr?")
            val ch = Channel<SocketMessage>(Channel.UNLIMITED)
            if (herdr) ch.trySend(SocketMessage.Text(
                """{"type":"snapshot","seq":1,"snapshot":{"version":"0.9.0",
                    "workspaces":[{"workspace_id":"w1","label":"alma","tab_count":1}],
                    "tabs":[{"tab_id":"t3","workspace_id":"w1","number":1,"label":"Archive","agent_status":"done"}],
                    "panes":[{"pane_id":"p3","tab_id":"t3","workspace_id":"w1","agent":"claude","agent_status":"done","cwd":"/work/alma",
                              "turn_title":"Fix the archive","agent_session":{"agent":"claude","kind":"id","value":"s-p3"}}]}}""",
            ))
            return object : BackendSocket {
                override val messages = ch
                override suspend fun send(text: String) { if (!herdr) JsonValue.parse(text)?.let { frames += it } }
                override suspend fun close() { ch.close() }
            }
        }

        override suspend fun shutdown() {}

        fun prompts() = asked.filter { it.path.startsWith("/api/herdr/rpc") && it.body?.get("method")?.string == "agent.prompt" }
            .map { it.body!!["params"]?.get("text")?.string.orEmpty() }
        fun turns() = frames.filter { it["type"]?.string == "generate_response" }.map { it["data"]!! }
        fun asked(method: String, path: String) = asked.filter { it.method == method && it.path.substringBefore('?') == path }
    }

    private val ins = InstrumentationRegistry.getInstrumentation()
    private var live: ThreadSocket? = null
    private var agents: AgentsModel? = null

    private lateinit var language: String

    @Before fun moves() {
        shell("settings put global animator_duration_scale 1")
        main { language = L10n.choice; L10n.set(L10n.EN) }
    }

    @After fun close() {
        runBlocking { live?.stop() }
        agents?.stop()
        main { L10n.set(language) }
        AgentComposerDrafts.save(null, "p3", "", emptyList())
    }

    private fun appOn(computer: Computer): AppModel {
        val socket = ThreadSocket(computer)
        live = socket
        runBlocking { socket.start() }
        until("the link is up") { socket.isConnected }
        lateinit var app: AppModel
        ins.runOnMainSync {
            app = AppModel()
            app.useBackendForTesting(computer, asBackend = true, live = socket)
        }
        return app
    }

    private fun until(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!ok()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(50) }
    }

    private fun shown(what: String) = rule.onAllNodes(hasText(what, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun awaitShown(what: String) = rule.waitUntil(what, 15_000) { shown(what) }
    private fun field() = rule.onAllNodes(hasSetTextAction()).onLast()
    private fun written() = field().fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
    private fun send(words: String) {
        field().performTextInput(words)
        rule.onAllNodes(hasContentDescription("Send")).onLast().performClick()
    }

    /** The computer's answer to the turn under way in [model]. */
    private fun answer(model: ThreadModel, id: String, text: String, asked: String? = null, asks: String = "") = ins.runOnMainSync {
        fun row(id: String, role: String, words: String, meta: String) = model.handle(ThreadEvent.local("message_added", JsonValue.parse(
            """{"id":"$id","threadId":"${model.threadId}","createdAt":"${Instant.now()}","metadata":$meta,
               "message":{"role":"$role","parts":[{"type":"text","text":${JsonValue.Str(words).encoded().decodeToString()},"state":"done"}]}}""",
        )!!))
        if (asked != null) row("u-$id", "user", asks, """{"optimisticId":"$asked"}""")
        row(id, "assistant", text, "{}")
        model.handle(ThreadEvent.local("thread_generating", JsonValue.parse("""{"isGenerating":false}""")!!))
    }

    private var dark by mutableStateOf(false)
    private fun tagged(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun page(app: AppModel, content: @Composable () -> Unit, then: () -> Unit) {
        ActivityScenario.launch(AlmaActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                a.setContent { CompositionLocalProvider(LocalApp provides app, LocalDark provides dark) { ProvideGlass(content = content) } }
            }
            rule.waitUntil("the page", 20_000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            then()
        }
    }

    /** As someone reading Chinese in the dark has it. */
    private fun shotInChinese(name: String) {
        main { dark = true; L10n.set(L10n.ZH) }
        rule.waitForIdle()
        Thread.sleep(700)
        shot(name)
        main { dark = false; L10n.set(L10n.EN) }
        rule.waitForIdle()
    }

    private fun <T> main(f: () -> T): T {
        var out: Result<T>? = null
        ins.runOnMainSync { out = runCatching(f) }
        return out!!.getOrThrow()
    }

    @Test fun besideAChat() {
        val computer = Computer()
        val app = appOn(computer)
        val chat = main { app.threadModel("main") }
        until("the chat is read") { main { chat.loaded && chat.messages.size == 2 } }
        var open by mutableStateOf<SideChatAsk?>(main { SideChatAsk.beside(app, chat) })
        page(app, {
            ChatView(app, chat)
            open?.let { SideChatSheet(it) { open = null } }
        }) {
            rule.waitUntil("the side chat", 10_000) { tagged("sideChatPage") }
            awaitShown("Which folder is it?")
            shot("side-empty")
            assertTrue("nothing is made until something is asked", computer.made.isEmpty())

            send("Which folder is that?")
            until("the question went out") { computer.turns().isNotEmpty() }
            val branch = computer.asked("POST", "/api/threads/main/branch").single().body!!
            assertEquals("m2", branch["targetMessageId"]?.string)
            assertEquals("Which folder is that?", branch["title"]?.string)
            assertEquals(false, branch["side"]?.get("run")?.bool)
            val first = computer.turns().single()
            assertEquals("side-1", first["threadId"]?.string)
            assertEquals(true, first["readOnly"]?.bool)
            assertEquals(listOf("Read", "Grep", "Glob"), first["tools"]?.array?.map { it.string })

            val side = main { app.openThreadModel("side-1") }!!
            val mine = main { side.messages.last { it.role == MessageRole.User }.id }
            answer(side, "a1", "The build folder: `build/`, beside the script.", asked = mine, asks = "Which folder is that?")
            awaitShown("beside the script")
            rule.waitUntil("Bring Back", 5_000) { shown("Bring Back") }
            Thread.sleep(600)
            shot("side-answered")
            shotInChinese("side-answered-zh")
            assertEquals(listOf("u-a1", "a1"), main { side.sideOwn(side.messages) }.map { it.id })

            // Let it run commands: kept with the thread, and the next turn is free.
            rule.onNode(hasText("Can run commands"), useUnmergedTree = true).performClick()
            until("the switch is kept") { computer.asked("PUT", "/api/threads/side-1").isNotEmpty() }
            val put = computer.asked("PUT", "/api/threads/side-1").last().body!!
            assertEquals(true, put["skipUpdatedAt"]?.bool)
            assertEquals(SideRecord("main", 2, true), SideRecord.from(put["metadata"]?.get("side")))
            send("List it")
            until("the second question went out") { computer.turns().size == 2 }
            assertNull(computer.turns().last()["readOnly"])
            answer(side, "a2", "`Alma.xcarchive`, and nothing else.")
            awaitShown("nothing else")
            rule.waitUntil("Bring Back", 5_000) { shown("Bring Back") }

            rule.onNode(hasTestTag("sideChatBringBack")).performClick()
            rule.waitUntil("the page is gone", 10_000) { !tagged("sideChatPage") }
            val kept = computer.asked("POST", "/api/refs/snippets").single().body!!
            assertEquals("side-1", kept["threadId"]?.string)
            val text = kept["text"]!!.string!!
            assertTrue(text, text.startsWith("User: Which folder is that?\n\nAssistant: The build folder"))
            assertFalse("the copies are not its own", text.contains("/tmp"))
            rule.waitUntil("the reference is in the composer", 5_000) { written().contains("Which folder is that?") }
            Thread.sleep(600)
            shot("side-brought-back")
        }
    }

    @Test fun aSwitchThatIsNotKeptGoesBack() {
        val computer = Computer()
        val app = appOn(computer)
        val chat = main { app.threadModel("main") }
        until("the chat is read") { main { chat.loaded } }
        val side = main { SideChatAsk.beside(app, chat, question = "Why?").also { it.begin(app, it.first) } }.first
        until("the question went out") { computer.turns().isNotEmpty() }
        computer.refusesChanges = true
        runBlocking(Dispatchers.Main) { side.allowCommands(true) }
        assertEquals(false, main { side.side!!.canRun })
        assertEquals("The database is locked", main { side.lastError })
    }

    private fun session(app: AppModel, computer: Computer): SideAgent {
        val a = main { AgentsModel(computer, CoroutineScope(SupervisorJob() + Dispatchers.Main)).also { app.useAgentsForTesting(it); it.start() } }
        agents = a
        until("herdr answered") { main { a.snapshot.panes.isNotEmpty() } }
        return main { app.sideAgent(a.snapshot.panes.single(), null, "Fix the archive") }!!
    }

    @Test fun aboutAnAgent() {
        val computer = Computer()
        val app = appOn(computer)
        val about = session(app, computer)
        assertEquals("agent:local:s-p3", about.parent)
        page(app, { AgentPaneView("p3") }) {
            awaitShown("The archive goes to the build folder now.")
            field().performTextInput("/si")
            awaitShown("Ask about this session without interrupting the agent")
            shotInChinese("side-agent-command-zh")
            field().performTextReplacement("/side What did it change?")
            rule.onAllNodes(hasContentDescription("Send")).onLast().performClick()
            rule.waitUntil("the side chat", 10_000) { tagged("sideChatPage") }
            until("the question went out") { computer.turns().isNotEmpty() }
            val made = computer.asked("POST", "/api/threads").single().body!!
            assertEquals(about.parent, SideAgent.from(made["sideChat"])!!.parent)
            val turn = computer.turns().single()
            assertEquals("side-2", turn["threadId"]?.string)
            assertEquals("# The session so far", turn["ephemeralContext"]?.string)
            assertEquals(true, turn["readOnly"]?.bool)
            assertTrue(computer.asked.any { it.path == "/api/herdr/chat/context?pane=p3&files=1" })
            assertTrue("the agent is not told", computer.asked.none { it.path.startsWith("/api/herdr/rpc") && it.body?.get("method")?.string == "agent.prompt" })

            val side = main { app.openThreadModel("side-2") }!!
            answer(side, "a1", "Only the archive script: it writes to the build folder now.", asked = main { side.messages.last { it.role == MessageRole.User }.id }, asks = "What did it change?")
            rule.waitUntil("Bring Back", 10_000) { shown("Bring Back") }
            Thread.sleep(1_200)
            shot("side-agent")
            rule.onNode(hasTestTag("sideChatBringBack")).performClick()
            rule.waitUntil("the page is gone", 10_000) { !tagged("sideChatPage") }
            awaitShown("From a side chat about this session:")
            Thread.sleep(600)
            shot("side-agent-back")
            field().performTextInput("Keep that")
            rule.onAllNodes(hasContentDescription("Send")).onLast().performClick()
            until("it goes to the agent with the next message") { computer.prompts().isNotEmpty() }
            val told = computer.prompts().single()
            assertTrue(told, told.contains("Only the archive script: it writes to the build folder now."))
            assertTrue(told, told.trimEnd().endsWith("Keep that"))
        }
    }

    /** An Alma that knows no side chats makes an ordinary chat of it, which
     *  would stand in the list and run anything. */
    @Test fun aComputerTooOldForOne() {
        val computer = Computer(knowsSideChats = false)
        val app = appOn(computer)
        val about = session(app, computer)
        val side = main { SideChatAsk.about(app, about, question = "What did it change?") { _, _ -> }.also { it.begin(app, it.first) } }.first
        until("the chat it made is gone again") { computer.asked("DELETE", "/api/threads/side-2").isNotEmpty() }
        until("it is said") { main { side.lastError } == "Update Alma on your computer to use side chats here." }
        assertTrue(computer.turns().isEmpty())
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ins.uiAutomation.executeShellCommand(command)).use { it.readBytes().decodeToString() }

    private fun shot(name: String) {
        val dir = File(ins.targetContext.getExternalFilesDir(null), "side-shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { ins.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
