package app.aerobuds.shared

import io.github.omegadestroyer.pairfree.eq.EqProfile
import io.github.omegadestroyer.pairfree.eq.EqSetting
import io.github.omegadestroyer.pairfree.eq.EqSource
import io.github.omegadestroyer.pairfree.protocol.EqLayout
import kotlin.math.roundToInt

/** An equalizer setting and the messages that put it on the earphones. */
internal class Tuning(val setting: EqSetting, val frames: List<ByteArray>)

/**
 * The equalizer as the earphones report it, or as [sent] by this app where they cannot say. The screen has whole dB:
 * where the earphones take finer steps, a band the user leaves alone keeps its exact gain.
 */
internal class Equalizer private constructor(private val source: EqSource, private val layout: EqLayout, sent: EqSetting?) {
    private val target = source.target
    private val flat = List(layout.bands.size) { 0.0 }
    private val own = sent?.takeIf { it.gains.size == flat.size }

    /** What they hold now; null while nobody knows. */
    private val now: EqSetting? = if (!target.reportsEq) own else source.reported(own?.gains ?: flat)?.let { r ->
        EqSetting(r.profileId ?: STOCK.takeIf { target.hasStock && r.gains.all { it == 0.0 } }, r.gains.takeIf { it.size == flat.size } ?: flat, tune = r.tune)
    }

    val presets: List<String> = (if (target.hasStock) listOf(STOCK) else emptyList()) + layout.presets.map { EqProfile.PRESET + it.name }.distinct()

    /** The preset that is on, or null for a curve of the user's own. */
    val preset: String? = now?.profileId?.takeIf { it in presets }

    val frequencies = layout.bands.map { it.hz }
    val names = layout.bands.map { it.label }.takeIf { all -> all.any { it != null } }?.map { NAMES[it] ?: it.orEmpty() }
    val min = layout.userMinDb
    val max = layout.userMaxDb

    /** The gains for the screen; null if they take no curve of the user's own, or have not said yet which one they hold. */
    val shown: List<Int>? = if (!target.hasCustom || flat.isEmpty() || (now == null && target.reportsEq)) null else (now?.gains ?: flat).map { it.roundToInt().coerceIn(min, max) }

    val reports get() = target.reportsEq

    val note = when {
        !target.reportsEq -> "These earphones do not report their equalizer, so this shows what Aerobuds sent last."
        now != null && preset == null && own == null && !target.reportsCustom && shown != null -> "They hold a curve of your own, but do not report it."
        preset != null && preset != STOCK && !target.presetCurves && shown != null -> "The preset’s own curve is not known. Changing a band starts a curve of your own."
        else -> null
    }

    /** Some makers have a "Default" of their own. */
    private val stock = if (EqProfile.PRESET + "Default" in presets) "Flat" else "Default"

    fun label(preset: String) = if (preset == STOCK) stock else preset.removePrefix(EqProfile.PRESET)

    fun pick(preset: String): Tuning? = tuning(EqSetting(preset, flat))

    fun curve(gains: List<Int>): Tuning? {
        val before = now?.gains ?: flat
        return tuning(EqSetting(null, gains.mapIndexed { i, db -> if (db == shown?.get(i)) before[i] else db.toDouble().coerceIn(layout.lowestFor(i), layout.highestFor(i)) }, tune = now?.tune))
    }

    private fun tuning(setting: EqSetting): Tuning? {
        val preset = setting.profileId?.let { id -> layout.presets.firstOrNull { EqProfile.PRESET + it.name == id } }
        return Tuning(setting, target.frames(layout, setting, preset)).takeIf { it.frames.isNotEmpty() }
    }

    companion object {
        private const val STOCK = EqProfile.STOCK

        /** Bands that the maker names instead of giving their frequency. */
        private val NAMES = mapOf("low_bass" to "Low bass", "bass" to "Bass", "mid" to "Middle", "treble" to "Treble", "upper_treble" to "Upper treble")

        fun of(source: EqSource?, sent: EqSetting?): Equalizer? =
            source?.layout?.let { Equalizer(source, it, sent) }?.takeIf { it.presets.isNotEmpty() || it.shown != null }
    }
}
