package app.aerobuds.oraimo

import app.aerobuds.headset.*
import java.io.IOException

/**
 * oraimo earphones that speak openly, such as the FreePods 4. Most other oraimo models first want to know that they
 * talk to the maker's own app; those do not answer here and fall back to the standard features.
 */
object Oraimo : Brand {
    override val summary = "Full control on FreePods 4, standard features on others, not yet tested"
    override val busy = "The earphones did not open their control channel. Check that they are connected. If the oraimo sound app is running, force-stop it, then tap Connect."
    override val notice = "Aerobuds has not been tested with oraimo earphones yet. After every change it shows what the earphones report back."

    override fun channel(name: String, uuids: Set<String>): Channel? {
        val oraimo = name.contains("oraimo", true) || name.contains("freepods", true)
        return Channel.Rfcomm(Channel.SPP).takeIf { oraimo && Channel.SPP in uuids }
    }

    override fun open(wire: Wire, name: String) = OraimoHeadset(wire)
}

/**
 * The messages of the FreePods 4: `counter, command, kind, part, length, data`. Learned from the omarchy-oraimo-freepods
 * project (MIT licence).
 */
internal object Ab {
    const val SET_EQUALIZER = 0x20
    const val SET_GAME_MODE = 0x25
    const val READ = 0x27
    const val REPORT = 0x28
    const val SET_NOISE = 0x2C
    // 0x2F makes the earphones forget every phone. It is never sent.

    const val QUESTION = 1
    const val ANSWER = 2
    const val NEWS = 3

    // What READ can ask for and REPORT can bring.
    const val BATTERY = 0x01
    const val FIRMWARE = 0x02
    const val EQUALIZER = 0x04
    const val GAME_MODE = 0x08
    const val NOISE = 0x0C
    const val PACKET_SIZE = 0xFF

    class Packet(val command: Int, val kind: Int, val data: ByteArray)

    /** Everything this app sends fits into one part. */
    fun frame(counter: Int, command: Int, data: ByteArray) = bytes(counter and 0x0F, command, QUESTION, 0, data.size) + data

    /** Turns an arbitrarily split byte stream into messages, joining the ones that come in parts. */
    class Reader {
        private var rest = ByteArray(0)
        private var joined = ByteArray(0)

        fun feed(chunk: ByteArray): List<Packet> {
            rest += chunk
            val out = mutableListOf<Packet>()
            var at = 0
            while (at + 5 <= rest.size) {
                if (rest.u(at) > 15 || rest.u(at + 2) !in QUESTION..NEWS) { at++; continue }
                val end = at + 5 + rest.u(at + 4)
                if (end > rest.size) break
                val part = rest.u(at + 3)
                if (part and 0x0F == 0) joined = ByteArray(0)
                joined += rest.copyOfRange(at + 5, end)
                if (part and 0x0F == part shr 4) out += Packet(rest.u(at + 1), rest.u(at + 2), joined)
                at = end
            }
            rest = rest.copyOfRange(at, rest.size)
            return out
        }
    }

    /** `item, length, value` and so on. Stops where the data ends early. */
    fun items(d: ByteArray): Map<Int, ByteArray> {
        val out = mutableMapOf<Int, ByteArray>()
        var at = 0
        while (at + 2 <= d.size && at + 2 + d.u(at + 1) <= d.size) {
            out[d.u(at)] = d.copyOfRange(at + 2, at + 2 + d.u(at + 1))
            at += 2 + d.u(at + 1)
        }
        return out
    }
}

data class OraimoState(
    val battery: List<Cell> = emptyList(),
    val firmware: String? = null,
    val noise: Int? = null,
    val gameMode: Boolean? = null,
    val preset: Int? = null,
    /** All ten the earphones keep; only the first seven do something. */
    val gains: List<Int> = emptyList(),
)

class OraimoHeadset(wire: Wire, private val replyMs: Long = 1500, private val settleMs: Long = 200) : StreamHeadset(wire) {
    private val reader = Ab.Reader()
    private var counter = 0

    @Volatile var state = OraimoState()
        private set

    override fun start() {
        listen()
        // They miss a question that comes too soon.
        Thread.sleep(settleMs)
        read(Ab.PACKET_SIZE) ?: read(Ab.PACKET_SIZE) ?: throw IOException("The earphones did not answer")
        refresh()?.let { throw IOException(it) }
    }

    override fun refresh(): String? =
        if (read(Ab.BATTERY, Ab.FIRMWARE, Ab.EQUALIZER, Ab.GAME_MODE, Ab.NOISE) == null) "The earphones did not answer" else null

    override fun receive(bytes: ByteArray) {
        for (p in reader.feed(bytes)) {
            // The payload can hold a name.
            log("oraimo in %02X, kind %d, %d bytes".format(p.command, p.kind, p.data.size))
            when {
                p.command == Ab.READ && p.kind == Ab.ANSWER || p.command == Ab.REPORT -> Ab.items(p.data).forEach(::accept)
                // News about one thing can also come as a message of its own.
                p.kind == Ab.NEWS -> accept(p.command, p.data)
            }
            if (p.kind == Ab.ANSWER) answered(p.command, p.data)
        }
    }

    private fun accept(item: Int, d: ByteArray) {
        val old = state
        val new = when (item) {
            Ab.BATTERY -> if (d.size != 3) old else old.copy(battery = listOf(Part.LEFT, Part.RIGHT, Part.CASE).mapIndexed { i, part ->
                Cell(part, d.u(i) and 0x7F, d.u(i) and 0x80 != 0)
            }.filter { it.percent <= 100 })
            Ab.FIRMWARE -> if (d.size != 4) old else old.copy(firmware = "${d.u(2)}.${d.u(1)}.${d.u(0)}")
            Ab.EQUALIZER -> if (d.size != 12 || d.u(0) != BANDS) old else old.copy(preset = d.u(1), gains = d.drop(2).map { it.toInt() })
            Ab.GAME_MODE -> if (d.size != 1) old else old.copy(gameMode = d.u(0) == 1)
            Ab.NOISE -> if (d.size != 1) old else old.copy(noise = d.u(0))
            else -> old
        }
        if (new == old) return
        update { state = new }
        changed()
    }

    private fun read(vararg items: Int): ByteArray? = tell(Ab.READ, items.fold(ByteArray(0)) { all, i -> all + bytes(i, 0) })

    private fun tell(command: Int, data: ByteArray): ByteArray? {
        log("oraimo out %02X".format(command))
        return ask(command, Ab.frame(counter++, command, data), replyMs)
    }

    override val snapshot: Snapshot get() {
        val s = state
        val sections = listOfNotNull(
            s.noise?.let {
                Section(
                    Page.NOISE, "Noise control", Picture(listOf(Look.OFF, Look.CANCELLING, Look.TRANSPARENCY).getOrElse(it) { Look.UNKNOWN }),
                    Choice("noise", "", options(0 to "Off", 2 to "Transparency", 1 to "Noise cancelling"), it, Choice.Style.BAR),
                )
            },
            s.preset?.let {
                Section(
                    Page.SOUND, "Equalizer", Choice("preset", "", PRESETS.keys.toList(), it),
                    Bands("gains", FREQUENCIES, s.gains.take(FREQUENCIES.size), -10, 10).takeIf { s.preset == CUSTOM },
                )
            },
            s.gameMode?.let { Section(Page.CONTROLS, null, Toggle("game", "Game mode", it)) },
            s.firmware?.let { Section(Page.DEVICE, "Firmware", Note(it)) },
        )
        return Snapshot(s.battery, null, sections, ownEqualizer = s.preset != null)
    }

    override fun set(id: String, values: List<Int>): String? = when (id) {
        "noise" -> change(Ab.SET_NOISE, bytes(values[0]), Ab.NOISE) { it.noise == values[0] }
        "game" -> change(Ab.SET_GAME_MODE, bytes(values[0]), Ab.GAME_MODE) { it.gameMode == (values[0] == 1) }
        // "Custom" starts from what is heard now.
        "preset" -> equalizer(values[0], PRESETS.entries.first { it.key.value == values[0] }.value ?: state.gains.take(FREQUENCIES.size))
        "gains" -> equalizer(CUSTOM, values)
        else -> "The earphones do not have this setting"
    }

    private fun equalizer(preset: Int, gains: List<Int>): String? {
        val all = List(BANDS) { gains.getOrElse(it) { 0 }.coerceIn(-10, 10) }
        return change(Ab.SET_EQUALIZER, bytes(BANDS, preset, *all.toIntArray()), Ab.EQUALIZER) { it.preset == preset && (preset != CUSTOM || it.gains == all) }
    }

    private fun change(command: Int, data: ByteArray, item: Int, done: (OraimoState) -> Boolean): String? {
        val reply = tell(command, data) ?: return "The earphones did not answer"
        // What counts is what they report afterwards.
        if (read(item) == null) return "The earphones did not answer"
        return if (done(state)) null else if (reply.firstOrNull() != 0.toByte()) "The earphones refused" else "The earphones did not keep the change"
    }

    private companion object {
        const val BANDS = 10
        const val CUSTOM = 6
        val FREQUENCIES = listOf(50, 100, 400, 1000, 2500, 6300, 16000)
        val PRESETS = mapOf(
            Option(0, "Off") to listOf(0, 0, 0, 0, 0, 0, 0),
            Option(1, "Standard") to listOf(-3, -2, 4, 1, 2, 1, 3),
            Option(2, "Heavy bass") to listOf(4, 3, 4, -2, -3, -4, -4),
            Option(3, "Rock") to listOf(3, 2, -3, -2, 3, 2, 5),
            Option(4, "Jazz") to listOf(-6, -3, -2, 1, 1, 4, 5),
            Option(5, "Vocal") to listOf(-6, -3, 6, 4, 3, -4, -6),
            Option(CUSTOM, "Custom") to null,
        )
    }
}
