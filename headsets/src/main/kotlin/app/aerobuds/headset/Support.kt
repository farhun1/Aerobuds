package app.aerobuds.headset

import app.aerobuds.apple.AirPods
import app.aerobuds.edifier.Edifier
import app.aerobuds.fastpair.FastPair
import app.aerobuds.honor.Honor
import app.aerobuds.nothing.NothingTech
import app.aerobuds.oraimo.Oraimo
import app.aerobuds.realme.RealmeProfile
import app.aerobuds.shared.SharedBrands
import app.aerobuds.soundcore.Soundcore
import io.github.omegadestroyer.pairfree.bluetooth.Paired

/** What the headset looks like. It decides the picture, and for neckbands how buttons and batteries are named. */
enum class Shape {
    EARBUDS, NECKBAND, HEADPHONES;

    companion object {
        // Nothing a headset sends says which it is, so unlisted models are told apart by name.
        private val NECKBANDS = Regex(
            "neckband|bullets|beats ?(x|flex)\\b|enco m3|honor.*\\bam6\\d|edifier w[23]\\d\\d(bt|nb)|(realme|dizo)\\b.*\\bwireless" +
                "|\\bwi-|freelace|soundsport(?! free)|quietcontrol|jabra .*\\b\\d5e\\b|jbl (tune|live) ?[12]\\d\\dbt|rockerz (prime |plus )?[123]\\d\\d|blue byrd|xelento|philips tan\\d" +
                // Bone conduction: a band behind the neck, too.
                "|\\bopen(run|swim|comm|meet)",
            RegexOption.IGNORE_CASE,
        )
        private val OVER_EAR = Regex("headphone|airpods max|(edifier|漫步者).*(\\bw[5-8]\\d\\d(bt|nb)|\\bwh\\d|spirit s[35]\\b|free pro)|beats (solo|studio)(?!.*buds)|soundcore (life (q\\d|tune|2 neo)|space (one|q\\d|2)|q\\d\\di)", RegexOption.IGNORE_CASE)

        /** [headphones]: the brand's own list of models says so. */
        fun of(name: String, headphones: Boolean = false) = when {
            NECKBANDS.containsMatchIn(name) -> NECKBAND
            headphones || OVER_EAR.containsMatchIn(name) -> HEADPHONES
            else -> EARBUDS
        }
    }
}

/** The Bluetooth channel a headset is controlled over. */
sealed interface Channel {
    data class Rfcomm(val uuid: String) : Channel
    data class L2cap(val number: Int) : Channel

    companion object {
        /** The standard serial port, which many brands use for their own language. */
        const val SPP = "00001101-0000-1000-8000-00805f9b34fb"
    }
}

/** A brand, or a standard shared by brands: how to recognise its headsets and how to talk to them. */
interface Brand {
    /** What the list of devices says about such a headset. */
    val summary: String

    /** Shown when the channel does not open. */
    val busy: String

    /** Shown above everything else on its page. */
    val notice: String? get() = null

    /** What this app cannot do with it. */
    val limits: String get() = "Noise control and button settings that are missing here need the maker’s own app."

    /** Where to connect, or null if it is not one of this brand's. [uuids] are lower case, and empty when the phone has not learned them. */
    fun channel(name: String, uuids: Set<String>): Channel?

    fun open(wire: Wire, name: String): Headset
}

/** One way to control a headset. */
sealed interface Route {
    /** realme earphones have their own, larger page in the app, so they are not a [Brand]. */
    data class Realme(val profile: RealmeProfile) : Route {
        val channel: Channel get() = Channel.Rfcomm(profile.service)
    }

    data class Of(val brand: Brand, val channel: Channel) : Route

    /** One of [SharedBrands]. It has no [Channel] because its brand's code opens what it needs, over Bluetooth LE too. */
    data class Shared(val device: Paired) : Route
}

/** How a headset can be controlled, best way first, decided from its name and the services it advertises. */
data class Support(val routes: List<Route>, val shape: Shape) {
    val profile: RealmeProfile? get() = routes.firstNotNullOfOrNull { (it as? Route.Realme)?.profile }

    companion object {
        /** To add a brand, add it here. The first that answers is used. */
        private val BRANDS = listOf(Soundcore, Honor, Oraimo, NothingTech, Edifier)

        fun of(name: String, uuids: Set<String>): Support {
            val listed = RealmeProfile.listed(name)
            if (listed != null) return Support(listOf(Route.Realme(listed)), if (listed.neckband) Shape.NECKBAND else Shape.EARBUDS)
            val shape = Shape.of(name)
            AirPods.channel(name, uuids)?.let { return Support(listOf(Route.Of(AirPods, it)), shape) }
            // An unlisted model may turn out not to speak the realme language, so the others are tried after it.
            val realme = RealmeProfile.guess(name, uuids, neckband = shape == Shape.NECKBAND)?.let { Route.Realme(it) }
            val own = listOfNotNull(realme) + BRANDS.mapNotNull { b -> b.channel(name, uuids)?.let { Route.Of(b, it) } }
            // Not asked for a headset that has a route, because it loads the tables of all its brands.
            val shared = if (own.isEmpty()) SharedBrands.find(name, uuids) else null
            // The standard shared by brands offers the least, so it comes last.
            val standard = FastPair.channel(name, uuids)?.let { Route.Of(FastPair, it) }
            return Support(own + listOfNotNull(shared?.let { Route.Shared(it) }, standard), shared?.let { SharedBrands.shape(it) } ?: shape)
        }
    }
}
