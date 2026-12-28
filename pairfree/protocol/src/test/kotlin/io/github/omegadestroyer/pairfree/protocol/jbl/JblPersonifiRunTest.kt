package io.github.omegadestroyer.pairfree.protocol.jbl

import io.github.omegadestroyer.pairfree.protocol.Setting
import io.github.omegadestroyer.pairfree.protocol.SettingChange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * PersoniFi's switch (docs/jbl/PROTOCOL.md section 4.14). The hearing test behind it is not in this copy. No JBL earbuds have answered any of this.
 */
class JblPersonifiRunTest {
    private fun model(name: String) = JblModels.ALL.first { it.name == name }

    private fun JblFrame.text() = bytes().joinToString("") { "%02x".format(it) }

    @Test
    fun modelsHaveTheTestWhereTheirEqCanTakeIt() {
        for (name in listOf("JBL LIVE FLEX", "JBL Tour One M3", "JBL Tune Beam 2")) assertTrue("personifi" in model(name).extras, name)
        assertTrue("personifi_open" in model("JBL Sense Pro").extras)
        assertTrue("personifi_open" in model("JBL Tune Flex 3").extras)
        assertFalse("personifi_open" in model("JBL LIVE FLEX").extras)
    }

    @Test
    fun theHarmanModelsSendA1() {
        val s = JblSession(model("JBL Tune Beam 2"))
        assertEquals(3, s.model.personifiVersion)
        assertTrue(s.start().any { it is JblPacket && it.command == JblCommand.PERSONIFI && it.sub == 1 })
    }

    @Test
    fun theSwitchIsReadFromTheReplyAndWrittenAsId1() {
        val s = JblSession(model("JBL LIVE FLEX"))
        s.receive(JblPacket(JblCommand.PERSONIFI, byteArrayOf(2, 1, 1, 2, 0, 3, 0, 5, 1, 6, 0xE8.toByte(), 3, 0, 0)))
        val row = s.groups.flatMap { it.settings }.first { it.key == "jbl_personifi" }
        assertEquals(Setting.Toggle("jbl_personifi", true), row)
        assertEquals("aaa10300" + "0100", s.change(SettingChange.Toggle("jbl_personifi", false))!!.single().text())
    }
}
