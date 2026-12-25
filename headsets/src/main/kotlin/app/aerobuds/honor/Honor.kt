package app.aerobuds.honor

import app.aerobuds.headset.Brand
import app.aerobuds.headset.Channel
import app.aerobuds.headset.Wire
import app.aerobuds.headset.bytes
import app.aerobuds.headset.u

object Honor : Brand {
    override val summary = "Noise control and settings"
    override val busy = "The earbuds did not open their control channel. Check that they are connected. If HONOR’s own app is running, force-stop it, then tap Connect."
    override val notice = "Of all HONOR models, only the CHOICE AM61 Pro has been tested with Aerobuds. After every change it shows what the headset reports back."

    override fun channel(name: String, uuids: Set<String>): Channel? {
        val honor = name.trim().let { it.startsWith("HONOR", true) || it.startsWith("荣耀") }
        return Channel.Rfcomm(Channel.SPP).takeIf { honor && Channel.SPP in uuids }
    }

    override fun open(wire: Wire, name: String) = HonorHeadset(wire, name)
}

/**
 * The messages HONOR earbuds use, which they share with HUAWEI ones. Learned from the notes and tests of the
 * OpenFreebuds project; none of its code is used here.
 *
 * `5A, length (2 bytes), 0, command (2 bytes), fields, checksum (2 bytes)`, where a field is `number, length, value`.
 * A question lists the fields it wants with nothing in them.
 */
internal object Hw {
    const val INFO = 0x0107
    const val BATTERY = 0x0108
    const val BATTERY_CHANGED = 0x0127
    const val SET_PROPERTY = 0x0139
    const val PROPERTY = 0x013A
    const val PROPERTY_CHANGED = 0x013B
    const val NOISE_CHANGED = 0x2B03
    const val SET_NOISE = 0x2B04
    const val SET_CYCLE = 0x2B18
    const val CYCLE = 0x2B19
    const val WORN = 0x2B25
    const val NOISE = 0x2B2A
    const val TWO_DEVICES = 0x2B2E
    const val SET_TWO_DEVICES = 0x2B2F
    const val HOSTS = 0x2B33
    const val HOST_ACTION = 0x2B34
    const val OWN_HOST = 0x2B39
    const val SET_RING = 0x2B73
    const val REACHABLE = 0x2B74
    const val RINGING = 0x2B76
    const val RINGING_CHANGED = 0x2B77

    /** The field that says how a change went, and its value for "done". */
    const val RESULT = 0x7F
    val DONE = bytes(0, 1, 0x86, 0xA0)

    /** No message this app understands comes near this. */
    private const val MAX_LENGTH = 2048

    class Packet(val command: Int, val body: ByteArray) {
        private val fields by lazy { fields(body) }
        fun field(number: Int): ByteArray? = fields.lastOrNull { it.first == number }?.second
        /** The value of a one-byte field. */
        fun byte(number: Int): Int? = field(number)?.takeIf { it.size == 1 }?.u(0)
    }

    fun frame(command: Int, vararg fields: Pair<Int, ByteArray>): ByteArray {
        val body = fields.fold(bytes(0, command shr 8, command)) { all, (number, value) -> all + bytes(number, value.size) + value }
        val start = bytes(0x5A, body.size shr 8, body.size) + body
        val sum = checksum(start, start.size)
        return start + bytes(sum shr 8, sum)
    }

    /** Asks for the fields [wanted]. */
    fun question(command: Int, vararg wanted: Int) = frame(command, *wanted.map { it to ByteArray(0) }.toTypedArray())

    /** CRC-16/XMODEM of the first [size] bytes. */
    fun checksum(data: ByteArray, size: Int): Int {
        var sum = 0
        for (i in 0 until size) {
            sum = sum xor (data.u(i) shl 8)
            repeat(8) { sum = if (sum and 0x8000 != 0) (sum shl 1) xor 0x1021 else sum shl 1 }
        }
        return sum and 0xFFFF
    }

    /** `number, length, value` and so on. The [long] form spends one or more bytes of seven bits on each length. Stops where the data ends early. */
    fun fields(data: ByteArray, long: Boolean = false): List<Pair<Int, ByteArray>> {
        val out = mutableListOf<Pair<Int, ByteArray>>()
        var at = 0
        while (at + 2 <= data.size) {
            val number = data.u(at++)
            var length = data.u(at++)
            if (long) {
                var more = length and 0x80 != 0
                length = length and 0x7F
                var shift = 7
                while (more && at < data.size && shift <= 14) {
                    val b = data.u(at++)
                    more = b and 0x80 != 0
                    length = length or ((b and 0x7F) shl shift)
                    shift += 7
                }
            }
            if (at + length > data.size) break
            out += number to data.copyOfRange(at, at + length)
            at += length
        }
        return out
    }

    /** Turns an arbitrarily split byte stream into messages. */
    class Reader {
        private var rest = ByteArray(0)

        fun feed(chunk: ByteArray): List<Packet> {
            rest += chunk
            val out = mutableListOf<Packet>()
            var at = 0
            while (at < rest.size) {
                if (rest.u(at) != 0x5A) { at++; continue }
                if (at + 3 > rest.size) break
                val length = (rest.u(at + 1) shl 8) or rest.u(at + 2)
                if (length !in 3..MAX_LENGTH) { at++; continue }
                val end = at + length + 5
                if (end > rest.size) break
                val whole = rest.copyOfRange(at, end)
                if (checksum(whole, whole.size - 2) != (whole.u(whole.size - 2) shl 8 or whole.u(whole.size - 1))) { at++; continue }
                out += Packet((whole.u(4) shl 8) or whole.u(5), whole.copyOfRange(6, whole.size - 2))
                at = end
            }
            rest = rest.copyOfRange(at, rest.size)
            return out
        }
    }
}
