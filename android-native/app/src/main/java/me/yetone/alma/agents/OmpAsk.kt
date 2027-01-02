package me.yetone.alma.agents

import me.yetone.alma.support.L10n
import kotlin.math.abs

/** omp's own `ask` tool shows a form in a box docked above its composer, one
 *  question open at a time. Port of desktop-native's prompt_ompask.go and
 *  iOS's OmpAsk.swift, read against the same screens:
 *
 *      ╭─ Ask · 1 of 3 answered ──────────────────────╮
 *      │ ✓ Where should the cart be kept?             │
 *      │    ✓ SQLite file   Redis                     │
 *      │                                              │
 *      │ Which checks should run before each release? │
 *      │ ❯ ☑ Unit tests                               │
 *      │   ☐ Type check                               │
 *      │   ☐ Other: type your own                     │
 *      │                                              │
 *      │ ○ Name of the release branch                 │
 *      │   release/next                               │
 *      │                                              │
 *      │   Submit                                     │
 *      ╰──────────────────────────────────────────────╯
 *        ⎋ Working…
 *       π > ⬢ Model > …/shop-service ▶─0.0%──
 *      ╰─
 *
 *  Nothing in it is numbered, and the composer under it stays, so the chat
 *  showed no question at all (GitHub: #1635).
 *
 *  Its keys: ↑/↓ move in the open question, Tab and shift+Tab go to the next
 *  and the previous one (to its answer, or its first row), Enter picks and
 *  goes on (a form of one question is sent by it), Space ticks a box. Esc
 *  gives the keys to the composer, where shift+Tab takes them back and a
 *  second Esc cancels the form. A form without the keys draws no ❯. Alt+H
 *  folds it to one line, which swallows all that is typed until Enter unfolds
 *  it:
 *
 *      Ask hidden: Where should the cart be kept? · ⌥H/⏎ show · ⎋ composer
 */
internal object OmpAsk {
    /** A form of omp's waits on [lines], open or folded. */
    fun shows(lines: List<String>): Boolean = folded(lines) != null || open(lines) != null

    /** The question of omp's form that is open on [lines], null when there is
     *  no form or nothing in it a card can answer (a note being written, a
     *  deck of cards to swipe). */
    fun read(lines: List<String>): PendingPrompt? {
        folded(lines)?.let { (title, question) ->
            // Who has the keys can't be told: shift+Tab gives them to the form.
            return PendingPrompt(
                question = question.takeIf { it != "…" },
                options = listOf(more(listOf("shift+tab"), listOf("enter"))).numbered(),
                header = Form(title).header,
                bare = true, cancel = true, cancelKeys = listOf(listOf("shift+tab"), esc, esc),
            )
        }
        val form = open(lines) ?: return null
        if (form.rows.any { note.containsMatchIn(it) }) return null
        val submit = form.submitRow
        val onSubmit = submit >= 0 && "❯ " in form.rows[submit]
        // Without a cursor the composer has the keys.
        val away = !onSubmit && form.rows.none { it.startsWith("❯ ") }
        val blank = PendingPrompt(
            question = null, options = emptyList(), header = form.header,
            bare = true, cancel = true, cancelKeys = if (away) listOf(esc) else listOf(esc, esc),
        )
        val question = form.question
        return when {
            submit >= 0 && (onSubmit || question == null) -> form.review(blank, submit, away)
            question == null -> null
            option.matches(form.rows[question.first]) -> form.choices(blank, question, away)
            else -> form.field(blank, question, away)
        }
    }

    private val esc = listOf("esc")
    private val enter = listOf("enter")

    private val count = Regex("""(?:(.*) · )?(\d+) of (\d+) answered""")
    private val timer = Regex("""\s*\([0-9][0-9hms: ]*\)$""")
    private val skips = Regex("""^\S{1,3} +Sending your( message|$)""")
    private val option = Regex("""(❯ |  )([◉○☑☐])(?: (.*))?""")
    private val fieldRow = Regex("""  │(?: (.*))?""")
    private val value = Regex("""‹ (.*) ›  (\d+)/(\d+)""")
    private val popUpTop = Regex("""  ╭─(↑?)─*╮""")
    private val popUpEnd = Regex("""  ╰─(↓?)─*╯""")
    private val popUpRow = Regex("""  │ (❯ |  )(.*?) *(✓)? *│""")
    private val submitRe = Regex("""(❯ |  )Submit(?: .*)?""")
    private val button = Regex("""(❯ |  )(\S+(?: \S+)*)""")
    private val flagged = Regex("""  \d+ flagged$""")
    private val fold = Regex("""([✓○!]) (\S.*)""")
    private val note = Regex("""^ +Note for .* · """)
    private val noted = Regex("""(.*\S) +✎ (.*)""")
    private val range = Regex("""(.*\S)  ([≥≤] \S+|\S+–\S+)""")
    private val pills = Regex(""" {3,}""")
    private val listed = Regex("""^(?:•|\d+\.) """)
    private val hidden = Regex("""(\S.*) hidden: (.*?)(?: · [^·]*)? · [^·]*(?:composer|…)""")
    private val others = Regex(""" \(\+\d+ more\)$""")

    private fun moves(n: Int) = List(abs(n)) { if (n < 0) "up" else "down" }

    private fun List<PendingPrompt.Option>.numbered() = mapIndexed { i, o -> o.copy(number = "${i + 1}") }

    private fun choice(label: String, selected: Boolean = false, detail: String? = null, keys: List<List<String>>? = null) =
        PendingPrompt.Option("", label, selected, detail = detail, keys = keys)

    /** The choice that brings the ones out of sight on the screen. */
    private fun more(vararg keys: List<String>) = choice(L10n.tr("Show more choices"), keys = keys.toList())

    private fun length(s: String) = s.codePointCount(0, s.length)

    // MARK: Finding it

    /** A form with this title: its own or omp's "Ask", how far it is, and the
     *  time left. */
    private fun Form(shown: String, rows: List<String> = emptyList(), cut: Boolean = false): Form {
        val title = timer.replace(shown, "")
        val m = count.matchEntire(title)?.groupValues
        val own = if (m != null) m[1] else title
        return Form(own.takeIf { it != "Ask" }.orEmpty(), m?.get(2)?.toIntOrNull() ?: 0, m?.get(3)?.toIntOrNull() ?: 0, rows, cut)
    }

    /** The open form on [lines]. The box of an answered one stays in the
     *  conversation, as "─── ? Ask". */
    private fun open(lines: List<String>): Form? {
        var below = 0
        for (bottom in lines.indices.reversed()) {
            if (bottom == 0 || below >= 16) return null
            val t = lines[bottom].trim()
            if (t.isEmpty()) continue
            val (ascii, ok) = PendingPrompt.isOmpApprovalBottom(t)
            val form = if (ok && below > 0) at(bottom, lines, ascii) else null
            if (form != null) {
                // The composer is right under it: a form an agent quotes has
                // the end of its code block or the next box there.
                val under = lines.subList(bottom + 1, lines.size).firstOrNull { it.isNotBlank() }?.trim() ?: return null
                val rule = under.length >= 3 && under.all { it in "─━═" }
                return form.takeIf { !rule && listOf("╭", "┌", "```").none(under::startsWith) }
            }
            below++
        }
        return null
    }

    private fun at(bottom: Int, lines: List<String>, ascii: Boolean): Form? {
        val rows = ArrayDeque<String>()
        for (i in bottom - 1 downTo 0) {
            val row = PendingPrompt.ompApprovalInner(lines[i], ascii)
            if (row != null) {
                rows.addFirst(row)
                continue
            }
            val title = PendingPrompt.ompApprovalTopTitle(lines[i], ascii).orEmpty()
            if (title.isEmpty() || title.startsWith("─") || title.startsWith("-") || title.startsWith("Allow ")) return null
            val form = take(title, rows)
            // A single question under its own title: only the form's rows tell
            // it from any other box.
            return form.takeUnless { it.total == 0 && it.title.isNotEmpty() && it.submitRow < 0 }
        }
        return null
    }

    /** The form's own rows: not the notice under them, nor the scroll bar on
     *  their right. */
    private fun take(title: String, all: List<String>): Form {
        val notice = all.indices.toList().takeLast(5).lastOrNull { skips.containsMatchIn(all[it]) }
        val shown = if (notice != null) all.subList(0, notice) else all
        val scrolls = shown.any { it.endsWith("█") } && shown.all { it.endsWith("█") || it.endsWith("│") }
        return Form(
            title,
            shown.map { (if (scrolls) it.dropLast(1) else it).trimEnd(' ') },
            cut = scrolls && !shown.first().endsWith("█"),
        )
    }

    /** The line of a folded form, its title and its question. It stands over
     *  omp's composer, whose row starts with "╰─" ("+-" in plain letters). */
    private fun folded(lines: List<String>): Pair<String, String>? {
        var composer = false
        var below = 0
        for (line in lines.asReversed()) {
            if (below >= 8) return null
            val t = line.trimEnd(' ')
            if (t.isEmpty()) continue
            if (composer) hidden.matchEntire(t)?.let { return it.groupValues[1] to others.replace(it.groupValues[2], "") }
            composer = composer || t.startsWith("╰─") && !t.endsWith("╯") || t.startsWith("+-") && !t.endsWith("+")
            below++
        }
        return null
    }

    /** The form's box on the screen. */
    private class Form(
        /** Its own title, "" for omp's "Ask". */
        val title: String,
        val answered: Int,
        /** Its questions, 0 for a form of one. */
        val total: Int,
        /** Without the frame and the scroll bar. */
        val rows: List<String>,
        /** Rows are cut over the first one shown. */
        val cut: Boolean,
    ) {
        /** The row of buttons that ends the form, -1 when it is out of sight. */
        val submitRow: Int
            get() = rows.indexOfLast { it.isNotEmpty() }.takeIf { it >= 0 && submitRe.matches(rows[it]) } ?: -1

        /** The form's own title and how far it is. */
        val header: String?
            get() = listOf(title, if (total > 0) L10n.tr("$answered of $total answered") else "")
                .filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { null }

        /** The open question's rows: its choices or its field. null when every
         *  question is folded. */
        val question: IntRange?
            get() {
                val i = rows.indexOfLast { option.matches(it) || fieldRow.matches(it) || popUpEnd.matches(it) }
                if (i < 0) return null
                var start = i
                var end = i
                fun more(k: Int) = rows[k].startsWith("    ")
                if (option.matches(rows[i])) {
                    while (end + 1 < rows.size && more(end + 1)) end++
                    while (start > 0 && (more(start - 1) || option.matches(rows[start - 1]))) start--
                    // The start of a choice that scrolled out.
                    while (start < i && !option.matches(rows[start])) start++
                    return start..end
                }
                while (start > 0 && rows[start - 1].let { fieldRow.matches(it) || popUpTop.matches(it) || popUpEnd.matches(it) }) start--
                while (end + 1 < rows.size && more(end + 1)) end++ // what is wrong with the answer
                return start..end
            }

        /** [p] with what stands over the open question on row [start]: its
         *  question, and what the form says before it. */
        private fun about(p: PendingPrompt, start: Int): PendingPrompt {
            // A long paragraph keeps a row between itself and its choices.
            val end = if (start > 0 && rows[start - 1].isEmpty()) start - 1 else start
            var label = end
            while (label > 0 && rows[label - 1].isNotEmpty()) label--
            if (label < end && (fold.matches(rows[label]) || rows[end - 1].startsWith("    "))) {
                label = end // another question's, or the end of a choice cut at the top
            }
            if (end == start && label < end) {
                // Its own label is drawn with the cursor, the rest of it set in.
                var own = end
                while (own > label && rows[own - 1].startsWith("  ")) own--
                if (own > label && rows[own - 1].startsWith("❯ ")) own--
                if (own < end) label = own
            }
            var question = rows.subList(label, end).fold("") { q, r -> PendingPrompt.join(q, r.removePrefix("❯ ").trim()) }.removeSuffix(" *")
            range.matchEntire(question)?.let { question = it.groupValues[1].removeSuffix(" *") + " (" + it.groupValues[2] + ")" }
            if (question.isNotEmpty() && label == 0 && cut) question = "… $question"

            var text = folds(rows.subList(0, label)).second
            if (cut) text = text.dropWhile { it.startsWith("  ") } // what is left of a question or a choice cut at the top
            val detail = mutableListOf<String>()
            var fresh = true
            for (r in text) {
                when {
                    r.isEmpty() -> fresh = true
                    fresh || listed.containsMatchIn(r) -> {
                        detail += r.trim()
                        fresh = false
                    }
                    else -> detail[detail.lastIndex] = PendingPrompt.join(detail.last(), r.trim())
                }
            }
            val context = when {
                text.any { "│" in it || "┼" in it || "───" in it } -> PendingPrompt.Context("", raw = text.joinToString("\n").trim('\n'))
                detail.isEmpty() -> null
                else -> {
                    if (cut && text.first().isNotEmpty()) detail[0] = "… " + detail[0]
                    PendingPrompt.Context("", detail)
                }
            }
            return p.copy(question = question.ifEmpty { null }, context = context)
        }

        /** An open question with a list: one answer, or a box at each. */
        fun choices(blank: PendingPrompt, question: IntRange, away: Boolean): PendingPrompt? {
            val p = about(blank, question.first)
            val options = mutableListOf<PendingPrompt.Option>()
            var boxes = false
            var own = false
            for (r in rows.slice(question)) {
                val m = option.matchEntire(r)?.groupValues
                if (m == null) {
                    val t = r.trim()
                    val last = options.last()
                    options[options.lastIndex] =
                        if (own && !r.startsWith("     ") || t == "Required") last.copy(detail = t)
                        else last.copy(label = PendingPrompt.join(last.label, t))
                    continue
                }
                if (m[2] == "☑" || m[2] == "☐") boxes = true
                own = m[3].startsWith("Other:")
                options += choice(m[3], selected = m[1] == "❯ ").copy(checked = m[2] == "◉" || m[2] == "☑")
            }
            val last = options.lastIndex
            var answer = -1 // the row Tab goes to
            for (i in options.indices) {
                noted.matchEntire(options[i].label)?.groupValues?.let { options[i] = options[i].copy(label = it[1], detail = it[2]) }
                val o = options[i]
                if (i == last && o.label.startsWith("Other:")) {
                    val said = o.label.removePrefix("Other:").trim()
                    val done = if (boxes) emptyList() else listOf(enter)
                    options[i] = if ("type your own".startsWith(said.removeSuffix("…"))) {
                        o.copy(label = "Type something", write = PendingPrompt.Write(0, done))
                    } else {
                        if (answer < 0) answer = i
                        o.copy(label = said, write = PendingPrompt.Write(length(said) + question.last - question.first, done))
                    }
                }
                if (o.checked == true && answer < 0) answer = i
            }
            val at = options.indexOfFirst { it.selected }
            val before = question.first == 0 || p.question == null
            val after = options[last].write == null && question.last == rows.lastIndex
            // Where Tab would land is out of sight.
            if (away && (before || after && answer < 0)) return p.copy(options = listOf(more(listOf("shift+tab"))).numbered())
            if (!away && at < 0) return null
            for (i in options.indices) {
                val o = options[i]
                val then = if (o.write != null) emptyList() else listOf(if (boxes) "space" else "enter")
                val keys = if (away) {
                    // The form takes the keys back first, on the row it had: a
                    // Tab and a shift+Tab go to the question's answer.
                    listOf(listOf("shift+tab"), listOf("tab", "shift+tab") + moves(i - maxOf(answer, 0)) + then)
                } else (moves(i - at) + then).takeIf { it.isNotEmpty() }?.let { listOf(it) }
                // One answer: the card shows which by the row, not by a box.
                options[i] = if (boxes) o.copy(keys = keys) else o.copy(keys = keys, selected = i == at || away && i == answer, checked = null)
            }
            if (!away && after) options += more(moves(last + 1 - at))
            if (!away && before) options.add(0, more(moves(-at - 1)))
            val read = p.copy(
                options = options.numbered(),
                cursor = if (away) null else if (before) at + 1 else at,
            )
            return if (boxes || total > 0) goOn(read, away) else read
        }

        /** The button that leaves the question as it is now: on to the next,
         *  or it sends a form of one question. */
        private fun goOn(p: PendingPrompt, away: Boolean) = p.copy(
            submit = (if (total == 0) "Submit" else "Next") to p.options.size,
            submitEmpty = true,
            submitKeys = back(away) + listOf(listOf("tab")) + if (total == 0) listOf(enter) else emptyList(),
        )

        private fun back(away: Boolean) = if (away) listOf(listOf("shift+tab")) else emptyList()

        /** An open question with a field for the user's words, or a list that
         *  opens under it. */
        fun field(blank: PendingPrompt, question: IntRange, away: Boolean): PendingPrompt? {
            val first = fieldRow.matchEntire(rows[question.first])?.groupValues?.get(1) ?: return null
            val p = about(blank, question.first).copy(cursor = 0)
            val back = back(away)
            value.matchEntire(first)?.groupValues?.let { m ->
                if (question.first < question.last && popUpTop.matches(rows[question.first + 1])) return popUp(p, question.first + 1, question.last)
                // Enter answers with what it shows, Space opens the list.
                val shown = choice(m[1], selected = true, keys = back + listOf(enter))
                val list = more(*(back + listOf(listOf("space"))).toTypedArray()).takeIf { m[3] != "1" }
                return p.copy(options = listOfNotNull(shown, list).numbered())
            }
            var said = ""
            var hint = ""
            var wrong = ""
            for (i in question) {
                val m = fieldRow.matchEntire(rows[i])?.groupValues?.get(1)
                if (m == null) {
                    wrong = PendingPrompt.join(wrong, rows[i].trim())
                    continue
                }
                val t = m.trim()
                // An empty field shows its hint after the cursor's cell.
                if (i == question.first && (m.startsWith(" ") || m.startsWith("▏"))) hint = t.removePrefix("▏").trim()
                else if (t.isNotEmpty()) said = PendingPrompt.join(said, t)
            }
            val words = choice(
                said.ifEmpty { "Type something" }, selected = true,
                detail = wrong.ifEmpty { if (said.isEmpty()) hint else "" }.ifEmpty { null },
                keys = back.ifEmpty { null },
            )
            // A space the end of a row took is one more.
            val erase = if (said.isEmpty()) 0 else length(said) + question.last - question.first
            return goOn(p.copy(options = listOf(words.copy(write = PendingPrompt.Write(erase, listOf(enter)))).numbered()), away)
        }

        /** The list open under a field, from row [start] on. */
        private fun popUp(p: PendingPrompt, start: Int, end: Int): PendingPrompt? {
            val options = mutableListOf<PendingPrompt.Option>()
            var below = false
            for (r in rows.subList(start + 1, end + 1)) {
                if (popUpEnd.matches(r)) {
                    below = "↓" in r
                    break
                }
                val m = popUpRow.matchEntire(r)?.groupValues ?: return null
                options += choice(m[2], selected = m[1] == "❯ ")
            }
            val at = options.indexOfFirst { it.selected }
            if (at < 0) return null
            val n = options.size
            val shown = options.mapIndexed { i, o -> o.copy(keys = listOf(moves(i - at) + "enter")) } +
                listOfNotNull(more(moves(n - at)).takeIf { below }, more(moves(-at - 1)).takeIf { "↑" in rows[start] })
            return p.copy(options = shown.numbered(), cursor = at, cancelKeys = p.cancelKeys.orEmpty() + listOf(esc)) // the list closes first
        }

        /** The end of the form, every question folded: the answers, each a way
         *  back to its question, and the button that sends them. */
        fun review(p: PendingPrompt, submit: Int, away: Boolean): PendingPrompt {
            val back = back(away)
            val folds = folds(rows.subList(0, submit)).first
            val answers = folds.mapIndexed { i, (question, answer) ->
                choice(question, detail = answer.ifEmpty { null }, keys = back + listOf(List(folds.size - i) { "shift+tab" }))
            }
            // A form that can be refused has more buttons beside Submit.
            val buttons = button.findAll(flagged.replace(rows[submit], "")).map { it.groupValues }.toList()
            val at = maxOf(buttons.indexOfFirst { it[1] == "❯ " }, 0)
            fun press(i: Int) = back + listOf(List(abs(i - at)) { if (i < at) "left" else "right" } + "enter")
            val rest = buttons.withIndex().filter { (i, b) -> i > 0 && b[2] != "Cancel" } // that one is the card's ✕
                .map { (i, b) -> choice(b[2], keys = press(i)) }
            val options = (answers + rest).numbered()
            return p.copy(
                question = L10n.tr("Send these answers?"), options = options,
                submit = "Submit" to options.size, submitEmpty = true, submitKeys = press(0),
            )
        }

        /** The folded questions among [rows], each with its answer, and the rest. */
        private fun folds(rows: List<String>): Pair<List<Pair<String, String>>, List<String>> {
            val folds = mutableListOf<Pair<String, String>>()
            val text = mutableListOf<String>()
            var i = 0
            while (i < rows.size) {
                val m = fold.matchEntire(rows[i])?.groupValues
                if (m == null) {
                    text += rows[i++]
                    continue
                }
                var more = rows.drop(++i).takeWhile { it.startsWith("  ") }
                i += more.size
                if (m[1] == "!" && more.size > 1) more = more.dropLast(1) // "Required"
                val question = more.dropLast(1).fold(m[2]) { q, r -> PendingPrompt.join(q, r.trim()) }
                folds += question.removeSuffix(" *") to (more.lastOrNull()?.let { answer(m[1], it) }.orEmpty())
            }
            return folds to text
        }

        /** A folded question's answer: the text in its field, or its ticked
         *  choices out of all of them in a row. "" when the row was cut before
         *  them. */
        private fun answer(mark: String, row: String): String {
            if (mark != "✓") return L10n.tr("Not answered")
            val t = row.trim()
            if (!row.startsWith("   ") && !t.startsWith("✓ ")) return t
            return pills.split(t).mapNotNull { pill ->
                listOf("✓ ", "Other: ").firstOrNull(pill::startsWith)?.let(pill::removePrefix)
            }.joinToString(", ")
        }
    }
}
