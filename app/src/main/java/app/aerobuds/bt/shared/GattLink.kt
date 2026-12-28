// From PairFree (https://github.com/Omega-Destroyer/PairFree), GPL-3.0-or-later, adapted.
package app.aerobuds.bt.shared

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.content.Context
import io.github.omegadestroyer.pairfree.brands.GattChannel
import io.github.omegadestroyer.pairfree.brands.GattPairing
import io.github.omegadestroyer.pairfree.brands.GattSpec
import io.github.omegadestroyer.pairfree.brands.GattUuids
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID

/**
 * A command channel over GATT: one characteristic that notifies and one that is written to, where each notification is one frame.
 * [spec] says how the brand's own app opens it; its steps and waits come from there, because some earbuds stay silent without them.
 */
@SuppressLint("MissingPermission")
internal class GattLink(
    context: Context,
    private val device: BluetoothDevice,
    private val spec: GattSpec,
    private val log: (String) -> Unit,
) : LeLink(log, { GattClient(context, device, if (spec.classic) BluetoothDevice.TRANSPORT_BREDR else BluetoothDevice.TRANSPORT_LE, log) }), GattChannel {
    private class Command(val service: BluetoothGattService, val notify: BluetoothGattCharacteristic, val write: BluetoothGattCharacteristic)

    /** Null until the channel is open. */
    @Volatile private var command: Command? = null
    @Volatile private var longestWrite = DEFAULT_LONGEST_WRITE
    private val sending = Mutex()
    override val mtu: Int get() = client?.mtu ?: GattClient.MIN_MTU

    override suspend fun open() {
        withTimeoutOrNull(OPEN_MS + if (spec.pairing != null) BOND_MS else 0) {
            if (spec.settle) delay(500)
            var retries = 0
            while (true) {
                val c = next()
                try {
                    c.connect()
                    command = setUp(c)
                    return@withTimeoutOrNull
                } catch (e: GattLost) {
                    // Android's "something went wrong". The brands' own apps try again too.
                    if (e.status != GATT_ERROR || retries++ == RETRIES) throw e
                    delay(SETTLE_MS)
                }
            }
        } ?: throw IOException("the channel did not open in time")
    }

    private suspend fun setUp(c: GattClient): Command {
        if (!spec.discoverFirst) {
            delay(spec.mtuDelayMs)
            c.requestMtu(spec.uuids.mtu)
            if (spec.settle) delay(if (bonded()) 2_000 else SETTLE_MS)
        }
        val command = discover(c)
        if (spec.discoverFirst) {
            delay(spec.mtuDelayMs)
            c.askForSpeed()
            c.requestMtu(spec.uuids.mtu)
        }
        spec.lengthCharacteristic?.let { command.service.getCharacteristic(UUID.fromString(it)) }?.let { length ->
            c.read(length)?.takeIf { it.ok }?.let { writeLength(it.value) }?.let { longestWrite = it }
        }

        // Everything but the main subscription may fail: the earbuds can still be controlled then.
        val raw = command.service.getCharacteristic(RAW)
        if (spec.rawNotify && raw != null) {
            c.subscribe(raw)
            spec.rawPreamble?.let { c.write(raw, it, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) }
        }
        spec.pairing?.let { if (!bonded()) bond(c, it) }
        if (spec.settle) delay(1_000)
        val answer = c.subscribe(command.notify)
        if (answer?.ok != true) throw IOException("subscribing refused (status ${answer?.status})")
        if (spec.batteryLevel) c.characteristic(BATTERY_LEVEL)?.let { level ->
            if (spec.settle) delay(600)
            c.subscribe(level)
            c.read(level)?.takeIf { it.ok }?.let { c.deliver(BATTERY_LEVEL, it.value) }
        }
        spec.startupQuery?.let { query ->
            val to = c.services.firstOrNull { it.uuid == UUID.fromString(query.service) }?.getCharacteristic(UUID.fromString(query.characteristic)) ?: return@let
            if (c.subscribe(to)?.ok == true) c.write(to, query.request, writeType(to))
        }
        return command
    }

    private suspend fun discover(c: GattClient): Command {
        if (!c.discover()) throw IOException("no services found")
        commandIn(c.services)?.let { return it }
        // After a firmware update Android may still remember the old services.
        if (spec.settle && c.refreshCache()) {
            delay(SETTLE_MS)
            if (c.discover()) commandIn(c.services)?.let { return it }
        }
        throw IOException("no command service")
    }

    private fun commandIn(services: List<BluetoothGattService>): Command? {
        if (spec.uuids.service == GattUuids.FIRST_SERVICE) {
            val first = services.firstOrNull()?.takeIf { it.characteristics.size >= 2 } ?: return null
            return Command(first, first.characteristics[0], first.characteristics[1])
        }
        val expected = UUID.fromString(spec.uuids.service)
        val notify = UUID.fromString(spec.uuids.notify)
        val write = UUID.fromString(spec.uuids.write)
        // Some models have the two characteristics in another service than the listed one.
        return services.sortedByDescending { it.uuid == expected }.firstNotNullOfOrNull { s ->
            val n = s.getCharacteristic(notify)
            val w = s.getCharacteristic(write)
            if (n != null && w != null) Command(s, n, w) else null
        }
    }

    private fun bonded() = device.bondState == BluetoothDevice.BOND_BONDED

    /** Sennheiser's steps: reset the pairing, ask for the user's press on the earbuds, then read something encrypted until Android has paired. */
    private suspend fun bond(c: GattClient, pairing: GattPairing) {
        val steps = c.characteristic(UUID.fromString(pairing.characteristic)) ?: return
        log("gatt: not bonded, starting the pairing")
        c.write(steps, byteArrayOf(0), BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ?: return
        delay(200)
        c.write(steps, byteArrayOf(1), BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
        val encrypted = c.characteristic(UUID.fromString(pairing.encrypted))
        withTimeoutOrNull(BOND_MS) {
            while (!bonded()) {
                encrypted?.let { c.read(it) }
                delay(1_000)
            }
        } ?: throw IOException("not paired after a minute")
    }

    private fun writeType(c: BluetoothGattCharacteristic): Int {
        val offersNoResponse = c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
        return if (spec.writeNoResponse || (spec.writeByProperty && offersNoResponse)) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
    }

    override suspend fun send(frame: ByteArray): Unit = sending.withLock {
        val c = client
        val to = command?.write
        if (c == null || to == null) throw IOException("not connected")
        withContext(Dispatchers.IO) {
            for (piece in if (spec.lengthCharacteristic != null) pieces(frame, longestWrite) else listOf(frame)) {
                val answer = c.write(to, piece, writeType(to))
                if (answer?.ok != true) throw IOException("write failed (status ${answer?.status})")
            }
        }
    }

    override fun frame(received: Received): ByteArray = received.value

    private companion object {
        /** JBL's extra characteristic for the first steps of some models. */
        val RAW: UUID = UUID.fromString("65786365-6c70-6f69-6e74-2e636f6d0003")
        val BATTERY_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        const val OPEN_MS = 25_000L
        const val BOND_MS = 60_000L
        const val GATT_ERROR = 133
        const val RETRIES = 3
        const val SETTLE_MS = 800L
        const val DEFAULT_LONGEST_WRITE = 17
    }
}

/** [frame] cut into pieces of at most [longest] bytes. */
internal fun pieces(frame: ByteArray, longest: Int): List<ByteArray> =
    if (frame.size <= longest) listOf(frame) else (frame.indices step longest).map { frame.copyOfRange(it, minOf(it + longest, frame.size)) }

/** How many bytes one write may hold, as Sony's earbuds say it: two bytes, the high one first. Null when it makes no sense. */
internal fun writeLength(value: ByteArray): Int? =
    if (value.size < 2) null else (((value[0].toInt() and 0xFF) shl 8) or (value[1].toInt() and 0xFF)).takeIf { it in 1..512 }
