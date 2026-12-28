// From PairFree (https://github.com/Omega-Destroyer/PairFree), GPL-3.0-or-later, adapted.
package app.aerobuds.bt.shared

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.SystemClock
import io.github.omegadestroyer.pairfree.bluetooth.ControlLink
import io.github.omegadestroyer.pairfree.protocol.Wire
import io.github.omegadestroyer.pairfree.protocol.bose.BoseFunction
import io.github.omegadestroyer.pairfree.protocol.bose.BosePacket
import io.github.omegadestroyer.pairfree.protocol.bose.BoseService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID

/** The classic serial channel to the service [uuid] of earbuds that are paired already. Only one app can hold it. */
@SuppressLint("MissingPermission")
internal class SppLink(private val device: BluetoothDevice, private val uuid: String, private val log: (String) -> Unit) : ControlLink {
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var closed = false
    private val sending = Mutex()
    private var lastWrite = 0L

    override suspend fun connect() {
        try {
            withContext(Dispatchers.IO) { open() }
        } catch (e: Throwable) {
            // Also when the caller stopped waiting: nothing may stay half open.
            close()
            throw e
        }
    }

    /** A phone that cannot find the service, or cannot secure the socket, may still open it one of the other ways. */
    private suspend fun open() {
        val ways = listOfNotNull(
            { device.createRfcommSocketToServiceRecord(UUID.fromString(uuid)) },
            { device.createInsecureRfcommSocketToServiceRecord(UUID.fromString(uuid)) },
            // The standard serial service is nearly always on channel 1.
            { directSocket(1) }.takeIf { uuid.equals(Wire.SPP_UUID, ignoreCase = true) },
        )
        for ((i, way) in ways.withIndex()) {
            try {
                val opened = connected(way())
                if (uuid.equals(BoseService.BMAP, ignoreCase = true) && !answersBose(opened)) findBoseChannel()
                return
            } catch (e: IOException) {
                log("socket attempt ${i + 1} failed: ${e.message}")
                if (closed || i == ways.lastIndex) throw e
                delay(RETRY_GAP_MS)
            }
        }
    }

    /**
     * Connects [s], which then is the socket of this link. Android's connect blocks and can hang for good, so it runs on its own
     * and is left behind when the time is up.
     */
    private suspend fun connected(s: BluetoothSocket): BluetoothSocket {
        val earlier = synchronized(this) { if (closed) s else socket.also { socket = s } }
        runCatching { earlier?.close() }
        if (closed) throw IOException("closed")
        val connecting = CoroutineScope(Dispatchers.IO).async { s.connect() }
        try {
            withTimeoutOrNull(CONNECT_MS) { connecting.await() } ?: throw IOException("no answer")
        } catch (e: IOException) {
            runCatching { s.close() }
            throw e
        }
        return s
    }

    /** Several channels of Bose's earbuds accept a connection and then stay silent. The answer is left for the reader. */
    private suspend fun answersBose(s: BluetoothSocket): Boolean = try {
        s.outputStream.write(BosePacket.get(BoseFunction.PRODUCT_INFO_FIRMWARE_VERSION).bytes())
        val until = SystemClock.elapsedRealtime() + PROBE_MS
        while (s.inputStream.available() == 0 && SystemClock.elapsedRealtime() < until) delay(100)
        s.inputStream.available() > 0
    } catch (_: IOException) {
        false
    }

    /** Tries the channels Bose's service is known to be on, for when the one Android found is silent. */
    private suspend fun findBoseChannel() {
        for (channel in BOSE_CHANNELS) {
            try {
                if (answersBose(connected(directSocket(channel)))) return
            } catch (e: IOException) {
                log("Bose channel $channel failed: ${e.message}")
                if (closed) throw e
                delay(RETRY_GAP_MS)
            }
        }
        connected(device.createRfcommSocketToServiceRecord(UUID.fromString(uuid)))
    }

    /** A socket straight to [channel], without asking the earbuds for it. Not in the public SDK. */
    private fun directSocket(channel: Int): BluetoothSocket = try {
        BluetoothDevice::class.java.getMethod("createRfcommSocket", Int::class.javaPrimitiveType).invoke(device, channel) as BluetoothSocket
    } catch (e: ReflectiveOperationException) {
        throw IOException("This Android version opens no channel by its number", e)
    }

    override suspend fun send(frame: ByteArray): Unit = sending.withLock {
        // Some earbuds lose frames that come faster.
        delay(lastWrite + WRITE_GAP_MS - SystemClock.elapsedRealtime())
        val out = (socket ?: throw IOException("not connected")).outputStream
        withContext(Dispatchers.IO) {
            // A write blocks while the earbuds take nothing, and only closing the socket ends that.
            val limit = launch { delay(WRITE_MS); close() }
            try {
                out.write(frame)
            } finally {
                limit.cancel()
            }
        }
        lastWrite = SystemClock.elapsedRealtime()
    }

    /** No time limit: earbuds can be silent for as long as they like. */
    override fun reads(): Flow<ByteArray> = flow {
        val input = (socket ?: throw IOException("not connected")).inputStream
        val buffer = ByteArray(1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) throw IOException("channel closed")
            emit(buffer.copyOf(n))
        }
    }.flowOn(Dispatchers.IO)

    override fun close() {
        val s = synchronized(this) {
            closed = true
            socket
        }
        runCatching { s?.close() }
    }

    private companion object {
        /** Longer than Android itself waits for earbuds that are not there. */
        const val CONNECT_MS = 12_000L
        const val RETRY_GAP_MS = 700L
        const val WRITE_GAP_MS = 50L
        const val WRITE_MS = 5_000L
        const val PROBE_MS = 2_500L
        val BOSE_CHANNELS = listOf(8, 2, 9)
    }
}
