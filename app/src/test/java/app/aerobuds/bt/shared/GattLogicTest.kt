package app.aerobuds.bt.shared

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class GattLogicTest {
    @Test fun aFrameIsCutInOrder() {
        val frame = ByteArray(40) { it.toByte() }
        assertEquals(listOf(17, 17, 6), pieces(frame, 17).map { it.size })
        assertArrayEquals(frame, pieces(frame, 17).reduce(ByteArray::plus))
    }

    @Test fun aFrameThatFitsStaysWhole() {
        assertEquals(listOf(17), pieces(ByteArray(17), 17).map { it.size })
        assertEquals(listOf(0), pieces(ByteArray(0), 17).map { it.size })
    }

    @Test fun writeLengthIsReadHighByteFirst() {
        assertEquals(0xF4, writeLength(byteArrayOf(0, 0xF4.toByte())))
        assertEquals(512, writeLength(byteArrayOf(2, 0, 9)))
    }

    @Test fun aWriteLengthWithoutSenseIsIgnored() {
        assertNull(writeLength(byteArrayOf(5)))
        assertNull(writeLength(byteArrayOf(0, 0)))
        assertNull(writeLength(byteArrayOf(2, 1)))
    }

    @Test fun shortIdOfAStandardUuid() {
        assertEquals(0xFE2C, shortId(UUID.fromString("0000fe2c-0000-1000-8000-00805f9b34fb")))
        assertEquals(0x000A, shortId(UUID.fromString("0000000a-0000-1000-8000-00805f9b34fb")))
    }
}
