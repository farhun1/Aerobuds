package app.aerobuds.nothing

import app.aerobuds.headset.Option
import app.aerobuds.headset.options

/** Which sound presets a model has, and how it numbers them. */
internal enum class Presets(
    val list: List<Option>,
    /** The preset with three sliders of its own, or null. */
    val custom: Int?,
    /** Newer CMF models keep the preset under another number. */
    val listening: Boolean = false,
    /** The preset with eight sliders is switched on by a command of its own. */
    val advanced: Boolean = false,
) {
    SIMPLE(NOTHING_PRESETS, null),
    CUSTOM(NOTHING_PRESETS + Option(5, "Custom"), 5),
    ADVANCED(NOTHING_PRESETS + Option(5, "Custom") + Option(6, "Advanced"), 5, advanced = true),
    HEADPHONE_PRO(NOTHING_PRESETS + Option(7, "More detail") + Option(5, "Custom") + Option(6, "Advanced"), 5, advanced = true),
    CMF(CMF_PRESETS, 6, listening = true),
    CMF_DIRAC(listOf(Option(0, "Dirac Opteo")) + CMF_PRESETS, 6, listening = true),
    CMF_2A(listOf(Option(7, "Dirac")) + CMF_PRESETS, 6, listening = true),
}

private val NOTHING_PRESETS get() = options(0 to "Balanced", 3 to "More bass", 2 to "More treble", 1 to "Voice")
private val CMF_PRESETS get() = options(3 to "Pop", 1 to "Rock", 2 to "Electronic", 5 to "Classical", 4 to "Voices", 6 to "Custom")

/** Things only some models have. A headset that has one still has to report it before it is shown. */
internal enum class Extra {
    WEAR, FIT, TWO_DEVICES, PERSONAL_NOISE, HEARING, PERSONAL_SOUND, LHDC, LDAC, MICROPHONE, LONG_BATTERY, LEAKAGE,
    /** Switching "two devices" makes it restart. */
    RESTARTS,
}

/** One thing that can be done to a button: [device] 2 is left, 3 right, 4 the case, 6 a headset in one piece. */
internal class Slot(val device: Int, val button: Int, val gesture: Int, val title: String, val actions: List<Int>)

internal class NothingModel(
    val name: String,
    /** What the headset calls itself, written as in hexadecimal: 0xB179 is a "B179". */
    val ids: Set<Int>,
    /** Strengths of noise cancelling: 1 high, 2 mid, 3 low, 4 adaptive. Empty if it has no noise control. */
    val strengths: List<Int>,
    val presets: Presets?,
    val bass: List<Int> = emptyList(),
    /** A bit for each kind of spatial audio; see [SPATIAL]. */
    val spatial: Int = 0,
    val extras: Set<Extra> = emptySet(),
    val slots: List<Slot> = emptyList(),
    val transparency: Boolean = true,
    /** Where the treble slider begins, in Hz. */
    val treble: Int = 3400,
    /** Two earbuds; else a headset in one piece. */
    val buds: Boolean = true,
    /** Its two earbuds can only ring together. */
    val ringsTogether: Boolean = !buds,
) {
    companion object {
        private val ALL = listOf(1, 2, 3, 4)
        private val FIVE = listOf(2, 4, 6, 8, 10)
        private val THREE = listOf(0, 5, 10)
        private const val FIXED = 2
        private const val HEAD_TRACKED = 1
        private const val CONCERT_THEATRE = 0x18

        // What a button can do. Actions that need a Nothing phone or another app of theirs are left out.
        private const val NONE = 1
        private const val PLAY = 2
        private const val BACK = 8
        private const val NEXT = 9
        private const val VOICE = 11
        private const val GAME = 17
        private const val UP = 18
        private const val DOWN = 19
        private const val ROTATE = 23
        private const val CAMERA = 24
        private const val SURROUND = 27
        private const val MIC = 29
        private const val EQUALIZER = 34
        private const val BASS = 35
        private const val TREBLE = 36
        private const val RECORD = 37

        /** All modes, or two of them. */
        private val NOISE = listOf(10, 22, 20, 21)
        private val SKIP = listOf(BACK, NEXT, VOICE)

        private fun both(vararg slots: Slot) = listOf(2, 3).flatMap { side -> slots.map { Slot(side, it.button, it.gesture, it.title, it.actions) } }
        private fun slot(gesture: Int, title: String, actions: List<Int>, device: Int = 2, button: Int = 1) = Slot(device, button, gesture, title, actions)

        private fun pressed(noise: List<Int>) = both(
            slot(2, "Double press", SKIP), slot(3, "Triple press", SKIP),
            slot(7, "Press and hold", noise + listOf(UP, DOWN, VOICE)), slot(9, "Double press and hold", noise + listOf(UP, DOWN, VOICE, NONE)),
        )
        private val STEM = pressed(NOISE)
        private val STEM_NO_NOISE = pressed(emptyList())
        private val TAPPED = both(
            slot(2, "Double tap", listOf(PLAY) + SKIP + NONE), slot(3, "Triple tap", SKIP + NONE),
            slot(7, "Tap and hold", NOISE + listOf(VOICE, NONE)), slot(9, "Double tap and hold", listOf(UP, DOWN, VOICE, NONE)),
        )
        private fun knob(vararg hold: Int) = listOf(1 to "Knob: press", 2 to "Knob: double press", 3 to "Knob: triple press").map { (gesture, title) ->
            slot(gesture, title, listOf(PLAY) + SKIP + listOf(GAME, NONE), device = 4)
        } + slot(7, "Knob: press and hold", hold.toList() + listOf(VOICE, GAME, NONE), device = 4) + slot(10, "Knob: turn", listOf(ROTATE, NONE), device = 4)

        private fun headphones(vararg actions: Int, roller: List<Int> = NOISE + NONE) = listOf(
            slot(1, "Button: press", NOISE + actions.toList() + NONE, device = 6, button = 10),
            slot(7, "Button: press and hold", NOISE + actions.toList() + NONE, device = 6, button = 10),
            slot(7, "Roller: press and hold", roller, device = 6),
        )

        val KNOWN = listOf(
            NothingModel(
                "Nothing Ear (1)", setOf(0xB181), listOf(1, 3), Presets.SIMPLE, extras = setOf(Extra.WEAR), ringsTogether = true,
                slots = both(slot(3, "Triple tap", SKIP + NONE), slot(7, "Tap and hold", listOf(10, NONE))),
            ),
            // Its noise reduction came with newer firmware.
            NothingModel("Nothing Ear (stick)", setOf(0xB157), listOf(1), Presets.ADVANCED, extras = setOf(Extra.WEAR), slots = STEM_NO_NOISE, transparency = false, treble = 3500),
            NothingModel(
                "Nothing Ear (2)", setOf(0xB155), ALL, Presets.ADVANCED, slots = STEM,
                extras = setOf(Extra.WEAR, Extra.FIT, Extra.TWO_DEVICES, Extra.RESTARTS, Extra.PERSONAL_NOISE, Extra.HEARING, Extra.LHDC),
            ),
            NothingModel(
                "Nothing Ear (a)", setOf(0xB162, 0xB183), ALL, Presets.CUSTOM, FIVE, slots = STEM,
                extras = setOf(Extra.WEAR, Extra.FIT, Extra.TWO_DEVICES, Extra.LDAC),
            ),
            NothingModel("Nothing Ear (open)", setOf(0xB174), emptyList(), Presets.ADVANCED, extras = setOf(Extra.TWO_DEVICES), slots = STEM_NO_NOISE),
            NothingModel(
                "Nothing Ear (3a)", setOf(0xB190), ALL, Presets.ADVANCED, spatial = FIXED,
                extras = setOf(Extra.WEAR, Extra.FIT, Extra.TWO_DEVICES, Extra.LDAC),
                slots = both(
                    slot(2, "Double press", SKIP), slot(3, "Triple press", SKIP + NONE),
                    slot(7, "Press and hold", NOISE + listOf(UP, DOWN, RECORD, VOICE, MIC, NONE)),
                    slot(9, "Double press and hold", NOISE + listOf(UP, DOWN, RECORD, VOICE, NONE)),
                ) + slot(11, "Press both earbuds", listOf(RECORD, NONE)),
            ),
            NothingModel(
                "Nothing Ear (3)", setOf(0xB173, 0xB201), ALL, Presets.ADVANCED, FIVE, FIXED,
                extras = setOf(Extra.WEAR, Extra.FIT, Extra.TWO_DEVICES, Extra.PERSONAL_NOISE, Extra.PERSONAL_SOUND, Extra.LDAC, Extra.MICROPHONE),
                slots = both(
                    slot(2, "Double press", SKIP), slot(3, "Triple press", SKIP + NONE),
                    slot(7, "Press and hold", NOISE + listOf(VOICE, UP, DOWN, MIC, NONE)), slot(9, "Double press and hold", NOISE + listOf(VOICE, UP, DOWN, NONE)),
                ) + slot(7, "Talk button: hold", listOf(MIC, VOICE, NONE), device = 4),
            ),
            NothingModel(
                "Nothing Ear", setOf(0xB171), ALL, Presets.ADVANCED, FIVE, slots = STEM,
                extras = setOf(Extra.WEAR, Extra.FIT, Extra.TWO_DEVICES, Extra.PERSONAL_NOISE, Extra.HEARING, Extra.LHDC, Extra.LDAC),
            ),
            NothingModel(
                "Nothing Headphone (1) Pro", setOf(0xB192), ALL, Presets.HEADPHONE_PRO, treble = 3500, buds = false,
                extras = setOf(Extra.WEAR, Extra.TWO_DEVICES, Extra.PERSONAL_SOUND, Extra.LDAC), slots = headphones(VOICE, MIC),
            ),
            NothingModel(
                "Nothing Headphone (1)", setOf(0xB170), ALL, Presets.ADVANCED, FIVE, HEAD_TRACKED or FIXED, treble = 3500, buds = false,
                extras = setOf(Extra.WEAR, Extra.TWO_DEVICES, Extra.PERSONAL_SOUND, Extra.LDAC), slots = headphones(VOICE, SURROUND, MIC, EQUALIZER),
            ),
            NothingModel(
                "Nothing Headphone (a)", setOf(0xB186, 0xB198), ALL, Presets.ADVANCED, THREE, CONCERT_THEATRE, treble = 3500, buds = false,
                extras = setOf(Extra.TWO_DEVICES, Extra.LDAC), slots = headphones(VOICE, CAMERA, MIC, EQUALIZER),
            ),
            NothingModel("CMF Buds Pro", setOf(0xB163), listOf(1, 2, 3), Presets.CUSTOM, extras = setOf(Extra.WEAR), slots = TAPPED),
            NothingModel(
                "CMF Neckband Pro", setOf(0xB164), ALL, Presets.CUSTOM, FIVE, FIXED, setOf(Extra.TWO_DEVICES, Extra.RESTARTS), treble = 6900, buds = false,
                slots = listOf(slot(2, "Double press", SKIP, 6), slot(3, "Triple press", SKIP, 6), slot(7, "Press and hold", NOISE, 6)),
            ),
            NothingModel("CMF Buds", setOf(0xB168), listOf(1), Presets.CMF_DIRAC, FIVE, extras = setOf(Extra.WEAR, Extra.TWO_DEVICES, Extra.RESTARTS), slots = TAPPED, treble = 6900),
            NothingModel(
                "CMF Buds Pro 2", setOf(0xB172, 0xB187), ALL, Presets.CMF_DIRAC, FIVE, FIXED, treble = 6900,
                extras = setOf(Extra.WEAR, Extra.FIT, Extra.TWO_DEVICES, Extra.RESTARTS, Extra.LDAC), slots = TAPPED + knob(*NOISE.toIntArray()),
            ),
            NothingModel(
                "CMF Buds Pro 2", setOf(0xB195), ALL, Presets.CMF_DIRAC, THREE, FIXED, treble = 6900,
                extras = setOf(Extra.WEAR, Extra.FIT, Extra.TWO_DEVICES, Extra.LDAC), slots = TAPPED + knob(*NOISE.toIntArray()),
            ),
            NothingModel("CMF Buds 2", setOf(0xB179), ALL, Presets.CMF_DIRAC, FIVE, FIXED, setOf(Extra.WEAR, Extra.FIT, Extra.TWO_DEVICES), TAPPED, treble = 6900),
            NothingModel("CMF Buds 2", setOf(0xB197), ALL, Presets.CMF_DIRAC, THREE, FIXED, setOf(Extra.WEAR, Extra.FIT, Extra.TWO_DEVICES), TAPPED, treble = 6900),
            NothingModel(
                "CMF Buds 2 Plus", setOf(0xB184), ALL, Presets.CMF, FIVE, FIXED,
                setOf(Extra.WEAR, Extra.FIT, Extra.TWO_DEVICES, Extra.PERSONAL_SOUND, Extra.LDAC), TAPPED, treble = 6900,
            ),
            NothingModel("CMF Buds 2a", setOf(0xB185), listOf(1), Presets.CMF_2A, FIVE, extras = setOf(Extra.TWO_DEVICES), slots = TAPPED, treble = 6900),
            NothingModel("CMF Buds Neo", setOf(0xB193), listOf(1), Presets.CMF_DIRAC, FIVE, FIXED, setOf(Extra.TWO_DEVICES), TAPPED, treble = 6900),
            NothingModel(
                "CMF Clip Pro", setOf(0xB189), emptyList(), Presets.CMF, THREE, FIXED, setOf(Extra.TWO_DEVICES, Extra.LDAC, Extra.LONG_BATTERY, Extra.LEAKAGE),
                both(
                    slot(2, "Double press", SKIP + NONE), slot(3, "Triple press", SKIP + NONE),
                    slot(7, "Press and hold", listOf(UP, DOWN, VOICE, NONE)), slot(9, "Double press and hold", listOf(UP, DOWN, VOICE, NONE)),
                ) + knob(),
            ),
            NothingModel(
                "CMF Headphone Pro", setOf(0xB175), ALL, Presets.CMF, spatial = CONCERT_THEATRE, treble = 3500, buds = false,
                extras = setOf(Extra.TWO_DEVICES, Extra.PERSONAL_SOUND, Extra.LDAC),
                slots = headphones(VOICE, SURROUND, MIC, roller = NOISE) + slot(1, "Slider", listOf(BASS, TREBLE), device = 6, button = 5),
            ),
        )

        /** For models that came later: only what all of them have in common. */
        fun unknown(buds: Boolean) = NothingModel("", emptySet(), listOf(1), null, extras = setOf(Extra.WEAR), buds = buds)

        fun numbered(id: Int) = KNOWN.firstOrNull { id in it.ids }

        /** For headsets that do not say their number. They call themselves "Ear (2)" or "CMF Buds Pro", with or without the brand. */
        fun called(bluetooth: String): NothingModel? {
            fun plain(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "").removePrefix("nothing").removePrefix("cmf")
            return KNOWN.firstOrNull { plain(it.name) == plain(bluetooth) }
        }

        /** What a button can do, by its number. */
        val ACTIONS = mapOf(
            NONE to "Off", PLAY to "Play / pause", BACK to "Previous", NEXT to "Next", VOICE to "Voice assistant", GAME to "Low lag mode",
            UP to "Volume up", DOWN to "Volume down", ROTATE to "Volume", CAMERA to "Take a photo", SURROUND to "Spatial audio", MIC to "Microphone on or off",
            EQUALIZER to "Next preset", BASS to "Bass", TREBLE to "Treble", RECORD to "Record",
            10 to "Noise control: all modes", 22 to "Noise control: cancelling and transparency", 20 to "Noise control: cancelling and off", 21 to "Noise control: transparency and off",
        )

        /** Kinds of spatial audio: the bit in [NothingModel.spatial], the mode and whether it follows the head. */
        val SPATIAL = listOf(
            Triple(HEAD_TRACKED, 0x0101, "Follows your head"), Triple(FIXED, 0x0100, "Stays in place"),
            Triple(0x08, 0x0200, "Concert"), Triple(0x10, 0x0300, "Theatre"),
        )
    }
}
