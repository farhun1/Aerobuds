package app.aerobuds.headset

import java.io.IOException
import kotlin.concurrent.thread

/** What every brand needs: a thread that reads, and a way to send something and wait for its answer. */
abstract class StreamHeadset(private val wire: Wire) : Headset {
    private val lock = Object()
    private var question: Any? = null
    private var answer: ByteArray? = null
    @Volatile protected var closed = false
        private set

    /** The headset ended the link, not [close]. */
    @Volatile protected var hungUp = false
        private set

    /** Called on the reader thread with whatever arrived; it can be part of a message, or several. */
    protected abstract fun receive(bytes: ByteArray)

    protected fun listen() {
        thread(name = "headset-reader", isDaemon = true) {
            // Large enough for one packet of any brand; some connections cut off what does not fit.
            val buffer = ByteArray(4096)
            try {
                while (!closed) {
                    val n = wire.input.read(buffer)
                    if (n < 0) break
                    receive(buffer.copyOf(n))
                }
            } catch (e: Exception) {
                // Anything unexpected must still close the link, not just end this thread.
                if (!closed) log("link lost: ${e.javaClass.simpleName}")
            }
            hungUp = !closed
            close()
            if (hungUp) wire.lost()
        }
    }

    protected fun log(line: String) = wire.log(line)
    protected fun changed() = wire.changed()
    protected fun silent() = wire.silent()

    /** Throws an IOException when the link is gone. */
    protected fun send(packet: ByteArray) = synchronized(wire.output) {
        wire.output.write(packet)
        wire.output.flush()
    }

    /** Changes something [await] may be waiting for. */
    protected fun <T> update(block: () -> T): T = synchronized(lock) { block().also { lock.notifyAll() } }

    /** Waits until [done]. False if that did not happen in [ms], or the link closed. */
    protected fun await(ms: Long, done: () -> Boolean): Boolean = synchronized(lock) {
        val end = System.nanoTime() + ms * 1_000_000
        while (!done() && !closed) {
            val left = (end - System.nanoTime()) / 1_000_000
            if (left <= 0) break
            lock.wait(left)
        }
        done()
    }

    /** Sends [packet] and returns what [answered] is given for the same [key], or null if nothing came in [ms]. */
    protected fun ask(key: Any, packet: ByteArray, ms: Long): ByteArray? {
        update { question = key; answer = null }
        return try {
            send(packet)
            await(ms) { answer != null }
            update { answer }
        } catch (e: IOException) {
            null
        } finally {
            update { question = null }
        }
    }

    protected fun answered(key: Any, data: ByteArray) = update { if (question == key && answer == null) answer = data }

    override fun close() {
        closed = true
        runCatching { wire.socket.close() }
        update { }
    }
}

internal fun ByteArray.u(i: Int) = this[i].toInt() and 0xFF
internal fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
