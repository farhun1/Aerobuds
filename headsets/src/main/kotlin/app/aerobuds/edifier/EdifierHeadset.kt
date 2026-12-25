package app.aerobuds.edifier

import app.aerobuds.headset.*
import java.io.IOException

/** What the headset said last. */
internal data class EdifierState(
    val model: EdifierModel,
    val old: Boolean,
    /** The answer to each question. */
    val answers: Map<Int, ByteArray> = emptyMap(),
    /** The strength it had when it last cancelled noise. */
    val strength: Int? = null,
) {
    fun byte(question: Int, at: Int = 0): Int? = answers[question]?.takeIf { it.size > at }?.u(at)

    /** Newer headsets send the numbering they use in front of the mode. */
    private val first get() = if (old) 0 else 1
    val modes: Modes? get() = if (old) Modes.OLD else byte(Ed.NOISE)?.let(Modes::slot)
    val mode: Int? get() = byte(Ed.NOISE, first)
    /** How much of the surroundings is let in, -3 to 3, kept as 3 to 9. */
    val ambient: Int? get() = byte(Ed.NOISE, first + 1)?.minus(6)
    fun noise(vararg data: Int): ByteArray = if (old) bytes(*data) else bytes(byte(Ed.NOISE)!!, *data)
}

private const val OFF = 0
private const val AMBIENT = 1
private const val CANCELLING = 2
private val PRESETS = options(0 to "Classic", 1 to "Pop", 2 to "Classical", 3 to "Rock")
private val TIMES = listOf(5, 15, 30, 60, 180)

internal fun edifierSnapshot(s: EdifierState): Snapshot {
    val sections = mutableListOf<Section>()
    val modes = s.modes
    val mode = s.mode
    if (modes != null && mode != null) {
        val strengths = s.model.strengths ?: modes.cancelling
        val now = when (mode) { modes.off -> OFF; modes.ambient -> AMBIENT; in modes.cancelling.map { it.value } -> CANCELLING; else -> null }
        sections += Section(
            Page.NOISE, "Noise control",
            Picture(when (now) { OFF -> Look.OFF; AMBIENT -> Look.TRANSPARENCY; CANCELLING -> Look.CANCELLING; else -> Look.UNKNOWN }),
            Choice("noise", "", options(OFF to "Off", AMBIENT to "Transparency", CANCELLING to "Noise cancelling"), now, Choice.Style.BAR),
            Choice("strength", "Strength", strengths, mode).takeIf { now == CANCELLING && strengths.size > 1 },
            s.ambient?.takeIf { now == AMBIENT && it in -3..3 }?.let { Level("ambient", "Surroundings", it, -3..3) },
        )
    }
    s.byte(Ed.PRESET)?.let { sections += Section(Page.SOUND, "Equalizer", Choice("preset", "", PRESETS, it)) }
    s.byte(Ed.LDAC)?.let { sections += Section(Page.SOUND, "LDAC", Choice("ldac", "", options(0 to "Off", 1 to "48 kHz", 2 to "96 kHz"), it)) }
    // The W830NB has a third scene, and says so by a second byte.
    val scenes = (s.answers[Ed.GAME]?.size ?: 0) > 1
    if (scenes) sections += Section(Page.SOUND, "Scene", Choice("game", "", options(0 to "Music", 1 to "Games", 2 to "Spatial audio"), s.byte(Ed.GAME)))
    val tiles = listOfNotNull(
        s.byte(Ed.GAME)?.takeIf { !scenes && it in 0..1 }?.let { Toggle("game", "Game mode", it == 1) },
        s.byte(Ed.WEAR)?.takeIf { it in 0..1 }?.let { Toggle("wear", "Pause when taken out", it == 1) },
    )
    if (tiles.isNotEmpty()) sections += Section(Page.CONTROLS, null, tiles)
    s.byte(Ed.BUTTON, 1)?.let {
        sections += Section(Page.CONTROLS, "Noise control button", Note("Modes that the button steps through.", dim = true), Steps("button", options(1 to "Off", 2 to "Noise cancelling", 4 to "Transparency"), it, 2))
    }
    s.answers[Ed.TIMER]?.let { d ->
        val minutes = d.fold(0) { all, b -> (all shl 8) or (b.toInt() and 0xFF) }
        sections += Section(Page.DEVICE, "Switch off after", Choice("timer", "", listOf(Option(0, "Never")) + TIMES.map { Option(it, if (it % 60 == 0) "${it / 60} h" else "$it min") }, minutes))
    }
    s.byte(Ed.TONE)?.takeIf { it in 0..15 }?.let { sections += Section(Page.DEVICE, "Volume of the prompts", Level("tone", "Volume", it, 0..15)) }
    s.answers[Ed.FIRMWARE]?.takeIf { it.size in 1..6 }?.let { d -> sections += Section(Page.DEVICE, "Firmware", Note(d.indices.joinToString(".") { "${d.u(it)}" })) }
    return Snapshot(battery(s), null, sections, ownEqualizer = s.byte(Ed.PRESET) != null)
}

/**
 * Earbuds send `which are there, left, right, case, ...`, a headset in one piece only its level. How they say that they
 * charge is not known for certain, so it is not shown.
 */
private fun battery(s: EdifierState): List<Cell> {
    val d = s.answers[Ed.EARBUDS]
    if (d == null || !isEarbuds(d)) return listOfNotNull(s.byte(Ed.BATTERY)?.takeIf { it in 1..100 }?.let { Cell(Part.SINGLE, it, false) })
    val there = listOf(d.u(0) and 1 != 0, d.u(0) and 2 != 0, true)
    return listOf(Part.LEFT, Part.RIGHT, Part.CASE).mapIndexedNotNull { i, part -> d.getOrNull(i + 1)?.let { Cell(part, d.u(i + 1), false) }?.takeIf { there[i] && it.percent in 1..100 } }
}

private fun isEarbuds(d: ByteArray) = d.size >= 3 && d.u(0) in 1..3 && (1..2).all { d.u(it) <= 100 || d.u(it) >= 0xFE }

class EdifierHeadset(wire: Wire, private val name: String, private val replyMs: Long = 1200, private val settleMs: Long = 200) : StreamHeadset(wire) {
    private val reader = Ed.Reader()
    private val model = EdifierModel.of(name)
    @Volatile private var form = EdifierModel.forms(name).first()

    /** Whether the data has to go through [Ed.mask]. */
    @Volatile private var masked = false
    @Volatile private var state = EdifierState(model, old = true)
    @Volatile private var ready = false

    override val snapshot get() = if (ready) edifierSnapshot(state) else Snapshot()

    override fun start() {
        listen()
        // Quickly through the likely question first: newer headsets hang up when they hear the older form for too long.
        if (!speaks { asks(Ed.HELLO) } && !speaks { asks(Ed.EARBUDS) || asks(Ed.BATTERY) }) throw IOException(NO_ANSWER)
        state = EdifierState(model, old = form == Ed.Form.OLD)
        log("edifier ${form.name}")
        // The battery comes first, because its answer shows whether the data is masked.
        val battery = readBattery()
        for (question in model.questions - Edifier.refused[name].orEmpty()) {
            read(question)
            if (hungUp) {
                Edifier.refused[name] = Edifier.refused[name].orEmpty() + question
                throw IOException("The headset hung up at a question it does not know. Tap Connect; it will not be asked again.")
            }
        }
        if (!battery && state.answers.isEmpty()) throw IOException(NO_ANSWER)
        ready = true
        changed()
    }

    private fun speaks(asks: () -> Boolean) = EdifierModel.forms(name).any { form = it; asks() }
    private fun asks(question: Int) = ask(question, Ed.frame(form, question), replyMs) != null

    private fun readBattery(): Boolean {
        if (form == Ed.Form.OLD) return listOf(Ed.BATTERY, Ed.EARBUDS).count { read(it) } > 0
        // Asked without data, so that the question is right either way.
        val earbuds = ask(Ed.EARBUDS, Ed.frame(form, Ed.EARBUDS), replyMs)
        val single = if (earbuds != null) null else ask(Ed.BATTERY, Ed.frame(form, Ed.BATTERY), replyMs)
        masked = when {
            earbuds != null -> !isEarbuds(earbuds)
            single != null -> single.isNotEmpty() && single.u(0) > 100
            else -> !name.contains("fitbuds turbo", true)
        }
        listOfNotNull(earbuds?.let { Ed.EARBUDS to it }, single?.let { Ed.BATTERY to it }).forEach { (question, d) -> keep(question, open(d)) }
        return earbuds != null || single != null
    }

    override fun refresh(): String? {
        val battery = readBattery()
        val others = model.questions.filter { it in state.answers }.map { read(it) }
        return if (battery || others.any { it }) null else NO_ANSWER
    }

    private fun open(d: ByteArray) = if (masked) Ed.mask(d) else d

    private fun read(question: Int) = tell(question, if (question == Ed.BUTTON) bytes(NOISE_BUTTON) else ByteArray(0)) != null

    private fun tell(command: Int, data: ByteArray): ByteArray? {
        log("edifier out %02X, %d bytes".format(command, data.size))
        return ask(command, Ed.frame(form, command, open(data)), replyMs)
    }

    override fun receive(bytes: ByteArray) {
        for (m in reader.feed(bytes, form)) {
            // The payload can hold a name or an address.
            log("edifier in %02X, %d bytes".format(m.command, m.data.size))
            if (ready || m.command !in setOf(Ed.EARBUDS, Ed.BATTERY)) keep(m.command, open(m.data)) else if (form == Ed.Form.OLD) keep(m.command, m.data)
            answered(m.command, m.data)
        }
    }

    private fun keep(question: Int, d: ByteArray) {
        if (question !in QUESTIONS || d.isEmpty()) return
        val old = snapshot
        update {
            val new = state.copy(answers = state.answers + (question to d))
            state = new.copy(strength = new.mode?.takeIf { m -> question == Ed.NOISE && new.modes?.cancelling?.any { it.value == m } == true } ?: state.strength)
        }
        if (ready && snapshot != old) changed()
    }

    override fun set(id: String, values: List<Int>): String? {
        val s = state
        val value = values[0]
        return when (id) {
            "noise" -> {
                val modes = s.modes ?: return NO_SETTING
                val mode = when (value) { OFF -> modes.off; AMBIENT -> modes.ambient; else -> s.strength ?: modes.cancelling[0].value }
                // The W830NB wants to be told how much, and gets what it had.
                val level = s.answers[Ed.NOISE]?.getOrNull(2)?.toInt()?.takeIf { !s.old && value == AMBIENT }
                change(id, values, Ed.SET_NOISE, s.noise(*listOfNotNull(mode, level).toIntArray()), Ed.NOISE)
            }
            "strength" -> change(id, values, Ed.SET_NOISE, s.noise(value), Ed.NOISE)
            "ambient" -> change(id, values, Ed.SET_NOISE, s.noise(s.modes!!.ambient, value + 6), Ed.NOISE)
            "preset" -> change(id, values, Ed.SET_PRESET, bytes(value), Ed.PRESET)
            "ldac" -> change(id, values, Ed.SET_LDAC, bytes(value), Ed.LDAC)
            // Whatever follows the first byte goes back unchanged.
            "game" -> change(id, values, Ed.SET_GAME, bytes(value) + (s.answers[Ed.GAME] ?: return NO_SETTING).drop(1), Ed.GAME)
            "wear" -> change(id, values, Ed.SET_WEAR, bytes(value), Ed.WEAR)
            "button" -> change(id, values, Ed.SET_BUTTON, bytes(NOISE_BUTTON, value), Ed.BUTTON)
            // A time of 0 would switch the headset off at once, so "never" has a command of its own.
            "timer" -> if (value == 0) change(id, values, Ed.STOP_TIMER, ByteArray(0), Ed.TIMER) else change(id, values, Ed.SET_TIMER, bytes(value shr 8, value), Ed.TIMER)
            "tone" -> change(id, values, Ed.SET_TONE, bytes(value), Ed.TONE)
            else -> NO_SETTING
        }
    }

    private fun change(id: String, values: List<Int>, command: Int, data: ByteArray, question: Int): String? {
        // Not every change is confirmed. What counts is what the headset reports afterwards.
        tell(command, data)
        var answered = false
        // The W860NB Pro says the new mode aloud, and answers nothing for two seconds.
        for (wait in listOf(settleMs, 3 * settleMs, 10 * settleMs)) {
            Thread.sleep(wait)
            if (closed) return "The headset disconnected"
            answered = read(question) || answered
            if (answered && snapshot.shows(id, values)) return null
        }
        return if (answered) "The headset did not keep the change" else NO_ANSWER
    }

    private companion object {
        const val NOISE_BUTTON = 0x0A
        const val NO_ANSWER = "The headset did not answer"
        const val NO_SETTING = "This headset does not have this setting"
        val QUESTIONS = setOf(Ed.GAME, Ed.TONE, Ed.LDAC, Ed.FIRMWARE, Ed.NOISE, Ed.BATTERY, Ed.TIMER, Ed.PRESET, Ed.BUTTON, Ed.EARBUDS, Ed.WEAR)
    }
}
