package app.aerobuds.soundcore

import app.aerobuds.headset.*

/** How a model stores what its buttons do. In the layouts capital letters are the left earbud and small ones the right. */
internal class Buttons(
    private val switch: Switch,
    private val off: Off,
    /** The things a button can do, by its letter. */
    private val actions: (Char) -> List<Int>,
    /** Buttons whose action is one plain number instead of two half ones. */
    private val plain: String = "",
    /** These have no "off", whatever [off] says. */
    private val always: String = "",
) {
    /** What stands in front of the action: nothing, 0 or 1, or two half numbers like the action. */
    enum class Switch { NONE, ONE, HALVES }

    /** "Off" can be impossible, an action like any other, or the switch in front: for this side or for both. */
    enum class Off { NEVER, ACTION, BOTH_SIDES }

    private class Key(val letter: Char, val switchedOn: Int?, val action: Int) {
        val side get() = if (letter.isUpperCase()) 0 else 1
        val number get() = NUMBERS.getValue(letter.uppercaseChar())
        val other get() = if (letter.isUpperCase()) letter.lowercaseChar() else letter.uppercaseChar()
    }

    private fun keys(s: State): Map<Char, Key> {
        val size = if (switch == Switch.NONE) 1 else 2
        return s.finds(if (size == 2) "keys2:" else "keys:").flatMap { (letters, d) ->
            letters.mapIndexed { i, c -> Key(c, if (size == 2) d.u(i * size) else null, d.u(i * size + size - 1)) }
        }.associateBy { it.letter }
    }

    // One earbud alone uses the high half, both together the low one.
    private fun half(byte: Int, s: State) = if (s.both) byte and 0x0F else byte shr 4
    private fun withHalf(byte: Int, value: Int, s: State) = if (s.both) (byte and 0xF0) or value else (byte and 0x0F) or (value shl 4)

    private fun action(k: Key, s: State) = if (k.letter in plain) k.action else half(k.action, s)
    private fun isOn(k: Key, s: State) = when {
        switch == Switch.NONE || off == Off.ACTION -> action(k, s) != NOTHING
        switch == Switch.ONE -> k.switchedOn == 1
        else -> half(k.switchedOn!!, s) == 1
    }

    private fun canBeOff(letter: Char) = off != Off.NEVER && letter !in always

    fun sections(s: State): List<Section> = keys(s).values.groupBy { it.letter.uppercaseChar() }.toSortedMap(compareBy { ORDER.indexOf(it) }).map { (letter, both) ->
        Section(Page.CONTROLS, TITLES.getValue(letter), both.sortedBy { it.side }.map { k ->
            val offered = actions(letter) + listOfNotNull(NOTHING.takeIf { canBeOff(k.letter) })
            Choice("key ${k.letter}", if (k.side == 0) "Left" else "Right", offered.map { Option(it, ACTIONS.getValue(it)) }, if (isOn(k, s)) action(k, s) else NOTHING)
        })
    }

    fun change(s: State, letter: Char, value: Int): List<Message> {
        val keys = keys(s)
        val key = keys[letter] ?: return emptyList()
        if (value == NOTHING && !canBeOff(letter)) return emptyList()
        val out = set(key, value, s).toMutableList()
        val other = keys[key.other]
        // The two sides go on and off together.
        if (off == Off.BOTH_SIDES && canBeOff(letter) && other != null) {
            if (value == NOTHING) out += set(other, NOTHING, s)
            else if (!isOn(other, s)) out += set(other, action(other, s).takeIf { it != NOTHING } ?: value, s)
        }
        return out
    }

    private fun set(k: Key, value: Int, s: State): List<Message> {
        val turnOff = value == NOTHING && off == Off.BOTH_SIDES
        val action = when { turnOff -> k.action; k.letter in plain -> value; else -> withHalf(k.action, value, s) }
        val on = if (turnOff) 0 else 1
        val switchedOn = k.switchedOn?.let { if (switch == Switch.ONE) on else withHalf(it, on, s) }
        return listOfNotNull(
            Message(0x0481, bytes(k.side, k.number, action)).takeIf { action != k.action },
            switchedOn?.takeIf { it != k.switchedOn }?.let { Message(0x0483, bytes(k.side, k.number, it)) },
        )
    }

    companion object {
        const val NOTHING = 15
        private const val ORDER = "SDTLUV"
        private val NUMBERS = mapOf('S' to 2, 'D' to 0, 'T' to 5, 'L' to 1, 'U' to 6, 'V' to 7)
        private val TITLES = mapOf('S' to "Single tap", 'D' to "Double tap", 'T' to "Triple tap", 'L' to "Press and hold", 'U' to "Slide up", 'V' to "Slide down")
        private val ACTIONS = mapOf(
            6 to "Play / pause", 3 to "Next", 2 to "Previous", 0 to "Volume up", 1 to "Volume down", 4 to "Noise control", 5 to "Voice assistant",
            8 to "Noise cancelling", 9 to "Game mode", 13 to "Change mode", 14 to "Lights", NOTHING to "Off",
        )

        private val MUSIC = listOf(6, 3, 2, 0, 1)
        private val NO_NOISE = MUSIC + 5
        private val ALL = MUSIC + listOf(4, 5)

        /** What the older earbuds share: the actions for a single tap can be switched off, the others not. */
        private fun older(off: Off, actions: List<Int> = ALL) = Buttons(Switch.ONE, off, { actions }, plain = "Ss", always = "DdLl")
        private fun simple(actions: (Char) -> List<Int>) = Buttons(Switch.NONE, Off.ACTION, actions)

        val OLDER = older(Off.BOTH_SIDES)
        val OLDER_NO_NOISE = older(Off.BOTH_SIDES, NO_NOISE)
        val OLDER_FIXED = older(Off.NEVER)
        val OLDER_FIXED_NO_NOISE = older(Off.NEVER, NO_NOISE)
        val LIBERTY_2 = Buttons(Switch.NONE, Off.NEVER, { listOf(3, 2, 0, 1, 5) }, plain = "DdLl")
        val SPACE_A40 = Buttons(Switch.HALVES, Off.BOTH_SIDES, { if (it == 'S') MUSIC else ALL + 9 })
        val LIBERTY_3 = Buttons(Switch.HALVES, Off.BOTH_SIDES, { ALL })
        val P2_MINI = Buttons(Switch.ONE, Off.ACTION, { NO_NOISE }, plain = "Ss")
        val P20I = Buttons(Switch.ONE, Off.ACTION, { NO_NOISE })
        val LIBERTY_4 = Buttons(Switch.HALVES, Off.ACTION, { ALL })
        val NEWEST = simple { if (it == 'U') listOf(0) else if (it == 'V') listOf(1) else ALL }
        val NEWEST_NO_NOISE = simple { NO_NOISE }
        val SMALL_SINGLE = simple { if (it == 'S') MUSIC else ALL }
        val V20I = simple { if (it == 'S') MUSIC else NO_NOISE + 14 }
        val C50I = simple { when (it) { 'S' -> NO_NOISE; 'L' -> listOf(0, 1, 5); else -> listOf(6, 3, 2, 5) } }
        val A30 = simple { MUSIC + listOf(8, 13) }
    }
}

/** What the C30i does with its buttons during a call. */
internal object CallButtons {
    private val OPTIONS = options(1 to "Answer or hang up", 0 to "Decline", Buttons.NOTHING to "Off")

    fun sections(s: State): List<Section> = s.finds("calls:").map { (letters, d) ->
        Section(Page.CONTROLS, "During a call", letters.mapIndexed { i, c ->
            val title = (if (c.isUpperCase()) "Left" else "Right") + if (c.uppercaseChar() == 'D') ", double tap" else ", press and hold"
            Choice("call $c", title, OPTIONS, d.u(i))
        })
    }

    fun change(letter: Char, value: Int) = Message(0x0487, bytes(if (letter.isUpperCase()) 0 else 1, if (letter.uppercaseChar() == 'D') 0 else 1, value))
}
