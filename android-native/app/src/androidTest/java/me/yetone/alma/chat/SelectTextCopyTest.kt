package me.yetone.alma.chat

import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** In Select Text a passage is held, and the Copy under the text takes just
 *  that passage and closes the sheet (GitHub #1294, X: @heyiwei5). */
@RunWith(AndroidJUnit4::class)
class SelectTextCopyTest {
    @get:Rule val rule = createComposeRule()
    private val inst get() = InstrumentationRegistry.getInstrumentation()

    private fun all(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    private fun textView(): TextView? {
        var found: TextView? = null
        inst.runOnMainSync {
            val wmg = Class.forName("android.view.WindowManagerGlobal")
            val f = wmg.getDeclaredField("mViews").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val views = (f.get(wmg.getMethod("getInstance").invoke(null)) as List<View>).toList()
            found = views.flatMap(::all).filterIsInstance<TextView>()
                .firstOrNull { it.isAttachedToWindow && it.height > 0 && it.text.startsWith("Alpha") }
        }
        return found
    }

    private fun clipboard(): String {
        var s = ""
        inst.runOnMainSync {
            val c = inst.targetContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            s = c.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        }
        return s
    }

    private fun copies(quote: Boolean) {
        var dismissed = false
        rule.setContent {
            SelectTextSheet("Alpha bravo.\n\nCharlie delta.", onQuote = if (quote) { { } } else null, onAskSide = if (quote) { { } } else null) { dismissed = true }
        }
        var tv: TextView? = null
        rule.waitUntil(10_000) { tv = textView(); tv != null }
        Thread.sleep(900)
        assertEquals("nothing to copy yet", 0, rule.onAllNodesWithTag("copySelection").fetchSemanticsNodes().size)
        val at = IntArray(2)
        inst.runOnMainSync { tv!!.getLocationOnScreen(at) }
        val x = at[0] + tv!!.paddingLeft + 20f
        val y = at[1] + tv!!.paddingTop + 20f
        val down = SystemClock.uptimeMillis()
        fun ev(action: Int) = inst.sendPointerSync(
            MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN })
        ev(MotionEvent.ACTION_DOWN)
        Thread.sleep(900)
        ev(MotionEvent.ACTION_UP)
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("copySelection").fetchSemanticsNodes().isNotEmpty() }
        // Time for a picture of the bar and the menu over the selection.
        Thread.sleep(InstrumentationRegistry.getArguments().getString("hold")?.toLongOrNull() ?: 300)
        rule.onNodeWithTag("copySelection").performClick()
        rule.waitUntil(5_000) { dismissed }
        assertTrue(dismissed)
        assertEquals("Alpha", clipboard())
    }

    @Test fun copiesThePassageBesideTheOtherActions() = copies(quote = true)

    @Test fun copiesThePassageWhereThereIsNothingElseToDo() = copies(quote = false)
}
