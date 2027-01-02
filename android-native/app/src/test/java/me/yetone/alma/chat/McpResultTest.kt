package me.yetone.alma.chat

import me.yetone.alma.support.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.io.File

/** The cases the desktop and the iPhone read too (GitHub: #1842). */
class McpResultTest {
    @Test
    fun resultsReadAsTheirWords() {
        val fileOrNull = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "shared/lib/__fixtures__/mcp-results.json") }
            .firstOrNull { it.exists() }
        assumeNotNull("shared/lib/__fixtures__/mcp-results.json is not synced in this android-only fork", fileOrNull)
        val cases = JsonValue.parse(fileOrNull!!.readText())!!.array!!
        assertTrue(cases.size > 9)
        for (c in cases) {
            val name = c["name"]?.string ?: "?"
            val got = McpResult.text(c["output"]!!)
            val want = c["text"]?.string
            // Android's pretty JSON indents by four.
            if (want != null && '{' in want) {
                assertEquals(name, want.filterNot { it.isWhitespace() }, got?.filterNot { it.isWhitespace() })
            } else {
                assertEquals(name, want, got)
            }
        }
    }
}
