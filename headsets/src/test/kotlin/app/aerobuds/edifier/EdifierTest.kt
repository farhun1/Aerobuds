package app.aerobuds.edifier

import app.aerobuds.headset.*
import org.junit.Assert.*
import org.junit.Test

class EdifierTest {
    /** A headset that keeps what it is told. */
    private class Fake(val form: Ed.Form, val masked: Boolean, val answers: MutableMap<Int, ByteArray>, val hangsUpAt: Int? = null) {
        val asked = mutableListOf<Int>()
        lateinit var device: FakeDevice

        fun answer(packet: ByteArray): List<ByteArray> {
            // What this app sends differs from an answer only in the first byte, and so in the checksum.
            if (packet.u(0) != 0xAA || (packet.u(1) == 0xEC) != (form == Ed.Form.NEW)) return emptyList()
            val m = form.message(packet)
            assertArrayEquals(packet, Ed.frame(form, m.command, m.data))
            asked += m.command
            if (m.command == hangsUpAt) { device.hangUp(); return emptyList() }
            val d = if (masked) Ed.mask(m.data) else m.data
            val question = mapOf(Ed.SET_NOISE to Ed.NOISE, Ed.SET_PRESET to Ed.PRESET, Ed.SET_GAME to Ed.GAME, Ed.SET_WEAR to Ed.WEAR, Ed.SET_TIMER to Ed.TIMER, Ed.SET_BUTTON to Ed.BUTTON, Ed.SET_TONE to Ed.TONE, Ed.SET_LDAC to Ed.LDAC)[m.command]
            if (question != null) answers[question] = if (question == Ed.NOISE && form == Ed.Form.OLD && d.size == 1) d + bytes(6) else d
            if (m.command == Ed.STOP_TIMER) answers[Ed.TIMER] = bytes(0)
            val reply = if (question != null || m.command == Ed.STOP_TIMER) bytes(1) else if (m.command == Ed.HELLO) ByteArray(21) else answers[m.command] ?: return emptyList()
            return listOf(Ed.reply(form, m.command, if (masked) Ed.mask(reply) else reply))
        }
    }

    private fun <T> connected(name: String, fake: Fake, use: (EdifierHeadset) -> T): T {
        fake.device = FakeDevice(fake::answer)
        val h = EdifierHeadset(fake.device.wire, name, replyMs = 100, settleMs = 1)
        h.start()
        return use(h).also { h.close() }
    }

    private fun gold() = Fake(Ed.Form.OLD, false, mutableMapOf(
        Ed.BATTERY to bytes(77), Ed.NOISE to bytes(1, 6), Ed.GAME to bytes(0), Ed.FIRMWARE to bytes(3, 0, 2), Ed.PRESET to bytes(0),
        Ed.BUTTON to bytes(0x0A, 6), Ed.TIMER to bytes(0), Ed.TONE to bytes(7), Ed.LDAC to bytes(0),
    ))

    /** Recorded from a W820NB, a W860NB Pro and a FitBuds Turbo. */
    @Test fun recordedPackets() {
        assertArrayEquals(hex("AA02C1012187"), Ed.frame(Ed.Form.OLD, Ed.SET_NOISE, bytes(1)))
        assertArrayEquals(hex("AA03C103092193"), Ed.frame(Ed.Form.OLD, Ed.SET_NOISE, bytes(3, 9)))
        assertArrayEquals(hex("AA03F10A0621C7"), Ed.frame(Ed.Form.OLD, Ed.SET_BUTTON, bytes(0x0A, 6)))
        assertArrayEquals(hex("AA03D100B4224B"), Ed.frame(Ed.Form.OLD, Ed.SET_TIMER, bytes(0, 180)))
        assertArrayEquals(hex("AA01D22196"), Ed.frame(Ed.Form.OLD, Ed.STOP_TIMER))
        assertArrayEquals(hex("AAECD80000 6E"), Ed.frame(Ed.Form.NEW, Ed.HELLO))
        assertArrayEquals(hex("AAECC10002B5A6B4"), Ed.frame(Ed.Form.NEW, Ed.SET_NOISE, Ed.mask(bytes(0x10, 3))))
        assertArrayEquals(hex("AAECC10002 1B01 75"), Ed.frame(Ed.Form.NEW, Ed.SET_NOISE, bytes(0x1B, 1)))
        fun read(form: Ed.Form, packet: String) = Ed.Reader().feed(hex(packet), form).single().let { it.command to it.data.toList() }
        assertEquals(Ed.BATTERY to bytes(0x4D).toList(), read(Ed.Form.OLD, "BB02D04D21F3"))
        assertEquals("some answers start differently", 0xC4 to bytes(0).toList(), read(Ed.Form.OLD, "CC02C40021AB"))
        assertEquals(Ed.EARBUDS to bytes(3, 100, 100, 0, 3, 0x11).toList(), read(Ed.Form.NEW, "BBECF20006 036464000311 7E"))
    }

    @Test fun olderHeadphones() {
        val fake = gold()
        connected("EDIFIER W820NB 双金标版", fake) { h ->
            assertEquals(listOf(Cell(Part.SINGLE, 77, false)), h.snapshot.battery)
            assertNull(h.set("noise", listOf(1)))
            assertNull(h.set("ambient", listOf(-3)))
            assertArrayEquals(bytes(3, 3), fake.answers[Ed.NOISE])
            assertNull(h.set("noise", listOf(2)))
            assertNull(h.set("preset", listOf(3)))
            assertNull(h.set("game", listOf(1)))
            assertNull(h.set("button", listOf(7)))
            assertNull(h.set("timer", listOf(180)))
            assertNull(h.set("tone", listOf(3)))
            assertNull(h.set("ldac", listOf(2)))
            fake.asked.clear()
            assertNull(h.set("timer", listOf(0)))
            assertFalse("a time of 0 would switch it off", Ed.SET_TIMER in fake.asked)
            assertTrue(h.snapshot.sections.any { it.controls == listOf(Note("3.0.2")) })
        }
    }

    @Test fun newerHeadsetsMaskedOrNot() {
        for (masked in listOf(true, false)) {
            val fake = Fake(Ed.Form.NEW, masked, mutableMapOf(Ed.EARBUDS to hex("03 3B 3C 00 03 11"), Ed.NOISE to bytes(0x17, 1), Ed.GAME to bytes(0), Ed.WEAR to bytes(1), Ed.FIRMWARE to bytes(1, 2, 3)))
            connected("EDIFIER X5 Pro", fake) { h ->
                assertEquals("a case that is not there is not at 0 %", listOf(Cell(Part.LEFT, 59, false), Cell(Part.RIGHT, 60, false)), h.snapshot.battery)
                assertNull(h.set("noise", listOf(1)))
                assertArrayEquals(bytes(0x17, 2), fake.answers[Ed.NOISE])
                assertNull(h.set("noise", listOf(0)))
                assertArrayEquals(bytes(0x17, 3), fake.answers[Ed.NOISE])
                assertNull(h.set("wear", listOf(0)))
                assertNull(h.refresh())
                assertEquals(listOf("noise", "game", "wear"), h.snapshot.settings.map { it.id })
            }
        }
    }

    @Test fun strengthsAndScenes() {
        val fake = Fake(Ed.Form.NEW, true, mutableMapOf(Ed.BATTERY to bytes(60), Ed.NOISE to bytes(0x1B, 5, 4), Ed.GAME to bytes(0, 6), Ed.PRESET to bytes(4)))
        connected("EDIFIER W830NB", fake) { h ->
            assertEquals(60, h.snapshot.battery.single().percent)
            assertEquals(-2, h.snapshot.setting<Level>("ambient").value)
            assertNull(h.set("noise", listOf(2)))
            assertNull(h.set("strength", listOf(3)))
            assertNull(h.set("noise", listOf(0)))
            assertNull(h.set("noise", listOf(2)))
            assertEquals("what it was before", 3, h.snapshot.setting<Choice>("strength").value)
            assertNull(h.set("game", listOf(1)))
            assertArrayEquals("the rest goes back unchanged", bytes(1, 6), fake.answers[Ed.GAME])
        }
    }

    @Test fun nothingIsGuessed() {
        val unknown = Fake(Ed.Form.NEW, true, mutableMapOf(Ed.EARBUDS to bytes(1, 80, 255, 40), Ed.NOISE to bytes(0x2B, 1), Ed.PRESET to bytes(1)))
        connected("EDIFIER NeoBuds Pro 9", unknown) { h ->
            assertEquals(listOf(Cell(Part.LEFT, 80, false), Cell(Part.CASE, 40, false)), h.snapshot.battery)
            assertEquals("unknown numbers for the noise modes", emptyList<Setting>(), h.snapshot.settings)
            assertFalse("presets differ between models", Ed.PRESET in unknown.asked)
        }
        val clip = Fake(Ed.Form.NEW, true, mutableMapOf(Ed.EARBUDS to bytes(3, 80, 70, 40), Ed.GAME to bytes(1)), hangsUpAt = Ed.NOISE)
        connected("EDIFIER FitClip Ultra", clip) { h -> assertEquals(listOf("game"), h.snapshot.settings.map { it.id }) }
        connected("EDIFIER Old Earbuds", gold()) { h -> assertEquals(77, h.snapshot.battery.single().percent) }
    }

    @Test fun aQuestionThatEndsTheLinkIsNotAskedTwice() {
        fun fake() = Fake(Ed.Form.NEW, true, mutableMapOf(Ed.EARBUDS to bytes(3, 80, 70, 40)), hangsUpAt = Ed.GAME)
        assertThrows(java.io.IOException::class.java) { connected("EDIFIER Touchy", fake()) {} }
        connected("EDIFIER Touchy", fake()) { h -> assertEquals(3, h.snapshot.battery.size) }
        Edifier.refused.clear()

        // Closing the page in the middle of a question says nothing about the question.
        lateinit var h: EdifierHeadset
        val closing = fake().also { it.answers.clear(); it.answers[Ed.EARBUDS] = bytes(3, 80, 70, 40) }
        closing.device = FakeDevice { p -> if (Ed.Form.NEW.message(p).command == Ed.GAME) { h.close(); emptyList() } else closing.answer(p) }
        h = EdifierHeadset(closing.device.wire, "EDIFIER Touchy", replyMs = 100, settleMs = 1)
        h.start()
        assertTrue(Edifier.refused.isEmpty())
    }

    @Test fun anySplitGivesTheSameMessages() {
        for (form in Ed.Form.entries) {
            val stream = hex("00BB") + Ed.reply(form, 0xD0, bytes(0xBB)) + Ed.reply(form, 0xCC, bytes(1, 2, 3))
            for (cut in 0..stream.size) {
                val r = Ed.Reader()
                val got = r.feed(stream.copyOf(cut), form) + r.feed(stream.copyOfRange(cut, stream.size), form)
                assertEquals("$form cut $cut", listOf(0xD0, 0xCC), got.map { it.command })
            }
        }
        val random = java.util.Random(1)
        repeat(3000) { ByteArray(random.nextInt(60)).also(random::nextBytes).let { d ->
            for (form in Ed.Form.entries) Ed.Reader().feed(d, form)
            for (old in listOf(true, false)) edifierSnapshot(EdifierState(EdifierModel.of("W830NB"), old, (0..255).associateWith { d }))
        } }
    }
}
