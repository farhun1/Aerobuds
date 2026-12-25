package app.aerobuds.soundcore

// The equalizer presets. The number is what the headset calls it, the gains are in tenths of a dB.

private fun presets(text: String) = text.trimIndent().lines().map { line ->
    val (id, name, gains) = line.split('|').map { it.trim() }
    Preset(id.toInt(), name, gains.split(' ').map { it.toInt() }.let { g -> List(8) { g.getOrElse(it) { 0 } } })
}

private fun List<Preset>.with(text: String): List<Preset> {
    val other = presets(text).associateBy { it.id }
    return map { other[it.id] ?: it } + other.values.filter { o -> none { it.id == o.id } }
}

private val SIGNATURE = Preset(0, "soundcore Signature", List(8) { 0 })
private const val LOUDER = "20 30 40 50 60 60 50 40"

internal val STANDARD = listOf(SIGNATURE) + presets(
    """
    1 | Acoustic | 40 10 20 20 40 40 40 20
    2 | Bass booster | 40 30 10
    3 | Bass reducer | -40 -30 -10
    4 | Classical | 30 30 -20 -20 0 20 30 40
    5 | Podcast | -30 20 40 40 30 20 0 -20
    6 | Dance | 20 -30 -10 10 20 20 10 -30
    7 | Deep | 20 10 30 30 20 -20 -40 -50
    8 | Electronic | 30 20 -20 20 10 20 30 30
    9 | Flat | -20 -20 -10 0 0 0 -20 -20
    10 | Hip-hop | 20 30 -10 -10 20 -10 20 30
    11 | Jazz | 20 20 -20 -20 0 20 30 40
    12 | Latin | 0 0 -20 -20 -20 0 30 50
    13 | Lounge | -10 20 40 30 0 -20 20 10
    14 | Piano | 0 30 30 20 40 50 30 40
    15 | Pop | -10 10 30 30 10 -10 -20 -30
    16 | R&B | 60 20 -20 -20 20 30 30 40
    17 | Rock | 30 20 -10 -10 10 30 30 30
    18 | Small speakers | 40 30 10 0 -20 -30 -40 -40
    19 | Spoken word | -30 -20 10 20 20 10 0 -30
    20 | Treble booster | -20 -20 -20 -10 10 20 20 40
    21 | Treble reducer | 0 0 0 -20 -30 -40 -40 -60
    """,
)

private const val OTHER_ROCK = "17 | Rock | 30 20 -10 -10 10 30 40 50"

/** Most newer models. */
internal val NEWER = STANDARD.with(OTHER_ROCK)

internal val SPACE_ONE = STANDARD.map { if (it.id == 2) Preset(0x7E7E, it.name, it.gains) else it }
internal val SPACE_Q45 = STANDARD.filter { it.id != 2 }
internal val OPEN_EAR = listOf(SIGNATURE)
internal val C50I = STANDARD.filter { it.id in setOf(0, 2, 4, 5, 20) } + Preset(30, "Volume booster", LOUDER.split(' ').map { it.toInt() })
internal val P2_MINI = NEWER.with("2 | Bass booster | 50 50 30 10 10 20 -10 -20")

internal val V20I = NEWER.filter { it.id != 3 }.with(
    """
    1 | Balanced | 53 -21 -9 -16 12 -39 -32 2
    20 | Treble booster | 0 0 -20 0 -10 -50 50 10
    30 | Volume booster | $LOUDER
    """,
)

internal val LIBERTY_3 = STANDARD.with(
    """
    1 | Acoustic | 30 -10 0 0 20 10 10 -10
    2 | Bass booster | 50 30 10 0 0 -10 -10 -10
    4 | Classical | 30 20 -30 -30 -10 0 10 20
    5 | Podcast | -40 10 30 0 -40 -40 -30 -60
    8 | Electronic | 30 10 -30 10 0 0 10 10
    11 | Jazz | 10 20 -20 -20 0 0 10 20
    12 | Latin | -10 0 -20 -20 -20 -20 10 30
    13 | Lounge | -20 20 40 30 0 -30 10 0
    14 | Piano | 0 0 0 -30 -10 -40 -30 -60
    16 | R&B | 40 0 -40 -40 0 0 0 10
    17 | Rock | 20 0 -30 -30 -10 0 10 20
    19 | Spoken word | -10 -20 10 20 -40 -30 -50 -60
    21 | Treble reducer | 0 0 0 -20 -30 -60 -40 -60
    """,
)
