package me.yetone.alma.agents

import me.yetone.alma.support.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.io.File

/** The question Codex opens in the input box's place: the screens every
 *  client reads the same way (X: @Puremilk_chun). Desktop's
 *  prompt_codex_test.go and iOS's AgentScreenTests read the same file. */
class CodexQuestionPanelTest {
    private val casesFileOrNull: File? = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "desktop-native/internal/herdr/testdata/codex-question-panels.json") }
        .firstOrNull { it.isFile }

    private fun cases(): List<JsonValue> {
        assumeNotNull("desktop-native codex-question-panels.json testdata is not synced in this android-only fork", casesFileOrNull)
        return JsonValue.parse(casesFileOrNull!!.readText())!!.array!!
    }

    private fun screen(cases: List<JsonValue>, i: Int) = cases[i]["screen"]!!.array!!.joinToString("\n") { it.string!! }

    @Test fun readsTheOpenQuestion() {
        val cases = cases()
        assertTrue(cases.size >= 10)
        for ((i, c) in cases.withIndex()) {
            val name = c["name"]!!.string!!
            val s = screen(cases, i)
            val p = PendingPrompt.parse(s)!!
            assertTrue(name, PendingPrompt.screenDialog(s))
            assertFalse(name, PendingPrompt.inputBoxShows(s))
            assertEquals(name, c["question"]!!.string, p.question)
            assertEquals(name, c["header"]!!.string, p.header.orEmpty())
            assertEquals(name, c["cursor"]!!.int, p.cursor)
            assertEquals(name, c["hints"]!!.string, p.hints)
            val options = c["options"]!!.array!!
            assertEquals(name, options.map { it["number"]!!.string }, p.options.map { it.number })
            assertEquals(name, options.map { it["label"]!!.string }, p.options.map { it.label })
            assertEquals(name, options.map { o -> o["keys"]!!.array!!.map { k -> k.array!!.map { it.string } } }, p.options.map { it.keys.orEmpty() })
            assertEquals(name, options.map { it["erase"]!!.int }, p.options.map { it.write?.erase ?: -1 })
            assertEquals(name, options.indices.map { it == p.cursor }, p.options.map { it.selected })
            assertEquals(name, options.map { it["erase"]!!.int!! >= 0 }, options.indices.map(p::isFreeText))
        }
    }

    /** The tool call says it in the agent's words; which question it is stays. */
    @Test fun keepsWhichQuestionItIs() {
        val cases = cases()
        val call = HerdrToolCall.from(
            JsonValue.parse(
                """{"id":"c1","name":"ask_user_question","done":false,"input":{"questions":[
                {"header":"Mode","question":"Which mode do you prefer?","options":[
                {"label":"Option A","description":"What A does"},{"label":"Option B","description":"What B does"}]},
                {"question":"What should the branch be called?","options":[]}]}}""",
            )!!,
        )!!
        val p = PendingPrompt.parse(screen(cases, 0))!!.aligned(listOf(call))
        assertEquals("Mode · Question 1/2", p.header)
        assertEquals("What A does", p.options[0].detail)
        assertEquals("Type something", p.options[2].label)
        assertTrue(p.isFreeText(2))
        val field = PendingPrompt.parse(screen(cases, 3))!!.aligned(listOf(call))
        assertEquals("What should the branch be called?", field.question)
        assertEquals("Question 2/2", field.header)
        assertEquals(1, field.options.size)
        assertTrue(field.isFreeText(0))
    }
}
