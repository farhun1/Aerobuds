package app.aerobuds.headset

/**
 * Everything one headset shows and offers right now. Each brand builds it from what the headset reported, and one
 * screen draws it. A setting the headset did not report is simply not in here.
 */
data class Snapshot(
    val battery: List<Cell> = emptyList(),
    /** One line under the batteries, for example whether the earbuds are worn. */
    val note: String? = null,
    val sections: List<Section> = emptyList(),
    val ring: Ring = Ring.NONE,
    /** The headset has a real equalizer of its own, so the phone's is offered only if it is already on. */
    val ownEqualizer: Boolean = false,
)

enum class Part(val label: String) { SINGLE("Battery"), LEFT("Left"), RIGHT("Right"), CASE("Case") }

data class Cell(val part: Part, val percent: Int, val charging: Boolean)

/** How a headset can be made to play a sound: not at all, as a whole, or each earbud on its own. */
enum class Ring { NONE, ONE, EACH }

/** Where a section appears. Noise control is always on top; the others are tabs. */
enum class Page(val label: String) { NOISE("Noise control"), SOUND("Sound"), CONTROLS("Controls"), DEVICE("Device") }

/** A card with a title. Without a title its switches are drawn as tiles. */
data class Section(val page: Page, val title: String?, val controls: List<Control>) {
    constructor(page: Page, title: String?, vararg controls: Control?) : this(page, title, controls.filterNotNull())
}

/** The picture above the noise control buttons. */
enum class Look { UNKNOWN, OFF, TRANSPARENCY, CANCELLING }

sealed interface Control

/** A control that can be changed with [Headset.set] under its [id]. */
sealed interface Setting : Control {
    val id: String
    val title: String
}

/** Plain text; [dim] for explanations. */
data class Note(val text: String, val dim: Boolean = false) : Control
data class Picture(val look: Look) : Control

/** Sends 1 or 0. */
data class Toggle(override val id: String, override val title: String, val on: Boolean) : Setting

/** Sends the picked value. An empty title means the card's title says it all. */
data class Choice(
    override val id: String,
    override val title: String,
    val options: List<Option>,
    /** Null, or a value that is not among [options], leaves every option unselected. */
    val value: Int?,
    val style: Style = Style.PILLS,
) : Setting {
    enum class Style { PILLS, LIST, BAR }
}

data class Option(val value: Int, val label: String)

fun options(vararg labels: Pair<Int, String>) = labels.map { Option(it.first, it.second) }

/** A slider. Sends its value. */
data class Level(
    override val id: String, override val title: String, val value: Int, val range: IntRange, val step: Int = 1, val unit: String = "",
) : Setting

/** A button that starts something. Sends 1. */
data class Action(override val id: String, override val title: String) : Setting

/** Several switches in one number. Sends the new number; at least [least] of them stay on. */
data class Steps(override val id: String, val bits: List<Option>, val value: Int, val least: Int) : Setting {
    override val title get() = ""

    /** The number after switching [bit], or null if too few would stay on. */
    fun with(bit: Int, on: Boolean): Int? = (if (on) value or bit else value and bit.inv())
        .takeIf { new -> bits.count { new and it.value != 0 } >= least }
}

/** Equalizer sliders in dB. Sends every gain. */
data class Bands(override val id: String, val frequencies: List<Int>, val gains: List<Int>, val min: Int, val max: Int) : Setting {
    override val title get() = ""
}

/** The phones and computers the headset remembers. Sends the device's key and a [HostAction.wire]. */
data class Hosts(override val id: String, val devices: List<Host>) : Setting {
    override val title get() = ""

    data class Host(val key: Int, val name: String, val connected: Boolean, val actions: List<HostAction>)
}

enum class HostAction(val wire: Int, val label: String) { DISCONNECT(0, "Disconnect"), CONNECT(1, "Connect"), FORGET(2, "Forget") }

/** Whether the setting [id] has these [values] now. */
internal fun Snapshot.shows(id: String, values: List<Int>): Boolean {
    val setting = sections.flatMap { it.controls }.firstOrNull { it is Setting && it.id == id }
    return when (setting) {
        is Toggle -> setting.on == (values[0] == 1)
        is Choice -> setting.value == values[0]
        is Level -> setting.value == values[0]
        is Steps -> setting.value == values[0]
        is Bands -> setting.gains == values
        else -> false
    }
}
