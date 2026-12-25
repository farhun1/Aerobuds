package app.aerobuds.fastpair

/**
 * Google Fast Pair "message stream": a public standard that earphones of many brands speak.
 * https://developers.google.com/nearby/fast-pair/specifications/extensions/messagestream
 * No Android types, so it is unit testable.
 */
object Fp {
    const val DEVICE_INFO = 3
    const val DEVICE_ACTION = 4
    const val HEARABLE = 8
    const val ACK = 0xFF

    const val BATTERY = 3
    const val COMPONENTS_REQUEST = 5
    const val COMPONENTS = 6
    const val FIRMWARE = 9
    const val RING = 1
    const val GET_ANC = 0x11
    const val ANC = 0x13

    /** No message this app understands comes near this; a longer one is skipped, not stored. */
    private const val MAX_DATA = 1024

    class Message(val group: Int, val code: Int, val data: ByteArray)

    enum class Noise(val bit: Int, val label: String) {
        TRANSPARENCY(0x80, "Transparency"), ADAPTIVE(0x40, "Adaptive"), OFF(0x20, "Off"), CANCELLING(0x08, "Noise cancelling")
    }

    /** Percentages; null is a part the earphones did not report. */
    data class Cell(val percent: Int, val charging: Boolean)
    data class Battery(val left: Cell?, val right: Cell?, val case: Cell?)

    fun frame(group: Int, code: Int, data: ByteArray = ByteArray(0)): ByteArray =
        byteArrayOf(group.toByte(), code.toByte(), (data.size shr 8).toByte(), data.size.toByte()) + data

    /** Turns an arbitrarily split byte stream into messages. */
    class Reader {
        private val head = ByteArray(4)
        private var headSize = 0
        private var data = ByteArray(0)
        private var filled = 0
        private var skip = 0

        fun feed(chunk: ByteArray, size: Int = chunk.size): List<Message> {
            val out = ArrayList<Message>()
            var i = 0
            while (i < size) {
                if (skip > 0) {
                    val n = minOf(skip, size - i)
                    skip -= n
                    i += n
                    continue
                }
                if (headSize < 4) {
                    head[headSize++] = chunk[i++]
                    if (headSize < 4) continue
                    val length = (head.u(2) shl 8) or head.u(3)
                    if (length > MAX_DATA) {
                        skip = length
                        headSize = 0
                        continue
                    }
                    data = ByteArray(length)
                    filled = 0
                } else {
                    val n = minOf(data.size - filled, size - i)
                    chunk.copyInto(data, filled, i, i + n)
                    filled += n
                    i += n
                }
                if (filled == data.size) {
                    out += Message(head.u(0), head.u(1), data)
                    headSize = 0
                }
            }
            return out
        }
    }

    private fun ByteArray.u(i: Int) = this[i].toInt() and 0xFF

    /** Left, right, case. A single unit sends one byte (seen on a neckband). Null when nothing usable was reported. */
    fun battery(d: ByteArray): Battery? {
        fun cell(i: Int) = d.getOrNull(i)?.let { Cell(d.u(i) and 0x7F, d.u(i) and 0x80 != 0) }?.takeIf { it.percent <= 100 }
        return Battery(cell(0), cell(1), cell(2)).takeIf { it.left != null || it.right != null || it.case != null }
    }

    fun firmware(d: ByteArray): String? =
        d.toString(Charsets.UTF_8).filter { !it.isISOControl() }.trim().take(40).ifEmpty { null }

    /** `version, shown, settable, current`; exactly one bit is current. */
    fun noise(d: ByteArray): Noise? = if (d.size < 4) null else Noise.entries.firstOrNull { it.bit == d.u(3) }
}
