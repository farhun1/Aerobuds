// From PairFree (https://github.com/Omega-Destroyer/PairFree), GPL-3.0-or-later, adapted.
package app.aerobuds.bt.shared

import io.github.omegadestroyer.pairfree.protocol.qcy.QcyAdvert
import io.github.omegadestroyer.pairfree.protocol.tozo.TozoAdvert

// Which of the adverts a scan hears are the paired earbuds'. [T] is the device that sent one. The adverts come on another thread than the
// one that reads the result.

/** Earbuds with the paired address itself for certain, else the only ones with one of the model's [names]: never a guess between several. */
internal class NameMatch<T : Any>(private val names: List<String>, private val address: String) {
    private val byName = mutableMapOf<String, T>()

    /** [device] once it is certain. */
    @Synchronized fun offer(sender: String, name: String?, device: T): T? {
        if (sender.equals(address, ignoreCase = true)) return device
        if (name != null && names.any { it.equals(name, ignoreCase = true) }) byName[sender] = device
        return null
    }

    @Synchronized fun only(): T? = byName.values.singleOrNull()
}

/** QCY's advert that carries the paired address. One without a battery comes from closed earbuds, so it counts only when no other comes. */
internal class QcyMatch<T : Any>(private val address: String) {
    private var closed: Pair<T, QcyAdvert>? = null

    @Synchronized fun offer(data: ByteArray, device: T): Pair<T, QcyAdvert>? {
        val advert = QcyAdvert.parse(data)?.takeIf { it.matches(address) } ?: return null
        if (advert.hasBattery) return device to advert
        if (closed == null) closed = device to advert
        return null
    }

    @Synchronized fun closed(): Pair<T, QcyAdvert>? = closed
}

/** The TOZO charging case of the product [id] that is heard loudest, so the nearest one, some time after the first was heard. */
internal class TozoCaseMatch<T : Any>(private val id: String) {
    private val heard = mutableMapOf<String, Pair<T, Int>>()
    private var decideAt = Long.MAX_VALUE

    @Synchronized fun offer(record: ByteArray, sender: String, loudness: Int, device: T, now: Long): T? {
        val advert = TozoAdvert.parse(record) ?: return null
        if (!advert.id.equals(id, ignoreCase = true) || advert.batch.toIntOrNull(16) !in 9..12) return null
        if (heard.isEmpty()) decideAt = now + SETTLE_MS
        heard[sender] = device to loudness
        return if (now >= decideAt) loudest() else null
    }

    @Synchronized fun loudest(): T? = heard.values.maxByOrNull { it.second }?.first

    private companion object {
        const val SETTLE_MS = 1_500L
    }
}
