package app.aerobuds.fastpair

import app.aerobuds.headset.Wire
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class FastPairTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    // Example messages from the public specification.
    private val battery = bytes(3, 3, 0, 3, 0x57, 0x41, 0x7F)
    private val noise = bytes(8, 0x13, 0, 4, 2, 0b11101000, 0b11101000, 0b01000000)

    @Test fun specificationExamples() {
        val all = Fp.Reader().feed(battery + noise)
        assertEquals(Fp.Battery(Fp.Cell(87, false), Fp.Cell(65, false), null), Fp.battery(all[0].data))
        assertEquals(Fp.Noise.ADAPTIVE, Fp.noise(all[1].data))
        assertArrayEquals(bytes(4, 1, 0, 2, 1, 0x3C), Fp.frame(4, 1, bytes(1, 0x3C)))
    }

    @Test fun anySplitGivesTheSameMessages() {
        val stream = battery + bytes(3, 5, 0, 0) + noise
        for (cut in 0..stream.size) {
            val r = Fp.Reader()
            val got = r.feed(stream.copyOf(cut)) + r.feed(stream.copyOfRange(cut, stream.size))
            assertEquals("cut $cut", listOf(3 to 3, 3 to 5, 8 to 0x13), got.map { it.group to it.code })
        }
    }

    @Test fun oversizedMessageIsSkippedAndBadPayloadsAreIgnored() {
        val r = Fp.Reader()
        assertTrue(r.feed(bytes(9, 9, 0xFF, 0xFF) + ByteArray(0xFFFF)).isEmpty())
        assertEquals(1, r.feed(battery).size)
        assertNull(Fp.battery(bytes()))
        assertNull(Fp.battery(bytes(0x7F)))
        assertEquals(Fp.Battery(Fp.Cell(50, true), null, null), Fp.battery(bytes(0x80 or 50)))
        assertNull(Fp.battery(bytes(0x7F, 0xFF, 0x7F)))
        assertNull(Fp.noise(bytes(2, 0, 0, 0)))
        assertNull(Fp.noise(bytes(2)))
        val random = java.util.Random(1)
        repeat(3000) {
            val d = ByteArray(random.nextInt(60)).also(random::nextBytes)
            Fp.Reader().feed(d); Fp.battery(d); Fp.noise(d); Fp.firmware(d)
        }
    }

    @Test fun singleUnitHasOneBatteryCell() {
        val cell = Fp.Cell(50, false)
        assertEquals(listOf("Battery"), FpHeadset.cells(Fp.Battery(cell, null, null)).map { it.part.label })
        assertEquals(listOf("Left", "Case"), FpHeadset.cells(Fp.Battery(cell, null, cell)).map { it.part.label })
        assertEquals(listOf("Right"), FpHeadset.cells(Fp.Battery(null, cell, null)).map { it.part.label })
    }

    /** Earphones that answer every ring request with [reply]. */
    private fun ring(first: ByteArray, reply: ByteArray, left: Boolean, right: Boolean): Pair<String?, List<Byte>> {
        val toApp = PipedOutputStream()
        val input = PipedInputStream(toApp, 4096)
        val sent = ByteArrayOutputStream()
        val ready = CountDownLatch(1)
        val out = object : java.io.OutputStream() {
            override fun write(b: Int) = Unit
            override fun write(b: ByteArray) {
                if (b[0] == 4.toByte()) { sent.write(b); toApp.write(reply); toApp.flush() }
            }
        }
        val h = FpHeadset(Wire(input, out, input, changed = { ready.countDown() }))
        h.start()
        toApp.write(first); toApp.flush()
        assertTrue(ready.await(5, TimeUnit.SECONDS))
        return (h.ring(left, right) to sent.toByteArray().toList()).also { h.close() }
    }

    @Test fun ringing() {
        val ack = bytes(0xFF, 1, 0, 4, 4, 1, 1, 0x3C)
        assertEquals(null to bytes(4, 1, 0, 2, 2, 60).toList(), ring(battery, ack, left = true, right = false))
        assertEquals(null to bytes(4, 1, 0, 2, 3, 60).toList(), ring(battery, ack, left = true, right = true))
        assertEquals(null to bytes(4, 1, 0, 1, 0).toList(), ring(battery, ack, left = false, right = false))
        val single = bytes(3, 3, 0, 3, 50, 0x7F, 0x7F)
        assertEquals(null to bytes(4, 1, 0, 2, 1, 60).toList(), ring(single, ack, left = true, right = true))
        assertEquals("The earphones are busy", ring(battery, bytes(0xFF, 2, 0, 3, 1, 4, 1), left = true, right = true).first)
    }
}
