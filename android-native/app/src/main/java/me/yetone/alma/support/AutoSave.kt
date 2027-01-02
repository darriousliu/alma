package me.yetone.alma.support

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A page whose fields save by themselves (iOS: AutoSave.swift). What is typed
 * is never taken back by what the computer says: a value read later only
 * replaces one nobody has touched (postmortem/475), and one the computer
 * turned down stays in its field, with the reason, until it is changed.
 *
 * [scope] outlives the page, so what is left goes after it has closed.
 */
@Stable
class AutoSave<V : Any>(
    now: V,
    saved: V? = null,
    private val scope: CoroutineScope,
    /** What is sent of what is typed: trimmed, an emptied name as it was. */
    private val tidy: (now: V, saved: V) -> V = { n, _ -> n },
    /** A newer value from the computer under what is typed: what nobody has
     *  touched follows it, or the next save would put the old one back. */
    private val merge: (now: V, was: V, new: V) -> V = { n, was, new -> if (n == was) new else n },
    private val clock: () -> Long = System::nanoTime,
) {
    /** What the fields show. */
    var now: V by mutableStateOf(now)

    /** What the computer has; null until it was read, and nothing goes before. */
    var saved: V? by mutableStateOf(saved)
        private set
    var saving by mutableStateOf(false)
        private set

    /** Why the last one didn't go. */
    var error: String? by mutableStateOf(null)
        private set

    /** Sends it, and answers with what the computer made of it (null: just that). */
    var send: (suspend (value: V, saved: V) -> V?)? = null

    private var refused: V? = null

    /** What was sent and taken, as it was sent: the computer may have written
     *  it another way ("My Bot" → "my-bot"), which is no reason to send it again. */
    private var taken: V? = null
    private var takenAt: Long? = null
    private var timer: Job? = null
    private var running: Job? = null

    /** What is still to go. */
    private val due: V?
        get() {
            val s = saved ?: return null
            val v = tidy(now, s)
            return if (v == s || v == refused || v == taken) null else v
        }

    /** Taken before a read is sent, and handed to [read] with its answer. */
    fun asking(): Long = clock()

    /** The computer's value, asked for at [asked]. One asked for before the
     *  last save went through is older than what is here. */
    fun read(value: V, asked: Long = asking()) {
        if (running != null || takenAt?.let { asked < it } == true) return
        show(value, saved)
        saved = value
    }

    private fun show(value: V, was: V?) {
        val next = if (was == null) value else merge(now, was, value)
        if (next != now) now = next
    }

    /** Something changed: a choice goes at once, typing once it rests. */
    fun touch(after: Long = TYPING_MS) {
        timer?.cancel()
        timer = null
        if (after <= 0) return flush()
        timer = scope.launch {
            delay(after)
            timer = null
            flush()
        }
    }

    /** Sends what is left now: the page is closing, or a field was left. */
    fun flush() {
        timer?.cancel()
        timer = null
        if (running != null || send == null || due == null) return
        // Set before it starts: on Main.immediate the block runs at once.
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            saving = true
            try {
                // Typing that goes on is left to its own timer.
                while (timer == null) {
                    val out = send ?: break
                    val was = saved ?: break
                    val value = due ?: break
                    try {
                        val got = out(value, was) ?: value
                        show(got, was)
                        saved = got
                        taken = value
                        takenAt = clock()
                        refused = null
                        error = null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        refused = value
                        error = ErrorText.of(e, "Couldn't save")
                    }
                }
            } finally {
                saving = false
                running = null
            }
        }
        running = job
        job.start()
    }

    /** Nobody is typing: the field shows the value as the computer keeps it. */
    fun settle() {
        val s = saved ?: return
        if (now == s) return
        val v = tidy(now, s)
        if (v == s || v == taken) now = s
    }

    /** Nothing more goes: what this is about is gone. */
    fun stop() {
        timer?.cancel()
        timer = null
        send = null
    }

    /** Done sending (tests). */
    suspend fun finished() { running?.join() }

    companion object {
        const val TYPING_MS = 800L
    }
}
