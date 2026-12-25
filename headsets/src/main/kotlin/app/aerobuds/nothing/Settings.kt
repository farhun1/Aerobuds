package app.aerobuds.nothing

import app.aerobuds.headset.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

internal const val OFF = 5
internal const val TRANSPARENCY = 7
internal const val CANCELLING = 1

/** A setting that is one number, or on and off. */
internal class Simple(
    val id: String,
    val page: Page,
    /** The title of the card; without one it is a tile. */
    val card: String?,
    val title: String,
    /** The question, and the command that changes it. */
    val read: Int,
    val write: Int,
    /** Null for a switch. */
    val options: (NothingModel) -> List<Option>? = { null },
    /** The value in the answer. */
    val value: (ByteArray) -> Int? = { it.firstOrNull()?.toInt() },
    val message: (Int) -> ByteArray = { bytes(it) },
    val has: (NothingModel) -> Boolean = { true },
)

private fun needs(extra: Extra): (NothingModel) -> Boolean = { extra in it.extras }

internal val SIMPLE = listOf(
    Simple(
        "spatial", Page.SOUND, "Spatial audio", "", Nt.SPATIAL, Nt.SET_SPATIAL,
        options = { m -> listOf(Option(0, "Off")) + NothingModel.SPATIAL.filter { m.spatial and it.first != 0 }.map { Option(it.second, it.third) } },
        value = { d -> if (d.isEmpty()) null else if (d.u(0) == 0) 0 else (d.u(0) shl 8) or (d.getOrNull(1)?.toInt() ?: 0) },
        message = { bytes(it shr 8, it) }, has = { it.spatial != 0 },
    ),
    Simple(
        "codec", Page.SOUND, "Sound quality", "", Nt.CODEC, Nt.SET_CODEC, has = { Extra.LHDC in it.extras || Extra.LDAC in it.extras },
        options = { m -> listOfNotNull(Option(0, "AAC"), Option(1, "LHDC").takeIf { Extra.LHDC in m.extras }, Option(2, "LDAC").takeIf { Extra.LDAC in m.extras }) },
    ),
    Simple("hearing", Page.SOUND, null, "Personal sound", Nt.HEARING, Nt.SET_HEARING, has = needs(Extra.HEARING)),
    Simple("personal", Page.SOUND, null, "Personal sound", Nt.PERSONAL_SOUND, Nt.SET_PERSONAL_SOUND, has = needs(Extra.PERSONAL_SOUND)),
    Simple("noise:personal", Page.SOUND, null, "Fit noise cancelling to your ears", Nt.PERSONAL_NOISE, Nt.SET_PERSONAL_NOISE, has = needs(Extra.PERSONAL_NOISE)),
    Simple("lag", Page.CONTROLS, null, "Low lag mode", Nt.LOW_LAG, Nt.SET_LOW_LAG, value = { d -> d.firstOrNull()?.let { if (it == 1.toByte()) 1 else 0 } }, message = { bytes(if (it == 1) 1 else 2, 0) }),
    Simple("wear", Page.CONTROLS, null, "Pause when taken off", Nt.WEAR, Nt.SET_WEAR, value = { it.getOrNull(2)?.toInt() }, message = { bytes(1, 1, it) }, has = needs(Extra.WEAR)),
    Simple("mic", Page.CONTROLS, "Talk button microphone", "Super Mic", Nt.SUPER_MIC, Nt.SET_SUPER_MIC, has = needs(Extra.MICROPHONE)),
    Simple("mic:mode", Page.CONTROLS, "Talk button microphone", "", Nt.MIC_MODE, Nt.SET_MIC_MODE, options = { options(0 to "Natural", 1 to "Voice focus") }, has = needs(Extra.MICROPHONE)),
    Simple("calls", Page.CONTROLS, null, "Hear yourself in calls", Nt.CALL_TRANSPARENCY, Nt.SET_CALL_TRANSPARENCY, has = needs(Extra.MICROPHONE)),
    Simple("walkie", Page.CONTROLS, null, "Walkie-talkie mode", Nt.WALKIE_TALKIE, Nt.SET_WALKIE_TALKIE, has = needs(Extra.MICROPHONE)),
    Simple("leak", Page.DEVICE, "Keep sound from leaking out", "", Nt.LEAKAGE, Nt.SET_LEAKAGE, options = { options(0 to "Off", 1 to "In calls", 2 to "Always") }, has = needs(Extra.LEAKAGE)),
    Simple("long", Page.DEVICE, null, "Long battery life", Nt.LONG_BATTERY, Nt.SET_LONG_BATTERY, has = needs(Extra.LONG_BATTERY)),
    Simple("two", Page.DEVICE, "Two devices", "Connect two devices", Nt.TWO_DEVICES, Nt.SET_TWO_DEVICES, has = needs(Extra.TWO_DEVICES)),
)

/** One equalizer slider as the headset keeps it: `kind, gain, frequency, width`, the last three as 4-byte numbers. */
internal class Band(val kind: Int, val gain: Float, val frequency: Float, val width: Float) {
    fun bytes(): ByteArray = ByteBuffer.allocate(SIZE).order(ByteOrder.LITTLE_ENDIAN).put(kind.toByte()).putFloat(gain).putFloat(frequency).putFloat(width).array()

    companion object {
        const val SIZE = 13
        const val LOW = 0
        const val MIDDLE = 1
        const val HIGH = 2

        /** Sliders go from -6 to 6 dB, as in the maker's app. */
        const val LIMIT = 6

        fun read(d: ByteArray, start: Int): List<Band> = (start..d.size - SIZE step SIZE).map { at ->
            val b = ByteBuffer.wrap(d, at, SIZE).order(ByteOrder.LITTLE_ENDIAN)
            fun number() = b.getFloat().takeIf { it.isFinite() } ?: 0f
            Band(b.get().toInt(), number(), number(), number())
        }

        /** The number of sliders, how far everything is turned down so that nothing clips, and the sliders. */
        fun write(bands: List<Band>): ByteArray {
            val total = -(bands.maxOf { it.gain }.coerceAtLeast(0f))
            return bytes(bands.size) + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(total).array() + bands.fold(ByteArray(0)) { all, b -> all + b.bytes() }
        }
    }
}

/** Bass, middle, treble. The headset keeps them as middle, treble, bass. */
internal fun threeBands(m: NothingModel, gains: List<Int>): ByteArray {
    val (bass, middle, treble) = gains.map { it.toFloat() }
    return Band.write(
        listOf(Band(Band.MIDDLE, middle, 980f, if (m.treble == 3500 && m.buds) 0.66f else 0.7f), Band(Band.HIGH, treble, m.treble.toFloat(), 1f), Band(Band.LOW, bass, 140f, 0.8f)),
    ) + ByteArray(3 * 3)
}

private val EIGHT = listOf(55f, 110f, 220f, 440f, 1320f, 3300f, 6600f, 13200f)

class NothingHost(internal val address: ByteArray, val name: String, val connected: Boolean, val isPhone: Boolean) {
    val key get() = address.contentHashCode()
}

/** What the headset said last. */
internal data class NothingState(
    val model: NothingModel,
    /** The answer to each question. */
    val answers: Map<Int, ByteArray> = emptyMap(),
    /** The strength it had when it last cancelled noise. */
    val strength: Int? = null,
    val hosts: List<NothingHost> = emptyList(),
    /** Left and right: 0 is a good seal, 1 a bad one. */
    val fit: Pair<Int, Int>? = null,
) {
    /** The mode as the headset numbers it: 1 to 4 are strengths of cancelling. */
    val noise: Int? get() = answers[Nt.NOISE]?.let(::mode)
    val bands: List<Band> get() = Band.read(answers[Nt.GAINS] ?: ByteArray(0), 5).take(3)
    val advancedBands: List<Band> get() = answers[Nt.ADVANCED_GAINS]?.takeIf { it.size > 6 }?.let { Band.read(it, 6).take(it.u(1)) }.orEmpty().ifEmpty { EIGHT.map { Band(Band.MIDDLE, 0f, it, 1f) } }
    val advanced get() = model.presets?.advanced == true && answers[Nt.ADVANCED]?.firstOrNull() == 1.toByte()
    val preset: Int? get() = if (advanced) ADVANCED_PRESET else answers[if (model.presets?.listening == true) Nt.LISTENING else Nt.PRESET]?.firstOrNull()?.toInt()

    companion object {
        const val ADVANCED_PRESET = 6

        /** `1, mode, 0`, and often `2, last strength, 0` after it. */
        fun mode(d: ByteArray): Int? = part(d, 1)?.let { if (it == 0) OFF else if (it == 0xFE) TRANSPARENCY else it }
        fun strength(d: ByteArray): Int? = listOfNotNull(part(d, 2), part(d, 1)).firstOrNull { it in 1..4 }
        private fun part(d: ByteArray, kind: Int) = (0..d.size - 2 step 3).firstOrNull { d.u(it) == kind }?.let { d.u(it + 1) }
    }
}

private val STRENGTHS = mapOf(1 to "High", 2 to "Mid", 3 to "Low", 4 to "Adaptive")

internal fun nothingSnapshot(s: NothingState): Snapshot {
    val m = s.model
    val sections = mutableListOf<Section>()
    val noise = s.noise
    if (noise != null && m.strengths.isNotEmpty()) {
        val cancelling = noise in 1..4
        sections += Section(
            Page.NOISE, "Noise control",
            Picture(when { cancelling -> Look.CANCELLING; noise == OFF -> Look.OFF; noise == TRANSPARENCY -> Look.TRANSPARENCY; else -> Look.UNKNOWN }),
            Choice(
                "noise", "", listOfNotNull(Option(OFF, "Off"), Option(TRANSPARENCY, "Transparency").takeIf { m.transparency }, Option(CANCELLING, "Noise cancelling")),
                if (cancelling) CANCELLING else noise, Choice.Style.BAR,
            ),
            Choice("strength", "Strength", m.strengths.map { Option(it, STRENGTHS.getValue(it)) }, noise).takeIf { cancelling && m.strengths.size > 1 },
        )
    }
    if (m.presets != null && s.preset != null) sections += Section(
        Page.SOUND, "Equalizer", Choice("preset", "", m.presets.list, s.preset),
        when {
            s.advanced -> s.advancedBands.let { Bands("gains:8", it.map { b -> b.frequency.roundToInt() }, it.map { b -> b.gain.roundToInt() }, -Band.LIMIT, Band.LIMIT) }
            s.preset == m.presets.custom && s.bands.size == 3 -> Bands("gains", listOf(140, 980, m.treble), s.bands.let { (middle, treble, bass) -> listOf(bass, middle, treble).map { it.gain.roundToInt() } }, -Band.LIMIT, Band.LIMIT)
            else -> null
        },
    )
    s.answers[Nt.BASS]?.takeIf { m.bass.isNotEmpty() && it.size >= 2 }?.let { d ->
        val names = if (m.bass.size == 3) listOf("Low", "Mid", "High") else m.bass.indices.map { "${it + 1}" }
        val on = d.u(0) == 1
        sections += Section(Page.SOUND, "Extra bass", Toggle("bass", "On", on), Choice("bass:level", "Strength", m.bass.zip(names) { v, name -> Option(v, name) }, d.u(1)).takeIf { on })
    }
    val simple = SIMPLE.filter { it.has(m) }.mapNotNull { x ->
        val value = s.answers[x.read]?.let(x.value) ?: return@mapNotNull null
        val options = x.options(m)
        if (options == null && value !in 0..1) null else x to if (options == null) Toggle(x.id, x.title, value == 1) else Choice(x.id, x.title, options, value)
    }
    for ((place, list) in simple.groupBy { (x, _) -> x.page to x.card }) {
        val hosts = Hosts("hosts", s.hosts.map { h -> Hosts.Host(h.key, h.name, h.connected, listOfNotNull(if (h.isPhone) null else if (h.connected) HostAction.DISCONNECT else HostAction.CONNECT)) })
        val controls = list.map { it.second } + listOfNotNull(hosts.takeIf { list.any { (x, _) -> x.id == "two" } && s.hosts.isNotEmpty() })
        sections += Section(place.first, place.second, controls)
    }
    sections += buttons(s)
    if (Extra.FIT in m.extras) sections += Section(
        Page.DEVICE, "Ear-fit test", Note("Put both earbuds in and sit somewhere quiet. They play a short sound and check how well each tip seals.", dim = true),
        s.fit?.let { Note("Left: ${seal(it.first)}\nRight: ${seal(it.second)}") }, Action("fit", if (s.fit == null) "Start test" else "Run again"),
    )
    val firmware = s.answers[Nt.FIRMWARE]?.toString(Charsets.US_ASCII)?.filter { it.isLetterOrDigit() || it in ".-_" }?.take(40)?.ifEmpty { null }
    sections += Section(Page.DEVICE, "About this headset", Note(m.name.ifEmpty { "A model Aerobuds does not know yet, so it shows only what all of them share." }), firmware?.let { Note("Firmware $it") })
    return Snapshot(
        battery(s.answers[Nt.BATTERY] ?: ByteArray(0)), null, sections, if (m.ringsTogether) Ring.ONE else Ring.EACH, ownEqualizer = m.presets != null && s.preset != null,
    )
}

private fun seal(result: Int) = when (result) { 0 -> "good seal"; 1 -> "adjust the earbud or try another tip size"; else -> "not measured. Is it in your ear?" }

/** How many parts, then for each its number and its level. The top bit says that it charges. */
private fun battery(d: ByteArray): List<Cell> {
    val parts = mapOf(6 to Part.SINGLE, 2 to Part.LEFT, 3 to Part.RIGHT, 4 to Part.CASE)
    val cells = (1..d.size - 2 step 2).take(if (d.isEmpty()) 0 else d.u(0)).mapNotNull { at -> parts[d.u(at)]?.let { Cell(it, d.u(at + 1) and 0x7F, d.u(at + 1) and 0x80 != 0) } }
    return cells.filter { it.percent <= 100 }.sortedBy { it.part }
}

/** Device, button, gesture and action of each entry in the headset's list. */
private fun entries(s: NothingState): List<List<Int>> = s.answers[Nt.BUTTONS]?.takeIf { it.isNotEmpty() }?.let { d -> (1..d.size - 4 step 4).take(d.u(0)).map { at -> List(4) { d.u(at + it) } } }.orEmpty()

private fun buttons(s: NothingState): List<Section> {
    val now = entries(s).associate { it.take(3) to it[3] }
    return s.model.slots.mapNotNull { slot -> now[listOf(slot.device, slot.button, slot.gesture)]?.let { slot to it } }.groupBy { it.first.title }.map { (title, slots) ->
        Section(Page.CONTROLS, title, slots.map { (slot, action) ->
            // What it does now is always among the choices, also when the maker's app set something that is not offered here.
            val offered = slot.actions + listOfNotNull(action.takeIf { it !in slot.actions })
            val side = when (slot.device) { 2 -> if (slots.size > 1) "Left" else ""; 3 -> "Right"; else -> "" }
            Choice("button ${slot.device} ${slot.button} ${slot.gesture}", side, offered.map { Option(it, NothingModel.ACTIONS[it] ?: "Set by the maker’s app") }, action)
        })
    }
}

/** The commands that change [id] to [values], in order; null if there is no such setting. */
internal fun changes(s: NothingState, id: String, values: List<Int>): List<Nt.Message>? {
    val m = s.model
    val value = values[0]
    fun one(command: Int, vararg data: Int) = listOf(Nt.Message(command, bytes(*data)))
    return when (id) {
        "noise" -> one(Nt.SET_NOISE, 1, if (value == CANCELLING) s.strength?.takeIf { it in m.strengths || m.strengths.size == 1 } ?: m.strengths[0] else value, 0)
        "strength" -> one(Nt.SET_NOISE, 1, value, 0)
        "preset" -> when {
            m.presets!!.listening -> one(Nt.SET_LISTENING, value, 0)
            !m.presets.advanced -> one(Nt.SET_PRESET, value, 0)
            value == NothingState.ADVANCED_PRESET -> one(Nt.SET_ADVANCED, 1, 0)
            else -> one(Nt.SET_ADVANCED, 0, 0) + one(Nt.SET_PRESET, value, 0)
        }
        "gains" -> listOf(Nt.Message(Nt.SET_GAINS, threeBands(m, values)))
        "gains:8" -> listOf(Nt.Message(Nt.SET_ADVANCED_GAINS, bytes(0) + Band.write(s.advancedBands.zip(values) { b, gain -> Band(Band.MIDDLE, gain.toFloat(), b.frequency, b.width) })))
        "bass", "bass:level" -> {
            val level = s.answers[Nt.BASS]?.getOrNull(1)?.toInt()?.takeIf { it in m.bass } ?: m.bass.first()
            if (id == "bass") one(Nt.SET_BASS, value, level) else one(Nt.SET_BASS, 1, value)
        }
        else -> if (id.startsWith("button ")) id.split(' ').drop(1).map { it.toInt() }.let { (device, button, gesture) -> one(Nt.SET_BUTTON, 1, device, button, gesture, value) }
        else SIMPLE.firstOrNull { it.id == id }?.let { listOf(Nt.Message(it.write, it.message(value))) }
    }
}

/** What has to be asked again to see whether [id] changed. */
internal fun questions(m: NothingModel, id: String): List<Int> = when {
    id == "noise" || id == "strength" -> listOf(Nt.NOISE)
    id == "preset" || id.startsWith("gains") -> sound(m)
    id.startsWith("bass") -> listOf(Nt.BASS)
    id.startsWith("button ") -> listOf(Nt.BUTTONS)
    else -> SIMPLE.filter { it.id == id }.map { it.read }
}

private fun sound(m: NothingModel): List<Int> = listOfNotNull(
    if (m.presets == null) null else if (m.presets.listening) Nt.LISTENING else Nt.PRESET,
    Nt.GAINS.takeIf { m.presets?.custom != null }, Nt.ADVANCED.takeIf { m.presets?.advanced == true }, Nt.ADVANCED_GAINS.takeIf { m.presets?.advanced == true },
)

/** Everything a model can be asked, the most important first. */
internal fun questions(m: NothingModel): List<Int> =
    listOf(Nt.BATTERY) + listOfNotNull(Nt.NOISE.takeIf { m.strengths.isNotEmpty() }) + sound(m) + listOfNotNull(Nt.BASS.takeIf { m.bass.isNotEmpty() }, Nt.BUTTONS.takeIf { m.slots.isNotEmpty() }) +
        SIMPLE.filter { it.has(m) }.map { it.read } + Nt.FIRMWARE
