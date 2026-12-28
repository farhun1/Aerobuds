package io.github.omegadestroyer.pairfree.eq

import io.github.omegadestroyer.pairfree.protocol.BandEq
import io.github.omegadestroyer.pairfree.protocol.BandEqReport
import io.github.omegadestroyer.pairfree.protocol.EqTuning
import io.github.omegadestroyer.pairfree.protocol.EqBandTune
import io.github.omegadestroyer.pairfree.protocol.EqBand
import io.github.omegadestroyer.pairfree.protocol.earfun.EarfunEqSpec
import io.github.omegadestroyer.pairfree.protocol.earfun.EarfunSession
import io.github.omegadestroyer.pairfree.protocol.earfun.EarfunValues
import io.github.omegadestroyer.pairfree.protocol.jbl.JblEq
import io.github.omegadestroyer.pairfree.protocol.jbl.JblEqCurve
import io.github.omegadestroyer.pairfree.protocol.jbl.JblEqSpec
import io.github.omegadestroyer.pairfree.protocol.jbl.JblEqWire
import io.github.omegadestroyer.pairfree.protocol.jbl.JblFrame
import io.github.omegadestroyer.pairfree.protocol.jbl.JblSession
import io.github.omegadestroyer.pairfree.protocol.sony.SonyEq
import io.github.omegadestroyer.pairfree.protocol.sony.SonyOut
import io.github.omegadestroyer.pairfree.protocol.sony.SonySession
import kotlin.math.roundToInt

/*
 * The brands whose equalizer has more to it than a preset list and a curve (queued messages, a calibration, a state the earbuds cannot report, a layout
 * that comes from the model's table), still as a [BandEq]: the bands, the range, the presets and the frames, and what the earbuds report. The screen,
 * the profiles and the opener are [BandEqTarget]'s and [EqOpener]'s, the same as for every other brand.
 */

/**
 * Sony earbuds and headphones (docs/sony/PROTOCOL.md section 6): the presets they list, which they apply themselves, and on models that take one a curve
 * of the user's own over the frequency bands they report. Clear Bass is a setting of its own on the Sound tab. They report what they hold.
 *
 * Sony's messages carry sequence numbers and wait for acknowledgements, so the frames are not frames: each is a message payload led by its table number
 * ([encode]), which the connection queues on the Sony link ([decode]).
 */
class SonyBandEq(private val session: SonySession, eq: SonyEq) : BandEq {
    private val presetIds: Map<String, Int> = eq.offered.associate { (id, name) -> name to id }
    private val frequencies: List<Int> = eq.frequencies

    override val eqBandsHz: List<Int> = if (eq.customizable) frequencies else emptyList()
    override val eqPresetOnlyBandsHz: List<Int> = frequencies.ifEmpty { super.eqPresetOnlyBandsHz }
    override val eqRangeDb: Int = eq.center
    override val eqPresetNames: List<String> = eq.offered.map { it.second }
    override val eqReport: BandEqReport? = null

    override fun eqPresetFrames(name: String): List<ByteArray>? = presetIds[name]?.let(session::eqPreset)?.map(::encode)
    override fun eqCustomFrames(gains: List<Int>): List<ByteArray>? = session.eqCurve(gains)?.map(::encode)

    /** What [eq] says the earbuds hold: a preset of theirs, or a curve of the user's own; null while the curve is not the bands the screen shows. */
    fun report(eq: SonyEq): BandEqReport? {
        val gains = eq.gains.takeIf { it.size == frequencies.size && it.isNotEmpty() } ?: return null
        val name = eq.presets.firstOrNull { it.first == eq.preset }?.second
        return BandEqReport(if (eq.holdsCustom || name == null || name !in presetIds) null else name, gains)
    }

    companion object {
        fun encode(out: SonyOut): ByteArray = byteArrayOf(out.table.toByte()) + out.payload

        fun decode(bytes: ByteArray): SonyOut? = if (bytes.size < 2) null else SonyOut(bytes[0].toInt(), bytes.copyOfRange(1, bytes.size))
    }
}

/**
 * JBL headphones and earbuds whose EQ PairFree writes (docs/jbl/PROTOCOL.md section 11): JBL's presets for the model, with their curves, and a curve of the
 * user's own on JBL's ten bands, in the model's range. Most models report the EQ they hold; on the older BES models the screen shows what this phone last
 * set, as JBL's app does. Each write carries the calibration JBL's app works out on its BES models. JBL's app does not put the EQ back when it connects, and
 * nothing has confirmed the writes on a device yet. The frames are the session's, which the connection queues on the JBL link.
 */
class JblBandEq(private val session: JblSession) : BandEq {
    private val spec = requireNotNull(session.model.eq)

    /** JBL's preset names are in capitals ("EXTREME BASS"); the screen writes them as a sentence. */
    private val names: List<String> = spec.presets.map { it.name.lowercase().replaceFirstChar(Char::uppercase) }

    override val eqBandsHz: List<Int> = JblEq.BANDS_HZ
    override val eqRangeDb: Int = spec.rangeDb
    override val eqPresetNames: List<String> = names
    override val eqPresetGains: Map<String, List<Double>> = spec.presets.mapIndexedNotNull { i, p ->
        p.bands.takeIf { it.size == JblEq.BANDS_HZ.size }?.let { names[i] to it.map { b -> b.gainDb.toDouble() } }
    }.toMap()
    override val eqRestoresOnConnect: Boolean = false
    override val eqConfirmed: Boolean = false
    override val eqReportsState: Boolean = spec.reports
    override val eqReport: BandEqReport? = null

    override val eqBaseBands: List<EqBand> = JblEq.BANDS_HZ.map { EqBand(it, 1.0, 0.0) }

    /**
     * The writes that carry each band's frequency and Q freely: A2 (whose plain form holds the Q in whole numbers), protocol 4, Realtek's segments and
     * Airoha's PEQ, which keeps the curve in the earbuds' stored settings as JBL's app does (the owner allowed the user's values there, 2026-11-29). Not
     * the older 41 transfers, where the curve goes as a graphic equalizer.
     */
    override val eqTuning: EqTuning? = when (spec.path) {
        JblEqSpec.Path.A2 -> EqTuning(minQ = 1.0, qStep = 1.0)
        JblEqSpec.Path.A2_Q10, JblEqSpec.Path.P4, JblEqSpec.Path.SEGMENT, JblEqSpec.Path.AIROHA -> EqTuning()
        else -> null
    }

    override fun eqTunedFrames(gains: List<Double>, tune: List<EqBandTune>, preampDb: Int): List<ByteArray>? =
        if (eqTuning == null) null else session.eqWrite(null, gains.map { it.roundToInt().toFloat() }, tune)?.map(JblFrame::bytes)

    override fun eqPresetFrames(name: String): List<ByteArray>? {
        val preset = spec.presets.getOrNull(names.indexOf(name)) ?: return null
        return session.eqWrite(preset, List(JblEq.BANDS_HZ.size) { 0f })?.map(JblFrame::bytes)
    }

    override fun eqCustomFrames(gains: List<Int>): List<ByteArray>? = session.eqWrite(null, gains.map { it.toFloat() })?.map(JblFrame::bytes)

    /** What [eq] says the earbuds hold: their custom curve, or the preset whose category they report; null for neither. */
    fun report(eq: JblEqCurve): BandEqReport? {
        if (eq.category == JblEqWire.CUSTOM) {
            if (eq.bands.size != JblEq.BANDS_HZ.size) return null
            val tune = if (eqTuning == null) null else eq.bands.map { EqBandTune(it.hz.roundToInt(), it.q.toDouble()) }
            return BandEqReport(null, eq.bands.map { it.gainDb.roundToInt() }, tune = tune)
        }
        val i = spec.presets.indexOfFirst { it.category == eq.category }.takeIf { it >= 0 } ?: return null
        return BandEqReport(names[i], null)
    }
}

/**
 * EarFun earbuds and headphones (docs/earfun/PROTOCOL.md section 6): a curve of the user's own over the model's bands, and EarFun's preset curves, all
 * written band by band as EarFun's app writes them. The earbuds cannot report their EQ, so the screen shows what this phone last sent; nothing goes back
 * on connect, as EarFun's app sends the EQ only when the user changes it.
 *
 * EarFun's sliders have 21 positions: on the 10-band models half-dB steps up to 6 dB, so the screen's whole dB from -6 to 6 land on them exactly; on the
 * 6-band models whole dB from -10 to 10. The frames are the session's, which the connection queues on the EarFun link.
 */
class EarfunBandEq(private val session: EarfunSession, spec: EarfunEqSpec) : BandEq {
    private val presetPositions: Map<String, List<Int>> = EarfunValues.PRESETS[spec.presets].orEmpty().toMap()

    override val eqBandsHz: List<Int> = spec.hz.map { it.roundToInt() }
    override val eqBaseBands: List<EqBand> = spec.hz.indices.map { EqBand(spec.hz[it].roundToInt(), spec.q[it], 0.0) }

    /** Each band's write carries its frequency and Q. */
    override val eqTuning: EqTuning = EqTuning()

    override fun eqTunedFrames(gains: List<Double>, tune: List<EqBandTune>, preampDb: Int): List<ByteArray>? =
        session.positions(gains.map { it.roundToInt().toDouble() })?.let { session.eqFrames(it, tune) }
    override val eqRangeDb: Int = if (spec.positionGain) EarfunSession.POSITIONS else WHOLE_DB_RANGE
    override val eqPresetNames: List<String> = presetPositions.keys.toList()
    override val eqPresetGains: Map<String, List<Double>> = presetPositions.mapValues { (_, positions) -> positions.map(session::gainDb) }
    override val eqHasStock: Boolean = true
    override val eqRestoresOnConnect: Boolean = false
    override val eqReportsState: Boolean = false
    override val eqReport: BandEqReport? = null

    override fun eqPresetFrames(name: String): List<ByteArray>? = presetPositions[name]?.let(session::eqFrames)

    override fun eqCustomFrames(gains: List<Int>): List<ByteArray>? = session.positions(gains.map { it.toDouble() })?.let(session::eqFrames)

    private companion object {
        /** The 10-band models' whole dB, every one a slider position. */
        const val WHOLE_DB_RANGE = 6
    }
}
