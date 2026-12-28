// From PairFree (https://github.com/Omega-Destroyer/PairFree), GPL-3.0-or-later, adapted.
package app.aerobuds.bt.shared

import io.github.omegadestroyer.pairfree.bluetooth.Brand
import io.github.omegadestroyer.pairfree.brands.LeTarget
import java.util.concurrent.ConcurrentHashMap

/**
 * Where a scan found the LE side of paired earbuds, so that a reconnect can skip the scan. In memory only: the app never
 * writes addresses to the disk. Times are milliseconds of any clock that only goes forward.
 */
internal class LeAddressCache {
    private class Entry(val model: String?, val target: LeTarget, val until: Long)

    private val entries = ConcurrentHashMap<Pair<Brand, String>, Entry>()

    fun put(brand: Brand, address: String, model: String?, target: LeTarget, now: Long) {
        // An anonymous address is gone at once, and any other but a public one may be changed by the earbuds every few minutes.
        val lasts = when (target.addressTypeName) {
            "public" -> Long.MAX_VALUE - now
            "anonymous" -> return remove(brand, address)
            else -> CHANGING_MS
        }
        entries[key(brand, address)] = Entry(model, target, now + lasts)
    }

    fun get(brand: Brand, address: String, model: String?, now: Long): LeTarget? {
        val entry = entries[key(brand, address)] ?: return null
        if (entry.model == model && now <= entry.until) return entry.target
        remove(brand, address)
        return null
    }

    fun remove(brand: Brand, address: String) {
        entries.remove(key(brand, address))
    }

    private fun key(brand: Brand, address: String) = brand to address.uppercase()

    private companion object {
        const val CHANGING_MS = 10 * 60 * 1000L
    }
}
