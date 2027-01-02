package me.yetone.alma.chat

import me.yetone.alma.support.JsonValue

/**
 * An MCP tool's result as text (GitHub: #1842): its text blocks with their
 * real line breaks, then what its structured content adds, a field a line.
 * The desktop's mcp_result.go reads it the same way; the cases are shared in
 * shared/lib/__fixtures__/mcp-results.json.
 */
object McpResult {
    private val fields = setOf("content", "structuredContent", "isError", "_meta")

    /** Null when [output] is no MCP result. */
    fun text(output: JsonValue): String? {
        val list = output.array
        val o = output.obj
        val blocks = when {
            list != null -> list.ifEmpty { return null }
            o != null && fields.containsAll(o.keys) -> o["content"]?.array ?: return null
            else -> return null
        }
        val structured = o?.get("structuredContent")?.obj.orEmpty()
        val parts = mutableListOf<String>()
        for (b in blocks) {
            val s = (words(b) ?: return null).trim('\r', '\n')
            if (s.isNotBlank()) parts += s
        }
        var text = parts.joinToString("\n")
        val said = json(text)
        if (said != null) text = said.prettyText
        val more = if (said?.obj == structured) "" else rest(structured, text)
        return listOf(text, more).filter { it.isNotEmpty() }.joinToString("\n\n")
    }

    /** What a block says; null for one that is no MCP block. */
    private fun words(b: JsonValue): String? {
        val type = b["type"]?.string ?: return null
        fun kind(mime: String?) = "[${mime?.ifEmpty { null } ?: type}]"
        return when (type) {
            "text" -> b["text"]?.string ?: ""
            "image", "audio" -> kind(b["mimeType"]?.string)
            "resource_link" -> b["uri"]?.string
            "resource" -> {
                val r = b["resource"]
                r?.get("text")?.string?.ifEmpty { null } ?: r?.get("uri")?.string?.ifEmpty { null } ?: kind(r?.get("mimeType")?.string)
            }
            else -> null
        }
    }

    /** The object or list [s] holds. */
    private fun json(s: String): JsonValue? {
        val first = s.firstOrNull { !it.isWhitespace() }
        if (first != '{' && first != '[') return null
        return JsonValue.parse(s)
    }

    /** The fields [text] doesn't say yet, in the order of their names. */
    private fun rest(o: Map<String, JsonValue>, text: String): String = o.keys.sorted().mapNotNull { key ->
        val v = o.getValue(key)
        if (v.isNull) return@mapNotNull null
        val words = v.string?.trim()
        if (words != null && (words.isEmpty() || words in text)) return@mapNotNull null
        val s = words ?: v.text
        key + ":" + (if ('\n' in s) "\n" else " ") + s
    }.joinToString("\n")
}
