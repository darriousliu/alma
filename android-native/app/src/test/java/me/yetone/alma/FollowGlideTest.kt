package me.yetone.alma

import me.yetone.alma.chat.FollowGlide
import me.yetone.alma.chat.PageStand
import me.yetone.alma.design.PageWay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A reply grows under a page that follows it (GitHub: #1799). */
class FollowGlideTest {
    private fun page(vararg rows: Pair<Any, Int>, height: Int = 2000, foot: Int = 300) = PageStand(rows.toList(), height, 250, foot)

    @Test fun aLineMovesThePageByItsHeight() {
        assertEquals(52, page("reply" to -152).up(page("you" to -180, "reply" to -100)))
        // The lowest row tells: one further up that opened moved only what is above it.
        assertEquals(0, page("old" to -400, "reply" to 90).up(page("old" to -100, "reply" to 90)))
        // A row that came at the end pushed the others up.
        assertEquals(140, page("you" to 60, "reply" to 200).up(page("you" to 200)))
    }

    @Test fun thePageItselfChangedIsNoGlide() {
        assertNull(page("reply" to -152, foot = 900).up(page("reply" to -100)))
        assertNull(page("reply" to -152, height = 1400).up(page("reply" to -100)))
        assertNull(page("other" to 0).up(page("reply" to -100)))
    }

    @Test fun whatIsStillToCome() {
        fun next(left: Float, up: Int, still: Boolean = false) = FollowGlide.next(left, up, room = 250f, height = 2000, still = still)
        assertEquals(52f, next(0f, 52), 0f)
        // Another line meanwhile is taken in.
        assertEquals(72f, next(20f, 52), 0f)
        // Never lower than the top bar hides.
        assertEquals(250f, next(40f, 600), 0f)
        // A page of text is there at once, and so is everything with less motion.
        assertEquals(0f, next(40f, 1200), 0f)
        assertEquals(0f, next(0f, 52, still = true), 0f)
        // The page came down: less to go, never up and back down.
        assertEquals(10f, next(40f, -30), 0f)
        assertEquals(0f, next(10f, -30), 0f)
    }

    @Test fun aSteadyReplyNeverStepsALineAtOnce() {
        val way = PageWay()
        var most = 0f
        var furthest = 0f
        // Five lines a second at 60 frames, for three seconds.
        for (frame in 0 until 180) {
            val was = way.left
            way.step(1f / 60f)
            most = maxOf(most, was - way.left)
            if (frame % 12 == 0) way.off(FollowGlide.next(way.left, 52, 250f, 2000, false) - way.left)
            furthest = maxOf(furthest, way.left)
        }
        assertTrue("$most px in one frame", most < 13f)
        assertTrue("$furthest px behind", furthest < 75f)
    }
}
