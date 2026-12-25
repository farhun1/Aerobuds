package app.aerobuds.honor

import app.aerobuds.headset.*
import java.io.IOException

/** What cannot be asked, so it is known only for some models. */
enum class HonorModel(internal val levels: List<Option>, internal val rings: Boolean) {
    X10_PRO(options(1 to "Comfort", 0 to "Normal", 2 to "Ultra", 3 to "Dynamic"), true),
    S2(options(1 to "Comfort", 0 to "Normal", 2 to "Ultra"), false),
    OTHER(emptyList(), false);

    companion object {
        fun of(name: String) = when {
            name.contains("X10 Pro", true) -> X10_PRO
            name.contains("Earbuds S2", true) -> S2
            else -> OTHER
        }
    }
}

class HonorHeadset(wire: Wire, name: String, private val replyMs: Long = 1500) : StreamHeadset(wire) {
    private val model = HonorModel.of(name)
    private val neckband = Shape.of(name) == Shape.NECKBAND
    private val reader = Hw.Reader()

    /** The last strength of noise cancelling, which the X10 Pro wants to hear again when it is switched on. */
    @Volatile private var lastLevel: Int? = null
    @Volatile private var ringing = emptySet<Int>()

    @Volatile var state = HonorState()
        private set

    override val snapshot get() = honorSnapshot(state, model)

    override fun start() {
        listen()
        val question = intArrayOf(7, 15)
        val info = question(Hw.INFO, *question) ?: question(Hw.INFO, *question) ?: throw IOException("The earbuds did not answer")
        // Field 9 is the serial number, which is neither asked for nor shown.
        fun text(number: Int, form: Regex) = info.field(number)?.toString(Charsets.UTF_8)?.trim()?.takeIf(form::matches)
        modify { it.copy(model = text(15, Regex("[A-Z0-9]{2,5}-[A-Z0-9]{1,8}")), firmware = text(7, Regex("[0-9A-Za-z._]{1,30}"))) }
        refresh()?.let { throw IOException(it) }
    }

    override fun refresh(): String? {
        val battery = question(Hw.BATTERY, 1, 2, 3)
        val noise = question(Hw.NOISE, 1, 2)
        if (battery == null && noise == null) return "The earbuds did not answer"
        question(Hw.WORN, 1, 2)
        var silent = true
        for ((i, p) in PROPERTIES.withIndex()) {
            // One silent property says nothing about the others, but a silent start means that there are none.
            if (i == 3 && silent) break
            if (readProperty(p)) silent = false
        }
        readCycle()
        if (model != HonorModel.X10_PRO) return null
        readTwoDevices()
        readHosts()
        return null
    }

    private fun modify(change: (HonorState) -> HonorState) {
        val old = state
        update { state = change(state) }
        if (state != old) changed()
    }

    override fun receive(bytes: ByteArray) {
        for (p in reader.feed(bytes)) {
            // The payload can hold a name or a serial number.
            log("honor in %04X, %d bytes".format(p.command, p.body.size))
            accept(p)
            answered(p.command, p.body)
        }
    }

    /** Takes over what a message says, whether it was asked for or not. */
    private fun accept(p: Hw.Packet) {
        when (p.command) {
            Hw.BATTERY, Hw.BATTERY_CHANGED -> battery(p).takeIf { it.isNotEmpty() }?.let { b -> modify { it.copy(battery = b) } }
            Hw.NOISE -> p.field(1)?.takeIf { it.size == 2 }?.let { d ->
                val (level, mode) = d.u(0) to d.u(1)
                val real = model.levels.any { it.value == level }
                if (real && (mode == CANCELLING || (mode == OFF && lastLevel == null))) lastLevel = level
                modify { it.copy(mode = mode, level = level) }
            }
            // Changed on the earbuds. This says only the mode, so the rest is asked for.
            Hw.NOISE_CHANGED -> runCatching { say(Hw.question(Hw.NOISE, 1, 2)) }
            Hw.WORN -> {
                val (left, right) = p.byte(1) to p.byte(2)
                if (left in 0..1 && right in 0..1) modify { it.copy(worn = (left == 1) to (right == 1)) }
            }
            // Without the value at the end if the earbuds lack this property.
            Hw.PROPERTY -> p.field(0x81)?.takeIf { (it.size == 20 || it.size == 14) && it.copyOf(4).contentEquals(bytes(0x82, it.size - 2, 3, 4)) }?.let { d ->
                val key = number(d, 4) to number(d, 10)
                if (d.size == 20) modify { it.copy(properties = it.properties + (key to number(d, 16))) }
                answered(key, d)
            }
            Hw.PROPERTY_CHANGED -> {
                val (group, index, value) = (1..3).map { n -> (p.field(n) ?: p.field(n or 0x80))?.takeIf { it.size == 4 }?.let { number(it, 0) } }
                val key = PROPERTIES.firstOrNull { it.group == group && it.index == index }?.key
                if (key != null && value != null) modify { it.copy(properties = it.properties + (key to value)) }
            }
            Hw.RINGING, Hw.RINGING_CHANGED -> {
                val before = ringing
                update { for (side in 1..2) when (p.byte(side)) { 1 -> ringing += side; 0 -> ringing -= side } }
                if (before.isNotEmpty() && ringing.isEmpty()) silent()
            }
        }
    }

    private fun number(d: ByteArray, at: Int) = (0 until 4).fold(0) { n, i -> (n shl 8) or d.u(at + i) }
    private fun number(v: Int) = bytes(v shr 24, v shr 16, v shr 8, v)

    private fun battery(p: Hw.Packet): List<Cell> {
        val each = p.field(2)?.takeIf { it.size == 3 }
        val charging = p.field(3)
        // A part that is out of reach counts as 0.
        val cells = each?.let { listOf(Part.LEFT, Part.RIGHT, Part.CASE).mapIndexed { i, part -> Cell(part, it.u(i), charging?.getOrNull(i) == 1.toByte()) } }
            ?.filter { it.percent in 1..100 }.orEmpty()
        val whole = p.byte(1)?.takeIf { it in 0..100 }
        // A neckband has one battery, but reports it as the left earbud's.
        if (neckband && cells.size == 1) return listOf(cells[0].copy(part = Part.SINGLE))
        return cells.ifEmpty { listOfNotNull(whole?.let { Cell(Part.SINGLE, it, charging?.contains(1) == true) }) }
    }

    private fun say(packet: ByteArray) {
        log("honor out %02X%02X, %d bytes".format(packet[4], packet[5], packet.size))
        send(packet)
    }

    private fun question(command: Int, vararg wanted: Int, ms: Long = replyMs): Hw.Packet? = tell(Hw.question(command, *wanted), command, ms)

    private fun tell(packet: ByteArray, command: Int, ms: Long = replyMs): Hw.Packet? {
        log("honor out %04X".format(command))
        return ask(command, packet, ms)?.let { Hw.Packet(command, it) }
    }

    override fun set(id: String, values: List<Int>): String? = when (id) {
        "mode" -> setNoise(values[0], when (values[0]) { OFF -> 0; TRANSPARENCY -> 0xFF; else -> if (model == HonorModel.X10_PRO) lastLevel ?: DYNAMIC else 0xFF })
        "level" -> if (state.mode == CANCELLING) setNoise(CANCELLING, values[0]) else "Switch noise cancelling on first"
        "cycle" -> {
            tell(Hw.frame(Hw.SET_CYCLE, 1 to bytes(values[0]), 2 to bytes(values[0])), Hw.SET_CYCLE)
            readCycle()
            kept(state.cycle == values[0])
        }
        "two" -> {
            tell(Hw.frame(Hw.SET_TWO_DEVICES, 1 to bytes(values[0])), Hw.SET_TWO_DEVICES)
            readTwoDevices()
            readHosts()
            kept(state.twoDevices == (values[0] == 1))
        }
        "hosts" -> changeHost(values[0], values[1])
        else -> {
            val property = PROPERTIES.firstOrNull { it.id == id }
            if (property != null) setProperty(property, values[0]) else "The earbuds do not have this setting"
        }
    }

    private fun kept(yes: Boolean) = if (yes) null else "The earbuds did not keep the change"

    private fun setNoise(mode: Int, level: Int): String? {
        val reply = tell(Hw.frame(Hw.SET_NOISE, 1 to bytes(mode, level)), Hw.SET_NOISE)
        // They can also refuse without saying so, so what counts is what they report now.
        if (question(Hw.NOISE, 1, 2) == null) return "The earbuds did not answer"
        val done = state.mode == mode && (mode != CANCELLING || level == 0xFF || state.level == level)
        return when {
            done -> null
            reply?.byte(2).let { it != null && it != 0 } || state.worn == (false to false) -> "The earbuds refused. Wear them and try again."
            else -> "The earbuds did not keep the change"
        }
    }

    /** False if the earbuds did not say what [p] is. */
    private fun readProperty(p: Property): Boolean {
        val record = bytes(2, 0x0E, 3, 4) + number(p.group) + bytes(4, 4) + number(p.index) + bytes(5, 0)
        log("honor out %04X".format(Hw.PROPERTY))
        // There are many of these, so waiting long for missing ones would add up.
        return ask(p.key, Hw.frame(Hw.PROPERTY, 1 to record), replyMs / 2) != null
    }

    private fun setProperty(p: Property, value: Int): String? {
        if (p.options != null && p.options.none { it.value == value }) return "The earbuds do not have this setting"
        tell(Hw.frame(Hw.SET_PROPERTY, 1 to number(p.group), 2 to number(p.index), 3 to number(value)), Hw.SET_PROPERTY)
        if (!readProperty(p)) return "The earbuds did not answer"
        return kept(state.properties[p.key] == value)
    }

    /** Both sides hold the same steps, unless another app changed one of them. */
    private fun readCycle() {
        val p = question(Hw.CYCLE, 1, 2) ?: return
        val steps = p.byte(1)?.takeIf { it == p.byte(2) }
        modify { it.copy(cycle = steps) }
    }

    private fun readTwoDevices() {
        val on = question(Hw.TWO_DEVICES, 1)?.byte(1) ?: return
        modify { it.copy(twoDevices = on == 1) }
    }

    private fun readHosts() {
        val list = question(Hw.HOSTS, 1)?.let { hosts(it.body) } ?: return
        val own = if (list.isEmpty()) null else question(Hw.OWN_HOST, 1)?.field(1)?.let(::hex)
        modify { it.copy(hosts = list, ownHost = own) }
    }

    private fun changeHost(key: Int, action: Int): String? {
        // Asked again, because the list may have changed since it was shown.
        readHosts()
        val host = state.hosts?.firstOrNull { it.id.hashCode() == key }
        if (host == null || actions(state, host).none { it.wire == action }) return "This device can no longer be changed"
        val forget = action == HostAction.FORGET.wire
        val id = ByteArray(host.id.length / 2) { host.id.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
        try {
            // They do not confirm this one, so the list is read until it shows the change.
            say(Hw.frame(Hw.HOST_ACTION, 1 to id, 2 to bytes(if (forget) 2 else 0)))
            repeat(5) {
                Thread.sleep(400)
                readHosts()
                val now = state.hosts?.firstOrNull { it.id == host.id }
                if (now == null || (!forget && !now.connected)) return null
            }
        } catch (e: IOException) {
            return "The change could not be sent"
        }
        return "The earbuds did not keep the change"
    }

    override fun ring(left: Boolean, right: Boolean): String? {
        if (!model.rings) return "These earbuds cannot play a sound"
        val wanted = listOfNotNull(1.takeIf { left }, 2.takeIf { right })
        if (wanted.isNotEmpty()) {
            val near = question(Hw.REACHABLE, 1)
            val worn = question(Hw.WORN, 1, 2)
            // Never into an ear: without a clear answer it stays silent.
            if (near == null || worn == null || wanted.any { worn.byte(it) == null }) return "No reply from the earbuds"
            if (wanted.any { near.byte(it) != 1 }) return "The earbud is out of reach. Take it out of the case and try again."
            if (wanted.any { worn.byte(it) != 0 }) return "Take the earbuds out of your ears first"
        }
        for (side in listOf(1, 2)) if (side in wanted || side in ringing || wanted.isEmpty()) setRing(side, side in wanted)
        question(Hw.RINGING, 1)
        if (ringing == wanted.toSet()) return null
        if (wanted.isNotEmpty()) listOf(1, 2).forEach { setRing(it, false) }
        return "The earbuds did not confirm the sound"
    }

    private fun setRing(side: Int, on: Boolean) = tell(Hw.frame(Hw.SET_RING, 1 to bytes(side), 2 to bytes(if (on) 1 else 0)), Hw.SET_RING, 1000)

    companion object {
        private const val DYNAMIC = 3

        private fun hex(d: ByteArray) = d.joinToString("") { "%02x".format(it) }

        /** The list inside field 1. Null if it is not what is expected. */
        internal fun hosts(body: ByteArray): List<HonorHost>? {
            val list = Hw.fields(body, long = true).firstOrNull { it.first == 1 }?.second ?: return null
            return Hw.fields(list, long = true).filter { it.first == 2 }.map { (_, record) ->
                val f = Hw.fields(record, long = true).toMap()
                val connected = f[6]?.takeIf { it.size == 1 }?.u(0)
                if (f[5].let { it == null || it.isEmpty() } || f[3] == null || connected !in 0..1) return null
                HonorHost(hex(f[5]!!), f[3]!!.toString(Charsets.UTF_8), connected == 1)
            }
        }
    }
}
