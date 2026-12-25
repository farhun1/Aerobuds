package app.aerobuds.soundcore

import app.aerobuds.headset.*

/** A field of the report whose bytes are changed together: [command] is followed by all of them. */
internal class Group(
    val field: String,
    val size: Int,
    val page: Page,
    /** The title of the card; without one the switches are drawn as tiles. */
    val card: String?,
    val command: Int,
    vararg val items: Item,
    /** Explains the card. */
    val note: String? = null,
    /** False where the bytes are there but do nothing. */
    val works: (State) -> Boolean = { true },
    /** The message, where it is not simply the changed bytes. */
    val message: (State, ByteArray) -> Message = { _, new -> Message(command, new) },
) {
    fun id(index: Int) = "$field $index"

    fun controls(now: ByteArray): List<Setting> = items.mapIndexedNotNull { i, item -> if (item.shown(now)) item.control(id(i), item.read(now)) else null }

    fun change(s: State, now: ByteArray, index: Int, value: Int): Message {
        val item = items[index]
        val new = now.copyOf().also { item.write(it, value) }
        return if (item.alone == null) message(s, new) else Message(item.alone.first, new.copyOfRange(item.alone.second.first, item.alone.second.last + 1))
    }
}

/** One control for some of a group's bytes. */
internal class Item(
    val read: (ByteArray) -> Int,
    val write: (ByteArray, Int) -> Unit,
    /** Null if the headset reports a value that makes no sense. */
    val control: (id: String, value: Int) -> Setting?,
    /** Whether it has a meaning next to the other bytes. */
    val shown: (ByteArray) -> Boolean = { true },
    /** A command of its own, and the bytes that follow it. */
    val alone: Pair<Int, IntRange>? = null,
) {
    fun only(shown: (ByteArray) -> Boolean) = Item(read, write, control, shown, alone)
    fun alone(command: Int, bytes: IntRange) = Item(read, write, control, shown, command to bytes)
}

/** The bits of byte [at] that [mask] covers. */
private fun bits(at: Int, mask: Int, control: (String, Int) -> Setting?): Item {
    val shift = Integer.numberOfTrailingZeros(mask)
    return Item(
        read = { (it.u(at) and mask) shr shift },
        write = { b, v -> b[at] = ((b.u(at) and mask.inv()) or ((v shl shift) and mask)).toByte() },
        control = control,
    )
}

internal fun switch(title: String, at: Int = 0, mask: Int = 0xFF) = bits(at, mask) { id, v -> if (v in 0..1) Toggle(id, title, v == 1) else null }

/** For a byte that means "switched off". */
internal fun inverted(title: String) = Item({ 1 - it.u(0) }, { b, v -> b[0] = (1 - v).toByte() }, { id, v -> if (v in 0..1) Toggle(id, title, v == 1) else null })

internal fun pick(title: String, vararg options: Pair<Int, String>, at: Int = 0, mask: Int = 0xFF, style: Choice.Style = Choice.Style.PILLS) =
    bits(at, mask) { id, v -> Choice(id, title, options(*options), v, style) }

/** [zero] is the number the headset uses for 0. */
internal fun slide(title: String, range: IntRange, at: Int = 0, mask: Int = 0xFF, step: Int = 1, unit: String = "", zero: Int = 0): Item {
    val plain = bits(at, mask) { id, v -> if (v in range) Level(id, title, v, range, step, unit) else null }
    return if (zero == 0) plain else Item({ plain.read(it) - zero }, { b, v -> plain.write(b, v + zero) }, plain.control)
}

/** On or off, followed by the number of one of these times in [minutes]. */
internal fun timer(vararg minutes: Int) = Item(
    read = { if (it.u(0) == 0) 0 else it.u(1) + 1 },
    write = { b, v -> b[0] = if (v == 0) 0 else 1; b[1] = if (v == 0) 0 else (v - 1).toByte() },
    control = { id, v ->
        val times = minutes.mapIndexed { i, m -> i + 1 to if (m % 60 == 0) "${m / 60} h" else "$m min" }
        Choice(id, "", options(0 to "Never", *times.toTypedArray()), v)
    },
)
