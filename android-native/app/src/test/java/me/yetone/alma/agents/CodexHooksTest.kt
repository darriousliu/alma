package me.yetone.alma.agents

import me.yetone.alma.support.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Real Codex panes in desktop-native/internal/herdr/testdata/codex-screens;
 *  hooks-review.json there says what each reads as. Desktop's
 *  prompt_codexhooks_test.go and iOS's CodexHooksTests read the same. */
class CodexHooksTest {
    private val dirOrNull: File? = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "desktop-native/internal/herdr/testdata/codex-screens") }
        .firstOrNull { it.isDirectory }

    private fun fixture(name: String): String {
        assumeNotNull("desktop-native codex-screens testdata is not synced in this android-only fork", dirOrNull)
        val file = File(dirOrNull!!, name)
        assumeTrue("desktop-native codex-screens/$name is not synced in this android-only fork", file.isFile)
        return file.readText()
    }

    private fun words(v: JsonValue?) = v?.array?.mapNotNull { it.string }

    @Test fun readsRealScreens() {
        val screens = (JsonValue.parse(fixture("hooks-review.json")) as JsonValue.Obj).value
        assertTrue(screens.size >= 8)
        for ((name, want) in screens) {
            val screen = fixture("$name.txt")
            val p = PendingPrompt.parse(screen)!!
            assertTrue(name, PendingPrompt.screenAsks(screen, codex = true))
            assertEquals(name, want["header"]?.string, p.header)
            assertEquals(name, want["question"]?.string, p.question)
            assertEquals(name, words(want["detail"]), p.context?.detail.orEmpty())
            assertEquals(name, want["command"]?.string, p.context?.command)
            val options = want["options"]!!.array!!
            assertEquals(name, options.map { it["label"]?.string }, p.options.map { it.label })
            assertEquals(name, options.map { o -> o["keys"]!!.array!!.map(::words) }, p.options.map { it.keys })
            assertEquals(name, options.indices.map { (it + 1).toString() }, p.options.map { it.number })
            assertTrue(name, p.bare && p.cancel && p.cursor == null)
        }
    }

    @Test fun nothingToReview() {
        for (name in listOf("hooks", "hooks-trusted", "hooks-none")) {
            val screen = fixture("$name.txt")
            assertNull(name, CodexHooks.read(screen.split("\n")))
            assertFalse(name, PendingPrompt.screenAsks(screen, codex = true))
        }
        // The same words higher up are only talk.
        assertNull(CodexHooks.read((fixture("hooks-two.txt") + "\n› Write tests\n").split("\n")))
    }

    private fun keys(screen: String, i: Int) = PendingPrompt.parse(screen)!!.options[i].keys

    @Test fun moves() {
        val two = fixture("hooks-two.txt")
        val last = two.replace("› [!]  1", "  [!]  1").replace("  [!]  2", "› [!]  2")
        assertEquals(listOf(listOf("t"), listOf("up")), keys(last, 0))
        assertEquals(listOf(listOf("esc")), keys(last, 1))
        val hidden = two.replace("2 hooks", "9 hooks").replace("  [!]  2  Unnamed hook · new\n", "  [x]  2  Unnamed hook\n↓\n")
        assertEquals(listOf(listOf("down", "down")), keys(hidden, 1))
        // Interrupt is the twelfth event: eleven rows up, and round to the end.
        val middle = fixture("hooks-list-middle.txt").replace("2 hooks need", "3 hooks need")
        assertEquals(listOf(List(12) { "up" }), keys(middle, 2))
        val long = two.replace("  Command   python3 .codex/hooks/guard.py\n", "  Command   ${"x".repeat(49)}\n            ${"x".repeat(9)}\n")
        assertEquals("x".repeat(58), PendingPrompt.parse(long)!!.context!!.command)
        val named = two.replace("1  Unnamed hook · new", "1  Format on save · modified")
        assertEquals("Format on save", PendingPrompt.parse(named)!!.context!!.detail[0])
    }

    /** A panel of Codex's that only tells is no question, though its rows
     *  read as one by their shape; one with numbered choices is. */
    @Test fun panels() {
        for (name in listOf("status", "warnings", "experimental", "hooks")) {
            val screen = fixture("$name.txt")
            assertTrue(name, CodexPanel.open(screen))
            assertFalse(name, PendingPrompt.screenAsks(screen, codex = true))
        }
        for (name in listOf("model", "permissions")) {
            assertTrue(name, PendingPrompt.screenAsks(fixture("$name.txt"), codex = true))
        }
        for (name in listOf("approve-run", "approve-edit")) {
            assertFalse(name, CodexPanel.open(fixture("$name.txt")))
            assertTrue(name, PendingPrompt.screenAsks(fixture("$name.txt"), codex = true))
        }
    }
}
