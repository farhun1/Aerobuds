package app.aerobuds.soundcore

import app.aerobuds.headset.FakeDevice
import app.aerobuds.headset.bytes
import app.aerobuds.headset.hex
import app.aerobuds.headset.u

/** One recorded report; see soundcore.txt. */
internal class Recording(val title: String, val name: String, val answers: Map<Int, ByteArray>) {
    val number = title.take(4).toInt()
    val body get() = answers.getValue(Sc.STATE)
    val model = Model.numbered(number)!!
    val state get() = State(model, body)
    override fun toString() = title

    companion object {
        val ALL: List<Recording> = Recording::class.java.getResource("/soundcore.txt")!!.readText().lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split(" | ") }.groupBy { it[0] }
            .map { (title, rows) -> Recording(title, rows[0][1], rows.associate { it[2].toInt(16) to hex(it[3]) }) }

        fun of(title: String) = ALL.first { it.title == title }
    }
}

/** A headset that starts as recorded, understands every change and reports it back. */
internal class FakeSoundcore(private val recording: Recording, private val keeps: Boolean = true) {
    val answers = recording.answers.toMutableMap()
    var hosts = mutableListOf(Triple("Phone", true, 1), Triple("Laptop", false, 2))
    /** Everything but questions. */
    val told = mutableListOf<Message>()
    val device = FakeDevice { packet -> Sc.Reader.ofApp().feed(packet).flatMap(::answer) }

    private fun answer(m: Message): List<ByteArray> {
        if (m.command == Sc.HOSTS) return hosts.mapIndexed { i, (name, connected, id) ->
            Sc.reply(Sc.HOSTS, bytes(hosts.size, i + 1, 8 + 16, if (connected) 1 else 0, 1, 2, 3, 4, 5, id) + name.toByteArray().copyOf(16))
        }
        if (m.body.isEmpty()) return listOfNotNull(answers[m.command]?.let { Sc.reply(m.command, it) })
        told += m
        if (keeps) answers[Sc.STATE] = after(State(recording.model, answers.getValue(Sc.STATE)), m) { command, d -> answers[command] = d }
        return listOf(Sc.reply(m.command, bytes()))
    }

    private fun after(s: State, m: Message, other: (Int, ByteArray) -> Unit): ByteArray {
        val body = s.body.copyOf()
        val places = s.model.layout.place(body)
        val d = m.body
        fun put(field: String, new: ByteArray, at: Int = 0) = new.copyInto(body, places.getValue(field).first + at)
        fun field(prefix: String) = places.keys.first { it.startsWith(prefix) }
        when (m.command) {
            0x0281, 0x0283, 0x0387, 0x0386 -> field("eq").let { eq ->
                put(eq, d.copyOf(2))
                val size = places.getValue(eq).count() - 2
                val from = if (m.command == 0x0387) 4 else 2
                // Some models are told only one channel and use it for both.
                put(eq, d.copyOfRange(from, minOf(from + size, d.size)), 2)
                places.keys.firstOrNull { it.startsWith("spatial") }?.let { put(it, bytes(0)) }
            }
            0x0481, 0x0483 -> {
                val letter = "DLS??TUV"[d.u(1)].let { if (d.u(0) == 0) it else it.lowercaseChar() }
                val keys = places.keys.firstOrNull { it.startsWith("keys") && letter in it.substringAfter(':') }
                when {
                    keys == null -> put("double:bass", d.copyOfRange(2, 3))
                    keys.startsWith("keys2") -> put(keys, d.copyOfRange(2, 3), 2 * keys.substringAfter(':').indexOf(letter) + if (m.command == 0x0481) 1 else 0)
                    else -> put(keys, d.copyOfRange(2, 3), keys.substringAfter(':').indexOf(letter))
                }
            }
            0x0487 -> put("calls:DdLl", d.copyOfRange(2, 3), 2 * d.u(1) + d.u(0))
            0x0461 -> put("long:space2", d.copyOfRange(2, 3))
            0x109D -> { put("easychat", d.copyOf(1)); put("easychat:wait", d.copyOfRange(1, 2)) }
            0x0E87 -> put("lights", d, 0)
            0x0E82 -> put("lights", d, 1)
            0x0E84 -> put("lights", d, 2)
            0x0E86 -> put("lights", d, 3)
            0x0E85 -> put("lights", d, 4)
            0x0B81 -> change(d) { it.copy(second = false) }
            0x0B82 -> change(d) { it.copy(second = true) }
            0x0B83 -> hosts.removeAll { it.third == d.u(5) }
            else -> {
                val extra = s.model.more.keys.firstOrNull { GROUPS.getValue(it).command == m.command }
                if (extra != null) { other(s.model.more.getValue(extra), d); return body }
                val group = GROUPS.values.first { it.command == m.command && it.field in places }
                put(group.field, if (group.field == "spatial:p31i") bytes(d.u(0), d.u(2)) else d)
            }
        }
        return body
    }

    private fun change(address: ByteArray, how: (Triple<String, Boolean, Int>) -> Triple<String, Boolean, Int>) {
        hosts.replaceAll { if (it.third == address.u(5)) how(it) else it }
    }
}
