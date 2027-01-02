package me.yetone.alma.chat

import java.time.Instant
import java.time.ZoneId
import me.yetone.alma.agents.HerdrSnoozeFormat
import me.yetone.alma.support.ErrorDisclosure
import me.yetone.alma.support.JsonValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The chat ends on a reply a failure cut off (postmortem/882): a reply of
 * steps alone draws no bubble in a messenger transcript, so the list itself
 * says the reply was cut. Mirrors iOS's CutReplyTests.
 */
class CutReplyTest {
    private val at: Instant = Instant.parse("2027-01-02T04:29:00Z")

    private fun message(id: String, parts: List<Part>, vararg metadata: Pair<String, Any?>, role: MessageRole = MessageRole.Assistant) =
        ChatMessage(id, "th_main", role, parts, MessageMetadata(JsonValue.of(*metadata)), at)

    private fun text(s: String) = Part(index = 0, kind = PartKind.Text, text = s)
    private val thought = Part(index = 0, kind = PartKind.Reasoning, text = "hm", state = "done")
    private fun bash(state: String) = Part(index = 1, kind = PartKind.Tool, toolName = "Bash", toolCallId = "c1", state = state)

    private val asked = message("u1", listOf(text("去修一下")), role = MessageRole.User)
    private val cut = message("b1", listOf(thought, bash("output-available")), "turnEndReason" to "error")

    private fun of(vararg messages: ChatMessage, generating: Boolean = false, lastError: String? = null, room: Boolean = false) =
        CutReply.of(messages.toList(), generating, lastError, room)

    @Test fun aReplyOfStepsAloneIsSaidToBeCut() {
        assertEquals("no bubble: the row is the only word of it", listOf(null), BotIMChat.rows(listOf(cut)))
        assertEquals("its step is done, so go on rather than do it twice", CutReply.GoOn, of(asked, cut))
        assertEquals(CutReply.RoomTurn, of(asked, cut, room = true))
    }

    @Test fun aReplyThatDidNothingIsAnsweredAgain() {
        for (parts in listOf(listOf(thought), listOf(bash("input-available")), listOf(text("half an ans")))) {
            assertEquals(CutReply.Again, of(asked, message("b1", parts, "turnEndReason" to "error")))
        }
    }

    @Test fun saysItOnceAndOnlyOfAFailure() {
        assertNull("the next attempt is running", of(asked, cut, generating = true))
        assertNull("the error's own row is up", of(asked, cut, lastError = "terminated"))
        for (end in listOf("stop", "length", "abort")) {
            assertNull(end, of(asked, message("b1", listOf(bash("output-available")), "turnEndReason" to end)))
        }
        assertNull("the person stopped it", of(asked, message("b1", listOf(bash("output-available")), "turnEndReason" to "error", "stopped" to true)))
        assertNull("the row is the error", of(asked, message("genfail-1", listOf(text("rate limited")), "turnEndReason" to "error")))
        assertNull(of())
    }

    @Test fun goesWhenTheChatGoesOn() {
        assertNull(of(asked, cut, message("b2", listOf(text("修好了")))))
        assertNull(of(asked, cut, message("u2", listOf(text("?")), role = MessageRole.User)))
    }

    /** "Reply interrupted" alone left people guessing whether to wait, change
     *  the key or press Retry (GitHub #1816). */
    @Test fun saysWhy() {
        val now = Instant.parse("2027-01-02T04:30:00Z")
        val zone = ZoneId.of("UTC")
        fun why(vararg e: Pair<String, Any?>) =
            CutReason.of(message("b1", listOf(text("half")), "turnEndReason" to "error", "turnError" to JsonValue.of(*e)), now, zone)
        assertNull("from before reasons were kept", CutReason.of(cut, now, zone))
        assertNull(why("message" to " "))
        assertEquals(CutReason(null, "Not in your region"), why("message" to "Not in your region"))
        assertEquals(
            CutReason("Usage limit reached", "5-hour limit"),
            why("message" to "5-hour limit", "statusCode" to 429, "resetAt" to "2027-01-02T04:00:00Z"),
        )
        val at = HerdrSnoozeFormat.target(Instant.parse("2027-01-02T07:30:00Z"), now, zone)
        assertEquals(
            CutReason("Usage limit reached · Resets at $at", "5-hour limit"),
            why("message" to "5-hour limit", "code" to "usage_limit_reached", "resetAt" to "2027-01-02T07:30:00Z"),
        )
    }

    @Test fun theWordsStayAsTheyAreUnderATitle() {
        val words = "rate limit: 5 hours, resets 07:30"
        assertEquals(words, ErrorDisclosure.split(words, plain = true).headline)
        assertNotEquals(words, ErrorDisclosure.split(words).headline)
    }

    /** Her hourly look around finds nothing to say: the person still waits. */
    @Test fun aSilentTurnAfterItIsNoAnswer() {
        val nudge = message("n1", listOf(text("[System: look around]")), "personalNudge" to true, role = MessageRole.User)
        val silent = message("s1", listOf(text("(no output)")), "turnEndReason" to "stop")
        assertEquals(CutReply.GoOn, of(asked, cut, nudge, silent))
        val untouched = message("b1", listOf(thought), "turnEndReason" to "error")
        assertEquals("answering the last row again would answer the nudge", CutReply.GoOn, of(asked, untouched, nudge, silent))
    }
}
