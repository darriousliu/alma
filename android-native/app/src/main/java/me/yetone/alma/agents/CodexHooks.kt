package me.yetone.alma.agents

import me.yetone.alma.agents.PendingPrompt.Companion.blankHcNotes
import me.yetone.alma.agents.PendingPrompt.Companion.cellsOf
import me.yetone.alma.agents.PendingPrompt.Companion.join
import me.yetone.alma.support.L10n
import kotlin.math.abs

/** Codex runs no hook before the user trusts it, and asks on its /hooks
 *  panel. First the events, with a count in a wide pane and a mark in a
 *  narrow one:
 *
 *        ⚠ 5 hooks need review before they can run.
 *
 *        Event               Active/Installed
 *
 *      › PreToolUse          0/2 !
 *        PermissionRequest   0/0
 *      ↓
 *
 *        t trust all · enter review · esc close
 *
 *  Then an event's hooks, with what the one under the cursor runs:
 *
 *        PreToolUse hooks
 *        2 hooks need review before they can run.
 *
 *      › [!]  1  Unnamed hook · new
 *        [!]  2  Unnamed hook · new
 *
 *        Event     PreToolUse
 *        Matcher   Bash
 *        Command   python3 .codex/hooks/format-check.py --all
 *                  --verbose
 *        Trust     New hook - review required
 *
 *        t trust · esc back
 *
 *  The rows are a table, no choices to press, so the chat had no button that
 *  trusts (GitHub: #1353). Port of
 *  desktop-native/internal/herdr/prompt_codexhooks.go; iOS's CodexHooks.swift
 *  is the same. */
internal object CodexHooks {
    private val footer = Regex("""(?:(?:t trust all · enter review|t trust|space/enter toggle) · )?esc (?:close|back)""")
    private val counted = Regex("""^(?:⚠ )?(\d+) hooks? needs? review before\b""")
    private val titled = Regex("""[A-Za-z]+ hooks""")
    private val event = Regex("""^([› ]) ([A-Za-z]+) +(?:\d+ +\d+ +(\d+)(?: .*)?|(\d+)/(\d+)( !)?)$""")
    private val hook = Regex("""^([› ]) \[(.)] +\d+ +(\S.*)$""")
    private val field = Regex("""^  ([A-Z][A-Za-z ]*?)(  +)(\S.*)$""")
    private val state = Regex(""" · [a-z ]+$""")

    /** The order the panel lists its events in. */
    private val events = listOf(
        "PreToolUse", "PermissionRequest", "PostToolUse", "PreCompact", "PostCompact", "SessionStart", "SessionEnd",
        "UserPromptSubmit", "SubagentStart", "SubagentStop", "Stop", "Interrupt", "PreModelRequest", "PostModelRequest",
    )

    /** The review a /hooks panel waits for, null when it waits for none:
     *  nothing there is left to trust. */
    fun read(lines: List<String>): PendingPrompt? {
        val foot = lines.indexOfLast { it.isNotBlank() }
        if (foot < 0 || !footer.matches(lines[foot].trim())) return null
        val ask = (foot - 1 downTo maxOf(0, foot - 79)).firstOrNull { counted.containsMatchIn(lines[it].trim()) } ?: return null
        val count = counted.find(lines[ask].trim())!!.groupValues[1].toIntOrNull() ?: 0
        var question = lines[ask].trim().removePrefix("⚠ ")
        var at = ask + 1
        while (at < foot && lines[at].isNotBlank()) question = join(question, lines[at++].trim())
        val title = lines[maxOf(ask - 1, 0)].trim()
        val rows = lines.subList(at, foot).map { it.trimEnd() }
        val page = titled.matches(title)
        val (options, context) = if (page) review(rows, count) else list(rows, count) to null
        if (options.isEmpty()) return null
        return PendingPrompt(
            question = question,
            options = options.mapIndexed { i, (label, keys) -> PendingPrompt.Option((i + 1).toString(), label, selected = false, keys = keys) },
            context = context,
            header = title.takeIf { page },
            bare = true,
            cancel = true,
        )
    }

    private fun moves(steps: Int) = List(abs(steps)) { if (steps < 0) "up" else "down" }

    private class Event(val name: String, val review: Int, val told: Boolean)

    /** A choice for every event with hooks to review. */
    private fun list(rows: List<String>, count: Int): List<Pair<String, List<List<String>>>> {
        val seen = ArrayList<Event>()
        var cursor = -1
        for (r in rows) {
            val (mark, name, told, active, installed, due) = (event.find(r) ?: continue).destructured
            if (mark == "›") cursor = seen.size
            seen += if (told.isNotEmpty()) Event(name, told.toInt(), true) // the pane is wide enough for a count
            else Event(name, if (due.isEmpty()) 0 else maxOf(installed.toInt() - active.toInt(), 1), false)
        }
        if (cursor < 0) return emptyList()
        val above = rows.any { it.trim() == "↑" }
        val below = rows.any { it.trim() == "↓" }
        val out = ArrayList<Pair<String, List<List<String>>>>()
        seen.forEachIndexed { i, e ->
            if (e.review > 0) out += (if (e.told && e.review > 1) "${e.name} (${e.review})" else e.name) to listOf(moves(i - cursor) + "enter")
        }
        if (seen.sumOf { it.review } < count && (above || below)) {
            // The cursor goes round: up from the first row is the last one.
            val first = if (above) events.indexOf(seen[cursor].name) else cursor
            out += L10n.tr("Show more events") to listOf(moves(if (below && first >= 0) -first - 1 else seen.size - cursor))
        }
        out += L10n.tr("Trust all") to listOf(listOf("t"))
        return out
    }

    /** What can be done with the hook under the cursor, and what it is. */
    private fun review(rows: List<String>, count: Int): Pair<List<Pair<String, List<List<String>>>>, PendingPrompt.Context?> {
        val detail = ArrayList<String>()
        var command: String? = null
        val due = ArrayList<Boolean>()
        var cursor = -1
        var below = false
        val fields = ArrayList<Pair<String, ArrayList<String>>>()
        var column = 0
        for (r in rows) {
            val row = if (fields.isEmpty()) hook.find(r) else null
            val named = field.find(r)
            when {
                row != null -> {
                    if (row.groupValues[1] == "›") {
                        cursor = due.size
                        val name = row.groupValues[3].replace(state, "")
                        if (name != "Unnamed hook") detail += name
                    }
                    due += row.groupValues[2] == "!"
                }
                r.trim() == "↓" -> below = true
                named != null && (column == 0 || named.groups[3]!!.range.first == column) -> {
                    column = named.groups[3]!!.range.first
                    fields += named.groupValues[1] to arrayListOf(named.groupValues[3])
                }
                fields.isNotEmpty() && r.length > column && r.take(column).isBlank() -> fields.last().second += r.drop(column)
            }
        }
        if (cursor < 0) return emptyList<Pair<String, List<List<String>>>>() to null
        val width = (rows.maxOfOrNull { cellsOf(it) } ?: 0) - column
        for ((name, parts) in fields) {
            val text = value(parts, width)
            when (name) {
                "Command" -> command = text
                "Event", "Mode", "Timeout", "Trust" -> {}
                else -> detail += "$name: $text"
            }
        }
        val context = PendingPrompt.Context("", detail, command, untitled = true)
        // The next one to review under the cursor, else over it.
        val over = (cursor - 1 downTo 0).firstOrNull { due[it] }?.let { it - cursor }
        val next = (cursor + 1 until due.size).firstOrNull { due[it] }?.let { it - cursor }
            ?: (due.size - cursor).takeIf { below && due.count { d -> d } < count }
        if (!due[cursor]) {
            val to = next ?: over ?: return emptyList<Pair<String, List<List<String>>>>() to context
            return listOf(L10n.tr("Show the next one") to listOf(moves(to))) to context
        }
        val back = listOf("esc")
        return listOf(
            L10n.tr("Trust this hook") to listOf(listOf("t"), (next ?: over)?.let(::moves) ?: back),
            L10n.tr("Don't trust") to listOf(next?.let(::moves) ?: back),
        ) to context
    }

    /** A field's words put together again: Codex breaks a row at a space, and
     *  also after a "/" and a word's "-". Only a piece with none of them that
     *  is longer than a row is cut, and then fills its row alone. */
    private fun value(rows: List<String>, width: Int): String {
        val out = StringBuilder(rows[0])
        for ((prev, row) in rows.zipWithNext()) {
            val cut = prev.endsWith("/") || prev.length > 1 && prev.endsWith("-") && prev[prev.length - 2] !in " -" ||
                prev.none { it in " /-" } && cellsOf(prev) >= width
            if (!cut) out.append(' ')
            out.append(row)
        }
        return out.toString()
    }
}

/** Codex's own panels: port of desktop-native/internal/herdr/codex_panel.go. */
internal object CodexPanel {
    private val keys = listOf(
        Regex("""(?:^ ?|· |│ ?|  )esc (?:close|back|dismiss & close|clear search/close)(?: ·|  |[ │]*$)"""),
        Regex("""\benter save · esc cancel[ │]*$"""),
        Regex("""  esc · close[ │]*$"""),
        Regex("""↑/↓.*(?: · |  )esc[ │]*$"""),
        Regex("""^ *press enter to confirm or esc to go back *$""", RegexOption.IGNORE_CASE),
    )
    private val hooksAsk = Regex("""^ *hooks need review\b""", RegexOption.IGNORE_CASE)
    private val runs = Regex("""\besc to interrupt\b""", RegexOption.IGNORE_CASE)
    private val edge = Regex("""─{10,}""")

    /** The rules over and under Codex's input box, the lowest one; null when
     *  the screen shows none (a panel stands there). */
    private fun box(rows: List<String>): IntRange? {
        var to = -1
        for (i in rows.indices.reversed()) {
            if (!edge.matches(rows[i])) continue
            if (to > i && (rows[i + 1] == "›" || rows[i + 1].startsWith("› "))) return i..to
            to = i
        }
        return null
    }

    /** Whether a panel or a list of Codex's own has its keyboard: one that
     *  Esc closes and that waits on nobody. An approval is none, and neither
     *  is a question asked as Codex starts. */
    fun open(screen: String): Boolean {
        val rows = blankHcNotes(screen.split("\n")).map { it.trimEnd() }
        if (rows.any { hooksAsk.containsMatchIn(it) }) return false
        // The answer coming in may hold anything.
        val look = if (rows.any { runs.containsMatchIn(it) }) 3 else 16
        val box = box(rows)
        return rows.indices.reversed().filter { rows[it].any { c -> c !in " │" } }.take(look)
            .any { i -> !(box != null && i > box.first && i < box.last) && keys.any { it.containsMatchIn(rows[i]) } }
    }

    /** Whether [p], read off Codex's screen, is something to answer. A panel
     *  of Codex's own is, when it numbers its choices (/model, /permissions)
     *  or shows hooks to review; the rows of one that only tells or sets
     *  things (/status, /experimental) were asked about as if it waited on
     *  them. */
    fun asks(screen: String, p: PendingPrompt): Boolean =
        !p.bare && p.options.size > 1 || !open(screen) || CodexHooks.read(blankHcNotes(screen.split("\n"))) != null
}
