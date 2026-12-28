// From PairFree (https://github.com/Omega-Destroyer/PairFree), GPL-3.0-or-later, adapted.
package app.aerobuds.bt.shared

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID

/** What Android answered to one GATT call. */
internal class Answer(val status: Int, val value: ByteArray = ByteArray(0)) {
    val ok: Boolean get() = status == BluetoothGatt.GATT_SUCCESS
}

/** The connection dropped, with Android's status code. */
internal class GattLost(val status: Int) : IOException("disconnected (status $status)")

/** A value the earbuds sent from the characteristic [from]. */
internal class Received(val from: UUID, val value: ByteArray)

/**
 * One GATT connection, with Android's callbacks turned into calls that wait for their answer, each with a time limit. The caller
 * makes one call at a time. A call answers null when Android refused it or nothing came back, and throws once the connection is gone.
 * Used for one connection only: a new try needs a new one, so nothing left over from the last can be mistaken for its own.
 */
@SuppressLint("MissingPermission")
internal class GattClient(
    private val context: Context,
    private val device: BluetoothDevice,
    private val radio: Int,
    private val log: (String) -> Unit,
) {
    /** [busy]: Android refuses a second call while one of these is unanswered. */
    private enum class Kind(val busy: Boolean) { CONNECT(false), DISCOVER(false), MTU(false), READ(true), WRITE(true), SUBSCRIBE(true) }

    private class Call(val kind: Kind) {
        val answer = CompletableDeferred<Answer>()
    }

    private val incoming = Channel<Received>(Channel.UNLIMITED)
    private var gatt: BluetoothGatt? = null
    private var call: Call? = null
    private var lost: IOException? = null

    /** What both sides agreed on; the least there is until they do. */
    @Volatile var mtu = MIN_MTU
        private set

    /** Ends with an IOException when the connection does. */
    val received: Flow<Received> = incoming.receiveAsFlow()

    val services: List<BluetoothGattService> get() = synchronized(this) { gatt }?.services.orEmpty()

    fun characteristic(uuid: UUID): BluetoothGattCharacteristic? = services.firstNotNullOfOrNull { it.getCharacteristic(uuid) }

    suspend fun connect() {
        val mine = Call(Kind.CONNECT)
        synchronized(this) {
            lost?.let { throw it }
            call = mine
        }
        val opened = device.connectGatt(context, false, callback, radio) ?: throw IOException("could not start a connection")
        // It may have been closed, or have failed, before connectGatt returned.
        synchronized(this) {
            if (lost == null) gatt = opened else opened.close()
            lost?.let { throw it }
        }
        withTimeoutOrNull(CONNECT_MS) { mine.answer.await() } ?: throw IOException("no answer over GATT")
        log("gatt: link up")
    }

    /** Some phones never answer a discovery, so it is asked again, the last time after dropping what Android remembers of the device. */
    suspend fun discover(): Boolean {
        repeat(DISCOVER_TRIES) { n ->
            if (n == DISCOVER_TRIES - 1) refreshCache()
            val answer = ask(Kind.DISCOVER, DISCOVER_MS) { it.discoverServices() }
            log("gatt: ${services.size} services (status ${answer?.status})")
            if (answer?.ok == true && services.isNotEmpty()) return true
            if (answer != null) delay(DISCOVER_GAP_MS)
        }
        return false
    }

    /** Android has no public call for this; false where it blocks the hidden one. */
    fun refreshCache(): Boolean = runCatching {
        BluetoothGatt::class.java.getMethod("refresh").invoke(synchronized(this) { gatt }) == true
    }.getOrDefault(false)

    fun askForSpeed() {
        synchronized(this) { gatt }?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
    }

    /** The connection works without a larger MTU too, so no answer is not a failure. */
    suspend fun requestMtu(size: Int) {
        ask(Kind.MTU, MTU_MS) { it.requestMtu(size) }
        log("gatt: mtu $mtu")
    }

    suspend fun read(c: BluetoothGattCharacteristic): Answer? = ask(Kind.READ, ANSWER_MS) { it.readCharacteristic(c) }

    /** [type]: one of the WRITE_TYPE constants of [BluetoothGattCharacteristic]. */
    suspend fun write(c: BluetoothGattCharacteristic, value: ByteArray, type: Int): Answer? = ask(Kind.WRITE, ANSWER_MS) { it.put(c, value, type) }

    suspend fun subscribe(c: BluetoothGattCharacteristic): Answer? {
        val config = c.getDescriptor(CLIENT_CONFIG) ?: return null
        return ask(Kind.SUBSCRIBE, SUBSCRIBE_MS) { it.setCharacteristicNotification(c, true) && it.put(config, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) }
    }

    /** Hands [value] to the reader as if the earbuds had sent it by themselves. */
    fun deliver(from: UUID, value: ByteArray) {
        incoming.trySend(Received(from, value))
    }

    /** Safe from any thread and at any time, also while a call waits. */
    fun close() {
        end(IOException("closed"))
        val g = synchronized(this) { gatt.also { gatt = null } }
        g?.disconnect()
        g?.close()
    }

    private suspend fun ask(kind: Kind, limitMs: Long, start: (BluetoothGatt) -> Boolean): Answer? {
        // One that was given up on may still be running, and its late answer must not count for this one.
        val earlier = synchronized(this) { call }
        if (earlier?.kind?.busy == true) withTimeoutOrNull(limitMs) { earlier.answer.join() } ?: return null
        val mine = Call(kind)
        val g = synchronized(this) {
            lost?.let { throw it }
            call = mine
            gatt ?: throw IOException("not connected")
        }
        if (!start(g)) {
            mine.answer.cancel()
            return null
        }
        return withTimeoutOrNull(limitMs) { mine.answer.await() }
    }

    private fun answer(kind: Kind, answer: Answer) {
        synchronized(this) { call }?.takeIf { it.kind == kind }?.answer?.complete(answer)
    }

    private fun end(why: IOException) {
        val waiting = synchronized(this) {
            if (lost != null) return
            lost = why
            call
        }
        waiting?.answer?.completeExceptionally(why)
        incoming.close(why)
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) answer(Kind.CONNECT, Answer(status))
            else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                end(GattLost(status))
                close()
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = answer(Kind.DISCOVER, Answer(status))

        // Also comes unasked, when the earbuds want another size.
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) this@GattClient.mtu = mtu
            answer(Kind.MTU, Answer(status))
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = answer(Kind.SUBSCRIBE, Answer(status))

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) = answer(Kind.WRITE, Answer(status))

        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) =
            answer(Kind.READ, Answer(status, value.copyOf()))

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) =
            deliver(characteristic.uuid, value.copyOf())

        // Before Android 13 only these two are called, since then only the two above.
        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) =
            onCharacteristicRead(gatt, characteristic, characteristic.value ?: ByteArray(0), status)

        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) =
            onCharacteristicChanged(gatt, characteristic, characteristic.value ?: ByteArray(0))
    }

    @Suppress("DEPRECATION")
    private fun BluetoothGatt.put(c: BluetoothGattCharacteristic, value: ByteArray, type: Int): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            writeCharacteristic(c, value, type) == BluetoothStatusCodes.SUCCESS
        } else {
            c.writeType = type
            c.setValue(value) && writeCharacteristic(c)
        }

    @Suppress("DEPRECATION")
    private fun BluetoothGatt.put(d: BluetoothGattDescriptor, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= 33) writeDescriptor(d, value) == BluetoothStatusCodes.SUCCESS
        else d.setValue(value) && writeDescriptor(d)

    companion object {
        const val MIN_MTU = 23
        const val CONNECT_MS = 10_000L
        private const val DISCOVER_MS = 5_000L
        private const val DISCOVER_TRIES = 3
        private const val DISCOVER_GAP_MS = 1_000L
        private const val MTU_MS = 3_000L
        private const val ANSWER_MS = 3_000L
        /** Longer than the others: the first subscription can make both sides encrypt the connection. */
        private const val SUBSCRIBE_MS = 10_000L
        private val CLIENT_CONFIG: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
