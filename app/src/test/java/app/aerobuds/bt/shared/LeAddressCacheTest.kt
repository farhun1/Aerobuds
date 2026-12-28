package app.aerobuds.bt.shared

import io.github.omegadestroyer.pairfree.bluetooth.Brand
import io.github.omegadestroyer.pairfree.brands.LeTarget
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

private const val PAIRED = "AA:BB:CC:DD:EE:01"
private const val MINUTE = 60_000L

class LeAddressCacheTest {
    private class Found(override val addressTypeName: String?) : LeTarget {
        override val address = "11:22:33:44:55:66"
    }

    private val cache = LeAddressCache()

    private fun put(type: String?) = Found(type).also { cache.put(Brand.JBL, PAIRED, "Tune", it, now = MINUTE) }

    @Test fun aPublicAddressStays() {
        val found = put("public")
        assertSame(found, cache.get(Brand.JBL, PAIRED.lowercase(), "Tune", now = 1_000_000 * MINUTE))
    }

    @Test fun anyOtherIsForgottenAfterTenMinutes() {
        for (type in listOf("random", "unknown", null)) {
            val found = put(type)
            assertSame(found, cache.get(Brand.JBL, PAIRED, "Tune", now = 11 * MINUTE))
            assertNull(cache.get(Brand.JBL, PAIRED, "Tune", now = 11 * MINUTE + 1))
            assertNull(cache.get(Brand.JBL, PAIRED, "Tune", now = MINUTE))
        }
    }

    @Test fun anAnonymousAddressIsNotKeptAndDropsTheOldOne() {
        put("public")
        put("anonymous")
        assertNull(cache.get(Brand.JBL, PAIRED, "Tune", now = MINUTE))
    }

    @Test fun itIsOnlyForTheSameEarbuds() {
        val found = put("public")
        assertNull(cache.get(Brand.QCY, PAIRED, "Tune", now = MINUTE))
        assertNull(cache.get(Brand.JBL, "AA:BB:CC:DD:EE:02", "Tune", now = MINUTE))
        assertSame(found, cache.get(Brand.JBL, PAIRED, "Tune", now = MINUTE))
        assertNull(cache.get(Brand.JBL, PAIRED, "Flex", now = MINUTE))
    }

    @Test fun removedIsGone() {
        put("public")
        cache.remove(Brand.JBL, PAIRED)
        assertNull(cache.get(Brand.JBL, PAIRED, "Tune", now = MINUTE))
    }
}
