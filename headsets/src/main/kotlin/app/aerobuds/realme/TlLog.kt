package app.aerobuds.realme

private val ADDRESS = Regex("(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}")

/** Commands whose payload cannot hold an address or a name; every other payload is withheld. */
private val PLAIN_COMMANDS = setOf(
    Tl.CAPABILITIES, Tl.PACKET_SIZE, Tl.COLOR, Tl.VERSIONS, Tl.BATTERY, Tl.KEYS, Tl.ANC, Tl.SWITCHES, Tl.EQ, Tl.BASS, Tl.VOLUME_BOOST, Tl.EVENTS, Tl.REGISTER_MANY,
    Tl.FIND_BUDS, Tl.PHONE_REQUEST, Tl.SET_KEYS, Tl.SET_SWITCH, Tl.SET_ANC, Tl.SET_EQ, Tl.SET_BASS, Tl.SET_VOLUME_BOOST,
)

/**
 * Turns a session log line into lines that are safe to show. Traffic (">> " and "<< " followed by
 * hex) is decoded first, because addresses travel as raw bytes that may be split between reads.
 */
fun redact(line: String, received: Tl.Reader): List<String> {
    val direction = line.take(3)
    if (direction != ">> " && direction != "<< ") return listOf(line.replace(ADDRESS, "[address]"))
    val bytes = line.drop(3).split(" ").map { it.toInt(16).toByte() }.toByteArray()
    val reader = if (direction == "<< ") received else Tl.Reader()
    return reader.feed(bytes).map { p ->
        val plain = if (p.cmd == Tl.NOTIFY) p.data.firstOrNull()?.toInt().let { it == 1 || it == 3 }
        else (p.cmd and Tl.RESPONSE.inv()) in PLAIN_COMMANDS
        val data = if (plain) p.data.joinToString(" ") { "%02X".format(it) } else "[${p.data.size} bytes withheld]"
        "%scmd %04X seq %d: %s".format(direction, p.cmd, p.seq, data)
    }
}
