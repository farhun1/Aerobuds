package app.aerobuds.headset

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream

/**
 * A connected headset. The calls block and must not overlap; each returns null when it worked, or what to tell the user.
 * After a change [snapshot] shows what the headset reports, not what was asked for.
 */
interface Headset : Closeable {
    val snapshot: Snapshot

    /** Opens the conversation and reads the settings. Throws an IOException if the headset does not answer. */
    fun start()
    fun refresh(): String?

    /** Changes the [Setting] called [id]; see its class for the values. */
    fun set(id: String, values: List<Int>): String?

    /** Plays a sound on the chosen sides and stops it on the others. */
    fun ring(left: Boolean, right: Boolean): String? = "These earphones cannot play a sound"

    /** The sound ends by itself after this long; null if it goes on until it is stopped. */
    val ringSeconds: Int? get() = null

    /** The headset reports its settings only when the link opens, so refreshing means connecting again. */
    val reconnectToRefresh: Boolean get() = false
}

/** An open connection, and whom to tell about it. The callbacks can come from any thread. */
class Wire(
    val input: InputStream,
    val output: OutputStream,
    val socket: Closeable,
    /** Must never be given a name, an address or a serial number. */
    val log: (String) -> Unit = {},
    /** The snapshot changed. */
    val changed: () -> Unit = {},
    /** The headset says it stopped ringing. */
    val silent: () -> Unit = {},
    /** The link ended without [Headset.close]. */
    val lost: () -> Unit = {},
)
