package app.aerobuds.headset

import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CopyOnWriteArrayList

/** A headset made of a function: what it is sent, to the messages it sends back. */
class FakeDevice(private val answer: (ByteArray) -> List<ByteArray>) {
    private val toApp = PipedOutputStream()
    private val input = PipedInputStream(toApp, 65536)
    val sent = CopyOnWriteArrayList<ByteArray>()
    val log = CopyOnWriteArrayList<String>()

    val wire = Wire(input, object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()))
        override fun write(b: ByteArray) {
            sent += b
            answer(b).forEach(::say)
        }
    }, input, log = { log += it })

    fun hangUp() = toApp.close()

    fun say(message: ByteArray) {
        toApp.write(message)
        toApp.flush()
    }
}

/** Every control with an id, wherever it is shown. */
val Snapshot.settings: List<Setting> get() = sections.flatMap { it.controls }.filterIsInstance<Setting>()

inline fun <reified T : Setting> Snapshot.setting(id: String): T = settings.first { it.id == id } as T

fun hex(text: String): ByteArray = text.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

/** Waits for something the reader thread does. */
fun eventually(what: () -> Boolean) {
    repeat(200) { if (what()) return; Thread.sleep(10) }
    throw AssertionError("did not happen")
}
