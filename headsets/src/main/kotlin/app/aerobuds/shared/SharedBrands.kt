package app.aerobuds.shared

import app.aerobuds.headset.Shape
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.brands.BrandSpec
import io.github.omegadestroyer.pairfree.brands.Brands
import io.github.omegadestroyer.pairfree.protocol.EarbudState
import io.github.omegadestroyer.pairfree.protocol.Form
import io.github.omegadestroyer.pairfree.protocol.Identify
import io.github.omegadestroyer.pairfree.protocol.Maker

/** The brands whose protocols come from the PairFree project. [SharedHeadset] talks to all of them. */
object SharedBrands {
    // Telling a brand loads the model tables of nearly all of them, and lists of devices ask again on every redraw.
    private val known = HashMap<Pair<String, Set<String>>, Paired?>()

    // For some brands PairFree takes any name with the brand's word in it: speakers, computers and phones too.
    private val NOT_WORN = Regex(
        "speaker|\\bspeak\\d?\\b|sound ?bar|soundtouch|soundlink(?!.*ear)|revolve|\\bstone \\d|\\btas\\d|\\bavr|\\bcharge \\d|\\bboom|party|\\bhome \\d" +
            "|\\btv\\b|\\bwatch\\b|\\bband \\d|\\bclock\\b|transmitter|smart tx|thinkpad|ideapad|legion|\\btab\\b|vivo [a-z]\\d|pixel \\d",
        RegexOption.IGNORE_CASE,
    )

    /** The headset called [name] as its brand knows it, without an address; null if it is none of these brands or no headset. */
    fun find(name: String, uuids: Set<String>): Paired? {
        val key = name to uuids
        synchronized(known) {
            if (key !in known) known[key] = identify(name, uuids.map { it.lowercase() }.sorted())
            return known[key]
        }
    }

    private fun identify(name: String, uuids: List<String>): Paired? {
        if (NOT_WORN.containsMatchIn(name)) return null
        val maker = Identify.maker(name, uuids) ?: return null
        val spec = Brands.ALL.firstOrNull { it.brand == maker } ?: return null
        val device = spec.paired(address = "", name, uuids) ?: return null
        val model = spec.model(device, EarbudState())
        // Speakers, and models that are listed although nobody knows yet how to read them.
        return device.takeIf { model?.form != Form.SPEAKER && model?.reportOnly != true }
    }

    private fun spec(device: Paired): BrandSpec = Brands[device.brand]

    fun brand(device: Paired): String = when (val maker = device.soldAs ?: device.brand) {
        Maker.ONEMORE -> "1MORE"
        Maker.EARFUN -> "EarFun"
        Maker.PIXEL -> "Google"
        Maker.CAMBRIDGE -> "Cambridge Audio"
        Maker.FAIRBUDS -> "Fairphone"
        Maker.BEYERDYNAMIC -> "beyerdynamic"
        Maker.WALKERS -> "Walker’s"
        Maker.BOAT -> "boAt"
        Maker.HOCO -> "hoco"
        Maker.VIVO -> "vivo"
        Maker.SOUNDPEATS, Maker.JBL, Maker.QCY, Maker.KZ, Maker.TOZO, Maker.EPOS, Maker.GOBOULT, Maker.UGREEN -> maker.name
        else -> maker.name.lowercase().replaceFirstChar { it.uppercase() }
    }

    /** What the list of devices says about it. */
    fun summary(device: Paired): String = "${brand(device)} settings, not yet tested"

    /** The maker's own app, which keeps the control channel to itself while it runs. */
    fun officialApp(device: Paired): String = spec(device).officialApp

    /** Whether it can only be reached after a Bluetooth scan, which needs a permission. */
    fun needsScan(device: Paired): Boolean = spec(device).needsScan(device)

    fun shape(device: Paired): Shape = Shape.of(device.name, headphones = spec(device).model(device, EarbudState())?.form == Form.HEADPHONES)
}
