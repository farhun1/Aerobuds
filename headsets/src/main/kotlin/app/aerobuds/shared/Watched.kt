package app.aerobuds.shared

import io.github.omegadestroyer.pairfree.bluetooth.ControlLink
import io.github.omegadestroyer.pairfree.brands.GattChannel
import io.github.omegadestroyer.pairfree.brands.GattSpec
import io.github.omegadestroyer.pairfree.brands.LeTarget
import io.github.omegadestroyer.pairfree.brands.PropertyGattChannel
import io.github.omegadestroyer.pairfree.brands.Transport
import kotlinx.coroutines.flow.onEach

/**
 * Notices when something is sent and heard. A brand's session shows a change before the earphones have answered, so
 * only the traffic tells a confirmed change from a hoped-for one.
 */
internal class Watched(private val real: Transport) : Transport by real {
    /** How many messages came in, and when the last one did, as [System.nanoTime] has it. */
    @Volatile var heard = 0L
        private set
    /** What [heard] was when the last channel began to open. */
    @Volatile var fresh = 0L
        private set
    @Volatile var heardAt = System.nanoTime()
        private set

    /** What [heard] was when the first message since [expect] went out; null while none has. */
    @Volatile private var before: Long? = null
    @Volatile private var turn = 0

    fun expect() {
        turn++
        before = null
    }

    /** Something went out since [expect]. */
    val sent get() = before != null

    /** Something came in after that. */
    val answered get() = before?.let { heard > it } == true

    /**
     * Counts only once it went out, and not if that began before [expect]. The answer can be there before it is known to have gone
     * out, so what was heard until now is noted first.
     */
    private inline fun sending(send: () -> Unit) {
        val until = heard
        val mine = turn
        send()
        if (before == null && mine == turn) before = until
    }

    private inline fun opening(connect: () -> Unit) {
        fresh = heard
        connect()
    }

    private fun onHeard() {
        heard++
        heardAt = System.nanoTime()
    }

    override fun serial(address: String, uuid: String, log: (String) -> Unit): ControlLink = Link(real.serial(address, uuid, log))
    override fun usb(address: String): ControlLink = Link(real.usb(address))
    override fun envelopeGatt(target: LeTarget, service: String, log: (String) -> Unit): ControlLink = Link(real.envelopeGatt(target, service, log))
    override fun appleChannel(address: String, log: (String) -> Unit): ControlLink = Link(real.appleChannel(address, log))

    override fun gatt(target: LeTarget, spec: GattSpec, log: (String) -> Unit): GattChannel {
        val link = real.gatt(target, spec, log)
        return object : GattChannel by link {
            override suspend fun connect() = opening { link.connect() }
            override suspend fun send(frame: ByteArray) = sending { link.send(frame) }
            override fun reads() = link.reads().onEach { onHeard() }
        }
    }

    override fun propertyGatt(target: LeTarget, aliases: Map<Int, String>, log: (String) -> Unit): PropertyGattChannel {
        val link = real.propertyGatt(target, aliases, log)
        return object : PropertyGattChannel by link {
            override suspend fun connect() = opening { link.connect() }
            override suspend fun send(frame: ByteArray) = sending { link.send(frame) }
            override fun reads() = link.reads().onEach { onHeard() }
        }
    }

    private inner class Link(private val link: ControlLink) : ControlLink by link {
        override suspend fun connect() = opening { link.connect() }
        override suspend fun send(frame: ByteArray) = sending { link.send(frame) }
        override fun reads() = link.reads().onEach { onHeard() }
    }
}
