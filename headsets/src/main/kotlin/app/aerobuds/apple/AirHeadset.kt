package app.aerobuds.apple

import app.aerobuds.apple.Aap.Mode
import app.aerobuds.headset.Cell
import app.aerobuds.headset.Snapshot
import app.aerobuds.headset.StreamHeadset
import app.aerobuds.headset.Wire
import app.aerobuds.headset.u
import java.io.IOException

data class AirState(
    val battery: List<Cell>? = null,
    val worn: Pair<Aap.Place, Aap.Place>? = null,
    /** Every setting the AirPods reported: identifier to its first two values. */
    val settings: Map<Int, Pair<Int, Int>> = emptyMap(),
    val equalizer: Aap.Equalizer? = null,
    val info: Aap.Info? = null,
    /** They were asked for "Off" and stayed in another mode. */
    val offRefused: Boolean = false,
) {
    fun value(id: Int): Int? = settings[id]?.first
    fun switch(id: Int): Boolean? = when (value(id)) { 1 -> true; 2 -> false; else -> null }

    val mode: Mode? get() = Mode.entries.firstOrNull { it.wire == value(Aap.MODE) }
    val hasModes: Boolean get() = Aap.MODE in settings
    val modes: List<Mode>
        get() = Mode.entries.filter { it != Mode.ADAPTIVE || Aap.ADAPTIVE_LEVEL in settings || mode == Mode.ADAPTIVE }

    /** Some firmware lets "Off" through only when this is on, and does not always report it. */
    val allowOff: Boolean? get() = switch(Aap.ALLOW_OFF) ?: if (offRefused) false else null
    val known: Boolean get() = battery != null || settings.isNotEmpty()
}

/**
 * AirPods over an already-open channel. They announce every setting once after connecting. The noise mode is confirmed
 * after a change; for the other settings they stay silent, so [state] then holds what was sent, until they say otherwise.
 */
class AirHeadset(wire: Wire, private val replyMs: Long = 5000, private val modeMs: Long = 3000) : StreamHeadset(wire) {
    private var greeted: Boolean? = null

    @Volatile var state = AirState()
        private set

    override val snapshot: Snapshot get() = airSnapshot(state)
    override val reconnectToRefresh get() = true

    /** Greets the AirPods and waits until they have told something about themselves. */
    override fun start() {
        listen()
        say(Aap.GREETING)
        await(replyMs) { greeted != null }
        if (greeted != true) throw IOException("The AirPods did not answer. If another device is using them, disconnect them there, then tap Connect.")
        Aap.START.forEach(::say)
        if (!await(replyMs) { state.known }) throw IOException("The AirPods did not report their settings. Tap Connect to try again.")
    }

    /** Nothing can ask for the settings again; see [reconnectToRefresh]. */
    override fun refresh(): String? = null

    private fun modify(change: (AirState) -> AirState) {
        val old = state
        update { state = change(state) }
        if (state != old) changed()
    }

    /** One read returns one packet. */
    override fun receive(bytes: ByteArray) {
        val messages = Aap.messages(bytes)
        // Any report also proves that the greeting was understood.
        update { greeted = Aap.greeted(bytes) ?: if (messages.isNotEmpty()) true else greeted }
        for (m in messages) {
            val d = m.data
            // Other payloads can hold names, serial numbers or addresses, so only their size is logged.
            log("airpods in %02X, ".format(m.op) + if (m.op == Aap.SETTING) d.joinToString(" ") { "%02X".format(it) } else "${d.size} bytes")
            when (m.op) {
                Aap.BATTERY -> Aap.battery(d)?.let { b -> modify { it.copy(battery = b) } }
                Aap.WORN -> modify { it.copy(worn = Aap.worn(d)) }
                Aap.SETTING -> if (d.size >= 3) {
                    modify { it.copy(settings = it.settings + (d.u(0) to (d.u(1) to d.u(2)))) }
                }
                Aap.EQUALIZER -> Aap.equalizer(d)?.let { e -> modify { it.copy(equalizer = e) } }
                Aap.INFO -> Aap.info(d)?.let { i -> modify { it.copy(info = i) } }
            }
        }
    }

    private fun say(packet: ByteArray) {
        log("airpods out %02X, %d bytes".format(packet[4], packet.size))
        send(packet)
    }

    /** Shows the new value at once; [undo] applies if it could not even be sent. */
    private fun change(packet: ByteArray, apply: (AirState) -> AirState, undo: (AirState) -> AirState): String? {
        modify(apply)
        return try {
            say(packet)
            null
        } catch (e: IOException) {
            modify(undo)
            "The change could not be sent"
        }
    }

    fun setMode(mode: Mode): String? {
        try {
            say(Aap.setting(Aap.MODE, mode.wire))
        } catch (e: IOException) {
            return "The change could not be sent"
        }
        // They may briefly report another mode first.
        if (await(modeMs) { state.mode == mode }) {
            if (mode == Mode.OFF) modify { it.copy(offRefused = false) }
            return null
        }
        if (closed) return "Connection lost"
        val worn = state.worn
        return when {
            worn != null && worn.first != Aap.Place.EAR && worn.second != Aap.Place.EAR ->
                "The AirPods did not change the mode. Wear at least one of them and try again."
            mode == Mode.OFF && state.allowOff != true -> {
                modify { it.copy(offRefused = true) }
                "The AirPods did not accept Off. Turn on “Allow Off” below, then try again."
            }
            else -> "The AirPods did not confirm the change"
        }
    }

    /** Only for settings the AirPods reported, plus [Aap.ALLOW_OFF]. */
    fun write(id: Int, first: Int, second: Int = 0): String? {
        val old = state.settings[id]
        if (old == null && id != Aap.ALLOW_OFF) return "The AirPods do not have this setting"
        return change(
            Aap.setting(id, first, second),
            { it.copy(settings = it.settings + (id to (first to second))) },
            { it.copy(settings = if (old == null) it.settings - id else it.settings + (id to old)) },
        )
    }

    fun setSwitch(id: Int, on: Boolean): String? = write(id, if (on) 1 else 2)

    fun setEqualizer(e: Aap.Equalizer): String? {
        val old = state.equalizer ?: return "The AirPods do not have this setting"
        return change(Aap.equalizer(e), { it.copy(equalizer = e) }, { it.copy(equalizer = old) })
    }

    override fun set(id: String, values: List<Int>): String? = airChange(id, values)
}
