package app.aerobuds.soundcore

import app.aerobuds.headset.*

/**
 * soundcore by Anker. How this package is laid out:
 * - `Soundcore.kt`: how to recognise the headsets, and how messages are packed
 * - `Models.kt`: one entry per model, with the order in which it reports its settings
 * - `State.kt`: finds a setting in such a report
 * - `Groups.kt`, `Settings.kt`, `Noise.kt`: what each setting is called and how it is changed
 * - `Equalizer.kt`, `Buttons.kt`: the two that need more than that
 * - `SoundcoreHeadset.kt`: the conversation with the headset
 *
 * All of it was learned from the notes and tests of the OpenSCQ30 project; none of its code is used here.
 */
object Soundcore : Brand {
    // The end differs from model to model.
    private const val SERVICE = "0cf12d31-fac3-4553-bd80-d6832e7"

    // Older models have only the standard serial port, which other brands have too.
    private val NAME = Regex("soundcore|\\banker\\b|^(life (q|p|a|note|dot|tune)|liberty \\d)", RegexOption.IGNORE_CASE)

    override val summary = "Noise control and settings, not yet tested"
    override val busy = "The headset did not open its control channel. Check that it is connected. If the soundcore app is running, force-stop it, then tap Connect."
    override val notice = "Aerobuds has not been tested with soundcore headsets yet. After every change it shows what the headset reports back."

    override fun channel(name: String, uuids: Set<String>): Channel? {
        val own = uuids.firstOrNull { it.startsWith(SERVICE) }
        return (own ?: Channel.SPP.takeIf { it in uuids && NAME.containsMatchIn(name.trim()) })?.let { Channel.Rfcomm(it) }
    }

    override fun open(wire: Wire, name: String) = SoundcoreHeadset(wire, name)
}

/** What is said in one packet. A reply carries the command it answers. */
internal class Message(val command: Int, val body: ByteArray)

/**
 * `start (5 bytes), command (2 bytes), length of everything (2 bytes, low byte first), body, checksum`.
 * The start is different in each direction.
 */
internal object Sc {
    const val STATE = 0x0101
    const val SERIAL = 0x0105
    const val HOSTS = 0x0B01

    /** What the headset sends on its own when something changed. */
    val NEWS = setOf(0x0102, 0x0103, 0x0104, 0x0110, 0x0111, 0x017F, 0x0601)

    private val OUT = bytes(0x08, 0xEE, 0, 0, 0)
    private val IN = bytes(0x09, 0xFF, 0, 0, 1)
    private const val EXTRA = 10

    /** The longest report known is under 200 bytes. */
    private const val MAX_LENGTH = 2048

    fun frame(m: Message, start: ByteArray = OUT): ByteArray {
        val length = m.body.size + EXTRA
        val packet = start + bytes(m.command shr 8, m.command, length, length shr 8) + m.body
        return packet + packet.sum().toByte()
    }

    /** What a headset would send. */
    fun reply(command: Int, body: ByteArray) = frame(Message(command, body), IN)

    /** Turns an arbitrarily split byte stream into messages. */
    class Reader(private val start: ByteArray = IN) {
        private var rest = ByteArray(0)

        fun feed(chunk: ByteArray): List<Message> {
            rest += chunk
            val out = mutableListOf<Message>()
            var at = 0
            while (at + EXTRA <= rest.size) {
                val length = rest.u(at + 7) or (rest.u(at + 8) shl 8)
                if (start.indices.any { rest[at + it] != start[it] } || length !in EXTRA..MAX_LENGTH) { at++; continue }
                val end = at + length
                if (end > rest.size) break
                if (rest.copyOfRange(at, end - 1).sum().toByte() != rest[end - 1]) { at++; continue }
                out += Message((rest.u(at + 5) shl 8) or rest.u(at + 6), rest.copyOfRange(at + 9, end - 1))
                at = end
            }
            rest = rest.copyOfRange(at, rest.size)
            return out
        }

        companion object {
            /** Reads what this app sends. */
            fun ofApp() = Reader(OUT)
        }
    }
}
