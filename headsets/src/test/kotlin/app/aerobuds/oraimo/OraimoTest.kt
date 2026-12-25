package app.aerobuds.oraimo

import app.aerobuds.headset.*
import org.junit.Assert.*
import org.junit.Test

class OraimoTest {
    /** Earphones that keep what they are told. */
    private class Earphones(val keeps: Boolean = true) {
        val items = mutableMapOf(
            Ab.BATTERY to hex("321E49"), Ab.FIRMWARE to bytes(4, 0, 0, 0), Ab.NOISE to bytes(2),
            Ab.GAME_MODE to bytes(0), Ab.EQUALIZER to bytes(10, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0), Ab.PACKET_SIZE to bytes(0xF0),
        )

        fun answer(m: ByteArray): List<ByteArray> {
            val data = m.copyOfRange(5, m.size)
            fun reply(d: ByteArray) = listOf(bytes(m.u(0), m.u(1), Ab.ANSWER, 0, d.size) + d)
            fun keep(item: Int): List<ByteArray> { if (keeps) items[item] = data; return reply(bytes(0)) }
            return when (m.u(1)) {
                Ab.READ -> reply(Ab.items(data).keys.fold(ByteArray(0)) { all, i -> items[i]!!.let { all + bytes(i, it.size) + it } })
                Ab.SET_NOISE -> keep(Ab.NOISE)
                Ab.SET_GAME_MODE -> keep(Ab.GAME_MODE)
                Ab.SET_EQUALIZER -> keep(Ab.EQUALIZER)
                else -> emptyList()
            }
        }
    }

    private fun <T> connected(earphones: Earphones, use: (OraimoHeadset, FakeDevice) -> T): T {
        val device = FakeDevice(earphones::answer)
        val h = OraimoHeadset(device.wire, replyMs = 300, settleMs = 0)
        h.start()
        return use(h, device).also { h.close() }
    }

    @Test fun showsWhatTheEarphonesReport() = connected(Earphones()) { h, device ->
        assertArrayEquals(hex("0027010002FF00"), device.sent[0])
        assertEquals(listOf(Cell(Part.LEFT, 50, false), Cell(Part.RIGHT, 30, false), Cell(Part.CASE, 73, false)), h.snapshot.battery)
        assertEquals(2, h.snapshot.setting<Choice>("noise").value)
        assertEquals(listOf("noise", "preset", "game"), h.snapshot.settings.map { it.id })
    }

    @Test fun changes() = connected(Earphones()) { h, device ->
        assertNull(h.set("preset", listOf(3)))
        assertArrayEquals(hex("20 01 00 0C 0A 03 03 02 FD FE 03 02 05 00 00 00"), device.sent[2].drop(1).toByteArray())
        assertNull(h.set("preset", listOf(6)))
        assertEquals("custom starts from what was heard", listOf(3, 2, -3, -2, 3, 2, 5), h.snapshot.setting<Bands>("gains").gains)
        assertNull(h.set("gains", listOf(1, 2, 3, 4, 5, 6, -7)))
        assertEquals(listOf(1, 2, 3, 4, 5, 6, -7), h.snapshot.setting<Bands>("gains").gains)
        assertNull(h.set("game", listOf(1)))
        assertNull(h.set("noise", listOf(1)))
        assertArrayEquals(hex("2C 01 00 01 01"), device.sent[device.sent.size - 2].drop(1).toByteArray())
    }

    @Test fun ignoredChangesAreReported() = connected(Earphones(keeps = false)) { h, _ ->
        assertNotNull(h.set("noise", listOf(1)))
        assertEquals(2, h.snapshot.setting<Choice>("noise").value)
    }

    @Test fun changedOnTheEarphones() = connected(Earphones()) { h, device ->
        device.say(bytes(1, Ab.REPORT, Ab.NEWS, 0, 3, Ab.NOISE, 1, 0))
        eventually { h.snapshot.setting<Choice>("noise").value == 0 }
    }

    @Test fun anySplitGivesTheSameMessages() {
        // The second message comes in two parts.
        val stream = hex("00270200 03 0C0102") + hex("01270210 02 0103") + hex("01270211 03 321E49")
        for (cut in 0..stream.size) {
            val r = Ab.Reader()
            val got = r.feed(stream.copyOf(cut)) + r.feed(stream.copyOfRange(cut, stream.size))
            assertEquals("cut $cut", listOf("0C0102", "0103321E49"), got.map { p -> p.data.joinToString("") { "%02X".format(it) } })
        }
        val random = java.util.Random(1)
        repeat(3000) { ByteArray(random.nextInt(60)).also(random::nextBytes).let { Ab.Reader().feed(it); Ab.items(it) } }
    }

    @Test fun silentEarphonesFail() {
        val h = OraimoHeadset(FakeDevice { emptyList() }.wire, replyMs = 20, settleMs = 0)
        assertThrows(java.io.IOException::class.java) { h.start() }
        h.close()
    }
}
