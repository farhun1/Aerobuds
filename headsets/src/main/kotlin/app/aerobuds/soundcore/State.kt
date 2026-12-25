package app.aerobuds.soundcore

import app.aerobuds.headset.u

/** How many bytes the fields take that are not a [Group]. */
private val SIZES = mapOf(
    // Which earbud talks to the phone, and whether both are connected.
    "tws" to 2,
    // The battery level and whether it charges, for one part or two; "level" is without the charging.
    "battery1" to 2, "battery2" to 4, "level1" to 1, "level2" to 2, "case" to 1,
    "firmware" to 5, "firmware2" to 10, "serial" to 16, "caseserial" to 6,
    // The preset, and the gains for one channel or two of 8 or 10 bands.
    "eq1x8" to 10, "eq2x8" to 18, "eq1x10" to 12, "eq2x10" to 22, "preset" to 2,
    "gender" to 1, "age" to 1, "airpressure" to 1,
    // 254 or 255 if there was never a hearing test.
    "heartest" to 1,
    "length" to 1,
    // Unknown, but the equalizer message needs it.
    "unknown" to 1,
)

/**
 * A model's settings in the order it reports them, written as words: `tone` is a field, `?3` is three bytes nobody
 * knows the meaning of, and `keys:SsDd` is one entry for each of these buttons.
 */
internal class Layout(words: String) {
    private class Word(val name: String, val size: Int)

    private val words = words.trim().split(Regex("\\s+")).map { word ->
        val buttons = word.substringAfter(':', "").length
        val size = when {
            word.startsWith("?") -> word.drop(1).toInt()
            word.startsWith("keys:") || word.startsWith("calls:") -> buttons
            // Two bytes each: whether the button is on, and what it does.
            word.startsWith("keys2:") -> 2 * buttons
            word == GAP -> 0
            else -> SIZES[word] ?: HEARING[word]?.size ?: GROUPS[word]?.size ?: error("unknown field $word")
        }
        Word(word, size)
    }

    /** Where each field is in [body]. Older firmware leaves out the last ones. */
    fun place(body: ByteArray): Map<String, IntRange> {
        val places = LinkedHashMap<String, IntRange>()
        var at = 0
        for (w in words) {
            var size = w.size
            if (w.name == GAP) size = places[GAP_LENGTH]?.let { body.u(it.first) - USUAL_LENGTH } ?: 0
            if (size < 0 || at + size > body.size) break
            if (!w.name.startsWith("?")) places[w.name] = at until at + size
            at += size
        }
        return places
    }

    /** The Liberty 4 says how long its button part is, and newer firmware may make it longer. */
    private companion object {
        const val GAP = "gap"
        const val GAP_LENGTH = "length"
        const val USUAL_LENGTH = 18
    }
}

/** What a headset of a known model reported last. */
internal class State(
    val model: Model,
    val body: ByteArray,
    /** Fields that have to be asked for one by one. */
    val extra: Map<String, ByteArray> = emptyMap(),
    /** The phones and computers it remembers, if it lists them. */
    val hosts: List<SoundcoreHost>? = null,
    /** What the model is called. */
    val name: String = "",
) {
    private val places = model.layout.place(body)

    /** The bytes of a field, or null if the headset did not report it. */
    fun read(field: String): ByteArray? = extra[field] ?: places[field]?.let { body.copyOfRange(it.first, it.last + 1) }

    /** The one field whose name starts with [prefix], and what follows the prefix. */
    fun find(prefix: String): Pair<String, ByteArray>? = finds(prefix).firstOrNull()
    fun finds(prefix: String) = places.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) to read(it)!! }

    /** Both earbuds are connected. Many settings are kept separately for one earbud alone. */
    val both get() = read("tws").let { it == null || it.u(1) == 1 }

    /** The report is as long as expected and the serial number is in its place, so the rest can be trusted too. */
    val fits get() = places.size > 3 && read("serial").let { it == null || it.all { b -> b.toInt().toChar().isLetterOrDigit() } || it.all { b -> b.toInt() == 0 || b.toInt() == -1 } }

    /** The lowest one, if the earbuds differ. */
    fun firmware(): String? = Regex("\\d\\d\\.\\d\\d").findAll((read("firmware") ?: read("firmware2") ?: return null).toString(Charsets.ISO_8859_1)).map { it.value }.minOrNull()

    fun with(body: ByteArray = this.body, extra: Map<String, ByteArray> = this.extra, hosts: List<SoundcoreHost>? = this.hosts) =
        State(model, body, extra, hosts, name)
}

/** [address] never leaves this class and the headset. */
internal class SoundcoreHost(val address: ByteArray, val name: String, val connected: Boolean) {
    val key get() = address.contentHashCode()
}
