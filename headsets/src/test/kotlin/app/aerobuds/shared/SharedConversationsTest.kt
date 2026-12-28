package app.aerobuds.shared

import app.aerobuds.headset.*
import io.github.omegadestroyer.pairfree.protocol.GattEnvelope
import io.github.omegadestroyer.pairfree.protocol.huawei.HuaweiPacket
import io.github.omegadestroyer.pairfree.protocol.pixel.*
import io.github.omegadestroyer.pairfree.protocol.qcy.QcyWire
import io.github.omegadestroyer.pairfree.protocol.samsung.SamsungPacket
import io.github.omegadestroyer.pairfree.protocol.sony.*
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

private val ByteArray.text get() = joinToString("") { "%02x".format(it) }
private fun byte(n: Int) = "%02x".format(n)
/** The length in bytes of [hex], before it. */
private fun counted(hex: String) = byte(hex.length / 2) + hex
private fun ascii(s: String) = s.toByteArray().text

/**
 * Earphones that hold settings: they answer what they are asked, keep what they are told and say what they hold, a
 * moment later as real ones do. Messages are hex. Where a value was recorded from a real device or from the maker's
 * app, the brand says so.
 */
internal abstract class Device(val name: String, greeting: String? = null, times: SharedHeadset.Times = SharedHeadset.Times()) {
    /** Answers a change like the others, but keeps what it had. */
    @Volatile var stubborn = false
    /** Milliseconds until it answers. */
    @Volatile var latency = 10L
    private var greeted = false
    private val clock = Executors.newSingleThreadScheduledExecutor { Thread(it, "device").apply { isDaemon = true } }
    val phones: FakeEarphones = FakeEarphones { later { hear(it) }; emptyList() }
    val tried = Tried(name, phones, times)

    init { if (greeting != null) clock.scheduleWithFixedDelay({ if (phones.opened.get() == 1 && !greeted) { greeted = true; say(greeting) } }, 100, 100, TimeUnit.MILLISECONDS) }

    abstract fun hear(message: ByteArray): List<String>
    /** Whether [message] only asks or greets, so that nothing changes on the earphones. */
    abstract fun asks(message: ByteArray): Boolean
    /** [message] without what counts the messages. */
    open fun plain(message: ByteArray): String = message.text

    /** Until everything asked on connecting was sent; a question without an answer holds up the next for a second. */
    fun connect() {
        tried.started()
        var sent = -1
        while (sent != phones.sent.size) { sent = phones.sent.size; Thread.sleep(1_300) }
    }

    fun say(vararg messages: String) = phones.say(*messages.map(::hex).toTypedArray())
    private fun later(work: () -> List<String>) { clock.schedule({ say(*work().toTypedArray()) }, latency, TimeUnit.MILLISECONDS) }

    /** The settings as the user reads them. */
    fun page() = tried.snapshot.sections.flatMap { s -> s.controls.filterIsInstance<Setting>().map { line(it, it.title.ifEmpty { s.title }) } }

    private fun line(s: Setting, title: String?) = "$title: " + when (s) {
        is Toggle -> if (s.on) "on" else "off"
        is Choice -> s.options.joinToString(", ") { if (it.value == s.value) "[${it.label}]" else it.label }
        is Level -> "${s.value}${s.unit} of ${s.range}"
        is Bands -> "${s.gains} at ${s.frequencies}"
        else -> s.javaClass.simpleName
    }

    private fun value(id: String, label: String) = when (val s = tried.snapshot.settings.first { it.id == id }) {
        is Toggle -> if (label == "on") 1 else 0
        is Choice -> s.options.first { it.label == label }.value
        else -> label.toInt()
    }

    fun set(id: String, label: String): String? = tried.headset.set(id, listOf(value(id, label)))

    /** What a confirmed change wrote. */
    fun wrote(id: String, label: String) = tried.change(id, value(id, label)).filterNot(::asks).map(::plain)
}

/**
 * WH-1000XM3, Sony's first set of messages. The writes in the test are what Sony's own app sent
 * (pairfree/data/sony/emulator_vectors.json); the answers are built from the protocol's description.
 */
internal class Sony : Device("WH-1000XM3") {
    private val holds = linkedMapOf(
        "0000" to "01004010", "0401" to "0501" + counted(ascii("WH-1000XM3")), "0402" to "0502" + counted(ascii("4.5.2")), "0600" to "0700" + counted("11625139e2f3f5"),
        "1000" to "11005000", "6602" to "670201020201000a", "5001" to "51010615040000100016" + "00a000", "5a01" to "5b010610000101019002000101" + "09c401189c020010", "5601" to "570100060a0a0a0a0a0a",
        "e602" to "e7020001", "f603" to "f7030001", "f605" to "f7050100", "460101" to "47010101",
    )
    private var seq = 0

    // An acknowledgement, or one of the questions above. A write has the same number plus 2.
    override fun asks(message: ByteArray) = SonyParser().feed(message).all { it.dataType == SonyWire.ACK || it.payload.text in holds }
    override fun plain(message: ByteArray) = SonyParser().feed(message).single().payload.text

    override fun hear(message: ByteArray) = SonyParser().feed(message).filter { it.dataType != SonyWire.ACK }.flatMap { m ->
        val said = m.payload.text
        val answer = holds[said] ?: change(said)
        listOf(SonyFrame.ack(m.seq).text, SonyFrame.build(m.dataType, seq, hex(answer)).text).also { seq = 1 - seq }
    }

    private fun change(said: String): String {
        val op = said.take(2).toInt(16)
        val read = holds.keys.first { it.startsWith(byte(op - 2) + said.substring(2, 4)) }
        // A preset comes without its curve: Clear Bass 7 is what they answer for Bass boost here.
        if (!stubborn) holds[read] = byte(op - 1) + if (said == "58011600") "01160611" + "0a".repeat(5) else said.drop(2)
        return byte(op + 1) + holds[read]!!.drop(2)
    }
}

/** What Galaxy Buds2 Pro said when they connected, recorded by GalaxyBudsClient (pairfree/data/samsung/test_vectors.json). */
private const val BUDS2_PRO = "fd3100610d046464010033580001bf220001460146010000033500030010010101013203010101000cae0100030001000101b637dd"

/** They tell everything unasked, and answer a change with its number and the value they hold now. */
internal class Samsung : Device("Galaxy Buds2 Pro (A1B2)", BUDS2_PRO) {
    private val holds = hashMapOf(120 to 0, 134 to 1, 175 to 0)

    // 136 says which phone this is and 99 asks for the version (pairfree/data/samsung/messages.json).
    override fun asks(message: ByteArray) = SamsungPacket.parse(message)!!.id in setOf(136, 99)

    override fun hear(message: ByteArray): List<String> {
        if (asks(message)) return emptyList()
        val m = SamsungPacket.parse(message)!!
        if (!stubborn) holds[m.id] = m.payload.single().toInt()
        return listOf(SamsungPacket.build(66, byteArrayOf(m.id.toByte(), holds.getValue(m.id).toByte())).text)
    }
}

/**
 * The values bosectl read from QC Ultra Headphones (pairfree/data/bose/test_vectors.json); 0104, 0106, 050f and the
 * modes (1f..) are built. A message is function (2 bytes), operator, length, payload.
 */
internal class Bose(private vararg val lacks: String) : Device("Bose QC Ultra Headphones") {
    private val holds = hashMapOf(
        "0003" to "408201", "0005" to "382e322e32302b6733346366303239", "0103" to "41000081020000", "0105" to "0b0003", "0107" to "f60a0000f60afe01f60afa02", "010a" to "07",
        "0109" to "80090e00094002", "010b" to "01020f", "0118" to "01", "011b" to "01", "0202" to "50ffff00", "0104" to "14", "0106" to "00", "050f" to "00", "1f03" to "00", "1f0a" to "0000020001",
    )
    private val modes = listOf("Quiet", "Aware", "Immersion")

    // Operator 1 is GET. 1f01 with START asks for the list of modes.
    override fun asks(message: ByteArray) = message[2].toInt() == 1 || message.text == "1f010500"

    override fun hear(message: ByteArray): List<String> {
        val function = message.text.take(4)
        val value = message.text.drop(8)
        if (function == "1f01") return modes.mapIndexed { i, mode -> "1f0603" + counted(byte(i) + "0000000100" + ascii(mode).padEnd(84, '0')) } + "1f010600"
        // Error 4: this function is not supported.
        val had = holds[function].takeIf { function !in lacks } ?: return listOf(function + "040104")
        if (!asks(message) && !stubborn) holds[function] = when (function) {
            "0107" -> had.chunked(8).joinToString("") { band -> if (band.endsWith(value.drop(2))) band.take(4) + value else band }
            "010a" -> if (value == "00") "05" else "07"
            "1f03" -> value.take(2)
            else -> value
        }
        // STATUS, or RESULT after START.
        return listOf(function + (if (message[2].toInt() == 5) "06" else "03") + counted(holds[function]!!))
    }
}

/** The writes are what JBL's app sent (pairfree/data/jbl/emulator_vectors.json); battery and Smart Audio answers have recorded forms. */
internal class Jbl : Device("JBL TUNE230NC TWS") {
    private val holds = linkedMapOf(
        "aa1100" to "aa121e" + ascii("JBL TUNE230NC TW") + "9e200150000000000000010203", "aa250100" to "aa25070100015046015a",
        "aa910111" to "aa910712010102000300", "aa8200" to "aa8308c5002e001801ffff", "aa770201ff" to "aa771101060b070408000ca1090a0a050b060ea1",
        "aa210130" to "", "aa980101" to "", "aa420100" to "", "aa420101" to "",
    )

    // These are the reads JBL's app starts with. In command 91, 11 reads while 10 and 13 write.
    override fun asks(message: ByteArray) = message.text in holds

    override fun hear(message: ByteArray): List<String> {
        val said = message.text
        val read = if (said in holds) said else if (said.startsWith("aa91")) "aa910111" else if (said.startsWith("aa81")) "aa8200" else return emptyList()
        if (read != said && !stubborn) holds[read] = if (read == "aa8200") "aa8308" + said.drop(6) else "aa910712" + said.drop(8)
        return listOf(holds[read]!!).filter { it.isNotEmpty() }
    }
}

/** Google's settings messages in Pigweed's frames, after pairfree/data/pixel/test_vectors.json, which was built apart from the code. */
internal class Pixel : Device("Pixel Buds Pro 2") {
    /** By number: 2 wear detection, 13 noise control, 16 the equalizer's five gains (-3.5, 0.5, 1, -1, 2.5), 22 conversation detection. */
    private val holds = hashMapOf(2 to "22021001", 13 to "22026802", 16 to "221c820119" + "0d000060c0150000003f1d0000803f25000080bf2d00002040", 22 to "2203b00101")

    private fun parse(message: ByteArray) = PixelRpcPacket.parse(PixelHdlc.Decoder().feed(message).single().data)!!
    private fun method(message: ByteArray) = PixelRpc.methodName(parse(message).methodId)

    // Everything but WriteSetting asks or subscribes.
    override fun asks(message: ByteArray) = method(message) != PixelWire.METHOD_WRITE_SETTING

    override fun hear(message: ByteArray): List<String> {
        val m = parse(message)
        val said = m.payload.text
        fun answer(value: String, type: Int = PixelWire.PACKET_RESPONSE, status: Int = 0) =
            listOf(PixelHdlc.encode(PixelWire.CHANNELS.getValue(18), PixelRpcPacket(type, 18, PixelRpc.SERVICE, m.methodId, hex(value), status).encode()).text)
        return if (m.channelId != 18) emptyList() else when (method(message)) {
            PixelWire.METHOD_SOFTWARE_INFO -> answer("")
            PixelWire.METHOD_HARDWARE_INFO -> answer("0806")
            PixelWire.METHOD_RUNTIME_INFO -> answer("3212" + "0a04085a1001" + "120408501001" + "1a0408461001", PixelWire.PACKET_SERVER_STREAM)
            PixelWire.METHOD_READ_SETTING -> holds[said.drop(2).toInt(16)]?.let { answer(it) } ?: answer("", PixelWire.PACKET_SERVER_ERROR, 2)
            PixelWire.METHOD_WRITE_SETTING -> {
                if (!stubborn) holds[Proto.parse(m.payload)!!.single().message()!!.single().number] = said
                answer("")
            }
            else -> emptyList()
        }
    }
}

/** The reports of settings were recorded from MeloBuds N70 (pairfree/protocol's QcyTest); buttons, equalizer and the two writes are built like them. An entry is item, length, value. */
internal class Qcy : Device("QCY MeloBuds N70") {
    private val holds = listOf("2c03000101", "1703010302", "090102", "100100", "230101", "240101", "2a0101", "1d02040f", "1404ffff0000").associateByTo(HashMap()) { it.take(2) }
    private val reads = mapOf(QcyWire.VERSION_SHORT to "03000d", QcyWire.BATTERY_SHORT to "3c602b", QcyWire.KEYS_SHORT to "01010201030304020504060409050a06", QcyWire.EQ_SHORT to "ff010203040506070808f8")

    // A read of a characteristic, or the command FE, which asks for an item.
    override fun asks(message: ByteArray) = GattEnvelope.out(message)!!.let { it.operation == GattEnvelope.READ || it.value.text.startsWith("ff03fe01") }

    override fun hear(message: ByteArray): List<String> {
        val m = GattEnvelope.out(message)!!
        if (m.operation == GattEnvelope.READ) return listOfNotNull(reads[m.short]).map { GattEnvelope.received(m.short, hex(it)).text }
        val said = m.value.text.drop(4)
        if (!asks(message) && !stubborn) holds[said.take(2)] = said
        return listOfNotNull(holds[if (asks(message)) said.drop(4) else said.take(2)]).map { GattEnvelope.received(QcyWire.SETTINGS_SHORT, hex("ff" + counted(it))).text }
    }
}

/** SOUNDPEATS' and EarFun's frames: `ff 04 00`, the payload's length, `000a`, the command. [writes] are the reads that go with them. */
internal open class Qualcomm(name: String, private val holds: MutableMap<String, String>, private val writes: Map<String, String>) : Device(name) {
    // Reads carry nothing.
    override fun asks(message: ByteArray) = message.size == 8

    /** What a value becomes when [said] is written. */
    open fun taken(had: String, said: String) = said

    fun tell(read: String, value: String) { holds[read] = value; say(report(read)) }
    private fun report(read: String) = holds.getValue(read).let { "ff0400" + byte(it.length / 2 + 1) + "000a8" + read.drop(1) + "00" + it }

    override fun hear(message: ByteArray): List<String> {
        val command = message.text.substring(12, 16)
        val read = writes[command] ?: command
        if (read !in holds) return emptyList()
        if (!asks(message) && !stubborn) holds[read] = taken(holds.getValue(read), message.text.drop(16))
        return listOf(report(read))
    }
}

/** Every answer of a pair of H3 (pairfree/data/soundpeats/reports/S5_0.4.9.txt); after a noise change they said 8310 unasked. */
internal class Soundpeats : Qualcomm("SOUNDPEATS H3", hashMapOf(
    "0309" to "53355f32303235303630355f56302e342e39", "0306" to "64", "0307" to "64", "0323" to "2f", "0310" to "00", "0324" to "1101120013001400", "034c" to "01000201", "030e" to "00",
    "0314" to "00", "0338" to "01", "0335" to "00", "0312" to "00", "03aa" to "01020201030304030505060607070806", "0319" to "0b", "0321" to "00",
), mapOf("0311" to "0310", "03ab" to "03aa")) {
    // All gestures are read at once, each with its action, and written one at a time.
    override fun taken(had: String, said: String) = if (said.length == 4) had.chunked(4).joinToString("") { if (it.take(2) == said.take(2)) said else it } else said
}

/** The writes are what EarFun's app sent (pairfree/data/earfun/emulator_vectors.json); the answers follow its command table. */
internal class Earfun : Qualcomm("EarFun Air Pro 4", hashMapOf(
    "0309" to ascii("1.2.3"), "0306" to "50", "0307" to "46", "0317" to "5a", "0315" to "01", "033b" to "05", "033d" to "00", "0313" to "00", "0326" to "01", "034d" to "02", "0331" to "00",
    "0321" to "00", "0339" to "00", "0348" to "03", "034a" to "00", "0333" to "00", "032f" to "00", "030b" to "050104020102020306031011071109", "0335" to "00",
), mapOf("0314" to "0315", "0312" to "0313", "0332" to "0333"))

/** The equalizer's answer was recorded by LibreBuds and some writes are known from others (pairfree's HuaweiTest); the rest is built. Fields are tag, length, value. */
internal class Huawei : Device("HUAWEI FreeBuds Pro 3") {
    private val holds = hashMapOf(
        "0108" to "010150020350465a0303000000", "0107" to "0709" + ascii("5.0.0.150"), "2b2a" to "01020101", "2b11" to "010101", "2b6c" to "020100", "2b2f" to "010100", "2b4a" to "0101010201050304020305090401050800",
    )
    private val writes = mapOf("2b04" to "2b2a", "2b10" to "2b11", "2b49" to "2b4a")
    private val rings = hashMapOf("00" to "01", "01" to "01")

    // The writes are commands of their own, but for low latency (2b6c), which is asked in field 2 and written in field 1.
    override fun asks(message: ByteArray) = message.text.let { it.substring(8, 12) !in writes.keys + "2b5d" && !it.startsWith("2b6c01", 8) }

    private fun packet(op: String, fields: String) = ("5a" + "%04x".format(fields.length / 2 + 3) + "00" + op + fields).let { it + "%04x".format(HuaweiPacket.crc16(hex(it))) }

    override fun hear(message: ByteArray): List<String> {
        val op = message.text.substring(8, 12)
        val said = message.text.drop(12).dropLast(4)
        val read = writes[op] ?: op
        if (op == "2b5e") return listOf(packet(op, "0202" + said.takeLast(2) + rings[said.takeLast(2)]))
        // Field 7f is an error number: 186a1 not supported, 186a0 done.
        if (asks(message)) return listOf(packet(op, holds[op] ?: (said.takeIf { op == "2b93" || op == "2bb4" }.orEmpty() + "7f04000186a1")))
        if (!stubborn) when (op) {
            "2b5d" -> rings[said.substring(4, 6)] = said.takeLast(2)
            "2b04" -> holds[read] = "010201" + said.substring(4, 6)
            "2b49" -> holds[read] = "0101010201" + said.takeLast(2) + holds[read]!!.drop(12)
            "2b6c" -> holds[read] = "0201" + said.takeLast(2)
            else -> holds[read] = said
        }
        return listOf(packet(op, "7f04000186a0"))
    }
}

/** boAt's WuQi frames as its app builds them, with no recordings: header, group, command, length (2 bytes), payload, sum. [mute] is not answered. */
internal class Boat(private val mute: String? = null) : Device("Nirvana Iris") {
    private val holds = hashMapOf(
        "0105" to "50465a", "0102" to "01000203", "0108" to "78".repeat(10), "0107" to "00" + "0104010301060105", "0109" to "01", "010c" to "01", "010a" to "00", "010b" to "00", "010f" to "02", "0600" to "00",
    )
    private val writes = mapOf("0205" to "010c", "0204" to "0109", "0381" to "0108")

    // Group 1 and 0600 ask; groups 2 and 3 and 0601 write.
    override fun asks(message: ByteArray) = message.text.substring(10, 14) in holds

    override fun hear(message: ByteArray): List<String> {
        val command = message.text.substring(10, 14)
        val said = message.text.drop(18).dropLast(2)
        if (command == mute) return emptyList()
        if (!asks(message) && !stubborn) holds[writes.getValue(command)] = if (command == "0381") said.substring(4, 24) else said
        val value = holds[command] ?: "00"
        val frame = "09ff000001" + command + byte(10 + value.length / 2) + "00" + value
        return listOf(frame + byte(hex(frame).sum() and 0xFF))
    }
}

/** Whole conversations with earphones that remember, one per brand. */
class SharedConversationsTest {
    /** [id] set to [label] writes [bytes] and nothing else. */
    private class Change(val id: String, val label: String, val bytes: String)

    /** Connects, reads the page, then makes the [changes] one after the other. [page] are lines of it, not all. */
    private fun talk(d: Device, battery: String, page: String, vararg changes: Change) {
        d.connect()
        check(d.name, d.tried.snapshot)
        assertEquals(battery, d.tried.snapshot.battery.joinToString { "${it.part.label} ${it.percent}" })
        for (line in page.trimIndent().lines()) assertTrue("${d.name} has no \"$line\" in\n${d.page().joinToString("\n")}", line in d.page())
        val opening = d.phones.sent.toList()
        assertTrue(opening.isNotEmpty())
        assertEquals("${d.name} was only asked", emptyList<String>(), opening.filterNot(d::asks).map { it.text })
        for (c in changes) assertEquals("${d.name}: ${c.id}", listOf(d.plain(hex(c.bytes))), d.wrote(c.id, c.label))
        // What they hold is still there after they were asked again, 3 seconds later.
        Thread.sleep(3_500)
        for (c in changes) assertNull(d.set(c.id, c.label))
        assertEquals(changes.size, d.phones.sent.drop(opening.size).filterNot(d::asks).size)
        d.tried.headset.close()
    }

    @Test fun sony() = talk(
        Sony(), "Battery 80", """
            Noise control: Off, [Noise cancelling], Transparency
            Equalizer: [Off], Bright, Bass boost
            Speak-to-chat: off
            DSEE upscaling: on
        """,
        Change("noise", "Transparency", "3e0c0100000008680211020001000a9d3c"), Change("equalizer", "Bass boost", "3e0c010000000458011600803c"),
    )

    @Test fun samsung() = talk(
        Samsung(), "Left 100, Right 100, Case 88", """
            Noise control: [Off], Noise cancelling, Transparency
            Equalizer: Normal, [Bass boost], Soft, Dynamic, Clear, Treble boost
            Ambient sound level: 3 of 0..3
            Back to normal after: 5 s, [10 s], 15 s
            Seamless earbud connection: on
        """,
        Change("noise", "Transparency", "fd04007802b2a1dd"), Change("row seamless_connection", "off", "fd0400af01611ddd"),
    )

    @Test fun bose() = talk(
        Bose(), "Battery 80", """
            Mode: [Quiet], Aware, Immersion
            Bass: 0 of -10..10
            Mid: -2 of -10..10
            Treble: -6 of -10..10
            Self voice: Off, Low, [Medium], High
            Two devices at once: on
        """,
        Change("row audio_mode", "Aware", "1f0305020101"), Change("row eq_bass", "4", "010702020400"),
    )

    @Test fun jbl() = talk(
        Jbl(), "Left 80, Right 70, Case 90", """
            Noise control: Off, [Noise cancelling], Transparency
            Equalizer: Off, Jazz, Vocal, Bass, Club, Studio
            TalkThru: off
            Smart Audio & Video: [Off], Audio, Video
        """,
        Change("noise", "Transparency", "aa910710010002010300"), Change("row jbl_smart_audio_video", "Audio", "aa810800012e001801ffff"),
    )

    @Test fun pixel() = talk(
        Pixel(), "Left 80, Right 70, Case 90", """
            Noise control: Off, [Noise cancelling], Transparency
            Equalizer: Default, Heavy bass, Light bass, [Balanced], Vocal boost, Clarity
            Wear detection: on
            Conversation detection: on
        """,
        Change("noise", "Transparency", "7e002b0310121dea71de7d5e251d9a8c9e2a0422026803b288b2e57e"),
        Change("equalizer", "Heavy bass", "7e002b0310121dea71de7d5e251d9a8c9e2a1e221c8201190d0000a04015000040401d0000000025000000002d00000000b44d82687e"),
    )

    @Test fun qcy() = talk(
        Qcy(), "Left 60, Right 96, Case 43", """
            Noise control: Off, [Noise cancelling], Transparency
            Equalizer: [1, 2, 3, 4, 5, 6, 7, 8, 8, -8] at [31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000]
            Noise cancelling scene: Adaptive, Indoor, Commuting, [Noisy], Wind
            Game mode: off
            LDAC: on
        """,
        Change("set GAME_MODE", "on", "001001ff03090101"), Change("noise", "Transparency", "001001ff051703030104"),
    )

    @Test fun soundpeats() = talk(
        Soundpeats(), "Left 100, Right 100, Case 47", """
            Noise control: [Off], Noise cancelling, Transparency
            Equalizer: Default, Classic, Bass boost, Bass reduction, Treble enhancement, Electronic, Popular, Classical Music, Rock&roll, Folk, Book Whisper, HIFI, ACG
            Touch controls: on
            Left: Nothing, Volume up, Volume down, [Play or pause], Game mode, Previous track, Next track, Noise control, Voice assistant
        """,
        Change("noise", "Transparency", "ff040001000a031102"), Change("touch double_left", "Next track", "ff040002000a03ab0306"),
    )

    @Test fun earfun() = talk(
        Earfun(), "Left 80, Right 70, Case 90", """
            Noise control: Off, [Noise cancelling], Transparency
            Equalizer: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0] at [32, 63, 125, 250, 500, 1000, 2000, 4000, 8000, 16000]
            Game mode: off
            Microphone: [Automatic], Always the left one, Always the right one
            Turn off when idle: After 5 min, After 10 min, [After 30 min], After 60 min, After 120 min, Never
        """,
        Change("noise", "Transparency", "ff040001000a031402"), Change("set GAME_MODE", "on", "ff040001000a031201"),
    )

    @Test fun huawei() = talk(
        Huawei(), "Left 80, Right 70, Case 90", """
            Noise control: Off, [Noise cancelling], Transparency
            Noise cancelling strength: Dynamic, [Cozy], General, Ultra
            Equalizer: Bass boost, Treble boost, [Default], Voices, Symphony, Hi-Fi Live
            Pause when removed: on
            Low latency: off
        """,
        Change("noise", "Transparency", "5a0007002b04010202ffaabf"), Change("row hw_low_latency", "on", "5a0006002b6c010101a411"),
    )

    @Test fun boat() = talk(
        Boat(), "Left 80, Right 70, Case 90", """
            Noise control: Off, [Noise cancelling], Transparency
            Equalizer: [Default], Pop, Rock, Jazz, Classic
            In-ear detection: on
            Left: tap twice: Volume up, Volume down, Previous track, [Next track], Play or pause, Default, Change equalizer, Beast Mode, Voice assistant
        """,
        Change("noise", "Transparency", "08ee00000002050b00020a"), Change("equalizer", "Rock", "08ee0000000381200002037b7a757578787c7d78787b7a757578787c7d78780f"),
    )

    /** They take the message, answer, and hold what they held. */
    private fun kept(d: Device, id: String, label: String) {
        d.connect()
        d.stubborn = true
        val before = d.page()
        assertEquals("${d.name}: $id", "The earphones kept their setting.", d.set(id, label))
        assertEquals("${d.name} shows what they hold", before, d.page())
        d.tried.headset.close()
    }

    @Test fun earphonesThatKeepTheirSetting() = together(listOf(
        Sony() to ("row dsee" to "off"), Samsung() to ("noise" to "Transparency"), Bose() to ("row multipoint" to "off"), Jbl() to ("noise" to "Transparency"), Qcy() to ("set GAME_MODE" to "on"),
        Soundpeats() to ("noise" to "Transparency"), Earfun() to ("set GAME_MODE" to "on"), Huawei() to ("noise" to "Transparency"),
    )) { (device, change) -> kept(device, change.first, change.second) }

    /** What these say to a change does not tell; they are asked for the value 3 seconds later. */
    @Test fun earphonesThatSayDoneButKeepTheirSetting() = together(listOf(Pixel(), Boat())) { d ->
        d.connect()
        d.stubborn = true
        val before = d.page()
        assertNull(d.name, d.set("noise", "Transparency"))
        Thread.sleep(4_000)
        assertEquals("${d.name} shows what they hold", before, d.page())
        d.tried.headset.close()
    }

    @Test fun aChangeWaitsForItsOwnAnswer() {
        val d = Jbl().apply { tried.started() }
        // Two of the questions asked on connecting are still waiting for an answer.
        assertNull(d.set("noise", "Transparency"))
        assertTrue("the change went out", d.phones.sent.any { it.text == "aa910710010002010300" })
    }

    /** Makes [d] ring on these sides only; what that wrote, once the earbuds answered. */
    private fun ring(d: Device, left: Boolean, right: Boolean): List<String> {
        val before = d.phones.sent.size
        assertNull(d.tried.headset.ring(left, right))
        Thread.sleep(400)
        return d.phones.sent.drop(before).filterNot(d::asks).map { it.text }
    }

    @Test fun findingAnEarbud() {
        val d = Earfun().apply { connect() }
        assertEquals(Ring.EACH, d.tried.snapshot.ring)
        // One bit per earbud: 1 the left, 2 the right.
        assertEquals(listOf("ff040001000a033201"), ring(d, left = true, right = false))
        assertEquals(listOf("ff040001000a033200"), ring(d, left = false, right = false))
        assertEquals(listOf("ff040001000a033202"), ring(d, left = false, right = true))
        val before = d.tried.silent.get()
        // Put into its case, it stops by itself.
        d.tell("0333", "00")
        eventually { d.tried.silent.get() == before + 1 }
        d.tried.headset.close()
    }

    @Test fun aSoundThatStopsAndStartsAgainHasNotEnded() {
        val d = Earfun().apply { connect() }
        ring(d, left = true, right = false)
        d.tell("0333", "00")
        Thread.sleep(700)
        d.tell("0333", "01")
        Thread.sleep(200)
        d.tell("0333", "00")
        Thread.sleep(500)
        assertEquals("the second waits a second of its own", 0, d.tried.silent.get())
        eventually { d.tried.silent.get() == 1 }
        ring(d, left = true, right = false)
        d.tell("0333", "00")
        Thread.sleep(200)
        d.tried.headset.close()
        Thread.sleep(1_500)
        assertEquals("nothing after closing", 1, d.tried.silent.get())
    }

    @Test fun changingSidesIsNotTheEndOfTheSound() {
        val d = Earfun().apply { latency = 100; connect() }
        ring(d, left = true, right = false)
        assertEquals(listOf("ff040001000a033200", "ff040001000a033202"), ring(d, left = false, right = true))
        Thread.sleep(1_500)
        assertEquals(0, d.tried.silent.get())
        d.tried.headset.close()
    }

    @Test fun aSoundCanBeStoppedAtOnce() {
        val d = Huawei().apply { connect() }
        assertNull(d.tried.headset.ring(left = true, right = false))
        assertNull(d.tried.headset.ring(left = false, right = false))
        assertEquals(listOf("5a0007002b5d01020000", "5a0007002b5d01020001"), d.phones.sent.filterNot(d::asks).map { it.text.dropLast(4) })
    }

    @Test fun halfDecibelsAreKept() {
        val d = Pixel().apply { connect() }
        assertTrue(d.page().toString(), d.page().containsAll(listOf("Low bass: -3 dB of -6..6", "Bass: 1 dB of -6..6", "Upper treble: 3 dB of -6..6")))
        val sent = d.tried.change("equalizer band 1", 4).single { !d.asks(it) }.text
        // -3.5, then the new 4, then 1, -1 and 2.5 as they were.
        assertTrue(sent, "221c820119" + "0d000060c0" + "1500008040" + "1d0000803f" + "25000080bf" + "2d00002040" in sent)
        d.tried.headset.close()
    }

    @Test fun earphonesThatTalkFirstAreHeard() {
        val t = Tried("Galaxy Buds2 Pro (A1B2)", FakeEarphones(listOf(hex(BUDS2_PRO))), SharedHeadset.Times(silence = 2_000))
        assertEquals(100, t.started().snapshot.battery.first().percent)
    }

    @Test fun aBoseSettingThatIsMissingIsAskedForOnce() {
        val d = Bose("0106").apply { tried.started() }
        Thread.sleep(1_000)
        assertEquals(1, d.phones.sent.count { it.text == "01060100" })
    }

    @Test fun aMissingAnswerDoesNotHideTheRest() {
        val d = Boat(mute = "0107").apply { connect() }
        // A question without an answer holds up the next for 2 seconds.
        Thread.sleep(2_000)
        assertTrue(d.page().any { it.startsWith("Noise control") })
        d.tried.headset.close()
    }

    @Test fun everyPresetHasItsOwnName() {
        val names = Qcy().apply { connect() }.tried.snapshot.setting<Choice>("equalizer").options.map { it.label }
        assertEquals(names.distinct(), names)
    }
}
