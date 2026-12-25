package app.aerobuds.edifier

import app.aerobuds.headset.Option
import app.aerobuds.headset.Shape
import app.aerobuds.headset.options

/** What is known about a model. The rest is asked. */
internal class EdifierModel(
    name: String,
    /** Null if it has to be tried out. */
    val form: Ed.Form?,
    /** Settings whose numbers were seen on this model and may mean something else on others. */
    val known: Set<Int> = emptySet(),
    /** Questions that make it hang up. */
    val never: Set<Int> = emptySet(),
    /** The strengths of noise cancelling, where the owner's notes name them. */
    val strengths: List<Option>? = null,
) {
    private val pattern = Regex(name, RegexOption.IGNORE_CASE)

    /** Asked of every model. The answers mean the same on all of them, or say themselves what they mean. */
    val questions: List<Int> get() = (listOf(Ed.NOISE, Ed.GAME, Ed.WEAR, Ed.FIRMWARE) + known).filter { it !in never }

    companion object {
        private val MODELS = listOf(
            EdifierModel("w820nb.*(双金标|double gold)", Ed.Form.OLD, setOf(Ed.PRESET, Ed.BUTTON, Ed.TIMER, Ed.TONE, Ed.LDAC), setOf(Ed.WEAR)),
            EdifierModel("w820nb", Ed.Form.OLD, setOf(Ed.TIMER), setOf(Ed.WEAR)),
            EdifierModel("w200bt plus", Ed.Form.OLD, setOf(Ed.PRESET, Ed.TIMER), setOf(Ed.WEAR, Ed.NOISE, Ed.GAME)),
            EdifierModel("w200bt", Ed.Form.OLD, never = setOf(Ed.WEAR, Ed.GAME)),
            EdifierModel("free pro", Ed.Form.OLD, setOf(Ed.PRESET), setOf(Ed.WEAR)),
            EdifierModel("w830nb", Ed.Form.NEW, setOf(Ed.PRESET), setOf(Ed.WEAR), options(1 to "Deep", 2 to "Comfortable", 3 to "Wide", 4 to "Against wind")),
            EdifierModel("w860nb", Ed.Form.NEW, never = setOf(Ed.WEAR)),
            EdifierModel("evo pro|fitbuds turbo|x5 ?pro", Ed.Form.NEW),
            // It has no noise control, and hangs up when asked about it.
            EdifierModel("fitclip", Ed.Form.NEW, never = setOf(Ed.NOISE)),
        )
        private val OTHER = EdifierModel("", null)

        fun of(name: String) = MODELS.firstOrNull { it.pattern.containsMatchIn(name) } ?: OTHER

        /** Which forms to try, the likely one first. */
        fun forms(name: String): List<Ed.Form> = of(name).form?.let { listOf(it) }
            ?: if (Shape.of(name) == Shape.EARBUDS) listOf(Ed.Form.NEW, Ed.Form.OLD) else listOf(Ed.Form.OLD, Ed.Form.NEW)
    }
}

/** How a model numbers its noise modes. */
internal class Modes(val off: Int, val ambient: Int, val cancelling: List<Option>) {
    companion object {
        /** Older headsets send the mode without a [slot]. */
        val OLD = Modes(1, 3, options(2 to "On"))

        /** Newer ones say first which numbering they use. An unknown one shows nothing, because a wrong number would switch to something else. */
        fun slot(number: Int) = when (number) {
            0x10 -> Modes(5, 4, options(1 to "Deep", 2 to "Comfortable", 3 to "Against wind"))
            0x17 -> Modes(3, 2, options(1 to "On"))
            0x1B -> Modes(6, 5, options(1 to "Mode 1", 2 to "Mode 2", 3 to "Mode 3", 4 to "Against wind"))
            else -> null
        }
    }
}
