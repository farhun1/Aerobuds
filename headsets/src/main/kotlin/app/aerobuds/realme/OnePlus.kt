package app.aerobuds.realme

import app.aerobuds.realme.AncMode.*

/**
 * OnePlus earphones. They speak the realme language, but number their noise modes and presets differently from model to
 * model. The facts come from the notes of owners (oneplus-buds-omarchy) and of the EncoDeck project; no code was copied.
 *
 * Some models may take changes only from an app that signs in with OnePlus's own token. This app does not, so
 * they refuse, and the app says so.
 */
internal object OnePlus {
    /** The service of older models. Other brands use it for something else, so it counts only for the models listed here. */
    const val OLD_SERVICE = "00001107-d102-11e1-9b23-00025b00a5a5"

    val SWITCHES = listOf(Switch.GAME_MODE, Switch.SOUND_3D, Switch.DYNAMIC_BASS, Switch.DUAL_CONNECT, Switch.WEAR, Switch.HI_RES)

    private val STRENGTHS = listOf(NC_LIGHT, NC_MEDIUM, NC_DEEP, NC_SMART)
    private val BASS_SECOND = mapOf(0 to "Balanced", 1 to "Bass", 2 to "Serenade")
    private val BASS_THIRD = mapOf(0 to "Balanced", 1 to "Serenade", 2 to "Bass")
    private val FROM_THREE = mapOf(3 to "Balanced", 4 to "Serenade", 5 to "Bass")
    private val WITH_BOLD = BASS_SECOND + (3 to "Bold")
    private val WITH_BOLD_THIRD = mapOf(0 to "Balanced", 1 to "Bass", 2 to "Bold", 3 to "Serenade")
    private val DYNAUDIO = mapOf(0 to "Balanced", 1 to "Bold", 2 to "Serenade", 3 to "Bass", 7 to "Dynaudio")

    private fun model(
        name: String, presets: Map<Int, String>, noise: NoiseCode? = null, levels: List<AncMode> = emptyList(),
        old: Boolean = false, neckband: Boolean = false, tenBands: Boolean = false,
    ) = RealmeProfile(
        name, selfUuid = true, neckband = neckband, hasAnc = noise != null, levels = levels, noise = noise ?: NoiseCode.REALME,
        presets = presets, switches = SWITCHES, oldService = old, tenBands = tenBands,
    )

    /** Presets whose name is not known are left out. */
    private val MODELS = listOf(
        model("OnePlus Buds Pro 4", DYNAUDIO, NoiseCode.ONEPLUS, STRENGTHS + ADAPTIVE, tenBands = true),
        model("OnePlus Buds Pro 3", DYNAUDIO, NoiseCode.ONEPLUS, STRENGTHS),
        model("OnePlus Buds Pro 2", WITH_BOLD + (7 to "Hans Zimmer"), NoiseCode.ONEPLUS, STRENGTHS),
        model("OnePlus Buds Pro 2R", WITH_BOLD, NoiseCode.ONEPLUS, STRENGTHS),
        model("OnePlus Buds 4", BASS_THIRD, NoiseCode.ONEPLUS, STRENGTHS + ADAPTIVE),
        model("OnePlus Buds 3", BASS_SECOND, NoiseCode.ONEPLUS, STRENGTHS),
        model("OnePlus Buds 3V", BASS_SECOND),
        model("OnePlus Buds Ace 3", BASS_SECOND, NoiseCode.ONEPLUS, STRENGTHS, tenBands = true),
        model("OnePlus Buds Ace 2", FROM_THREE, NoiseCode.ONEPLUS_PLAIN),
        model("OnePlus Nord Buds 4 Pro", BASS_SECOND, NoiseCode.ONEPLUS, STRENGTHS, tenBands = true),
        model("OnePlus Nord Buds 4", BASS_THIRD, NoiseCode.ONEPLUS, STRENGTHS, tenBands = true),
        model("OnePlus Nord Buds 3 Pro", FROM_THREE, NoiseCode.ONEPLUS, STRENGTHS),
        model("OnePlus Nord Buds 3", FROM_THREE, NoiseCode.ONEPLUS_PLAIN),
        model("OnePlus Nord Buds 3r", BASS_SECOND),
        model("OnePlus Nord Buds CE", mapOf(1 to "Bass", 2 to "Serenade")),
        model("OnePlus Flow Buds", BASS_SECOND, NoiseCode.ONEPLUS, STRENGTHS - NC_MEDIUM, tenBands = true),
        model("OnePlus Buds Clip", mapOf(0 to "Balanced", 2 to "Serenade")),
        model("OnePlus Open Buds", emptyMap()),
        model("OnePlus Buds Pro", mapOf(0 to "Balanced", 1 to "Deep Sea Bass", 2 to "Pure Vocals", 3 to "Bright & Crisp"),
            NoiseCode.ONEPLUS_OLD, listOf(NC_LIGHT, NC_DEEP, NC_SMART), old = true),
        model("OnePlus Buds Z2", WITH_BOLD, NoiseCode.ONEPLUS_OLD, listOf(NC_LIGHT, NC_DEEP), old = true),
        model("OnePlus Buds N", WITH_BOLD, old = true),
        model("OnePlus Buds Ace", WITH_BOLD_THIRD - 3, NoiseCode.ONEPLUS_PLAIN, old = true),
        model("OnePlus Buds V", mapOf(0 to "Balanced", 1 to "Bold", 2 to "Bass"), old = true),
        model("OnePlus Nord Buds 2", WITH_BOLD_THIRD, NoiseCode.ONEPLUS_PLAIN, old = true),
        model("OnePlus Nord Buds 2r", mapOf(0 to "Balanced", 1 to "Bold", 2 to "Bass"), old = true),
        model("OnePlus Bullets Wireless Z2 ANC", WITH_BOLD_THIRD, NoiseCode.ONEPLUS_PLAIN, old = true, neckband = true),
        model("OnePlus Bullets Wireless Z3", WITH_BOLD_THIRD, old = true, neckband = true),
    )

    /** Spaces do not count, because the maker is not consistent about them. */
    fun listed(name: String): RealmeProfile? {
        fun plain(s: String) = s.filterNot { it.isWhitespace() }.lowercase()
        return MODELS.firstOrNull { plain(it.name) == plain(name) }
    }
}
