package me.yetone.alma.agents

import me.yetone.alma.support.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Panes of the real omp with its `ask` form up, in
 *  desktop-native/internal/herdr/testdata/omp-ask-screens; ask.json there says
 *  what each reads as, null for nothing to answer. Desktop's
 *  prompt_ompask_test.go and iOS's OmpAskTests read the same. */
class OmpAskTest {
    private val dirOrNull: File? = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "desktop-native/internal/herdr/testdata/omp-ask-screens") }
        .firstOrNull { it.isDirectory }

    private fun words(v: JsonValue?) = v?.array?.mapNotNull { it.string }
    private fun keys(v: JsonValue?) = v?.array?.map { words(it).orEmpty() }

    private fun check(name: String, screen: String, want: JsonValue?) {
        val p = PendingPrompt.parse(screen)
        assertEquals(name, want != null, p != null)
        assertEquals(name, want != null, PendingPrompt.screenDialog(screen))
        assertEquals(name, want != null, PendingPrompt.screenAsks(screen))
        if (want == null || p == null) return
        assertFalse(name, PendingPrompt.inputBoxShows(screen))
        assertEquals(name, want["header"]?.string, p.header)
        assertEquals(name, want["question"]?.string, p.question)
        assertEquals(name, words(want["detail"]).orEmpty(), p.context?.detail.orEmpty())
        assertEquals(name, want["raw"]?.string, p.context?.raw)
        assertEquals(name, want["cursor"]!!.int, p.cursor ?: -1)
        assertEquals(name, want["submit"]?.string, p.submit?.first)
        assertEquals(name, keys(want["submitKeys"]), p.submitKeys)
        assertEquals(name, keys(want["cancelKeys"]), p.cancelKeys)
        val options = want["options"]!!.array!!
        assertEquals(name, options.map { it["label"]?.string }, p.options.map { it.label })
        assertEquals(name, options.map { it["detail"]?.string }, p.options.map { it.detail })
        assertEquals(name, options.map { keys(it["keys"]) }, p.options.map { it.keys })
        assertEquals(name, options.map { it["selected"]?.bool ?: false }, p.options.map { it.selected })
        assertEquals(name, options.map { it["checked"]?.bool }, p.options.map { it.checked })
        assertEquals(name, options.map { it["erase"]?.int }, p.options.map { it.write?.erase })
        assertEquals(name, options.map { o -> o["erase"]?.let { keys(o["done"]).orEmpty() } }, p.options.map { it.write?.done })
        assertEquals(name, options.indices.map { "${it + 1}" }, p.options.map { it.number })
        assertTrue(name, p.bare && p.cancel)
        assertEquals(name, p.submit != null, p.submitEmpty)
        assertEquals(name, p.submit != null, p.submitLabel != null)
        for (i in p.options.indices) assertEquals(name, p.options[i].write != null, p.isFreeText(i))
    }

    @Test fun readsRealScreens() {
        assumeNotNull("desktop-native omp-ask-screens testdata is not synced in this android-only fork", dirOrNull)
        val dir = dirOrNull!!
        val askJson = File(dir, "ask.json")
        assumeTrue("desktop-native omp-ask-screens/ask.json is not synced in this android-only fork", askJson.isFile)
        val screens = (JsonValue.parse(askJson.readText()) as JsonValue.Obj).value
        assertEquals(dir.listFiles { f -> f.extension == "txt" }!!.size, screens.size)
        for ((name, asked) in screens) {
            val want = asked.takeIf { it is JsonValue.Obj }
            val screen = File(dir, "$name.txt").readText()
            check(name, screen, want)
            if (name != "radio" && name != "radio-folded") continue
            // omp's plain look: only the frame is its own.
            val plain = "╭╮╰╯─│".zip("++++-|").fold(screen) { s, (a, b) -> s.replace(a, b) }
            check("$name in plain letters", plain, want)
            val timed = screen.replace("─ Ask ──────", "─ Ask (29s) ").replace("Ask hidden:", "Ask (29s) hidden:")
            assertNotEquals(screen, timed)
            check("$name with a time limit", timed, want)
        }
    }
}
