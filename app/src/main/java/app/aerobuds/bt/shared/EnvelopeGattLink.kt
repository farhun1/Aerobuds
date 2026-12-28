// From PairFree (https://github.com/Omega-Destroyer/PairFree), GPL-3.0-or-later, adapted.
package app.aerobuds.bt.shared

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGattCharacteristic
import android.content.Context
import io.github.omegadestroyer.pairfree.brands.PropertyGattChannel
import io.github.omegadestroyer.pairfree.protocol.GattEnvelope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID

/**
 * A control channel spread over many characteristics, each read, written and notified on its own. A frame here is a
 * [GattEnvelope], which names the characteristic by a number: for QCY's earbuds the short form of the UUIDs in [service], and
 * without a service the number [aliases] gives a UUID, wherever it is.
 */
internal class EnvelopeGattLink(
    context: Context,
    device: BluetoothDevice,
    private val service: UUID?,
    private val aliases: Map<UUID, Int>,
    private val log: (String) -> Unit,
) : LeLink(log, { GattClient(context, device, BluetoothDevice.TRANSPORT_LE, log) }), PropertyGattChannel {
    /** The earbuds answered and lack what is needed, so another try would find the same. */
    private class NoService : IOException("no control service")

    @Volatile private var characteristics: Map<Int, BluetoothGattCharacteristic> = emptyMap()
    private val sending = Mutex()
    override val readable: Set<Int> get() = characteristics.filterValues { it.has(BluetoothGattCharacteristic.PROPERTY_READ) }.keys
    override val writable: Set<Int>
        get() = characteristics.filterValues { it.has(BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) }.keys

    private fun number(uuid: UUID): Int? = if (service != null) shortId(uuid) else aliases[uuid]

    private fun BluetoothGattCharacteristic.has(property: Int) = properties and property != 0

    /** As often as QCY's app tries. */
    override suspend fun open() {
        for (n in 1..TRIES) {
            val c = next()
            try {
                c.connect()
                withTimeoutOrNull(SET_UP_MS) { setUp(c) } ?: throw IOException("the channel did not open in time")
                return
            } catch (e: IOException) {
                if (e is NoService || n == TRIES) throw e
                log("gatt: try $n failed, ${e.message}")
                delay(1_000)
            }
        }
    }

    private suspend fun setUp(c: GattClient) {
        c.askForSpeed()
        if (!c.discover()) throw IOException("no services found")
        val all = c.services.filter { service == null || it.uuid == service }.flatMap { it.characteristics }
            .mapNotNull { characteristic -> number(characteristic.uuid)?.let { it to characteristic } }
        if (all.isEmpty()) throw NoService()
        for ((_, characteristic) in all) {
            if (characteristic.has(BluetoothGattCharacteristic.PROPERTY_NOTIFY)) c.subscribe(characteristic)
        }
        c.requestMtu(512)
        // Where one is there twice, the first counts, as it does for Android.
        characteristics = all.asReversed().toMap()
    }

    /** Carries out one read or write. What a read brings back comes through [reads]. */
    override suspend fun send(frame: ByteArray): Unit = sending.withLock {
        val c = client ?: throw IOException("not connected")
        val out = GattEnvelope.out(frame) ?: throw IOException("not an envelope")
        val to = characteristics[out.short] ?: throw IOException("the earbuds lack this characteristic")
        withContext(Dispatchers.IO) {
            val answer = if (out.operation == GattEnvelope.READ) {
                c.read(to)?.also { if (it.ok) c.deliver(to.uuid, it.value) }
            } else {
                val withResponse = to.has(BluetoothGattCharacteristic.PROPERTY_WRITE)
                c.write(to, out.value, if (withResponse) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
            }
            if (answer?.ok != true) throw IOException("the earbuds did not take it (status ${answer?.status})")
        }
    }

    override fun frame(received: Received): ByteArray? = number(received.from)?.let { GattEnvelope.received(it, received.value) }

    private companion object {
        const val TRIES = 4
        const val SET_UP_MS = 25_000L
    }
}

/** The 16 bits in which a standard Bluetooth UUID differs from the others. */
internal fun shortId(uuid: UUID): Int = ((uuid.mostSignificantBits shr 32) and 0xFFFF).toInt()
