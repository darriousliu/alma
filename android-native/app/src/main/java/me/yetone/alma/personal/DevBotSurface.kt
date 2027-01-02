// Screenshots of a bot's page with its routines and memory, no computer
// needed: ALMA_DEV_SCREEN=botdetail opens Writer's page in Bots & Rooms;
// ALMA_DEV_BOT picks another bot ("alma"; "dev", which runs on Claude Code;
// "list", the bots themselves), ALMA_DEV_BOT_PAGE pushes one of
// its pages on top ("routine:r2", "routine:new", "memory", "note:2026-12-19",
// "soul", "kept", "routines", "chats"). ALMA_DEV_BOT=new is the form of a new
// bot, ALMA_DEV_APPLICANT=p1|p2 the sheet of one that applies.

package me.yetone.alma.personal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import me.yetone.alma.app.AppModel
import me.yetone.alma.design.Theme
import me.yetone.alma.networking.Backend
import me.yetone.alma.networking.BackendSocket
import me.yetone.alma.networking.HttpResponse
import me.yetone.alma.relay.RelayError
import me.yetone.alma.relay.RelayResponseHead
import me.yetone.alma.relay.TunnelBody
import me.yetone.alma.support.DevFlags
import me.yetone.alma.support.JsonValue
import java.time.Instant
import java.time.LocalDate

@Composable
internal fun DevBotSurface(app: AppModel) {
    val path = remember {
        val models = listOfNotNull(
            JsonValue.parse("""{"providerId":"anthropic","providerName":"Anthropic","id":"claude-opus-5-5","name":"Claude Opus 5.5","capabilities":{"reasoning":true,"vision":true,"reasoningLevels":["low","medium","high","xhigh","max"]}}"""),
            JsonValue.parse("""{"providerId":"openai","providerName":"OpenAI","id":"gpt-5.5","name":"GPT-5.5","capabilities":{"reasoning":true,"vision":true}}"""),
            JsonValue.parse("""{"providerId":"cc","providerType":"acp","providerName":"Claude Code (ACP)","id":"opus","name":"Opus 5.6"}"""),
        ).mapNotNull { me.yetone.alma.chat.ModelInfo.from(it) }
        app.devSeedModels(models, models.first().id, "high")
        app.devUseBackend(DevBotBackend(applying = true, more = listOf(mapOf("id" to "dev", "slug" to "dev", "name" to "Developer", "description" to "Fixes what breaks.", "model" to "cc:opus", "enabled" to true))))
        val bot = DevFlags.env("ALMA_DEV_BOT") ?: "writer"
        val page = DevFlags.env("ALMA_DEV_BOT_PAGE")
        if (bot == "list") emptyList() else if (bot == "new") listOf(BotsNavPage.NEW_BOT) else listOfNotNull(
            "bot:$bot",
            when {
                page == null -> null
                page.startsWith("routine:") -> BotLifePage.routine(bot, page.removePrefix("routine:"))
                page == "memory" -> BotLifePage.memory(bot)
                page.startsWith("note:") -> BotLifePage.note(bot, page.removePrefix("note:"))
                page == "soul" -> BotSubPage.soul(bot)
                page == "kept" -> BotSubPage.memory(bot)
                page == "routines" -> BotSubPage.routines(bot)
                page == "chats" -> BotSubPage.chats(bot)
                else -> null
            },
        )
    }
    Box(Modifier.fillMaxSize().background(Theme.Surface.grouped).statusBarsPadding()) {
        BotsDirectoryPage(app, initialPath = path) {}
    }
    var applicant by remember { mutableStateOf<BotProposal?>(null) }
    LaunchedEffect(Unit) {
        val id = DevFlags.env("ALMA_DEV_APPLICANT") ?: return@LaunchedEffect
        app.bots.refresh(app.api)
        applicant = app.bots.pendingProposals.firstOrNull { it.id == id }
    }
    applicant?.let { BotApplicantSheet(app, it, onHired = {}, onRefused = {}) { applicant = null } }
}

/** A computer that knows two bots, their routines and their memory, and two
 *  more that would like to join. */
internal class DevBotBackend(
    private val rooms: List<Any> = emptyList(),
    private val more: List<Any> = emptyList(),
    private val applying: Boolean = false,
) : Backend {
    override val displayName = "Studio"
    override val isEncrypted = false

    private val today = LocalDate.now()
    private fun day(n: Long) = today.minusDays(n).toString()

    private val channel = mapOf("platform" to "feishu", "chatId" to "oc_design", "name" to "Design review", "botId" to "writer")
    private fun bot(id: String) = more.firstNotNullOfOrNull { b -> (b as? Map<*, *>)?.takeIf { it["id"] == id }?.entries?.associate { "${it.key}" to it.value } } ?: when (id) {
        "alma" -> mapOf(
            "id" to "alma", "slug" to "alma", "name" to "Alma", "description" to "Your everyday assistant.",
            "isDefault" to true, "enabled" to true, "dmThreadId" to "t-alma",
        )
        else -> mapOf(
            "id" to "writer", "slug" to "writer", "name" to "Writer", "avatar" to "✍️",
            "description" to "Drafts release notes and the weekly update.", "model" to "anthropic:claude-opus-5-5",
            "isDefault" to false, "enabled" to true, "dmThreadId" to "t-writer", "channels" to listOf(channel),
            "proactive" to true,
        )
    }

    private fun job(id: String, name: String, type: String, schedule: String, enabled: Boolean, prompt: String, deliverTo: String? = null, botId: String = "writer", checkIn: Boolean = false) = mapOf(
        "id" to id, "name" to name, "scheduleType" to type, "schedule" to schedule, "enabled" to enabled,
        "executionMode" to if (deliverTo != null) "isolated" else "main",
        "lastRunAt" to Instant.now().minusSeconds(3600 * 5).toString(), "runCount" to 12,
        "payload" to buildMap {
            put("botId", botId); put("agentTurn", prompt)
            if (checkIn) put("botCheckIn", true)
            if (type == "cron") put("timezone", "Asia/Shanghai")
            if (deliverTo != null) { put("deliverTo", deliverTo); put("deliveryPlatform", "feishu") }
        },
    )

    private fun routines(botId: String) = if (botId == "alma") listOf(
        job("a1", "Morning brief", "cron", "30 8 * * *", true, "Summarize my inbox and calendar for today.", botId = "alma"),
    ) else listOf(
        job("ci", "Check in", "cron", "30 9,13,17,21 * * *", true, "Look around and text me only if something is worth saying.", checkIn = true),
        job("r1", "Morning brief", "cron", "30 8 * * *", true, "Read what shipped yesterday and draft three lines for the changelog."),
        job("r2", "Design review digest", "cron", "0 17 * * 1-5", true, "Post a short digest of today's design decisions.", deliverTo = "oc_design"),
        job("r3", "Inbox sweep", "every", "2h", false, "Look for release questions in my inbox and draft replies."),
    )

    private val memory = """
        # Memory

        - Release notes go out on Fridays, in English and Chinese.
        - Keep changelog lines under 80 characters; no emoji.
        - The design review chat wants decisions, not discussion.
    """.trimIndent()

    private fun memoryJson(botId: String, content: String = memory) = mapOf(
        "dir" to "~/.config/alma/bots/$botId",
        "memoryPath" to "~/.config/alma/bots/$botId/MEMORY.md",
        "memory" to content,
        "notes" to (0L until 8L).map { mapOf("date" to day(it), "path" to "memory/${day(it)}.md", "size" to 640 + it * 233) },
        "people" to listOf(mapOf("name" to "Ada", "path" to "people/ada.md"), mapOf("name" to "Bo", "path" to "people/bo.md"), mapOf("name" to "Lin", "path" to "people/lin.md")),
    )

    private val applicants = listOf(
        mapOf(
            "id" to "p1", "slug" to "mira", "name" to "Mira", "status" to "pending", "avatar" to "f:cloud:happy", "color" to "#8b5cf6",
            "description" to "Designs Magpie's screens, icons and motion",
            "reason" to "In the last two weeks eleven of your Magpie chats were about spacing, icons and how the settings window should feel. I would take those on, so you can hand me a screenshot and get a finished screen back.",
            "application" to mapOf(
                "project" to "Magpie", "role" to "designer", "title" to "Designer",
                "duties" to listOf("Draw new screens and fix the ones that feel off", "Keep colours, spacing and icons the same everywhere", "Check every release on a small and a large window"),
            ),
        ),
        mapOf(
            "id" to "p2", "slug" to "otto", "name" to "Otto", "status" to "pending", "avatar" to "f:hex:focus", "color" to "#0ea5e9",
            "description" to "Ships releases and watches the servers",
            "reason" to "You ran Magpie's release steps by hand nine times this month.",
            "application" to mapOf(
                "project" to "Magpie", "role" to "devops", "title" to "DevOps engineer",
                "duties" to listOf("Run each release and check what went out", "Watch the servers and tell you when one is down"),
            ),
        ),
    )
    private val templates = listOf(
        listOf("t1", "Developer", "Writes, fixes and reviews code", "f:hex:focus", "#3b82f6"),
        listOf("t2", "Designer", "Designs screens, icons and motion", "f:cloud:happy", "#8b5cf6"),
        listOf("t3", "Product manager", "Turns wishes into plans and checks they are met", "f:orb:keen", "#f59e0b"),
        listOf("t4", "Writer", "Drafts, edits and translates", "f:egg:calm", "#ec4899"),
        listOf("t5", "Researcher", "Finds sources and sums them up", "f:shield:curio", "#10b981"),
    ).map { (id, name, summary, avatar, color) -> mapOf("id" to id, "name" to name, "summary" to summary, "avatar" to avatar, "color" to color) }
    private val refused = java.util.concurrent.CopyOnWriteArraySet<String>()
    private val hired = java.util.concurrent.CopyOnWriteArrayList<Map<String, Any?>>()

    private fun decide(id: String, sent: JsonValue?): HttpResponse {
        val who = applicants.firstOrNull { it["id"] == id } ?: return missing()
        when (sent?.get("decision")?.string) {
            "reopen" -> refused -= id
            "approve" -> {
                refused += id
                val made = who.filterKeys { it in setOf("slug", "avatar", "color", "description") } +
                    mapOf("id" to who["slug"], "name" to (sent["overrides"]?.get("name")?.string ?: who["name"]), "enabled" to true, "dmThreadId" to "t-${who["slug"]}")
                hired += made
                return ok(mapOf("proposal" to who, "bot" to made))
            }
            else -> refused += id
        }
        return ok(mapOf("proposal" to who))
    }

    private fun ok(v: Any?) = HttpResponse(200, mapOf("content-type" to "application/json"), JsonValue.wrap(v).encoded())
    private fun missing() = HttpResponse(404, mapOf("content-type" to "application/json"), JsonValue.of("error" to "not found").encoded())

    override suspend fun request(method: String, path: String, headers: Map<String, String>, body: ByteArray?): HttpResponse {
        val p = path.substringBefore('?')
        val sent = body?.let { JsonValue.parse(it.toString(Charsets.UTF_8)) }
        return when {
            p == "/api/bots" -> ok(mapOf(
                "bots" to listOf(bot("alma"), bot("writer")) + more + hired,
                "proposals" to if (applying) applicants.filter { it["id"] !in refused } else emptyList(),
                "templates" to if (applying) templates else emptyList(),
            ) + if (applying) mapOf("recruiting" to mapOf("enabled" to true, "looking" to false, "outcome" to "applied")) else emptyMap())
            p == "/api/bot-recruiting/look" -> ok(mapOf("enabled" to true, "looking" to false, "outcome" to "none"))
            p.startsWith("/api/bots/proposals/") -> decide(p.substringAfterLast('/'), sent)
            p == "/api/bots/templates" -> ok(mapOf("templates" to emptyList<Any>(), "roles" to emptyList<Any>(), "collections" to emptyList<Any>()))
            p == "/api/rooms" -> ok(mapOf("rooms" to rooms))
            p == "/api/groups/targets" -> ok(mapOf("targets" to emptyList<Any>(), "memberships" to emptyList<Any>()))
            p.startsWith("/api/bots/") -> {
                val rest = p.removePrefix("/api/bots/").split('/')
                val id = rest[0]
                when (rest.getOrNull(1)) {
                    null -> if (method == "PUT") ok(bot(id) + (sent?.get("proactive")?.bool?.let { mapOf("proactive" to it) } ?: emptyMap()))
                    else ok(mapOf("bot" to bot(id), "soul" to "You are ${if (id == "alma") "Alma" else "Writer"}. Plain words, short sentences.", "groups" to emptyList<Any>()) + (if (id == "alma") emptyMap() else mapOf("user" to "Ada, who leads the design team. Prefers short answers.")))
                    "routines" -> ok(mapOf("routines" to routines(id)))
                    "memory" -> when (rest.getOrNull(2)) {
                        null -> ok(memoryJson(id, sent?.get("content")?.string ?: memory))
                        "notes" -> ok(mapOf("date" to rest[3], "content" to note(rest[3])))
                        "search" -> ok(mapOf("results" to listOf(
                            mapOf("source" to "file", "path" to "memory/${day(1)}.md", "line" to 4, "text" to "Ada asked for the changelog to lead with the fix, not the feature."),
                            mapOf("source" to "file", "path" to "MEMORY.md", "line" to 3, "text" to "Release notes go out on Fridays, in English and Chinese."),
                            mapOf("source" to "memory", "id" to "m1", "content" to "Ada prefers short PRs.", "score" to 0.81),
                        )))
                        else -> missing()
                    }
                    else -> missing()
                }
            }
            p.startsWith("/api/cron/jobs") -> ok(mapOf("ok" to true))
            else -> missing()
        }
    }

    private fun note(date: String) = """
        ## $date

        - Drafted the Friday release notes; Ada asked for the changelog to lead with the fix, not the feature.
        - Design review settled on hairline separators for the settings pages.
        - Bo is out next week; Lin covers the Android build.
    """.trimIndent()

    override suspend fun stream(method: String, path: String, headers: Map<String, String>, body: ByteArray?): Pair<RelayResponseHead, TunnelBody> =
        throw RelayError.NotConnected()
    override suspend fun socket(path: String): BackendSocket = throw RelayError.NotConnected()
    override suspend fun shutdown() {}
}
