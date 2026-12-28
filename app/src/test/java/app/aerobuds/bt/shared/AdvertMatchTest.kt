package app.aerobuds.bt.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val PAIRED = "AA:BB:CC:DD:EE:01"

class AdvertMatchTest {
    @Test fun thePairedAddressIsCertainWhateverTheName() {
        val match = NameMatch<String>(listOf("Buds"), PAIRED)
        assertEquals("it", match.offer(PAIRED.lowercase(), null, "it"))
    }

    @Test fun aNameCountsOnlyWhenOneDeviceHasIt() {
        val match = NameMatch<String>(listOf("Buds", "Buds LE"), PAIRED)
        assertNull(match.offer("1", "Speaker", "speaker"))
        assertNull(match.only())
        assertNull(match.offer("2", "BUDS le", "mine"))
        match.offer("2", "Buds", "mine")
        assertEquals("mine", match.only())
        match.offer("3", "Buds", "a neighbour's")
        assertNull(match.only())
    }

    /** The earbuds at [PAIRED], with [battery] percent in the left one. */
    private fun qcy(battery: Int) = ByteArray(24).also {
        it[5] = battery.toByte()
        listOf(0xAA to 12, 0xBB to 11, 0xCC to 13, 0xDD to 16, 0xEE to 15, 0x01 to 14).forEach { (byte, at) -> it[at] = byte.toByte() }
    }

    @Test fun qcyTakesTheAdvertOfThePairedAddress() {
        val match = QcyMatch<String>(PAIRED)
        assertNull(QcyMatch<String>("AA:BB:CC:DD:EE:02").offer(qcy(80), "other"))
        assertNull(match.offer(ByteArray(3), "noise"))
        val (device, advert) = match.offer(qcy(80), "mine")!!
        assertEquals("mine", device)
        assertEquals(80, advert.left)
    }

    @Test fun qcyKeepsAClosedCaseForWhenNothingElseComes() {
        val match = QcyMatch<String>(PAIRED)
        assertNull(match.closed())
        assertNull(match.offer(qcy(0), "closed"))
        assertEquals("closed", match.closed()?.first)
    }

    /** A TOZO record: six address bytes, the product id, "WR" and the batch. */
    private fun tozo(id: Int, batch: Int) =
        byteArrayOf(2, 1, 6, 12, 0xFF.toByte(), 1, 2, 3, 4, 5, 6, id.toByte(), 'W'.code.toByte(), 'R'.code.toByte(), batch.toByte())

    @Test fun theLoudestTozoCaseWinsAfterAWhile() {
        val match = TozoCaseMatch<String>("2A")
        assertNull(match.offer(tozo(0x2A, 9), "1", -80, "far", now = 1_000))
        assertNull(match.offer(tozo(0x2A, 10), "2", -40, "near", now = 1_200))
        assertEquals("near", match.offer(tozo(0x2A, 9), "1", -80, "far", now = 2_500))
        assertEquals("near", match.loudest())
    }

    @Test fun earbudsAndOtherProductsAreNotTheCase() {
        val match = TozoCaseMatch<String>("2A")
        match.offer(tozo(0x2A, 1), "1", -40, "earbuds", now = 0)
        match.offer(tozo(0x2B, 9), "2", -40, "another case", now = 0)
        match.offer(ByteArray(4), "3", -40, "noise", now = 0)
        assertNull(match.loudest())
    }
}
