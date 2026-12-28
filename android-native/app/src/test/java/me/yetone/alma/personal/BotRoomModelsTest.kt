package me.yetone.alma.personal

import me.yetone.alma.chat.ModelInfo
import me.yetone.alma.support.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which model each member of a room answers with (X: @Tom75921632 could not
 *  see it): the bot's own, else the room's, else the default one (port of
 *  BotRoomModelsTests.swift). */
class BotRoomModelsTest {
    private fun model(provider: String, id: String, name: String) =
        ModelInfo.from(JsonValue.of("providerId" to provider, "id" to id, "name" to name))!!

    private val models = listOf(
        model("p1", "claude-opus-5-6", "Claude Opus 5.6"),
        model("p2", "gpt-5.6", "GPT-5.6"),
        model("p1", "both", "Both, by one"),
        model("p2", "both", "Both, by two"),
    )

    @Test fun theBotsOwnThenTheRoomsThenTheDefault() {
        assertEquals("a:own", BotRoomModels.key("a:own", "b:room", "c:default"))
        assertEquals("b:room", BotRoomModels.key(null, "b:room", "c:default"))
        assertEquals("c:default", BotRoomModels.key(" ", "", " c:default "))
        assertNull(BotRoomModels.key(null, " ", null))
    }

    @Test fun names() {
        assertEquals("GPT-5.6", BotRoomModels.name("p2:gpt-5.6", models))
        // Typed without its provider: the one model of that id.
        assertEquals("GPT-5.6", BotRoomModels.name("gpt-5.6", models))
        // Two of that id: which one is not known, so neither's name.
        assertEquals("both", BotRoomModels.name("both", models))
        // Not in the list, and an id with a colon of its own (Ollama).
        assertEquals("qwen3:8b", BotRoomModels.name("gone:qwen3:8b", models))
    }

    @Test fun caption() {
        assertEquals("@ann · Lead · GPT-5.6", BotRoomModels.caption("ann", "Lead", "GPT-5.6"))
        assertEquals("@ann · GPT-5.6", BotRoomModels.caption("ann", null, "GPT-5.6"))
        assertEquals("@ann", BotRoomModels.caption("ann", null, null))
    }
}
