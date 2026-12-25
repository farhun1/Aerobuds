package app.aerobuds.realme

import app.aerobuds.headset.Channel

/** A feature is never reported as "off" just because we could not read it. */
sealed interface Feature<out T> {
    data object Unsupported : Feature<Nothing>
    data object Unknown : Feature<Nothing>
    data object Unavailable : Feature<Nothing>
    data class Value<T>(val value: T) : Feature<T>
}

enum class AncMode(val label: String) {
    OFF("Off"),
    TRANSPARENCY("Transparency"),
    NC_LIGHT("Light"),
    NC_DEEP("Deep"),
    NC_MEDIUM("Medium"),
    NC_SMART("Smart"),
    ADAPTIVE("Adaptive"),
}

/** How a model numbers its noise modes. Every number is a single bit. */
enum class NoiseCode(
    private val numbers: Map<AncMode, Int>,
    /** Other numbers a mode is reported as. */
    private val aliases: Map<Int, AncMode> = emptyMap(),
    /** Noise cancelling of any strength, as the noise button knows it. */
    private val cancelling: Int = numbers.getValue(AncMode.NC_DEEP),
) {
    REALME(mapOf(AncMode.OFF to 1, AncMode.TRANSPARENCY to 2, AncMode.NC_LIGHT to 4, AncMode.NC_DEEP to 8, AncMode.NC_MEDIUM to 16, AncMode.NC_SMART to 32)),
    ONEPLUS(
        mapOf(
            AncMode.OFF to 1, AncMode.TRANSPARENCY to 4, AncMode.NC_DEEP to 0x10, AncMode.NC_MEDIUM to 0x20, AncMode.NC_LIGHT to 0x40,
            AncMode.NC_SMART to 0x80, AncMode.ADAPTIVE to 0x800,
        ),
        mapOf(8 to AncMode.OFF, 0x100 to AncMode.TRANSPARENCY, 0x1000 to AncMode.ADAPTIVE, 0x2000 to AncMode.ADAPTIVE, 0x4000 to AncMode.ADAPTIVE),
        cancelling = 2,
    ),
    /** One strength only. */
    ONEPLUS_PLAIN(mapOf(AncMode.NC_DEEP to 1, AncMode.OFF to 2, AncMode.TRANSPARENCY to 4)),
    ONEPLUS_OLD(mapOf(AncMode.OFF to 1, AncMode.TRANSPARENCY to 2, AncMode.NC_LIGHT to 4, AncMode.NC_DEEP to 8, AncMode.NC_SMART to 16));

    fun mode(number: Int): AncMode? = aliases[number] ?: numbers.entries.firstOrNull { it.value == number }?.key

    /** Lowest byte first, and no more bytes than needed. */
    fun bytes(mode: AncMode): ByteArray {
        val n = numbers.getValue(mode)
        return if (n > 0xFF) byteArrayOf(n.toByte(), (n shr 8).toByte()) else byteArrayOf(n.toByte())
    }

    fun mask(cycle: NoiseCycle): Int = cycle.modes.sumOf { if (it == AncMode.NC_DEEP) cancelling else numbers.getValue(it) }
    fun cycle(mask: Int): NoiseCycle? = NoiseCycle.entries.firstOrNull { mask(it) == mask }
}

data class RealmeProfile(
    val name: String,
    val selfUuid: Boolean = false,
    val standardNoise: Boolean = true,
    val neckband: Boolean = false,
    val hasAnc: Boolean = true,
    val levels: List<AncMode> = emptyList(),
    val noise: NoiseCode = NoiseCode.REALME,
    /** The equalizer presets, by number. */
    val presets: Map<Int, String> = REALME_PRESETS,
    val switches: List<Switch> = REALME_SWITCHES,
    val oldService: Boolean = false,
    val tenBands: Boolean = false,
) {
    /** Modes offered in the UI. Models without named levels have a single noise-cancelling mode. */
    val ancModes: List<AncMode>
        get() = listOf(AncMode.OFF, AncMode.TRANSPARENCY) + levels.ifEmpty { listOf(AncMode.NC_DEEP) }

    val service: String get() = if (!selfUuid) Channel.SPP else if (oldService) OnePlus.OLD_SERVICE else SERVICE

    /** Confirmed on real hardware. */
    val tested: Boolean get() = name == "realme Buds Wireless 5 ANC"

    /** The Wireless 5 ANC advertises the bass engine but never answers its query (seen on hardware). */
    val queriesBass: Boolean get() = name != "realme Buds Wireless 5 ANC"

    /** Band centres of the custom equalizer. */
    val eqFrequencies: List<Int>
        get() = when (name) {
            "realme Buds Air 5 Pro", "realme Buds Air6 Pro" -> listOf(100, 170, 400, 4300, 9500, 12000)
            // Seen on hardware: it stores 50 Hz even when it is sent 62.
            "realme Buds Wireless 5 ANC" -> listOf(50, 250, 1000, 4000, 8000, 16000)
            else -> if (tenBands) listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000) else listOf(62, 250, 1000, 4000, 8000, 16000)
        }

    companion object {
        private val REALME_PRESETS = mapOf(0 to "Balanced", 1 to "Bass", 2 to "Bright", 3 to "Pure bass")
        private val REALME_SWITCHES = Switch.entries - Switch.WEAR - Switch.HI_RES

        /** Control service of realme earphones; OPPO and OnePlus ones advertise it too. */
        const val SERVICE = "0000079a-d102-11e1-9b23-00025b00a5a5"

        /** The model's own settings. Any other model gets the defaults; its capability bitmask still gates every command. */
        fun listed(name: String): RealmeProfile? = REALME_PROFILES.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

        /** For a model that is not listed but may speak the same language. */
        fun guess(name: String, uuids: Set<String>, neckband: Boolean): RealmeProfile? = when {
            OnePlus.OLD_SERVICE in uuids && OnePlus.listed(name)?.oldService == true -> OnePlus.listed(name)
            SERVICE in uuids && !isRealme(name) -> OnePlus.listed(name)?.copy(oldService = false)
                // Its numbers for noise modes and presets are unknown, and a wrong one would switch to something else.
                ?: RealmeProfile(name.trim(), selfUuid = true, neckband = neckband, hasAnc = false, presets = emptyMap(), switches = OnePlus.SWITCHES)
            SERVICE in uuids -> RealmeProfile(name.trim(), selfUuid = Channel.SPP !in uuids, neckband = neckband)
            isRealme(name) -> RealmeProfile(name.trim(), neckband = neckband)
            else -> null
        }

        private fun isRealme(name: String) = name.trim().let { it.startsWith("realme", true) || it.startsWith("DIZO", true) }
    }
}

data class EqBand(val frequency: Int, val db: Int)

/** [id] 0 means "not saved on the headset yet". */
data class CustomEq(
    val id: Int,
    val name: String,
    val selected: Boolean,
    val min: Int,
    val max: Int,
    val bands: List<EqBand>,
) {
    companion object {
        const val MAX_SAVED = 3
        const val MAX_NAME_BYTES = 24
        const val MIN_DB = -6
        const val MAX_DB = 6

        /** A new, unsaved equalizer with every band at 0 dB. */
        fun flat(profile: RealmeProfile, name: String) =
            CustomEq(0, name, false, MIN_DB, MAX_DB, profile.eqFrequencies.map { EqBand(it, 0) })
    }
}

sealed interface FitTest {
    data object Idle : FitTest
    data object Running : FitTest
    data object NotWorn : FitTest
    data object Failed : FitTest
    data class Result(val leftGood: Boolean, val rightGood: Boolean) : FitTest
}

enum class HostState(val wire: Int) { DISCONNECTED(0), CONNECTING(1), CONNECTED(2) }

/** A phone or computer the headset remembers. */
data class Host(val address: String, val name: String, val state: HostState)

/** Modes the headset's noise button steps through. */
enum class NoiseCycle(val label: String, internal vararg val modes: AncMode) {
    ALL("Off, Transparency, Noise cancelling", AncMode.OFF, AncMode.TRANSPARENCY, AncMode.NC_DEEP),
    OFF_TRANSPARENCY("Off, Transparency", AncMode.OFF, AncMode.TRANSPARENCY),
    OFF_NC("Off, Noise cancelling", AncMode.OFF, AncMode.NC_DEEP),
    TRANSPARENCY_NC("Transparency, Noise cancelling", AncMode.TRANSPARENCY, AncMode.NC_DEEP),
}

enum class Switch(val id: Int, val label: String) {
    GAME_MODE(6, "Game mode"),
    SOUND_3D(27, "3D sound"),
    DYNAMIC_BASS(29, "Dynamic bass"),
    VOICE_ENHANCE(9, "Voice enhance"),
    WIND_NOISE(26, "Wind noise reduction"),
    DUAL_CONNECT(17, "Connect two devices"),
    AUTO_ANSWER(8, "Auto answer calls"),
    WEAR(4, "Pause when taken out"),
    HI_RES(24, "Hi-Res audio"),
}
