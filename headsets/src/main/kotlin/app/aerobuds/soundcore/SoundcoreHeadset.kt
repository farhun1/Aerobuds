package app.aerobuds.soundcore

import app.aerobuds.headset.*
import java.io.IOException

class SoundcoreHeadset(wire: Wire, private val name: String, private val replyMs: Long = 1500, private val settleMs: Long = 150) : StreamHeadset(wire) {
    private val reader = Sc.Reader()

    /** Null until the model is known. */
    @Volatile private var state: State? = null

    /** The list of devices comes in parts. */
    private val hosts = mutableListOf<SoundcoreHost>()

    /** What the headset last said on its own, by command. */
    private val news = mutableMapOf<Int, ByteArray>()

    override val snapshot get() = state?.let(::snapshot) ?: Snapshot()

    override fun start() {
        listen()
        val report = ask(Sc.STATE) ?: ask(Sc.STATE) ?: throw IOException("The headset did not answer")
        // Older models leave the serial number out of the report.
        val number = model(report) ?: ask(Sc.SERIAL)?.let(::model)
        val model = number?.let(Model::numbered) ?: Model.called(name) ?: throw IOException("Aerobuds does not know this soundcore model yet")
        // Some models with different names have the same number.
        val names = model.names.filter { number == null || it.first == number }
        val first = State(model, report, name = names.joinToString(" / ") { it.second })
        if (!first.fits) throw IOException("This soundcore model has newer firmware than Aerobuds knows")
        log("soundcore ${first.name}, ${report.size} bytes")
        update { state = first }
        readMore()
        readHosts()
        changed()
    }

    /** The serial number follows the firmware, and starts with the model. */
    private fun model(d: ByteArray): Int? =
        Regex("\\d\\d\\.\\d\\d(\\d{4})[0-9A-Za-z]{12}").find(d.toString(Charsets.ISO_8859_1))?.let { it.groupValues[1].toInt() }?.takeIf { it != 0 }

    override fun refresh(): String? {
        if (!readState()) return NO_ANSWER
        readHosts()
        return null
    }

    private fun readState(): Boolean = (ask(Sc.STATE) != null).also { if (it) readMore() }

    private fun readMore() {
        state?.model?.more?.values?.forEach { ask(it) }
    }

    private fun readHosts() {
        if (state?.read("dual") != null) ask(Sc.HOSTS)
    }

    private fun ask(command: Int, body: ByteArray = ByteArray(0)): ByteArray? = ask(command, packet(Message(command, body)), replyMs)

    private fun packet(m: Message): ByteArray {
        log("soundcore out %04X, %d bytes".format(m.command, m.body.size))
        return Sc.frame(m)
    }

    override fun receive(bytes: ByteArray) {
        for (m in reader.feed(bytes)) {
            // The payload can hold a name, an address or a serial number.
            log("soundcore in %04X, %d bytes".format(m.command, m.body.size))
            accept(m)
            // The answer is the last part of the list.
            if (m.command != Sc.HOSTS || lastPart(m.body)) answered(m.command, m.body)
        }
    }

    /** Takes over what a message says, whether it was asked for or not. */
    private fun accept(m: Message) {
        val now = state ?: return
        val field = now.model.more.entries.firstOrNull { it.value == m.command }?.key
        when {
            m.command == Sc.STATE -> show(now.with(body = m.body).takeIf { it.fits } ?: return)
            field != null && m.body.size == GROUPS.getValue(field).size -> show(now.with(extra = now.extra + (field to m.body)))
            m.command == Sc.HOSTS -> addHosts(m.body)
            // The news come in many forms, but the report has all of them in the known one. The same news again changes
            // nothing, and must not lead to a question each time.
            m.command in Sc.NEWS && news.put(m.command, m.body)?.contentEquals(m.body) != true -> runCatching { send(packet(Message(Sc.STATE, ByteArray(0)))) }
        }
    }

    private fun show(new: State) {
        val old = snapshot
        update { state = new }
        if (snapshot != old) changed()
    }

    private fun lastPart(d: ByteArray) = d.size < 2 || d.u(1) >= d.u(0)

    /** `parts, number of this part`, then for each device `length, connected, address (6 bytes), name`. */
    private fun addHosts(d: ByteArray) {
        if (d.size < 2 || d.u(1) <= 1) hosts.clear()
        var at = 2
        while (at < d.size && d.u(at) >= HOST_HEAD && at + d.u(at) <= d.size) {
            val name = d.copyOfRange(at + HOST_HEAD, at + d.u(at)).toString(Charsets.UTF_8).trimEnd('\u0000')
            hosts += SoundcoreHost(d.copyOfRange(at + 2, at + HOST_HEAD), name, d.u(at + 1) == 1)
            at += d.u(at)
        }
        if (lastPart(d)) show(state!!.with(hosts = hosts.toList()))
    }

    override fun set(id: String, values: List<Int>): String? {
        val now = state ?: return NO_ANSWER
        if (id == "hosts") return changeHost(values[0], values[1])
        for (m in changes(now, id, values) ?: return "This headset does not have this setting") {
            // Not every change is confirmed. What counts is what the headset reports afterwards.
            ask(m.command, m.body)
        }
        for (wait in listOf(settleMs, 3 * settleMs)) {
            Thread.sleep(wait)
            if (!readState()) return if (id.startsWith("ldac")) "The headset connects again to change this. Wait a moment, then tap Connect." else NO_ANSWER
            if (snapshot.shows(id, values)) return null.also { if (id.startsWith("dual")) readHosts() }
        }
        return "The headset did not keep the change"
    }

    private fun changeHost(key: Int, action: Int): String? {
        // Asked again, because the list may have changed since it was shown.
        ask(Sc.HOSTS)
        val host = state?.hosts?.firstOrNull { it.key == key } ?: return "This device can no longer be changed"
        val (command, done) = when (action) {
            HostAction.CONNECT.wire -> 0x0B82 to { h: SoundcoreHost? -> h?.connected == true }
            HostAction.DISCONNECT.wire -> 0x0B81 to { h: SoundcoreHost? -> h?.connected != true }
            else -> 0x0B83 to { h: SoundcoreHost? -> h == null }
        }
        if (action == HostAction.FORGET.wire && host.connected) return "Disconnect this device first"
        ask(command, host.address)
        repeat(8) {
            Thread.sleep(3 * settleMs)
            if (ask(Sc.HOSTS) != null && done(state?.hosts?.firstOrNull { it.key == key })) return null
            if (closed) return "The headset disconnected"
        }
        return "The headset did not keep the change"
    }

    private companion object {
        const val HOST_HEAD = 8
        const val NO_ANSWER = "The headset did not answer"
    }
}
