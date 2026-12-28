// From PairFree (https://github.com/Omega-Destroyer/PairFree), GPL-3.0-or-later, adapted.
package app.aerobuds.bt.shared

import io.github.omegadestroyer.pairfree.bluetooth.ControlLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withContext
import java.io.IOException

/** A control link over GATT, whichever way it opens: [open] may use up several [GattClient]s, one after the other. */
internal abstract class LeLink(private val log: (String) -> Unit, private val newClient: () -> GattClient) : ControlLink {
    /** The connection in use, or the last one. */
    @Volatile protected var client: GattClient? = null
        private set
    private var closed = false

    /** Opens the channel, with a time limit for the whole. */
    protected abstract suspend fun open()

    /** The frame in a value the earbuds sent, or null for one that is not for the reader. */
    protected abstract fun frame(received: Received): ByteArray?

    /** The connection for the next try. */
    protected fun next(): GattClient = synchronized(this) {
        if (closed) throw IOException("closed")
        client?.close()
        newClient().also { client = it }
    }

    final override suspend fun connect() {
        try {
            withContext(Dispatchers.IO) { open() }
        } catch (e: Throwable) {
            // Also when the caller stopped waiting: nothing may stay half open.
            log("gatt: ${e.message}")
            close()
            throw e
        }
    }

    final override fun reads(): Flow<ByteArray> = flow {
        emitAll((client ?: throw IOException("not connected")).received.mapNotNull(::frame))
    }

    final override fun close() {
        synchronized(this) {
            closed = true
            client
        }?.close()
    }
}
