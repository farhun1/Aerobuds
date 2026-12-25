package app.aerobuds.ui

private val MAC = Regex("(?i)([0-9a-f]{2}[:-]){5}[0-9a-f]{2}")

/** Android and the headset fall back to the address for unnamed devices; never show it. */
fun displayName(name: String): String = name.replace(MAC, "").trim().ifEmpty { "Unnamed device" }

/** Removes known addresses from a diagnostics line, both as text and as the bytes in a hex dump. */
fun redact(line: String, addresses: List<String>): String {
    var out = line.replace(MAC, "[address]")
    for (address in addresses) {
        val bytes = address.split(':', '-')
        if (bytes.size != 6) continue
        for (order in listOf(bytes, bytes.reversed())) {
            out = out.replace(order.joinToString(" "), "[address]", ignoreCase = true)
        }
    }
    return out
}
