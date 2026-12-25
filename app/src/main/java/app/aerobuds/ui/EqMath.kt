package app.aerobuds.ui

import app.aerobuds.realme.CustomEq
import app.aerobuds.realme.EqBand
import java.util.Locale

const val EQ_NAME_MAX_BYTES = CustomEq.MAX_NAME_BYTES

/** Cuts at a whole character so the UTF-8 form is at most [maxBytes] long. */
fun limitUtf8(text: String, maxBytes: Int = EQ_NAME_MAX_BYTES): String {
    var bytes = 0
    var i = 0
    while (i < text.length) {
        val point = text.codePointAt(i)
        bytes += when {
            point < 0x80 -> 1
            point < 0x800 -> 2
            point < 0x10000 -> 3
            else -> 4
        }
        if (bytes > maxBytes) break
        i += Character.charCount(point)
    }
    return text.substring(0, i)
}

fun frequencyLabel(hz: Int): String = when {
    hz < 1000 -> "$hz"
    hz % 1000 == 0 -> "${hz / 1000}k"
    else -> String.format(Locale.US, "%.1fk", hz / 1000.0)
}

fun gainLabel(db: Int): String = if (db > 0) "+$db" else "$db"

/** The equalizer as it was when editing started. */
data class EqOrigin(
    val id: Int,
    val name: String,
    val min: Int,
    val max: Int,
    val frequencies: List<Int>,
    val gains: List<Int>,
)

/** What the editor holds; the view model keeps it across rotation and a reconnect. */
data class EqDraft(
    val source: EqOrigin,
    val name: String,
    val gains: List<Int>,
) {
    val dirty: Boolean get() = name != source.name || gains != source.gains

    fun flat() = copy(gains = gains.map { 0.coerceIn(source.min, source.max) })

    fun withGain(band: Int, db: Int) =
        copy(gains = gains.mapIndexed { i, old -> if (i == band) db.coerceIn(source.min, source.max) else old })

    fun toEq() = CustomEq(
        source.id, name.trim(), true, source.min, source.max,
        source.frequencies.zip(gains) { f, db -> EqBand(f, db) },
    )

    companion object {
        fun of(eq: CustomEq): EqDraft {
            val gains = eq.bands.map { it.db }
            val source = EqOrigin(eq.id, eq.name, eq.min, eq.max, eq.bands.map { it.frequency }, gains)
            return EqDraft(source, eq.name, gains)
        }
    }
}
