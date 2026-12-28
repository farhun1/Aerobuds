package app.aerobuds.shared

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class WatchedTest {
    private val phones = FakeEarphones()
    private val watched = Watched(phones)
    private val link = watched.serial(FakeEarphones.ADDRESS, "", {})

    @Test fun whatDidNotGoOutDoesNotCount() = runBlocking {
        watched.expect()
        phones.sending = { throw IOException("no answer") }
        assertThrows(IOException::class.java) { runBlocking { link.send(byteArrayOf(1)) } }
        assertFalse(watched.sent)
        phones.sending = {}
        link.send(byteArrayOf(1))
        assertTrue(watched.sent)
        assertFalse(watched.answered)
    }

    @Test fun whatWasOnItsWayBeforeDoesNotCount() = runBlocking {
        val out = CompletableDeferred<Unit>()
        phones.sending = { out.await() }
        val early = launch(start = CoroutineStart.UNDISPATCHED) { link.send(byteArrayOf(1)) }
        watched.expect()
        out.complete(Unit)
        early.join()
        assertFalse(watched.sent)
        link.send(byteArrayOf(2))
        assertTrue(watched.sent)
    }
}
