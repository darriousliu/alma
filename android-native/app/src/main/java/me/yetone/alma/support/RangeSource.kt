// A release asset read by byte range, over a connection for each lane. A
// CDN that holds every connection to a slow rate (GitHub's, seen from China:
// 150 KB/s) holds each of them on its own, so the lanes add up; they are
// HTTP/1.1, as HTTP/2 would put them all on one connection again
// (postmortem 668).
//
// Free of Android so it runs under unit tests.

package me.yetone.alma.support

import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request

/** [url] through the address it redirects to, asked again when that expires. */
internal class RangeSource(
    private val url: String,
    knownSize: Long?,
    private val agent: String,
    override val lanes: Int = LANES,
    private val patienceMs: Long = PATIENCE_MS,
    private val alive: () -> Boolean = { true },
) : DeltaApk.Source {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(STALL_SECONDS, TimeUnit.SECONDS)
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(lanes, 30, TimeUnit.SECONDS))
        .followRedirects(false).followSslRedirects(false).build()

    private val halt = CountDownLatch(1)
    @Volatile private var target: String = insist { resolve() }
    override val size: Long = knownSize ?: insist { probeSize() }

    private fun resolve(): String {
        var u = url
        repeat(5) {
            val req = Request.Builder().url(u).head().header("User-Agent", agent).build()
            client.newCall(req).execute().use { r ->
                val loc = r.header("Location")
                if (r.isRedirect && loc != null) u = r.request.url.resolve(loc)?.toString() ?: return u else return u
            }
        }
        return u
    }

    /** A new address after [used] stopped answering; the lanes that find it replaced already take that one. */
    @Synchronized private fun renew(used: String) {
        if (target == used) target = resolve()
    }

    private fun probeSize(): Long {
        val req = Request.Builder().url(target).header("Range", "bytes=0-0").header("User-Agent", agent).build()
        return client.newCall(req).execute().use { r ->
            r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()?.takeIf { r.code == 206 && it > 0 }
        } ?: throw Refused("no size")
    }

    /** Goes on from the byte it got to when the connection breaks. */
    override fun read(offset: Long, length: Long, sink: (ByteArray, Int, Int) -> Unit) {
        val buf = ByteArray(64 * 1024)
        var got = 0L
        var from = target
        insist({ got }, { runCatching { renew(from) } }) {
            if (got >= length) return@insist
            from = target
            val req = Request.Builder().url(from).header("User-Agent", agent)
                .header("Range", "bytes=${offset + got}-${offset + length - 1}").build()
            client.newCall(req).execute().use { r ->
                if (r.code != 206) throw Refused("no range: HTTP ${r.code}")
                val body = r.body!!.byteStream()
                while (got < length) {
                    val n = body.read(buf, 0, minOf(length - got, buf.size.toLong()).toInt())
                    if (n < 0) throw IOException("range ended early")
                    sink(buf, 0, n)
                    got += n
                }
            }
        }
    }

    /**
     * [once] until it comes through: a phone changes networks and rides lifts. [patienceMs] without [got] going up
     * give up as [Unreachable]; a server that answers no is asked [TRIES] times, with [refused] in between.
     */
    private fun <T> insist(got: () -> Long = { 0L }, refused: () -> Unit = {}, once: () -> T): T {
        var had = got()
        var noes = 0
        var pause = PAUSE_MS
        var heard = System.nanoTime()
        while (true) {
            if (halt.count == 0L) throw IOException("stopped")
            if (!alive()) throw CancellationException("update called off")
            val failure = try { return once() } catch (e: IOException) { e }
            if (halt.count == 0L) throw failure
            if (got() > had) { had = got(); heard = System.nanoTime(); noes = 0; pause = PAUSE_MS }
            if (failure is Refused) {
                if (++noes >= TRIES) throw failure
                refused()
            } else if (System.nanoTime() - heard > patienceMs * 1_000_000) {
                throw Unreachable(failure)
            }
            halt.await(pause, TimeUnit.MILLISECONDS)
            pause = minOf(pause * 2, PAUSE_MAX_MS)
        }
    }

    override fun stop() {
        halt.countDown()
        client.dispatcher.cancelAll()
    }

    /** Lets the lanes' connections go. */
    fun close() {
        client.connectionPool.evictAll()
    }

    /** The server's answer was no: asking it more often doesn't change that. */
    private class Refused(message: String) : IOException(message)

    /** The network was away for longer than anyone wants to wait. */
    class Unreachable(cause: IOException) : IOException(cause.message, cause)

    companion object {
        const val LANES = 12
        const val TRIES = 4
        private const val PATIENCE_MS = 30_000L
        private const val STALL_SECONDS = 15L
        private const val PAUSE_MS = 300L
        private const val PAUSE_MAX_MS = 3_000L
    }
}
