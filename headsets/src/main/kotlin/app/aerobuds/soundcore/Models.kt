package app.aerobuds.soundcore

import app.aerobuds.headset.bytes
import app.aerobuds.soundcore.Format.*

/** Battery levels are counted in steps: full is [max], and the first step is [offset]. */
internal class Scale(private val max: Int, private val offset: Int) {
    fun percent(level: Int): Int? = ((level + offset) * 100 / max).takeIf { it in 0..100 }

    companion object {
        val FIVE = Scale(5, 0)
        val TEN = Scale(10, 1)
        val TEN_FROM_ZERO = Scale(10, 0)
        val PERCENT = Scale(100, 0)
    }
}

/**
 * One model, or several that report the same way. To add one, write down its [layout] in [MODELS]; every setting in it
 * that this app knows then appears by itself.
 */
internal class Model(
    /** `number name | number name`: the digits its serial number starts with, and what the phone calls it. */
    names: String,
    layout: String,
    val equalizer: Equalizer? = null,
    val buttons: Buttons? = null,
    val battery: Scale = Scale.FIVE,
    val case: Scale = Scale.FIVE,
    /** Fields that are not in the report, with the command that asks for them. */
    val more: Map<String, Int> = emptyMap(),
) {
    val names = names.split('|').map { it.trim().substringBefore(' ').toInt() to it.trim().substringAfter(' ') }
    val layout = Layout(layout)

    companion object {
        fun numbered(number: Int) = MODELS.firstOrNull { m -> m.names.any { it.first == number } }

        /** For headsets that keep their serial number to themselves. */
        fun called(name: String): Model? {
            fun plain(s: String) = s.lowercase().replace("soundcore", "").replace("anker", "").filter { it.isLetterOrDigit() || it == '+' }
            return MODELS.firstOrNull { m -> m.names.any { plain(it.second) == plain(name) } }
        }
    }
}

// The two bytes the equalizer message has before the hearing test: usually gender and age, where a model keeps them.
private val withAge = { s: State -> bytes(s.read("gender")?.get(0)?.toInt() ?: 0, s.read("age")?.get(0)?.toInt() ?: 0) }
private val unlessNeverTested = { s: State -> if ((s.read("heartest")?.get(0)?.toInt() ?: 0) in -2..-1) bytes(0xFF, 0xFF) else bytes(0, 0) }

private val ONE = Plain(0x0283, 1, corrected = true)
private val SIMPLE_ONE = Plain(0x0281, 1, corrected = false)
private val SIMPLE_TWO = Plain(0x0281, 2, corrected = false)
private val HEARING_AND_AGE = WithHearing(zeros = 0, who = withAge, short = true)
private val SPACED = WithHearing(Format.End.SPACED, zeros = 2)

private val LDAC = mapOf("ldac" to 0x017F)

internal val MODELS: List<Model> = listOf(
    // Headphones
    Model(
        "3004 Q20i", "battery1 firmware serial eq1x10 noise:modes",
        Equalizer(STANDARD, ONE),
    ),
    Model(
        "3005 Q11i", "battery1 firmware serial eq1x10 ?6 dual ?4 off:30",
        Equalizer(SPACE_ONE, ONE), battery = Scale.TEN,
    ),
    Model(
        "3027 Life Q35 | 3030 Life Tune Pro", "battery1 eq1x8 gender age hearing2x8:basic noise:scenes firmware serial wear",
        Equalizer(STANDARD, SIMPLE_ONE),
    ),
    Model(
        "3028 Life Q30 | 3029 Life Tune", "battery1 eq1x8 gender age hearing2x8:basic noise:scenes firmware serial ?3 off:30",
        Equalizer(STANDARD, SIMPLE_ONE),
    ),
    Model(
        "3033 Life 2 Neo", "battery1 eq1x8 firmware serial wear",
        Equalizer(STANDARD, SIMPLE_ONE),
    ),
    Model(
        "3035 Space One",
        "level1 ?1 firmware serial eq1x10 ?2 hearing1x10:short ?3 double:bass cycle noise:one ?1 wear ?4 ldac dual ?2 off:30 loud voice:noise lowbattery:headphones",
        Equalizer(SPACE_ONE, WithHearing(who = { bytes(0xFF, 0xFF) })),
    ),
    Model(
        "3040 Space Q45",
        "level1 ?1 firmware serial eq1x10 ?12 double:bass cycle noise:q45 ?6 ldac dual ?2 off:30 loud voice:noise lowbattery:headphones ?5 hearing2x10:q45",
        Equalizer(SPACE_Q45, WithHearing(who = { bytes(0, 1) }, twice = true)),
    ),
    Model(
        "3062 Space One Pro",
        "battery1 firmware serial eq1x10 ?2 hearing1x10 ?2 double:bass cycle noise:onepro ?1 lowbattery dolby ldac dual off:30 loud sidetone voice:noise",
        Equalizer(SPACE_ONE, WithHearing(Format.End.SAME)), battery = Scale.TEN,
    ),
    Model(
        "1402 Space 2",
        "battery1 firmware serial eq1x10 unknown age hearing1x10 ?2 double:bass ?1 cycle long:space2 noise:space2 ?1 surround ?2 voice:noise lowbattery ldac dual " +
            "off:long loud ?3 wear anka",
        Equalizer(SPACE_ONE, WithHearing(who = { it.read("unknown")!! + it.read("age")!! })), battery = Scale.TEN,
    ),

    // Open earphones
    Model(
        "3330 C30i",
        "tws level2 firmware2 serial ?5 case ?1 keys:DdTtLl ?1 surround tone lowbattery dual untouchable ?1 eq1x10 ?1 calls:DdLl",
        Equalizer(OPEN_EAR, ONE), Buttons.NEWEST_NO_NOISE,
    ),
    Model(
        "3388 AeroClip",
        "tws level2 firmware2 serial ?5 case ?1 keys:DdTt ?3 surround tone lowbattery dual untouchable ?1 eq1x10",
        Equalizer(STANDARD, Plain(0x0283, 2, corrected = false)), Buttons.NEWEST_NO_NOISE, Scale.TEN, Scale.TEN,
    ),
    Model(
        "3876 V20i", "tws level2 firmware2 serial ?6 eq2x10 ?1 keys:SsDdTtLl lights ?1 voice off:10 ?1 game balance dual",
        Equalizer(V20I, ONE), Buttons.V20I, Scale.TEN,
    ),
    Model(
        "1101 C50i", "tws level2 firmware2 serial eq1x10 ?1 keys:SsDdTtLl ?1 lowbattery dual untouchable off:30 ldac",
        Equalizer(C50I, SIMPLE_ONE), Buttons.C50I, Scale.TEN,
    ),

    // Earbuds
    Model(
        "3031 Vortex", "tws battery2 eq2x8 ?12 noise:scenes ?1 tone off:30",
        Equalizer(STANDARD, SIMPLE_TWO),
    ),
    Model(
        "3909 Liberty 2 Pro", "tws battery2 preset gender age hearing2x8:basic keys:DLdl",
        buttons = Buttons.LIBERTY_2,
    ),
    Model(
        "3926 Life Dot 2S", "tws battery2 eq2x8 gender age hearing2x8:basic keys2:DLdlSs",
        Equalizer(STANDARD, HEARING_AND_AGE), Buttons.OLDER,
    ),
    Model(
        "3930 Liberty 2 Pro+", "tws battery2 eq2x8 gender age hearing2x8 keys2:DLdlSs noise:transparency",
        Equalizer(STANDARD, HEARING_AND_AGE), Buttons.OLDER_FIXED_NO_NOISE,
    ),
    Model(
        "3931 Life Dot 2 NC | 3935 Life A2 NC", "tws battery2 eq2x8 keys2:DLdlSs noise:scenes+voices ?1 tone off:5",
        Equalizer(STANDARD, Plain(0x0283, 2, corrected = true)), Buttons.OLDER_FIXED,
    ),
    Model(
        "3933 Life Note 3 | 3939 Life P3",
        "tws battery2 firmware2 serial eq2x10 age hearing2x10 keys2:DLdlSs cycle noise:scenes+voices ?2 tone wear game case",
        Equalizer(STANDARD, SIMPLE_TWO), Buttons.OLDER,
    ),
    Model(
        "3936 Space A40",
        "tws battery2 firmware2 serial eq2x10 age hearing2x10 ?1 keys2:SsDdLl cycle noise:three tone case ?1 ldac dual off:30 game",
        Equalizer(NEWER, WithHearing(zeros = 0, who = withAge)), Buttons.SPACE_A40, case = Scale.TEN_FROM_ZERO,
    ),
    Model(
        "3944 Life P2 Mini", "tws battery2 firmware2 serial eq1x10 ?11 keys2:SsDdLl ?5 tone",
        Equalizer(P2_MINI, ONE, ownGains = false), Buttons.P2_MINI,
    ),
    Model(
        "3945 Life Note 3S", "tws battery2 firmware2 serial eq2x10 keys2:DLdlSs tone wear game case",
        Equalizer(STANDARD, SIMPLE_TWO), Buttons.OLDER_NO_NOISE,
    ),
    Model(
        "3947 Liberty 4 NC",
        "tws battery2 firmware2 serial ?5 eq2x10 ?1 hearing2x10 ?1 keys2:SsDdLlTt cycle noise:liberty4nc ?6 case ?1 leak ?1 game:new tone ?2 dual surround loud wear " +
            "weartone off:10 lock lowbattery",
        Equalizer(STANDARD, WithHearing()), Buttons.LIBERTY_4, more = LDAC,
    ),
    Model(
        "3948 A20i", "tws battery2 firmware2 serial eq1x10 ?11 keys2:SsDdLl ?5 tone",
        Equalizer(NEWER, ONE), Buttons.P20I,
    ),
    Model(
        "3949 P20i | 3949 P25i | 3949 R50i", "tws battery2 firmware2 serial eq1x10 ?11 keys2:SsDdLl ?4 game tone",
        Equalizer(NEWER, ONE, ownGains = false), Buttons.P20I,
    ),
    Model(
        "3951 Liberty Air 2 Pro", "tws battery2 eq2x8 gender age hearing2x8 keys2:DLdlSs noise:own ?1 wear tone",
        Equalizer(STANDARD, HEARING_AND_AGE), Buttons.OLDER, more = LDAC,
    ),
    Model(
        "3952 Liberty 3 Pro",
        "tws battery2 firmware2 serial eq2x10 age hearing2x10 ?1 keys2:SsDdLl ?4 cycle noise:three tone wear ?1 case ?2 ldac ?2 weartone ?1 off:30",
        Equalizer(LIBERTY_3, HEARING_AND_AGE), Buttons.LIBERTY_3,
    ),
    Model(
        "3953 Liberty 4",
        "tws battery2 firmware2 serial eq2x10 heartest hearing2x10 length keys2:SsDd ?4 keys2:Tt gap cycle noise:liberty4 ?6 wear ?2 case ?1 ldac dual off:10 ?1 " +
            "weartone lowbattery prompt:noise spatial:liberty4 ?6 press",
        Equalizer(NEWER, WithHearing(who = unlessNeverTested)), Buttons.LIBERTY_4,
    ),
    Model(
        "3954 Liberty 4 Pro",
        "tws battery2 firmware2 serial ?5 case caseserial eq2x10 ?1 hearing2x10 ?1 keys:SsDdTtLl cycle noise:liberty4pro ?3 case:shows airpressure ?3 lowbattery ldac dual " +
            "off:10 loud spatial:liberty4pro easychat ?1 leak ?3 case:language easychat:wait wear ?1 keys:UuVv",
        Equalizer(NEWER, SPACED), Buttons.NEWEST, Scale.PERCENT, Scale.TEN,
    ),
    Model(
        "3955 P40i",
        "tws battery2 firmware2 serial ?5 case eq2x10 heartest hearing2x10 ?1 keys:SsDdTtLl cycle noise:places ?6 earcanal ?1 tone dual loud off:10 ?1 lowbattery",
        Equalizer(NEWER, WithHearing(who = unlessNeverTested, blank = true)), Buttons.NEWEST, more = mapOf("immersive" to 0x2003),
    ),
    Model(
        "3957 Liberty 5",
        "tws battery2 firmware2 serial ?5 case eq2x10 age hearing2x10 ?1 keys:SsDdTtLl cycle noise:liberty5 ?1 weartone lowbattery ldac dual off:10 loud ?7 leak wear tone game:new",
        Equalizer(NEWER, SPACED), Buttons.NEWEST, Scale.TEN, Scale.TEN,
    ),
    Model(
        "3958 A30i | 3959 P30i | 3959 R50i NC",
        "tws battery2 firmware2 serial eq1x10 ?11 keys:SsDdTtLl cycle noise:p30i ?1 tone dual surround off:10 lowbattery game:p30i",
        Equalizer(NEWER, ONE), Buttons.NEWEST, Scale.TEN_FROM_ZERO,
    ),
    Model(
        "3968 Sport X20",
        "tws battery2 firmware2 serial ?5 case eq2x10 ?1 hearing2x10 ?1 keys:SsDdLl cycle:twice noise:three ?1 surround ?1 dual tone off:10",
        Equalizer(NEWER, HEARING_AND_AGE), Buttons.SMALL_SINGLE,
    ),
    Model(
        "1202 P31i | 1202 R60i NC",
        "tws battery2 firmware2 serial ?5 case eq2x10 ?1 hearing2x10 ?1 keys:SsDdTtLl ?1 noise:p31i ?1 tone lowbattery ldac dual off:10 loud spatial:p31i",
        Equalizer(NEWER, SPACED), Buttons.SMALL_SINGLE, Scale.TEN, Scale.TEN,
    ),
    Model(
        "1301 Sleep A30",
        "tws level2 firmware2 serial ?15 ?1 keys:DdTt ?19 lowbattery ?67 prompt:off prompt:listening ?1 cancelling calls ?4 untouchable prompt:cancelling",
        buttons = Buttons.A30, battery = Scale.TEN,
    ),
)
