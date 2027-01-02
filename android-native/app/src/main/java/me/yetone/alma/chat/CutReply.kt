package me.yetone.alma.chat

import androidx.compose.runtime.Composable
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch
import me.yetone.alma.agents.HerdrSnoozeFormat
import me.yetone.alma.app.AppModel
import me.yetone.alma.support.Haptics
import me.yetone.alma.support.Iso
import me.yetone.alma.support.JsonValue
import me.yetone.alma.support.L10n

/**
 * The chat ends on a reply a failure cut off. The error itself comes once,
 * over the live socket: a phone that was asleep then, or opens the chat
 * later, only has `turnEndReason` to go by. In her conversation and in a
 * bot's, a reply of steps alone draws no bubble, so without this the
 * person's message had nothing under it, for as long as they waited
 * (postmortem/882). Mirrors iOS's CutReply.swift.
 */
enum class CutReply {
    /** A step of it finished: go on from there, never do it twice. */
    GoOn,

    /** Nothing was done yet: answer again. */
    Again,

    /** A room has no turn to run again; whoever takes the floor speaks next. */
    RoomTurn;

    companion object {
        /** Her own rows after the cut reply don't count: the hourly "nothing
         *  to report" answers nobody, and would have taken the notice away. */
        fun of(messages: List<ChatMessage>, generating: Boolean, lastError: String?, room: Boolean): CutReply? {
            if (generating || lastError != null) return null
            val last = last(messages) ?: return null
            if (room) return RoomTurn
            // `retryLast` answers the last row again, so it has to be this one.
            if (last !== messages.last()) return GoOn
            return if (last.parts.any { it.isTool && it.state == "output-available" }) GoOn else Again
        }

        /** The cut reply, when it is the chat's last word. */
        fun last(messages: List<ChatMessage>): ChatMessage? =
            messages.lastOrNull { it.wasCut || !(it.role == MessageRole.System || BotIMChat.hidden(it)) }?.takeIf { it.wasCut }
    }
}

/**
 * Why it was cut, as the computer kept it with the reply
 * (`metadata.turnError`, server-go turns/turnerror.go). A reply from before
 * it was kept has none. Mirrors iOS's CutReason.
 *
 * @property title "Usage limit reached · Resets at 10:23 AM"; null when only
 *  the provider's own words say what happened.
 */
data class CutReason(val title: String?, val words: String) {
    companion object {
        fun of(message: ChatMessage?, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): CutReason? {
            val e = message?.metadata?.raw?.get("turnError") ?: return null
            val words = e["message"]?.string?.trim().orEmpty()
            if (!isLimit(e)) return if (words.isEmpty()) null else CutReason(null, words)
            val at = Iso.parse(e["resetAt"]?.string)?.takeIf { it > now }
            val title = if (at != null) {
                L10n.tr("Usage limit reached · Resets at ${HerdrSnoozeFormat.target(at, now, zone)}")
            } else {
                L10n.tr("Usage limit reached")
            }
            return CutReason(title, words)
        }

        /** Same rule as the desktop's ux33Parse (ux33_usage_limit.go). */
        private fun isLimit(e: JsonValue): Boolean {
            if (e["statusCode"]?.int == 429 || e["code"]?.int == 429) return true
            val kind = (e["code"]?.string.orEmpty() + " " + e["type"]?.string.orEmpty()).lowercase()
            return listOf("429", "rate_limit", "ratelimit", "usage_limit", "insufficient_quota", "quota_exceeded", "resource_exhausted", "too_many_requests")
                .any { it in kind }
        }
    }
}

/** The error row for a reply that was cut off and whose error this phone never
 *  heard: that it was cut, and why when the computer kept it. */
@Composable
fun CutReplyRow(cut: CutReply, why: CutReason?, model: ThreadModel, app: AppModel) {
    val title = why?.let { it.title ?: L10n.tr("Reply interrupted") }
    val words = why?.words ?: "Reply interrupted"
    val plain = why?.title != null
    when (cut) {
        CutReply.GoOn -> ErrorRow(words, title = title, plain = plain, action = "Continue") {
            Haptics.selection()
            app.scope.launch { model.send(L10n.tr("Continue"), emptyList()) }
        }
        CutReply.Again -> ErrorRow(words, title = title, plain = plain) { app.scope.launch { model.retryLast() } }
        CutReply.RoomTurn -> ErrorRow(words, title = title, plain = plain, retry = null)
    }
}
