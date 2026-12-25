package app.aerobuds.honor

import app.aerobuds.headset.*

// The settings page of HONOR earbuds: which card holds what.

/** A setting the X10 Pro keeps under two numbers. */
internal class Property(val group: Int, val index: Int, val page: Page, val card: String, val title: String, val options: List<Option>?) {
    val key get() = group to index
    /** [options] is null for a switch. */
    fun control(value: Int): Setting = if (options == null) Toggle(id, title, value == 1) else Choice(id, title, options, value)
    val id get() = "property $group $index"
}

private fun taps(off: Int) = options(0 to "Play / pause", 1 to "Next", 2 to "Previous", 3 to "Voice assistant", off to "Off")
private val HOLD = options(0 to "Noise control", 1 to "Voice assistant", 2 to "Off")
internal val AWARENESS = Property(3, 6, Page.NOISE, "", "Transparency", options(0 to "Normal", 1 to "Voices louder"))

/** Triple tap can also hold 4, a recording feature that needs HONOR's own app, so it is not offered. */
internal val PROPERTIES = listOf(
    Property(3, 5, Page.SOUND, "Sound", "", options(0 to "Default", 1 to "Bass", 2 to "Voices", 3 to "Treble")),
    AWARENESS,
    Property(6, 0, Page.SOUND, "", "Spatial audio", null),
    Property(6, 1, Page.CONTROLS, "", "Pause when taken out", null),
    Property(4, 2, Page.CONTROLS, "Double tap", "Left", taps(4)),
    Property(4, 3, Page.CONTROLS, "Double tap", "Right", taps(4)),
    Property(4, 5, Page.CONTROLS, "Triple tap", "Left", taps(5)),
    Property(4, 6, Page.CONTROLS, "Triple tap", "Right", taps(5)),
    Property(5, 1, Page.CONTROLS, "Press and hold", "Left", HOLD),
    Property(5, 2, Page.CONTROLS, "Press and hold", "Right", HOLD),
    Property(4, 0, Page.CONTROLS, "During a call", "Double tap", options(0 to "Answer or hang up", 1 to "Off")),
    Property(5, 0, Page.CONTROLS, "During a call", "Press and hold", options(0 to "Decline", 1 to "Off")),
)

private val CYCLES = options(
    2 to "Off, Noise cancelling, Transparency", 1 to "Off, Noise cancelling", 4 to "Off, Transparency", 3 to "Noise cancelling, Transparency",
)

data class HonorState(
    val battery: List<Cell> = emptyList(),
    val model: String? = null,
    val firmware: String? = null,
    val mode: Int? = null,
    val level: Int? = null,
    /** Left, right. */
    val worn: Pair<Boolean, Boolean>? = null,
    val properties: Map<Pair<Int, Int>, Int> = emptyMap(),
    val cycle: Int? = null,
    val twoDevices: Boolean? = null,
    /** Null when the earbuds do not list them. */
    val hosts: List<HonorHost>? = null,
    val ownHost: String? = null,
)

/** [id] is a number the earbuds made up. */
data class HonorHost(val id: String, val name: String, val connected: Boolean)

internal const val OFF = 0
internal const val CANCELLING = 1
internal const val TRANSPARENCY = 2

internal fun honorSnapshot(s: HonorState, model: HonorModel): Snapshot {
    val sections = mutableListOf<Section>()
    if (s.mode != null) sections += Section(
        Page.NOISE, "Noise control",
        Picture(when (s.mode) { OFF -> Look.OFF; CANCELLING -> Look.CANCELLING; TRANSPARENCY -> Look.TRANSPARENCY; else -> Look.UNKNOWN }),
        Choice("mode", "", options(OFF to "Off", TRANSPARENCY to "Transparency", CANCELLING to "Noise cancelling"), s.mode, Choice.Style.BAR),
        Choice("level", "Strength", model.levels, s.level).takeIf { s.mode == CANCELLING && model.levels.isNotEmpty() },
        s.properties[AWARENESS.key]?.takeIf { s.mode == TRANSPARENCY }?.let { AWARENESS.control(it) },
    )
    val known = PROPERTIES.filter { it !== AWARENESS && it.key in s.properties }
    for ((card, list) in known.groupBy { it.page to it.card }) {
        sections += Section(card.first, card.second.ifEmpty { null }, list.map { it.control(s.properties.getValue(it.key)) })
    }
    if (s.cycle != null) sections += Section(
        Page.CONTROLS, "Noise control button", Note("Modes that press and hold steps through.", dim = true),
        Choice("cycle", "", CYCLES, s.cycle, Choice.Style.LIST),
    )
    if (s.twoDevices != null || s.hosts != null) sections += Section(
        Page.DEVICE, "Two devices", s.twoDevices?.let { Toggle("two", "Connect two devices", it) },
        s.hosts?.let { list -> Hosts("hosts", list.map { Hosts.Host(it.id.hashCode(), it.name, it.connected, actions(s, it)) }) },
    )
    if (s.model != null || s.firmware != null) sections += Section(
        Page.DEVICE, "About these earbuds", s.model?.let { Note("Model $it") }, s.firmware?.let { Note("Firmware $it") },
    )
    val worn = s.worn?.let { (left, right) -> if (left && right) "Both in your ears" else if (left || right) "One in your ear" else "Not in your ears" }
    return Snapshot(s.battery, worn, sections, if (model.rings) Ring.EACH else Ring.NONE)
}

/** Nothing may be done while it is unclear which entry is this phone, or to this phone itself. */
internal fun actions(s: HonorState, host: HonorHost): List<HostAction> {
    val sure = s.hosts.orEmpty().any { it.id == s.ownHost && it.connected }
    if (!sure || host.id == s.ownHost) return emptyList()
    return listOfNotNull(HostAction.DISCONNECT.takeIf { host.connected }, HostAction.FORGET)
}
