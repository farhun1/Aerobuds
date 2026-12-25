package app.aerobuds.apple

import app.aerobuds.headset.*

// The settings page of AirPods: which card holds what, and what a tap on it sends.

private val SOUND_SWITCHES = listOf(Aap.Switch.CONVERSATION, Aap.Switch.PERSONAL_VOLUME, Aap.Switch.ONE_BUD)
private val CONTROL_SWITCHES = listOf(Aap.Switch.VOLUME_SWIPE, Aap.Switch.EAR_DETECTION)

private val CONTROL_CHOICES = listOf(
    Triple(Aap.PRESS_SPEED, "Press speed", options(0 to "Default", 1 to "Slower", 2 to "Slowest")),
    Triple(Aap.HOLD_DURATION, "Press and hold time", options(0 to "Default", 1 to "Shorter", 2 to "Shortest")),
    Triple(Aap.SWIPE_LENGTH, "Wait between volume swipes", options(0 to "Default", 1 to "Longer", 2 to "Longest")),
    Triple(Aap.CROWN, "Digital Crown direction", options(2 to "Default", 1 to "Reversed")),
    Triple(Aap.MICROPHONE, "Microphone", options(0 to "Automatic", 2 to "Always left", 1 to "Always right")),
)
private val HOLD_ACTIONS = options(1 to "Noise control", 5 to "Voice assistant")

internal fun airSnapshot(s: AirState): Snapshot {
    fun switches(page: Page, list: List<Aap.Switch>) =
        list.mapNotNull { w -> s.switch(w.id)?.let { Toggle("switch ${w.id}", w.label, it) } }.takeIf { it.isNotEmpty() }?.let { Section(page, null, it) }
    val sections = listOfNotNull(
        s.takeIf { it.hasModes }?.let(::noise),
        switches(Page.SOUND, SOUND_SWITCHES),
        Section(
            Page.SOUND, null,
            Note("Conversation awareness turns the AirPods to Transparency when you talk. The music is not turned down on Android.", dim = true),
        ).takeIf { Aap.Switch.CONVERSATION.id in s.settings },
        s.equalizer?.let(::equalizer),
        switches(Page.CONTROLS, CONTROL_SWITCHES),
        s.settings[Aap.HOLD_ACTION]?.let { (right, left) ->
            Section(Page.CONTROLS, "Press and hold", Choice("hold left", "Left", HOLD_ACTIONS, left), Choice("hold right", "Right", HOLD_ACTIONS, right))
        },
        s.value(Aap.MODE_CYCLE)?.let { mask ->
            Section(
                Page.CONTROLS, "Press and hold steps through", Note("Choose at least two.", dim = true),
                Steps("cycle", s.modes.map { Option(it.bit, it.label) }, mask, least = 2),
            )
        },
    ) + CONTROL_CHOICES.mapNotNull { (id, title, values) -> s.value(id)?.let { Section(Page.CONTROLS, title, Choice("choice $id", "", values, it)) } } + listOfNotNull(
        s.settings[Aap.CALLS]?.let { (_, value) ->
            Section(
                Page.CONTROLS, "Buttons during a call",
                Choice("calls", "", options(3 to "Press once to mute, twice to hang up", 2 to "Press once to hang up, twice to mute"), value, Choice.Style.LIST),
            )
        },
        switches(Page.DEVICE, listOf(Aap.Switch.CHARGE_LIMIT)),
        s.value(Aap.CHIME_VOLUME)?.let {
            Section(Page.DEVICE, "Tone volume", Note("How loud the AirPods’ own beeps are.", dim = true), Level("chime", "Volume", it, 15..100))
        },
        s.info?.let { info ->
            Section(
                Page.DEVICE, "About these AirPods",
                info.model?.let { Note(listOfNotNull(Aap.modelName(it), it).joinToString(" · ")) }, info.firmware?.let { Note("Firmware $it") },
            )
        },
    )
    return Snapshot(s.battery.orEmpty(), s.worn?.let { wornText(it, single = s.battery.orEmpty().any { c -> c.part == Part.SINGLE }) }, sections)
}

private fun noise(s: AirState): Section {
    val look = when (s.mode) {
        null -> Look.UNKNOWN
        Aap.Mode.OFF -> Look.OFF
        Aap.Mode.TRANSPARENCY -> Look.TRANSPARENCY
        Aap.Mode.ADAPTIVE, Aap.Mode.CANCELLING -> Look.CANCELLING
    }
    return Section(
        Page.NOISE, "Noise control", Picture(look),
        Choice("mode", "", s.modes.map { Option(it.wire, it.label) }, s.value(Aap.MODE), Choice.Style.BAR),
        // The AirPods count the other way round: 0 blocks the most.
        s.value(Aap.ADAPTIVE_LEVEL)?.takeIf { s.mode == Aap.Mode.ADAPTIVE }?.let { Level("adaptive", "Adaptive strength", 100 - it.coerceIn(0, 100), 0..100) },
        s.allowOff?.let { Toggle("switch ${Aap.ALLOW_OFF}", "Allow Off", it) },
    )
}

private fun equalizer(e: Aap.Equalizer): Section {
    val bands = if (!e.on) emptyList() else listOf(
        Note("50 leaves a band as it is.", dim = true),
        Level("eq low", "Bass", e.low, 0..100), Level("eq mid", "Middle", e.mid, 0..100), Level("eq high", "Treble", e.high, 0..100),
    )
    return Section(Page.SOUND, "AirPods equalizer", listOf(Toggle("eq on", "Custom sound", e.on)) + bands)
}

internal fun wornText(worn: Pair<Aap.Place, Aap.Place>, single: Boolean): String {
    val inEar = listOf(worn.first, worn.second).count { it == Aap.Place.EAR }
    return when {
        single -> if (inEar > 0) "On your head" else "Not worn"
        inEar == 2 -> "Both in your ears"
        inEar == 1 -> "One in your ear"
        worn.first == Aap.Place.CASE && worn.second == Aap.Place.CASE -> "In the case"
        else -> "Not in your ears"
    }
}

internal fun AirHeadset.airChange(id: String, values: List<Int>): String? {
    val v = values.first()
    val number = id.substringAfter(' ').toIntOrNull()
    val eq = state.equalizer
    val hold = state.settings[Aap.HOLD_ACTION]
    return when {
        id == "mode" -> setMode(Aap.Mode.entries.first { it.wire == v })
        id == "adaptive" -> write(Aap.ADAPTIVE_LEVEL, 100 - v)
        id == "cycle" -> write(Aap.MODE_CYCLE, v)
        id == "chime" -> write(Aap.CHIME_VOLUME, v)
        // The first value only marks the format; 0x20 is the one the AirPods accept.
        id == "calls" -> write(Aap.CALLS, 0x20, v)
        id == "hold left" && hold != null -> write(Aap.HOLD_ACTION, hold.first, v)
        id == "hold right" && hold != null -> write(Aap.HOLD_ACTION, v, hold.second)
        id == "eq on" && eq != null -> setEqualizer(eq.copy(on = v == 1))
        id == "eq low" && eq != null -> setEqualizer(eq.copy(low = v))
        id == "eq mid" && eq != null -> setEqualizer(eq.copy(mid = v))
        id == "eq high" && eq != null -> setEqualizer(eq.copy(high = v))
        id.startsWith("switch") && number != null -> setSwitch(number, v == 1)
        id.startsWith("choice") && number != null -> write(number, v)
        else -> "The AirPods do not have this setting"
    }
}
