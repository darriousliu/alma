package me.yetone.alma.chat

import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import me.yetone.alma.design.PageWay

/**
 * The way a page that follows a reply still has to its end.
 *
 * The end is held in the very frame the reply grows in ([PinOnStep]), so the
 * whole page stood a line higher at once with each line, and a quarter of
 * the screen higher with a table or a block of code. At several lines a
 * second that read as the screen shaking (GitHub: #1799).
 *
 * The list still is at its end in that frame, and only drawn where it was:
 * from there it comes up by the page's spring ([PageWay]), taking in what
 * grows meanwhile. (iOS: glideStep in Chat/ChatCollectionView.swift.)
 */
internal class FollowGlide(private val list: LazyListState) {
    private val way = PageWay()

    /** How far under its place the page is drawn, in px. */
    var left by mutableFloatStateOf(0f); private set

    private var before: PageStand? = null

    /** Holds [index] in the next measure; what the page moves by that, it glides. */
    fun pin(index: Int) {
        before = Snapshot.withoutReadObservation { PageStand.of(list.layoutInfo) }
        list.requestScrollToItem(index)
    }

    /**
     * The list was laid out. [room]: how far down the page may be drawn at
     * the most, or its own top edge showed.
     */
    fun laidOut(room: Float, still: Boolean) {
        val was = before ?: return
        before = null
        // A finger, or a way to the end of its own.
        if (list.isScrollInProgress) return
        val now = PageStand.of(list.layoutInfo)
        val up = now.up(was) ?: return
        way.off(next(way.left, up, room, now.height, still) - way.left)
        left = way.left
    }

    fun start(scope: CoroutineScope): Job = PageWay.run(scope, { listOf(way) }) { left = way.left }

    fun rest() { way.rest(); left = 0f; before = null }

    internal companion object {
        /** Further than this share of the page it would be a run, not a glide. */
        const val FAR = 0.5f

        /** How far off the page is drawn once its rows went [up] px, [left] before. */
        fun next(left: Float, up: Int, room: Float, height: Int, still: Boolean): Float = when {
            still || up > height * FAR -> 0f
            // Gone down: that much less to go, and never up and back down.
            up <= 0 -> maxOf(0f, left + up)
            else -> minOf(left + up, maxOf(room, 0f))
        }
    }
}

/** Where a list's rows stand, and the page they stand on. */
internal class PageStand(private val rows: List<Pair<Any, Int>>, val height: Int, private val top: Int, private val foot: Int) {
    /**
     * How far up the rows went since [before], told by the lowest row both
     * have: a row further up that grows moves only what is above it. Null
     * when the page itself changed (the keyboard, the composer) or shows
     * other rows.
     */
    fun up(before: PageStand): Int? {
        if (height != before.height || top != before.top || foot != before.foot) return null
        for (i in rows.indices.reversed()) {
            val (key, at) = rows[i]
            val was = before.rows.firstOrNull { it.first == key } ?: continue
            return was.second - at
        }
        return null
    }

    companion object {
        fun of(info: LazyListLayoutInfo): PageStand = PageStand(
            // What stands under the last message moves with the turn's own room.
            info.visibleItemsInfo.mapNotNull { if (it.key == BOTTOM_KEY || it.key == FOOTER_KEY) null else it.key to it.offset },
            info.viewportSize.height, info.beforeContentPadding, info.afterContentPadding,
        )
    }
}

/**
 * Draws the list on its way to where [glide] holds it. The rows it has reach
 * up to its top edge, and drawn lower they leave a strip there: [covered] is
 * how much of it a bar over the page hides, [above] how far the list is laid
 * out past its top edge instead, which its top padding has to hold as well.
 */
internal fun Modifier.followGlide(glide: FollowGlide, still: Boolean, covered: Dp = 0.dp, above: Dp = 0.dp): Modifier =
    (if (above > 0.dp) clipToBounds() else this).then(FollowGlideElement(glide, still, covered, above))

private data class FollowGlideElement(val glide: FollowGlide, val still: Boolean, val covered: Dp, val above: Dp) : ModifierNodeElement<FollowGlideNode>() {
    override fun create() = FollowGlideNode(glide, still, covered, above)
    override fun update(node: FollowGlideNode) {
        if (node.glide !== glide) node.stop()
        node.glide = glide; node.still = still; node.covered = covered; node.above = above
    }
    override fun InspectorInfo.inspectableProperties() { name = "followGlide" }
}

private class FollowGlideNode(var glide: FollowGlide, var still: Boolean, var covered: Dp, var above: Dp) : Modifier.Node(), LayoutModifierNode {
    private var run: Job? = null

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val up = if (constraints.hasFixedHeight) above.roundToPx() else 0
        val p = measurable.measure(
            if (up == 0) constraints else constraints.copy(minHeight = constraints.minHeight + up, maxHeight = constraints.maxHeight + up),
        )
        val g = glide
        Snapshot.withoutReadObservation {
            g.laidOut(covered.toPx() + up, still)
            if (g.left != 0f && run?.isActive != true) run = g.start(coroutineScope)
        }
        return layout(p.width, p.height - up) { p.placeWithLayer(0, -up) { translationY = g.left } }
    }

    override fun onReset() { stop() }
    override fun onDetach() { stop() }
    fun stop() { run?.cancel(); run = null; glide.rest() }
}
