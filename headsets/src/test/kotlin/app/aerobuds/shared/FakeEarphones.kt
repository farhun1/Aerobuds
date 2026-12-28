package app.aerobuds.shared

import app.aerobuds.headset.*
import io.github.omegadestroyer.pairfree.bluetooth.Paired
import io.github.omegadestroyer.pairfree.brands.*
import io.github.omegadestroyer.pairfree.protocol.jbl.JblModel
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyAdvert
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.flow
import org.junit.Assert.*

/** Earphones that answer every channel the same way: what they are sent, to the messages they send back. */
internal class FakeEarphones(
    private val greeting: List<ByteArray> = emptyList(), private val advert: ByteArray = QCY_N70, private val answer: (ByteArray) -> List<ByteArray> = { emptyList() },
) : Transport {
    val sent = CopyOnWriteArrayList<ByteArray>()
    val opened = AtomicInteger()
    @Volatile var refuses: Exception? = null
    @Volatile var found = true
    /** Swallows what it is sent, as earphones out of reach do. */
    @Volatile var deaf = false
    /** What happens before a message is out. */
    @Volatile var sending: suspend () -> Unit = {}
    @Volatile private var link: Link? = null

    fun say(vararg messages: ByteArray) = messages.forEach { link?.incoming?.trySend(it) }
    fun hangUp() = link!!.close()

    private inner class Link : GattChannel, PropertyGattChannel {
        val incoming = Channel<ByteArray>(Channel.UNLIMITED)
        override val mtu = 512
        override val readable get() = ALL
        override val writable get() = ALL
        override suspend fun connect() {
            refuses?.let { throw it }
            link = this
            opened.incrementAndGet()
            greeting.forEach { incoming.trySend(it) }
        }
        override suspend fun send(frame: ByteArray) {
            sending()
            sent += frame
            if (!deaf) answer(frame).forEach { incoming.trySend(it) }
        }
        override fun reads() = flow {
            for (message in incoming) emit(message)
            throw IOException("closed")
        }
        override fun close() { incoming.close() }
    }

    object There : LeTarget { override val address = ADDRESS }

    override val isOn = true
    override fun notPermitted(failure: Throwable) = failure is SecurityException
    override fun hiddenBySystem(failure: Throwable) = false
    override fun deviceFacts(address: String) = emptyList<Pair<String, String>>()
    override val hasLe = true
    override var mayScan = true
    override val opensAppleChannel = false
    override fun isLeOnly(address: String) = false
    override fun hostName() = "Phone"
    override fun at(address: String): LeTarget = There
    override fun serial(address: String, uuid: String, log: (String) -> Unit): GattChannel = Link()
    override fun gatt(target: LeTarget, spec: GattSpec, log: (String) -> Unit): GattChannel = Link()
    override fun envelopeGatt(target: LeTarget, service: String, log: (String) -> Unit): GattChannel = Link()
    override fun propertyGatt(target: LeTarget, aliases: Map<Int, String>, log: (String) -> Unit): PropertyGattChannel = Link()
    override fun appleChannel(address: String, log: (String) -> Unit): GattChannel = Link()
    override suspend fun findJbl(model: JblModel, address: String, log: (String) -> Unit) = There.takeIf { found }
    override suspend fun findQcy(company: Int, address: String, log: (String) -> Unit) = QcyFound(There, QcyAdvert.parse(advert)!!).takeIf { found }
    override suspend fun findSennheiser(names: List<String>, address: String, log: (String) -> Unit) = There.takeIf { found }
    override suspend fun findNamedLe(names: List<String>, address: String, log: (String) -> Unit) = There.takeIf { found }

    companion object {
        private val ALL = (0..0xFFFF).toSet()
        const val ADDRESS = "AA:BB:CC:DD:EE:FF"
        val QCY_N70 = hex("5d45000500bc602b000000bbaaccffeedd00221133665544")
    }
}

/** A [SharedHeadset] on [phones], which does not wait as long as real ones need. */
internal class Tried(val name: String, val phones: FakeEarphones, times: SharedHeadset.Times = SharedHeadset.Times(5_000, 700, 80, 600, 400, 700, 4_000)) {
    val device: Paired = SharedBrands.find(name, emptySet())!!.copy(address = FakeEarphones.ADDRESS)
    val log = CopyOnWriteArrayList<String>()
    val pages = CopyOnWriteArrayList<Snapshot>()
    val silent = AtomicInteger()
    val lost = AtomicInteger()
    val headset: SharedHeadset = SharedHeadset(
        device, phones, PlatformInfo("Test", "Test", madeBySamsung = false, androidSdk = 34, hostLabel = "Phone", host = "Test"),
        log = { log += it }, changed = { page() }, silent = { silent.incrementAndGet() }, lost = { lost.incrementAndGet() },
    ).also { it.times = times }

    private fun page() { pages += headset.snapshot }

    val snapshot get() = headset.snapshot

    fun started() = apply { headset.start() }

    /** What [set] sends for a change that the earphones confirm. */
    fun change(id: String, vararg values: Int): List<ByteArray> {
        val before = phones.sent.size
        assertNull("$name: $id", headset.set(id, values.toList()))
        assertTrue("$name: $id shows what was asked for", headset.snapshot.shows(id, values.toList()))
        return phones.sent.drop(before)
    }

    /** The number of the option called [label]. */
    fun option(id: String, label: String) = snapshot.setting<Choice>(id).options.first { it.label == label }.value
}

/** What every page must be, whatever the earphones said. */
internal fun check(name: String, s: Snapshot) {
    val ids = s.settings.map { it.id }
    assertEquals("$name: ids", ids.distinct(), ids)
    assertEquals("$name: batteries", s.battery.map { it.part }.distinct(), s.battery.map { it.part })
    s.battery.forEach { assertTrue("$name: $it", it.percent in 0..100) }
    for (section in s.sections) assertTrue("$name: ${section.title} is empty", section.controls.isNotEmpty())
    for (control in s.sections.flatMap { it.controls }) when (control) {
        is Choice -> {
            assertTrue("$name: $control", control.options.isNotEmpty() && control.options.none { it.label.isBlank() })
            assertEquals("$name: $control", control.options.distinctBy { it.value }, control.options)
        }
        is Level -> assertTrue("$name: $control", control.value in control.range && control.range.first < control.range.last)
        is Bands -> assertTrue("$name: $control", control.gains.size == control.frequencies.size && control.gains.all { it in control.min..control.max })
        is Note -> assertTrue("$name: an empty note", control.text.isNotBlank())
        else -> {}
    }
}

/** Runs [work] for all of these at once, because each waits for a clock. */
internal fun <T> together(all: Collection<T>, work: (T) -> Unit) {
    val failures = CopyOnWriteArrayList<Throwable>()
    all.map { item -> Thread { try { work(item) } catch (e: Throwable) { failures += AssertionError("$item: ${e.message}", e) } }.apply { start() } }.forEach { it.join() }
    failures.firstOrNull()?.let { first -> failures.drop(1).forEach { println(it.message) }; throw first }
}

/** A name of each brand's earphones as a phone shows it. */
internal val SAMPLES = mapOf(
    "SOUNDPEATS" to "SOUNDPEATS Air4 Pro", "SAMSUNG" to "Galaxy Buds2 (A1B2)", "SONY" to "WF-1000XM5", "BOSE" to "Bose QC Ultra Headphones", "JBL" to "JBL Tune Flex 2",
    "PIXEL" to "Pixel Buds Pro", "QCY" to "QCY MeloBuds N70", "ONEMORE" to "1MORE Aero", "EARFUN" to "EarFun Air Pro 4", "CAMBRIDGE" to "Melomania A100",
    "SENNHEISER" to "MTW4", "JABRA" to "Jabra Elite 10", "SKULLCANDY" to "Crusher ANC 2", "HUAWEI" to "HUAWEI FreeLace Pro", "BASEUS" to "Baseus Bass BP1 Pro",
    "DELL" to "WL7024", "FAIRBUDS" to "Fairbuds", "MOONDROP" to "Moondrop Space Travel", "YANDEX" to "Яндекс Дропс", "BEYERDYNAMIC" to "AVENTHO 300",
    "TEUFEL" to "AIRY TWS PRO", "MOTOROLA" to "moto buds+", "KZ" to "KZ Carol", "TOZO" to "TOZO NC9Pro", "WALKERS" to "Raptor", "EPOS" to "EPOS ADAPT 660",
    "BOAT" to "Nirvana Iris", "GOBOULT" to "GOBOULT Z40", "TECHNICS" to "EAH-AZ80", "HOCO" to "HOCO EQ3", "LENOVO" to "Lenovo S40", "SHOKZ" to "OpenRun Pro by Shokz",
    "PHILIPS" to "Philips TAH8506", "UGREEN" to "UGREEN HiTune T8", "VIVO" to "vivo TWS 3e", "DENON" to "Denon PerL Pro",
)
