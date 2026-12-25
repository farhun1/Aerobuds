package app.aerobuds.nothing

import app.aerobuds.headset.*

/**
 * Nothing and CMF. How this package is laid out:
 * - `Nothing.kt`: how to recognise the headsets, and how messages are packed
 * - `Models.kt`: one entry per model, with what it can do
 * - `Settings.kt`: every setting: what it is called, how it is read and how it is changed
 * - `NothingHeadset.kt`: the conversation with the headset
 *
 * The messages are open: no key and no sign-in. They were learned from the notes of ear-web, ear-desktop, EarA, BudsLink
 * and Gadgetbridge; none of their code is used here. The object is not called `Nothing` because Kotlin has a type of that name.
 */
object NothingTech : Brand {
    const val SERVICE = "aeac4a03-dff5-498f-843a-34487cf133eb"

    override val summary = "Noise control and settings, not yet tested"
    override val busy = "The headset did not open its control channel. Check that it is connected. If the Nothing X app is running, force-stop it, then tap Connect."
    override val notice = "Aerobuds has not been tested with Nothing and CMF headsets yet. After every change it shows what the headset reports back."

    override fun channel(name: String, uuids: Set<String>) = Channel.Rfcomm(SERVICE).takeIf { SERVICE in uuids }
    override fun open(wire: Wire, name: String) = NothingHeadset(wire, name)
}

/**
 * `55 60 01, command (2 bytes), length of the data (2 bytes), counter, data, checksum (2 bytes)`, low bytes first.
 * Commands that read start with C0 and are answered with 40; those that change something start with F0 and are answered
 * with 70. What the headset says on its own starts with E0.
 */
internal object Nt {
    const val BATTERY = 0xC007
    const val WEAR = 0xC00E
    const val BUTTONS = 0xC018
    const val MODEL = 0xC01C
    const val NOISE = 0xC01E
    const val PRESET = 0xC01F
    const val PERSONAL_NOISE = 0xC020
    const val HEARING = 0xC022
    const val TWO_DEVICES = 0xC027
    const val HOSTS = 0xC028
    const val CODEC = 0xC029
    const val LOW_LAG = 0xC041
    const val FIRMWARE = 0xC042
    const val GAINS = 0xC044
    const val ADVANCED = 0xC04C
    const val ADVANCED_GAINS = 0xC04D
    const val BASS = 0xC04E
    const val SPATIAL = 0xC04F
    const val LISTENING = 0xC050
    const val PERSONAL_SOUND = 0xC05A
    const val SUPER_MIC = 0xC05E
    const val CALL_TRANSPARENCY = 0xC05F
    const val WALKIE_TALKIE = 0xC060
    const val MIC_MODE = 0xC064
    const val LONG_BATTERY = 0xC067
    const val LEAKAGE = 0xC071

    const val RING = 0xF002
    const val SET_BUTTON = 0xF003
    const val SET_WEAR = 0xF004
    const val SET_NOISE = 0xF00F
    const val SET_PRESET = 0xF010
    const val SET_PERSONAL_NOISE = 0xF011
    const val FIT_TEST = 0xF014
    const val SET_HEARING = 0xF015
    const val SET_TWO_DEVICES = 0xF01A
    const val SET_HOST = 0xF01B
    const val SET_CODEC = 0xF01C
    const val SET_LISTENING = 0xF01D
    const val SET_LOW_LAG = 0xF040
    const val SET_GAINS = 0xF041
    const val SET_ADVANCED = 0xF04F
    const val SET_ADVANCED_GAINS = 0xF050
    const val SET_BASS = 0xF051
    const val SET_SPATIAL = 0xF052
    const val SET_PERSONAL_SOUND = 0xF05C
    const val SET_SUPER_MIC = 0xF05F
    const val SET_CALL_TRANSPARENCY = 0xF060
    const val SET_WALKIE_TALKIE = 0xF061
    const val SET_MIC_MODE = 0xF065
    const val SET_LONG_BATTERY = 0xF068
    const val SET_LEAKAGE = 0xF075

    const val FIT_RESULT = 0xE00D

    /** News that looks like the answer to a question. */
    val NEWS = mapOf(0xE001 to BATTERY, 0xE003 to NOISE, 0xE006 to TWO_DEVICES)

    /** Which sides are ringing. */
    const val RINGING = 0x4002

    /** The number an answer to [command] has. */
    fun answer(command: Int) = command and 0x7FFF

    class Message(val command: Int, val data: ByteArray)

    private const val START = 0x55
    private const val HEAD = 8
    private const val MAX_DATA = 4096

    fun frame(command: Int, counter: Int, data: ByteArray = ByteArray(0)): ByteArray {
        val packet = bytes(START, 0x60, 0x01, command, command shr 8, data.size, data.size shr 8, counter) + data
        return packet + crc(packet).let { bytes(it, it shr 8) }
    }

    /** CRC-16 as Modbus uses it. */
    private fun crc(d: ByteArray): Int = d.indices.fold(0xFFFF) { crc, i ->
        (0 until 8).fold(crc xor d.u(i)) { c, _ -> if (c and 1 != 0) (c shr 1) xor 0xA001 else c shr 1 }
    }

    /** Turns an arbitrarily split byte stream into messages. */
    class Reader {
        private var rest = ByteArray(0)

        fun feed(chunk: ByteArray): List<Message> {
            rest += chunk
            val out = mutableListOf<Message>()
            var at = 0
            while (at + HEAD <= rest.size) {
                val length = rest.u(at + 5) or (rest.u(at + 6) shl 8)
                if (rest.u(at) != START || length > MAX_DATA) { at++; continue }
                // A headset can leave out the checksum, and says so here.
                val checked = rest.u(at + 1) and 0x20 != 0
                val dataEnd = at + HEAD + length
                val end = dataEnd + if (checked) 2 else 0
                if (end > rest.size) break
                val data = rest.copyOfRange(at + HEAD, dataEnd)
                if (checked) {
                    val sum = rest.u(dataEnd) or (rest.u(dataEnd + 1) shl 8)
                    // The CMF Buds Pro 2 can count only the data.
                    if (sum != crc(rest.copyOfRange(at, dataEnd)) && sum != crc(data)) { at++; continue }
                }
                out += Message(rest.u(at + 3) or (rest.u(at + 4) shl 8), data)
                at = end
            }
            rest = rest.copyOfRange(at, rest.size)
            return out
        }
    }
}
