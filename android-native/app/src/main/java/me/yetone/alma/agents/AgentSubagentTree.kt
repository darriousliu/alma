// The subagents at work as a tree. The chat's transcript holds only the ones
// the agent itself started; those started by a subagent come beside it
// (`subagents`, from a computer new enough to read them), each with the one
// it hangs under (postmortem/906).
// Port of Agents/AgentSubagentTree.swift; the desktop's herdr/subagents.go
// puts them together the same way.

package me.yetone.alma.agents

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import me.yetone.alma.support.JsonValue
import java.time.Instant

/** A row of the computer's `subagents`: the call that started it, as a chat
 *  item, and where it hangs. One that has finished but whose own are still at
 *  work is in it too, done, with when it stopped. */
data class NestedSubagent(
    val item: HerdrChatItem,
    val tool: HerdrToolCall,
    /** The tool call id of the one that started it; null for the agent's own. */
    val parent: String?,
    val ended: Instant?,
) {
    companion object {
        fun from(j: JsonValue): NestedSubagent? {
            val item = HerdrChatItem.from(j) ?: return null
            val tool = item.tool ?: return null
            return NestedSubagent(item, tool, j["parent"]?.string, j["ended"]?.string?.let { runCatching { Instant.parse(it) }.getOrNull() })
        }

        /** Empty from an older computer. */
        fun list(j: JsonValue?): List<NestedSubagent> = (j?.array ?: emptyList()).mapNotNull { from(it) }
    }
}

/** A row of the list over the working bar. */
data class SubagentNode(
    val tool: HerdrToolCall,
    val started: Instant?,
    /** When it stopped, waiting on its own; null while at work. */
    val ended: Instant? = null,
    /** Steps in, up to [MAX_DEPTH]. */
    val depth: Int = 0,
    /** The last under it. */
    val last: Boolean = false,
    /** The steps whose line runs on past this row. */
    val past: Set<Int> = emptySet(),
) {
    val id: String get() = tool.id

    /** It has finished, its own subagents still at work. */
    val waiting: Boolean get() = tool.done

    companion object {
        /** How many steps in one is shown at most: one further down stands
         *  beside the one that started it. */
        const val MAX_DEPTH = 3

        /** The chat's own running subagents and the computer's tree together:
         *  each followed by those it started, in the order they started. */
        fun rows(own: List<HerdrChatItem>, nested: List<NestedSubagent>): List<SubagentNode> {
            if (own.isEmpty() && nested.isEmpty()) return emptyList()
            val told = nested.associateBy { it.tool.id }
            val seen = HashSet<String>()
            val tops = ArrayList<SubagentNode>()
            for (item in own) {
                val tool = item.tool ?: continue
                if (!seen.add(tool.id)) continue
                val t = told[tool.id]?.takeIf { it.tool.done }
                tops += SubagentNode(t?.tool ?: tool, item.time, t?.ended)
            }
            // The computer gives one that started others before them: what
            // hangs on none seen yet stands at the top, among the chat's own
            // by its start.
            val kids = HashMap<String, ArrayList<SubagentNode>>()
            for (n in nested) {
                val under = n.parent?.takeIf { it in seen }
                if (!seen.add(n.tool.id)) continue
                val row = SubagentNode(n.tool, n.item.time, n.ended)
                if (under != null) {
                    kids.getOrPut(under) { ArrayList() } += row
                } else {
                    val at = tops.indexOfFirst { (it.started ?: Instant.MIN) > (row.started ?: Instant.MIN) }
                    tops.add(if (at < 0) tops.size else at, row)
                }
            }
            val rows = ArrayList<SubagentNode>(seen.size)
            fun walk(list: List<SubagentNode>, step: Int) {
                for (n in list) {
                    val depth = minOf(step, MAX_DEPTH)
                    rows += n.copy(depth = depth)
                    kids[n.id]?.let { walk(it, step + 1) }
                }
            }
            walk(tops, 0)
            // The steps with a row further down.
            var later = emptySet<Int>()
            for (i in rows.indices.reversed()) {
                val d = rows[i].depth
                val outer = later.filterTo(HashSet()) { it < d }
                rows[i] = rows[i].copy(last = d !in later, past = outer - 0) // the topmost hang on nothing
                later = outer + d
            }
            return rows
        }
    }
}

/** From one step's face to the next one's. */
internal val SubagentStep = 28.dp

/** Between two rows of the list. */
internal val SubagentGap = 2.dp

/** The lines beside a row: down from the one it hangs on and across to its
 *  face, and those of the outer steps running on past it. */
internal fun Modifier.subagentBranch(node: SubagentNode, color: Color): Modifier =
    if (node.depth == 0) this else drawBehind {
        // The middle of a topmost row's face: the row's padding, half its place.
        fun x(step: Int) = (8.dp + 19.dp + SubagentStep * (step - 1)).toPx()
        // Flat ends, and the gap as the list lays it out, in whole pixels: two
        // rows' lines meet, and neither lies over the other, a darker dot.
        val line = Stroke(1.dp.toPx())
        val gap = SubagentGap.roundToPx().toFloat()
        for (d in node.past) {
            if (d < node.depth) drawLine(color, Offset(x(d), -gap), Offset(x(d), size.height), line.width)
        }
        val x = x(node.depth)
        val mid = size.height / 2
        val turn = 7.dp.toPx()
        // One path, so that no piece lies over another: the ink is see-through.
        val path = Path().apply {
            moveTo(x, -gap) // from the foot of the row above: none of it in that row's ground
            if (node.last) lineTo(x, mid - turn) else { lineTo(x, size.height); moveTo(x, mid - turn) }
            quadraticTo(x, mid, x + turn, mid)
            lineTo(x + 9.dp.toPx(), mid)
        }
        drawPath(path, color, style = line)
    }
