package app.aerobuds.soundcore

import app.aerobuds.headset.*

// Puts together what the user sees, and finds the messages for what the user changes.

internal fun snapshot(s: State): Snapshot {
    val sections = mutableListOf<Section>()
    s.model.equalizer?.section(s)?.let { sections += it }
    s.model.buttons?.let { sections += it.sections(s) }
    sections += CallButtons.sections(s)
    val groups = GROUPS.values.mapNotNull { g -> s.read(g.field)?.takeIf { g.works(s) }?.let { g to it } }
    // Groups that belong on the same card share it.
    for ((card, members) in groups.groupBy { it.first.page to it.first.card }) {
        val controls = members.flatMap { (g, now) -> g.controls(now) }
        val picture = members.firstOrNull { it.first.field.startsWith("noise:") }?.let { Picture(look(it.second.u(0))) }
        val note = members.firstNotNullOfOrNull { it.first.note }?.let { Note(it, dim = true) }
        if (controls.isNotEmpty()) sections += Section(card.first, card.second, listOfNotNull(picture, note) + controls)
    }
    if (!s.hosts.isNullOrEmpty()) sections += Section(Page.DEVICE, "Remembered devices", Hosts("hosts", s.hosts.map { Hosts.Host(it.key, it.name, it.connected, actions(it)) }))
    sections += Section(Page.DEVICE, "About this headset", Note("soundcore ${s.name}"), s.firmware()?.let { Note("Firmware $it") })
    // The tiles are the quickest to use, but the equalizer is what people look for first.
    sections.sortBy { it.title != null || it.page == Page.SOUND }
    return Snapshot(battery(s), null, sections, ownEqualizer = s.model.equalizer != null)
}

/** This phone is always connected, so it can never forget itself. */
private fun actions(host: SoundcoreHost) = if (host.connected) listOf(HostAction.DISCONNECT) else listOf(HostAction.CONNECT, HostAction.FORGET)

private fun battery(s: State): List<Cell> {
    val one = s.read("battery1") ?: s.read("level1")
    if (one != null) return listOfNotNull(s.model.battery.percent(one.u(0))?.let { Cell(Part.SINGLE, it, one.getOrNull(1) == 1.toByte()) })
    val two = s.read("battery2") ?: s.read("level2") ?: return emptyList()
    val sides = listOf(Part.LEFT, Part.RIGHT).mapIndexedNotNull { i, part ->
        // An earbud that is out of reach counts as empty.
        val level = two.u(i).takeIf { it > 0 || s.both }
        level?.let(s.model.battery::percent)?.let { Cell(part, it, two.getOrNull(2 + i) == 1.toByte()) }
    }
    // The case can report only while an earbud is in it.
    val case = s.read("case")?.let { s.model.case.percent(it.u(0)) }?.let { Cell(Part.CASE, it, false) }
    return sides + listOfNotNull(case)
}

/** Null if there is no such setting. */
internal fun changes(s: State, id: String, values: List<Int>): List<Message>? {
    val (name, detail) = id.substringBeforeLast(' ') to id.substringAfterLast(' ')
    return when (name) {
        "equalizer", "gains" -> s.model.equalizer?.change(s, id, values)?.let(::listOf)
        "key" -> s.model.buttons?.change(s, detail[0], values[0])
        "call" -> listOf(CallButtons.change(detail[0], values[0]))
        else -> GROUPS[name]?.let { g -> s.read(name)?.let { listOf(g.change(s, it, detail.toInt(), values[0])) } }
    }
}
