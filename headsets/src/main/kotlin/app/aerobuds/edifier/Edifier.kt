package app.aerobuds.edifier

import app.aerobuds.headset.*
import java.util.concurrent.ConcurrentHashMap

/**
 * Edifier. The messages are open: no key and no sign-in. They were learned from mEDIFIER (MIT licence), and from the notes of
 * HyperEars, BudsLink and EncoDeck (GPL), of which no code is used here.
 *
 * Some models listen only on a second, low-energy channel, which an app has to search for. That needs one more
 * permission, so it is left out; those models get the standard features.
 */
object Edifier : Brand {
    const val SERVICE = "edf00000-edfe-dfed-fedf-edfedfedfedf"

    override val summary = "Battery and settings, not yet tested"
    override val busy = "The headset did not open its control channel. Check that it is connected. If the Edifier ConneX app is running, force-stop it, then tap Connect."
    override val notice = "Aerobuds has not been tested with Edifier headsets yet. After every change it shows what the headset reports back."

    /** Questions at which a headset hung up, by its name. Kept only while the app runs. */
    internal val refused = ConcurrentHashMap<String, Set<Int>>()

    override fun channel(name: String, uuids: Set<String>) = Channel.Rfcomm(SERVICE).takeIf { SERVICE in uuids }
    override fun open(wire: Wire, name: String) = EdifierHeadset(wire, name)
}

internal object Ed {
    const val GAME = 0x08
    const val SET_GAME = 0x09
    const val TONE = 0x05
    const val SET_TONE = 0x06
    const val LDAC = 0x48
    const val SET_LDAC = 0x49
    const val SET_NOISE = 0xC1
    const val SET_PRESET = 0xC4
    const val FIRMWARE = 0xC6
    const val NOISE = 0xCC
    const val BATTERY = 0xD0
    const val SET_TIMER = 0xD1
    const val STOP_TIMER = 0xD2
    const val TIMER = 0xD3
    const val PRESET = 0xD5
    const val HELLO = 0xD8
    const val BUTTON = 0xF0
    const val SET_BUTTON = 0xF1
    const val EARBUDS = 0xF2
    const val WEAR = 0xFB
    const val SET_WEAR = 0xFC
    // 0x07 resets the headset, 0xCD to 0xCF disconnect it, switch it off or make it pair again. They are never sent.

    class Message(val command: Int, val data: ByteArray)

    /** Older headsets and newer ones pack their messages differently. */
    enum class Form {
        /** `AA, length, command, data, checksum (2 bytes, high byte first)`. */
        OLD {
            override fun frame(start: Int, command: Int, data: ByteArray): ByteArray {
                val packet = bytes(start, data.size + 1, command) + data
                return packet + sum(packet).let { bytes(it shr 8, it) }
            }
            override fun length(d: ByteArray, at: Int) = if (at + 2 > d.size) null else d.u(at + 1) + 4
            override fun fits(p: ByteArray) = p.size >= 5 && sum(p.copyOf(p.size - 2)) and 0xFFFF == (p.u(p.size - 2) shl 8 or p.u(p.size - 1))
            override fun message(p: ByteArray) = Message(p.u(2), p.copyOfRange(3, p.size - 2))
            private fun sum(d: ByteArray) = d.fold(0x2019) { all, b -> all + (b.toInt() and 0xFF) }
        },
        /** `AA, EC, command, length (2 bytes, high byte first), data, checksum`. */
        NEW {
            override fun frame(start: Int, command: Int, data: ByteArray): ByteArray {
                val packet = bytes(start, APP, command, data.size shr 8, data.size) + data
                return packet + packet.sum().toByte()
            }
            override fun length(d: ByteArray, at: Int) = if (at + 5 > d.size) null else if (d.u(at + 1) != APP) 0 else (d.u(at + 3) shl 8 or d.u(at + 4)) + 6
            override fun fits(p: ByteArray) = p.copyOf(p.size - 1).sum().toByte() == p[p.size - 1]
            override fun message(p: ByteArray) = Message(p.u(2), p.copyOfRange(5, p.size - 1))
        };

        abstract fun frame(start: Int, command: Int, data: ByteArray): ByteArray

        /** How long the message at [at] is; null if that is not there yet, 0 if it is no message. */
        abstract fun length(d: ByteArray, at: Int): Int?
        abstract fun fits(p: ByteArray): Boolean
        abstract fun message(p: ByteArray): Message
    }

    private const val APP = 0xEC
    private const val OUT = 0xAA
    /** Some answers start with the second one. */
    private val IN = setOf(0xBB, 0xCC)
    private const val MAX_LENGTH = 1024

    /** Most newer models change every byte of the data like this. It hides nothing. */
    fun mask(d: ByteArray) = ByteArray(d.size) { (d.u(it) xor 0xA5).toByte() }

    fun frame(form: Form, command: Int, data: ByteArray = ByteArray(0)) = form.frame(OUT, command, data)

    /** What a headset would send. */
    fun reply(form: Form, command: Int, data: ByteArray) = form.frame(0xBB, command, data)

    /** Turns an arbitrarily split byte stream into messages. */
    class Reader {
        private var rest = ByteArray(0)

        fun feed(chunk: ByteArray, form: Form): List<Message> {
            rest += chunk
            val out = mutableListOf<Message>()
            var at = 0
            // Where a message starts that is not complete yet. The search goes on after it, in case it only looks like one.
            var open: Int? = null
            while (at < rest.size) {
                val length = if (rest.u(at) in IN) form.length(rest, at) else 0
                if (length == null || length in 5..MAX_LENGTH && at + length > rest.size) open = open ?: at
                else if (length in 5..MAX_LENGTH) {
                    val packet = rest.copyOfRange(at, at + length)
                    if (form.fits(packet)) {
                        out += form.message(packet)
                        at += length
                        open = null
                        continue
                    }
                }
                at++
            }
            rest = rest.copyOfRange(open ?: at, rest.size)
            return out
        }
    }
}
