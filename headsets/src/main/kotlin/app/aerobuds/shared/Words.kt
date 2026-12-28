package app.aerobuds.shared

import io.github.omegadestroyer.pairfree.rows.Rows
import io.github.omegadestroyer.pairfree.rows.Signed
import io.github.omegadestroyer.pairfree.rows.Word
import java.util.IllegalFormatException
import java.util.Properties

/**
 * The English texts of the shared brands' rows. PairFree's tables name them; words.properties holds them, and is read
 * the first time such a headset is opened.
 */
internal object Words {
    private val texts by lazy {
        // An absolute path, because the app's shrinker may rename this class and its package.
        Properties().apply { Words::class.java.getResourceAsStream("/app/aerobuds/shared/words.properties")?.use { load(it) } }
    }

    fun title(key: String): String = text(Rows.words.title(key)) ?: humanised(key)
    fun note(key: String): String? = text(Rows.words.note(key))
    fun blocked(key: String): String? = text(Rows.words.blockedNote(key))
    fun group(key: String): String = text(Rows.words.group(key)) ?: humanised(key)
    fun groupNote(key: String): String? = text(Rows.words.groupNote(key))
    fun level(key: String, value: Int, max: Int): String? = text(Rows.words.level(key, value, max))

    fun action(key: String, active: Boolean): String =
        text(if (active) Rows.words.actionStop(key) else Rows.words.actionStart(key)) ?: title(key)

    /** Without words it can be a name the headset sent, which stays as it is. */
    fun option(key: String, option: String): String =
        Rows.words.option(key, option)?.joinToString(": ") { text(it).orEmpty() } ?: if (option.matches(CODE)) humanised(option) else option

    /** The value of a row that can only be read. */
    fun information(key: String, value: String): String = when {
        Rows.words.informationInWords(key) -> option(key, value)
        Rows.words.behaviour(key) == "information_pair" -> option(key, value.substringBefore(':')) + ": " + value.substringAfter(':')
        else -> value
    }

    fun has(name: String): Boolean = texts.getProperty(name) != null

    fun text(word: Word?): String? {
        if (word == null) return null
        val args = word.args.map { if (it is Word) text(it) else if (it is Signed) it.text else it }
        if (word.name.isEmpty()) return args.firstOrNull()?.toString().orEmpty()
        val text = texts.getProperty(word.name) ?: return humanised(word.name)
        if (args.isEmpty()) return text
        return try { text.format(*args.toTypedArray()) } catch (_: IllegalFormatException) { "$text ${args.joinToString(" ")}" }
    }

    private val CODE = Regex("[a-z][a-z0-9]*(_[a-z0-9]+)*")
    private fun humanised(key: String) = key.removePrefix("setting_").removePrefix("option_").replace('_', ' ').replaceFirstChar { it.uppercase() }
}
