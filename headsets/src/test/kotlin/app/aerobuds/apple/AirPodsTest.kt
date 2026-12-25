package app.aerobuds.apple

import app.aerobuds.headset.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The packets are ones that real AirPods Pro, Pro 2 and Pro 3 sent, as published by the LibrePods and CAPod projects. */
class AirPodsTest {
    private fun hex(s: String) = s.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()
    private fun data(s: String) = Aap.messages(hex(s)).single().data

    private val greeting = "01 00 04 00 00 00 01 00 03 00 00 00 00 00 00 00 00 00"
    private val outOfCase = "04 00 04 00 04 00 03 02 01 4D 02 01 04 01 50 02 01 08 01 00 04 01"

    @Test fun battery() {
        assertEquals(listOf(Cell(Part.LEFT, 80, false), Cell(Part.RIGHT, 77, false)), Aap.battery(data(outOfCase)))
        assertEquals(
            listOf(Cell(Part.LEFT, 80, true), Cell(Part.RIGHT, 79, true), Cell(Part.CASE, 48, true)),
            Aap.battery(data("04 00 04 00 04 00 03 04 01 50 05 01 02 01 4F 05 01 08 01 30 01 01")),
        )
        assertEquals(emptyList<Cell>(), Aap.battery(data("04 00 04 00 04 00 01 08 01 7F 02 01")))
        assertNull(Aap.battery(data("04 00 04 00 04 00 03 02 01 64")))
    }

    @Test fun greetingIsRecognised() {
        assertEquals(true, Aap.greeted(hex(greeting)))
        assertEquals(false, Aap.greeted(hex("01 00 04 00 01 00")))
        assertNull(Aap.greeted(hex(outOfCase)))
        assertTrue(Aap.messages(hex(greeting)).isEmpty())
    }

    @Test fun joinedMessagesAreSeparated() {
        val all = Aap.messages(hex("$outOfCase 04 00 04 00 06 00 00 01 04 00 04 00 09 00 0D 02 00 00 00 04 00 04 00 2B 00 01 22"))
        assertEquals(listOf(4, 6, 9, 0x2B), all.map { it.op })
        assertEquals(Aap.Place.EAR to Aap.Place.OUT, Aap.worn(all[1].data))
        assertEquals(listOf<Byte>(0x0D, 2, 0, 0, 0), all[2].data.toList())
    }

    private val info = "04 00 04 00 1D 00 02 DF 00 04 00 " +
        "41 69 72 50 6F 64 73 20 50 72 6F 00 41 33 30 34 38 00 41 70 70 6C 65 20 49 6E 63 2E 00 53 45 52 49 41 4C 00 " +
        "38 31 2E 32 36 37 35 30 30 30 30 37 35 30 30 30 30 30 30 2E 36 30 38 32 00 31 2E 30 2E 30 00"

    @Test fun infoNeverHoldsANameOrSerial() {
        assertEquals(Aap.Info("A3048", "81.2675000075000000.6082"), Aap.info(data(info)))
        assertEquals("AirPods Pro 2 (USB-C)", Aap.modelName("A3048"))
        // One field missing: everything moves up by one.
        assertNull(Aap.info(data(info.replace("41 33 30 34 38 00 ", ""))))
    }

    @Test fun equalizer() {
        val packet = "04 00 04 00 63 00 05 00 01 02 3C 32 28"
        val eq = Aap.Equalizer(true, 60, 50, 40)
        assertEquals(eq, Aap.equalizer(data(packet)))
        assertArrayEquals(hex(packet), Aap.equalizer(eq))
        assertEquals(false, Aap.equalizer(data("04 00 04 00 63 00 05 00 01 01 32 32 32"))!!.on)
        assertNull(Aap.equalizer(data("04 00 04 00 63 00 05 00 01 00 32 32 32")))
    }

    @Test fun rubbishIsIgnored() {
        val random = java.util.Random(1)
        repeat(5000) {
            val d = ByteArray(random.nextInt(60)).also(random::nextBytes)
            val op = listOf(4, 6, 9, 0x1D, 0x63).random(kotlin.random.Random(it))
            Aap.messages(hex("04 00 04 00") + byteArrayOf(op.toByte(), 0) + d).forEach { m ->
                Aap.battery(m.data); Aap.worn(m.data); Aap.equalizer(m.data); Aap.info(m.data)
            }
            Aap.greeted(d)
        }
    }

    /** AirPods that answer the greeting, report [reports] when asked to, and answer a mode change with [onMode]. */
    private inner class Pods(val reports: List<String>, val onMode: (Int) -> List<String> = { emptyList() }) {
        private val toApp = LinkedBlockingQueue<ByteArray>()
        val sent = mutableListOf<String>()
        var closed = 0
        private val input = object : InputStream() {
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray): Int = toApp.take().let { it.copyInto(b); if (it.isEmpty()) -1 else it.size }
        }
        private val output = object : OutputStream() {
            override fun write(b: Int) = throw UnsupportedOperationException()
            override fun write(b: ByteArray) {
                sent += b.joinToString(" ") { "%02X".format(it) }
                if (b[0] == 0.toByte()) say(greeting)
                if (b.size == 10 && b[8] == 0xFF.toByte()) reports.forEach(::say)
                if (b.size == 11 && b[6] == 0x0D.toByte()) onMode(b[7].toInt()).forEach(::say)
            }
        }
        val log = mutableListOf<String>()
        val headset = AirHeadset(
            Wire(input, output, { toApp.add(ByteArray(0)) }, log = { synchronized(log) { log += it } }, lost = { closed++ }), replyMs = 300, modeMs = 300,
        )
        fun say(packet: String) = toApp.add(if (packet.isEmpty()) ByteArray(0) else hex(packet))
        fun until(done: () -> Boolean) {
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!done()) { assertTrue("timed out", System.nanoTime() < end); Thread.sleep(5) }
        }
    }

    private fun mode(v: Int) = "04 00 04 00 09 00 0D %02X 00 00 00".format(v)
    private fun setting(id: Int, a: Int, b: Int = 0) = "04 00 04 00 09 00 %02X %02X %02X 00 00".format(id, a, b)

    @Test fun connectingReadsWhatTheAirPodsReport() {
        val pods = Pods(listOf(outOfCase, mode(2), setting(0x2E, 0x32), setting(0x28, 2), setting(0x1F, 0x50, 0x50), info))
        val h = pods.headset
        h.start()
        pods.until { h.state.info != null }
        assertEquals("00 00 04 00 01 00 02 00 00 00 00 00 00 00 00 00", pods.sent[0])
        assertEquals("04 00 04 00 4D 00 D7 00 00 00 00 00 00 00", pods.sent[1])
        assertEquals("04 00 04 00 0F 00 FF FF FF FF", pods.sent.last())
        assertEquals(Aap.Mode.CANCELLING, h.state.mode)
        assertEquals(4, h.state.modes.size)
        assertEquals(false, h.state.switch(0x28))
        assertEquals(80, h.state.value(Aap.CHIME_VOLUME))
        assertNull(h.state.allowOff)
        assertNull(h.state.switch(0x26))
        assertFalse(synchronized(pods.log) { pods.log.joinToString() }.contains("53 45 52"))
        h.close()
        assertEquals(0, pods.closed)
    }

    @Test fun modeChangeCountsOnlyWhenConfirmed() {
        // Some briefly report "Off" before the mode that was asked for.
        val good = Pods(listOf(mode(2))) { listOf(mode(1), mode(it)) }
        good.headset.start()
        assertNull(good.headset.setMode(Aap.Mode.TRANSPARENCY))
        assertEquals(mode(3), good.sent.last())
        assertEquals(Aap.Mode.TRANSPARENCY, good.headset.state.mode)

        val refuses = Pods(listOf(mode(2), "04 00 04 00 06 00 00 01")) { listOf(mode(2)) }
        refuses.headset.start()
        refuses.until { refuses.headset.state.worn != null }
        assertTrue("Allow Off" in refuses.headset.setMode(Aap.Mode.OFF)!!)
        assertEquals(Aap.Mode.CANCELLING, refuses.headset.state.mode)
        assertEquals(false, refuses.headset.state.allowOff)
        assertNull(refuses.headset.setSwitch(Aap.ALLOW_OFF, true))
        assertEquals(setting(0x34, 1), refuses.sent.last())
        assertEquals(true, refuses.headset.state.allowOff)

        val inCase = Pods(listOf(mode(2), "04 00 04 00 06 00 02 02"))
        inCase.headset.start()
        inCase.until { inCase.headset.state.worn != null }
        assertTrue("Wear" in inCase.headset.setMode(Aap.Mode.OFF)!!)
        listOf(good, refuses, inCase).forEach { it.headset.close() }
    }

    @Test fun otherSettingsFollowWhatTheAirPodsSay() {
        val pods = Pods(listOf(setting(0x28, 2)))
        val h = pods.headset
        h.start()
        assertNull(h.setSwitch(0x28, true))
        assertEquals(setting(0x28, 1), pods.sent.last())
        assertEquals(true, h.state.switch(0x28))
        pods.say(setting(0x28, 2))
        pods.until { h.state.switch(0x28) == false }
        val count = pods.sent.size
        assertNotNull("never reported, so never sent", h.setSwitch(0x26, true))
        assertNotNull(h.setEqualizer(Aap.Equalizer(true, 50, 50, 50)))
        assertEquals(count, pods.sent.size)
        pods.say("")
        pods.until { pods.closed == 1 }
    }

    @Test fun silentAirPodsAreAnError() {
        val pods = Pods(emptyList())
        assertThrows(IOException::class.java) { pods.headset.start() }
        pods.headset.close()
    }

    @Test fun screenLogic() {
        fun cycle(mask: Int) = Steps("cycle", Aap.Mode.entries.map { Option(it.bit, it.label) }, mask, least = 2)
        assertNull(cycle(6).with(Aap.Mode.TRANSPARENCY.bit, false))
        assertEquals(14, cycle(6).with(Aap.Mode.ADAPTIVE.bit, true))
        assertEquals(6, cycle(14).with(Aap.Mode.ADAPTIVE.bit, false))
        assertEquals("One in your ear", wornText(Aap.Place.EAR to Aap.Place.CASE, false))
        assertEquals("In the case", wornText(Aap.Place.CASE to Aap.Place.CASE, false))
        assertEquals("Not worn", wornText(Aap.Place.OUT to Aap.Place.OUT, true))
    }

    @Test fun everyControlSendsWhatItShows() {
        val pods = Pods(listOf(mode(2), setting(0x34, 2), setting(0x1A, 6), setting(0x16, 1, 5), setting(0x24, 0x20, 3), setting(0x17, 0), "04 00 04 00 63 00 05 00 01 02 3C 32 28"))
        val h = pods.headset
        h.start()
        pods.until { h.state.equalizer != null }
        fun find(id: String) = h.snapshot.sections.flatMap { it.controls }.filterIsInstance<Setting>().single { it.id == id }
        assertEquals(listOf("Noise control", "AirPods equalizer", "Press and hold", "Press and hold steps through", "Press speed", "Buttons during a call"), h.snapshot.sections.map { it.title })
        assertEquals(5, (find("hold left") as Choice).value)
        for ((id, value, sent) in listOf(
            Triple("hold left", 1, setting(0x16, 1, 1)), Triple("hold right", 5, setting(0x16, 5, 1)), Triple("calls", 2, setting(0x24, 0x20, 2)),
            Triple("choice 23", 2, setting(0x17, 2)), Triple("cycle", 7, setting(0x1A, 7)), Triple("switch 52", 1, setting(0x34, 1)),
            Triple("eq mid", 70, "04 00 04 00 63 00 05 00 01 02 3C 46 28"),
        )) {
            assertNull(id, h.set(id, listOf(value)))
            assertEquals(id, sent, pods.sent.last())
        }
        assertNotNull(h.set("nonsense", listOf(1)))
        h.close()
    }
}
