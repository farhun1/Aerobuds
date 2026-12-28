package app.aerobuds.shared

import app.aerobuds.headset.*
import io.github.omegadestroyer.pairfree.brands.Brands
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import io.github.omegadestroyer.pairfree.protocol.SettingGroup
import io.github.omegadestroyer.pairfree.protocol.SettingTab
import io.github.omegadestroyer.pairfree.rows.Rows
import io.github.omegadestroyer.pairfree.protocol.Setting as Row
import org.junit.Assert.*
import org.junit.Test

/** The page made of every row a brand could send, without any headset. */
class SharedPageTest {
    private val keys = java.io.File("../pairfree/core/src/test/resources/rows/keys.txt").readLines() +
        Brands.ALL.mapNotNull { it.rows }.flatMap { it.titles.keys + it.actionStart.keys + it.actionStop.keys + it.actionConfirms.keys + it.choiceConfirms.keys }

    private fun draw(vararg rows: Row, numbers: Numbers = Numbers()) =
        SharedPage("Test", Shape.EARBUDS, numbers).draw(EarbudState(), null, listOf(SettingGroup("more", SettingTab.CONTROLS, rows.toList())), null, Places())

    // Told apart without using the list under test: what no control may do, and what no button may.
    private val never = Regex("factory|restart|reboot|unpair|pair_new|start_pairing|pairing_mode|pair_device|_pair$|delete|erase|forget|upload|firmware_update|(canal|seal|fit|anc|hearing)_test|_disconnect$|keys_reset|_reset$")
    private val noButton = Regex("power_off|rename|_clear|adaptive_hearing|_save|_create|alarm|find|guide|tutorial")

    @Test fun noRowOfAnyKindOffersSomethingDangerous() {
        val wrong = mutableListOf<String>()
        for (key in keys.distinct()) {
            val rows = listOf(
                Row.Toggle(key, false), Row.Choice(key, "a", listOf("a", "b")), Row.Level(key, 1, 0, 3), Row.Action(key), Row.Action(key, active = true),
                Row.Text(key, "x", 10), Row.Information(key, "x"),
            )
            for (row in rows) {
                val page = draw(row)
                check(key, page.snapshot)
                val offered = page.snapshot.settings
                if (row is Row.Text) assertTrue(key, offered.isEmpty())
                if (offered.isEmpty()) continue
                if ((never.containsMatchIn(key) && !key.startsWith("by_prompt_") && !key.endsWith("_unpaired")) || (row is Row.Action && noButton.containsMatchIn(key))) wrong += "$key as ${row::class.simpleName}"
                assertFalse("$key asks first", if (row is Row.Action) Rows.words.confirmsAction(key, row.active) else Rows.words.confirmsChoice(key))
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun aStaleTapNeverPicksAnotherOption() {
        val numbers = Numbers()
        fun picked(d: Drawn, value: Int) = ((d.ask("row x", listOf(value)) as? Ask.Change)?.change as? SettingChange.Choice)?.option
        val before = draw(Row.Choice("x", "one", listOf("one", "two", "three")), numbers = numbers)
        val after = draw(Row.Choice("x", "four", listOf("four", "three")), numbers = numbers)
        val three = before.snapshot.setting<Choice>("row x").options.first { it.label == "Three" }.value
        val two = before.snapshot.setting<Choice>("row x").options.first { it.label == "Two" }.value
        assertEquals("three", picked(after, three))
        assertNull(picked(after, two))
        for (odd in listOf(emptyList(), listOf(three, 1), listOf(-1), listOf(99))) assertNull(after.ask("row x", odd))
        assertNull(after.ask("row y", listOf(0)))
    }

    @Test fun rowsBecomeControls() {
        val page = draw(
            Row.Toggle("t", true), Row.Toggle("off", true, enabled = false), Row.Level("l", 12, 0, 10), Row.Level("l", 1, 0, 10), Row.Choice("c", null, listOf("a", "b")), Row.Choice("none", null, emptyList()),
            Row.DeviceList("bose_peers", listOf(Row.DeviceList.Entry("1", "Phone", true), Row.DeviceList.Entry("2", "Laptop", false)), thisDeviceId = "1"),
        )
        check("rows", page.snapshot)
        assertEquals(listOf("row t", "row l", "row c", "row bose_peers"), page.snapshot.settings.map { it.id })
        assertEquals(10, page.snapshot.setting<Level>("row l").value)
        assertNull(page.snapshot.setting<Choice>("row c").value)
        val hosts = page.snapshot.setting<Hosts>("row bose_peers").devices
        assertEquals("not this phone", listOf(emptyList(), listOf(HostAction.FORGET)), hosts.map { it.actions })
        assertNull(page.ask("row bose_peers", listOf(hosts[0].key, HostAction.FORGET.wire)))
        assertNull(page.ask("row bose_peers", listOf(hosts[1].key, HostAction.DISCONNECT.wire)))
        assertTrue(((page.ask("row bose_peers", listOf(hosts[1].key, HostAction.FORGET.wire)) as Ask.Change).change as SettingChange.Remove).let { it.key == "bose_peers" })
    }
}
