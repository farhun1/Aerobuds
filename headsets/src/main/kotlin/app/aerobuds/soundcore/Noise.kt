package app.aerobuds.soundcore

import app.aerobuds.headset.*

// Noise control. Every model packs it differently, but the first byte is always the mode.

private const val CANCELLING = 0
private const val TRANSPARENCY = 1
private const val OFF = 2
private const val AIRPLANE = 3

internal fun look(mode: Int) = when (mode) {
    CANCELLING, AIRPLANE -> Look.CANCELLING
    TRANSPARENCY -> Look.TRANSPARENCY
    OFF -> Look.OFF
    else -> Look.UNKNOWN
}

private val ALL = arrayOf(OFF to "Off", TRANSPARENCY to "Transparency", CANCELLING to "Noise cancelling")
private fun modes(vararg modes: Pair<Int, String> = ALL) = pick("", *modes, style = Choice.Style.BAR)

private fun Item.cancelling(kind: Int? = null) = only { it.u(0) == CANCELLING && (kind == null || it.u(3) == kind) }
private fun Item.transparency() = only { it.u(0) == TRANSPARENCY }

private fun noise(field: String, size: Int, vararg items: Item, tidy: (ByteArray) -> Unit = {}) =
    Group(field, size, Page.NOISE, "Noise control", 0x0681, *items) { _, new -> Message(0x0681, new.copyOf().also(tidy)) }

// The four-byte form: mode, scene, kind of transparency, own strength.
private val scene = pick("Tuned for", 0 to "Transport", 1 to "Outdoors", 2 to "Indoors", at = 1).cancelling()
private val voices = pick("Transparency", 0 to "Everything", 1 to "Voices", at = 2).transparency()

// The newer form: mode, own strength and adaptive strength, kind of transparency, kind of cancelling, wind.
private const val MANUAL = 0
private const val ADAPTIVE = 1
private const val SCENES = 2
private val adaptive = pick("Strength", ADAPTIVE to "Adaptive", MANUAL to "Manual", at = 3).cancelling()
private val adaptiveOrScene = pick("Strength", ADAPTIVE to "Adaptive", MANUAL to "Manual", SCENES to "By place", at = 3).cancelling()
private fun strength(range: IntRange) = slide("Manual strength", range, at = 1, mask = 0xF0).cancelling(MANUAL)
private val three = pick("Manual strength", 1 to "Weak", 2 to "Medium", 3 to "Strong", at = 1, mask = 0xF0).cancelling(MANUAL)
private val wind = switch("Reduce wind noise", at = 4, mask = 1).only { it.u(0) != OFF }
private val openness = slide("Transparency level", 1..5, at = 5).transparency()
private fun place(vararg places: Pair<Int, String>) = pick("Place", *places, at = 6).cancelling(SCENES)
private val places = place(0 to "Transport", 1 to "Outdoors", 2 to "Indoors")

/** This byte repeats the mode. */
private val repeatMode = { b: ByteArray -> b[2] = b[0] }

internal val NOISE_GROUPS = listOf(
    noise("noise:modes", 4, modes()),
    noise("noise:scenes", 4, modes(), scene),
    noise("noise:transparency", 4, modes(OFF to "Off", TRANSPARENCY to "Transparency")),
    noise("noise:scenes+voices", 4, modes(), scene, voices),
    noise(
        "noise:own", 4, modes(),
        pick("Tuned for", 0 to "Transport", 1 to "Outdoors", 2 to "Indoors", 3 to "Own strength", at = 1).cancelling(),
        slide("Strength", 0..10, at = 3).only { it.u(0) == CANCELLING && it.u(1) == 3 },
        voices,
    ),
    noise("noise:one", 6, modes(), adaptive, strength(1..5), openness, wind, tidy = repeatMode),
    noise("noise:onepro", 6, modes(), adaptive, strength(1..5), openness, wind, tidy = { it[2] = 1 }),
    noise(
        "noise:q45", 6, modes(), adaptive, strength(1..5),
        pick("Transparency", 0 to "Talk mode", 1 to "Own level", at = 2).transparency(),
        openness.only { it.u(0) == TRANSPARENCY && it.u(2) == 1 }, wind,
    ),
    noise("noise:three", 6, modes(), adaptive, three, voices, wind),
    noise(
        "noise:liberty4nc", 7, modes(), adaptiveOrScene, strength(1..5), place(0 to "Plane", 1 to "Train", 2 to "Bus", 3 to "Car"),
        switch("React to the surroundings", at = 5).cancelling(ADAPTIVE), voices, wind,
    ),
    // It takes no strength. The other bytes are sent back in the range it accepts, without the note that there is wind.
    noise("noise:liberty4", 6, modes(), wind, tidy = {
        it[1] = (((it.u(1) shr 4).coerceIn(1, 6) shl 4) or (it.u(1) and 0x0F)).toByte()
        it[2] = it.u(2).coerceIn(0, 2).toByte()
        it[4] = (it.u(4) and 1).toByte()
    }),
    // One number for both strengths: 1 to 5 is cancelling from strong to weak, 6 is off, 7 to 11 is transparency.
    noise(
        "noise:liberty4pro", 4,
        Item({ it.u(0) }, { b, v ->
            b[0] = v.toByte()
            when (v) { CANCELLING -> b[1] = 5; OFF -> b[1] = 6; TRANSPARENCY -> b[1] = 7 }
        }, { id, v -> Choice(id, "", options(*ALL, AIRPLANE to "Aeroplane"), v, Choice.Style.BAR) }),
        Item({ 6 - it.u(1) }, { b, v -> b[1] = (6 - v).toByte() }, { id, v -> if (v in 1..5) Level(id, "Strength", v, 1..5) else null }).cancelling(),
        Item({ it.u(1) - 6 }, { b, v -> b[1] = (v + 6).toByte() }, { id, v -> if (v in 1..5) Level(id, "Transparency level", v, 1..5) else null }).transparency(),
        pick("Adjust to the cabin pressure", 1 to "Automatically", 0 to "By hand", at = 2).only { it.u(0) == AIRPLANE },
        switch("Reduce wind noise", at = 3).only { it.u(0) != OFF },
    ),
    noise("noise:places", 7, modes(), adaptiveOrScene, strength(1..5), places, voices, wind),
    noise("noise:liberty5", 7, modes(), adaptiveOrScene, strength(1..5), place(0 to "Plane", 3 to "Car"), voices, wind),
    noise(
        "noise:p30i", 7, modes(), adaptiveOrScene, strength(1..5), places,
        slide("Adaptive strength", 0..10, at = 5).cancelling(ADAPTIVE), wind, tidy = repeatMode,
    ),
    noise(
        "noise:p31i", 8, modes(), adaptiveOrScene, strength(1..5), places,
        switch("Adapt all the time", at = 7).cancelling(ADAPTIVE), voices, wind,
    ),
    noise("noise:space2", 6, modes(), slide("Strength", 1..5, at = 1, mask = 0xF0).cancelling()),
)
