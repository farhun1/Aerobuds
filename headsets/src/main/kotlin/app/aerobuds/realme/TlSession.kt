package app.aerobuds.realme

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** One request at a time over an already-open stream; unsolicited packets go to [onNotify] once [start] is called. */
class TlSession(
    private val input: InputStream,
    private val output: OutputStream,
    private val transport: Closeable,
    private val log: (String) -> Unit,
    private val onNotify: (ByteArray) -> Unit,
    private val onClosed: () -> Unit,
    private val onEvent: (Int, ByteArray) -> Unit = { _, _ -> },
) : Closeable {
    private class Pending(val cmd: Int, val reply: CompletableFuture<ByteArray?> = CompletableFuture())

    private val pending = ConcurrentHashMap<Int, Pending>()
    private var seq = 0
    @Volatile private var closed = false

    fun start() {
        thread(name = "tl-reader", isDaemon = true) {
            val reader = Tl.Reader()
            val buf = ByteArray(2048)
            try {
                while (!closed) {
                    val n = input.read(buf)
                    if (n < 0) break
                    log("<< " + buf.copyOf(n).hex())
                    reader.feed(buf, n).forEach(::dispatch)
                }
            } catch (e: Exception) {
                // Anything unexpected must still close the link, not just kill this thread.
                if (!closed) log("link lost: ${e.javaClass.simpleName}: ${e.message}")
            }
            val wasOpen = !closed
            close()
            if (wasOpen) onClosed()
        }
    }

    private fun dispatch(p: Tl.Packet) {
        if (p.cmd and Tl.RESPONSE != 0) {
            val waiting = pending[p.seq]
            if (waiting != null && waiting.cmd == p.cmd and Tl.RESPONSE.inv()) waiting.reply.complete(p.data)
        } else if (p.cmd == Tl.NOTIFY) {
            onNotify(p.data)
        } else if (p.cmd == Tl.EQ_CHANGED || p.cmd == Tl.CUSTOM_EQS_CHANGED || p.cmd == Tl.PHONE_REQUEST) {
            onEvent(p.cmd, p.data)
        } else if (p.cmd == Tl.FREE_MUSIC) {
            write(Tl.frame(p.cmd or Tl.RESPONSE, p.seq, byteArrayOf(0)))
        }
    }

    private fun write(frame: ByteArray) = synchronized(output) {
        log(">> " + frame.hex())
        output.write(frame)
        output.flush()
    }

    /** Response data (status byte first), or null on timeout or a dead link. */
    @Synchronized
    fun request(cmd: Int, data: ByteArray = ByteArray(0), timeoutMs: Long = 2500): ByteArray? {
        if (closed) return null
        val id = seq
        seq = (seq + 1) and 0xFF
        val p = Pending(cmd)
        pending[id] = p
        return try {
            write(Tl.frame(cmd, id, data))
            p.reply.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            log("cmd $cmd: ${e.javaClass.simpleName}")
            null
        } finally {
            pending.remove(id)
        }
    }

    override fun close() {
        closed = true
        pending.values.forEach { it.reply.complete(null) }
        runCatching { transport.close() }
    }

    private fun ByteArray.hex() = joinToString(" ") { "%02X".format(it) }
}
