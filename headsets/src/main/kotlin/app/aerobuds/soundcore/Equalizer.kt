package app.aerobuds.soundcore

import app.aerobuds.headset.*
import kotlin.math.roundToInt

/** The part of the report that holds the result of the maker's hearing test. The equalizer message has to repeat it. */
internal class Hearing(val channels: Int, val bands: Int, val genre: Int, val custom: Boolean = true, val loudness: Boolean = false) {
    private val gains = channels * bands
    // on, first test, time, kind, second test, loudness, genre
    val size = 1 + gains + 4 + (if (custom) 1 + gains else 0) + (if (loudness) bands else 0) + genre

    /** Where the time and kind are, and the genre at the end. */
    val dates = (1 + gains until 6 + gains).toList() + (size - genre until size)

    class Test(val first: ByteArray, val time: ByteArray, val kind: Int, val second: ByteArray?, val genre: ByteArray)

    fun read(d: ByteArray) = Test(
        d.copyOfRange(1, 1 + gains), d.copyOfRange(1 + gains, 5 + gains),
        if (custom) d.u(5 + gains) else 0, if (custom) d.copyOfRange(6 + gains, 6 + 2 * gains) else null,
        d.copyOfRange(d.size - genre, d.size),
    )
}

internal val HEARING = mapOf(
    "hearing2x8:basic" to Hearing(2, 8, 0, custom = false),
    "hearing2x8" to Hearing(2, 8, 1),
    "hearing1x10:short" to Hearing(1, 10, 1),
    "hearing1x10" to Hearing(1, 10, 2),
    "hearing2x10" to Hearing(2, 10, 2),
    "hearing2x10:q45" to Hearing(2, 10, 2, loudness = true),
)

/** The gains of a preset are in tenths of a dB, for the eight bands that can be changed. */
internal class Preset(val id: Int, val name: String, val gains: List<Int>)

/** How a model wants to be told about its equalizer. */
internal sealed interface Format {
    /** Preset and gains for each of [channels], then the corrected gains if [corrected]. */
    class Plain(val command: Int, val channels: Int, val corrected: Boolean) : Format

    /** Everything about the hearing test as well, which this switches off. */
    class WithHearing(
        val end: End = End.CORRECTED,
        /** Some send nothing after the gains, others one zero or more. */
        val zeros: Int = 1,
        /** The two bytes before the hearing test. */
        val who: (State) -> ByteArray = { bytes(0, 0) },
        /** One channel is reported, but two are to be sent. */
        val twice: Boolean = false,
        /** Without a hearing test the report holds leftovers, which must not be sent back. */
        val blank: Boolean = false,
        /** Models without an age need the short form of the message. */
        val short: Boolean = false,
    ) : Format

    enum class End { CORRECTED, SAME, SPACED }
}

internal class Equalizer(val presets: List<Preset>, private val format: Format, private val ownGains: Boolean = true) {
    private class Now(val channels: Int, val bands: Int, val preset: Int, val gains: List<Int>)

    /** One earbud alone does not have the settings of the other, so nothing is sent then. */
    private fun changeable(s: State) = if (s.both) now(s) else null

    private fun now(s: State): Now? {
        val (shape, d) = s.find("eq") ?: return null
        val (channels, bands) = shape.split('x').map { it.toInt() }
        return Now(channels, bands, d.u(0) or (d.u(1) shl 8), List(EDITABLE) { d.u(2 + it) - ZERO })
    }

    fun section(s: State): Section? {
        val now = now(s) ?: return null
        if (!s.both) return Section(Page.SOUND, "Equalizer", Note("Connect both earbuds to change the equalizer.", dim = true))
        val custom = Option(CUSTOM, "Custom").takeIf { ownGains }
        // Rounded, because the other app can also set tenths.
        val gains = now.gains.map { (it / 10.0).roundToInt().coerceIn(-LIMIT, LIMIT) }
        return Section(
            Page.SOUND, "Equalizer", Choice("equalizer", "", presets.map { Option(it.id, it.name) } + listOfNotNull(custom), now.preset),
            Bands("gains", FREQUENCIES, gains, -LIMIT, LIMIT).takeIf { ownGains && now.preset == CUSTOM },
        )
    }

    fun change(s: State, id: String, values: List<Int>): Message? {
        val now = changeable(s) ?: return null
        return when {
            id == "gains" -> message(s, now, CUSTOM, values.map { it * 10 })
            // "Custom" starts from what is heard now.
            values[0] == CUSTOM -> message(s, now, CUSTOM, now.gains.map { it.coerceIn(-LIMIT * 10, LIMIT * 10) })
            else -> presets.firstOrNull { it.id == values[0] }?.let { message(s, now, it.id, it.gains) }
        }
    }

    /** Sends what is already set. */
    fun again(s: State): Message? = changeable(s)?.let { message(s, it, it.preset, it.gains) }

    private fun message(s: State, now: Now, preset: Int, gains: List<Int>): Message {
        val id = bytes(preset, preset shr 8)
        // What the two highest bands hold cannot be heard, but it has to be this.
        val more = if (now.bands == 10) if (preset == CUSTOM) bytes(ZERO, ZERO) else bytes(ZERO, 0) else bytes()
        val plain = gains.toBytes() + more
        val corrected = corrected(gains).toBytes() + if (now.bands == 10) bytes(ZERO, 0) else bytes()
        return when (format) {
            is Format.Plain -> Message(format.command, id + plain * format.channels + if (format.corrected) corrected * format.channels else bytes())
            is Format.WithHearing -> withHearing(s, now, format, id, plain, corrected)
        }
    }

    private fun withHearing(s: State, now: Now, format: Format.WithHearing, id: ByteArray, plain: ByteArray, corrected: ByteArray): Message {
        val channels = if (format.twice) 2 else now.channels
        val (name, data) = s.find("hearing")!!
        val kind = HEARING.getValue("hearing$name")
        val who = format.who(s)
        val never = format.blank && who.u(0) == 0xFF
        val test = kind.read(if (never) ByteArray(data.size) { if (it in kind.dates) 0 else -1 } else data)
        val count = channels * now.bands
        val end = when (format.end) {
            Format.End.CORRECTED -> corrected
            Format.End.SAME -> plain
            Format.End.SPACED -> plain.flatMap { listOf(it, 0) }.toByteArray()
        } * channels
        if (format.short && who.u(1) == 0xFF) {
            val none = ByteArray(count) { -1 }
            return Message(0x0386, id + plain * channels + bytes(0xFF, 0xFF, 0) + none + bytes(0, 0, 0, 0, test.kind) + none + end)
        }
        // Without a test the last band is 0 and not 255 like the others.
        fun known(d: ByteArray) = if (now.bands == 10 && d.all { it == (-1).toByte() }) d.copyOf().also { for (i in now.bands - 1 until it.size step now.bands) it[i] = 0 } else d
        val genre = test.genre.copyOf(2)
        // The Space Q45 reports the second test for one channel only.
        val second = test.second?.let { if (format.twice) it.copyOf(now.bands) * 2 else it }
        return Message(
            0x0387,
            id + genre + plain * channels + who + 0 + known(test.first) + test.time + test.kind.toByte() +
                (second?.let(::known) ?: ByteArray(count) { -1 }) + end + ByteArray(format.zeros),
        )
    }

    companion object {
        const val CUSTOM = 0xFEFE
        private const val ZERO = 120
        private const val LIMIT = 6
        private const val EDITABLE = 8
        private val FREQUENCIES = listOf(100, 200, 400, 800, 1600, 3200, 6400, 12800)

        private fun List<Int>.toBytes() = ByteArray(size) { (this[it] + ZERO).coerceIn(0, 254).toByte() }
        private operator fun ByteArray.times(n: Int) = (1 until n).fold(this) { all, _ -> all + this }

        /** How much of each band’s gain is heard in the other bands: one row for each band. */
        private val SPILL = listOf(
            doubleArrayOf(1.26, -0.6035, 0.177, -0.0494, 0.0345, -0.0197, 0.0075, -0.00217),
            doubleArrayOf(-0.6035, 1.6435, -0.6885, 0.204, -0.068, 0.045, -0.0235, 0.0075),
            doubleArrayOf(0.177, -0.6885, 1.6435, -0.6885, 0.208, -0.07, 0.045, -0.0197),
            doubleArrayOf(-0.0494, 0.204, -0.6885, 1.6435, -0.697, 0.208, -0.068, 0.0345),
            doubleArrayOf(0.0345, -0.068, 0.208, -0.697, 1.6435, -0.6885, 0.204, -0.0494),
            doubleArrayOf(-0.0197, 0.045, -0.07, 0.208, -0.6885, 1.6435, -0.6885, 0.177),
            doubleArrayOf(0.0075, -0.0235, 0.045, -0.068, 0.204, -0.6885, 1.7385, -0.6035),
            doubleArrayOf(-0.00217, 0.0075, -0.0197, 0.0345, -0.0494, 0.177, -0.6035, 1.5),
        )

        /** Neighbouring bands add up, so the headset also wants the gains with that taken out. */
        internal fun corrected(gains: List<Int>) = SPILL.map { row -> (row.indices.sumOf { row[it] * gains[it] } / 10).roundAway() }

        private fun Double.roundAway() = if (this < 0) -(-this).roundToInt() else roundToInt()
    }
}
