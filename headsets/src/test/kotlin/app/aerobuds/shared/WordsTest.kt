package app.aerobuds.shared

import io.github.omegadestroyer.pairfree.brands.Brands
import io.github.omegadestroyer.pairfree.rows.RowData
import io.github.omegadestroyer.pairfree.rows.Rows
import io.github.omegadestroyer.pairfree.rows.SharedRows
import io.github.omegadestroyer.pairfree.rows.Word
import org.junit.Assert.*
import org.junit.Test

class WordsTest {
    private val tables: List<RowData> = Brands.ALL.mapNotNull { it.rows } + SharedRows.data

    /** The strings a spec of a row table names. */
    private fun names(spec: String): List<String> = when {
        spec.startsWith("=") || spec in setOf("{o}", "{H}", "{last}", "{title}", "{any}") -> emptyList()
        spec == "{hz}" -> listOf("hz", "khz")
        spec.startsWith("{last:") -> spec.substring(6, spec.length - 1).split(';').flatMap { names(it.substringAfter('=')) }
        else -> listOf(spec.substringBefore('(')) + Regex("@(\\w+)").findAll(spec).map { it.groupValues[1] }
    }

    @Test fun everyNameInTheTablesHasAText() {
        val specs = tables.flatMap { t ->
            listOf(t.titles, t.titlePrefixes, t.notes, t.blockedNotes, t.groups, t.groupNotes, t.actionStart, t.actionStartPrefixes, t.actionStop, t.actionStopPrefixes).flatMap { it.values } +
                t.options.values.flatMap { it.values }.flatten() + t.optionAny.values.flatten() +
                (t.levels.values + t.levelPrefixes.values).flatMap { it.names + it.name + it.zero }.filter { it.isNotEmpty() }
        }
        assertTrue(specs.size > 3000)
        assertEquals(emptyList<String>(), specs.flatMap(::names).distinct().filterNot { Words.has(it) })
    }

    @Test fun textsAreFilledInAndSpeakAboutThisApp() {
        val keys = java.io.File("../pairfree/core/src/test/resources/rows/keys.txt").readLines().filterNot { it.endsWith("_") }
        val texts = keys.flatMap { listOfNotNull(Words.title(it), Words.note(it), Words.blocked(it), Words.group(it), Words.groupNote(it), Words.action(it, true), Words.action(it, false), Words.level(it, 3, 10)) }
        assertTrue(texts.size > 5000)
        for (text in texts) {
            assertTrue(text, text.isNotBlank())
            assertFalse(text, text.contains("PairFree") || Regex("%(\\d\\$)?[ds]|\\\\|—").containsMatchIn(text))
        }
    }

    @Test fun whatHasNoTextIsReadable() {
        assertEquals("Never heard of", Words.title("never_heard_of"))
        assertEquals("Strange option", Words.option("never_heard_of", "strange_option"))
        assertEquals("a name the headset sent stays", "My own Curve 2", Words.option("never_heard_of", "My own Curve 2"))
        assertEquals("No such text", Words.text(Word("no_such_text")))
        assertNotNull(Rows.words)
    }
}
