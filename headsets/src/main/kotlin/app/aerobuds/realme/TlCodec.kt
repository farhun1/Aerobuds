package app.aerobuds.realme

import app.aerobuds.headset.HostAction

/** Wire format of the realme "TL" protocol. No Android types, so it is unit testable. */
object Tl {
    const val RESPONSE = 0x8000

    const val VERSIONS = 261
    const val BATTERY = 262
    const val KEYS = 264
    const val ANC = 268
    const val SWITCHES = 269
    const val EQ = 271
    const val VOLUME_BOOST = 272
    const val HOSTS = 274
    const val CUSTOM_EQS = 290
    const val BASS = 292
    const val CAPABILITIES = 256
    const val PACKET_SIZE = 257
    const val COLOR = 267
    const val NOTIFY = 516
    /** Lists the events the headset can report. */
    const val EVENTS = 512
    const val REGISTER_MANY = 517
    const val BATTERY_EVENT: Byte = 1
    const val FIND_BUDS = 1024
    const val SET_KEYS = 1025
    /** The headset asks for the maker's "free music"; it only wants an acknowledgement. */
    const val FREE_MUSIC = 1026
    const val SET_SWITCH = 1027
    const val SET_ANC = 1028
    const val FIT_TEST = 1029
    const val SET_EQ = 1030
    const val SET_VOLUME_BOOST = 1031
    const val HOST_ACTION = 1035
    const val SET_CUSTOM_EQ = 1048
    const val SET_BASS = 1051
    /** The headset asks the phone to do something: 5 starts ringing, 6 stops it. */
    const val PHONE_REQUEST = 1282
    const val EQ_CHANGED = 1284
    const val CUSTOM_EQS_CHANGED = 1286

    /** Id of the "find my phone" switch. */
    const val FIND_PHONE_SWITCH = 38

    /** What [PHONE_REQUEST] asks: ring, or stop. Null for its other requests. */
    fun ringRequest(data: ByteArray): Boolean? = when (data.firstOrNull()?.toInt()) {
        5 -> true
        6 -> false
        else -> null
    }

    private const val MAX_FRAME = 2000
    private const val MAX_PACKET = 5 + 0xFFFF

    data class Packet(val cmd: Int, val seq: Int, val data: ByteArray)
    data class Battery(val slot: Int, val percent: Int, val charging: Boolean)
    data class Anc(val action: Int, val value: Int)
    data class Bass(val min: Int, val max: Int, val current: Int, val type: Int?)
    data class Key(val device: Int, val button: Int, val action: Int, val function: Int)

    fun frame(cmd: Int, seq: Int, data: ByteArray = ByteArray(0)): ByteArray {
        val body = byteArrayOf(0, 0, cmd.toByte(), (cmd shr 8).toByte(), seq.toByte(),
            data.size.toByte(), (data.size shr 8).toByte()) + data
        val len = if (body.size < 0x80) byteArrayOf(body.size.toByte())
        else byteArrayOf((body.size and 0x7F or 0x80).toByte(), (body.size shr 7).toByte())
        return byteArrayOf(0xAA.toByte()) + len + body
    }

    /** Turns an arbitrarily split byte stream into packets, joining multi-part frames. */
    class Reader {
        private var buf = ByteArray(0)
        private var parts: ByteArray? = null

        fun feed(chunk: ByteArray, size: Int = chunk.size): List<Packet> {
            buf += chunk.copyOf(size)
            val out = ArrayList<Packet>()
            var pos = 0
            while (pos < buf.size) {
                if (buf[pos] != 0xAA.toByte()) { pos++; continue }
                if (pos + 2 > buf.size) break
                var len = buf[pos + 1].toInt() and 0x7F
                var head = 2
                if (buf[pos + 1].toInt() and 0x80 != 0) {
                    if (pos + 3 > buf.size) break
                    len = len or ((buf[pos + 2].toInt() and 0xFF) shl 7)
                    head = 3
                }
                if (len < 2 || len > MAX_FRAME) { pos++; continue }
                if (pos + head + len > buf.size) break
                val body = buf.copyOfRange(pos + head, pos + head + len)
                val flags = body[0].toInt() and 0x03
                val start = if (flags == 0) 2 else 3
                if (body[1] != 0.toByte() || body.size < start) { pos++; continue }
                pos += head + len
                val payload = body.copyOfRange(start, body.size)
                if (flags == 0) {
                    packet(payload)?.let(out::add)
                } else {
                    // A continuation without a first part, or an oversized packet, is dropped.
                    val joined = (if (flags == 1) payload else parts?.plus(payload))?.takeIf { it.size <= MAX_PACKET }
                    if (flags == 3) joined?.let(::packet)?.let(out::add)
                    parts = joined.takeIf { flags != 3 }
                }
            }
            buf = buf.copyOfRange(pos, buf.size)
            return out
        }

        private fun packet(p: ByteArray): Packet? {
            if (p.size < 5) return null
            val len = p.u(3) or (p.u(4) shl 8)
            if (p.size < 5 + len) return null
            return Packet(p.u(0) or (p.u(1) shl 8), p.u(2), p.copyOfRange(5, 5 + len))
        }
    }

    private fun ByteArray.u(i: Int) = this[i].toInt() and 0xFF

    /** Response data starts with a status byte; 0 is success. */
    private fun ByteArray.ok() = isNotEmpty() && this[0] == 0.toByte()

    private val CAPABILITY_BITS = mapOf(
        0 to listOf(261), 1 to listOf(262), 2 to listOf(263), 3 to listOf(264, 1025), 4 to listOf(265),
        5 to listOf(1024), 6 to listOf(1026), 7 to listOf(269, 1027), 8 to listOf(268, 1028),
        9 to listOf(1029), 10 to listOf(1030, 271), 11 to listOf(272, 1031), 13 to listOf(1032),
        14 to listOf(1033), 15 to listOf(1034, 273), 19 to listOf(1038, 1037, 277, 278),
        22 to listOf(517), 23 to listOf(3840), 25 to listOf(280, 1041), 26 to listOf(282, 1042),
        29 to listOf(274, 1035), 30 to listOf(286, 287, 1045), 32 to listOf(288), 34 to listOf(290, 1048),
        38 to listOf(292, 1051), 43 to listOf(1054), 46 to listOf(296, 1294), 54 to listOf(300),
        58 to listOf(305, 1064), 60 to listOf(1068),
    )

    fun capabilities(d: ByteArray): Set<Int>? {
        if (!d.ok() || d.size < 2) return null
        return CAPABILITY_BITS.filterKeys { bit ->
            val i = 1 + bit / 8
            i < d.size && (d.u(i) shr (bit % 8)) and 1 == 1
        }.values.flatten().toSet()
    }

    /** `count, (slot, value)...` starting at [from]; shared by responses and notifications. */
    fun batteryList(d: ByteArray, from: Int): List<Battery>? {
        if (d.size <= from) return null
        val n = d.u(from)
        if (n == 0 || d.size < from + 1 + n * 2) return null
        return List(n) {
            val o = from + 1 + it * 2
            Battery(d.u(o), d.u(o + 1) and 0x7F, d.u(o + 1) and 0x80 != 0)
        }
    }

    fun battery(d: ByteArray) = if (d.ok()) batteryList(d, 1) else null

    fun anc(d: ByteArray) = if (d.ok() && d.size >= 4) Anc(d.u(1), noiseNumber(d, 3)) else null

    /** One byte, or two with the lowest first. */
    fun noiseNumber(d: ByteArray, at: Int) = d.u(at) or (if (d.size > at + 1) d.u(at + 1) shl 8 else 0)

    /** `status, count, event...` */
    fun events(d: ByteArray): List<Byte>? {
        if (!d.ok() || d.size < 2) return null
        val count = d.u(1)
        return if (d.size >= 2 + count) d.slice(2 until 2 + count) else null
    }

    /** Opens the conversation the way realme Link does and returns what the headset supports, or null if it does not answer. */
    fun greet(request: (Int, ByteArray) -> ByteArray?): Set<Int>? {
        val caps = request(CAPABILITIES, ByteArray(0))?.let(::capabilities) ?: return null
        request(PACKET_SIZE, byteArrayOf(0, 2)) // 512 bytes
        request(COLOR, ByteArray(0))
        return caps
    }

    /** Subscribes to everything the headset can report, as realme Link does; to [fallback] if it does not say. */
    fun subscribe(caps: Set<Int>, fallback: List<Byte>, request: (Int, ByteArray) -> ByteArray?) {
        if (REGISTER_MANY !in caps) return
        val events = request(EVENTS, ByteArray(0))?.let(::events)?.takeIf { it.isNotEmpty() } ?: fallback
        if (events.isNotEmpty()) request(REGISTER_MANY, byteArrayOf(events.size.toByte()) + events.toByteArray())
    }

    fun switches(d: ByteArray): Map<Int, Boolean>? {
        if (!d.ok() || d.size < 2) return null
        val n = d.u(1)
        if (d.size < 2 + n * 2) return null
        return (0 until n).associate { d.u(2 + it * 2) to (d.u(3 + it * 2) == 1) }
    }

    fun volumeBoost(d: ByteArray) = if (d.ok() && d.size >= 2) d.u(1) != 0 else null

    fun eq(d: ByteArray) = if (d.ok() && d.size >= 2) d.u(1) else null

    fun bass(d: ByteArray) = if (d.ok() && d.size >= 4)
        Bass(d[1].toInt(), d[2].toInt(), d[3].toInt(), d.getOrNull(4)?.toInt()) else null

    fun bassPayload(b: Bass): ByteArray {
        val base = byteArrayOf(b.min.toByte(), b.max.toByte(), b.current.toByte())
        return if (b.type == null) base else base + b.type.toByte()
    }

    fun keys(d: ByteArray): List<Key>? {
        if (!d.ok() || d.size < 2) return null
        val n = d.u(1)
        if (d.size < 2 + n * 4) return null
        return List(n) { val o = 2 + it * 4; Key(d.u(o), d.u(o + 1), d.u(o + 2), d.u(o + 3)) }
    }

    fun keyPayload(k: Key) =
        byteArrayOf(1, k.device.toByte(), k.button.toByte(), k.action.toByte(), k.function.toByte())

    private class Cursor(private val d: ByteArray, private var pos: Int) {
        fun u8() = d[pos++].toInt() and 0xFF
        fun s8() = d[pos++].toInt()
        fun take(n: Int) = d.copyOfRange(pos, pos + n).also { pos += n }
        fun text(n: Int) = String(take(n), Charsets.UTF_8)
    }

    /** Null instead of a partial result when the data ends early. */
    private fun <T> parse(d: ByteArray, from: Int, block: Cursor.() -> T): T? =
        try { Cursor(d, from).block() } catch (e: IndexOutOfBoundsException) { null }

    fun customEqs(d: ByteArray) = if (d.ok()) customEqList(d, 1) else null

    /** `count, eq...` starting at [from]; shared by responses and the unsolicited packet. */
    fun customEqList(d: ByteArray, from: Int): List<CustomEq>? = parse(d, from) {
        List(u8()) {
            val selected = u8() != 0
            val min = s8()
            val max = s8()
            val id = u8()
            val name = text(u8())
            val bands = List(u8()) { EqBand(u8() or (u8() shl 8), s8()) }
            CustomEq(id, name, selected, min, max, bands)
        }
    }

    /** [action] 1 adds, 2 modifies and selects, 3 deletes. */
    fun customEqPayload(action: Int, eq: CustomEq): ByteArray {
        val name = eq.name.toByteArray(Charsets.UTF_8)
        val head = byteArrayOf(action.toByte(), eq.min.toByte(), eq.max.toByte(), eq.id.toByte(), name.size.toByte())
        val bands = eq.bands.flatMap { listOf(it.frequency.toByte(), (it.frequency shr 8).toByte(), it.db.toByte()) }
        return head + name + eq.bands.size.toByte() + bands.toByteArray()
    }

    /** Notification `event, (side, status) x 2`. Null while there is no verdict for the caller to show. */
    fun fitResult(d: ByteArray): FitTest? {
        if (d.size < 5) return null
        // Status 5 means the app interrupted the test.
        val sides = listOf(1, 3).associate { d.u(it) to d.u(it + 1) }.filter { it.key in 1..2 && it.value != 5 }
        return when {
            4 in sides.values -> FitTest.NotWorn
            sides.values.any { it > 1 } -> FitTest.Failed
            sides.size == 2 -> FitTest.Result(sides[1] == 1, sides[2] == 1)
            else -> null
        }
    }

    fun hosts(d: ByteArray) = if (d.ok()) hostList(d, 1) else null

    /** `count, entry...` starting at [from]; addresses are sent last byte first. */
    fun hostList(d: ByteArray, from: Int): List<Host>? = parse(d, from) {
        val list = List(u8()) {
            val address = take(6).reversed().joinToString(":") { "%02X".format(it) }
            val length = u8()
            val wire = u8()
            u8() // flag
            val nameLength = u8()
            val name = text(nameLength)
            take(maxOf(0, length - nameLength - 3))
            HostState.entries.firstOrNull { it.wire == wire }?.let { Host(address, name, it) }
        }
        list.filterNotNull().takeIf { it.size == list.size }
    }

    /** Null if [address] is not six colon-separated bytes. */
    fun hostPayload(address: String, action: HostAction): ByteArray? {
        if (!Regex("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}").matches(address)) return null
        val bytes = address.split(":").map { it.toInt(16).toByte() }.reversed()
        return byteArrayOf(1) + bytes.toByteArray() + action.wire.toByte()
    }

    /** Firmware string: `status, count, "device,type,version,..."`. */
    fun firmware(d: ByteArray): String? {
        if (!d.ok() || d.size < 3) return null
        return String(d, 2, d.size - 2, Charsets.UTF_8).split(",").chunked(3)
            .filter { it.size == 3 && it[1] == "2" }
            .joinToString(" / ") { it[2] }.ifEmpty { null }
    }
}
