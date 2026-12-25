package app.aerobuds.fastpair

import app.aerobuds.headset.*
import java.io.IOException

data class FpState(
    val battery: Fp.Battery? = null,
    val firmware: String? = null,
    val noise: Fp.Noise? = null,
    /** Two separate earbuds, which can ring one at a time. */
    val twoBuds: Boolean = false,
)

/**
 * The standard features of any Fast Pair earphones, over an already-open stream.
 * Changing the noise mode is left out on purpose: the standard reserves that for the
 * phone's own Fast Pair service, so the mode is only shown.
 */
class FpHeadset(wire: Wire) : StreamHeadset(wire) {
    private val reader = Fp.Reader()

    /** Changed by the reader thread only. */
    @Volatile var state = FpState()
        private set

    override val snapshot: Snapshot get() = snapshot(state)
    override val ringSeconds get() = RING_SECONDS

    override fun start() {
        listen()
        refresh()?.let { throw IOException(it) }
    }

    override fun receive(bytes: ByteArray) = reader.feed(bytes).forEach(::receive)

    private fun receive(m: Fp.Message) {
        // Payloads can hold an address or a key, so only their size is logged.
        log("fast pair in %02X/%02X, %d bytes".format(m.group, m.code, m.data.size))
        val old = state
        when (m.group) {
            Fp.DEVICE_INFO -> when (m.code) {
                Fp.BATTERY -> Fp.battery(m.data)?.let { state = old.copy(battery = it, twoBuds = old.twoBuds || (it.left != null && it.right != null)) }
                // Bit 0 is the right or only unit, bit 1 the left. Bit 1 alone still means a two-bud set (right bud in
                // the case), so it counts: a single unit never sets it.
                Fp.COMPONENTS -> if (m.data.size == 1 && m.data[0] > 1) state = old.copy(twoBuds = true)
                Fp.FIRMWARE -> Fp.firmware(m.data)?.let { state = old.copy(firmware = it) }
            }
            Fp.HEARABLE -> if (m.code == Fp.ANC) Fp.noise(m.data)?.let { state = old.copy(noise = it) }
            Fp.DEVICE_ACTION -> if (m.code == Fp.RING && m.data.isNotEmpty()) {
                say(Fp.ACK, 1, byteArrayOf(Fp.DEVICE_ACTION.toByte(), Fp.RING.toByte(), m.data[0]))
                if (m.data[0] == 0.toByte()) silent()
            }
            Fp.ACK -> acknowledged(m)
        }
        if (state != old) changed()
    }

    /** ACK: `group, code, ...`. NAK: `reason, group, code, ...`. */
    private fun acknowledged(m: Fp.Message) {
        val at = if (m.code == 2) 1 else 0
        if (m.data.size < at + 2 || m.data[at].toInt() != Fp.DEVICE_ACTION || m.data[at + 1].toInt() != Fp.RING) return
        // A yes becomes "already doing it".
        answered(Fp.RING, byteArrayOf(if (m.code == 1) 4 else m.data[0]))
    }

    private fun say(group: Int, code: Int, data: ByteArray = ByteArray(0)) {
        log("fast pair out %02X/%02X".format(group, code))
        send(Fp.frame(group, code, data))
    }

    /** Asks for what is not sent by itself on connecting. Answers arrive in [state]. */
    override fun refresh(): String? = try {
        say(Fp.DEVICE_INFO, Fp.COMPONENTS_REQUEST)
        say(Fp.HEARABLE, Fp.GET_ANC)
        null
    } catch (e: Exception) {
        "The earphones did not answer"
    }

    /** [left] and [right] ring, the rest is silent. The tone ends by itself after [RING_SECONDS]. */
    override fun ring(left: Boolean, right: Boolean): String? {
        val mask = when {
            // A single unit knows only "ring" and "stop".
            !state.twoBuds -> if (left || right) 1 else 0
            else -> (if (right) 1 else 0) or (if (left) 2 else 0)
        }
        log("fast pair out ring")
        val data = if (mask == 0) byteArrayOf(0) else byteArrayOf(mask.toByte(), RING_SECONDS.toByte())
        val reply = ask(Fp.RING, Fp.frame(Fp.DEVICE_ACTION, Fp.RING, data), REPLY_MS) ?: return "No reply from the earphones"
        return when (reply[0].toInt()) {
            0 -> "These earphones cannot play a sound"
            1 -> "The earphones are busy"
            2 -> "The earphones refused, for example because they are being worn"
            4 -> null
            else -> "The earphones refused"
        }
    }

    override fun set(id: String, values: List<Int>): String? = "These earphones do not have this setting"

    companion object {
        const val RING_SECONDS = 60
        private const val REPLY_MS = 2500L

        fun snapshot(s: FpState) = Snapshot(
            battery = s.battery?.let(::cells).orEmpty(),
            sections = listOfNotNull(
                s.noise?.let { noise ->
                    val look = when (noise) {
                        Fp.Noise.OFF -> Look.OFF
                        Fp.Noise.TRANSPARENCY -> Look.TRANSPARENCY
                        Fp.Noise.CANCELLING, Fp.Noise.ADAPTIVE -> Look.CANCELLING
                    }
                    Section(
                        Page.NOISE, "Noise control", Picture(look), Note("Current mode: ${noise.label}"),
                        Note("Change it on the earphones. The Fast Pair standard lets only the phone’s own service change it.", dim = true),
                    )
                },
                s.firmware?.let { Section(Page.DEVICE, "Firmware", Note(it)) },
            ),
            ring = if (s.twoBuds) Ring.EACH else Ring.ONE,
        )

        /** A single unit reports itself as "left". */
        fun cells(b: Fp.Battery): List<Cell> = listOf(Part.LEFT to b.left, Part.RIGHT to b.right, Part.CASE to b.case)
            .mapNotNull { (part, c) -> c?.let { Cell(if (b.right == null && b.case == null) Part.SINGLE else part, it.percent, it.charging) } }
    }
}
