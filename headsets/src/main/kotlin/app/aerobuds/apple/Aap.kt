package app.aerobuds.apple

import app.aerobuds.headset.Cell
import app.aerobuds.headset.Part
import app.aerobuds.headset.bytes
import app.aerobuds.headset.u

/**
 * The messages AirPods and newer Beats exchange with a phone over Bluetooth L2CAP.
 * Apple does not document them. The format was learned from the notes of the LibrePods and CAPod projects;
 * none of their code is used here.
 *
 * After the greeting every message is `04 00 04 00, operation (2 bytes, little endian), data`.
 */
object Aap {
    const val CHANNEL = 0x1001
    const val SERVICE = "74ec2172-0bad-4d01-8f77-997b2be0722a"

    // Operations. Never send 1 after the greeting: the AirPods then drop the link.
    const val BATTERY = 0x04
    const val WORN = 0x06
    const val SETTING = 0x09
    const val INFO = 0x1D
    const val EQUALIZER = 0x63

    // Settings. The AirPods list the ones they have after connecting; nothing can ask for one later.
    const val MODE = 0x0D
    const val MICROPHONE = 0x01
    const val HOLD_ACTION = 0x16
    const val PRESS_SPEED = 0x17
    const val HOLD_DURATION = 0x18
    const val MODE_CYCLE = 0x1A
    const val CROWN = 0x1C
    const val CHIME_VOLUME = 0x1F
    const val SWIPE_LENGTH = 0x23
    const val CALLS = 0x24
    const val ADAPTIVE_LEVEL = 0x2E
    const val ALLOW_OFF = 0x34

    private val HEADER = bytes(4, 0, 4, 0)
    val GREETING = bytes(0, 0, 4, 0, 1, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0)
    /** Says what this phone understands (adaptive mode among others), then asks for reports. */
    val START = listOf(
        HEADER + bytes(0x4D, 0, 0xD7, 0, 0, 0, 0, 0, 0, 0),
        HEADER + bytes(0x0F, 0, 0xFF, 0xFF, 0xEF, 0xFF),
        HEADER + bytes(0x0F, 0, 0xFF, 0xFF, 0xFF, 0xFF),
    )


    enum class Mode(val wire: Int, val label: String, val bit: Int) {
        OFF(1, "Off", 1),
        TRANSPARENCY(3, "Transparency", 4),
        ADAPTIVE(4, "Adaptive", 8),
        CANCELLING(2, "Noise cancelling", 2),
    }

    /** Settings that are simply on or off. */
    enum class Switch(val id: Int, val label: String) {
        CONVERSATION(0x28, "Conversation awareness"),
        PERSONAL_VOLUME(0x26, "Personalized volume"),
        ONE_BUD(0x1B, "Noise control with one AirPod"),
        VOLUME_SWIPE(0x25, "Swipe for volume"),
        EAR_DETECTION(0x0A, "Ear detection"),
        CHARGE_LIMIT(0x3B, "Optimized charge limit"),
    }

    private val PARTS = mapOf(1 to Part.SINGLE, 4 to Part.LEFT, 2 to Part.RIGHT, 8 to Part.CASE)
    enum class Place { EAR, OUT, CASE }
    /** Each band runs from 0 to 100; 50 leaves the sound as it is. */
    data class Equalizer(val on: Boolean, val low: Int, val mid: Int, val high: Int)
    data class Info(val model: String?, val firmware: String?)

    class Message(val op: Int, val data: ByteArray)

    /** The AirPods' answer to [GREETING]; null for any other message. */
    fun greeted(packet: ByteArray): Boolean? =
        if (packet.size >= 6 && packet.u(0) == 1 && packet.u(1) == 0 && packet.u(2) == 4 && packet.u(3) == 0) packet.u(4) == 0 && packet.u(5) == 0 else null

    private fun headerAt(p: ByteArray, at: Int) = at + 6 <= p.size && HEADER.indices.all { p[at + it] == HEADER[it] }

    /** Normally a packet is one message. Two are separated only where the first one's length is certain. */
    fun messages(packet: ByteArray): List<Message> {
        val out = mutableListOf<Message>()
        var at = 0
        while (headerAt(packet, at)) {
            val op = packet.u(at + 4) or (packet.u(at + 5) shl 8)
            val start = at + 6
            val length = when (op) {
                SETTING -> 5
                WORN -> 2
                BATTERY -> if (start < packet.size) 1 + 5 * packet.u(start) else 0
                else -> -1
            }
            val end = if (length >= 0 && headerAt(packet, start + length)) start + length else packet.size
            out += Message(op, packet.copyOfRange(start, end))
            at = end
        }
        return out
    }

    /** `count, then (part, 1, percent, status, 1) for each`. Parts that are out of reach are left out. */
    fun battery(d: ByteArray): List<Cell>? {
        if (d.isEmpty() || d.u(0) == 0 || d.size < 1 + 5 * d.u(0)) return null
        val cells = mutableListOf<Cell>()
        for (i in 0 until d.u(0)) {
            val at = 1 + 5 * i
            val part = PARTS[d.u(at)] ?: continue
            val percent = d.u(at + 2)
            val status = d.u(at + 3)
            // 4: disconnected. A level above 100 is a placeholder.
            if (status != 4 && percent <= 100) cells += Cell(part, percent, status == 1 || status == 5)
        }
        return cells.sortedBy { it.part }
    }

    /** The bud that leads, then the other one. Null when either is unknown. */
    fun worn(d: ByteArray): Pair<Place, Place>? {
        if (d.size < 2) return null
        return Pair(Place.entries.getOrNull(d.u(0)) ?: return null, Place.entries.getOrNull(d.u(1)) ?: return null)
    }

    /** `2, state, low, mid, high` with state 1 for off and 2 for on. */
    fun equalizer(d: ByteArray): Equalizer? {
        if (d.size < 7 || d.u(3) !in 1..2) return null
        return Equalizer(d.u(3) == 2, d.u(4).coerceAtMost(100), d.u(5).coerceAtMost(100), d.u(6).coerceAtMost(100))
    }

    /** Text fields after five bytes: name, model, maker, serial number, firmware. Only model and firmware are read. */
    fun info(d: ByteArray): Info? {
        if (d.size < 6) return null
        val fields = String(d, 5, d.size - 5, Charsets.UTF_8).split('\u0000')
        // Checked, so that a shifted field can never show a name or a serial number.
        val model = fields.getOrNull(1)?.takeIf { Regex("A\\d{4}").matches(it) }
        val firmware = fields.getOrNull(4)?.takeIf { model != null && Regex("\\d+(\\.\\d+)+").matches(it) }
        return if (model == null) null else Info(model, firmware)
    }

    fun setting(id: Int, first: Int, second: Int = 0) = HEADER + bytes(SETTING, 0, id, first, second, 0, 0)

    fun equalizer(e: Equalizer) = HEADER + bytes(EQUALIZER, 0, 5, 0, 1, if (e.on) 2 else 1, e.low, e.mid, e.high)

    /** Apple's model numbers, as printed on the AirPods. */
    fun modelName(number: String): String? = when (number) {
        "A1523", "A1722" -> "AirPods (1st generation)"
        "A2031", "A2032" -> "AirPods (2nd generation)"
        "A2564", "A2565" -> "AirPods (3rd generation)"
        "A3050", "A3053", "A3054" -> "AirPods 4"
        "A3055", "A3056", "A3057" -> "AirPods 4 with noise cancelling"
        "A2083", "A2084" -> "AirPods Pro"
        "A2698", "A2699", "A2931" -> "AirPods Pro 2"
        "A3047", "A3048", "A3049" -> "AirPods Pro 2 (USB-C)"
        "A3063", "A3064", "A3065" -> "AirPods Pro 3"
        "A2096" -> "AirPods Max"
        "A3184" -> "AirPods Max (USB-C)"
        "A3454" -> "AirPods Max 2"
        else -> null
    }
}
