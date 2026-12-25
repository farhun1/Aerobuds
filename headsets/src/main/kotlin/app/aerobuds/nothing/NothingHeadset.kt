package app.aerobuds.nothing

import app.aerobuds.headset.*
import java.io.IOException

class NothingHeadset(
    wire: Wire, private val name: String, private val replyMs: Long = 1000, private val settleMs: Long = 150, private val fitMs: Long = 25_000,
) : StreamHeadset(wire) {
    private val reader = Nt.Reader()
    private var counter = 0

    @Volatile private var state = NothingState(NothingModel.unknown(buds = true))
    @Volatile private var ready = false

    override val snapshot get() = if (ready) nothingSnapshot(state) else Snapshot()

    override fun start() {
        listen()
        ask(Nt.BATTERY) ?: ask(Nt.BATTERY) ?: throw IOException(NO_ANSWER)
        val number = ask(Nt.MODEL)?.takeIf { it.size >= 2 }?.let { it.u(0) or (it.u(1) shl 8) }
        val model = number?.let(NothingModel::numbered) ?: NothingModel.called(name) ?: NothingModel.unknown(buds = Shape.of(name) == Shape.EARBUDS)
        log("nothing model %04X, ${model.name.ifEmpty { "unknown" }}".format(number ?: 0))
        update { state = state.copy(model = model) }
        readAll()
        ready = true
        changed()
    }

    override fun refresh(): String? = if (readAll()) null else NO_ANSWER

    /** True if at least the first question, the battery, was answered. */
    private fun readAll(): Boolean {
        val answered = questions(state.model).map { read(it) }
        if (Nt.TWO_DEVICES in state.answers) readHosts()
        return answered.first()
    }

    // Two of the questions need to be told how much is wanted.
    private fun read(question: Int): Boolean = ask(question, if (question == Nt.ADVANCED_GAINS) bytes(0xFF) else ByteArray(0)) != null

    /** The list of devices comes in parts; each question says how many are known already. */
    private fun readHosts() {
        val found = mutableListOf<NothingHost>()
        repeat(10) {
            val part = ask(Nt.HOSTS, bytes(found.size))?.let(::hosts) ?: return
            val new = part.filter { h -> found.none { it.key == h.key } }
            found += new
            if (new.isEmpty()) return show { it.copy(hosts = found) }
        }
        show { it.copy(hosts = found) }
    }

    /** Two unknown bytes and how many follow; then for each `flags, address (6 bytes), length of the name, name`. */
    private fun hosts(d: ByteArray): List<NothingHost> {
        val out = mutableListOf<NothingHost>()
        var at = 3
        while (at + 8 <= d.size && out.size < d.u(2)) {
            val end = at + 8 + (d.u(at + 7) and 0x7F)
            if (end > d.size) break
            out += NothingHost(d.copyOfRange(at + 1, at + 7), d.copyOfRange(at + 8, end).toString(Charsets.UTF_8).trimEnd('\u0000'), d.u(at) and 0x0F != 0, d.u(at) and 0xF0 != 0)
            at = end
        }
        return out
    }

    private fun ask(command: Int, data: ByteArray = ByteArray(0)): ByteArray? {
        log("nothing out %04X, %d bytes".format(command, data.size))
        counter = counter % 250 + 1
        return ask(Nt.answer(command), Nt.frame(command, counter, data), replyMs)
    }

    override fun receive(bytes: ByteArray) {
        for (m in reader.feed(bytes)) {
            // The payload can hold a name or an address.
            log("nothing in %04X, %d bytes".format(m.command, m.data.size))
            val question = Nt.NEWS[m.command] ?: (m.command or 0x8000).takeIf { m.command shr 8 == 0x40 }
            when {
                m.command == Nt.FIT_RESULT && m.data.size >= 2 -> show { it.copy(fit = m.data.u(0) to m.data.u(1)) }
                m.command == Nt.RINGING -> if (m.data.isNotEmpty() && (2 until m.data.size step 2).all { m.data.u(it) == 0 }) silent()
                question != null -> show { it.copy(answers = it.answers + (question to m.data), strength = (if (question == Nt.NOISE) NothingState.strength(m.data) else null) ?: it.strength) }
            }
            if (m.command and 0x8000 == 0) answered(m.command, m.data)
        }
    }

    private fun show(change: (NothingState) -> NothingState) {
        val old = snapshot
        // Answers and news arrive on another thread than changes.
        update { state = change(state) }
        if (ready && snapshot != old) changed()
    }

    override fun set(id: String, values: List<Int>): String? {
        if (id == "hosts") return changeHost(values[0], values[1])
        if (id == "fit") return testFit()
        val error = change(changes(state, id, values) ?: return "This headset does not have this setting", id, values)
        // Models with one strength may call it "adaptive" instead of "high".
        if (error == NOT_KEPT && id == "noise" && values[0] == CANCELLING && state.model.strengths.size == 1) return change(listOf(Nt.Message(Nt.SET_NOISE, bytes(1, 4, 0))), id, values)
        return error
    }

    private fun change(messages: List<Nt.Message>, id: String, values: List<Int>): String? {
        for (m in messages) ask(m.command, m.data) ?: return NO_ANSWER
        if (id == "codec" || id == "two" && Extra.RESTARTS in state.model.extras) return RESTART
        for (wait in listOf(settleMs, 4 * settleMs)) {
            Thread.sleep(wait)
            // What counts is what the headset reports afterwards.
            if (questions(state.model, id).map { read(it) }.none { it }) return NO_ANSWER
            if (snapshot.shows(id, values)) return null.also { if (id == "two") readHosts() }
        }
        return NOT_KEPT
    }

    private fun changeHost(key: Int, action: Int): String? {
        // Asked again, because the list may have changed since it was shown.
        readHosts()
        val host = state.hosts.firstOrNull { it.key == key && !it.isPhone } ?: return "This device can no longer be changed"
        val connect = action == HostAction.CONNECT.wire
        ask(Nt.SET_HOST, bytes(if (connect) 1 else 0) + host.address) ?: return NO_ANSWER
        repeat(8) {
            Thread.sleep(4 * settleMs)
            if (closed) return "The headset disconnected"
            readHosts()
            if (state.hosts.any { it.key == key && it.connected == connect }) return null
        }
        return NOT_KEPT
    }

    private fun testFit(): String? {
        show { it.copy(fit = null) }
        ask(Nt.FIT_TEST, bytes(1)) ?: return NO_ANSWER
        return if (await(fitMs) { state.fit != null }) null else "The test gave no result. Put both earbuds in and try again."
    }

    override fun ring(left: Boolean, right: Boolean): String? {
        val m = state.model
        val messages = when {
            !m.buds -> listOf(bytes(6, if (left || right) 1 else 0))
            m.ringsTogether -> listOf(bytes(if (left || right) 1 else 0))
            else -> listOf(bytes(2, if (left) 1 else 0), bytes(3, if (right) 1 else 0))
        }
        // Both are always sent, so that a missing answer from one side does not leave the other ringing.
        return if (messages.map { ask(Nt.RING, it) }.all { it != null }) null else NO_ANSWER
    }

    private companion object {
        const val NO_ANSWER = "The headset did not answer"
        const val NOT_KEPT = "The headset did not keep the change"
        const val RESTART = "The headset restarts to change this. Wait a moment, then tap Connect."
    }
}
